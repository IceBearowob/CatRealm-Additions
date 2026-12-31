package ice.catrealmwiki;

import cat.realm.gateway.api.CatrealmGateway;
import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.CatRealmCoreClient;
import ice.catrealmcore.compat.McInputCompat;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmwiki.command.WikiCommands;
import ice.catrealmwiki.config.CatRealmWikiConfig;
import ice.catrealmwiki.config.WikiConfigTab;
import ice.catrealmwiki.wiki.CatRealmWikiIndexScreen;
import ice.catrealmwiki.wiki.CatRealmWikiScreen;
import ice.catrealmwiki.wiki.WikiDataManager;
import ice.catrealmwiki.wiki.WikiItemResolver;
import ice.catrealmwiki.wiki.WikiPonderController;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for CatRealm Wiki (in-game Ponder Wiki, catalog, recipes, and MP4 skill previews).
 */
public final class CatRealmWikiClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-wiki";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static boolean pendingOpenWikiIndex;
	private static @Nullable String pendingWikiQuery;
	private static @Nullable KeyMapping openWikiIndexKey;

	public static void requestOpenWikiIndexScreen(@Nullable String initialQuery) {
		pendingWikiQuery = initialQuery;
		pendingOpenWikiIndex = true;
	}

	@Override
	public void onInitializeClient() {
		CatRealmCoreClient.ensureInitialized();
		CatRealmWikiConfig.load();

		KeyMapping.Category keyCategory = CatRealmCoreClient.getMainKeyCategory();
		openWikiIndexKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-wiki.open_wiki_index",
				McInputCompat.keyboardType(),
				InputConstants.UNKNOWN.getValue(),
				keyCategory
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean openWikiRequested = pendingOpenWikiIndex;
			String wikiQuery = pendingWikiQuery;
			pendingOpenWikiIndex = false;
			pendingWikiQuery = null;
			if (openWikiIndexKey != null) {
				while (openWikiIndexKey.consumeClick()) {
					openWikiRequested = true;
				}
			}
			if (McScreenCompat.getScreen(client) == null && openWikiRequested && CatRealmWikiConfig.get().enabled) {
				CatRealmWikiIndexScreen.Tab tab = (wikiQuery != null && !wikiQuery.isBlank())
						? CatRealmWikiIndexScreen.Tab.ALL
						: CatRealmWikiIndexScreen.Tab.CREATURES;
				McScreenCompat.setScreen(client, CatRealmWikiScreen.forCatalog(null, tab, wikiQuery));
			}
		});

		// Ensure Gateway items are requested even when catrealm-wiki is installed without catrealm-sync.
		// CatrealmGateway deduplicates section requests across mods within 30s.
		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.onReady(() -> {
			if (CatRealmWikiConfig.get().enabled) {
				gateway.items().request();
			}
		});

		WikiDataManager.get().init();
		WikiItemResolver.init();
		WikiPonderController.init(keyCategory);

		CatRealmConfigRegistry.registerTab(new WikiConfigTab());
		CatRealmConfigRegistry.registerSyncAction(
				20,
				() -> CatRealmWikiConfig.get().enabled,
				() -> {
					if (!CatRealmWikiConfig.get().enabled) {
						return false;
					}
					WikiDataManager.get().refreshIndexAsync(true);
					if (CatrealmGateway.get().isReady()) {
						CatrealmGateway.get().items().request();
					}
					return true;
				}
		);
		CatRealmConfigRegistry.registerCacheClearAction(
				20,
				"wiki",
				"Wiki",
				() -> CatRealmWikiConfig.get().enabled,
				() -> WikiDataManager.get().clearCaches()
		);
		CatRealmConfigRegistry.registerReloadAction(CatRealmWikiConfig::reloadAndApply);

		WikiCommands.init();
		LOGGER.info("CatRealm Wiki client initialized.");
	}
}
