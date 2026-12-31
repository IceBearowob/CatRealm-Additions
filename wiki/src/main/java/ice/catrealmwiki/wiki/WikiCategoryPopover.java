package ice.catrealmwiki.wiki;

import ice.catrealmcore.compat.McGuiCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Floating 2-column category grid popover for the Wiki sidebar dropdown filter.
 * Displays a fast filter input when more than 8 categories are present.
 */
final class WikiCategoryPopover {
	private static final int CELL_H = 20;
	private static final int CELL_GAP = 3;

	sealed interface ClickAction {
		record Handled() implements ClickAction {
		}

		record Close() implements ClickAction {
		}

		record SelectCategory(String categoryKey) implements ClickAction {
		}
	}

	private record PopoverItemRect(String categoryKey, WikiUi.Rect rect) {
	}

	private boolean open;
	private String query = "";
	private int scrollOffset;
	private int maxScroll;
	private boolean draggingScroll;
	private double grabOffsetY;
	private int trackX;
	private int trackY;
	private int trackH;
	private int thumbY;
	private int thumbH;

	private WikiUi.Rect boxRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect closeRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect searchRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect clearSearchRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect listRect = WikiUi.Rect.EMPTY;
	private final List<PopoverItemRect> itemRects = new ArrayList<>();
	private @Nullable EditBox searchBox;

	void init(Font font, Consumer<EditBox> widgetRegistrar) {
		this.searchBox = new EditBox(
				font,
				0,
				0,
				140,
				12,
				Component.translatable("gui.catrealm-wiki.wiki.filter.search_hint")
		);
		this.searchBox.setMaxLength(48);
		this.searchBox.setBordered(false);
		this.searchBox.setTextColor(WikiUi.TEXT_PRIMARY);
		this.searchBox.setHint(Component.translatable("gui.catrealm-wiki.wiki.filter.search_hint")
				.withStyle(ChatFormatting.DARK_GRAY));
		this.searchBox.setValue(this.query);
		this.searchBox.setResponder(value -> {
			if (!value.equals(this.query)) {
				this.query = value;
				this.scrollOffset = 0;
			}
		});
		widgetRegistrar.accept(this.searchBox);
	}

	boolean isOpen() {
		return this.open;
	}

	boolean isSearchFocused() {
		return this.searchBox != null && this.searchBox.isFocused();
	}

	@Nullable EditBox toggle(List<CatRealmWikiIndexScreen.CategoryOption> categories) {
		if (categories.isEmpty()) {
			return null;
		}
		this.open = !this.open;
		this.query = "";
		this.scrollOffset = 0;
		this.draggingScroll = false;
		if (this.searchBox != null) {
			this.searchBox.setValue("");
		}
		syncInput(categories.size());
		return (this.open && this.searchBox != null && this.searchBox.active) ? this.searchBox : null;
	}

	void close() {
		if (!this.open) {
			return;
		}
		this.open = false;
		this.draggingScroll = false;
		syncInput(0);
	}

	void resetQuery() {
		this.query = "";
		this.scrollOffset = 0;
		if (this.searchBox != null) {
			this.searchBox.setValue("");
		}
	}

	void syncInput(int categoryCount) {
		if (this.searchBox != null) {
			boolean showSearch = this.open && categoryCount > 8;
			this.searchBox.setVisible(showSearch);
			this.searchBox.active = showSearch;
			if (!showSearch && this.searchBox.isFocused()) {
				this.searchBox.setFocused(false);
			}
		}
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			int panelX,
			int panelY,
			int panelW,
			int panelH,
			int anchorBottomY,
			List<CatRealmWikiIndexScreen.CategoryOption> categories,
			String activeSubCategory,
			int mx,
			int my,
			float partialTick
	) {
		guiGraphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + panelH - 1, WikiUi.SCRIM_COLOR);

		int popW = Math.min(320, Math.max(200, panelW - 20));
		int popX = Math.min(panelX + 8, panelX + panelW - popW - 8);
		int popY = Math.min(anchorBottomY + 3, panelY + panelH - 140);
		int popMaxH = Math.max(110, panelY + panelH - popY - 10);

		String pq = this.query.trim().toLowerCase(Locale.ROOT);
		List<CatRealmWikiIndexScreen.CategoryOption> visible = new ArrayList<>();
		int totalCount = 0;
		for (CatRealmWikiIndexScreen.CategoryOption opt : categories) {
			totalCount += opt.count();
			if (pq.isEmpty() || opt.label().toLowerCase(Locale.ROOT).contains(pq)) {
				visible.add(opt);
			}
		}

		boolean hasSearch = categories.size() > 8;
		int headerH = 22;
		int searchRowH = hasSearch ? 22 : 0;
		int allRowH = pq.isEmpty() ? (CELL_H + CELL_GAP) : 0;
		int cols = popW >= 240 ? 2 : 1;
		int gridRows = (visible.size() + cols - 1) / cols;
		int desiredListH = allRowH + (gridRows == 0 ? 24 : gridRows * CELL_H + Math.max(0, gridRows - 1) * CELL_GAP) + 8;
		int listH = Math.min(desiredListH, popMaxH - headerH - searchRowH - 8);
		int popH = headerH + searchRowH + listH + 8;

		this.boxRect = new WikiUi.Rect(popX, popY, popW, popH);
		guiGraphics.fill(popX, popY, popX + popW, popY + popH, WikiUi.PANEL_BG_COLOR);
		WikiUi.drawBorder(guiGraphics, popX, popY, popW, popH, WikiUi.BORDER_STRONG);

		String title = Component.translatable("gui.catrealm-wiki.wiki.filter.title", categories.size()).getString();
		guiGraphics.text(font, Component.literal(title).withStyle(ChatFormatting.BOLD), popX + 8, popY + 7, WikiUi.ACCENT_GOLD);
		this.closeRect = new WikiUi.Rect(popX + popW - 20, popY + 4, 15, 14);
		boolean hClose = closeRect.contains(mx, my);
		guiGraphics.centeredText(font, "✕",
				closeRect.x() + closeRect.w() / 2, closeRect.y() + 3,
				hClose ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_MUTED);

		int curY = popY + headerH;
		if (hasSearch) {
			this.searchRect = new WikiUi.Rect(popX + 8, curY, popW - 16, 17);
			this.clearSearchRect = new WikiUi.Rect(popX + popW - 22, curY + 2, 12, 13);
			boolean sf = this.searchBox != null && this.searchBox.isFocused();
			guiGraphics.fill(searchRect.x(), searchRect.y(),
					searchRect.x() + searchRect.w(), searchRect.y() + searchRect.h(), WikiUi.SURFACE_DEEP_COLOR);
			WikiUi.drawBorder(guiGraphics, searchRect.x(), searchRect.y(),
					searchRect.w(), searchRect.h(), sf ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_SUBTLE);
			guiGraphics.text(font, "⌕", searchRect.x() + 4, searchRect.y() + 4, WikiUi.TEXT_MUTED);
			if (this.searchBox != null) {
				this.searchBox.setX(searchRect.x() + 14);
				this.searchBox.setY(searchRect.y() + 5);
				this.searchBox.setWidth(Math.max(30, searchRect.w() - 28));
				this.searchBox.setHeight(11);
				McGuiCompat.extractWidget(this.searchBox, guiGraphics, mx, my, partialTick);
			}
			if (!this.query.isEmpty()) {
				boolean hc = clearSearchRect.contains(mx, my);
				guiGraphics.centeredText(font, "×",
						clearSearchRect.x() + clearSearchRect.w() / 2, clearSearchRect.y() + 2,
						hc ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_MUTED);
			}
			curY += searchRowH;
		} else {
			this.searchRect = WikiUi.Rect.EMPTY;
			this.clearSearchRect = WikiUi.Rect.EMPTY;
		}

		this.listRect = new WikiUi.Rect(popX + 6, curY, popW - 12, listH);
		this.maxScroll = Math.max(0, desiredListH - listH);
		this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll);
		this.itemRects.clear();

		int scrollReserve = maxScroll > 0 ? 7 : 0;
		int availW = listRect.w() - scrollReserve - 4;
		int cellW = (availW - CELL_GAP * (cols - 1)) / cols;
		boolean pointerInList = !draggingScroll && listRect.contains(mx, my);

		guiGraphics.enableScissor(listRect.x(), listRect.y(),
				listRect.x() + listRect.w(), listRect.y() + listRect.h());
		try {
			int itemY = listRect.y() + 3 - scrollOffset;
			int itemX = listRect.x() + 2;

			if (pq.isEmpty()) {
				WikiUi.Rect allRect = new WikiUi.Rect(itemX, itemY, availW, CELL_H);
				boolean active = activeSubCategory.isEmpty();
				boolean hovered = pointerInList && allRect.contains(mx, my);
				guiGraphics.fill(allRect.x(), allRect.y(), allRect.x() + allRect.w(), allRect.y() + allRect.h(),
						active ? WikiUi.ACCENT_GOLD_BG : (hovered ? WikiUi.SURFACE_HOVER_COLOR : WikiUi.SURFACE_BG_COLOR));
				if (active || hovered) {
					WikiUi.drawBorder(guiGraphics, allRect.x(), allRect.y(), allRect.w(), allRect.h(),
							active ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_STRONG);
				}
				String allLabel = Component.translatable("gui.catrealm-wiki.wiki.index.subfilter.all").getString();
				String cntStr = Integer.toString(totalCount);
				guiGraphics.text(font, allLabel, allRect.x() + 6, allRect.y() + 6, active ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_PRIMARY);
				guiGraphics.text(font, cntStr, allRect.x() + allRect.w() - font.width(cntStr) - 6, allRect.y() + 6, WikiUi.TEXT_MUTED);
				if (allRect.y() + allRect.h() >= listRect.y() && allRect.y() <= listRect.y() + listRect.h()) {
					this.itemRects.add(new PopoverItemRect("", allRect));
				}
				itemY += CELL_H + CELL_GAP;
			}

			if (visible.isEmpty()) {
				guiGraphics.centeredText(font,
						Component.translatable("gui.catrealm-wiki.wiki.filter.empty"),
						listRect.x() + listRect.w() / 2,
						listRect.y() + listRect.h() / 2 - 4,
						WikiUi.TEXT_MUTED);
			} else {
				for (int i = 0; i < visible.size(); i++) {
					int row = i / cols;
					int col = i % cols;
					int cx = itemX + col * (cellW + CELL_GAP);
					int cy = itemY + row * (CELL_H + CELL_GAP);
					if (cy + CELL_H < listRect.y() || cy > listRect.y() + listRect.h()) {
						continue;
					}
					CatRealmWikiIndexScreen.CategoryOption opt = visible.get(i);
					WikiUi.Rect cellRect = new WikiUi.Rect(cx, cy, cellW, CELL_H);
					boolean active = opt.key().equals(activeSubCategory);
					boolean hovered = pointerInList && cellRect.contains(mx, my);

					guiGraphics.fill(cx, cy, cx + cellW, cy + CELL_H,
							active ? WikiUi.ACCENT_GOLD_BG : (hovered ? WikiUi.SURFACE_HOVER_COLOR : WikiUi.SURFACE_BG_COLOR));
					if (active || hovered) {
						WikiUi.drawBorder(guiGraphics, cx, cy, cellW, CELL_H, active ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_STRONG);
					}
					guiGraphics.fill(cx, cy + 2, cx + 2, cy + CELL_H - 2, opt.accentArgb());

					String cntStr = Integer.toString(opt.count());
					int cntW = font.width(cntStr);
					guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, opt.label(), Math.max(20, cellW - cntW - 14)),
							cx + 6, cy + 6, active ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_PRIMARY);
					guiGraphics.text(font, cntStr, cx + cellW - cntW - 5, cy + 6, WikiUi.TEXT_MUTED);
					this.itemRects.add(new PopoverItemRect(opt.key(), cellRect));
				}
			}
		} finally {
			guiGraphics.disableScissor();
		}

		if (maxScroll > 0) {
			updateScrollbarMetrics();
			boolean overTrack = draggingScroll || WikiDocRenderer.isInside(mx, my, trackX - 3, trackY, 10, trackH);
			guiGraphics.fill(trackX, trackY, trackX + 4, trackY + trackH, WikiUi.SCROLLBAR_TRACK);
			int thumbColor = draggingScroll ? WikiUi.ACCENT_GOLD : (overTrack ? 0xDDCCD7EA : WikiUi.SCROLLBAR_THUMB);
			guiGraphics.fill(trackX, thumbY, trackX + 4, thumbY + thumbH, thumbColor);
		}
	}

	ClickAction mouseClicked(MouseButtonEvent event, boolean doubleClick, Consumer<@Nullable EditBox> focusRequester) {
		double mx = event.x();
		double my = event.y();
		if (closeRect.contains(mx, my) || !boxRect.contains(mx, my)) {
			close();
			return new ClickAction.Close();
		}
		if (searchRect.w() > 0 && searchRect.contains(mx, my)) {
			if (!this.query.isEmpty() && clearSearchRect.contains(mx, my)) {
				resetQuery();
				focusRequester.accept(this.searchBox);
				return new ClickAction.Handled();
			}
			if (this.searchBox != null) {
				focusRequester.accept(this.searchBox);
				this.searchBox.mouseClicked(event, doubleClick);
				return new ClickAction.Handled();
			}
		}
		if (maxScroll > 0 && WikiDocRenderer.isInside(mx, my, trackX - 3, trackY, 10, trackH)) {
			draggingScroll = true;
			if (my >= thumbY && my < thumbY + thumbH) {
				grabOffsetY = my - thumbY;
			} else {
				grabOffsetY = thumbH * 0.5;
				updateScrollFromMouseY(my);
			}
			return new ClickAction.Handled();
		}
		for (PopoverItemRect item : itemRects) {
			if (item.rect().contains(mx, my)) {
				close();
				return new ClickAction.SelectCategory(item.categoryKey());
			}
		}
		return new ClickAction.Handled();
	}

	boolean mouseDragged(double mouseY) {
		if (draggingScroll) {
			updateScrollFromMouseY(mouseY);
			return true;
		}
		return false;
	}

	boolean mouseReleased() {
		if (draggingScroll) {
			draggingScroll = false;
			return true;
		}
		return false;
	}

	void mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
		if (maxScroll > 0 && listRect.contains(mouseX, mouseY)) {
			this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.round(verticalAmount * 22), 0, maxScroll);
		}
	}

	private void updateScrollbarMetrics() {
		int lh = listRect.h();
		int totalH = lh + maxScroll;
		this.trackX = listRect.x() + listRect.w() - 5;
		this.trackY = listRect.y() + 2;
		this.trackH = Math.max(1, lh - 4);
		this.thumbH = Math.max(16, (int) ((long) trackH * lh / Math.max(1, totalH)));
		int travel = Math.max(1, trackH - thumbH);
		this.thumbY = trackY + (int) ((long) travel * scrollOffset / Math.max(1, maxScroll));
	}

	private void updateScrollFromMouseY(double mouseY) {
		if (maxScroll <= 0) {
			return;
		}
		updateScrollbarMetrics();
		int travel = Math.max(1, trackH - thumbH);
		double fraction = Math.clamp((mouseY - grabOffsetY - trackY) / (double) travel, 0.0, 1.0);
		this.scrollOffset = Math.clamp((int) Math.round(fraction * maxScroll), 0, maxScroll);
	}
}
