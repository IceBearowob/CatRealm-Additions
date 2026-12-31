package ice.catrealmcore;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.command.CatRealmCommandRegistry;
import ice.catrealmcore.compat.McInputCompat;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared client-side core initializer for CatRealm Tools modules.
 */
public final class CatRealmCoreClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-core";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static volatile KeyMapping.@Nullable Category mainKeyCategory;
	private static boolean initialized;
	private static boolean pendingOpenConfigScreen;
	private static @Nullable String pendingConfigTabId;
	private static @Nullable KeyMapping openConfigKey;

	public static synchronized KeyMapping.Category getMainKeyCategory() {
		if (mainKeyCategory == null) {
			mainKeyCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		}
		return mainKeyCategory;
	}

	public static void requestOpenConfigScreen() {
		requestOpenConfigScreen(null);
	}

	public static void requestOpenConfigScreen(@Nullable String tabId) {
		pendingConfigTabId = tabId;
		pendingOpenConfigScreen = true;
	}

	public static synchronized void ensureInitialized() {
		if (initialized) {
			return;
		}
		initialized = true;
		CatRealmServerTracker.init();

		KeyMapping.Category keyCategory = getMainKeyCategory();
		openConfigKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-core.open_config",
				McInputCompat.keyboardType(),
				InputConstants.UNKNOWN.getValue(),
				keyCategory
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean openConfigRequested = pendingOpenConfigScreen;
			String targetTab = pendingConfigTabId;
			pendingOpenConfigScreen = false;
			pendingConfigTabId = null;
			if (openConfigKey != null) {
				while (openConfigKey.consumeClick()) {
					openConfigRequested = true;
				}
			}
			if (openConfigRequested && McScreenCompat.getScreen(client) == null) {
				McScreenCompat.setScreen(client, CatRealmConfigRegistry.createScreen(null, targetTab));
			}
		});

		CatRealmCommandRegistry.init();
		LOGGER.info("[CRCore] CatRealm Core initialized.");
	}

	@Override
	public void onInitializeClient() {
		ensureInitialized();
	}
}
