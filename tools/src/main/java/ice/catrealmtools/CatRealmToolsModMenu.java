package ice.catrealmtools;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ice.catrealmcore.config.CatRealmConfigRegistry;

/**
 * Optional Mod Menu integration allowing users to open the unified CatRealm settings screen
 * directly from the CatRealm Tools bundle entry.
 */
public final class CatRealmToolsModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> CatRealmConfigRegistry.createScreen(parent, null);
	}
}
