package ice.catrealmwiki.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ice.catrealmcore.config.CatRealmConfigRegistry;

/**
 * Optional Mod Menu integration for CatRealm Wiki.
 */
public final class CatRealmWikiModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> CatRealmConfigRegistry.createScreen(parent, WikiConfigTab.TAB_ID);
	}
}
