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
import ice.catrealmadditions.gui.MailComposeGuiEnhancer;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.special.SpecialSyncManager;
import ice.catrealmadditions.wiki.CatRealmWikiIndexScreen;
import ice.catrealmadditions.wiki.CatRealmWikiScreen;
import ice.catrealmadditions.wiki.WikiDataManager;
import ice.catrealmadditions.wiki.WikiItemResolver;
import ice.catrealmadditions.wiki.WikiPonderController;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Additions.
 */
public final class CatRealmAdditionsClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-additions";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static boolean pendingOpenConfigScreen;
	private static boolean pendingOpenWikiIndex;
	private static @Nullable String pendingWikiQuery;
	private static KeyMapping openConfigKey;
	private static KeyMapping openWikiIndexKey;

	public static void requestOpenConfigScreen() {
		pendingOpenConfigScreen = true;
	}

	public static void requestOpenWikiIndexScreen(@Nullable String initialQuery) {
		pendingWikiQuery = initialQuery;
		pendingOpenWikiIndex = true;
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
		openWikiIndexKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-additions.open_wiki_index",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				keyCategory
		));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean openConfigRequested = pendingOpenConfigScreen;
			pendingOpenConfigScreen = false;
			while (openConfigKey.consumeClick()) {
				openConfigRequested = true;
			}
			boolean openWikiRequested = pendingOpenWikiIndex;
			String wikiQuery = pendingWikiQuery;
			pendingOpenWikiIndex = false;
			pendingWikiQuery = null;
			while (openWikiIndexKey.consumeClick()) {
				openWikiRequested = true;
			}
			if (client.gui.screen() == null) {
				if (openConfigRequested) {
					client.gui.setScreen(new CatRealmConfigScreen(null));
				} else if (openWikiRequested && CatRealmConfig.get().wiki.enabled) {
					CatRealmWikiIndexScreen.Tab tab = (wikiQuery != null && !wikiQuery.isBlank())
							? CatRealmWikiIndexScreen.Tab.ALL
							: CatRealmWikiIndexScreen.Tab.CREATURES;
					client.gui.setScreen(CatRealmWikiScreen.forCatalog(null, tab, wikiQuery));
				}
			}
		});

		String specialConflict = ModCompat.getSpecialSyncConflictModId();
		String emojiConflict = ModCompat.getEmojiSyncConflictModId();
		String mobHudConflict = ModCompat.getMobHudConflictModId();
		String whisperConflict = ModCompat.getWhisperReplyConflictModId();
		String mailConflict = ModCompat.getMailLinksConflictModId();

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

		if (whisperConflict != null || mailConflict != null) {
			String chatConflict = mailConflict != null ? mailConflict : whisperConflict;
			LOGGER.info("[CRAdd] Detected mod '{}'; disabling mail links and whisper quick-reply while keeping compatible chat links.", chatConflict);
		}

		CatRealmGatewayBridge.init(skipSpecialSync, skipEmojiSync, skipMobHud);
		GatewayPlayerIndex.init();
		ChatLinkService.init();
		MailComposeGuiEnhancer.init();
		WikiDataManager.get().init();
		WikiItemResolver.init();
		WikiPonderController.init(keyCategory);
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
