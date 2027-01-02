package ice.catrealmsync;

import ice.catrealmcore.CatRealmCoreClient;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmsync.command.SyncCommands;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.config.SyncConfigTabs;
import ice.catrealmsync.emoji.EmojiChatDispatcher;
import ice.catrealmsync.emoji.EmojiImageCache;
import ice.catrealmsync.emoji.EmojiSyncManager;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import ice.catrealmsync.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmsync.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import ice.catrealmsync.mobhud.CatRealmRadarMobService;
import ice.catrealmsync.special.SpecialSyncManager;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Sync (SpecialSync, EmojiSync, Jade MobHud, and Xaero Radar).
 */
public final class CatRealmSyncClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-sync";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		CatRealmCoreClient.ensureInitialized();
		CatRealmSyncConfig.load();

		String specialConflict = ModCompat.getSpecialSyncConflictModId();
		String emojiConflict = ModCompat.getEmojiSyncConflictModId();
		String mobHudConflict = ModCompat.getMobHudConflictModId();

		boolean skipSpecialSync = specialConflict != null;
		boolean skipEmojiSync = emojiConflict != null;
		boolean skipMobHud = mobHudConflict != null;

		if (skipSpecialSync) {
			LOGGER.info("[CRSync] Detected mod '{}'; skipping built-in SpecialSync.", specialConflict);
		} else {
			SpecialSyncManager.init();
		}

		if (skipEmojiSync) {
			LOGGER.info("[CRSync] Detected mod '{}'; skipping built-in EmojiSync.", emojiConflict);
		} else {
			EmojiImageCache.get().init();
			EmojiChatDispatcher.init();
			EmojiSyncManager.init();
		}

		if (skipMobHud) {
			LOGGER.info("[CRSync] Detected mod '{}'; skipping built-in Jade MobHud & custom block display.", mobHudConflict);
			if (ModCompat.isXaeroMinimapLoaded()) {
				CatRealmDisplayItemResolver.init();
			}
		} else {
			CatRealmCustomBlockIndex.init();
			CatRealmDisplayItemResolver.init();
			CatRealmMobLookService.init();
		}

		if (ModCompat.isXaeroMinimapLoaded()) {
			CatRealmRadarMobService.init();
		}
		SyncGatewayBridge.init(skipSpecialSync, skipEmojiSync, skipMobHud);

		SyncConfigTabs.register();
		CatRealmConfigRegistry.registerSyncAction(
				10,
				() -> SyncGatewayBridge.isGatewayReady() && SyncGatewayBridge.hasAnyConfiguredSection(CatRealmSyncConfig.get()),
				() -> SyncGatewayBridge.isGatewayReady() && SyncGatewayBridge.requestConfiguredSections()
		);
		CatRealmConfigRegistry.registerCacheClearAction(
				10,
				"emoji",
				"表情",
				() -> !SyncGatewayBridge.isEmojisSkipped(),
				() -> !SyncGatewayBridge.isEmojisSkipped() ? EmojiImageCache.get().clearAllCaches() : 0
		);
		CatRealmConfigRegistry.registerReloadAction(CatRealmSyncConfig::reloadAndApply);

		SyncCommands.init();
		LOGGER.info("CatRealm Sync client initialized.");
	}
}
