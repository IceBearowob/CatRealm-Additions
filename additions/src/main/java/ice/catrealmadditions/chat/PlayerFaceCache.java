package ice.catrealmadditions.chat;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmcore.compat.GpuTextureLruCache;
import ice.catrealmcore.compat.McTextureHandle;
import ice.catrealmcore.compat.McTextureUtils;
import ice.catrealmcore.util.CatRealmHttp;
import ice.catrealmcore.util.DiskCacheUtils;
import ice.catrealmcore.util.GifDecoder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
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
	static final int MAX_METADATA_ENTRIES = 2048;
	private static final int TRIM_INTERVAL_WRITES = 16;
	static final long NOT_FOUND_COOLDOWN_MS = 10L * 60_000L;
	static final long ERROR_COOLDOWN_MS = 60_000L;
	static final long REVALIDATE_INTERVAL_MS = 30L * 60_000L;
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);

	private static final PlayerFaceCache INSTANCE = new PlayerFaceCache();

	public enum LookupState {
		READY,
		PENDING,
		NOT_FOUND
	}

	public record LookupResult(LookupState state, String cacheKey) {
	}

	private record PendingUpload(String cacheKey, GifDecoder.DecodedImage decoded, boolean notifyBackfill, long generation) {
	}

	private record LoadedFace(McTextureHandle texture) implements AutoCloseable {
		@Override
		public void close() {
			this.texture.close();
		}
	}

	private record PngFileEntry(Path path, String key, long mtimeMs) {
	}

	private final Set<String> knownDiskKeys = ConcurrentHashMap.newKeySet();
	private final Map<String, String> queryByKey = new ConcurrentHashMap<>();
	private final Set<String> inFlightKeys = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> blockedUntilMs = new ConcurrentHashMap<>();
	private final Map<String, Long> lastValidatedAtMs = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<PendingUpload> pendingUploads = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<String> pendingGpuEvictions = new ConcurrentLinkedQueue<>();
	private final AtomicLong cacheGeneration = new AtomicLong();
	private final AtomicInteger writesSinceTrim = new AtomicInteger();
	private final Object diskIoLock = new Object();

	// Render-thread only
	private final GpuTextureLruCache<String, LoadedFace> gpuCache = new GpuTextureLruCache<>(MAX_GPU_ENTRIES);
	private @Nullable McTextureHandle transparentPlaceholder;

	private volatile boolean initialized;
	private volatile @Nullable Path cacheDir;
	private @Nullable ExecutorService workerExecutor;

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

		this.workerExecutor = CatRealmHttp.newDaemonPool(2, "CatRealm-FaceCache");
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
	}

	public LookupResult requestFace(String playerQuery) {
		String normalized = normalizeQuery(playerQuery);
		if (normalized == null) {
			return new LookupResult(LookupState.NOT_FOUND, "");
		}
		String cacheKey = computeCacheKey(normalized);
		putQueryBounded(cacheKey, normalized);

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
	 * Render-thread only: returns the GPU texture handle for {@code cacheKey}, or a 1x1 transparent
	 * placeholder while a disk-cached or cleared face finishes reloading to GPU.
	 */
	public McTextureHandle getTextureHandleOrPlaceholder(String cacheKey) {
		LoadedFace loaded = this.gpuCache.get(cacheKey);
		if (loaded != null) {
			return loaded.texture();
		}
		long now = System.currentTimeMillis();
		if (this.knownDiskKeys.contains(cacheKey)) {
			String query = this.queryByKey.get(cacheKey);
			scheduleDiskOrNetworkLoad(cacheKey, query, false, now);
		} else {
			String query = this.queryByKey.get(cacheKey);
			if (query != null) {
				Long blockedUntil = this.blockedUntilMs.get(cacheKey);
				if (blockedUntil == null || now >= blockedUntil) {
					scheduleDiskOrNetworkLoad(cacheKey, query, false, now);
				}
			}
		}
		return getOrCreateTransparentPlaceholder();
	}

	/**
	 * Render-thread only: evicts invalidated GPU faces, uploads a bounded number of decoded faces
	 * per tick, and notifies {@code onNewlyReady} for keys that transitioned from pending HTTP fetch to ready.
	 */
	public void drainUploads(Consumer<String> onNewlyReady) {
		String evictKey;
		while ((evictKey = this.pendingGpuEvictions.poll()) != null) {
			this.gpuCache.remove(evictKey);
		}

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
		clearMemoryAndGpuState();
		return clearDiskFiles();
	}

	public void clearAllCachesAsync(Consumer<Integer> onComplete) {
		clearMemoryAndGpuState();
		ExecutorService executor = this.workerExecutor;
		if (executor == null || executor.isShutdown()) {
			int deleted = clearDiskFiles();
			onComplete.accept(deleted);
			return;
		}
		executor.execute(() -> {
			int deleted = clearDiskFiles();
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				client.execute(() -> onComplete.accept(deleted));
			} else {
				onComplete.accept(deleted);
			}
		});
	}

	private void clearMemoryAndGpuState() {
		this.cacheGeneration.incrementAndGet();
		this.pendingUploads.clear();
		this.pendingGpuEvictions.clear();
		this.inFlightKeys.clear();
		this.blockedUntilMs.clear();
		this.lastValidatedAtMs.clear();
		this.knownDiskKeys.clear();
		this.writesSinceTrim.set(0);
		PlayerFaceGlyph.clearCache();

		Minecraft client = Minecraft.getInstance();
		if (client == null || client.isSameThread()) {
			this.gpuCache.clear();
		} else {
			client.execute(this.gpuCache::clear);
		}
	}

	private int clearDiskFiles() {
		Path dir = this.cacheDir;
		if (dir == null) {
			return 0;
		}
		synchronized (this.diskIoLock) {
			return DiskCacheUtils.clearDirectory(dir);
		}
	}

	public void shutdown() {
		this.cacheGeneration.incrementAndGet();
		this.gpuCache.clear();
		if (this.transparentPlaceholder != null) {
			this.transparentPlaceholder.close();
			this.transparentPlaceholder = null;
		}
		if (this.workerExecutor != null) {
			this.workerExecutor.shutdownNow();
			this.workerExecutor = null;
		}
		this.pendingUploads.clear();
		this.pendingGpuEvictions.clear();
		this.inFlightKeys.clear();
		this.blockedUntilMs.clear();
		this.lastValidatedAtMs.clear();
		this.knownDiskKeys.clear();
		this.queryByKey.clear();
		PlayerFaceGlyph.clearCache();
		this.initialized = false;
	}

	private void scanDiskCache(Path dir) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(p -> Files.isRegularFile(p) && !DiskCacheUtils.isTempFile(p)).forEach(path -> {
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
		long gen = this.cacheGeneration.get();
		executor.execute(() -> {
			try {
				if (this.cacheGeneration.get() == gen) {
					fetchRemoteFace(cacheKey, query, false, gen);
				}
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
		long gen = this.cacheGeneration.get();
		executor.execute(() -> {
			try {
				if (this.cacheGeneration.get() != gen) {
					return;
				}
				boolean loadedFromDisk = loadFromDisk(cacheKey, gen);
				if (loadedFromDisk) {
					if (query != null && this.cacheGeneration.get() == gen && shouldRevalidateDiskFile(cacheKey, now)) {
						fetchRemoteFace(cacheKey, query, false, gen);
					}
					return;
				}
				if (query != null && this.cacheGeneration.get() == gen) {
					fetchRemoteFace(cacheKey, query, notifyBackfill, gen);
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

	private boolean loadFromDisk(String cacheKey, long generation) {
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
			if (this.cacheGeneration.get() != generation) {
				return false;
			}
			this.knownDiskKeys.add(cacheKey);
			this.pendingUploads.offer(new PendingUpload(cacheKey, decoded, false, generation));
			return true;
		} catch (Exception e) {
			deleteDiskFiles(cacheKey);
			return false;
		}
	}

	private void fetchRemoteFace(String cacheKey, String query, boolean notifyBackfill, long generation) {
		URI uri = buildFaceUri(query);
		if (uri == null) {
			if (this.cacheGeneration.get() == generation) {
				putBlockedBounded(cacheKey, System.currentTimeMillis() + NOT_FOUND_COOLDOWN_MS);
			}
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
			HttpResponse<InputStream> response = CatRealmHttp.client().send(
					reqBuilder.build(),
					HttpResponse.BodyHandlers.ofInputStream()
			);
			int status = response.statusCode();
			try (InputStream body = response.body()) {
				if (this.cacheGeneration.get() != generation) {
					return;
				}
				long now = System.currentTimeMillis();
				if (!isAllowedFaceUri(response.uri())) {
					putBlockedBounded(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}
				if (status == 304) {
					putValidatedBounded(cacheKey, now);
					touchDiskFile(cacheKey);
					return;
				}
				if (status == 404 || status == 400) {
					putBlockedBounded(cacheKey, now + NOT_FOUND_COOLDOWN_MS);
					deleteDiskFiles(cacheKey);
					this.pendingGpuEvictions.offer(cacheKey);
					return;
				}
				if (status < 200 || status >= 300 || CatRealmHttp.exceedsContentLength(response, MAX_FACE_BYTES)) {
					putBlockedBounded(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}

				byte[] bytes = CatRealmHttp.readBoundedBytes(body, MAX_FACE_BYTES);
				if (bytes == null || bytes.length == 0) {
					putBlockedBounded(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}
				GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, MAX_FACE_DIMENSION);
				if (decoded == null) {
					putBlockedBounded(cacheKey, now + ERROR_COOLDOWN_MS);
					return;
				}
				if (this.cacheGeneration.get() != generation) {
					return;
				}

				String etag = response.headers().firstValue("ETag").orElse(null);
				if (!writeDiskFiles(cacheKey, bytes, etag, generation)) {
					return;
				}
				this.blockedUntilMs.remove(cacheKey);
				putValidatedBounded(cacheKey, now);
				this.pendingUploads.offer(new PendingUpload(cacheKey, decoded, notifyBackfill, generation));
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			if (this.cacheGeneration.get() == generation) {
				putBlockedBounded(cacheKey, System.currentTimeMillis() + ERROR_COOLDOWN_MS);
			}
		}
	}

	private boolean uploadOnRenderThread(PendingUpload pending) {
		if (pending.generation() != this.cacheGeneration.get()) {
			return false;
		}
		GifDecoder.DecodedImage img = pending.decoded();
		try {
			String label = "catrealm_player_face_" + pending.cacheKey();
			McTextureHandle texture = McTextureUtils.fromArgbPixels(
					label,
					img.width(),
					img.height(),
					img.argbPixels(),
					true
			);
			this.gpuCache.put(pending.cacheKey(), new LoadedFace(texture));
			return true;
		} catch (Exception e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to upload player face texture {}", pending.cacheKey(), e);
			return false;
		}
	}

	private McTextureHandle getOrCreateTransparentPlaceholder() {
		if (this.transparentPlaceholder != null) {
			return this.transparentPlaceholder;
		}
		this.transparentPlaceholder = McTextureUtils.fromArgbPixels(
				"catrealm_player_face_empty",
				1,
				1,
				new int[]{0x00000000},
				true
		);
		return this.transparentPlaceholder;
	}

	private void putQueryBounded(String cacheKey, String query) {
		if (this.queryByKey.containsKey(cacheKey)) {
			return;
		}
		if (this.queryByKey.size() >= MAX_METADATA_ENTRIES) {
			Iterator<Map.Entry<String, String>> it = this.queryByKey.entrySet().iterator();
			while (this.queryByKey.size() >= MAX_METADATA_ENTRIES && it.hasNext()) {
				Map.Entry<String, String> entry = it.next();
				if (!this.knownDiskKeys.contains(entry.getKey())) {
					it.remove();
				}
			}
			if (this.queryByKey.size() >= MAX_METADATA_ENTRIES) {
				Iterator<String> fallback = this.queryByKey.keySet().iterator();
				if (fallback.hasNext()) {
					fallback.next();
					fallback.remove();
				}
			}
		}
		this.queryByKey.putIfAbsent(cacheKey, query);
	}

	private void putBlockedBounded(String cacheKey, long untilMs) {
		if (this.blockedUntilMs.size() >= MAX_METADATA_ENTRIES && !this.blockedUntilMs.containsKey(cacheKey)) {
			long now = System.currentTimeMillis();
			this.blockedUntilMs.entrySet().removeIf(e -> e.getValue() <= now);
			if (this.blockedUntilMs.size() >= MAX_METADATA_ENTRIES) {
				Iterator<String> it = this.blockedUntilMs.keySet().iterator();
				if (it.hasNext()) {
					it.next();
					it.remove();
				}
			}
		}
		this.blockedUntilMs.put(cacheKey, untilMs);
	}

	private void putValidatedBounded(String cacheKey, long validatedAtMs) {
		if (this.lastValidatedAtMs.size() >= MAX_METADATA_ENTRIES && !this.lastValidatedAtMs.containsKey(cacheKey)) {
			long cutoff = validatedAtMs - REVALIDATE_INTERVAL_MS;
			this.lastValidatedAtMs.entrySet().removeIf(e -> e.getValue() <= cutoff);
			if (this.lastValidatedAtMs.size() >= MAX_METADATA_ENTRIES) {
				Iterator<String> it = this.lastValidatedAtMs.keySet().iterator();
				if (it.hasNext()) {
					it.next();
					it.remove();
				}
			}
		}
		this.lastValidatedAtMs.put(cacheKey, validatedAtMs);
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

	private void touchDiskFile(String cacheKey) {
		Path png = facePngPath(cacheKey);
		if (png != null && Files.isRegularFile(png)) {
			DiskCacheUtils.touchQuietly(png);
		}
	}

	private boolean writeDiskFiles(String cacheKey, byte[] pngBytes, @Nullable String etag, long generation) {
		Path dir = this.cacheDir;
		if (dir == null) {
			return this.cacheGeneration.get() == generation;
		}
		synchronized (this.diskIoLock) {
			if (this.cacheGeneration.get() != generation) {
				return false;
			}
			Path pngPath = dir.resolve(cacheKey + ".png");
			Path etagPath = dir.resolve(cacheKey + ".etag");
			try {
				DiskCacheUtils.writeAtomic(pngPath, pngBytes);
				if (etag != null && !etag.isBlank()) {
					DiskCacheUtils.writeAtomicString(etagPath, etag.trim());
				} else {
					Files.deleteIfExists(etagPath);
				}
				this.knownDiskKeys.add(cacheKey);
				if (this.knownDiskKeys.size() > MAX_DISK_CACHE_FILES
						|| this.writesSinceTrim.incrementAndGet() >= TRIM_INTERVAL_WRITES) {
					this.writesSinceTrim.set(0);
					List<String> evictedKeys = trimDiskCacheReturningDeletedKeys(dir, MAX_DISK_CACHE_FILES, pngPath);
					for (String evicted : evictedKeys) {
						this.knownDiskKeys.remove(evicted);
					}
				}
			} catch (IOException e) {
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to persist player face {}", cacheKey, e);
			}
			return this.cacheGeneration.get() == generation;
		}
	}

	private void deleteDiskFiles(String cacheKey) {
		this.knownDiskKeys.remove(cacheKey);
		Path png = facePngPath(cacheKey);
		Path etag = faceEtagPath(cacheKey);
		synchronized (this.diskIoLock) {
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
	}

	static void trimDiskCache(Path dir, int maxPngFiles) {
		trimDiskCacheReturningDeletedKeys(dir, maxPngFiles, null);
	}

	static List<String> trimDiskCacheReturningDeletedKeys(Path dir, int maxPngFiles, @Nullable Path keepPng) {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		List<PngFileEntry> pngEntries = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			List<Path> paths = files.toList();
			for (Path path : paths) {
				if (DiskCacheUtils.isTempFile(path) || !Files.isRegularFile(path)) {
					continue;
				}
				String name = path.getFileName().toString();
				if (!name.endsWith(".png")) {
					continue;
				}
				try {
					long mtime = Files.getLastModifiedTime(path).toMillis();
					pngEntries.add(new PngFileEntry(path, name.substring(0, name.length() - 4), mtime));
				} catch (IOException ignored) {
				}
			}
		} catch (IOException e) {
			return List.of();
		}
		if (pngEntries.size() <= maxPngFiles) {
			return List.of();
		}
		pngEntries.sort(Comparator.comparingLong(PngFileEntry::mtimeMs));
		int excess = pngEntries.size() - maxPngFiles;
		List<String> deletedKeys = new ArrayList<>(excess);
		for (PngFileEntry entry : pngEntries) {
			if (excess <= 0) {
				break;
			}
			if (keepPng != null && entry.path().equals(keepPng)) {
				continue;
			}
			try {
				boolean deleted = Files.deleteIfExists(entry.path());
				Files.deleteIfExists(dir.resolve(entry.key() + ".etag"));
				if (deleted) {
					deletedKeys.add(entry.key());
					excess--;
				}
			} catch (IOException ignored) {
			}
		}
		return deletedKeys;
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
