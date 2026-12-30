package ice.catrealmadditions.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ice.catrealmcore.config.CatRealmConfigRegistry;

/**
 * Optional Mod Menu integration for CatRealm Additions.
 */
public final class CatRealmModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> CatRealmConfigRegistry.createScreen(parent, AdditionsConfigTab.TAB_ID);
	}
}
