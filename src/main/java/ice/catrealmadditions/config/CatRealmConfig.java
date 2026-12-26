package ice.catrealmadditions.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import ice.catrealmadditions.CatRealmAdditionsClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * JSON configuration for CatRealm Additions stored in config/catrealm-additions.json.
 */
public final class CatRealmConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "catrealm-additions.json";

	private static volatile CatRealmConfig instance = new CatRealmConfig();

	public SpecialSyncConfig specialSync = new SpecialSyncConfig();
	public EmojiSyncConfig emojiSync = new EmojiSyncConfig();

	public static final class SpecialSyncConfig {
		public boolean enabled = true;
		public boolean addCatRealmTabs = true;
		public boolean addToVanillaTabs = false;
	}

	public static final class EmojiSyncConfig {
		public boolean enabled = true;
		public boolean animateGifOnHover = true;
		public boolean keepChannelPrefix = true;
		public boolean closeChatAfterSend = true;
		public int splitSendIntervalMs = 1050;
		public int maxGpuTextures = 256;
		public int maxDiskCacheEntries = 2000;
		public int maxRecentEmojis = 24;
	}

	public static CatRealmConfig get() {
		return instance;
	}

	public static Path getConfigPath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	public static void load() {
		Path path = getConfigPath();
		CatRealmConfig loaded = new CatRealmConfig();
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				CatRealmConfig parsed = GSON.fromJson(reader, CatRealmConfig.class);
				if (parsed != null) {
					loaded = parsed;
				}
			} catch (IOException | JsonParseException e) {
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to read config {}, using defaults.", path, e);
			}
		}
		loaded.sanitize();
		instance = loaded;
		save();
	}

	public static void save() {
		Path path = getConfigPath();
		CatRealmConfig current = instance;
		current.sanitize();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(current, writer);
			}
		} catch (IOException e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to save config {}", path, e);
		}
	}

	private void sanitize() {
		if (specialSync == null) {
			specialSync = new SpecialSyncConfig();
		}
		if (emojiSync == null) {
			emojiSync = new EmojiSyncConfig();
		}
		emojiSync.splitSendIntervalMs = Math.clamp(emojiSync.splitSendIntervalMs, 0, 10000);
		emojiSync.maxGpuTextures = Math.clamp(emojiSync.maxGpuTextures, 32, 1024);
		emojiSync.maxDiskCacheEntries = Math.clamp(emojiSync.maxDiskCacheEntries, 100, 10000);
		emojiSync.maxRecentEmojis = Math.clamp(emojiSync.maxRecentEmojis, 0, 128);
	}
}
