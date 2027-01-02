package ice.catrealmsync.emoji;

import cat.realm.gateway.api.Emoji;
import ice.catrealmcore.compat.GpuTextureLruCache;
import ice.catrealmcore.compat.McTextureHandle;
import ice.catrealmcore.compat.McTextureUtils;
import ice.catrealmcore.util.CatRealmHttp;
import ice.catrealmcore.util.DiskCacheUtils;
import ice.catrealmcore.util.GifDecoder;
import ice.catrealmsync.CatRealmSyncClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
 * Two-tier cache (disk + GPU LRU) for CatRealm Discord emojis and hover-animated GIFs.
 */
public final class EmojiImageCache {
	private static final int MAX_STATIC_EMOJI_PX = 64;
	private static final int MAX_STATIC_STICKER_PX = 128;
	private static final int MAX_GIF_FRAME_PX = 64;
	private static final int MAX_STATIC_GPU_ENTRIES = 256;
	private static final int MAX_DISK_CACHE_ENTRIES = 2000;
	private static final int MAX_ANIM_GPU_ENTRIES = 16;
	private static final int MAX_UPLOADS_PER_FRAME = 4;
	private static final long FAILURE_RETRY_COOLDOWN_MS = 60_000L;
	private static final int MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024;
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);

	private static final EmojiImageCache INSTANCE = new EmojiImageCache();

	public record StaticTexture(McTextureHandle texture, int width, int height) implements AutoCloseable {
		@Override
		public void close() {
			texture.close();
		}
	}

	public record AnimatedTexture(
			McTextureHandle texture,
			int frameWidth,
			int frameHeight,
			int cols,
			int rows,
			int frameCount,
			int[] frameDelaysMs,
			int totalDurationMs
	) implements AutoCloseable {
		public int frameIndexAt(long elapsedMs) {
			return GifDecoder.frameIndexAt(frameCount, frameDelaysMs, totalDurationMs, elapsedMs);
		}

		@Override
		public void close() {
			texture.close();
		}
	}

	private record PendingStaticUpload(long emojiId, long generation, GifDecoder.DecodedImage decoded) {
	}

	private record PendingAnimUpload(long emojiId, long generation, GifDecoder.DecodedSpriteSheet decoded) {
	}

	private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
			.getModContainer(CatRealmSyncClient.MOD_ID)
			.map(container -> container.getMetadata().getVersion().getFriendlyString())
			.orElse("unknown");

	private final Path diskCacheDir;
	private final ExecutorService workerPool;

	private final GpuTextureLruCache<Long, StaticTexture> staticGpuCache =
			new GpuTextureLruCache<>(MAX_STATIC_GPU_ENTRIES);
	private final GpuTextureLruCache<Long, AnimatedTexture> animGpuCache =
			new GpuTextureLruCache<>(MAX_ANIM_GPU_ENTRIES);

	private final Set<Long> inFlightStatic = ConcurrentHashMap.newKeySet();
	private final Set<Long> inFlightAnim = ConcurrentHashMap.newKeySet();
	private final Map<Long, Long> failedStaticUntil = new ConcurrentHashMap<>();
	private final Map<Long, Long> failedAnimUntil = new ConcurrentHashMap<>();

	private final ConcurrentLinkedQueue<PendingStaticUpload> pendingStaticUploads = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<PendingAnimUpload> pendingAnimUploads = new ConcurrentLinkedQueue<>();

	private final AtomicLong cacheGeneration = new AtomicLong();
	private final AtomicInteger diskTrimCounter = new AtomicInteger();
	private final AtomicBoolean trimmingDisk = new AtomicBoolean();
	private final AtomicInteger loggedErrors = new AtomicInteger();
	private final AtomicInteger cachedDiskFileCount = new AtomicInteger(-1);

	private volatile boolean shutdownRegistered;

	private EmojiImageCache() {
		this.diskCacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-sync")
				.resolve("emojis");
		this.workerPool = CatRealmHttp.newDaemonPool(6, "catrealm-emoji-loader");
	}

	public static EmojiImageCache get() {
		return INSTANCE;
	}

	public void init() {
		if (shutdownRegistered) {
			return;
		}
		shutdownRegistered = true;
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
	}

	/**
	 * Must be called on the render thread once per frame while the emoji picker is visible.
	 */
	public void processPendingUploads() {
		int uploaded = 0;
		while (uploaded < MAX_UPLOADS_PER_FRAME) {
			PendingAnimUpload anim = pendingAnimUploads.poll();
			if (anim != null) {
				if (uploadAnimatedOnRenderThread(anim)) {
					uploaded++;
				}
				continue;
			}
			PendingStaticUpload stat = pendingStaticUploads.poll();
			if (stat != null) {
				if (uploadStaticOnRenderThread(stat)) {
					uploaded++;
				}
				continue;
			}
			break;
		}
	}

	public @Nullable StaticTexture getOrRequestStatic(Emoji emoji) {
		long id = emoji.id();
		StaticTexture cached = staticGpuCache.get(id);
		if (cached != null) {
			return cached;
		}

		Long retryAt = failedStaticUntil.get(id);
		if (retryAt != null && System.currentTimeMillis() < retryAt) {
			return null;
		}

		if (inFlightStatic.add(id)) {
			long gen = cacheGeneration.get();
			URI imageUri = emoji.image();
			int maxDim = emoji.sticker() ? MAX_STATIC_STICKER_PX : MAX_STATIC_EMOJI_PX;
			workerPool.submit(() -> loadStaticAsync(id, imageUri, maxDim, gen));
		}
		return null;
	}

	public @Nullable AnimatedTexture getOrRequestAnimation(Emoji emoji) {
		URI animUri = emoji.animation();
		if (animUri == null || !EmojiChatHelper.isAllowedDiscordUri(animUri)) {
			return null;
		}
		long id = emoji.id();
		AnimatedTexture cached = animGpuCache.get(id);
		if (cached != null) {
			return cached;
		}

		Long retryAt = failedAnimUntil.get(id);
		if (retryAt != null && System.currentTimeMillis() < retryAt) {
			return null;
		}

		if (inFlightAnim.add(id)) {
			long gen = cacheGeneration.get();
			workerPool.submit(() -> loadAnimationAsync(id, animUri, gen));
		}
		return null;
	}

	public boolean isStaticFailed(long id) {
		Long retryAt = failedStaticUntil.get(id);
		return retryAt != null && System.currentTimeMillis() < retryAt;
	}

	public int getLoadedGpuTextureCount() {
		return staticGpuCache.size() + animGpuCache.size();
	}

	public int getDiskCacheFileCount() {
		int cached = cachedDiskFileCount.get();
		if (cached >= 0) {
			return cached;
		}
		int counted = DiskCacheUtils.countRegularFiles(diskCacheDir);
		cachedDiskFileCount.compareAndSet(-1, counted);
		return counted;
	}

	public void clearGpuCache() {
		Minecraft.getInstance().execute(this::clearGpuCacheOnRenderThread);
	}

	public int clearAllCaches() {
		invalidateInMemoryState();
		int deleted = DiskCacheUtils.clearDirectory(diskCacheDir);
		cachedDiskFileCount.set(0);
		return deleted;
	}

	/**
	 * Immediately clears in-memory/GPU caches and deletes disk cache files asynchronously on the worker pool,
	 * invoking {@code onComplete} on the Minecraft client thread with the number of deleted files.
	 */
	public void clearAllCachesAsync(Consumer<Integer> onComplete) {
		invalidateInMemoryState();
		workerPool.submit(() -> {
			int deleted = DiskCacheUtils.clearDirectory(diskCacheDir);
			cachedDiskFileCount.set(0);
			Minecraft.getInstance().execute(() -> onComplete.accept(deleted));
		});
	}

	private void invalidateInMemoryState() {
		cacheGeneration.incrementAndGet();
		failedStaticUntil.clear();
		failedAnimUntil.clear();
		inFlightStatic.clear();
		inFlightAnim.clear();
		clearGpuCache();
	}

	private void shutdown() {
		clearGpuCacheOnRenderThread();
		workerPool.shutdownNow();
	}

	private void clearGpuCacheOnRenderThread() {
		cacheGeneration.incrementAndGet();
		pendingStaticUploads.clear();
		pendingAnimUploads.clear();
		inFlightStatic.clear();
		inFlightAnim.clear();
		staticGpuCache.clear();
		animGpuCache.clear();
	}

	private void loadStaticAsync(long id, URI originalUri, int maxDim, long gen) {
		boolean handedOff = false;
		try {
			if (cacheGeneration.get() != gen) {
				return;
			}
			Path diskFile = diskCacheDir.resolve("static_" + id + ".img");
			byte[] bytes = readDiskCache(diskFile);
			if (bytes == null) {
				URI sizedUri = EmojiChatHelper.withThumbnailSize(originalUri, maxDim);
				bytes = downloadBytes(sizedUri);
				if (bytes == null && !sizedUri.equals(originalUri)) {
					bytes = downloadBytes(originalUri);
				}
				if (bytes != null && cacheGeneration.get() == gen) {
					writeDiskCache(diskFile, bytes, gen);
				}
			}

			if (cacheGeneration.get() != gen) {
				return;
			}
			if (bytes == null) {
				failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, maxDim);
			if (decoded == null) {
				if (Files.deleteIfExists(diskFile)) {
					adjustCachedDiskCount(-1);
				}
				failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				logLoadFailure("Failed to decode static image for emoji " + id + " (" + originalUri + ")");
				return;
			}

			if (cacheGeneration.get() != gen) {
				return;
			}
			failedStaticUntil.remove(id);
			pendingStaticUploads.offer(new PendingStaticUpload(id, gen, decoded));
			handedOff = true;
		} catch (Exception e) {
			if (cacheGeneration.get() == gen) {
				failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			}
			logLoadFailure("Failed to load static emoji " + id + " (" + originalUri + "): " + e.getClass().getSimpleName() + " " + e.getMessage());
		} finally {
			if (!handedOff && cacheGeneration.get() == gen) {
				inFlightStatic.remove(id);
			}
		}
	}

	private void loadAnimationAsync(long id, URI originalUri, long gen) {
		boolean handedOff = false;
		try {
			if (cacheGeneration.get() != gen) {
				return;
			}
			Path diskFile = diskCacheDir.resolve("anim_" + id + ".gif");
			byte[] bytes = readDiskCache(diskFile);
			if (bytes == null) {
				URI sizedUri = EmojiChatHelper.withThumbnailSize(originalUri, MAX_GIF_FRAME_PX);
				bytes = downloadBytes(sizedUri);
				if (bytes == null && !sizedUri.equals(originalUri)) {
					bytes = downloadBytes(originalUri);
				}
				if (bytes != null && cacheGeneration.get() == gen) {
					writeDiskCache(diskFile, bytes, gen);
				}
			}

			if (cacheGeneration.get() != gen) {
				return;
			}
			if (bytes == null) {
				failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			GifDecoder.DecodedSpriteSheet decoded = GifDecoder.decodeAnimatedGif(bytes, MAX_GIF_FRAME_PX);
			if (decoded == null) {
				if (Files.deleteIfExists(diskFile)) {
					adjustCachedDiskCount(-1);
				}
				failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			if (cacheGeneration.get() != gen) {
				return;
			}
			failedAnimUntil.remove(id);
			pendingAnimUploads.offer(new PendingAnimUpload(id, gen, decoded));
			handedOff = true;
		} catch (Exception e) {
			if (cacheGeneration.get() == gen) {
				failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			}
			CatRealmSyncClient.LOGGER.debug("[CRAdd] Failed to load animated emoji {}: {}", id, e.getMessage());
		} finally {
			if (!handedOff && cacheGeneration.get() == gen) {
				inFlightAnim.remove(id);
			}
		}
	}

	private boolean uploadStaticOnRenderThread(PendingStaticUpload pending) {
		try {
			if (pending.generation() != cacheGeneration.get()) {
				return false;
			}
			if (staticGpuCache.containsKey(pending.emojiId())) {
				return false;
			}
			GifDecoder.DecodedImage img = pending.decoded();
			McTextureHandle texture = McTextureUtils.fromArgbPixels(
					"catrealm_emoji_" + pending.emojiId(),
					img.width(),
					img.height(),
					img.argbPixels(),
					false
			);
			staticGpuCache.put(pending.emojiId(), new StaticTexture(texture, img.width(), img.height()));
			return true;
		} finally {
			if (pending.generation() == cacheGeneration.get()) {
				inFlightStatic.remove(pending.emojiId());
			}
		}
	}

	private boolean uploadAnimatedOnRenderThread(PendingAnimUpload pending) {
		try {
			if (pending.generation() != cacheGeneration.get()) {
				return false;
			}
			if (animGpuCache.containsKey(pending.emojiId())) {
				return false;
			}
			GifDecoder.DecodedSpriteSheet sheet = pending.decoded();
			McTextureHandle texture = McTextureUtils.fromArgbPixels(
					"catrealm_emoji_anim_" + pending.emojiId(),
					sheet.sheetWidth(),
					sheet.sheetHeight(),
					sheet.argbPixels(),
					false
			);
			animGpuCache.put(pending.emojiId(), new AnimatedTexture(
					texture,
					sheet.frameWidth(),
					sheet.frameHeight(),
					sheet.cols(),
					sheet.rows(),
					sheet.frameCount(),
					sheet.frameDelaysMs(),
					sheet.totalDurationMs()
			));
			return true;
		} finally {
			if (pending.generation() == cacheGeneration.get()) {
				inFlightAnim.remove(pending.emojiId());
			}
		}
	}

	private byte @Nullable [] downloadBytes(URI uri) {
		if (!EmojiChatHelper.isAllowedDiscordUri(uri)) {
			return null;
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.GET()
					.timeout(REQUEST_TIMEOUT)
					.header("User-Agent", USER_AGENT)
					.build();
			HttpResponse<InputStream> response = CatRealmHttp.client()
					.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream bodyStream = response.body()) {
				if (!EmojiChatHelper.isAllowedDiscordUri(response.uri())) {
					logLoadFailure("Blocked redirect to non-Discord host: " + response.uri());
					return null;
				}
				if (response.statusCode() < 200 || response.statusCode() >= 300) {
					logLoadFailure("HTTP " + response.statusCode() + " fetching " + uri);
					return null;
				}
				if (CatRealmHttp.exceedsContentLength(response, MAX_DOWNLOAD_BYTES)) {
					logLoadFailure("Response exceeds max size fetching " + uri);
					return null;
				}
				byte[] body = CatRealmHttp.readBoundedBytes(bodyStream, MAX_DOWNLOAD_BYTES);
				if (body == null || body.length == 0) {
					logLoadFailure("Invalid response body size fetching " + uri);
					return null;
				}
				return body;
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			logLoadFailure("HTTP error fetching " + uri + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
			return null;
		}
	}

	private void logLoadFailure(String message) {
		if (loggedErrors.getAndIncrement() < 10) {
			CatRealmSyncClient.LOGGER.warn("[CRAdd] {}", message);
		} else {
			CatRealmSyncClient.LOGGER.debug("[CRAdd] {}", message);
		}
	}

	private byte @Nullable [] readDiskCache(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > MAX_DOWNLOAD_BYTES) {
				if (Files.deleteIfExists(file)) {
					adjustCachedDiskCount(-1);
				}
				return null;
			}
			byte[] bytes = Files.readAllBytes(file);
			DiskCacheUtils.touchQuietly(file);
			return bytes;
		} catch (IOException e) {
			return null;
		}
	}

	private void writeDiskCache(Path file, byte[] bytes, long gen) {
		if (cacheGeneration.get() != gen) {
			return;
		}
		boolean existed = Files.isRegularFile(file);
		try {
			DiskCacheUtils.writeAtomic(file, bytes);
			if (!existed) {
				adjustCachedDiskCount(1);
			}
			if ((diskTrimCounter.incrementAndGet() % 32) == 0) {
				trimDiskCacheIfNeeded(file);
			}
		} catch (IOException ignored) {
			// Best-effort disk cache write
		}
	}

	private void trimDiskCacheIfNeeded(@Nullable Path keepFile) {
		if (!trimmingDisk.compareAndSet(false, true)) {
			return;
		}
		try {
			List<Path> deleted = DiskCacheUtils.trimByFileCount(diskCacheDir, MAX_DISK_CACHE_ENTRIES, keepFile);
			if (!deleted.isEmpty()) {
				adjustCachedDiskCount(-deleted.size());
			}
		} finally {
			trimmingDisk.set(false);
		}
	}

	private void adjustCachedDiskCount(int delta) {
		cachedDiskFileCount.updateAndGet(current -> current >= 0 ? Math.max(0, current + delta) : current);
	}
}
