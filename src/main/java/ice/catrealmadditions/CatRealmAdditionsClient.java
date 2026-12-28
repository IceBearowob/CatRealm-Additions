package ice.catrealmadditions;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.command.CatRealmCommands;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.config.CatRealmConfigScreen;
import ice.catrealmadditions.emoji.EmojiChatDispatcher;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.special.SpecialSyncManager;
import ice.catrealmadditions.wiki.WikiDataManager;
import ice.catrealmadditions.wiki.WikiItemResolver;
import ice.catrealmadditions.wiki.WikiPonderController;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Additions.
 */
public final class CatRealmAdditionsClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-additions";
	public static final String OFFICIAL_SPECIAL_SYNC_MOD_ID = ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID;
	public static final String OFFICIAL_EMOJI_SYNC_MOD_ID = ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID;
	public static final String MYCOMPASS_MOD_ID = ModCompat.MYCOMPASS_MOD_ID;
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

		String specialConflict = ModCompat.getSpecialSyncConflictModId();
		String emojiConflict = ModCompat.getEmojiSyncConflictModId();
		String mobHudConflict = ModCompat.getMobHudConflictModId();
		String whisperConflict = ModCompat.getWhisperReplyConflictModId();

		boolean skipSpecialSync = specialConflict != null;
		boolean skipEmojiSync = emojiConflict != null;
		boolean skipMobHud = mobHudConflict != null;

		if (skipSpecialSync) {
			LOGGER.info("[CRAdd] Detected mod '{}'; skipping built-in SpecialSync.", specialConflict);
		} else {
			SpecialSyncManager.init();
		}

		if (skipEmojiSync) {
			LOGGER.info("[CRAdd] Detected mod '{}'; skipping built-in EmojiSync.", emojiConflict);
		} else {
			EmojiImageCache.get().init();
			EmojiChatDispatcher.init();
			EmojiSyncManager.init();
		}

		if (skipMobHud) {
			LOGGER.info("[CRAdd] Detected mod '{}'; skipping built-in Jade MobHud & custom block display.", mobHudConflict);
			if (ModCompat.isXaeroMinimapLoaded()) {
				CatRealmDisplayItemResolver.init();
			}
		} else {
			CatRealmCustomBlockIndex.init();
			CatRealmDisplayItemResolver.init();
			CatRealmMobLookService.init();
		}

		CatRealmRadarMobService.init();

		if (whisperConflict != null) {
			LOGGER.info("[CRAdd] Detected mod '{}'; disabling whisper quick-reply button while keeping compatible chat links.", whisperConflict);
		}

		CatRealmGatewayBridge.init(skipSpecialSync, skipEmojiSync, skipMobHud);
		GatewayPlayerIndex.init();
		ChatLinkService.init();
		WikiDataManager.get().init();
		WikiItemResolver.init();
		WikiPonderController.init(keyCategory);
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
