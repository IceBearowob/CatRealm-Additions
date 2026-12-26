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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Additions.
 */
public final class CatRealmAdditionsClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-additions";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		CatRealmConfig.load();
		CatRealmServerTracker.init();
		EmojiImageCache.get().init();
		EmojiChatDispatcher.init();
		SpecialSyncManager.init();
		EmojiSyncManager.init();
		CatRealmGatewayBridge.init();
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
