package ice.catrealmcore.config;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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

		boolean canSyncNow();

		boolean canClearCache();

		void triggerSyncNow();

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

	private static final List<ConfigTabProvider> TABS = new CopyOnWriteArrayList<>();
	private static final List<SyncAction> SYNC_ACTIONS = new CopyOnWriteArrayList<>();
	private static final List<CacheClearAction> CACHE_CLEAR_ACTIONS = new CopyOnWriteArrayList<>();
	private static final List<Runnable> RELOAD_ACTIONS = new CopyOnWriteArrayList<>();

	private CatRealmConfigRegistry() {
	}

	public static void registerTab(ConfigTabProvider provider) {
		TABS.removeIf(existing -> existing.id().equals(provider.id()));
		TABS.add(provider);
	}

	public static void registerSyncAction(int order, BooleanSupplier canRun, BooleanSupplier trigger) {
		SYNC_ACTIONS.add(new SyncAction(order, canRun, trigger));
	}

	public static void registerCacheClearAction(
			int order,
			String id,
			String label,
			BooleanSupplier canRun,
			IntSupplier clear
	) {
		CACHE_CLEAR_ACTIONS.removeIf(existing -> existing.id().equals(id));
		CACHE_CLEAR_ACTIONS.add(new CacheClearAction(order, id, label, canRun, clear));
	}

	public static void registerReloadAction(Runnable reloadAction) {
		RELOAD_ACTIONS.add(reloadAction);
	}

	public static List<ConfigTabProvider> getTabs() {
		List<ConfigTabProvider> sorted = new ArrayList<>(TABS);
		sorted.sort(Comparator.comparingInt(ConfigTabProvider::order).thenComparing(ConfigTabProvider::id));
		return List.copyOf(sorted);
	}

	public static List<SyncAction> getSyncActions() {
		List<SyncAction> sorted = new ArrayList<>(SYNC_ACTIONS);
		sorted.sort(Comparator.comparingInt(SyncAction::order));
		return List.copyOf(sorted);
	}

	public static List<CacheClearAction> getCacheClearActions() {
		List<CacheClearAction> sorted = new ArrayList<>(CACHE_CLEAR_ACTIONS);
		sorted.sort(Comparator.comparingInt(CacheClearAction::order));
		return List.copyOf(sorted);
	}

	public static void reloadAllConfigs() {
		for (Runnable action : RELOAD_ACTIONS) {
			action.run();
		}
	}

	public static Screen createScreen(@Nullable Screen parent, @Nullable String initialTabId) {
		return new CatRealmConfigScreen(parent, initialTabId);
	}
}
