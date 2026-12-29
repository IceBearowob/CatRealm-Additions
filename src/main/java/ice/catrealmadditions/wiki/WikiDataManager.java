package ice.catrealmadditions.wiki;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.GifDecoder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Manages CatRealm Wiki index syncing (remote JSON + disk cache + bundled fallback)
 * and disk-cached H.264 Baseline MP4 skill preview downloads.
 */
public final class WikiDataManager {
	private static final String BUNDLED_INDEX_RESOURCE = "/assets/catrealm-additions/wiki-items.json";
	private static final String BUNDLED_FAVICON_RESOURCE = "/assets/catrealm-additions/wiki-favicon.png";
	static final String WIKI_FAVICON_PATH = "/images/favicon.png";
	private static final URI REMOTE_INDEX_URI = URI.create(WikiData.DEFAULT_BASE_URL + "/api/wiki-items.json");
	private static final int MAX_INDEX_BYTES = 2 * 1024 * 1024;
	static final int MAX_MP4_BYTES = 4 * 1024 * 1024;
	static final long MAX_MP4_CACHE_TOTAL_BYTES = 64L * 1024 * 1024;
	private static final int MAX_IMAGE_BYTES = 1024 * 1024;
	private static final int MAX_IMAGE_DIMENSION = 192;
	private static final int MAX_IMAGE_GPU_ENTRIES = 96;
	private static final int MAX_IMAGE_UPLOADS_PER_FRAME = 6;
	static final int MAX_IMAGE_DISK_CACHE_FILES = 512;
	private static final Duration INDEX_HTTP_TIMEOUT = Duration.ofSeconds(10);
	private static final Duration MP4_HTTP_TIMEOUT = Duration.ofSeconds(15);
	private static final Duration IMAGE_HTTP_TIMEOUT = Duration.ofSeconds(8);
	private static final long FAILURE_RETRY_COOLDOWN_MS = 60_000L;
	private static final long MIN_REMOTE_REFRESH_INTERVAL_MS = 60_000L;

	public record LoadedImage(TextureResources resources, int width, int height) implements AutoCloseable {
		@Override
		public void close() {
			resources.close();
		}
	}

	private record PendingImageUpload(String relativePath, GifDecoder.DecodedImage decoded) {
	}

	private static final class Holder {
		private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
				.getModContainer(CatRealmAdditionsClient.MOD_ID)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("unknown");
		private static final WikiDataManager INSTANCE = new WikiDataManager();
	}

	private record ReadyMp4(Path path, int acceptedExpectedBytes) {
	}

	record ConditionalDownload(boolean notModified, byte @Nullable [] body, @Nullable String etag) {
	}

	private final Path cacheDir;
	private final Path indexCacheFile;
	private final Path indexEtagFile;
	private final Path mp4CacheDir;
	private final Path imageCacheDir;
	private final HttpClient httpClient;
	private final ExecutorService workerPool;

	private enum IndexSourceKind {
		UNLOADED("gui.catrealm-additions.wiki.source.unloaded"),
		BUNDLED("gui.catrealm-additions.wiki.source.bundled"),
		CACHED("gui.catrealm-additions.wiki.source.cached"),
		ONLINE("gui.catrealm-additions.wiki.source.online");

		private final String translationKey;

		IndexSourceKind(String translationKey) {
			this.translationKey = translationKey;
		}
	}

	private volatile WikiData.WikiIndex currentIndex = WikiData.WikiIndex.EMPTY;
	private volatile IndexSourceKind indexSourceKind = IndexSourceKind.UNLOADED;
	private volatile String indexSourceVersion = "";
	private volatile @Nullable String cachedIndexEtag;
	private volatile long lastRefreshAttemptMs;
	private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
	private final AtomicInteger imageDiskTrimCounter = new AtomicInteger(0);
	private volatile boolean initialized;

	private final Map<String, ReadyMp4> readyMp4Paths = new ConcurrentHashMap<>();
	private final Set<String> inFlightMp4s = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedMp4Until = new ConcurrentHashMap<>();

	private final Map<String, LoadedImage> imageGpuCache = new LinkedHashMap<>(64, 0.75f, true);
	private final ConcurrentLinkedQueue<PendingImageUpload> pendingImageUploads = new ConcurrentLinkedQueue<>();
	private final Set<String> inFlightImages = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedImageUntil = new ConcurrentHashMap<>();

	private WikiDataManager() {
		this.cacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-additions")
				.resolve("wiki");
		this.indexCacheFile = cacheDir.resolve("wiki-items.json");
		this.indexEtagFile = cacheDir.resolve("wiki-items.etag");
		this.mp4CacheDir = cacheDir.resolve("magic_mp4");
		this.imageCacheDir = cacheDir.resolve("images");
		this.workerPool = Executors.newFixedThreadPool(4, runnable -> {
			Thread t = new Thread(runnable, "catrealm-wiki-loader");
			t.setDaemon(true);
			return t;
		});
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(6))
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();
	}

	public static WikiDataManager get() {
		return Holder.INSTANCE;
	}

	public void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			clearImageGpuCache();
			workerPool.shutdownNow();
		});
		loadLocalIndex();
		if (CatRealmConfig.get().wiki.enabled) {
			refreshIndexAsync(false);
		}
	}

	public WikiData.WikiIndex getIndex() {
		return currentIndex;
	}

	public String getIndexSource() {
		IndexSourceKind kind = this.indexSourceKind;
		String version = this.indexSourceVersion;
		if (kind == IndexSourceKind.UNLOADED || version.isEmpty()) {
			return Component.translatable(kind.translationKey).getString();
		}
		return Component.translatable(kind.translationKey).getString() + " (" + version + ")";
	}

	private void setIndexSource(IndexSourceKind kind, String version) {
		this.indexSourceKind = kind;
		this.indexSourceVersion = version != null ? version : "";
	}

	public void refreshIndexAsync(boolean force) {
		long now = System.currentTimeMillis();
		if (!force && now - lastRefreshAttemptMs < MIN_REMOTE_REFRESH_INTERVAL_MS) {
			return;
		}
		if (!refreshInFlight.compareAndSet(false, true)) {
			return;
		}
		lastRefreshAttemptMs = now;
		workerPool.submit(() -> {
			try {
				String etagToSend = (!currentIndex.isEmpty() && Files.isRegularFile(indexCacheFile))
						? cachedIndexEtag
						: null;
				ConditionalDownload result = downloadBytesConditional(
						REMOTE_INDEX_URI,
						etagToSend,
						MAX_INDEX_BYTES,
						INDEX_HTTP_TIMEOUT
				);
				if (result == null) {
					return;
				}
				if (result.notModified()) {
					if (result.etag() != null && !result.etag().equals(cachedIndexEtag)) {
						cachedIndexEtag = result.etag();
						writeDiskAtomic(indexEtagFile, result.etag().getBytes(StandardCharsets.UTF_8));
					}
					if (!currentIndex.isEmpty()) {
						setIndexSource(IndexSourceKind.ONLINE, currentIndex.dataVersion());
					}
					CatRealmAdditionsClient.LOGGER.debug(
							"[CRAdd] Wiki index unchanged (304 Not Modified, {}).",
							currentIndex.dataVersion()
					);
					return;
				}
				byte[] bytes = result.body();
				if (bytes == null) {
					return;
				}
				String json = new String(bytes, StandardCharsets.UTF_8);
				WikiData.WikiIndex parsed = WikiData.parse(json);
				if (parsed.isEmpty() || parsed.schemaVersion() < WikiData.MIN_SCHEMA_VERSION) {
					return;
				}
				currentIndex = parsed;
				setIndexSource(IndexSourceKind.ONLINE, parsed.dataVersion());
				writeDiskAtomic(indexCacheFile, bytes);
				if (result.etag() != null) {
					cachedIndexEtag = result.etag();
					writeDiskAtomic(indexEtagFile, result.etag().getBytes(StandardCharsets.UTF_8));
				}
				CatRealmAdditionsClient.LOGGER.info(
						"[CRAdd] Wiki index synced ({}): {} magic weapons, {} items, {} creatures.",
						parsed.dataVersion(),
						parsed.magicWeapons().size(),
						parsed.items().size(),
						parsed.creatures().size()
				);
			} catch (Exception e) {
				CatRealmAdditionsClient.LOGGER.debug("[CRAdd] Remote wiki index refresh failed: {}", e.getMessage());
			} finally {
				refreshInFlight.set(false);
			}
		});
	}

	public @Nullable Path getOrRequestSkillMp4(WikiData.MagicSkill skill, String baseUrl) {
		String key = skill.key();
		if (key.isBlank() || !skill.hasBaselineMp4()) {
			return null;
		}
		int expectedBytes = skill.previewMeta() != null ? skill.previewMeta().bytes() : 0;
		ReadyMp4 cached = readyMp4Paths.get(key);
		if (cached != null) {
			if (cached.acceptedExpectedBytes() == expectedBytes && Files.isRegularFile(cached.path())) {
				return cached.path();
			}
			readyMp4Paths.remove(key, cached);
		}

		Path diskFile = mp4CacheDir.resolve(sanitizeFileKey(key) + ".mp4");
		if (isValidCachedMp4(diskFile, expectedBytes)) {
			touchQuietly(diskFile);
			readyMp4Paths.put(key, new ReadyMp4(diskFile, expectedBytes));
			failedMp4Until.remove(key);
			return diskFile;
		}

		if (isSkillMp4Failed(key)) {
			return null;
		}

		URI uri = WikiData.resolveWikiUri(baseUrl, skill.previewMp4());
		if (uri == null) {
			return null;
		}

		if (inFlightMp4s.add(key)) {
			workerPool.submit(() -> downloadSkillMp4Sync(key, uri, diskFile, expectedBytes));
		}
		return null;
	}

	public boolean isSkillMp4Failed(String skillKey) {
		Long retryAt = failedMp4Until.get(skillKey);
		return retryAt != null && System.currentTimeMillis() < retryAt;
	}

	public void markSkillMp4Failed(String skillKey, boolean deleteCachedFile) {
		if (skillKey == null || skillKey.isBlank()) {
			return;
		}
		failedMp4Until.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
		readyMp4Paths.remove(skillKey);
		if (deleteCachedFile) {
			try {
				Files.deleteIfExists(mp4CacheDir.resolve(sanitizeFileKey(skillKey) + ".mp4"));
			} catch (IOException ignored) {
			}
		}
	}

	public @Nullable LoadedImage getOrRequestImage(@Nullable String relativePath, String baseUrl) {
		if (relativePath == null || relativePath.isBlank()) {
			return null;
		}
		LoadedImage cached = imageGpuCache.get(relativePath);
		if (cached != null) {
			return cached;
		}
		Long retryAt = failedImageUntil.get(relativePath);
		if (retryAt != null && System.currentTimeMillis() < retryAt) {
			return null;
		}
		URI uri = WikiData.resolveWikiUri(baseUrl, relativePath);
		if (uri == null) {
			return null;
		}
		if (inFlightImages.add(relativePath)) {
			workerPool.submit(() -> loadImageSync(relativePath, uri));
		}
		return null;
	}

	public void processPendingImageUploads() {
		int uploaded = 0;
		PendingImageUpload pending;
		while (uploaded < MAX_IMAGE_UPLOADS_PER_FRAME && (pending = pendingImageUploads.poll()) != null) {
			uploadImageOnRenderThread(pending);
			uploaded++;
		}
	}

	private void loadImageSync(String relativePath, URI uri) {
		try {
			Path diskFile = imageCacheDir.resolve(sanitizeFileKey(relativePath) + ".png");
			byte[] bytes = null;
			if (WIKI_FAVICON_PATH.equals(relativePath)) {
				try (InputStream in = WikiDataManager.class.getResourceAsStream(BUNDLED_FAVICON_RESOURCE)) {
					if (in != null) {
						bytes = in.readAllBytes();
					}
				}
			}
			if (bytes == null && Files.isRegularFile(diskFile)) {
				long size = Files.size(diskFile);
				if (size > 0 && size <= MAX_IMAGE_BYTES) {
					bytes = Files.readAllBytes(diskFile);
					touchQuietly(diskFile);
				}
			}
			if (bytes == null) {
				bytes = downloadBytes(uri, MAX_IMAGE_BYTES, IMAGE_HTTP_TIMEOUT);
				if (bytes != null) {
					writeDiskAtomic(diskFile, bytes);
					if ((imageDiskTrimCounter.incrementAndGet() % 32) == 0) {
						trimImageDiskCache(imageCacheDir, MAX_IMAGE_DISK_CACHE_FILES, diskFile);
					}
				}
			}
			if (bytes == null) {
				failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}
			GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, MAX_IMAGE_DIMENSION);
			if (decoded == null) {
				try {
					Files.deleteIfExists(diskFile);
				} catch (IOException ignored) {
				}
				failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}
			failedImageUntil.remove(relativePath);
			pendingImageUploads.offer(new PendingImageUpload(relativePath, decoded));
		} catch (Exception e) {
			failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
		} finally {
			inFlightImages.remove(relativePath);
		}
	}

	private void uploadImageOnRenderThread(PendingImageUpload pending) {
		if (imageGpuCache.containsKey(pending.relativePath())) {
			return;
		}
		GifDecoder.DecodedImage img = pending.decoded();
		FilterMode filter = pending.relativePath().startsWith("/textures/") ? FilterMode.NEAREST : FilterMode.LINEAR;
		GpuSampler sampler = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				filter,
				filter,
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
			String label = "catrealm_wiki_img_" + sanitizeFileKey(pending.relativePath());
			TextureResources resources = TextureResources.from2dImage(() -> label, nativeImage, sampler);
			imageGpuCache.put(pending.relativePath(), new LoadedImage(resources, img.width(), img.height()));
			trimImageGpuCache();
		}
	}

	private void trimImageGpuCache() {
		Iterator<Map.Entry<String, LoadedImage>> it = imageGpuCache.entrySet().iterator();
		while (imageGpuCache.size() > MAX_IMAGE_GPU_ENTRIES && it.hasNext()) {
			Map.Entry<String, LoadedImage> eldest = it.next();
			eldest.getValue().close();
			it.remove();
		}
	}

	private void clearImageGpuCache() {
		pendingImageUploads.clear();
		for (LoadedImage img : imageGpuCache.values()) {
			img.close();
		}
		imageGpuCache.clear();
	}

	public int clearCaches() {
		failedMp4Until.clear();
		readyMp4Paths.clear();
		inFlightMp4s.clear();
		failedImageUntil.clear();
		inFlightImages.clear();
		pendingImageUploads.clear();
		if (!imageGpuCache.isEmpty()) {
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				client.execute(this::clearImageGpuCache);
			}
		}
		int deleted = deleteFilesInDir(mp4CacheDir);
		deleted += deleteFilesInDir(imageCacheDir);
		cachedIndexEtag = null;
		try {
			if (Files.deleteIfExists(indexCacheFile)) {
				deleted++;
			}
			if (Files.deleteIfExists(indexEtagFile)) {
				deleted++;
			}
		} catch (IOException ignored) {
		}
		loadBundledFallback();
		return deleted;
	}

	private void loadLocalIndex() {
		// Load bundled snapshot first so tooltips work immediately even before network/cache
		loadBundledFallback();
		cachedIndexEtag = null;
		if (Files.isRegularFile(indexCacheFile)) {
			try {
				long size = Files.size(indexCacheFile);
				if (size > 0 && size <= MAX_INDEX_BYTES) {
					String json = Files.readString(indexCacheFile, StandardCharsets.UTF_8);
					WikiData.WikiIndex cached = WikiData.parse(json);
					if (!cached.isEmpty() && cached.schemaVersion() >= WikiData.MIN_SCHEMA_VERSION) {
						currentIndex = cached;
						setIndexSource(IndexSourceKind.CACHED, cached.dataVersion());
						cachedIndexEtag = readEtagFile(indexEtagFile);
					}
				}
			} catch (Exception e) {
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to read cached wiki index, using bundled snapshot.", e);
			}
		}
	}

	private void loadBundledFallback() {
		try (InputStream in = WikiDataManager.class.getResourceAsStream(BUNDLED_INDEX_RESOURCE)) {
			if (in == null) {
				return;
			}
			String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			WikiData.WikiIndex bundled = WikiData.parse(json);
			if (!bundled.isEmpty()) {
				currentIndex = bundled;
				setIndexSource(IndexSourceKind.BUNDLED, bundled.dataVersion());
			}
		} catch (Exception e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to load bundled wiki index.", e);
		}
	}

	private void downloadSkillMp4Sync(String skillKey, URI uri, Path diskFile, int expectedBytes) {
		try {
			byte[] bytes = downloadBytes(uri, MAX_MP4_BYTES, MP4_HTTP_TIMEOUT);
			if (bytes == null) {
				failedMp4Until.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}
			if (expectedBytes > 0 && bytes.length != expectedBytes) {
				CatRealmAdditionsClient.LOGGER.debug(
						"[CRAdd] MP4 size mismatch for {} (expected {}, got {}), keeping downloaded payload.",
						skillKey,
						expectedBytes,
						bytes.length
				);
			}
			writeDiskAtomic(diskFile, bytes);
			trimMp4DiskCache(mp4CacheDir, MAX_MP4_CACHE_TOTAL_BYTES, diskFile);
			readyMp4Paths.put(skillKey, new ReadyMp4(diskFile, expectedBytes));
			failedMp4Until.remove(skillKey);
		} catch (Exception e) {
			failedMp4Until.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			CatRealmAdditionsClient.LOGGER.debug("[CRAdd] Failed to download wiki MP4 {}: {}", skillKey, e.getMessage());
		} finally {
			inFlightMp4s.remove(skillKey);
		}
	}

	private @Nullable ConditionalDownload downloadBytesConditional(
			URI uri,
			@Nullable String ifNoneMatch,
			int maxBytes,
			Duration timeout
	) {
		if (!WikiData.isAllowedWikiUri(uri)) {
			return null;
		}
		try {
			HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
					.GET()
					.timeout(timeout)
					.header("User-Agent", Holder.USER_AGENT);
			String cleanEtag = sanitizeEtag(ifNoneMatch);
			if (cleanEtag != null) {
				reqBuilder.header("If-None-Match", cleanEtag);
			}
			HttpResponse<byte[]> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofByteArray());
			if (!WikiData.isAllowedWikiUri(response.uri())) {
				return null;
			}
			String responseEtag = sanitizeEtag(response.headers().firstValue("ETag").orElse(null));
			if (response.statusCode() == 304) {
				return new ConditionalDownload(true, null, responseEtag);
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				return null;
			}
			byte[] body = response.body();
			if (body == null || body.length == 0 || body.length > maxBytes) {
				return null;
			}
			return new ConditionalDownload(false, body, responseEtag);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	private byte @Nullable [] downloadBytes(URI uri, int maxBytes, Duration timeout) {
		ConditionalDownload result = downloadBytesConditional(uri, null, maxBytes, timeout);
		return result != null ? result.body() : null;
	}

	static @Nullable String sanitizeEtag(@Nullable String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.trim();
		if (trimmed.isEmpty() || trimmed.length() > 256) {
			return null;
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c < 0x20 || c == 0x7F) {
				return null;
			}
		}
		return trimmed;
	}

	static @Nullable String readEtagFile(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > 512) {
				return null;
			}
			return sanitizeEtag(Files.readString(file, StandardCharsets.UTF_8));
		} catch (IOException e) {
			return null;
		}
	}

	static boolean writeDiskAtomic(Path file, byte[] bytes) {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			Files.createDirectories(file.getParent());
			Files.write(tmp, bytes);
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicError) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException ignored) {
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignoredCleanup) {
			}
			return false;
		}
	}

	static int trimImageDiskCache(Path dir, int maxFiles, @Nullable Path keepFile) {
		if (!Files.isDirectory(dir) || maxFiles <= 0) {
			return 0;
		}
		record CachedFile(Path path, long lastModifiedMs) {
		}
		List<CachedFile> files = new ArrayList<>();
		try (Stream<Path> stream = Files.list(dir)) {
			for (Path path : stream.filter(Files::isRegularFile).toList()) {
				if (path.getFileName().toString().endsWith(".tmp")) {
					continue;
				}
				try {
					files.add(new CachedFile(path, Files.getLastModifiedTime(path).toMillis()));
				} catch (IOException ignored) {
				}
			}
		} catch (IOException ignored) {
			return 0;
		}
		if (files.size() <= maxFiles) {
			return 0;
		}
		files.sort(Comparator.comparingLong(CachedFile::lastModifiedMs));
		int toDelete = files.size() - maxFiles;
		int removed = 0;
		for (CachedFile file : files) {
			if (removed >= toDelete) {
				break;
			}
			if (keepFile != null && file.path().equals(keepFile)) {
				continue;
			}
			try {
				if (Files.deleteIfExists(file.path())) {
					removed++;
				}
			} catch (IOException ignored) {
			}
		}
		return removed;
	}

	private static int deleteFilesInDir(Path dir) {
		if (!Files.isDirectory(dir)) {
			return 0;
		}
		int deleted = 0;
		try (Stream<Path> stream = Files.list(dir)) {
			List<Path> files = stream.filter(Files::isRegularFile).toList();
			for (Path file : files) {
				if (Files.deleteIfExists(file)) {
					deleted++;
				}
			}
		} catch (IOException ignored) {
		}
		return deleted;
	}

	static boolean isValidCachedMp4(Path file, int expectedBytes) {
		if (!Files.isRegularFile(file)) {
			return false;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > MAX_MP4_BYTES) {
				return false;
			}
			return expectedBytes <= 0 || size == expectedBytes;
		} catch (IOException e) {
			return false;
		}
	}

	static int trimMp4DiskCache(Path dir, long maxTotalBytes, @Nullable Path keepFile) {
		if (!Files.isDirectory(dir) || maxTotalBytes <= 0) {
			return 0;
		}
		record CachedFile(Path path, long size, long lastModifiedMs) {
		}
		List<CachedFile> files = new ArrayList<>();
		long total = 0L;
		try (Stream<Path> stream = Files.list(dir)) {
			for (Path path : stream.filter(Files::isRegularFile).toList()) {
				if (!path.getFileName().toString().endsWith(".mp4")) {
					continue;
				}
				try {
					long size = Files.size(path);
					long mtime = Files.getLastModifiedTime(path).toMillis();
					files.add(new CachedFile(path, size, mtime));
					total += size;
				} catch (IOException ignored) {
				}
			}
		} catch (IOException ignored) {
			return 0;
		}
		if (total <= maxTotalBytes) {
			return 0;
		}
		files.sort(Comparator.comparingLong(CachedFile::lastModifiedMs));
		int removed = 0;
		for (CachedFile file : files) {
			if (total <= maxTotalBytes) {
				break;
			}
			if (keepFile != null && file.path().equals(keepFile)) {
				continue;
			}
			try {
				if (Files.deleteIfExists(file.path())) {
					total -= file.size();
					removed++;
				}
			} catch (IOException ignored) {
			}
		}
		return removed;
	}

	private static void touchQuietly(Path file) {
		try {
			Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
		} catch (IOException ignored) {
		}
	}

	private static String sanitizeFileKey(String key) {
		return key.replaceAll("[^a-zA-Z0-9._-]", "_");
	}
}
