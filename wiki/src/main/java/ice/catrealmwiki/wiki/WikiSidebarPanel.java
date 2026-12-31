package ice.catrealmwiki.wiki;

import ice.catrealmcore.compat.McGuiCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * Collapsible left catalog sidebar for {@link CatRealmWikiScreen}:
 * dark flat search box, 4 underline tabs, single-row category dropdown trigger,
 * weapon rarity quick pills, and scrollable catalog entry list.
 */
final class WikiSidebarPanel {
	private static final int ROW_H = 30;
	private static final int ROW_GAP = 3;
	private static final String[] WEAPON_RARITY_KEYS = {"mythic", "legendary", "rare", "common"};

	sealed interface ClickAction {
		record Handled() implements ClickAction {
		}

		record TabChanged() implements ClickAction {
		}

		record FilterChanged() implements ClickAction {
		}

		record TogglePopover() implements ClickAction {
		}

		record SelectEntry(CatRealmWikiIndexScreen.CatalogEntry entry) implements ClickAction {
		}
	}

	private CatRealmWikiIndexScreen.Tab activeTab;
	private String activeSubCategory = "";
	private String activeRarityFilter = "";
	private String searchQuery;
	private List<CatRealmWikiIndexScreen.CatalogEntry> allEntries = List.of();
	private List<CatRealmWikiIndexScreen.CategoryOption> currentCategories = List.of();
	private List<CatRealmWikiIndexScreen.CatalogEntry> filteredEntries = List.of();

	private int scrollOffset;
	private int maxScroll;
	private boolean draggingScroll;
	private double grabOffsetY;
	private int trackX;
	private int trackY;
	private int trackH;
	private int thumbY;
	private int thumbH;

	private int x;
	private int y;
	private int w;
	private int h;
	private WikiUi.Rect searchFrameRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect searchClearRect = WikiUi.Rect.EMPTY;
	private final WikiUi.Rect[] tabRects = new WikiUi.Rect[CatRealmWikiIndexScreen.Tab.values().length];
	private WikiUi.Rect filterDropdownRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect filterClearRect = WikiUi.Rect.EMPTY;
	private final WikiUi.Rect[] rarityRects = new WikiUi.Rect[WEAPON_RARITY_KEYS.length];
	private WikiUi.Rect listRect = WikiUi.Rect.EMPTY;
	private @Nullable EditBox searchBox;

	WikiSidebarPanel(CatRealmWikiIndexScreen.Tab initialTab, String initialQuery) {
		this.activeTab = initialTab;
		this.searchQuery = initialQuery;
	}

	void init(Font font, Consumer<EditBox> widgetRegistrar) {
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		this.allEntries = CatRealmWikiIndexScreen.buildCatalogEntries(index);

		this.searchBox = new EditBox(
				font,
				0,
				0,
				120,
				12,
				Component.translatable("gui.catrealm-wiki.wiki.index.search")
		);
		this.searchBox.setMaxLength(64);
		this.searchBox.setBordered(false);
		this.searchBox.setTextColor(WikiUi.TEXT_PRIMARY);
		this.searchBox.setHint(Component.translatable("gui.catrealm-wiki.wiki.index.search_hint")
				.withStyle(ChatFormatting.DARK_GRAY));
		this.searchBox.setValue(this.searchQuery);
		this.searchBox.setResponder(value -> {
			if (!value.equals(this.searchQuery)) {
				this.searchQuery = value;
				this.scrollOffset = 0;
				refreshData();
			}
		});
		widgetRegistrar.accept(this.searchBox);
		refreshData();
	}

	void refreshData() {
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		this.currentCategories = CatRealmWikiIndexScreen.buildCategories(this.allEntries, this.activeTab, index);
		this.filteredEntries = CatRealmWikiIndexScreen.filterEntries(
				this.allEntries,
				this.activeTab,
				this.activeSubCategory,
				this.activeRarityFilter,
				this.searchQuery
		);
		recomputeScrollBounds();
	}

	List<CatRealmWikiIndexScreen.CategoryOption> currentCategories() {
		return this.currentCategories;
	}

	List<CatRealmWikiIndexScreen.CatalogEntry> filteredEntries() {
		return this.filteredEntries;
	}

	String activeSubCategory() {
		return this.activeSubCategory;
	}

	int filterDropdownBottomY() {
		return this.filterDropdownRect.y() + this.filterDropdownRect.h();
	}

	boolean isSearchFocused() {
		return this.searchBox != null && this.searchBox.isFocused();
	}

	@Nullable EditBox searchBox() {
		return this.searchBox;
	}

	void blurSearch(Consumer<@Nullable EditBox> focusRequester) {
		if (this.searchBox != null && this.searchBox.isFocused()) {
			this.searchBox.setFocused(false);
			focusRequester.accept(null);
		}
	}

	void syncInput(boolean visible, boolean interactive) {
		if (this.searchBox != null) {
			this.searchBox.setVisible(visible);
			this.searchBox.active = interactive;
			if (!interactive && this.searchBox.isFocused()) {
				this.searchBox.setFocused(false);
			}
		}
	}

	void selectCategory(String categoryKey) {
		this.activeSubCategory = categoryKey;
		this.scrollOffset = 0;
		refreshData();
	}

	void layout(boolean visible, int x, int y, int w, int h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
		if (!visible) {
			this.listRect = WikiUi.Rect.EMPTY;
			return;
		}
		int innerX = x + 7;
		int innerW = Math.max(80, w - 14);
		int curY = y + 7;

		int searchH = 18;
		this.searchFrameRect = new WikiUi.Rect(innerX, curY, innerW, searchH);
		this.searchClearRect = new WikiUi.Rect(innerX + innerW - 14, curY + 2, 12, 14);
		if (this.searchBox != null) {
			this.searchBox.setX(innerX + 14);
			this.searchBox.setY(curY + 5);
			this.searchBox.setWidth(Math.max(30, innerW - 28));
			this.searchBox.setHeight(11);
		}
		curY += searchH + 5;

		CatRealmWikiIndexScreen.Tab[] tabs = CatRealmWikiIndexScreen.Tab.values();
		int tabH = 17;
		int tabW = innerW / tabs.length;
		for (int i = 0; i < tabs.length; i++) {
			int tx = innerX + i * tabW;
			int tw = (i == tabs.length - 1) ? (innerX + innerW - tx) : tabW;
			this.tabRects[i] = new WikiUi.Rect(tx, curY, tw, tabH);
		}
		curY += tabH + 5;

		if (this.activeTab != CatRealmWikiIndexScreen.Tab.ALL && !this.currentCategories.isEmpty()) {
			int filterH = 18;
			boolean hasClear = !this.activeSubCategory.isEmpty();
			int clearW = hasClear ? 16 : 0;
			int clearGap = hasClear ? 3 : 0;
			this.filterDropdownRect = new WikiUi.Rect(innerX, curY, innerW - clearW - clearGap, filterH);
			this.filterClearRect = hasClear ? new WikiUi.Rect(innerX + innerW - clearW, curY, clearW, filterH) : WikiUi.Rect.EMPTY;
			curY += filterH + 4;

			if (this.activeTab == CatRealmWikiIndexScreen.Tab.WEAPONS) {
				int rarH = 14;
				int gap = 2;
				int pillW = (innerW - gap * (WEAPON_RARITY_KEYS.length - 1)) / WEAPON_RARITY_KEYS.length;
				for (int i = 0; i < WEAPON_RARITY_KEYS.length; i++) {
					int rx = innerX + i * (pillW + gap);
					int rw = (i == WEAPON_RARITY_KEYS.length - 1) ? (innerX + innerW - rx) : pillW;
					this.rarityRects[i] = new WikiUi.Rect(rx, curY, rw, rarH);
				}
				curY += rarH + 4;
			} else {
				clearRarityRects();
			}
		} else {
			this.filterDropdownRect = WikiUi.Rect.EMPTY;
			this.filterClearRect = WikiUi.Rect.EMPTY;
			clearRarityRects();
		}

		int listBottom = y + h - 16;
		this.listRect = new WikiUi.Rect(x + 1, curY, w - 2, Math.max(40, listBottom - curY));
		recomputeScrollBounds();
	}

	private void clearRarityRects() {
		for (int i = 0; i < WEAPON_RARITY_KEYS.length; i++) {
			this.rarityRects[i] = WikiUi.Rect.EMPTY;
		}
	}

	private void recomputeScrollBounds() {
		int viewH = this.listRect.h();
		int count = this.filteredEntries.size();
		int totalH = count == 0 ? 0 : count * ROW_H + (count - 1) * ROW_GAP + 8;
		this.maxScroll = Math.max(0, totalH - viewH);
		this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll);
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			@Nullable String activeItemKey,
			boolean popoverOpen,
			int mx,
			int my,
			float partialTick
	) {
		guiGraphics.fill(x + 1, y + 1, x + w, y + h - 1, WikiUi.SIDEBAR_BG_COLOR);

		// Search input box
		boolean searchFocused = this.searchBox != null && this.searchBox.isFocused();
		guiGraphics.fill(searchFrameRect.x(), searchFrameRect.y(),
				searchFrameRect.x() + searchFrameRect.w(), searchFrameRect.y() + searchFrameRect.h(), WikiUi.SURFACE_DEEP_COLOR);
		WikiUi.drawBorder(guiGraphics, searchFrameRect.x(), searchFrameRect.y(),
				searchFrameRect.w(), searchFrameRect.h(), searchFocused ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_SUBTLE);
		guiGraphics.text(font, "⌕", searchFrameRect.x() + 4, searchFrameRect.y() + 5, WikiUi.TEXT_MUTED);
		if (this.searchBox != null) {
			McGuiCompat.extractWidget(this.searchBox, guiGraphics, mx, my, partialTick);
		}
		if (!this.searchQuery.isEmpty()) {
			boolean hoverClear = searchClearRect.contains(mx, my);
			guiGraphics.centeredText(font, "×",
					searchClearRect.x() + searchClearRect.w() / 2, searchClearRect.y() + 3,
					hoverClear ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_MUTED);
		}

		// 4 flat underline tabs
		CatRealmWikiIndexScreen.Tab[] tabs = CatRealmWikiIndexScreen.Tab.values();
		for (int i = 0; i < tabs.length; i++) {
			WikiUi.Rect r = tabRects[i];
			CatRealmWikiIndexScreen.Tab tab = tabs[i];
			boolean active = tab == this.activeTab;
			boolean hovered = r.contains(mx, my);
			if (active) {
				guiGraphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), WikiUi.ACCENT_GOLD_TAB_BG);
				guiGraphics.fill(r.x(), r.y() + r.h() - 2, r.x() + r.w(), r.y() + r.h(), WikiUi.ACCENT_GOLD);
			} else if (hovered) {
				guiGraphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), 0x14FFFFFF);
			}
			String label = shortTabLabel(tab);
			int textColor = active ? WikiUi.ACCENT_GOLD : (hovered ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_MUTED);
			guiGraphics.centeredText(font, WikiDocRenderer.trimToWidth(font, label, r.w() - 4),
					r.x() + r.w() / 2, r.y() + 4, textColor);
		}
		if (tabs.length > 0) {
			int lineY = tabRects[0].y() + tabRects[0].h();
			guiGraphics.fill(x + 7, lineY, x + w - 7, lineY + 1, WikiUi.BORDER_SUBTLE);
		}

		// Single-row dropdown category trigger
		if (filterDropdownRect.w() > 0) {
			boolean activeFilter = !this.activeSubCategory.isEmpty() || popoverOpen;
			boolean hovered = filterDropdownRect.contains(mx, my);
			int bg = activeFilter ? WikiUi.ACCENT_GOLD_BG : (hovered ? WikiUi.FLAT_BTN_HOVER : WikiUi.FLAT_BTN_BG);
			int border = activeFilter ? WikiUi.ACCENT_GOLD : (hovered ? WikiUi.BORDER_STRONG : WikiUi.BORDER_SUBTLE);
			int textCol = activeFilter ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_PRIMARY;
			guiGraphics.fill(filterDropdownRect.x(), filterDropdownRect.y(),
					filterDropdownRect.x() + filterDropdownRect.w(), filterDropdownRect.y() + filterDropdownRect.h(), bg);
			WikiUi.drawBorder(guiGraphics, filterDropdownRect.x(), filterDropdownRect.y(),
					filterDropdownRect.w(), filterDropdownRect.h(), border);

			String label = currentFilterTriggerLabel();
			String caret = popoverOpen ? "▴" : "▾";
			int caretW = font.width(caret);
			guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, label, Math.max(24, filterDropdownRect.w() - caretW - 12)),
					filterDropdownRect.x() + 5, filterDropdownRect.y() + 5, textCol);
			guiGraphics.text(font, caret,
					filterDropdownRect.x() + filterDropdownRect.w() - caretW - 4, filterDropdownRect.y() + 5, textCol);

			if (filterClearRect.w() > 0) {
				boolean hClr = filterClearRect.contains(mx, my);
				guiGraphics.fill(filterClearRect.x(), filterClearRect.y(),
						filterClearRect.x() + filterClearRect.w(), filterClearRect.y() + filterClearRect.h(),
						hClr ? WikiUi.FLAT_BTN_HOVER : WikiUi.FLAT_BTN_BG);
				WikiUi.drawBorder(guiGraphics, filterClearRect.x(), filterClearRect.y(),
						filterClearRect.w(), filterClearRect.h(), hClr ? WikiUi.BORDER_STRONG : WikiUi.BORDER_SUBTLE);
				guiGraphics.centeredText(font, "×",
						filterClearRect.x() + filterClearRect.w() / 2, filterClearRect.y() + 5,
						hClr ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_MUTED);
			}
		}

		// Weapon rarity quick pills
		if (this.activeTab == CatRealmWikiIndexScreen.Tab.WEAPONS) {
			for (int i = 0; i < WEAPON_RARITY_KEYS.length; i++) {
				WikiUi.Rect r = rarityRects[i];
				if (r.w() <= 0) {
					continue;
				}
				String rk = WEAPON_RARITY_KEYS[i];
				boolean active = rk.equals(this.activeRarityFilter);
				boolean hovered = r.contains(mx, my);
				int col = CatRealmWikiScreen.rarityColor(rk);
				int bg = (col & 0x00FFFFFF) | (active ? 0x3A000000 : (hovered ? 0x24000000 : 0x14000000));
				int border = (col & 0x00FFFFFF) | (active ? 0xEE000000 : (hovered ? 0x88000000 : 0x44000000));
				guiGraphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), bg);
				WikiUi.drawBorder(guiGraphics, r.x(), r.y(), r.w(), r.h(), border);
				guiGraphics.centeredText(font, CatRealmWikiScreen.rarityLabel(rk), r.x() + r.w() / 2, r.y() + 3, col);
			}
		}

		renderEntryList(guiGraphics, font, activeItemKey, mx, my);

		int footY = y + h - 12;
		String countText = Component.translatable("gui.catrealm-wiki.wiki.index.count", filteredEntries.size()).getString();
		guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, countText, w - 14), x + 7, footY, WikiUi.TEXT_MUTED);
	}

	private void renderEntryList(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			@Nullable String activeItemKey,
			int mx,
			int my
	) {
		int lx = listRect.x();
		int ly = listRect.y();
		int lw = listRect.w();
		int lh = listRect.h();

		if (filteredEntries.isEmpty()) {
			Component empty = Component.translatable("gui.catrealm-wiki.wiki.index.empty");
			guiGraphics.centeredText(font, empty, lx + lw / 2, ly + lh / 2 - 4, WikiUi.TEXT_MUTED);
			return;
		}

		int padX = 6;
		int scrollReserve = maxScroll > 0 ? 8 : 0;
		int rowW = Math.max(40, lw - padX * 2 - scrollReserve);
		boolean pointerInList = !draggingScroll && WikiDocRenderer.isInside(mx, my, lx, ly, lw - scrollReserve, lh);

		guiGraphics.enableScissor(lx, ly, lx + lw, ly + lh);
		try {
			int firstIdx = Math.max(0, (scrollOffset - 4) / (ROW_H + ROW_GAP));
			for (int i = firstIdx; i < filteredEntries.size(); i++) {
				int ry = ly + 3 + i * (ROW_H + ROW_GAP) - scrollOffset;
				if (ry > ly + lh) {
					break;
				}
				if (ry + ROW_H < ly) {
					continue;
				}
				CatRealmWikiIndexScreen.CatalogEntry item = filteredEntries.get(i);
				int rx = lx + padX;
				boolean selected = activeItemKey != null && activeItemKey.equals(item.key());
				boolean hovered = pointerInList && WikiDocRenderer.isInside(mx, my, rx, ry, rowW, ROW_H);

				int bg = selected ? WikiUi.ACCENT_GOLD_BG : (hovered ? WikiUi.SURFACE_HOVER_COLOR : WikiUi.SURFACE_BG_COLOR);
				guiGraphics.fill(rx, ry, rx + rowW, ry + ROW_H, bg);
				if (selected) {
					WikiUi.drawBorder(guiGraphics, rx, ry, rowW, ROW_H, 0xAA000000 | (WikiUi.ACCENT_GOLD & 0x00FFFFFF));
				}
				guiGraphics.fill(rx, ry + 2, rx + 2, ry + ROW_H - 2, item.accentArgb());

				int iconSize = 20;
				int iconX = rx + 6;
				int iconY = ry + (ROW_H - iconSize) / 2;
				ItemStack stack = item.kind() == CatRealmWikiIndexScreen.Tab.CREATURES
						? ItemStack.EMPTY
						: WikiItemResolver.getDisplayStackView(item.key());
				WikiDataManager.LoadedImage img = stack.isEmpty()
						? WikiDataManager.get().getOrRequestImage(item.resolved().image(), item.resolved().baseUrl())
						: null;
				guiGraphics.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, WikiUi.SURFACE_DEEP_COLOR);
				if (!stack.isEmpty()) {
					guiGraphics.fakeItem(stack, iconX + 2, iconY + 2);
				} else if (img != null) {
					WikiUi.blitFittedTexture(guiGraphics, img.resources(), img.width(), img.height(),
							iconX + 1, iconY + 1, iconSize - 2, iconSize - 2);
				} else {
					String glyph = item.title().isEmpty() ? "?" : item.title().substring(0, 1);
					guiGraphics.centeredText(font, Component.literal(glyph).withStyle(ChatFormatting.BOLD),
							iconX + iconSize / 2, iconY + 6, item.accentArgb());
				}

				int textX = iconX + iconSize + 5;
				int textRight = rx + rowW - 4;
				int badgeW = item.badge().isEmpty() ? 0 : Math.min(48, font.width(item.badge()) + 4);
				int maxTitleW = Math.max(24, textRight - textX - (badgeW > 0 ? badgeW + 3 : 0));
				guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, item.title(), maxTitleW),
						textX, ry + 5, selected ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_PRIMARY);

				if (badgeW > 0 && textRight - badgeW > textX + 18) {
					String trimmedBadge = WikiDocRenderer.trimToWidth(font, item.badge(), badgeW);
					int bw = font.width(trimmedBadge);
					guiGraphics.text(font, trimmedBadge, textRight - bw, ry + 5, item.accentArgb());
				}
				guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, item.subtitle(), Math.max(24, textRight - textX)),
						textX, ry + 17, WikiUi.TEXT_MUTED);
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

	boolean containsPoint(double mx, double my) {
		return WikiDocRenderer.isInside(mx, my, x, y, w, h);
	}

	ClickAction mouseClicked(MouseButtonEvent event, boolean doubleClick, Consumer<@Nullable EditBox> focusRequester) {
		double mx = event.x();
		double my = event.y();

		if (searchFrameRect.contains(mx, my)) {
			if (!this.searchQuery.isEmpty() && searchClearRect.contains(mx, my)) {
				this.searchQuery = "";
				this.scrollOffset = 0;
				if (this.searchBox != null) {
					this.searchBox.setValue("");
					focusRequester.accept(this.searchBox);
				}
				refreshData();
				return new ClickAction.Handled();
			}
			if (this.searchBox != null) {
				focusRequester.accept(this.searchBox);
				this.searchBox.mouseClicked(event, doubleClick);
				return new ClickAction.Handled();
			}
		} else {
			blurSearch(focusRequester);
		}

		CatRealmWikiIndexScreen.Tab[] tabs = CatRealmWikiIndexScreen.Tab.values();
		for (int i = 0; i < tabs.length; i++) {
			if (tabRects[i].contains(mx, my)) {
				if (this.activeTab != tabs[i]) {
					this.activeTab = tabs[i];
					this.activeSubCategory = "";
					this.activeRarityFilter = "";
					this.scrollOffset = 0;
					refreshData();
					return new ClickAction.TabChanged();
				}
				return new ClickAction.Handled();
			}
		}

		if (filterClearRect.w() > 0 && filterClearRect.contains(mx, my)) {
			selectCategory("");
			return new ClickAction.FilterChanged();
		}
		if (filterDropdownRect.w() > 0 && filterDropdownRect.contains(mx, my)) {
			return new ClickAction.TogglePopover();
		}

		if (this.activeTab == CatRealmWikiIndexScreen.Tab.WEAPONS) {
			for (int i = 0; i < WEAPON_RARITY_KEYS.length; i++) {
				if (rarityRects[i].w() > 0 && rarityRects[i].contains(mx, my)) {
					String rk = WEAPON_RARITY_KEYS[i];
					this.activeRarityFilter = this.activeRarityFilter.equals(rk) ? "" : rk;
					this.scrollOffset = 0;
					refreshData();
					return new ClickAction.FilterChanged();
				}
			}
		}

		if (maxScroll > 0) {
			updateScrollbarMetrics();
			if (WikiDocRenderer.isInside(mx, my, trackX - 3, trackY, 10, trackH)) {
				draggingScroll = true;
				if (my >= thumbY && my < thumbY + thumbH) {
					grabOffsetY = my - thumbY;
				} else {
					grabOffsetY = thumbH * 0.5;
					updateScrollFromMouseY(my);
				}
				return new ClickAction.Handled();
			}
		}

		if (listRect.contains(mx, my)) {
			CatRealmWikiIndexScreen.CatalogEntry clicked = findEntryAt(mx, my);
			if (clicked != null) {
				return new ClickAction.SelectEntry(clicked);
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

	boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
		if (maxScroll > 0 && listRect.contains(mouseX, mouseY)) {
			this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.round(verticalAmount * 26), 0, maxScroll);
			return true;
		}
		return false;
	}

	CatRealmWikiIndexScreen.@Nullable CatalogEntry stepSelection(@Nullable String currentItemKey, int delta) {
		if (filteredEntries.isEmpty()) {
			return null;
		}
		int currentIdx = -1;
		if (currentItemKey != null) {
			for (int i = 0; i < filteredEntries.size(); i++) {
				if (filteredEntries.get(i).key().equals(currentItemKey)) {
					currentIdx = i;
					break;
				}
			}
		}
		int nextIdx = currentIdx < 0 ? 0 : Math.clamp(currentIdx + delta, 0, filteredEntries.size() - 1);
		if (nextIdx == currentIdx) {
			return null;
		}
		int rowTop = nextIdx * (ROW_H + ROW_GAP);
		int rowBottom = rowTop + ROW_H;
		if (rowTop < this.scrollOffset) {
			this.scrollOffset = rowTop;
		} else if (rowBottom > this.scrollOffset + this.listRect.h() - 6) {
			this.scrollOffset = Math.clamp(rowBottom - this.listRect.h() + 6, 0, this.maxScroll);
		}
		return filteredEntries.get(nextIdx);
	}

	private CatRealmWikiIndexScreen.@Nullable CatalogEntry findEntryAt(double mx, double my) {
		int scrollReserve = maxScroll > 0 ? 8 : 0;
		int rowW = Math.max(40, listRect.w() - 12 - scrollReserve);
		int rx = listRect.x() + 6;
		for (int i = 0; i < filteredEntries.size(); i++) {
			int ry = listRect.y() + 3 + i * (ROW_H + ROW_GAP) - scrollOffset;
			if (WikiDocRenderer.isInside(mx, my, rx, ry, rowW, ROW_H)) {
				return filteredEntries.get(i);
			}
		}
		return null;
	}

	private void updateScrollbarMetrics() {
		int lh = listRect.h();
		int totalH = lh + maxScroll;
		this.trackX = listRect.x() + listRect.w() - 6;
		this.trackY = listRect.y() + 2;
		this.trackH = Math.max(1, lh - 4);
		this.thumbH = Math.max(18, (int) ((long) trackH * lh / Math.max(1, totalH)));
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

	private String currentFilterTriggerLabel() {
		if (!this.activeSubCategory.isEmpty()) {
			for (CatRealmWikiIndexScreen.CategoryOption opt : this.currentCategories) {
				if (opt.key().equals(this.activeSubCategory)) {
					return opt.label() + " (" + opt.count() + ")";
				}
			}
		}
		int total = 0;
		for (CatRealmWikiIndexScreen.CategoryOption opt : this.currentCategories) {
			total += opt.count();
		}
		String key = this.activeTab == CatRealmWikiIndexScreen.Tab.WEAPONS
				? "gui.catrealm-wiki.wiki.filter.element_all"
				: "gui.catrealm-wiki.wiki.filter.all_label";
		return Component.translatable(key, total).getString();
	}

	private static String shortTabLabel(CatRealmWikiIndexScreen.Tab tab) {
		return switch (tab) {
			case CREATURES -> Component.translatable("gui.catrealm-wiki.wiki.index.tab.creatures_short").getString();
			case WEAPONS -> Component.translatable("gui.catrealm-wiki.wiki.index.tab.weapons_short").getString();
			case ITEMS -> Component.translatable("gui.catrealm-wiki.wiki.index.tab.items_short").getString();
			case ALL -> Component.translatable("gui.catrealm-wiki.wiki.index.tab.all_short").getString();
		};
	}
}
