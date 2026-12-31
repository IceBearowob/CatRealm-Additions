package ice.catrealmcore.config;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Config screen tab bar compatibility for Minecraft 26.2 - 26.3.
 */
final class ConfigTabBarCompat {
	@FunctionalInterface
	interface WidgetAdder {
		<T extends GuiEventListener & Renderable & NarratableEntry> void add(T widget);
	}

	record TabSpec(Component title, CatRealmConfigUi.ConfigList list) {
	}

	private final MenuTabBar bar;
	private final List<Tab> tabs;

	private ConfigTabBarCompat(MenuTabBar bar, List<Tab> tabs) {
		this.bar = bar;
		this.tabs = tabs;
	}

	static ConfigTabBarCompat create(TabManager tabManager, int width, List<TabSpec> specs) {
		List<Tab> tabs = new ArrayList<>(specs.size());
		MenuTabBar.Builder builder = MenuTabBar.builder(tabManager, width);
		for (TabSpec spec : specs) {
			ConfigListTab tab = new ConfigListTab(spec.title(), spec.list());
			tabs.add(tab);
			builder.addTab(tab);
		}
		return new ConfigTabBarCompat(builder.build(), tabs);
	}

	int indexOf(Tab tab) {
		return this.tabs.indexOf(tab);
	}

	int tabCount() {
		return this.tabs.size();
	}

	void attachTo(WidgetAdder adder) {
		adder.add(this.bar);
	}

	void arrange(int width) {
		this.bar.arrangeElements(width);
	}

	int bottom() {
		return this.bar.getRectangle().bottom();
	}

	void selectTab(int index, boolean playSound) {
		this.bar.selectTab(index, playSound);
	}

	boolean keyPressed(KeyEvent event) {
		return this.bar.keyPressed(event);
	}

	private static final class ConfigListTab implements Tab {
		private final Component title;
		private final CatRealmConfigUi.ConfigList list;
		private final FrameLayout layout = new FrameLayout();

		ConfigListTab(Component title, CatRealmConfigUi.ConfigList list) {
			this.title = title;
			this.list = list;
			this.layout.addChild(list);
		}

		@Override
		public Component getTabTitle() {
			return this.title;
		}

		@Override
		public Component getTabExtraNarration() {
			return Component.empty();
		}

		@Override
		public void visitChildren(Consumer<AbstractWidget> consumer) {
			consumer.accept(this.list);
		}

		@Override
		public void doLayout(ScreenRectangle rectangle) {
			this.list.updateSizeAndPosition(rectangle.width(), rectangle.height(), rectangle.top());
			this.list.setX(rectangle.left());
			this.layout.setPosition(rectangle.left(), rectangle.top());
			this.layout.setMinDimensions(rectangle.width(), rectangle.height());
			this.layout.arrangeElements();
		}

		@Override
		public Layout getLayout() {
			return this.layout;
		}
	}
}
