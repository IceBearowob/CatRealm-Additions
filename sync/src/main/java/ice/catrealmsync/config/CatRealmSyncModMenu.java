package ice.catrealmsync.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ice.catrealmcore.config.CatRealmConfigRegistry;

/**
 * Optional Mod Menu integration for CatRealm Sync.
 */
public final class CatRealmSyncModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> CatRealmConfigRegistry.createScreen(parent, SyncConfigTabs.SYNC_TAB_ID);
	}
}
