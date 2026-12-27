package ice.catrealmadditions;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.command.CatRealmCommands;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.config.CatRealmConfigScreen;
import ice.catrealmadditions.emoji.EmojiChatDispatcher;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.special.SpecialSyncManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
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

	private static boolean pendingOpenConfigScreen;
	private static KeyMapping openConfigKey;

	public static void requestOpenConfigScreen() {
		pendingOpenConfigScreen = true;
	}

	@Override
	public void onInitializeClient() {
		CatRealmConfig.load();
		CatRealmServerTracker.init();

		KeyMapping.Category keyCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openConfigKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-additions.open_config",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				keyCategory
		));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean openRequested = pendingOpenConfigScreen;
			pendingOpenConfigScreen = false;
			while (openConfigKey.consumeClick()) {
				openRequested = true;
			}
			if (openRequested && client.gui.screen() == null) {
				client.gui.setScreen(new CatRealmConfigScreen(null));
			}
		});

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

		CatRealmCustomBlockIndex.init();
		CatRealmDisplayItemResolver.init();
		CatRealmGatewayBridge.init(skipSpecialSync, skipEmojiSync);
		CatRealmMobLookService.init();
		GatewayPlayerIndex.init();
		ChatLinkService.init();
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
