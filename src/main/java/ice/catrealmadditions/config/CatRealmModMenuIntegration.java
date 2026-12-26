package ice.catrealmadditions.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu entrypoint exposing the native CatRealm Additions config screen.
 */
public final class CatRealmModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return CatRealmConfigScreen::new;
	}
}
