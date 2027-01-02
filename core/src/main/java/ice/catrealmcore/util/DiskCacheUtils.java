package ice.catrealmcore.util;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Crash-safe atomic file I/O and TimSort-safe LRU disk cache utilities shared across CatRealm modules.
 */
public final class DiskCacheUtils {
	private static final AtomicLong TEMP_SEQUENCE = new AtomicLong();

	private DiskCacheUtils() {
	}

	public static void writeAtomic(Path target, byte[] bytes) throws IOException {
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = uniqueTempSibling(target);
		try {
			Files.write(tmp, bytes);
			moveAtomicOrReplace(tmp, target);
		} catch (IOException e) {
			deleteQuietly(tmp);
			throw e;
		}
	}

	public static void writeAtomicString(Path target, String content) throws IOException {
		writeAtomic(target, content.getBytes(StandardCharsets.UTF_8));
	}

	public static void copyAtomic(Path source, Path target) throws IOException {
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = uniqueTempSibling(target);
		try {
			Files.copy(source, tmp, StandardCopyOption.REPLACE_EXISTING);
			moveAtomicOrReplace(tmp, target);
		} catch (IOException e) {
			deleteQuietly(tmp);
			throw e;
		}
	}

	public static void touchQuietly(Path path) {
		try {
			Files.setLastModifiedTime(path, FileTime.from(Instant.now()));
		} catch (IOException ignored) {
		}
	}

	public static boolean isTempFile(Path path) {
		Path fileName = path.getFileName();
		return fileName != null && fileName.toString().endsWith(".tmp");
	}

	/**
	 * Deletes oldest regular files (excluding {@code .tmp} and {@code keepFile}) until at most
	 * {@code maxFiles} remain. Snapshots modification times once before sorting so TimSort cannot fail.
	 *
	 * @return paths actually deleted
	 */
	public static List<Path> trimByFileCount(Path dir, int maxFiles, @Nullable Path keepFile) {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		List<FileEntry> entries = snapshotEntries(dir, false);
		if (entries.size() <= maxFiles) {
			return List.of();
		}
		entries.sort(Comparator.comparingLong(FileEntry::mtimeMs));
		int excess = entries.size() - maxFiles;
		List<Path> deleted = new ArrayList<>(Math.max(0, excess));
		for (FileEntry entry : entries) {
			if (excess <= 0) {
				break;
			}
			if (keepFile != null && entry.path().equals(keepFile)) {
				continue;
			}
			if (deleteQuietly(entry.path())) {
				deleted.add(entry.path());
				excess--;
			}
		}
		return deleted;
	}

	/**
	 * Deletes oldest regular files (excluding {@code .tmp} and {@code keepFile}) until total size
	 * is at most {@code maxBytes}. Snapshots mtime & size once before sorting.
	 *
	 * @return paths actually deleted
	 */
	public static List<Path> trimByMaxBytes(Path dir, long maxBytes, @Nullable Path keepFile) {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		List<FileEntry> entries = snapshotEntries(dir, true);
		long totalBytes = 0L;
		for (FileEntry entry : entries) {
			totalBytes += entry.size();
		}
		if (totalBytes <= maxBytes) {
			return List.of();
		}
		entries.sort(Comparator.comparingLong(FileEntry::mtimeMs));
		List<Path> deleted = new ArrayList<>();
		for (FileEntry entry : entries) {
			if (totalBytes <= maxBytes) {
				break;
			}
			if (keepFile != null && entry.path().equals(keepFile)) {
				continue;
			}
			if (deleteQuietly(entry.path())) {
				deleted.add(entry.path());
				totalBytes -= entry.size();
			}
		}
		return deleted;
	}

	public static int clearDirectory(Path dir) {
		if (!Files.isDirectory(dir)) {
			return 0;
		}
		int deleted = 0;
		try (Stream<Path> stream = Files.list(dir)) {
			List<Path> files = stream.filter(Files::isRegularFile).toList();
			for (Path file : files) {
				if (deleteQuietly(file)) {
					deleted++;
				}
			}
		} catch (IOException ignored) {
		}
		return deleted;
	}

	public static int countRegularFiles(Path dir) {
		if (!Files.isDirectory(dir)) {
			return 0;
		}
		try (Stream<Path> stream = Files.list(dir)) {
			return (int) stream.filter(p -> Files.isRegularFile(p) && !isTempFile(p)).count();
		} catch (IOException ignored) {
			return 0;
		}
	}

	/**
	 * Produces a collision-free, Windows-safe cache filename stem combining a readable prefix and
	 * a 16-hex-character SHA-256 suffix.
	 */
	public static String safeFileKey(String rawKey, int maxPrefixLen) {
		String sanitized = rawKey.replaceAll("[^a-zA-Z0-9._-]", "_");
		int cap = Math.max(8, maxPrefixLen);
		if (sanitized.length() > cap) {
			sanitized = sanitized.substring(0, cap);
		}
		if (sanitized.isEmpty()) {
			sanitized = "item";
		}
		return sanitized + "_" + shortSha256(rawKey);
	}

	public static String shortSha256(String raw) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash, 0, 8);
		} catch (NoSuchAlgorithmException e) {
			return Integer.toHexString(raw.hashCode());
		}
	}

	private static List<FileEntry> snapshotEntries(Path dir, boolean includeSize) {
		List<FileEntry> entries = new ArrayList<>();
		try (Stream<Path> stream = Files.list(dir)) {
			List<Path> paths = stream.toList();
			for (Path path : paths) {
				if (isTempFile(path) || !Files.isRegularFile(path)) {
					continue;
				}
				try {
					long mtime = Files.getLastModifiedTime(path).toMillis();
					long size = includeSize ? Files.size(path) : 0L;
					entries.add(new FileEntry(path, mtime, size));
				} catch (IOException ignored) {
				}
			}
		} catch (IOException ignored) {
		}
		return entries;
	}

	private static Path uniqueTempSibling(Path target) {
		String name = target.getFileName() + "." + Thread.currentThread().threadId()
				+ "." + TEMP_SEQUENCE.incrementAndGet() + ".tmp";
		return target.resolveSibling(name);
	}

	private static void moveAtomicOrReplace(Path tmp, Path target) throws IOException {
		try {
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException atomicError) {
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static boolean deleteQuietly(Path path) {
		try {
			return Files.deleteIfExists(path);
		} catch (IOException ignored) {
			return false;
		}
	}

	private record FileEntry(Path path, long mtimeMs, long size) {
	}
}
