package ice.catrealmcore.util;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import ice.catrealmcore.CatRealmCoreClient;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * One-time non-destructive migration helper for split configs originating from legacy
 * {@code config/catrealm-additions.json}.
 */
public final class LegacyConfigMigrator {
	public static final String LEGACY_CONFIG_FILE = "catrealm-additions.json";

	private static final Gson GSON = new Gson();
	private static volatile @Nullable Path cachedLegacyDir;
	private static volatile @Nullable JsonObject cachedLegacyRoot;

	private LegacyConfigMigrator() {
	}

	/**
	 * Snapshots {@code config/catrealm-additions.json} in memory before {@code catrealm-additions}
	 * rewrites it, so sibling split modules initializing later in the same launch can still migrate
	 * their legacy sections cleanly.
	 */
	public static void preloadLegacyRoot(Path configDir) {
		readLegacyRoot(configDir);
	}

	public static synchronized Optional<JsonObject> readLegacyRoot(Path configDir) {
		if (cachedLegacyDir != null && cachedLegacyDir.equals(configDir) && cachedLegacyRoot != null) {
			return Optional.of(cachedLegacyRoot);
		}
		Path legacyPath = configDir.resolve(LEGACY_CONFIG_FILE);
		if (!Files.exists(legacyPath)) {
			return Optional.empty();
		}
		try (Reader reader = Files.newBufferedReader(legacyPath, StandardCharsets.UTF_8)) {
			JsonElement parsed = JsonParser.parseReader(reader);
			if (parsed != null && parsed.isJsonObject()) {
				JsonObject obj = parsed.getAsJsonObject();
				cachedLegacyDir = configDir;
				cachedLegacyRoot = obj;
				return Optional.of(obj);
			}
		} catch (IOException | JsonParseException e) {
			CatRealmCoreClient.LOGGER.warn("[CRCore] Failed to read legacy config {} for migration.", legacyPath, e);
		}
		return Optional.empty();
	}

	public static <T> Optional<T> readSection(@Nullable JsonObject root, String sectionName, Class<T> type) {
		if (root == null || !root.has(sectionName)) {
			return Optional.empty();
		}
		JsonElement element = root.get(sectionName);
		if (element == null || element.isJsonNull()) {
			return Optional.empty();
		}
		try {
			return Optional.ofNullable(GSON.fromJson(element, type));
		} catch (JsonParseException e) {
			CatRealmCoreClient.LOGGER.warn("[CRCore] Failed to migrate legacy config section '{}'.", sectionName, e);
			return Optional.empty();
		}
	}

	public static boolean copyFileIfAbsent(Path targetFile, Path legacyFile) {
		if (Files.exists(targetFile) || !Files.exists(legacyFile)) {
			return false;
		}
		try {
			if (targetFile.getParent() != null) {
				Files.createDirectories(targetFile.getParent());
			}
			Files.copy(legacyFile, targetFile);
			return true;
		} catch (IOException e) {
			CatRealmCoreClient.LOGGER.warn("[CRCore] Failed to migrate {} -> {}", legacyFile, targetFile, e);
			return false;
		}
	}
}
