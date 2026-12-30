package ice.catrealmwiki.config;

import cat.realm.gateway.api.CatrealmGateway;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import ice.catrealmcore.util.LegacyConfigMigrator;
import ice.catrealmwiki.CatRealmWikiClient;
import ice.catrealmwiki.wiki.WikiDataManager;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * JSON configuration for CatRealm Wiki stored in config/catrealm-wiki.json.
 * Migrates the legacy {@code wiki} section from config/catrealm-additions.json on first run if absent.
 */
public final class CatRealmWikiConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "catrealm-wiki.json";

	private static volatile CatRealmWikiConfig instance = new CatRealmWikiConfig();

	public boolean enabled = true;
	public boolean playSkillPreview = true;
	public boolean skipPonderAnimation = false;

	public static CatRealmWikiConfig get() {
		return instance;
	}

	public static Path getConfigPath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	public CatRealmWikiConfig copy() {
		CatRealmWikiConfig copy = new CatRealmWikiConfig();
		copy.enabled = enabled;
		copy.playSkillPreview = playSkillPreview;
		copy.skipPonderAnimation = skipPonderAnimation;
		return copy;
	}

	public static CatRealmWikiConfig fromJson(String json) {
		CatRealmWikiConfig parsed = GSON.fromJson(json, CatRealmWikiConfig.class);
		return parsed != null ? parsed : new CatRealmWikiConfig();
	}

	public String toJson() {
		return GSON.toJson(this);
	}

	public static void load() {
		Path path = getConfigPath();
		instance = readOrMigrateFromPath(path);
		save();
	}

	public static void reloadAndApply() {
		CatRealmWikiConfig previous = instance.copy();
		CatRealmWikiConfig loaded = readOrMigrateFromPath(getConfigPath());
		instance = loaded;
		save();
		applyRuntimeChanges(previous, loaded);
	}

	public static void applyAndSave(CatRealmWikiConfig next) {
		CatRealmWikiConfig previous = instance.copy();
		CatRealmWikiConfig sanitized = next != null ? next.copy() : new CatRealmWikiConfig();
		instance = sanitized;
		save();
		applyRuntimeChanges(previous, sanitized);
	}

	public static void save() {
		Path path = getConfigPath();
		CatRealmWikiConfig current = instance;
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(current, writer);
			}
		} catch (IOException e) {
			CatRealmWikiClient.LOGGER.warn("[CRWiki] Failed to save config {}", path, e);
		}
	}

	static CatRealmWikiConfig readOrMigrateFromPath(Path path) {
		CatRealmWikiConfig loaded = new CatRealmWikiConfig();
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				CatRealmWikiConfig parsed = GSON.fromJson(reader, CatRealmWikiConfig.class);
				if (parsed != null) {
					loaded = parsed;
				}
			} catch (IOException | JsonParseException e) {
				CatRealmWikiClient.LOGGER.warn("[CRWiki] Failed to read config {}, using defaults.", path, e);
			}
		} else if (path.getParent() != null) {
			Optional<JsonObject> legacyRoot = LegacyConfigMigrator.readLegacyRoot(path.getParent());
			if (legacyRoot.isPresent()) {
				Optional<CatRealmWikiConfig> migrated = LegacyConfigMigrator.readSection(
						legacyRoot.get(),
						"wiki",
						CatRealmWikiConfig.class
				);
				if (migrated.isPresent()) {
					loaded = migrated.get();
					CatRealmWikiClient.LOGGER.info("[CRWiki] Migrated wiki settings from legacy {}.", LegacyConfigMigrator.LEGACY_CONFIG_FILE);
				}
			}
		}
		return loaded;
	}

	private static void applyRuntimeChanges(CatRealmWikiConfig previous, CatRealmWikiConfig current) {
		if (!previous.enabled && current.enabled) {
			WikiDataManager.get().refreshIndexAsync(false);
			if (CatrealmGateway.get().isReady()) {
				CatrealmGateway.get().items().request();
			}
		}
	}
}
