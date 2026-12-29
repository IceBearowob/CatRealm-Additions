package ice.catrealmadditions.chat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.emoji.GifDecoder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Fetches and caches CatRealm player face PNGs from {@code https://api.catrealm.net/discord/face/{player}}
 * using ETag revalidation, a bounded disk cache, and a render-thread GPU LRU cache.
 */
public final class PlayerFaceCache {
	public static final String FONT_PATH_PREFIX = "player_face/";
	public static final String API_HOST = "api.catrealm.net";
	public static final String API_BASE_URL = "https://" + API_HOST + "/discord/face/";

	static final int CACHE_KEY_HEX_LENGTH = 24;
	static final int MAX_FACE_BYTES = 256 * 1024;
	static final int MAX_FACE_DIMENSION = 64;
	static final int MAX_DISK_CACHE_FILES = 512;
	static final int MAX_GPU_ENTRIES = 128;
	static final int MAX_UPLOADS_PER_TICK = 4;
	static final long NOT_FOUND_COOLDOWN_MS = 10L * 60_000L;
	static final long ERROR_COOLDOWN_MS = 60_000L;
	static final long REVALIDATE_INTERVAL_MS = 30L * 60_000L;
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);

	private static final PlayerFaceCache INSTANCE = new PlayerFaceCache();

	public enum LookupState {
		READY,
		PENDING,
		NOT_FOUND
	}

	public record LookupResult(LookupState state, String cacheKey) {
	}

	private record PendingUpload(String cacheKey, GifDecoder.DecodedImage decoded, boolean notifyBackfill) {
	}

	private record LoadedFace(TextureResources resources) implements AutoCloseable {
		@Override
		public void close() {
			this.resources.close();
		}
	}

	private final Set<String> knownDiskKeys = ConcurrentHashMap.newKeySet();
	private final Map<String, String> queryByKey = new ConcurrentHashMap<>();
	private final Set<String> inFlightKeys = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> blockedUntilMs = new ConcurrentHashMap<>();
	private final Map<String, Long> lastValidatedAtMs = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<PendingUpload> pendingUploads = new ConcurrentLinkedQueue<>();

	// Render-thread only
	private final LinkedHashMap<String, LoadedFace> gpuCache = new LinkedHashMap<>(64, 0.75f, true);
	private @Nullable TextureResources transparentPlaceholder;

	private volatile boolean initialized;
	private volatile @Nullable Path cacheDir;
	private @Nullable ExecutorService workerExecutor;
	private @Nullable ExecutorService httpExecutor;
	private @Nullable HttpClient httpClient;

	private PlayerFaceCache() {
	}

	public static PlayerFaceCache get() {
		return INSTANCE;
	}

	public void init() {
		if (this.initialized) {
			return;
		}
		this.initialized = true;
		Path dir = FabricLoader.getInstance().getGameDir()
				.resolve("cache")
				.resolve(CatRealmAdditionsClient.MOD_ID)
				.resolve("faces");
		this.cacheDir = dir;
		scanDiskCache(dir);

		AtomicInteger workerNum = new AtomicInteger(1);
		this.workerExecutor = Executors.newFixedThreadPool(2, r -> {
			Thread t = new Thread(r, "catrealm-face-loader-" + workerNum.getAndIncrement());
			t.setDaemon(true);
			return t;
		});
		AtomicInteger httpNum = new AtomicInteger(1);
		this.httpExecutor = Executors.newFixedThreadPool(2, r -> {
			Thread t = new Thread(r, "catrealm-face-http-" + httpNum.getAndIncrement());
			t.setDaemon(true);
			return t;
		});
		this.httpClient = HttpClient.newBuilder()
				.executor(this.httpExecutor)
				.connectTimeout(CONNECT_TIMEOUT)
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
	}

	public LookupResult requestFace(String playerQuery) {
		String normalized = normalizeQuery(playerQuery);
		if (normalized == null) {
			return new LookupResult(LookupState.NOT_FOUND, "");
		}
		String cacheKey = computeCacheKey(normalized);
		this.queryByKey.putIfAbsent(cacheKey, normalized);

		long now = System.currentTimeMillis();
		if (this.gpuCache.containsKey(cacheKey)) {
			maybeScheduleRevalidate(cacheKey, normalized, now);
			return new LookupResult(LookupState.READY, cacheKey);
		}
		if (this.knownDiskKeys.contains(cacheKey)) {
			scheduleDiskOrNetworkLoad(cacheKey, normalized, false, now);
			return new LookupResult(LookupState.READY, cacheKey);
		}

		Long blockedUntil = this.blockedUntilMs.get(cacheKey);
		if (blockedUntil != null && now < blockedUntil) {
			return new LookupResult(LookupState.NOT_FOUND, cacheKey);
		}

		scheduleDiskOrNetworkLoad(cacheKey, normalized, true, now);
		return new LookupResult(LookupState.PENDING, cacheKey);
	}

	/**
	 * Render-thread only: returns the GPU texture view for {@code cacheKey}, or a 1x1 transparent
	 * placeholder while a disk-cached face finishes loading to GPU.
	 */
	public GpuTextureView getTextureViewOrPlaceholder(String cacheKey) {
		LoadedFace loaded = this.gpuCache.get(cacheKey);
		if (loaded != null) {
			return loaded.resources().textureView();
		}
		if (this.knownDiskKeys.contains(cacheKey)) {
			String query = this.queryByKey.get(cacheKey);
			scheduleDiskOrNetworkLoad(cacheKey, query, false, System.currentTimeMillis());
		}
		return getOrCreateTransparentPlaceholder().textureView();
	}

	/**
	 * Render-thread only: uploads a bounded number of decoded faces per tick and notifies
	 * {@code onNewlyReady} for keys that transitioned from pending HTTP fetch to ready.
	 */
	public void drainUploads(Consumer<String> onNewlyReady) {
		int uploaded = 0;
		PendingUpload pending;
		while (uploaded < MAX_UPLOADS_PER_TICK && (pending = this.pendingUploads.poll()) != null) {
			if (uploadOnRenderThread(pending)) {
				uploaded++;
				if (pending.notifyBackfill()) {
					onNewlyReady.accept(pending.cacheKey());
				}
			}
		}
	}

	public int clearAllCaches() {
		this.pendingUploads.clear();
		this.inFlightKeys.clear();
		this.blockedUntilMs.clear();
		this.lastValidatedAtMs.clear();
		this.knownDiskKeys.clear();
		clearGpuCache();

		Path dir = this.cacheDir;
		if (dir == null || !Files.isDirectory(dir)) {
			return 0;
		}
		int deleted = 0;
		try (Stream<Path> files = Files.list(dir)) {
			List<Path> entries = files.toList();
			for (Path file : entries) {
				if (Files.isRegularFile(file) && Files.deleteIfExists(file)) {
					deleted++;
				}
			}
		} catch (IOException e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to clear player face cache", e);
		}
		return deleted;
	}

	public void shutdown() {
		clearGpuCache();
		if (this.transparentPlaceholder != null) {
			this.transparentPlaceholder.close();
			this.transparentPlaceholder = null;
		}
		if (this.workerExecutor != null) {
			this.workerExecutor.shutdownNow();
			this.workerExecutor = null;
		}
		if (this.httpExecutor != null) {
			this.httpExecutor.shutdownNow();
			this.httpExecutor = null;
		}
		this.httpClient = null;
		this.initialized = false;
	}

	private void scanDiskCache(Path dir) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(Files::isRegularFile).forEach(path -> {
				String fileName = path.getFileName().toString();
				if (fileName.endsWith(".png")) {
					String key = fileName.substring(0, fileName.length() - 4);
					if (isValidCacheKey(key)) {
						this.knownDiskKeys.add(key);
					}
				}
			});
		} catch (IOException e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to scan player face cache directory", e);
		}
	}

	private void maybeScheduleRevalidate(String cacheKey, String query, long now) {
		Long lastValidated = this.lastValidatedAtMs.get(cacheKey);
		if (lastValidated != null && now - lastValidated < REVALIDATE_INTERVAL_MS) {
			return;
		}
		ExecutorService executor = this.workerExecutor;
		if (executor == null || executor.isShutdown() || !this.inFlightKeys.add(cacheKey)) {
			return;
		}
		executor.execute(() -> {
			try {
				fetchRemoteFace(cacheKey, query, false);
			} finally {
				this.inFlightKeys.remove(cacheKey);
			}
		});
	}

	private void scheduleDiskOrNetworkLoad(String cacheKey, @Nullable String query, boolean notifyBackfill, long now) {
		ExecutorService executor = this.workerExecutor;
		if (executor == null || executor.isShutdown() || !this.inFlightKeys.add(cacheKey)) {
			return;
		}
		executor.execute(() -> {
			try {
				boolean loadedFromDisk = loadFromDisk(cacheKey);
				if (loadedFromDisk) {
					if (query != null && shouldRevalidateDiskFile(cacheKey, now)) {
						fetchRemoteFace(cacheKey, query, false);
					}
					return;
				}
				if (query != null) {
					fetchRemoteFace(cacheKey, query, notifyBackfill);
				}
			} finally {
				this.inFlightKeys.remove(cacheKey);
			}
		});
	}

	private boolean shouldRevalidateDiskFile(String cacheKey, long now) {
		Long lastValidated = this.lastValidatedAtMs.get(cacheKey);
		if (lastValidated != null && now - lastValidated < REVALIDATE_INTERVAL_MS) {
			return false;
		}
		Path png = facePngPath(cacheKey);
		if (png == null) {
			return false;
		}
		try {
			long modifiedMs = Files.getLastModifiedTime(png).toMillis();
			return now - modifiedMs >= REVALIDATE_INTERVAL_MS;
		} catch (IOException e) {
			return false;
		}
	}

	private boolean loadFromDisk(String cacheKey) {
		Path png = facePngPath(cacheKey);
		if (png == null || !Files.isRegularFile(png)) {
			this.knownDiskKeys.remove(cacheKey);
			return false;
		}
		try {
			byte[] bytes = Files.readAllBytes(png);
			GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, MAX_FACE_DIMENSION);
			if (decoded == null) {
				deleteDiskFiles(cacheKey);
				return false;
			}
			this.knownDiskKeys.add(cacheKey);
			this.pendingUploads.offer(new PendingUpload(cacheKey, decoded, false));
			return true;
		} catch (Exception e) {
			deleteDiskFiles(cacheKey);
			return false;
		}
	}

	private void fetchRemoteFace(String cacheKey, String query, boolean notifyBackfill) {
		HttpClient client = this.httpClient;
		if (client == null) {
			return;
		}
		URI uri = buildFaceUri(query);
		if (uri == null) {
			this.blockedUntilMs.put(cacheKey, System.currentTimeMillis() + NOT_FOUND_COOLDOWN_MS);
			return;
		}

		HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
				.timeout(REQUEST_TIMEOUT)
				.header("User-Agent", "CatRealmAdditions")
				.GET();
		String existingEtag = readEtag(cacheKey);
		if (existingEtag != null && !existingEtag.isBlank() && this.knownDiskKeys.contains(cacheKey)) {
			reqBuilder.header("If-None-Match", existingEtag);
		}

		try {
			HttpResponse<InputStream> response = client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
			int status = response.statusCode();
			try (InputStream body = response.body()) {
				if (!isAllowedFaceUri(response.uri())) {
					this.blockedUntilMs.put(cacheKey, System.currentTimeMillis() + ERROR_COOLDOWN_MS);
					return;
				}
				long now = System.currentTimeMillis();
				if (status == 304) {
					this.lastValidatedAtMs.put(cacheKey, now);
					touchDiskFile(cacheKey, now);
					return;
				}
				if (status == 404 || status == 400) {
					this.blockedUntilMs.put(cacheKey, now + NOT_FOUND_COOLDOWN_MS);
					deleteDiskFiles(cacheKey);
					return;
				}
				if (status < 200 || status >= 300) {
					this.blockedUntilMs.put(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}

				byte[] bytes = readBoundedBytes(body, MAX_FACE_BYTES);
				if (bytes == null || bytes.length == 0) {
					this.blockedUntilMs.put(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}
				GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, MAX_FACE_DIMENSION);
				if (decoded == null) {
					this.blockedUntilMs.put(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}

				String etag = response.headers().firstValue("ETag").orElse(null);
				writeDiskFiles(cacheKey, bytes, etag);
				this.blockedUntilMs.remove(cacheKey);
				this.lastValidatedAtMs.put(cacheKey, now);
				this.knownDiskKeys.add(cacheKey);
				this.pendingUploads.offer(new PendingUpload(cacheKey, decoded, notifyBackfill));
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			this.blockedUntilMs.put(cacheKey, System.currentTimeMillis() + ERROR_COOLDOWN_MS);
		}
	}

	private boolean uploadOnRenderThread(PendingUpload pending) {
		GifDecoder.DecodedImage img = pending.decoded();
		GpuSampler sampler = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.NEAREST,
				FilterMode.NEAREST,
				false
		);
		try (NativeImage nativeImage = new NativeImage(img.width(), img.height(), false)) {
			int[] pixels = img.argbPixels();
			for (int y = 0; y < img.height(); y++) {
				int rowOffset = y * img.width();
				for (int x = 0; x < img.width(); x++) {
					nativeImage.setPixel(x, y, pixels[rowOffset + x]);
				}
			}
			String label = "catrealm_player_face_" + pending.cacheKey();
			TextureResources resources = TextureResources.from2dImage(() -> label, nativeImage, sampler);
			LoadedFace previous = this.gpuCache.put(pending.cacheKey(), new LoadedFace(resources));
			if (previous != null) {
				previous.close();
			}
			trimGpuCache();
			return true;
		} catch (Exception e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to upload player face texture {}", pending.cacheKey(), e);
			return false;
		}
	}

	private TextureResources getOrCreateTransparentPlaceholder() {
		if (this.transparentPlaceholder != null) {
			return this.transparentPlaceholder;
		}
		GpuSampler sampler = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.NEAREST,
				FilterMode.NEAREST,
				false
		);
		try (NativeImage img = new NativeImage(1, 1, false)) {
			img.setPixel(0, 0, 0x00000000);
			this.transparentPlaceholder = TextureResources.from2dImage(() -> "catrealm_player_face_empty", img, sampler);
			return this.transparentPlaceholder;
		}
	}

	private void trimGpuCache() {
		Iterator<Map.Entry<String, LoadedFace>> it = this.gpuCache.entrySet().iterator();
		while (this.gpuCache.size() > MAX_GPU_ENTRIES && it.hasNext()) {
			Map.Entry<String, LoadedFace> eldest = it.next();
			eldest.getValue().close();
			it.remove();
		}
	}

	private void clearGpuCache() {
		for (LoadedFace face : this.gpuCache.values()) {
			face.close();
		}
		this.gpuCache.clear();
	}

	private @Nullable Path facePngPath(String cacheKey) {
		Path dir = this.cacheDir;
		return dir != null ? dir.resolve(cacheKey + ".png") : null;
	}

	private @Nullable Path faceEtagPath(String cacheKey) {
		Path dir = this.cacheDir;
		return dir != null ? dir.resolve(cacheKey + ".etag") : null;
	}

	private @Nullable String readEtag(String cacheKey) {
		Path etagPath = faceEtagPath(cacheKey);
		if (etagPath == null || !Files.isRegularFile(etagPath)) {
			return null;
		}
		try {
			return Files.readString(etagPath, StandardCharsets.UTF_8).trim();
		} catch (IOException e) {
			return null;
		}
	}

	private void touchDiskFile(String cacheKey, long now) {
		Path png = facePngPath(cacheKey);
		if (png != null && Files.isRegularFile(png)) {
			try {
				Files.setLastModifiedTime(png, FileTime.from(Instant.ofEpochMilli(now)));
			} catch (IOException ignored) {
			}
		}
	}

	private void writeDiskFiles(String cacheKey, byte[] pngBytes, @Nullable String etag) {
		Path dir = this.cacheDir;
		if (dir == null) {
			return;
		}
		try {
			Files.createDirectories(dir);
			writeBytesAtomic(dir.resolve(cacheKey + ".png"), pngBytes);
			Path etagPath = dir.resolve(cacheKey + ".etag");
			if (etag != null && !etag.isBlank()) {
				writeBytesAtomic(etagPath, etag.trim().getBytes(StandardCharsets.UTF_8));
			} else {
				Files.deleteIfExists(etagPath);
			}
			trimDiskCache(dir, MAX_DISK_CACHE_FILES);
		} catch (IOException e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to persist player face {}", cacheKey, e);
		}
	}

	private void deleteDiskFiles(String cacheKey) {
		this.knownDiskKeys.remove(cacheKey);
		Path png = facePngPath(cacheKey);
		Path etag = faceEtagPath(cacheKey);
		try {
			if (png != null) {
				Files.deleteIfExists(png);
			}
			if (etag != null) {
				Files.deleteIfExists(etag);
			}
		} catch (IOException ignored) {
		}
	}

	static void writeBytesAtomic(Path target, byte[] bytes) throws IOException {
		Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
		Files.write(tmp, bytes);
		try {
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException atomicFailure) {
			try {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException fallbackFailure) {
				Files.deleteIfExists(tmp);
				throw fallbackFailure;
			}
		}
	}

	static void trimDiskCache(Path dir, int maxPngFiles) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		List<Path> pngFiles = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(Files::isRegularFile).forEach(path -> {
				if (path.getFileName().toString().endsWith(".png")) {
					pngFiles.add(path);
				}
			});
		} catch (IOException e) {
			return;
		}
		if (pngFiles.size() <= maxPngFiles) {
			return;
		}
		pngFiles.sort(Comparator.comparingLong(PlayerFaceCache::lastModifiedSafe));
		int toRemove = pngFiles.size() - maxPngFiles;
		for (int i = 0; i < toRemove; i++) {
			Path png = pngFiles.get(i);
			String name = png.getFileName().toString();
			String stem = name.substring(0, name.length() - 4);
			try {
				Files.deleteIfExists(png);
				Files.deleteIfExists(dir.resolve(stem + ".etag"));
			} catch (IOException ignored) {
			}
		}
	}

	private static long lastModifiedSafe(Path path) {
		try {
			return Files.getLastModifiedTime(path).toMillis();
		} catch (IOException e) {
			return 0L;
		}
	}

	static byte @Nullable [] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
		byte[] buf = new byte[8192];
		int total = 0;
		List<byte[]> chunks = new ArrayList<>();
		List<Integer> lengths = new ArrayList<>();
		int read;
		while ((read = in.read(buf)) != -1) {
			total += read;
			if (total > maxBytes) {
				return null;
			}
			byte[] copy = new byte[read];
			System.arraycopy(buf, 0, copy, 0, read);
			chunks.add(copy);
			lengths.add(read);
		}
		byte[] out = new byte[total];
		int offset = 0;
		for (int i = 0; i < chunks.size(); i++) {
			int len = lengths.get(i);
			System.arraycopy(chunks.get(i), 0, out, offset, len);
			offset += len;
		}
		return out;
	}

	public static @Nullable String normalizeQuery(@Nullable String rawQuery) {
		if (rawQuery == null) {
			return null;
		}
		String trimmed = rawQuery.trim();
		if (trimmed.isEmpty() || trimmed.length() > 64) {
			return null;
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c < 0x20 || c == '/' || c == '\\' || c == '?' || c == '#') {
				return null;
			}
		}
		return trimmed;
	}

	public static String computeCacheKey(String query) {
		String canonical = query.trim().toLowerCase(Locale.ROOT);
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder(CACHE_KEY_HEX_LENGTH);
			for (int i = 0; i < CACHE_KEY_HEX_LENGTH / 2; i++) {
				sb.append(Character.forDigit((hash[i] >> 4) & 0xF, 16));
				sb.append(Character.forDigit(hash[i] & 0xF, 16));
			}
			return sb.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}

	public static boolean isValidCacheKey(@Nullable String cacheKey) {
		if (cacheKey == null || cacheKey.length() != CACHE_KEY_HEX_LENGTH) {
			return false;
		}
		for (int i = 0; i < cacheKey.length(); i++) {
			char c = cacheKey.charAt(i);
			boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
			if (!hex) {
				return false;
			}
		}
		return true;
	}

	public static Identifier fontIdForKey(String cacheKey) {
		return Identifier.fromNamespaceAndPath(CatRealmAdditionsClient.MOD_ID, FONT_PATH_PREFIX + cacheKey);
	}

	public static @Nullable String extractCacheKey(Identifier fontId) {
		if (!CatRealmAdditionsClient.MOD_ID.equals(fontId.getNamespace())) {
			return null;
		}
		String path = fontId.getPath();
		if (!path.startsWith(FONT_PATH_PREFIX)) {
			return null;
		}
		String key = path.substring(FONT_PATH_PREFIX.length());
		return isValidCacheKey(key) ? key : null;
	}

	public static @Nullable URI buildFaceUri(@Nullable String playerQuery) {
		String normalized = normalizeQuery(playerQuery);
		if (normalized == null) {
			return null;
		}
		String encoded = URLEncoder.encode(normalized, StandardCharsets.UTF_8).replace("+", "%20");
		try {
			URI uri = URI.create(API_BASE_URL + encoded);
			return isAllowedFaceUri(uri) ? uri : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	public static boolean isAllowedFaceUri(@Nullable URI uri) {
		if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) {
			return false;
		}
		if (uri.getHost() == null || !API_HOST.equalsIgnoreCase(uri.getHost())) {
			return false;
		}
		if (uri.getPort() != -1 || uri.getRawUserInfo() != null) {
			return false;
		}
		String rawPath = uri.getRawPath();
		return rawPath != null && rawPath.startsWith("/discord/face/") && rawPath.length() > "/discord/face/".length();
	}
}
