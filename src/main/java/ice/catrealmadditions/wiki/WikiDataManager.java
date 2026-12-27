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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Manages CatRealm Wiki index syncing (remote JSON + disk cache + bundled fallback)
 * and lazy-loaded animated GIF skill previews backed by {@link GifDecoder}.
 */
public final class WikiDataManager {
	private static final String BUNDLED_INDEX_RESOURCE = "/assets/catrealm-additions/wiki-items.json";
	private static final URI REMOTE_INDEX_URI = URI.create(WikiData.DEFAULT_BASE_URL + "/api/wiki-items.json");
	private static final int MAX_PREVIEW_DIM_PX = 640;
	private static final int MAX_PREVIEW_GPU_ENTRIES = 8;
	private static final int MAX_INDEX_BYTES = 2 * 1024 * 1024;
	private static final int MAX_GIF_BYTES = 4 * 1024 * 1024;
	private static final long FAILURE_RETRY_COOLDOWN_MS = 60_000L;
	private static final long MIN_REMOTE_REFRESH_INTERVAL_MS = 60_000L;

	private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
			.getModContainer(CatRealmAdditionsClient.MOD_ID)
			.map(container -> container.getMetadata().getVersion().getFriendlyString())
			.orElse("unknown");

	private static final WikiDataManager INSTANCE = new WikiDataManager();

	public record AnimatedPreview(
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

	private record PendingPreviewUpload(String skillKey, GifDecoder.DecodedSpriteSheet decoded) {
	}

	private final Path cacheDir;
	private final Path indexCacheFile;
	private final Path gifCacheDir;
	private final HttpClient httpClient;
	private final ExecutorService workerPool;

	private volatile WikiData.WikiIndex currentIndex = WikiData.WikiIndex.EMPTY;
	private volatile String indexSource = "未載入";
	private volatile long lastRefreshAttemptMs;
	private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
	private volatile boolean initialized;

	private final LinkedHashMap<String, AnimatedPreview> previewGpuCache = new LinkedHashMap<>(12, 0.75f, true);
	private final Set<String> inFlightPreviews = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedPreviewUntil = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<PendingPreviewUpload> pendingUploads = new ConcurrentLinkedQueue<>();

	private WikiDataManager() {
		this.cacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-additions")
				.resolve("wiki");
		this.indexCacheFile = cacheDir.resolve("wiki-items.json");
		this.gifCacheDir = cacheDir.resolve("gif_v2");
		this.workerPool = Executors.newFixedThreadPool(2, runnable -> {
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
		return INSTANCE;
	}

	public void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
		loadLocalIndex();
		if (CatRealmConfig.get().wiki.enabled) {
			refreshIndexAsync(false);
		}
	}

	public WikiData.WikiIndex getIndex() {
		return currentIndex;
	}

	public String getIndexSource() {
		return indexSource;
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
				byte[] bytes = downloadBytes(REMOTE_INDEX_URI, MAX_INDEX_BYTES);
				if (bytes == null) {
					return;
				}
				String json = new String(bytes, StandardCharsets.UTF_8);
				WikiData.WikiIndex parsed = WikiData.parse(json);
				if (parsed.isEmpty() || parsed.schemaVersion() < WikiData.MIN_SCHEMA_VERSION) {
					return;
				}
				currentIndex = parsed;
				indexSource = "線上 (" + parsed.dataVersion() + ")";
				writeDiskAtomic(indexCacheFile, bytes);
				CatRealmAdditionsClient.LOGGER.info(
						"[CRAdd] Wiki index synced ({}): {} magic weapons, {} items.",
						parsed.dataVersion(),
						parsed.magicWeapons().size(),
						parsed.items().size()
				);
			} catch (Exception e) {
				CatRealmAdditionsClient.LOGGER.debug("[CRAdd] Remote wiki index refresh failed: {}", e.getMessage());
			} finally {
				refreshInFlight.set(false);
			}
		});
	}

	/**
	 * Must be called on the render thread once per frame while the Wiki screen is open.
	 */
	public void processPendingUploads() {
		PendingPreviewUpload pending = pendingUploads.poll();
		if (pending == null) {
			return;
		}
		if (previewGpuCache.containsKey(pending.skillKey())) {
			return;
		}
		GifDecoder.DecodedSpriteSheet sheet = pending.decoded();
		TextureResources resources = uploadArgbToGpu(
				"catrealm_wiki_skill_" + pending.skillKey(),
				sheet.sheetWidth(),
				sheet.sheetHeight(),
				sheet.argbPixels()
		);
		previewGpuCache.put(pending.skillKey(), new AnimatedPreview(
				resources,
				sheet.frameWidth(),
				sheet.frameHeight(),
				sheet.cols(),
				sheet.rows(),
				sheet.frameCount(),
				sheet.frameDelaysMs(),
				sheet.totalDurationMs()
		));
		trimPreviewGpuCache();
	}

	public @Nullable AnimatedPreview getOrRequestSkillPreview(WikiData.MagicSkill skill, String baseUrl) {
		String key = skill.key();
		if (key.isBlank() || skill.previewGif() == null) {
			return null;
		}
		AnimatedPreview cached = previewGpuCache.get(key);
		if (cached != null) {
			return cached;
		}
		Long retryAt = failedPreviewUntil.get(key);
		if (retryAt != null && System.currentTimeMillis() < retryAt) {
			return null;
		}
		URI uri = WikiData.resolveWikiUri(baseUrl, skill.previewGif());
		if (uri == null) {
			return null;
		}
		if (inFlightPreviews.add(key)) {
			workerPool.submit(() -> loadSkillPreviewAsync(key, uri));
		}
		return null;
	}

	public boolean isSkillPreviewFailed(String skillKey) {
		Long retryAt = failedPreviewUntil.get(skillKey);
		return retryAt != null && System.currentTimeMillis() < retryAt;
	}

	public int clearCaches() {
		Minecraft.getInstance().execute(this::clearGpuCacheOnRenderThread);
		failedPreviewUntil.clear();
		int deleted = 0;
		deleted += deleteFilesInDir(gifCacheDir);
		try {
			if (Files.deleteIfExists(indexCacheFile)) {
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
		if (Files.isRegularFile(indexCacheFile)) {
			try {
				long size = Files.size(indexCacheFile);
				if (size > 0 && size <= MAX_INDEX_BYTES) {
					String json = Files.readString(indexCacheFile, StandardCharsets.UTF_8);
					WikiData.WikiIndex cached = WikiData.parse(json);
					if (!cached.isEmpty() && cached.schemaVersion() >= WikiData.MIN_SCHEMA_VERSION) {
						currentIndex = cached;
						indexSource = "快取 (" + cached.dataVersion() + ")";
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
				indexSource = "內建 (" + bundled.dataVersion() + ")";
			}
		} catch (Exception e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to load bundled wiki index.", e);
		}
	}

	private void loadSkillPreviewAsync(String skillKey, URI uri) {
		try {
			Path diskFile = gifCacheDir.resolve(sanitizeFileKey(skillKey) + ".gif");
			byte[] bytes = readDiskCache(diskFile, MAX_GIF_BYTES);
			if (bytes == null) {
				bytes = downloadBytes(uri, MAX_GIF_BYTES);
				if (bytes != null) {
					writeDiskAtomic(diskFile, bytes);
				}
			}
			if (bytes == null) {
				failedPreviewUntil.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}
			GifDecoder.DecodedSpriteSheet decoded = GifDecoder.decodeAnimatedGif(bytes, MAX_PREVIEW_DIM_PX);
			if (decoded == null) {
				Files.deleteIfExists(diskFile);
				failedPreviewUntil.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
				return;
			}
			failedPreviewUntil.remove(skillKey);
			pendingUploads.offer(new PendingPreviewUpload(skillKey, decoded));
		} catch (Exception e) {
			failedPreviewUntil.put(skillKey, System.currentTimeMillis() + FAILURE_RETRY_COOLDOWN_MS);
			CatRealmAdditionsClient.LOGGER.debug("[CRAdd] Failed to load wiki skill preview {}: {}", skillKey, e.getMessage());
		} finally {
			inFlightPreviews.remove(skillKey);
		}
	}

	private byte @Nullable [] downloadBytes(URI uri, int maxBytes) {
		if (!WikiData.isAllowedWikiUri(uri)) {
			return null;
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.GET()
					.timeout(Duration.ofSeconds(10))
					.header("User-Agent", USER_AGENT)
					.build();
			HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
			if (!WikiData.isAllowedWikiUri(response.uri())) {
				return null;
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				return null;
			}
			byte[] body = response.body();
			if (body == null || body.length == 0 || body.length > maxBytes) {
				return null;
			}
			return body;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	private void shutdown() {
		clearGpuCacheOnRenderThread();
		workerPool.shutdownNow();
	}

	private void clearGpuCacheOnRenderThread() {
		pendingUploads.clear();
		for (AnimatedPreview preview : previewGpuCache.values()) {
			preview.close();
		}
		previewGpuCache.clear();
	}

	private void trimPreviewGpuCache() {
		Iterator<Map.Entry<String, AnimatedPreview>> it = previewGpuCache.entrySet().iterator();
		while (previewGpuCache.size() > MAX_PREVIEW_GPU_ENTRIES && it.hasNext()) {
			Map.Entry<String, AnimatedPreview> eldest = it.next();
			eldest.getValue().close();
			it.remove();
		}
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

	private static byte @Nullable [] readDiskCache(Path file, int maxBytes) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			long size = Files.size(file);
			if (size <= 0 || size > maxBytes) {
				Files.deleteIfExists(file);
				return null;
			}
			return Files.readAllBytes(file);
		} catch (IOException e) {
			return null;
		}
	}

	private static void writeDiskAtomic(Path file, byte[] bytes) {
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.write(tmp, bytes);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException ignored) {
		}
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

	private static String sanitizeFileKey(String key) {
		return key.replaceAll("[^a-zA-Z0-9._-]", "_");
	}
}
