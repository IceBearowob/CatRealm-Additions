package ice.catrealmadditions.wiki;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.config.CatRealmConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Manages CatRealm Wiki index syncing (remote JSON + disk cache + bundled fallback)
 * and disk-cached H.264 Baseline MP4 skill preview downloads.
 */
public final class WikiDataManager {
	private static final String BUNDLED_INDEX_RESOURCE = "/assets/catrealm-additions/wiki-items.json";
	private static final URI REMOTE_INDEX_URI = URI.create(WikiData.DEFAULT_BASE_URL + "/api/wiki-items.json");
	private static final int MAX_INDEX_BYTES = 2 * 1024 * 1024;
	static final int MAX_MP4_BYTES = 4 * 1024 * 1024;
	static final long MAX_MP4_CACHE_TOTAL_BYTES = 64L * 1024 * 1024;
	private static final Duration INDEX_HTTP_TIMEOUT = Duration.ofSeconds(10);
	private static final Duration MP4_HTTP_TIMEOUT = Duration.ofSeconds(15);
	private static final long FAILURE_RETRY_COOLDOWN_MS = 60_000L;
	private static final long MIN_REMOTE_REFRESH_INTERVAL_MS = 60_000L;

	private static final class Holder {
		private static final String USER_AGENT = "CatRealmAdditions/" + FabricLoader.getInstance()
				.getModContainer(CatRealmAdditionsClient.MOD_ID)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("unknown");
		private static final WikiDataManager INSTANCE = new WikiDataManager();
	}

	private record ReadyMp4(Path path, int acceptedExpectedBytes) {
	}

	private final Path cacheDir;
	private final Path indexCacheFile;
	private final Path mp4CacheDir;
	private final HttpClient httpClient;
	private final ExecutorService workerPool;

	private volatile WikiData.WikiIndex currentIndex = WikiData.WikiIndex.EMPTY;
	private volatile String indexSource = "未載入";
	private volatile long lastRefreshAttemptMs;
	private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
	private volatile boolean initialized;

	private final Map<String, ReadyMp4> readyMp4Paths = new ConcurrentHashMap<>();
	private final Set<String> inFlightMp4s = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedMp4Until = new ConcurrentHashMap<>();

	private WikiDataManager() {
		this.cacheDir = FabricLoader.getInstance()
				.getGameDir()
				.resolve("cache")
				.resolve("catrealm-additions")
				.resolve("wiki");
		this.indexCacheFile = cacheDir.resolve("wiki-items.json");
		this.mp4CacheDir = cacheDir.resolve("magic_mp4");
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
		return Holder.INSTANCE;
	}

	public void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> workerPool.shutdownNow());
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
				byte[] bytes = downloadBytes(REMOTE_INDEX_URI, MAX_INDEX_BYTES, INDEX_HTTP_TIMEOUT);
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

	public int clearCaches() {
		failedMp4Until.clear();
		readyMp4Paths.clear();
		inFlightMp4s.clear();
		int deleted = deleteFilesInDir(mp4CacheDir);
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

	private byte @Nullable [] downloadBytes(URI uri, int maxBytes, Duration timeout) {
		if (!WikiData.isAllowedWikiUri(uri)) {
			return null;
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.GET()
					.timeout(timeout)
					.header("User-Agent", Holder.USER_AGENT)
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
