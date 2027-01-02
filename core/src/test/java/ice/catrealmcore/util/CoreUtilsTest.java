package ice.catrealmcore.util;

import ice.catrealmcore.compat.GpuTextureLruCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreUtilsTest {
	static final class SampleConfig {
		boolean enabled = true;
		int count = 5;
	}

	@Test
	void readBoundedBytesRejectsOversizedStreams() throws IOException {
		byte[] exact = "12345".getBytes(StandardCharsets.UTF_8);
		assertArrayEquals(exact, CatRealmHttp.readBoundedBytes(new ByteArrayInputStream(exact), 5));
		assertNull(CatRealmHttp.readBoundedBytes(new ByteArrayInputStream(exact), 4));
	}

	@Test
	void diskCacheTrimsOldestAndSkipsTempAndKeepFiles(@TempDir Path tempDir) throws IOException {
		Path f1 = tempDir.resolve("a.png");
		Path f2 = tempDir.resolve("b.png");
		Path f3 = tempDir.resolve("c.png");
		Path tmp = tempDir.resolve("inflight.tmp");
		Files.writeString(f1, "1111");
		Files.writeString(f2, "2222");
		Files.writeString(f3, "3333");
		Files.writeString(tmp, "temp");
		Files.setLastModifiedTime(f1, FileTime.from(Instant.ofEpochSecond(100)));
		Files.setLastModifiedTime(f2, FileTime.from(Instant.ofEpochSecond(200)));
		Files.setLastModifiedTime(f3, FileTime.from(Instant.ofEpochSecond(300)));

		List<Path> deleted = DiskCacheUtils.trimByFileCount(tempDir, 2, f1);
		assertEquals(List.of(f2), deleted);
		assertTrue(Files.exists(f1));
		assertFalse(Files.exists(f2));
		assertTrue(Files.exists(f3));
		assertTrue(Files.exists(tmp));
	}

	@Test
	void safeFileKeyAvoidsSlashUnderscoreCollisions() {
		assertNotEquals(
				DiskCacheUtils.safeFileKey("/images/a_b.png", 40),
				DiskCacheUtils.safeFileKey("/images/a/b.png", 40)
		);
	}

	@Test
	void jsonConfigSaveAtomicIfChangedSkipsIdenticalWrite(@TempDir Path tempDir) throws IOException {
		Path file = tempDir.resolve("test.json");
		SampleConfig cfg = new SampleConfig();
		assertTrue(JsonConfigIO.saveAtomicIfChanged(file, cfg));
		assertFalse(JsonConfigIO.saveAtomicIfChanged(file, cfg));
		cfg.count = 9;
		assertTrue(JsonConfigIO.saveAtomicIfChanged(file, cfg));
		SampleConfig readBack = JsonConfigIO.read(file, SampleConfig.class);
		assertEquals(9, readBack.count);
	}

	@Test
	void gpuTextureLruCacheClosesEvictedReplacedAndClearedEntries() {
		List<String> closed = new ArrayList<>();
		AtomicInteger closeCount = new AtomicInteger();
		GpuTextureLruCache<String, AutoCloseable> cache = new GpuTextureLruCache<>(2);
		cache.put("a", () -> {
			closed.add("a1");
			closeCount.incrementAndGet();
		});
		cache.put("b", () -> {
			closed.add("b1");
			closeCount.incrementAndGet();
		});
		// Access "a" so "b" becomes LRU
		cache.get("a");
		cache.put("c", () -> {
			closed.add("c1");
			closeCount.incrementAndGet();
		});
		assertEquals(List.of("b1"), closed);

		// Replace "a"
		cache.put("a", () -> {
			closed.add("a2");
			closeCount.incrementAndGet();
		});
		assertEquals(List.of("b1", "a1"), closed);

		cache.clear();
		assertEquals(4, closeCount.get());
		assertTrue(cache.isEmpty());
	}
}
