package ice.catrealmadditions;

import ice.catrealmadditions.command.CatRealmCommands;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.EmojiChatDispatcher;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.special.SpecialSyncManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Additions.
 */
public final class CatRealmAdditionsClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-additions";
	public static final String OFFICIAL_SPECIAL_SYNC_MOD_ID = "special_sync";
	public static final String OFFICIAL_EMOJI_SYNC_MOD_ID = "emoji_sync";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		CatRealmConfig.load();
		CatRealmServerTracker.init();

		FabricLoader loader = FabricLoader.getInstance();
		boolean skipSpecialSync = loader.isModLoaded(OFFICIAL_SPECIAL_SYNC_MOD_ID);
		boolean skipEmojiSync = loader.isModLoaded(OFFICIAL_EMOJI_SYNC_MOD_ID);

		if (skipSpecialSync) {
			LOGGER.info("[CRAdd] Detected official mod '{}'; skipping built-in SpecialSync.", OFFICIAL_SPECIAL_SYNC_MOD_ID);
		} else {
			SpecialSyncManager.init();
		}

		if (skipEmojiSync) {
			LOGGER.info("[CRAdd] Detected official mod '{}'; skipping built-in EmojiSync.", OFFICIAL_EMOJI_SYNC_MOD_ID);
		} else {
			EmojiImageCache.get().init();
			EmojiChatDispatcher.init();
			EmojiSyncManager.init();
		}

		CatRealmGatewayBridge.init(skipSpecialSync, skipEmojiSync);
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
