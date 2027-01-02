package ice.catrealmcore.config;

import ice.catrealmcore.CatRealmCoreClient;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Shared registry allowing CatRealm modules (Additions, Sync, Wiki) to contribute config tabs
 * and maintenance actions into a single unified config screen.
 */
public final class CatRealmConfigRegistry {
	public interface ConfigScreenHost {
		Font font();

		void refreshAll();

		void setFeedback(Component message);

		@Deprecated
		boolean canSyncNow();

		@Deprecated
		boolean canClearCache();

		@Deprecated
		void triggerSyncNow();

		@Deprecated
		void triggerClearCache();
	}

	public interface ConfigTabSession {
		void populate(CatRealmConfigUi.ConfigList list, ConfigScreenHost host);

		void refreshWidgetStates();

		void resetToDefaults();

		void saveAndApply();

		default boolean handleKeyPressed(KeyEvent event) {
			return false;
		}

		default void onTabDeselected() {
		}
	}

	public interface ConfigTabProvider {
		String id();

		int order();

		Component title();

		ConfigTabSession createSession();
	}

	public record SyncAction(int order, BooleanSupplier canRun, BooleanSupplier trigger) {
	}

	public record CacheClearAction(int order, String id, String label, BooleanSupplier canRun, IntSupplier clear) {
	}

	private static final Object REGISTRY_LOCK = new Object();
	private static final Map<String, ConfigTabProvider> TABS_BY_ID = new LinkedHashMap<>();
	private static final List<SyncAction> SYNC_ACTIONS = new ArrayList<>();
	private static final Map<String, CacheClearAction> CACHE_CLEAR_BY_ID = new LinkedHashMap<>();
	private static final List<Runnable> RELOAD_ACTIONS = new ArrayList<>();

	private static volatile List<ConfigTabProvider> cachedTabs = List.of();
	private static volatile List<SyncAction> cachedSyncActions = List.of();
	private static volatile List<CacheClearAction> cachedCacheClearActions = List.of();
	private static volatile List<Runnable> cachedReloadActions = List.of();

	private CatRealmConfigRegistry() {
	}

	public static void registerTab(ConfigTabProvider provider) {
		synchronized (REGISTRY_LOCK) {
			TABS_BY_ID.put(provider.id(), provider);
			List<ConfigTabProvider> sorted = new ArrayList<>(TABS_BY_ID.values());
			sorted.sort(Comparator.comparingInt(ConfigTabProvider::order).thenComparing(ConfigTabProvider::id));
			cachedTabs = List.copyOf(sorted);
		}
	}

	public static void registerSyncAction(int order, BooleanSupplier canRun, BooleanSupplier trigger) {
		synchronized (REGISTRY_LOCK) {
			SYNC_ACTIONS.add(new SyncAction(order, canRun, trigger));
			List<SyncAction> sorted = new ArrayList<>(SYNC_ACTIONS);
			sorted.sort(Comparator.comparingInt(SyncAction::order));
			cachedSyncActions = List.copyOf(sorted);
		}
	}

	public static void registerCacheClearAction(
			int order,
			String id,
			String label,
			BooleanSupplier canRun,
			IntSupplier clear
	) {
		synchronized (REGISTRY_LOCK) {
			CACHE_CLEAR_BY_ID.put(id, new CacheClearAction(order, id, label, canRun, clear));
			List<CacheClearAction> sorted = new ArrayList<>(CACHE_CLEAR_BY_ID.values());
			sorted.sort(Comparator.comparingInt(CacheClearAction::order).thenComparing(CacheClearAction::id));
			cachedCacheClearActions = List.copyOf(sorted);
		}
	}

	public static void registerReloadAction(Runnable reloadAction) {
		synchronized (REGISTRY_LOCK) {
			if (!RELOAD_ACTIONS.contains(reloadAction)) {
				RELOAD_ACTIONS.add(reloadAction);
				cachedReloadActions = List.copyOf(RELOAD_ACTIONS);
			}
		}
	}

	public static List<ConfigTabProvider> getTabs() {
		return cachedTabs;
	}

	public static List<SyncAction> getSyncActions() {
		return cachedSyncActions;
	}

	public static List<CacheClearAction> getCacheClearActions() {
		return cachedCacheClearActions;
	}

	public static void reloadAllConfigs() {
		for (Runnable action : cachedReloadActions) {
			try {
				action.run();
			} catch (RuntimeException e) {
				CatRealmCoreClient.LOGGER.error("[CRCore] Failed to reload module config.", e);
			}
		}
	}

	public static Screen createScreen(@Nullable Screen parent, @Nullable String initialTabId) {
		return new CatRealmConfigScreen(parent, initialTabId);
	}
}
