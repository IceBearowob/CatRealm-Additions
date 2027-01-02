package ice.catrealmcore.config;

import ice.catrealmcore.compat.McGuiCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Reusable native Minecraft config screen UI primitives shared across CatRealm modules.
 */
public final class CatRealmConfigUi {
	public static final int ROW_WIDTH = 310;
	public static final int COLUMN_GAP = 10;
	public static final int HALF_WIDTH = (ROW_WIDTH - COLUMN_GAP) / 2;
	public static final int ROW_HEIGHT = 25;

	private CatRealmConfigUi() {
	}

	public static CycleButton<Boolean> toggle(
			String labelKey,
			String tooltipKey,
			boolean initialValue,
			Consumer<Boolean> onChange
	) {
		Tooltip tooltip = Tooltip.create(Component.translatable(tooltipKey));
		return CycleButton.onOffBuilder(initialValue)
				.withTooltip(ignored -> tooltip)
				.create(0, 0, HALF_WIDTH, 20, Component.translatable(labelKey), (btn, val) -> onChange.accept(val));
	}

	public static FullWidthRow headerEntry(Font font, Component text) {
		return new FullWidthRow(new StringWidget(ROW_WIDTH, 20, text, font));
	}

	public static final class ConfigList extends ContainerObjectSelectionList<ConfigRow> {
		public ConfigList(Minecraft minecraft, int width, HeaderAndFooterLayout layout) {
			super(minecraft, width, layout.getContentHeight(), layout.getHeaderHeight(), ROW_HEIGHT);
		}

		public void addRow(ConfigRow row) {
			addEntry(row);
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}

		@Override
		protected void extractListSeparators(GuiGraphicsExtractor guiGraphics) {
			McGuiCompat.blitTextured(
					guiGraphics,
					Screen.FOOTER_SEPARATOR,
					getX(),
					getBottom(),
					0.0F,
					0.0F,
					getWidth(),
					2,
					32,
					2
			);
		}
	}

	public abstract static class ConfigRow extends ConfigRowBase {
	}

	public static final class FullWidthRow extends ConfigRow {
		private final AbstractWidget widget;
		private final List<AbstractWidget> widgets;

		public FullWidthRow(AbstractWidget widget) {
			this.widget = widget;
			this.widgets = List.of(widget);
		}

		@Override
		protected void extractRowContent(
				GuiGraphicsExtractor guiGraphics,
				int mouseX,
				int mouseY,
				boolean hovered,
				float partialTick
		) {
			this.widget.setX(getContentX());
			this.widget.setY(getContentY() + Math.max(0, (getContentHeight() - this.widget.getHeight()) / 2));
			this.widget.setWidth(getContentWidth());
			McGuiCompat.extractWidget(this.widget, guiGraphics, mouseX, mouseY, partialTick);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return this.widgets;
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return this.widgets;
		}
	}

	public static final class PairRow extends ConfigRow {
		private final AbstractWidget left;
		private final @Nullable AbstractWidget right;
		private final List<AbstractWidget> widgets;

		public PairRow(AbstractWidget left, @Nullable AbstractWidget right) {
			this.left = left;
			this.right = right;
			this.widgets = right != null ? List.of(left, right) : List.of(left);
		}

		@Override
		protected void extractRowContent(
				GuiGraphicsExtractor guiGraphics,
				int mouseX,
				int mouseY,
				boolean hovered,
				float partialTick
		) {
			int x = getContentX();
			int y = getContentY();
			this.left.setX(x);
			this.left.setY(y);
			McGuiCompat.extractWidget(this.left, guiGraphics, mouseX, mouseY, partialTick);

			if (this.right != null) {
				this.right.setX(x + HALF_WIDTH + COLUMN_GAP);
				this.right.setY(y);
				McGuiCompat.extractWidget(this.right, guiGraphics, mouseX, mouseY, partialTick);
			}
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return this.widgets;
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return this.widgets;
		}
	}

	public static final class IntSlider extends AbstractSliderButton {
		private final int min;
		private final int max;
		private final int step;
		private final IntFunction<Component> labelFactory;
		private final IntConsumer onChange;
		private int currentValue;

		public IntSlider(
				int width,
				int min,
				int max,
				int step,
				int initialValue,
				IntFunction<Component> labelFactory,
				IntConsumer onChange
		) {
			super(0, 0, width, 20, Component.empty(), normalize(initialValue, min, max));
			this.min = min;
			this.max = max;
			this.step = Math.max(1, step);
			this.labelFactory = labelFactory;
			this.onChange = onChange;
			this.currentValue = Math.clamp(initialValue, min, max);
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(this.labelFactory.apply(this.currentValue));
		}

		@Override
		protected void applyValue() {
			int raw = (int) Math.round(this.min + this.value * (this.max - this.min));
			int snapped = this.min + Math.round((float) (raw - this.min) / this.step) * this.step;
			this.currentValue = Math.clamp(snapped, this.min, this.max);
			this.onChange.accept(this.currentValue);
			updateMessage();
		}

		private static double normalize(int value, int min, int max) {
			if (max <= min) {
				return 0.0;
			}
			return (double) (Math.clamp(value, min, max) - min) / (double) (max - min);
		}
	}
}
