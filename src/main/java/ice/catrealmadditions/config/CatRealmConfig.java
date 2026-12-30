package ice.catrealmadditions.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.gui.MailComposeGuiEnhancer;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import ice.catrealmadditions.special.SpecialSyncManager;
import ice.catrealmadditions.wiki.WikiDataManager;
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
	public ChatLinksConfig chatLinks = new ChatLinksConfig();
	public MobHudConfig mobHud = new MobHudConfig();
	public XaeroRadarConfig xaeroRadar = new XaeroRadarConfig();
	public WikiConfig wiki = new WikiConfig();
	public SoundConfig sound = new SoundConfig();
	public GuiConfig gui = new GuiConfig();

	public static final class SpecialSyncConfig {
		public boolean enabled = true;
		public boolean addCatRealmTabs = true;
		public boolean addToVanillaTabs = true;

		public SpecialSyncConfig copy() {
			SpecialSyncConfig copy = new SpecialSyncConfig();
			copy.enabled = enabled;
			copy.addCatRealmTabs = addCatRealmTabs;
			copy.addToVanillaTabs = addToVanillaTabs;
			return copy;
		}
	}

	public static final class EmojiSyncConfig {
		public boolean enabled = true;
		public boolean animateGifOnHover = true;
		public boolean keepChannelPrefix = true;
		public boolean closeChatAfterSend = true;
		public int splitSendIntervalMs = 1050;
		public int maxRecentEmojis = 24;

		public EmojiSyncConfig copy() {
			EmojiSyncConfig copy = new EmojiSyncConfig();
			copy.enabled = enabled;
			copy.animateGifOnHover = animateGifOnHover;
			copy.keepChannelPrefix = keepChannelPrefix;
			copy.closeChatAfterSend = closeChatAfterSend;
			copy.splitSendIntervalMs = splitSendIntervalMs;
			copy.maxRecentEmojis = maxRecentEmojis;
			return copy;
		}
	}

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

	public static final class MobHudConfig {
		public boolean enabled = true;
		public boolean customBlocks = true;
		public int refreshIntervalMs = 500;

		public MobHudConfig copy() {
			MobHudConfig copy = new MobHudConfig();
			copy.enabled = enabled;
			copy.customBlocks = customBlocks;
			copy.refreshIntervalMs = refreshIntervalMs;
			return copy;
		}
	}

	public static final class XaeroRadarConfig {
		public boolean enabled = true;
		public boolean showFurniture = true;
		public boolean showManaBalls = true;
		public boolean showMagicCircles = true;
		public boolean showMagicEntities = true;
		public boolean showMagicSummons = true;

		public XaeroRadarConfig copy() {
			XaeroRadarConfig copy = new XaeroRadarConfig();
			copy.enabled = enabled;
			copy.showFurniture = showFurniture;
			copy.showManaBalls = showManaBalls;
			copy.showMagicCircles = showMagicCircles;
			copy.showMagicEntities = showMagicEntities;
			copy.showMagicSummons = showMagicSummons;
			return copy;
		}
	}

	public static final class WikiConfig {
		public boolean enabled = true;
		public boolean playSkillPreview = true;
		public boolean skipPonderAnimation = false;

		public WikiConfig copy() {
			WikiConfig copy = new WikiConfig();
			copy.enabled = enabled;
			copy.playSkillPreview = playSkillPreview;
			copy.skipPonderAnimation = skipPonderAnimation;
			return copy;
		}
	}

	public static final class SoundConfig {
		public double musicVolume = 1.0;
		public double sfxVolume = 1.0;

		public SoundConfig copy() {
			SoundConfig copy = new SoundConfig();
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
		copy.specialSync = specialSync != null ? specialSync.copy() : new SpecialSyncConfig();
		copy.emojiSync = emojiSync != null ? emojiSync.copy() : new EmojiSyncConfig();
		copy.chatLinks = chatLinks != null ? chatLinks.copy() : new ChatLinksConfig();
		copy.mobHud = mobHud != null ? mobHud.copy() : new MobHudConfig();
		copy.xaeroRadar = xaeroRadar != null ? xaeroRadar.copy() : new XaeroRadarConfig();
		copy.wiki = wiki != null ? wiki.copy() : new WikiConfig();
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
		if (!CatRealmGatewayBridge.isItemsSkipped()) {
			boolean specialChanged = previous.specialSync.enabled != current.specialSync.enabled
					|| previous.specialSync.addCatRealmTabs != current.specialSync.addCatRealmTabs
					|| previous.specialSync.addToVanillaTabs != current.specialSync.addToVanillaTabs;
			if (specialChanged) {
				SpecialSyncManager.scheduleCreativeTabRebuild();
			}
		}
		if (!CatRealmGatewayBridge.needsItemsSync(previous)
				&& CatRealmGatewayBridge.needsItemsSync(current)
				&& CatRealmGatewayBridge.isGatewayReady()) {
			CatRealmGatewayBridge.requestItems();
		}

		if (!CatRealmGatewayBridge.isEmojisSkipped()) {
			if (!previous.emojiSync.enabled && current.emojiSync.enabled && CatRealmGatewayBridge.isGatewayReady()) {
				CatRealmGatewayBridge.requestEmojis();
			}
			if (previous.emojiSync.maxRecentEmojis != current.emojiSync.maxRecentEmojis) {
				EmojiSyncManager.trimRecentToConfig();
			}
		}

		if (!ModCompat.shouldSkipMobHud()) {
			if (previous.mobHud.enabled && !current.mobHud.enabled) {
				CatRealmMobLookService.clear();
			}
			boolean wasBlocksEnabled = previous.mobHud.enabled && previous.mobHud.customBlocks;
			boolean nowBlocksEnabled = current.mobHud.enabled && current.mobHud.customBlocks;
			if (!CatRealmGatewayBridge.isBlocksSkipped()
					&& !wasBlocksEnabled
					&& nowBlocksEnabled
					&& CatRealmGatewayBridge.isGatewayReady()) {
				CatRealmGatewayBridge.requestBlocks();
			}
		}

		if (previous.xaeroRadar.enabled && !current.xaeroRadar.enabled) {
			CatRealmRadarMobService.clear();
		} else if (previous.xaeroRadar.enabled != current.xaeroRadar.enabled
				|| previous.xaeroRadar.showFurniture != current.xaeroRadar.showFurniture
				|| previous.xaeroRadar.showManaBalls != current.xaeroRadar.showManaBalls
				|| previous.xaeroRadar.showMagicCircles != current.xaeroRadar.showMagicCircles
				|| previous.xaeroRadar.showMagicEntities != current.xaeroRadar.showMagicEntities
				|| previous.xaeroRadar.showMagicSummons != current.xaeroRadar.showMagicSummons) {
			CatRealmRadarMobService.markDirty();
		}

		if (!previous.wiki.enabled && current.wiki.enabled) {
			WikiDataManager.get().refreshIndexAsync(false);
		}

		if (previous.sound.musicVolume != current.sound.musicVolume
				|| previous.sound.sfxVolume != current.sound.sfxVolume) {
			CatRealmSoundRouter.refreshVolumes();
		}

		if (previous.gui.mailComposeSplitClick && !current.gui.mailComposeSplitClick) {
			MailComposeGuiEnhancer.clearState();
		}
	}

	public void sanitize() {
		if (specialSync == null) {
			specialSync = new SpecialSyncConfig();
		}
		if (emojiSync == null) {
			emojiSync = new EmojiSyncConfig();
		}
		if (chatLinks == null) {
			chatLinks = new ChatLinksConfig();
		}
		if (mobHud == null) {
			mobHud = new MobHudConfig();
		}
		if (xaeroRadar == null) {
			xaeroRadar = new XaeroRadarConfig();
		}
		if (wiki == null) {
			wiki = new WikiConfig();
		}
		if (sound == null) {
			sound = new SoundConfig();
		}
		if (gui == null) {
			gui = new GuiConfig();
		}
		emojiSync.splitSendIntervalMs = Math.clamp(emojiSync.splitSendIntervalMs, 0, 10000);
		emojiSync.maxRecentEmojis = Math.clamp(emojiSync.maxRecentEmojis, 0, 128);
		mobHud.refreshIntervalMs = Math.clamp(mobHud.refreshIntervalMs, 500, 5000);
		sound.musicVolume = CatRealmSoundRouter.clampVolume(sound.musicVolume);
		sound.sfxVolume = CatRealmSoundRouter.clampVolume(sound.sfxVolume);
	}
}
