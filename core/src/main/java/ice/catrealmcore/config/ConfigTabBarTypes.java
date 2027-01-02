package ice.catrealmcore.config;

import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;

/**
 * Shared types used by version-specific {@link ConfigTabBarCompat} implementations.
 */
final class ConfigTabBarTypes {
	private ConfigTabBarTypes() {
	}

	@FunctionalInterface
	interface WidgetAdder {
		<T extends GuiEventListener & Renderable & NarratableEntry> void add(T widget);
	}

	record TabSpec(Component title, CatRealmConfigUi.ConfigList list) {
	}
}
