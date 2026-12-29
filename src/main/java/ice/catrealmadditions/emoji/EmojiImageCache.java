package ice.catrealmadditions.emoji;

import cat.realm.gateway.api.Emoji;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import ice.catrealmadditions.CatRealmAdditionsClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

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

	private static final EmojiImageCache INSTANCE = new EmojiImageCache();

	public record StaticTexture(TextureResources resources, int width, int height) {
		void close() {
			resources.close();
		}
	}

	public record AnimatedTexture(
			TextureResources resources,
			int frameWidth,
			int frameHeight,
			int cols,
			int rows,
			int frameCount,
			int[] frameDelaysMs,
			int totalDurationMs
	) {
		public int frameIndexAt(long elapsedMs) {
			return GifDecoder.frameIndexAt(frameCount, frameDelaysMs, totalDurationMs, elapsedMs);
		}

		void close() {
			resources.close();
		}
	}

	private record PendingStaticUpload(long emojiId, GifDecoder.DecodedImage decoded) {
	}

	private record PendingAnimUpload(long emojiId, GifDecoder.DecodedSpriteSheet decoded) {
	}

	private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
			.getModContainer(CatRealmAdditionsClient.MOD_ID)
			.map(container -> container.getMetadata().getVersion().getFriendlyString())
			.orElse("unknown");

	private final Path diskCacheDir;
	private final HttpClient httpClient;
	private final ExecutorService workerPool;

	private final LinkedHashMap<Long, StaticTexture> staticGpuCache = new LinkedHashMap<>(64, 0.75f, true);
	private final LinkedHashMap<Long, AnimatedTexture> animGpuCache = new LinkedHashMap<>(16, 0.75f, true);

	private final Set<Long> inFlightStatic = ConcurrentHashMap.newKeySet();
	private final Set<Long> inFlightAnim = ConcurrentHashMap.newKeySet();
	private final Map<Long, Long> failedStaticUntil = new ConcurrentHashMap<>();
	private final Map<Long, Long> failedAnimUntil = new ConcurrentHashMap<>();

	private final ConcurrentLinkedQueue<PendingStaticUpload> pendingStaticUploads = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<PendingAnimUpload> pendingAnimUploads = new ConcurrentLinkedQueue<>();

	private volatile boolean shutdownRegistered;
	private volatile int diskTrimCounter;
	private int loggedErrors;

	private EmojiImageCache() {
		this.diskCacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-additions")
				.resolve("emojis");
		this.workerPool = Executors.newFixedThreadPool(6, runnable -> {
			Thread t = new Thread(runnable, "catrealm-emoji-loader");
			t.setDaemon(true);
			return t;
		});
		// Do NOT share workerPool with HttpClient: blocking send() on workerPool would starve HttpClient callbacks.
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(6))
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();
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
				uploadAnimatedOnRenderThread(anim);
				uploaded++;
				continue;
			}
			PendingStaticUpload stat = pendingStaticUploads.poll();
			if (stat != null) {
				uploadStaticOnRenderThread(stat);
				uploaded++;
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
			URI imageUri = emoji.image();
			int maxDim = emoji.sticker() ? MAX_STATIC_STICKER_PX : MAX_STATIC_EMOJI_PX;
			workerPool.submit(() -> loadStaticAsync(id, imageUri, maxDim));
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
			workerPool.submit(() -> loadAnimationAsync(id, animUri));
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
		if (!Files.isDirectory(diskCacheDir)) {
			return 0;
		}
		try (Stream<Path> stream = Files.list(diskCacheDir)) {
			return (int) stream.filter(Files::isRegularFile).count();
		} catch (IOException e) {
			return 0;
		}
	}

	public void clearGpuCache() {
		Minecraft.getInstance().execute(this::clearGpuCacheOnRenderThread);
	}

	public int clearAllCaches() {
		clearGpuCache();
		failedStaticUntil.clear();
		failedAnimUntil.clear();
		int deleted = 0;
		if (Files.isDirectory(diskCacheDir)) {
			try (Stream<Path> stream = Files.list(diskCacheDir)) {
				List<Path> files = stream.filter(Files::isRegularFile).toList();
				for (Path file : files) {
					if (Files.deleteIfExists(file)) {
						deleted++;
					}
				}
			} catch (IOException e) {
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to clear emoji disk cache.", e);
			}
		}
		return deleted;
	}

	private void shutdown() {
		clearGpuCacheOnRenderThread();
		workerPool.shutdownNow();
	}

	private void clearGpuCacheOnRenderThread() {
		pendingStaticUploads.clear();
		pendingAnimUploads.clear();
		for (StaticTexture texture : staticGpuCache.values()) {
			texture.close();
		}
		staticGpuCache.clear();
		for (AnimatedTexture texture : animGpuCache.values()) {
			texture.close();
		}
		animGpuCache.clear();
	}

	private void loadStaticAsync(long id, URI originalUri, int maxDim) {
		try {
			Path diskFile = diskCacheDir.resolve("static_" + id + ".img");
			byte[] bytes = readDiskCache(diskFile);
			if (bytes == null) {
				URI sizedUri = EmojiChatHelper.withThumbnailSize(originalUri, maxDim);
				bytes = downloadBytes(sizedUri);
				if (bytes == null && !sizedUri.equals(originalUri)) {
					bytes = downloadBytes(originalUri);
				}
				if (bytes != null) {
					writeDiskCache(diskFile, bytes);
				}
			}

			if (bytes == null) {
				failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			GifDecoder.DecodedImage decoded = GifDecoder.decodeStatic(bytes, maxDim);
			if (decoded == null) {
				Files.deleteIfExists(diskFile);
				failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				logLoadFailure("Failed to decode static image for emoji " + id + " (" + originalUri + ")");
				return;
			}

			failedStaticUntil.remove(id);
			pendingStaticUploads.offer(new PendingStaticUpload(id, decoded));
		} catch (Exception e) {
			failedStaticUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			logLoadFailure("Failed to load static emoji " + id + " (" + originalUri + "): " + e.getClass().getSimpleName() + " " + e.getMessage());
		} finally {
			inFlightStatic.remove(id);
		}
	}

	private void loadAnimationAsync(long id, URI originalUri) {
		try {
			Path diskFile = diskCacheDir.resolve("anim_" + id + ".gif");
			byte[] bytes = readDiskCache(diskFile);
			if (bytes == null) {
				URI sizedUri = EmojiChatHelper.withThumbnailSize(originalUri, MAX_GIF_FRAME_PX);
				bytes = downloadBytes(sizedUri);
				if (bytes == null && !sizedUri.equals(originalUri)) {
					bytes = downloadBytes(originalUri);
				}
				if (bytes != null) {
					writeDiskCache(diskFile, bytes);
				}
			}

			if (bytes == null) {
				failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			GifDecoder.DecodedSpriteSheet decoded = GifDecoder.decodeAnimatedGif(bytes, MAX_GIF_FRAME_PX);
			if (decoded == null) {
				Files.deleteIfExists(diskFile);
				failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}

			failedAnimUntil.remove(id);
			pendingAnimUploads.offer(new PendingAnimUpload(id, decoded));
		} catch (Exception e) {
			failedAnimUntil.put(id, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			CatRealmAdditionsClient.LOGGER.debug("[CRAdd] Failed to load animated emoji {}: {}", id, e.getMessage());
		} finally {
			inFlightAnim.remove(id);
		}
	}

	private void uploadStaticOnRenderThread(PendingStaticUpload pending) {
		if (staticGpuCache.containsKey(pending.emojiId())) {
			return;
		}
		GifDecoder.DecodedImage img = pending.decoded();
		TextureResources resources = uploadArgbToGpu(
				"catrealm_emoji_" + pending.emojiId(),
				img.width(),
				img.height(),
				img.argbPixels()
		);
		staticGpuCache.put(pending.emojiId(), new StaticTexture(resources, img.width(), img.height()));
		trimStaticGpuCache();
	}

	private void uploadAnimatedOnRenderThread(PendingAnimUpload pending) {
		if (animGpuCache.containsKey(pending.emojiId())) {
			return;
		}
		GifDecoder.DecodedSpriteSheet sheet = pending.decoded();
		TextureResources resources = uploadArgbToGpu(
				"catrealm_emoji_anim_" + pending.emojiId(),
				sheet.sheetWidth(),
				sheet.sheetHeight(),
				sheet.argbPixels()
		);
		animGpuCache.put(pending.emojiId(), new AnimatedTexture(
				resources,
				sheet.frameWidth(),
				sheet.frameHeight(),
				sheet.cols(),
				sheet.rows(),
				sheet.frameCount(),
				sheet.frameDelaysMs(),
				sheet.totalDurationMs()
		));
		trimAnimGpuCache();
	}

	private static TextureResources uploadArgbToGpu(String label, int width, int height, int[] argbPixels) {
		GpuSampler sampler = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.LINEAR,
				FilterMode.LINEAR,
				false
		);
		try (NativeImage nativeImage = new NativeImage(width, height, false)) {
			for (int y = 0; y < height; y++) {
				int rowOffset = y * width;
				for (int x = 0; x < width; x++) {
					nativeImage.setPixel(x, y, argbPixels[rowOffset + x]);
				}
			}
			return TextureResources.from2dImage(() -> label, nativeImage, sampler);
		}
	}

	private void trimStaticGpuCache() {
		Iterator<Map.Entry<Long, StaticTexture>> it = staticGpuCache.entrySet().iterator();
		while (staticGpuCache.size() > MAX_STATIC_GPU_ENTRIES && it.hasNext()) {
			Map.Entry<Long, StaticTexture> eldest = it.next();
			eldest.getValue().close();
			it.remove();
		}
	}

	private void trimAnimGpuCache() {
		Iterator<Map.Entry<Long, AnimatedTexture>> it = animGpuCache.entrySet().iterator();
		while (animGpuCache.size() > MAX_ANIM_GPU_ENTRIES && it.hasNext()) {
			Map.Entry<Long, AnimatedTexture> eldest = it.next();
			eldest.getValue().close();
			it.remove();
		}
	}

	private byte @Nullable [] downloadBytes(URI uri) {
		if (!EmojiChatHelper.isAllowedDiscordUri(uri)) {
			return null;
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.GET()
					.timeout(Duration.ofSeconds(8))
					.header("User-Agent", USER_AGENT)
					.build();
			HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
			if (!EmojiChatHelper.isAllowedDiscordUri(response.uri())) {
				logLoadFailure("Blocked redirect to non-Discord host: " + response.uri());
				return null;
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				logLoadFailure("HTTP " + response.statusCode() + " fetching " + uri);
				return null;
			}
			byte[] body = response.body();
			if (body == null || body.length == 0 || body.length > MAX_DOWNLOAD_BYTES) {
				logLoadFailure("Invalid response body size fetching " + uri);
				return null;
			}
			return body;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			logLoadFailure("HTTP error fetching " + uri + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
			return null;
		}
	}

	private void logLoadFailure(String message) {
		if (loggedErrors < 10) {
			loggedErrors++;
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] {}", message);
		} else {
			CatRealmAdditionsClient.LOGGER.debug("[CRAdd] {}", message);
		}
	}

	private byte @Nullable [] readDiskCache(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > MAX_DOWNLOAD_BYTES) {
				Files.deleteIfExists(file);
				return null;
			}
			return Files.readAllBytes(file);
		} catch (IOException e) {
			return null;
		}
	}

	private void writeDiskCache(Path file, byte[] bytes) {
		Path tmp = diskCacheDir.resolve(file.getFileName() + ".tmp");
		try {
			Files.createDirectories(diskCacheDir);
			Files.write(tmp, bytes);
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicError) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
			if ((++diskTrimCounter % 32) == 0) {
				trimDiskCacheIfNeeded();
			}
		} catch (IOException e) {
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignored) {
			}
		}
	}

	private void trimDiskCacheIfNeeded() {
		if (!Files.isDirectory(diskCacheDir)) {
			return;
		}
		try (Stream<Path> stream = Files.list(diskCacheDir)) {
			List<Path> files = stream.filter(Files::isRegularFile).toList();
			if (files.size() <= MAX_DISK_CACHE_ENTRIES) {
				return;
			}
			List<Path> sortedByMtime = files.stream()
					.sorted((a, b) -> Long.compare(lastModifiedMillis(a), lastModifiedMillis(b)))
					.toList();
			int toDelete = sortedByMtime.size() - MAX_DISK_CACHE_ENTRIES;
			for (int i = 0; i < toDelete; i++) {
				Files.deleteIfExists(sortedByMtime.get(i));
			}
		} catch (IOException ignored) {
			// Best-effort cleanup
		}
	}

	private static long lastModifiedMillis(Path path) {
		try {
			return Files.getLastModifiedTime(path).toMillis();
		} catch (IOException e) {
			return 0L;
		}
	}
}
