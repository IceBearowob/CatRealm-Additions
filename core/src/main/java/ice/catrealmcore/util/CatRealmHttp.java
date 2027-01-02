package ice.catrealmcore.util;

import ice.catrealmcore.CatRealmCoreClient;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared client-side HTTP client and bounded-stream helpers across CatRealm modules.
 */
public final class CatRealmHttp {
	public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
	private static final int STREAM_BUFFER_BYTES = 16 * 1024;

	private static final Object LOCK = new Object();
	private static @Nullable ThreadPoolExecutor sharedExecutor;
	private static @Nullable HttpClient sharedClient;

	private CatRealmHttp() {
	}

	public record DownloadResult(int statusCode, @Nullable byte[] body, @Nullable String etag) {
		public boolean isOk() {
			return statusCode >= 200 && statusCode < 300 && body != null;
		}
	}

	/**
	 * Creates a fixed-size daemon thread pool with descriptive thread names.
	 */
	public static ExecutorService newDaemonPool(int threads, String namePrefix) {
		AtomicInteger seq = new AtomicInteger(1);
		ThreadFactory factory = r -> {
			Thread t = new Thread(r, namePrefix + "-" + seq.getAndIncrement());
			t.setDaemon(true);
			return t;
		};
		return threads <= 1
				? Executors.newSingleThreadExecutor(factory)
				: Executors.newFixedThreadPool(threads, factory);
	}

	/**
	 * Returns the lazily initialized shared {@link HttpClient} backed by bounded daemon threads.
	 */
	public static HttpClient client() {
		HttpClient current = sharedClient;
		if (current != null) {
			return current;
		}
		synchronized (LOCK) {
			if (sharedClient == null) {
				AtomicInteger seq = new AtomicInteger(1);
				ThreadPoolExecutor exec = new ThreadPoolExecutor(
						2,
						6,
						30L,
						TimeUnit.SECONDS,
						new LinkedBlockingQueue<>(),
						r -> {
							Thread t = new Thread(r, "CatRealm-HTTP-" + seq.getAndIncrement());
							t.setDaemon(true);
							return t;
						}
				);
				exec.allowCoreThreadTimeOut(true);
				sharedExecutor = exec;
				sharedClient = HttpClient.newBuilder()
						.connectTimeout(DEFAULT_CONNECT_TIMEOUT)
						.followRedirects(HttpClient.Redirect.NORMAL)
						.executor(exec)
						.build();
			}
			return sharedClient;
		}
	}

	/**
	 * Shuts down the shared {@link HttpClient} and its executor threads.
	 */
	public static void shutdown() {
		HttpClient clientToClose;
		ThreadPoolExecutor execToClose;
		synchronized (LOCK) {
			clientToClose = sharedClient;
			execToClose = sharedExecutor;
			sharedClient = null;
			sharedExecutor = null;
		}
		if (clientToClose != null) {
			try {
				clientToClose.close();
			} catch (Exception e) {
				CatRealmCoreClient.LOGGER.debug("[CRCore] Shared HttpClient close failed: {}", e.getMessage());
			}
		}
		if (execToClose != null) {
			execToClose.shutdownNow();
		}
	}

	/**
	 * Performs a bounded HTTP GET request that never buffers more than {@code maxBytes} into heap.
	 * Returns {@code body == null} for 304 Not Modified, non-2xx responses, or oversized payloads.
	 */
	public static DownloadResult getBytes(
			URI uri,
			Duration timeout,
			int maxBytes,
			@Nullable String ifNoneMatch,
			String userAgent
	) throws IOException, InterruptedException {
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
				.GET()
				.timeout(timeout)
				.header("User-Agent", userAgent);
		if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
			builder.header("If-None-Match", ifNoneMatch);
		}
		return sendBounded(builder.build(), maxBytes);
	}

	public static DownloadResult sendBounded(HttpRequest request, int maxBytes) throws IOException, InterruptedException {
		HttpResponse<InputStream> response = client().send(request, HttpResponse.BodyHandlers.ofInputStream());
		int status = response.statusCode();
		String etag = response.headers().firstValue("ETag").orElse(null);

		try (InputStream bodyStream = response.body()) {
			if (status < 200 || status >= 300) {
				return new DownloadResult(status, null, etag);
			}
			if (exceedsContentLength(response, maxBytes)) {
				return new DownloadResult(status, null, etag);
			}
			byte[] body = readBoundedBytes(bodyStream, maxBytes);
			return new DownloadResult(status, body, etag);
		}
	}

	public static boolean exceedsContentLength(HttpResponse<?> response, int maxBytes) {
		OptionalLong contentLength = response.headers().firstValueAsLong("Content-Length");
		return contentLength.isPresent() && contentLength.getAsLong() > maxBytes;
	}

	/**
	 * Reads at most {@code maxBytes} from {@code in}. Returns {@code null} if the stream contains more bytes.
	 */
	public static byte @Nullable [] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
		if (maxBytes < 0) {
			return null;
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(Math.max(1024, maxBytes), 64 * 1024));
		byte[] buf = new byte[STREAM_BUFFER_BYTES];
		long total = 0L;
		int read;
		while ((read = in.read(buf)) >= 0) {
			if (read == 0) {
				continue;
			}
			total += read;
			if (total > maxBytes) {
				return null;
			}
			out.write(buf, 0, read);
		}
		return out.toByteArray();
	}
}
