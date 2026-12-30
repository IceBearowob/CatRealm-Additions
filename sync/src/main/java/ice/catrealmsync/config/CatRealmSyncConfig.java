package ice.catrealmsync.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.util.LegacyConfigMigrator;
import ice.catrealmsync.CatRealmSyncClient;
import ice.catrealmsync.emoji.EmojiSyncManager;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import ice.catrealmsync.mobhud.CatRealmRadarMobService;
import ice.catrealmsync.special.SpecialSyncManager;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * JSON configuration for CatRealm Sync stored in config/catrealm-sync.json.
 * Migrates sections from legacy config/catrealm-additions.json on first run if absent.
 */
public final class CatRealmSyncConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "catrealm-sync.json";

	private static volatile CatRealmSyncConfig instance = new CatRealmSyncConfig();

	public SpecialSyncConfig specialSync = new SpecialSyncConfig();
	public EmojiSyncConfig emojiSync = new EmojiSyncConfig();
	public MobHudConfig mobHud = new MobHudConfig();
	public XaeroRadarConfig xaeroRadar = new XaeroRadarConfig();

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

	public static CatRealmSyncConfig get() {
		return instance;
	}

	public static Path getConfigPath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	public CatRealmSyncConfig copy() {
		CatRealmSyncConfig copy = new CatRealmSyncConfig();
		copy.specialSync = specialSync != null ? specialSync.copy() : new SpecialSyncConfig();
		copy.emojiSync = emojiSync != null ? emojiSync.copy() : new EmojiSyncConfig();
		copy.mobHud = mobHud != null ? mobHud.copy() : new MobHudConfig();
		copy.xaeroRadar = xaeroRadar != null ? xaeroRadar.copy() : new XaeroRadarConfig();
		copy.sanitize();
		return copy;
	}

	public static CatRealmSyncConfig fromJson(String json) {
		CatRealmSyncConfig parsed = GSON.fromJson(json, CatRealmSyncConfig.class);
		CatRealmSyncConfig loaded = parsed != null ? parsed : new CatRealmSyncConfig();
		loaded.sanitize();
		return loaded;
	}

	public String toJson() {
		sanitize();
		return GSON.toJson(this);
	}

	public static void load() {
		Path path = getConfigPath();
		CatRealmSyncConfig loaded = readOrMigrateFromPath(path);
		instance = loaded;
		save();
	}

	public static void reloadAndApply() {
		CatRealmSyncConfig previous = instance.copy();
		CatRealmSyncConfig loaded = readOrMigrateFromPath(getConfigPath());
		instance = loaded;
		save();
		applyRuntimeChanges(previous, loaded);
	}

	public static void applyAndSave(CatRealmSyncConfig next) {
		CatRealmSyncConfig previous = instance.copy();
		CatRealmSyncConfig sanitized = next != null ? next.copy() : new CatRealmSyncConfig();
		instance = sanitized;
		save();
		applyRuntimeChanges(previous, sanitized);
	}

	public static void save() {
		Path path = getConfigPath();
		CatRealmSyncConfig current = instance;
		current.sanitize();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(current, writer);
			}
		} catch (IOException e) {
			CatRealmSyncClient.LOGGER.warn("[CRSync] Failed to save config {}", path, e);
		}
	}

	static CatRealmSyncConfig readOrMigrateFromPath(Path path) {
		CatRealmSyncConfig loaded = new CatRealmSyncConfig();
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				CatRealmSyncConfig parsed = GSON.fromJson(reader, CatRealmSyncConfig.class);
				if (parsed != null) {
					loaded = parsed;
				}
			} catch (IOException | JsonParseException e) {
				CatRealmSyncClient.LOGGER.warn("[CRSync] Failed to read config {}, using defaults.", path, e);
			}
		} else if (path.getParent() != null) {
			Optional<JsonObject> legacyRoot = LegacyConfigMigrator.readLegacyRoot(path.getParent());
			if (legacyRoot.isPresent()) {
				JsonObject root = legacyRoot.get();
				boolean migrated = false;
				Optional<SpecialSyncConfig> legacySpecial = LegacyConfigMigrator.readSection(root, "specialSync", SpecialSyncConfig.class);
				if (legacySpecial.isPresent()) {
					loaded.specialSync = legacySpecial.get();
					migrated = true;
				}
				Optional<EmojiSyncConfig> legacyEmoji = LegacyConfigMigrator.readSection(root, "emojiSync", EmojiSyncConfig.class);
				if (legacyEmoji.isPresent()) {
					loaded.emojiSync = legacyEmoji.get();
					migrated = true;
				}
				Optional<MobHudConfig> legacyMobHud = LegacyConfigMigrator.readSection(root, "mobHud", MobHudConfig.class);
				if (legacyMobHud.isPresent()) {
					loaded.mobHud = legacyMobHud.get();
					migrated = true;
				}
				Optional<XaeroRadarConfig> legacyXaero = LegacyConfigMigrator.readSection(root, "xaeroRadar", XaeroRadarConfig.class);
				if (legacyXaero.isPresent()) {
					loaded.xaeroRadar = legacyXaero.get();
					migrated = true;
				}
				if (migrated) {
					CatRealmSyncClient.LOGGER.info("[CRSync] Migrated sync settings from legacy {}.", LegacyConfigMigrator.LEGACY_CONFIG_FILE);
				}
			}
		}
		loaded.sanitize();
		return loaded;
	}

	private static void applyRuntimeChanges(CatRealmSyncConfig previous, CatRealmSyncConfig current) {
		if (!SyncGatewayBridge.isItemsSkipped()) {
			boolean specialChanged = previous.specialSync.enabled != current.specialSync.enabled
					|| previous.specialSync.addCatRealmTabs != current.specialSync.addCatRealmTabs
					|| previous.specialSync.addToVanillaTabs != current.specialSync.addToVanillaTabs;
			if (specialChanged) {
				SpecialSyncManager.scheduleCreativeTabRebuild();
			}
		}
		if (!SyncGatewayBridge.needsItemsSync(previous)
				&& SyncGatewayBridge.needsItemsSync(current)
				&& SyncGatewayBridge.isGatewayReady()) {
			SyncGatewayBridge.requestItems();
		}

		if (!SyncGatewayBridge.isEmojisSkipped()) {
			if (!previous.emojiSync.enabled && current.emojiSync.enabled && SyncGatewayBridge.isGatewayReady()) {
				SyncGatewayBridge.requestEmojis();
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
			if (!SyncGatewayBridge.isBlocksSkipped()
					&& !wasBlocksEnabled
					&& nowBlocksEnabled
					&& SyncGatewayBridge.isGatewayReady()) {
				SyncGatewayBridge.requestBlocks();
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
	}

	public void sanitize() {
		if (specialSync == null) {
			specialSync = new SpecialSyncConfig();
		}
		if (emojiSync == null) {
			emojiSync = new EmojiSyncConfig();
		}
		if (mobHud == null) {
			mobHud = new MobHudConfig();
		}
		if (xaeroRadar == null) {
			xaeroRadar = new XaeroRadarConfig();
		}
		emojiSync.splitSendIntervalMs = Math.clamp(emojiSync.splitSendIntervalMs, 0, 10000);
		emojiSync.maxRecentEmojis = Math.clamp(emojiSync.maxRecentEmojis, 0, 128);
		mobHud.refreshIntervalMs = Math.clamp(mobHud.refreshIntervalMs, 500, 5000);
	}
}
