package ice.catrealmadditions;

import ice.catrealmadditions.command.CatRealmCommands;
import ice.catrealmadditions.server.CatRealmServerTracker;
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
		CatRealmServerTracker.init();
		CatRealmCommands.init();
		LOGGER.info("CatRealm Additions client initialized.");
	}
}
