package ice.catrealmadditions;

import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.ChatLogCleanFeature;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.chat.PlayerFaceCache;
import ice.catrealmadditions.command.AdditionsCommands;
import ice.catrealmadditions.config.AdditionsConfigTab;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.gui.CatRealmGuiSplitClickEnhancer;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import ice.catrealmadditions.warp.CatRealmEnvironmentTracker;
import ice.catrealmadditions.warp.PublicWarpSuggestionFeature;
import ice.catrealmcore.CatRealmCoreClient;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Additions (chat links, player heads, mail compose GUI, and sound routing).
 */
public final class CatRealmAdditionsClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-additions";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		CatRealmCoreClient.ensureInitialized();
		CatRealmConfig.load();

		String whisperConflict = ModCompat.getWhisperReplyConflictModId();
		String mailConflict = ModCompat.getMailLinksConflictModId();
		if (whisperConflict != null || mailConflict != null) {
			String chatConflict = mailConflict != null ? mailConflict : whisperConflict;
			LOGGER.info("[CRAdd] Detected mod '{}'; disabling mail links and whisper quick-reply while keeping compatible chat links.", chatConflict);
		}

		CatRealmEnvironmentTracker.init();
		GatewayPlayerIndex.init();
		ChatLinkService.init();
		ChatLogCleanFeature.init();
		PublicWarpSuggestionFeature.init();
		CatRealmGuiSplitClickEnhancer.init();
		CatRealmSoundRouter.init();

		CatRealmConfigRegistry.registerTab(new AdditionsConfigTab());
		CatRealmConfigRegistry.registerCacheClearAction(
				30,
				"faces",
				"頭像",
				() -> CatRealmConfig.get().chatLinks.showPlayerHeads,
				() -> PlayerFaceCache.get().clearAllCaches()
		);
		CatRealmConfigRegistry.registerReloadAction(CatRealmConfig::reloadAndApply);

		AdditionsCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
