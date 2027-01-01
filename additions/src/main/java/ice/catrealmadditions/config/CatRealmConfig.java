package ice.catrealmadditions.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.gui.CatRealmGuiSplitClickEnhancer;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import ice.catrealmadditions.warp.PublicWarpSuggestionFeature;
import ice.catrealmcore.util.LegacyConfigMigrator;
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

	public ChatLinksConfig chatLinks = new ChatLinksConfig();
	public ChatLogConfig chatLog = new ChatLogConfig();
	public PublicWarpConfig publicWarp = new PublicWarpConfig();
	public SoundConfig sound = new SoundConfig();
	public GuiConfig gui = new GuiConfig();

	public static final class ChatLinksConfig {
		public boolean enabled = true;
		public boolean commandLinks = true;
		public boolean skipCommandConfirm = false;
		public boolean webLinks = true;
		public boolean playerLinks = true;
		public boolean showPlayerUuid = true;
		public boolean showPlayerHeads = true;
		public boolean mailLinks = true;
		public boolean whisperReply = true;

		public ChatLinksConfig copy() {
			ChatLinksConfig copy = new ChatLinksConfig();
			copy.enabled = enabled;
			copy.commandLinks = commandLinks;
			copy.skipCommandConfirm = skipCommandConfirm;
			copy.webLinks = webLinks;
			copy.playerLinks = playerLinks;
			copy.showPlayerUuid = showPlayerUuid;
			copy.showPlayerHeads = showPlayerHeads;
			copy.mailLinks = mailLinks;
			copy.whisperReply = whisperReply;
			return copy;
		}
	}

	public static final class ChatLogConfig {
		public boolean enabled = true;

		public ChatLogConfig copy() {
			ChatLogConfig copy = new ChatLogConfig();
			copy.enabled = enabled;
			return copy;
		}
	}

	public static final class PublicWarpConfig {
		public boolean enabled = true;

		public PublicWarpConfig copy() {
			PublicWarpConfig copy = new PublicWarpConfig();
			copy.enabled = enabled;
			return copy;
		}
	}

	public static final class SoundConfig {
		public boolean enabled = true;
		public double musicVolume = 1.0;
		public double sfxVolume = 1.0;

		public SoundConfig copy() {
			SoundConfig copy = new SoundConfig();
			copy.enabled = enabled;
			copy.musicVolume = musicVolume;
			copy.sfxVolume = sfxVolume;
			return copy;
		}
	}

	public static final class GuiConfig {
		public boolean mailComposeSplitClick = true;

		public GuiConfig copy() {
			GuiConfig copy = new GuiConfig();
			copy.mailComposeSplitClick = mailComposeSplitClick;
			return copy;
		}
	}

	public static CatRealmConfig get() {
		return instance;
	}

	public static Path getConfigPath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	public CatRealmConfig copy() {
		CatRealmConfig copy = new CatRealmConfig();
		copy.chatLinks = chatLinks != null ? chatLinks.copy() : new ChatLinksConfig();
		copy.chatLog = chatLog != null ? chatLog.copy() : new ChatLogConfig();
		copy.publicWarp = publicWarp != null ? publicWarp.copy() : new PublicWarpConfig();
		copy.sound = sound != null ? sound.copy() : new SoundConfig();
		copy.gui = gui != null ? gui.copy() : new GuiConfig();
		copy.sanitize();
		return copy;
	}

	public static CatRealmConfig fromJson(String json) {
		CatRealmConfig parsed = GSON.fromJson(json, CatRealmConfig.class);
		CatRealmConfig loaded = parsed != null ? parsed : new CatRealmConfig();
		loaded.sanitize();
		return loaded;
	}

	public String toJson() {
		sanitize();
		return GSON.toJson(this);
	}

	public static void load() {
		Path path = getConfigPath();
		// Snapshot legacy monolithic JSON in memory before rewriting, so sibling split modules
		// (catrealm-sync / catrealm-wiki) can still migrate their sections during this launch.
		LegacyConfigMigrator.preloadLegacyRoot(path.getParent());
		CatRealmConfig loaded = readFromPath(path);
		instance = loaded;
		save();
	}

	public static void reloadAndApply() {
		CatRealmConfig previous = instance.copy();
		CatRealmConfig loaded = readFromPath(getConfigPath());
		instance = loaded;
		save();
		applyRuntimeChanges(previous, loaded);
	}

	public static void applyAndSave(CatRealmConfig next) {
		CatRealmConfig previous = instance.copy();
		CatRealmConfig sanitized = next != null ? next.copy() : new CatRealmConfig();
		instance = sanitized;
		save();
		applyRuntimeChanges(previous, sanitized);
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

	private static CatRealmConfig readFromPath(Path path) {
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
		return loaded;
	}

	private static void applyRuntimeChanges(CatRealmConfig previous, CatRealmConfig current) {
		if (previous.sound.enabled != current.sound.enabled
				|| previous.sound.musicVolume != current.sound.musicVolume
				|| previous.sound.sfxVolume != current.sound.sfxVolume) {
			CatRealmSoundRouter.refreshVolumes();
		}
		if (previous.gui.mailComposeSplitClick && !current.gui.mailComposeSplitClick) {
			CatRealmGuiSplitClickEnhancer.clearState();
		}
		if (previous.publicWarp.enabled != current.publicWarp.enabled) {
			PublicWarpSuggestionFeature.onEnabledChanged(current.publicWarp.enabled);
		}
	}

	public void sanitize() {
		if (chatLinks == null) {
			chatLinks = new ChatLinksConfig();
		}
		if (chatLog == null) {
			chatLog = new ChatLogConfig();
		}
		if (publicWarp == null) {
			publicWarp = new PublicWarpConfig();
		}
		if (sound == null) {
			sound = new SoundConfig();
		}
		if (gui == null) {
			gui = new GuiConfig();
		}
		sound.musicVolume = CatRealmSoundRouter.clampVolume(sound.musicVolume);
		sound.sfxVolume = CatRealmSoundRouter.clampVolume(sound.sfxVolume);
	}
}
