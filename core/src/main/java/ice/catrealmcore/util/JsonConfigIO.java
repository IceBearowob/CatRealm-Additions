package ice.catrealmcore.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Shared JSON configuration reader and crash-safe atomic writer.
 */
public final class JsonConfigIO {
	public static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

	private JsonConfigIO() {
	}

	public static <T> @Nullable T read(Path path, Class<T> type) throws IOException, JsonParseException {
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			return PRETTY_GSON.fromJson(reader, type);
		}
	}

	public static void saveAtomic(Path path, Object value) throws IOException {
		DiskCacheUtils.writeAtomicString(path, PRETTY_GSON.toJson(value));
	}

	/**
	 * Writes {@code value} atomically only if {@code path} does not exist or its serialized JSON differs.
	 *
	 * @return {@code true} if the file was written
	 */
	public static boolean saveAtomicIfChanged(Path path, Object value) throws IOException {
		String json = PRETTY_GSON.toJson(value);
		if (Files.isRegularFile(path)) {
			try {
				String existing = Files.readString(path, StandardCharsets.UTF_8);
				if (existing.equals(json)) {
					return false;
				}
			} catch (IOException ignored) {
				// Fall through and rewrite cleanly.
			}
		}
		DiskCacheUtils.writeAtomicString(path, json);
		return true;
	}
}
