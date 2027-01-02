package ice.catrealmcore;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.command.CatRealmCommandRegistry;
import ice.catrealmcore.compat.McInputCompat;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.server.CatRealmServerTracker;
import ice.catrealmcore.util.CatRealmHttp;
import ice.catrealmcore.util.LegacyConfigMigrator;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Shared client-side core initializer for CatRealm Tools modules.
 */
public final class CatRealmCoreClient implements ClientModInitializer {
	public static final String MOD_ID = "catrealm-core";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final int PENDING_OPEN_TTL_TICKS = 40;

	private record PendingConfigOpen(@Nullable String tabId, int remainingTicks) {
	}

	private static volatile KeyMapping.@Nullable Category mainKeyCategory;
	private static boolean initialized;
	private static final AtomicReference<@Nullable PendingConfigOpen> PENDING_CONFIG_OPEN = new AtomicReference<>();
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
		PENDING_CONFIG_OPEN.set(new PendingConfigOpen(tabId, PENDING_OPEN_TTL_TICKS));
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
			boolean keyClicked = false;
			if (openConfigKey != null) {
				while (openConfigKey.consumeClick()) {
					keyClicked = true;
				}
			}
			PendingConfigOpen pending = PENDING_CONFIG_OPEN.get();
			if (McScreenCompat.getScreen(client) == null) {
				if (pending != null && PENDING_CONFIG_OPEN.compareAndSet(pending, null)) {
					McScreenCompat.setScreen(client, CatRealmConfigRegistry.createScreen(null, pending.tabId()));
				} else if (keyClicked) {
					McScreenCompat.setScreen(client, CatRealmConfigRegistry.createScreen(null, null));
				}
			} else if (pending != null) {
				int nextTicks = pending.remainingTicks() - 1;
				PENDING_CONFIG_OPEN.compareAndSet(
						pending,
						nextTicks > 0 ? new PendingConfigOpen(pending.tabId(), nextTicks) : null
				);
			}
		});

		ClientLifecycleEvents.CLIENT_STARTED.register(client -> LegacyConfigMigrator.clearCache());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> CatRealmHttp.shutdown());

		CatRealmCommandRegistry.init();
		LOGGER.info("[CRCore] CatRealm Core initialized.");
	}

	@Override
	public void onInitializeClient() {
		ensureInitialized();
	}
}
