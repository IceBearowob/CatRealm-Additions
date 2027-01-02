package ice.catrealmwiki.wiki;

import ice.catrealmcore.compat.GpuTextureLruCache;
import ice.catrealmcore.compat.McTextureHandle;
import ice.catrealmcore.compat.McTextureUtils;
import ice.catrealmcore.util.CatRealmHttp;
import ice.catrealmcore.util.DiskCacheUtils;
import ice.catrealmcore.util.GifDecoder;
import ice.catrealmcore.util.JsonConfigIO;
import ice.catrealmwiki.CatRealmWikiClient;
import ice.catrealmwiki.config.CatRealmWikiConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Manages CatRealm Wiki index syncing (remote JSON + disk cache + bundled fallback)
 * and disk-cached H.264 Baseline MP4 skill preview downloads.
 */
public final class WikiDataManager {
	private static final String BUNDLED_INDEX_RESOURCE = "/assets/catrealm-wiki/wiki-items.json";
	private static final String BUNDLED_FAVICON_RESOURCE = "/assets/catrealm-wiki/wiki-favicon.png";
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
	private static final int CACHE_FILE_KEY_PREFIX_LEN = 48;
	private static final Duration INDEX_HTTP_TIMEOUT = Duration.ofSeconds(10);
	private static final Duration MP4_HTTP_TIMEOUT = Duration.ofSeconds(15);
	private static final Duration IMAGE_HTTP_TIMEOUT = Duration.ofSeconds(8);
	private static final long FAILURE_RETRY_COOLDOWN_MS = 60_000L;
	private static final long MIN_REMOTE_REFRESH_INTERVAL_MS = 60_000L;

	public record LoadedImage(McTextureHandle resources, int width, int height) implements AutoCloseable {
		@Override
		public void close() {
			resources.close();
		}
	}

	private record PendingImageUpload(String relativePath, GifDecoder.DecodedImage decoded, long generation) {
	}

	private static final class AcceptedMp4Size {
		int expectedBytes;
		int actualBytes;

		AcceptedMp4Size() {
		}

		AcceptedMp4Size(int expectedBytes, int actualBytes) {
			this.expectedBytes = expectedBytes;
			this.actualBytes = actualBytes;
		}
	}

	private static final class AcceptedMp4SizesFile {
		Map<String, AcceptedMp4Size> entries = new HashMap<>();
	}

	private static final class Holder {
		private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
				.getModContainer(CatRealmWikiClient.MOD_ID)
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
	private final Path mp4AcceptedSizesFile;
	private final Path imageCacheDir;
	private final ExecutorService workerPool;

	private enum IndexSourceKind {
		UNLOADED("gui.catrealm-wiki.wiki.source.unloaded"),
		BUNDLED("gui.catrealm-wiki.wiki.source.bundled"),
		CACHED("gui.catrealm-wiki.wiki.source.cached"),
		ONLINE("gui.catrealm-wiki.wiki.source.online");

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
	private final AtomicLong cacheGeneration = new AtomicLong(0);
	private volatile boolean initialized;

	private final Map<String, ReadyMp4> readyMp4Paths = new ConcurrentHashMap<>();
	private final Map<String, String> mp4FileNameToKey = new ConcurrentHashMap<>();
	private final Map<String, AcceptedMp4Size> acceptedMp4Sizes = new ConcurrentHashMap<>();
	private final Object mp4SizesIoLock = new Object();
	private final Set<String> inFlightMp4s = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedMp4Until = new ConcurrentHashMap<>();

	// Render-thread owned GPU texture cache
	private final GpuTextureLruCache<String, LoadedImage> imageGpuCache = new GpuTextureLruCache<>(MAX_IMAGE_GPU_ENTRIES);
	private final ConcurrentLinkedQueue<PendingImageUpload> pendingImageUploads = new ConcurrentLinkedQueue<>();
	private final Set<String> inFlightImages = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedImageUntil = new ConcurrentHashMap<>();

	private WikiDataManager() {
		this.cacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-wiki")
				.resolve("wiki");
		this.indexCacheFile = cacheDir.resolve("wiki-items.json");
		this.indexEtagFile = cacheDir.resolve("wiki-items.etag");
		this.mp4CacheDir = cacheDir.resolve("magic_mp4");
		this.mp4AcceptedSizesFile = cacheDir.resolve("mp4-accepted-sizes.json");
		this.imageCacheDir = cacheDir.resolve("images");
		this.workerPool = CatRealmHttp.newDaemonPool(4, "CatRealm-Wiki");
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
		if (CatRealmWikiConfig.get().enabled) {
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
		long generation = cacheGeneration.get();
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
				if (result == null || cacheGeneration.get() != generation) {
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
					CatRealmWikiClient.LOGGER.debug(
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
				if (cacheGeneration.get() != generation) {
					return;
				}
				currentIndex = parsed;
				setIndexSource(IndexSourceKind.ONLINE, parsed.dataVersion());
				writeDiskAtomic(indexCacheFile, bytes);
				if (result.etag() != null) {
					cachedIndexEtag = result.etag();
					writeDiskAtomic(indexEtagFile, result.etag().getBytes(StandardCharsets.UTF_8));
				}
				CatRealmWikiClient.LOGGER.info(
						"[CRAdd] Wiki index synced ({}): {} magic weapons, {} items, {} creatures.",
						parsed.dataVersion(),
						parsed.magicWeapons().size(),
						parsed.items().size(),
						parsed.creatures().size()
				);
			} catch (Exception e) {
				CatRealmWikiClient.LOGGER.debug("[CRAdd] Remote wiki index refresh failed: {}", e.getMessage());
			} finally {
				refreshInFlight.set(false);
			}
		});
	}

	/**
	 * Non-blocking render-thread lookup for a cached MP4 skill preview.
	 * Never performs disk I/O on the calling thread; cache checks and downloads run on {@code workerPool}.
	 */
	public @Nullable Path getOrRequestSkillMp4(WikiData.MagicSkill skill, String baseUrl) {
		String key = skill.key();
		if (key.isBlank() || !skill.hasBaselineMp4()) {
			return null;
		}
		int expectedBytes = skill.previewMeta() != null ? skill.previewMeta().bytes() : 0;
		ReadyMp4 cached = readyMp4Paths.get(key);
		if (cached != null) {
			if (cached.acceptedExpectedBytes() == expectedBytes) {
				return cached.path();
			}
			readyMp4Paths.remove(key, cached);
		}

		if (isSkillMp4Failed(key)) {
			return null;
		}

		URI uri = WikiData.resolveWikiUri(baseUrl, skill.previewMp4());
		if (uri == null) {
			return null;
		}

		long generation = cacheGeneration.get();
		if (inFlightMp4s.add(key)) {
			workerPool.submit(() -> loadOrDownloadSkillMp4Sync(key, uri, expectedBytes, generation));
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
		Path file = mp4CacheFile(skillKey);
		Path fileName = file.getFileName();
		if (fileName != null) {
			mp4FileNameToKey.remove(fileName.toString(), skillKey);
		}
		if (acceptedMp4Sizes.remove(skillKey) != null) {
			saveAcceptedMp4Sizes();
		}
		if (deleteCachedFile) {
			try {
				Files.deleteIfExists(file);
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
		long generation = cacheGeneration.get();
		if (inFlightImages.add(relativePath)) {
			workerPool.submit(() -> loadImageSync(relativePath, uri, generation));
		}
		return null;
	}

	public void processPendingImageUploads() {
		int uploaded = 0;
		PendingImageUpload pending;
		while (uploaded < MAX_IMAGE_UPLOADS_PER_FRAME && (pending = pendingImageUploads.poll()) != null) {
			boolean currentGen = pending.generation() == cacheGeneration.get();
			try {
				if (currentGen && uploadImageOnRenderThread(pending)) {
					uploaded++;
				}
			} finally {
				if (currentGen && pending.generation() == cacheGeneration.get()) {
					inFlightImages.remove(pending.relativePath());
				}
			}
		}
	}

	private void loadImageSync(String relativePath, URI uri, long generation) {
		boolean enqueued = false;
		try {
			if (cacheGeneration.get() != generation) {
				return;
			}
			Path diskFile = imageCacheDir.resolve(DiskCacheUtils.safeFileKey(relativePath, CACHE_FILE_KEY_PREFIX_LEN) + ".png");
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
					DiskCacheUtils.touchQuietly(diskFile);
				}
			}
			if (bytes == null) {
				bytes = downloadBytes(uri, MAX_IMAGE_BYTES, IMAGE_HTTP_TIMEOUT);
				if (bytes != null) {
					if (cacheGeneration.get() != generation) {
						return;
					}
					writeDiskAtomic(diskFile, bytes);
					if ((imageDiskTrimCounter.incrementAndGet() % 32) == 0) {
						DiskCacheUtils.trimByFileCount(imageCacheDir, MAX_IMAGE_DISK_CACHE_FILES, diskFile);
					}
				}
			}
			if (bytes == null) {
				if (cacheGeneration.get() == generation) {
					failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				}
				return;
			}
			GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, MAX_IMAGE_DIMENSION);
			if (decoded == null) {
				try {
					Files.deleteIfExists(diskFile);
				} catch (IOException ignored) {
				}
				if (cacheGeneration.get() == generation) {
					failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				}
				return;
			}
			if (cacheGeneration.get() != generation) {
				return;
			}
			failedImageUntil.remove(relativePath);
			pendingImageUploads.offer(new PendingImageUpload(relativePath, decoded, generation));
			enqueued = true;
		} catch (Exception e) {
			if (cacheGeneration.get() == generation) {
				failedImageUntil.put(relativePath, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			}
		} finally {
			if (!enqueued && cacheGeneration.get() == generation) {
				inFlightImages.remove(relativePath);
			}
		}
	}

	private boolean uploadImageOnRenderThread(PendingImageUpload pending) {
		if (pending.generation() != cacheGeneration.get()) {
			return false;
		}
		if (imageGpuCache.containsKey(pending.relativePath())) {
			return false;
		}
		GifDecoder.DecodedImage img = pending.decoded();
		boolean nearest = pending.relativePath().startsWith("/textures/");
		String label = "catrealm_wiki_img_" + DiskCacheUtils.safeFileKey(pending.relativePath(), CACHE_FILE_KEY_PREFIX_LEN);
		McTextureHandle resources = McTextureUtils.fromArgbPixels(
				label,
				img.width(),
				img.height(),
				img.argbPixels(),
				nearest
		);
		imageGpuCache.put(pending.relativePath(), new LoadedImage(resources, img.width(), img.height()));
		return true;
	}

	private void clearImageGpuCache() {
		pendingImageUploads.clear();
		imageGpuCache.clear();
	}

	private void clearInMemoryAndGpuCaches() {
		cacheGeneration.incrementAndGet();
		failedMp4Until.clear();
		readyMp4Paths.clear();
		mp4FileNameToKey.clear();
		acceptedMp4Sizes.clear();
		inFlightMp4s.clear();
		failedImageUntil.clear();
		inFlightImages.clear();
		pendingImageUploads.clear();
		cachedIndexEtag = null;

		Minecraft client = Minecraft.getInstance();
		if (client != null) {
			if (client.isSameThread()) {
				clearImageGpuCache();
			} else {
				client.execute(this::clearImageGpuCache);
			}
		}
	}

	private int clearDiskCachesAndReloadBundled() {
		int deleted = DiskCacheUtils.clearDirectory(mp4CacheDir);
		deleted += DiskCacheUtils.clearDirectory(imageCacheDir);
		try {
			if (Files.deleteIfExists(indexCacheFile)) {
				deleted++;
			}
			if (Files.deleteIfExists(indexEtagFile)) {
				deleted++;
			}
			Files.deleteIfExists(mp4AcceptedSizesFile);
		} catch (IOException ignored) {
		}
		loadBundledFallback();
		return deleted;
	}

	public int clearCaches() {
		clearInMemoryAndGpuCaches();
		return clearDiskCachesAndReloadBundled();
	}

	public void clearCachesAsync(Consumer<Integer> onComplete) {
		clearInMemoryAndGpuCaches();
		workerPool.submit(() -> {
			int deleted = clearDiskCachesAndReloadBundled();
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				client.execute(() -> onComplete.accept(deleted));
			} else {
				onComplete.accept(deleted);
			}
		});
	}

	private void loadLocalIndex() {
		cachedIndexEtag = null;
		loadAcceptedMp4Sizes();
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
						return;
					}
				}
			} catch (Exception e) {
				CatRealmWikiClient.LOGGER.warn("[CRAdd] Failed to read cached wiki index, using bundled snapshot.", e);
			}
		}
		loadBundledFallback();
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
			CatRealmWikiClient.LOGGER.warn("[CRAdd] Failed to load bundled wiki index.", e);
		}
	}

	private void loadOrDownloadSkillMp4Sync(String skillKey, URI uri, int expectedBytes, long generation) {
		try {
			if (cacheGeneration.get() != generation) {
				return;
			}
			Path diskFile = mp4CacheFile(skillKey);
			AcceptedMp4Size acceptedOverride = acceptedMp4Sizes.get(skillKey);
			int acceptedActualBytes = (acceptedOverride != null && acceptedOverride.expectedBytes == expectedBytes)
					? acceptedOverride.actualBytes
					: 0;
			if (isValidCachedMp4(diskFile, expectedBytes, acceptedActualBytes)) {
				DiskCacheUtils.touchQuietly(diskFile);
				if (cacheGeneration.get() == generation) {
					registerReadyMp4(skillKey, diskFile, expectedBytes);
					failedMp4Until.remove(skillKey);
				}
				return;
			}

			byte[] bytes = downloadBytes(uri, MAX_MP4_BYTES, MP4_HTTP_TIMEOUT);
			if (bytes == null) {
				if (cacheGeneration.get() == generation) {
					failedMp4Until.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				}
				return;
			}
			if (cacheGeneration.get() != generation) {
				return;
			}
			boolean sizeMismatch = expectedBytes > 0 && bytes.length != expectedBytes;
			if (sizeMismatch) {
				CatRealmWikiClient.LOGGER.debug(
						"[CRAdd] MP4 size mismatch for {} (expected {}, got {}), keeping downloaded payload.",
						skillKey,
						expectedBytes,
						bytes.length
				);
			}
			writeDiskAtomic(diskFile, bytes);
			List<Path> evicted = DiskCacheUtils.trimByMaxBytes(mp4CacheDir, MAX_MP4_CACHE_TOTAL_BYTES, diskFile);
			evictReadyMp4s(evicted);

			if (cacheGeneration.get() != generation) {
				try {
					Files.deleteIfExists(diskFile);
				} catch (IOException ignored) {
				}
				return;
			}
			if (sizeMismatch) {
				acceptedMp4Sizes.put(skillKey, new AcceptedMp4Size(expectedBytes, bytes.length));
				saveAcceptedMp4Sizes();
			} else if (acceptedMp4Sizes.remove(skillKey) != null) {
				saveAcceptedMp4Sizes();
			}
			registerReadyMp4(skillKey, diskFile, expectedBytes);
			failedMp4Until.remove(skillKey);
		} catch (Exception e) {
			if (cacheGeneration.get() == generation) {
				failedMp4Until.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			}
			CatRealmWikiClient.LOGGER.debug("[CRAdd] Failed to download wiki MP4 {}: {}", skillKey, e.getMessage());
		} finally {
			if (cacheGeneration.get() == generation) {
				inFlightMp4s.remove(skillKey);
			}
		}
	}

	private Path mp4CacheFile(String skillKey) {
		return mp4CacheDir.resolve(DiskCacheUtils.safeFileKey(skillKey, CACHE_FILE_KEY_PREFIX_LEN) + ".mp4");
	}

	private void registerReadyMp4(String skillKey, Path diskFile, int expectedBytes) {
		Path fileName = diskFile.getFileName();
		if (fileName != null) {
			mp4FileNameToKey.put(fileName.toString(), skillKey);
		}
		readyMp4Paths.put(skillKey, new ReadyMp4(diskFile, expectedBytes));
	}

	private void evictReadyMp4s(List<Path> deletedFiles) {
		if (deletedFiles.isEmpty()) {
			return;
		}
		boolean modifiedOverrides = false;
		for (Path deleted : deletedFiles) {
			Path fileName = deleted.getFileName();
			if (fileName == null) {
				continue;
			}
			String evictedKey = mp4FileNameToKey.remove(fileName.toString());
			if (evictedKey != null) {
				readyMp4Paths.remove(evictedKey);
				if (acceptedMp4Sizes.remove(evictedKey) != null) {
					modifiedOverrides = true;
				}
			}
		}
		if (modifiedOverrides) {
			saveAcceptedMp4Sizes();
		}
	}

	private void loadAcceptedMp4Sizes() {
		acceptedMp4Sizes.clear();
		if (!Files.isRegularFile(mp4AcceptedSizesFile)) {
			return;
		}
		try {
			AcceptedMp4SizesFile loaded = JsonConfigIO.read(mp4AcceptedSizesFile, AcceptedMp4SizesFile.class);
			if (loaded != null && loaded.entries != null) {
				for (Map.Entry<String, AcceptedMp4Size> entry : loaded.entries.entrySet()) {
					AcceptedMp4Size val = entry.getValue();
					if (entry.getKey() != null && val != null && val.actualBytes > 0 && val.actualBytes <= MAX_MP4_BYTES) {
						acceptedMp4Sizes.put(entry.getKey(), val);
					}
				}
			}
		} catch (Exception ignored) {
		}
	}

	private void saveAcceptedMp4Sizes() {
		synchronized (mp4SizesIoLock) {
			try {
				if (acceptedMp4Sizes.isEmpty()) {
					Files.deleteIfExists(mp4AcceptedSizesFile);
					return;
				}
				AcceptedMp4SizesFile payload = new AcceptedMp4SizesFile();
				payload.entries.putAll(acceptedMp4Sizes);
				JsonConfigIO.saveAtomicIfChanged(mp4AcceptedSizesFile, payload);
			} catch (IOException ignored) {
			}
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
			String cleanEtag = sanitizeEtag(ifNoneMatch);
			CatRealmHttp.DownloadResult result = CatRealmHttp.getBytes(
					uri,
					timeout,
					maxBytes,
					cleanEtag,
					Holder.USER_AGENT
			);
			String responseEtag = sanitizeEtag(result.etag());
			if (result.statusCode() == 304) {
				return new ConditionalDownload(true, null, responseEtag);
			}
			if (!result.isOk() || result.body() == null || result.body().length == 0) {
				return null;
			}
			return new ConditionalDownload(false, result.body(), responseEtag);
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
		try {
			DiskCacheUtils.writeAtomic(file, bytes);
			return true;
		} catch (IOException ignored) {
			return false;
		}
	}

	static int trimImageDiskCache(Path dir, int maxFiles, @Nullable Path keepFile) {
		if (maxFiles <= 0) {
			return 0;
		}
		return DiskCacheUtils.trimByFileCount(dir, maxFiles, keepFile).size();
	}

	static boolean isValidCachedMp4(Path file, int expectedBytes) {
		return isValidCachedMp4(file, expectedBytes, 0);
	}

	static boolean isValidCachedMp4(Path file, int expectedBytes, int acceptedActualBytes) {
		if (!Files.isRegularFile(file)) {
			return false;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > MAX_MP4_BYTES) {
				return false;
			}
			if (expectedBytes <= 0 || size == expectedBytes) {
				return true;
			}
			return acceptedActualBytes > 0 && size == acceptedActualBytes;
		} catch (IOException e) {
			return false;
		}
	}

	static int trimMp4DiskCache(Path dir, long maxTotalBytes, @Nullable Path keepFile) {
		if (maxTotalBytes <= 0) {
			return 0;
		}
		return DiskCacheUtils.trimByMaxBytes(dir, maxTotalBytes, keepFile).size();
	}
}
