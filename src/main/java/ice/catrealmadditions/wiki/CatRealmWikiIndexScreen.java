package ice.catrealmadditions.wiki;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Create-style in-game CatRealm Wiki catalog browsing creatures, magic weapons, and custom items.
 */
public final class CatRealmWikiIndexScreen extends Screen {
	private static final int BACKDROP_COLOR = 0xA80A0C10;
	private static final int PANEL_BG_COLOR = 0xF214171D;
	private static final int HEADER_BG_COLOR = 0xFF1B202A;
	private static final int SUBPANEL_BG_COLOR = 0xCC1A202B;
	private static final int CARD_BG_COLOR = 0xE01A202B;
	private static final int CARD_HOVER_BG_COLOR = 0xF0252E3F;
	private static final int BORDER_COLOR = 0xFF3A4354;
	private static final int ACCENT_GOLD = 0xFFF5B041;
	private static final int TEXT_PRIMARY = 0xFFF2F5FA;
	private static final int TEXT_MUTED = 0xFF7D8798;
	private static final int SCROLLBAR_TRACK = 0x44FFFFFF;
	private static final int SCROLLBAR_THUMB = 0xAA9AA7BE;

	private static final int HEADER_HEIGHT = 38;
	private static final int PADDING = 12;
	private static final int CARD_HEIGHT = 36;
	private static final int CARD_GAP = 5;
	private static final int SUBFILTER_ROW_HEIGHT = 17;

	public enum Tab {
		CREATURES,
		WEAPONS,
		ITEMS,
		ALL
	}

	record CatalogEntry(
			Tab kind,
			String key,
			String title,
			String subtitle,
			String badge,
			int accentArgb,
			String subCategory,
			String searchBlob,
			WikiData.ResolvedEntry resolved
	) {
	}

	private record SubFilterPill(String categoryKey, String label, int x, int y, int w, int h) {
	}

	private static final List<String[]> CREATURE_SUBFILTERS = List.of(
			new String[]{"", "gui.catrealm-additions.wiki.index.subfilter.all"},
			new String[]{"boss_trial", "gui.catrealm-additions.wiki.index.subfilter.boss_trial"},
			new String[]{"emergency_task", "gui.catrealm-additions.wiki.index.subfilter.emergency_task"},
			new String[]{"labyrinth_boss", "gui.catrealm-additions.wiki.index.subfilter.labyrinth_boss"},
			new String[]{"labyrinth_hostile", "gui.catrealm-additions.wiki.index.subfilter.labyrinth_hostile"},
			new String[]{"labyrinth_friendly", "gui.catrealm-additions.wiki.index.subfilter.labyrinth_friendly"},
			new String[]{"fishing", "gui.catrealm-additions.wiki.index.subfilter.fishing"},
			new String[]{"other", "gui.catrealm-additions.wiki.index.subfilter.other"}
	);

	private final @Nullable Screen parent;
	private final long openedAtMs = System.currentTimeMillis();

	private Tab activeTab;
	private String activeCreatureSubCategory = "";
	private String searchQuery;

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int listX;
	private int listY;
	private int listW;
	private int listH;
	private int clearBtnX;
	private int clearBtnY;
	private int clearBtnSize;

	private @Nullable EditBox searchBox;
	private final List<Button> tabButtons = new ArrayList<>();
	private final List<SubFilterPill> subFilterPills = new ArrayList<>();

	private List<CatalogEntry> allEntries = List.of();
	private List<CatalogEntry> filteredEntries = List.of();
	private int scrollOffset;
	private int maxScroll;
	private boolean draggingScrollbar;
	private double scrollbarGrabOffsetY;
	private int scrollTrackX;
	private int scrollTrackY;
	private int scrollTrackH;
	private int scrollThumbY;
	private int scrollThumbH;

	public CatRealmWikiIndexScreen(@Nullable Screen parent) {
		this(parent, Tab.CREATURES, "");
	}

	public CatRealmWikiIndexScreen(@Nullable Screen parent, Tab initialTab, @Nullable String initialQuery) {
		super(Component.translatable("gui.catrealm-additions.wiki.index.title"));
		this.parent = parent;
		this.activeTab = initialTab;
		this.searchQuery = initialQuery != null ? initialQuery.trim() : "";
	}

	public static Tab defaultTabFor(WikiData.ResolvedEntry entry) {
		if (entry.isCreature()) {
			return Tab.CREATURES;
		}
		if (entry.isMagicWeapon()) {
			return Tab.WEAPONS;
		}
		return Tab.ITEMS;
	}

	@Override
	protected void init() {
		this.panelW = Math.min(520, Math.max(300, this.width - 24));
		this.panelH = Math.min(320, Math.max(210, this.height - 26));
		this.panelX = (this.width - this.panelW) / 2;
		this.panelY = (this.height - this.panelH) / 2;

		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		this.allEntries = buildCatalogEntries(index);

		int closeW = 20;
		int closeX = panelX + panelW - PADDING - closeW;
		int btnY = panelY + 9;
		this.addRenderableWidget(Button.builder(Component.literal("✕"), btn -> onClose())
				.bounds(closeX, btnY, closeW, 20)
				.build());

		URI homeUri = WikiData.resolveWikiUri(index.baseUrl(), "/");
		if (homeUri != null) {
			int openW = 86;
			int openX = closeX - openW - 6;
			this.addRenderableWidget(Button.builder(
							Component.translatable("gui.catrealm-additions.wiki.index.open_home"),
							btn -> ConfirmLinkScreen.confirmLinkNow(this, homeUri, true)
					)
					.bounds(openX, btnY, openW, 20)
					.build());
		}

		// Controls row: 4 main tabs + search box
		int controlsY = panelY + HEADER_HEIGHT + 6;
		int contentW = panelW - PADDING * 2;
		int searchW = Math.min(156, Math.max(96, contentW / 3));
		int tabsAreaW = contentW - searchW - 8;

		this.tabButtons.clear();
		Tab[] tabs = Tab.values();
		int gap = 3;
		int tabW = Math.max(36, (tabsAreaW - gap * (tabs.length - 1)) / tabs.length);
		int curX = panelX + PADDING;
		for (int i = 0; i < tabs.length; i++) {
			Tab tab = tabs[i];
			int w = (i == tabs.length - 1) ? Math.max(36, panelX + PADDING + tabsAreaW - curX) : tabW;
			Component label = tabLabel(tab, index);
			Button tabBtn = Button.builder(label, btn -> selectTab(tab))
					.bounds(curX, controlsY, w, 18)
					.build();
			tabBtn.active = (tab != activeTab);
			this.addRenderableWidget(tabBtn);
			this.tabButtons.add(tabBtn);
			curX += w + gap;
		}

		int searchX = panelX + panelW - PADDING - searchW;
		this.searchBox = new EditBox(
				this.font,
				searchX,
				controlsY,
				searchW,
				18,
				Component.translatable("gui.catrealm-additions.wiki.index.search")
		);
		this.searchBox.setMaxLength(64);
		this.searchBox.setBordered(true);
		this.searchBox.setHint(Component.translatable("gui.catrealm-additions.wiki.index.search_hint")
				.withStyle(ChatFormatting.DARK_GRAY));
		this.searchBox.setValue(this.searchQuery);
		this.searchBox.setResponder(value -> {
			this.searchQuery = value;
			this.scrollOffset = 0;
			refreshFiltered();
		});
		this.addRenderableWidget(this.searchBox);
		this.clearBtnSize = 14;
		this.clearBtnX = searchX + searchW - clearBtnSize - 2;
		this.clearBtnY = controlsY + 2;

		layoutSubFiltersAndList(controlsY + 22);
		refreshFiltered();
	}

	private void selectTab(Tab tab) {
		if (this.activeTab == tab) {
			return;
		}
		this.activeTab = tab;
		this.scrollOffset = 0;
		for (int i = 0; i < tabButtons.size() && i < Tab.values().length; i++) {
			tabButtons.get(i).active = (Tab.values()[i] != tab);
		}
		layoutSubFiltersAndList(panelY + HEADER_HEIGHT + 28);
		refreshFiltered();
	}

	private void layoutSubFiltersAndList(int topY) {
		this.subFilterPills.clear();
		int curY = topY;
		if (this.activeTab == Tab.CREATURES) {
			int curX = panelX + PADDING;
			int maxX = panelX + panelW - PADDING;
			int pillH = 14;
			for (String[] pair : CREATURE_SUBFILTERS) {
				String key = pair[0];
				String label = Component.translatable(pair[1]).getString();
				int pillW = this.font.width(label) + 8;
				if (curX + pillW > maxX && curX > panelX + PADDING) {
					curX = panelX + PADDING;
					curY += SUBFILTER_ROW_HEIGHT;
				}
				this.subFilterPills.add(new SubFilterPill(key, label, curX, curY, pillW, pillH));
				curX += pillW + 4;
			}
			curY += SUBFILTER_ROW_HEIGHT + 2;
		}
		this.listX = panelX + PADDING;
		this.listY = curY;
		this.listW = panelW - PADDING * 2;
		this.listH = Math.max(70, panelY + panelH - 18 - this.listY);
	}

	private void refreshFiltered() {
		this.filteredEntries = filterEntries(this.allEntries, this.activeTab, this.activeCreatureSubCategory, this.searchQuery);
		recomputeScrollBounds();
	}

	private int columnCount() {
		return this.listW >= 340 ? 2 : 1;
	}

	private void recomputeScrollBounds() {
		int cols = columnCount();
		int rows = (filteredEntries.size() + cols - 1) / cols;
		int totalH = rows == 0 ? 0 : rows * CARD_HEIGHT + (rows - 1) * CARD_GAP + 10;
		this.maxScroll = Math.max(0, totalH - this.listH);
		this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
		WikiDataManager.get().processPendingImageUploads();
		double openProgress = CatRealmWikiScreen.computeOpenAnimProgress(
				System.currentTimeMillis() - openedAtMs,
				CatRealmWikiScreen.OPEN_ANIM_DURATION_MS
		);
		double eased = CatRealmWikiScreen.easeOutCubic(openProgress);
		boolean animating = openProgress < 1.0;

		guiGraphics.fill(0, 0, this.width, this.height,
				animating ? CatRealmWikiScreen.scaleAlpha(BACKDROP_COLOR, eased) : BACKDROP_COLOR);

		if (animating) {
			float scale = (float) (0.90 + 0.10 * eased);
			float offsetY = (float) (10.0 * (1.0 - eased));
			float cx = panelX + panelW * 0.5f;
			float cy = panelY + panelH * 0.5f;
			var pose = guiGraphics.pose();
			pose.pushMatrix();
			pose.translate(cx, cy + offsetY);
			pose.scale(scale, scale);
			pose.translate(-cx, -cy);
		}
		try {
			int borderColor = animating
					? CatRealmWikiScreen.lerpColor(ACCENT_GOLD, BORDER_COLOR, eased)
					: BORDER_COLOR;
			guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG_COLOR);
			guiGraphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + HEADER_HEIGHT, HEADER_BG_COLOR);
			guiGraphics.fill(panelX + 1, panelY + HEADER_HEIGHT, panelX + panelW - 1, panelY + HEADER_HEIGHT + 1, BORDER_COLOR);
			drawBorder(guiGraphics, panelX, panelY, panelW, panelH, borderColor);

			renderHeader(guiGraphics);
			renderSubFilterPills(guiGraphics);
			renderEntryGrid(guiGraphics);
			renderFooter(guiGraphics);

			super.extractRenderState(guiGraphics);

			if (searchBox != null && !searchBox.getValue().isEmpty()) {
				boolean hoverClear = isInside(guiGraphics.mouseX(), guiGraphics.mouseY(), clearBtnX, clearBtnY, clearBtnSize, clearBtnSize);
				guiGraphics.fill(clearBtnX, clearBtnY, clearBtnX + clearBtnSize, clearBtnY + clearBtnSize, hoverClear ? 0x66FFFFFF : 0x33FFFFFF);
				guiGraphics.centeredText(this.font, "×", clearBtnX + clearBtnSize / 2, clearBtnY + 3, TEXT_PRIMARY);
			}
		} finally {
			if (animating) {
				guiGraphics.pose().popMatrix();
			}
		}
	}

	private void renderHeader(GuiGraphicsExtractor guiGraphics) {
		WikiData.WikiIndex idx = WikiDataManager.get().getIndex();
		int emblemX = panelX + PADDING;
		int emblemY = panelY + 9;
		int emblemSize = 20;
		WikiDataManager.LoadedImage favicon = WikiDataManager.get().getOrRequestImage(
				WikiDataManager.WIKI_FAVICON_PATH,
				idx.baseUrl()
		);
		if (favicon != null) {
			CatRealmWikiScreen.blitFittedTexture(
					guiGraphics,
					favicon.resources(),
					favicon.width(),
					favicon.height(),
					emblemX,
					emblemY,
					emblemSize,
					emblemSize
			);
		} else {
			guiGraphics.fill(emblemX, emblemY, emblemX + emblemSize, emblemY + emblemSize, 0x33F5B041);
			drawBorder(guiGraphics, emblemX, emblemY, emblemSize, emblemSize, ACCENT_GOLD);
			guiGraphics.centeredText(this.font, Component.literal("W").withStyle(ChatFormatting.BOLD), emblemX + emblemSize / 2, emblemY + 6, ACCENT_GOLD);
		}

		int textX = emblemX + emblemSize + 6;
		int maxW = Math.max(80, panelW - 150);
		guiGraphics.text(
				this.font,
				Component.translatable("gui.catrealm-additions.wiki.index.title").withStyle(ChatFormatting.BOLD),
				textX,
				panelY + 8,
				ACCENT_GOLD
		);

		String subtitle = Component.translatable(
				"gui.catrealm-additions.wiki.index.subtitle",
				WikiDataManager.get().getIndexSource(),
				idx.creatures().size(),
				idx.magicWeapons().size(),
				idx.items().size()
		).getString();
		guiGraphics.text(this.font, trimToWidth(subtitle, maxW), textX, panelY + 22, TEXT_MUTED);
	}

	private void renderSubFilterPills(GuiGraphicsExtractor guiGraphics) {
		if (subFilterPills.isEmpty()) {
			return;
		}
		int mx = guiGraphics.mouseX();
		int my = guiGraphics.mouseY();
		for (SubFilterPill pill : subFilterPills) {
			boolean active = activeCreatureSubCategory.equals(pill.categoryKey());
			boolean hovered = isInside(mx, my, pill.x(), pill.y(), pill.w(), pill.h());
			int bg = active ? 0x38F5B041 : (hovered ? 0xFF283244 : SUBPANEL_BG_COLOR);
			int border = active ? ACCENT_GOLD : (hovered ? 0xFF6B7890 : BORDER_COLOR);
			int color = active ? ACCENT_GOLD : TEXT_PRIMARY;
			guiGraphics.fill(pill.x(), pill.y(), pill.x() + pill.w(), pill.y() + pill.h(), bg);
			drawBorder(guiGraphics, pill.x(), pill.y(), pill.w(), pill.h(), border);
			guiGraphics.centeredText(this.font, pill.label(), pill.x() + pill.w() / 2, pill.y() + 3, color);
		}
	}

	private void renderEntryGrid(GuiGraphicsExtractor guiGraphics) {
		guiGraphics.fill(listX, listY, listX + listW, listY + listH, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, listX, listY, listW, listH, BORDER_COLOR);

		if (filteredEntries.isEmpty()) {
			Component empty = Component.translatable("gui.catrealm-additions.wiki.index.empty");
			guiGraphics.centeredText(this.font, empty, listX + listW / 2, listY + listH / 2 - 4, TEXT_MUTED);
			return;
		}

		int cols = columnCount();
		int innerPad = 5;
		int scrollbarReserve = maxScroll > 0 ? 10 : 0;
		int availW = listW - innerPad * 2 - scrollbarReserve;
		int cardW = (availW - CARD_GAP * (cols - 1)) / cols;
		int mx = guiGraphics.mouseX();
		int my = guiGraphics.mouseY();
		boolean pointerInList = !draggingScrollbar
				&& isInside(mx, my, listX + 1, listY + 1, listW - 2 - scrollbarReserve, listH - 2);

		guiGraphics.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
		try {
			for (int i = 0; i < filteredEntries.size(); i++) {
				int row = i / cols;
				int col = i % cols;
				int cx = listX + innerPad + col * (cardW + CARD_GAP);
				int cy = listY + innerPad + row * (CARD_HEIGHT + CARD_GAP) - scrollOffset;
				if (cy + CARD_HEIGHT < listY || cy > listY + listH) {
					continue;
				}
				CatalogEntry entry = filteredEntries.get(i);
				boolean hovered = pointerInList && isInside(mx, my, cx, cy, cardW, CARD_HEIGHT);
				renderEntryCard(guiGraphics, entry, cx, cy, cardW, CARD_HEIGHT, hovered);
			}
		} finally {
			guiGraphics.disableScissor();
		}

		if (maxScroll > 0) {
			updateScrollbarMetrics();
			boolean overTrack = draggingScrollbar || isInside(mx, my, scrollTrackX - 3, scrollTrackY, 10, scrollTrackH);
			guiGraphics.fill(scrollTrackX, scrollTrackY, scrollTrackX + 4, scrollTrackY + scrollTrackH, SCROLLBAR_TRACK);
			int thumbColor = draggingScrollbar ? ACCENT_GOLD : (overTrack ? 0xDDCCD7EA : SCROLLBAR_THUMB);
			guiGraphics.fill(scrollTrackX, scrollThumbY, scrollTrackX + 4, scrollThumbY + scrollThumbH, thumbColor);
		}
	}

	private void updateScrollbarMetrics() {
		int totalContentH = listH + maxScroll;
		this.scrollTrackX = listX + listW - 7;
		this.scrollTrackY = listY + 3;
		this.scrollTrackH = Math.max(1, listH - 6);
		this.scrollThumbH = Math.max(18, (int) ((long) scrollTrackH * listH / Math.max(1, totalContentH)));
		int travel = Math.max(1, scrollTrackH - scrollThumbH);
		this.scrollThumbY = scrollTrackY + (int) ((long) travel * scrollOffset / Math.max(1, maxScroll));
	}

	private void updateScrollFromMouseY(double mouseY) {
		if (maxScroll <= 0) {
			return;
		}
		updateScrollbarMetrics();
		int travel = Math.max(1, scrollTrackH - scrollThumbH);
		double thumbTop = mouseY - scrollbarGrabOffsetY;
		double fraction = Math.clamp((thumbTop - scrollTrackY) / (double) travel, 0.0, 1.0);
		this.scrollOffset = Math.clamp((int) Math.round(fraction * maxScroll), 0, maxScroll);
	}

	private void renderEntryCard(
			GuiGraphicsExtractor guiGraphics,
			CatalogEntry entry,
			int x,
			int y,
			int w,
			int h,
			boolean hovered
	) {
		guiGraphics.fill(x, y, x + w, y + h, hovered ? CARD_HOVER_BG_COLOR : CARD_BG_COLOR);
		drawBorder(guiGraphics, x, y, w, h, hovered ? ACCENT_GOLD : BORDER_COLOR);

		int iconSize = 26;
		int iconX = x + 5;
		int iconY = y + (h - iconSize) / 2;
		ItemStack stack = entry.kind() == Tab.CREATURES ? ItemStack.EMPTY : WikiItemResolver.getDisplayStackView(entry.key());
		WikiDataManager.LoadedImage fallbackImage = stack.isEmpty()
				? WikiDataManager.get().getOrRequestImage(entry.resolved().image(), entry.resolved().baseUrl())
				: null;
		if (!stack.isEmpty()) {
			guiGraphics.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, 0xFF10131A);
			drawBorder(guiGraphics, iconX, iconY, iconSize, iconSize, BORDER_COLOR);
			guiGraphics.fakeItem(stack, iconX + (iconSize - 16) / 2, iconY + (iconSize - 16) / 2);
		} else if (fallbackImage != null) {
			guiGraphics.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, 0xFF10131A);
			drawBorder(guiGraphics, iconX, iconY, iconSize, iconSize, hovered ? ACCENT_GOLD : BORDER_COLOR);
			CatRealmWikiScreen.blitFittedTexture(guiGraphics, fallbackImage.resources(), fallbackImage.width(), fallbackImage.height(), iconX, iconY, iconSize, iconSize);
		} else {
			int accent = entry.accentArgb();
			guiGraphics.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, (accent & 0x00FFFFFF) | 0x2B000000);
			drawBorder(guiGraphics, iconX, iconY, iconSize, iconSize, accent);
			String glyph = entry.title().isEmpty() ? "?" : entry.title().substring(0, 1);
			guiGraphics.centeredText(this.font, Component.literal(glyph).withStyle(ChatFormatting.BOLD), iconX + iconSize / 2, iconY + iconSize / 2 - 4, accent);
		}

		int textX = iconX + iconSize + 6;
		int badgeW = entry.badge().isEmpty() ? 0 : this.font.width(entry.badge()) + 8;
		int rightEdge = x + w - 6;
		int maxTitleW = Math.max(36, rightEdge - textX - (badgeW > 0 ? badgeW + 5 : 0));

		guiGraphics.text(this.font, trimToWidth(entry.title(), maxTitleW), textX, y + 6, hovered ? ACCENT_GOLD : TEXT_PRIMARY);

		if (badgeW > 0 && rightEdge - badgeW > textX + 24) {
			int badgeX = rightEdge - badgeW;
			int badgeY = y + 5;
			int accent = entry.accentArgb();
			guiGraphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + 11, (accent & 0x00FFFFFF) | 0x2E000000);
			drawBorder(guiGraphics, badgeX, badgeY, badgeW, 11, accent);
			guiGraphics.centeredText(this.font, entry.badge(), badgeX + badgeW / 2, badgeY + 2, accent);
		}

		int maxSubW = Math.max(40, rightEdge - textX);
		guiGraphics.text(this.font, trimToWidth(entry.subtitle(), maxSubW), textX, y + 19, TEXT_MUTED);
	}

	private void renderFooter(GuiGraphicsExtractor guiGraphics) {
		int footY = panelY + panelH - 13;
		String left = Component.translatable("gui.catrealm-additions.wiki.index.footer_tip").getString();
		String right = Component.translatable("gui.catrealm-additions.wiki.index.count", filteredEntries.size()).getString();
		int rightW = this.font.width(right);
		guiGraphics.text(this.font, trimToWidth(left, Math.max(60, panelW - PADDING * 2 - rightW - 8)), panelX + PADDING, footY, TEXT_MUTED);
		guiGraphics.text(this.font, right, panelX + panelW - PADDING - rightW, footY, TEXT_MUTED);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();

			if (searchBox != null && !searchBox.getValue().isEmpty()
					&& isInside(mx, my, clearBtnX, clearBtnY, clearBtnSize, clearBtnSize)) {
				searchBox.setValue("");
				this.setFocused(searchBox);
				return true;
			}

			for (SubFilterPill pill : subFilterPills) {
				if (isInside(mx, my, pill.x(), pill.y(), pill.w(), pill.h())) {
					if (!activeCreatureSubCategory.equals(pill.categoryKey())) {
						activeCreatureSubCategory = pill.categoryKey();
						scrollOffset = 0;
						refreshFiltered();
					}
					return true;
				}
			}

			if (maxScroll > 0) {
				updateScrollbarMetrics();
				if (isInside(mx, my, scrollTrackX - 3, scrollTrackY, 10, scrollTrackH)) {
					draggingScrollbar = true;
					if (my >= scrollThumbY && my < scrollThumbY + scrollThumbH) {
						scrollbarGrabOffsetY = my - scrollThumbY;
					} else {
						scrollbarGrabOffsetY = scrollThumbH * 0.5;
						updateScrollFromMouseY(my);
					}
					return true;
				}
			}

			if (isInside(mx, my, listX + 1, listY + 1, listW - 2, listH - 2)) {
				CatalogEntry clicked = findEntryAt(mx, my);
				if (clicked != null) {
					openEntry(clicked);
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (draggingScrollbar) {
			updateScrollFromMouseY(event.y());
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingScrollbar) {
			draggingScrollbar = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	private @Nullable CatalogEntry findEntryAt(double mx, double my) {
		int cols = columnCount();
		int innerPad = 5;
		int scrollbarReserve = maxScroll > 0 ? 10 : 0;
		int availW = listW - innerPad * 2 - scrollbarReserve;
		int cardW = (availW - CARD_GAP * (cols - 1)) / cols;
		for (int i = 0; i < filteredEntries.size(); i++) {
			int row = i / cols;
			int col = i % cols;
			int cx = listX + innerPad + col * (cardW + CARD_GAP);
			int cy = listY + innerPad + row * (CARD_HEIGHT + CARD_GAP) - scrollOffset;
			if (isInside(mx, my, cx, cy, cardW, CARD_HEIGHT)) {
				return filteredEntries.get(i);
			}
		}
		return null;
	}

	private void openEntry(CatalogEntry clicked) {
		ItemStack icon = clicked.kind() == Tab.CREATURES
				? ItemStack.EMPTY
				: WikiItemResolver.getDisplayStack(clicked.key());
		this.minecraft.gui.setScreen(new CatRealmWikiScreen(this, clicked.resolved(), icon));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (maxScroll > 0 && isInside(mouseX, mouseY, listX, listY, listW, listH)) {
			this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.round(verticalAmount * 26), 0, maxScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		WikiPonderController.notifyWikiScreenClosed();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	static List<CatalogEntry> buildCatalogEntries(WikiData.WikiIndex index) {
		List<CatalogEntry> list = new ArrayList<>(
				index.creatures().size() + index.magicWeapons().size() + index.items().size()
		);

		for (WikiData.CreatureDoc creature : index.creatures().values()) {
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forCreature(
					creature,
					index.pages().get(creature.pagePath()),
					index.baseUrl()
			);
			String subtitle = buildCreatureSubtitle(creature);
			String blob = (creature.name() + " " + creature.key() + " " + creature.categoryLabel()
					+ " " + creature.badge() + " " + subtitle + " " + creature.what()).toLowerCase(Locale.ROOT);
			list.add(new CatalogEntry(
					Tab.CREATURES,
					creature.key(),
					creature.name(),
					subtitle,
					creature.badge(),
					creatureAccentColor(creature.category()),
					creature.category(),
					blob,
					resolved
			));
		}

		for (WikiData.MagicWeapon weapon : index.magicWeapons().values()) {
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forWeapon(
					weapon,
					index.pages().get(weapon.pagePath()),
					index.baseUrl()
			);
			StringBuilder elemNames = new StringBuilder();
			for (String elKey : weapon.elements()) {
				WikiData.ElementMeta el = index.elements().get(elKey);
				if (!elemNames.isEmpty()) {
					elemNames.append('・');
				}
				elemNames.append(el != null ? el.name() : elKey);
			}
			String subtitle = weapon.enName().isBlank()
					? elemNames.toString()
					: (elemNames.isEmpty() ? weapon.enName() : elemNames + " · " + weapon.enName());
			String badge = CatRealmWikiScreen.rarityLabel(weapon.rarity());
			String blob = (weapon.name() + " " + weapon.enName() + " " + weapon.itemKey()
					+ " " + elemNames + " " + badge).toLowerCase(Locale.ROOT);
			list.add(new CatalogEntry(
					Tab.WEAPONS,
					weapon.itemKey(),
					weapon.name(),
					subtitle,
					badge,
					CatRealmWikiScreen.rarityColor(weapon.rarity()),
					"",
					blob,
					resolved
			));
		}

		String fallbackItemBadge = Component.translatable("gui.catrealm-additions.wiki.index.fallback_item_badge").getString();
		for (WikiData.ItemDoc item : index.items().values()) {
			WikiData.PageDoc page = index.pages().get(item.pagePath());
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forItem(item, page, index.baseUrl());
			String pageTitle = page != null && !page.title().isBlank() ? page.title() : fallbackItemBadge;
			String subtitle = !item.obtain().isBlank() ? item.obtain() : item.itemKey();
			String blob = (item.name() + " " + item.itemKey() + " " + pageTitle
					+ " " + item.obtain() + " " + item.what()).toLowerCase(Locale.ROOT);
			list.add(new CatalogEntry(
					Tab.ITEMS,
					item.itemKey(),
					item.name(),
					subtitle,
					pageTitle,
					0xFF8FA3BF,
					"",
					blob,
					resolved
			));
		}

		return List.copyOf(list);
	}

	static List<CatalogEntry> filterEntries(
			List<CatalogEntry> entries,
			Tab tab,
			@Nullable String creatureSubCategory,
			@Nullable String rawQuery
	) {
		String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
		String[] tokens = query.isEmpty() ? new String[0] : query.split("\\s+");
		String subFilter = creatureSubCategory == null ? "" : creatureSubCategory.trim().toLowerCase(Locale.ROOT);

		List<CatalogEntry> out = new ArrayList<>();
		for (CatalogEntry entry : entries) {
			if (tab != Tab.ALL && entry.kind() != tab) {
				continue;
			}
			if (tab == Tab.CREATURES && !subFilter.isEmpty() && !subFilter.equals(entry.subCategory())) {
				continue;
			}
			boolean matched = true;
			for (String token : tokens) {
				if (!token.isEmpty() && !entry.searchBlob().contains(token)) {
					matched = false;
					break;
				}
			}
			if (matched) {
				out.add(entry);
			}
		}
		return List.copyOf(out);
	}

	private static String buildCreatureSubtitle(WikiData.CreatureDoc creature) {
		StringBuilder sb = new StringBuilder(creature.categoryLabel());
		for (WikiData.KeyValue kv : creature.infobox()) {
			String k = kv.key();
			if (k.contains("區域") || k.contains("海域") || k.contains("樓層") || k.contains("捕獲方式")) {
				sb.append(" · ").append(kv.value());
				if (sb.length() >= 34) {
					break;
				}
			}
		}
		return sb.toString();
	}

	private static Component tabLabel(Tab tab, WikiData.WikiIndex index) {
		return switch (tab) {
			case CREATURES -> Component.translatable("gui.catrealm-additions.wiki.index.tab.creatures", index.creatures().size());
			case WEAPONS -> Component.translatable("gui.catrealm-additions.wiki.index.tab.weapons", index.magicWeapons().size());
			case ITEMS -> Component.translatable("gui.catrealm-additions.wiki.index.tab.items", index.items().size());
			case ALL -> Component.translatable("gui.catrealm-additions.wiki.index.tab.all");
		};
	}

	static int creatureAccentColor(String category) {
		return switch (category) {
			case "boss_trial" -> 0xFFF5B041;
			case "emergency_task" -> 0xFFE06C75;
			case "labyrinth_boss" -> 0xFFC084FC;
			case "labyrinth_hostile" -> 0xFFFB923C;
			case "labyrinth_friendly" -> 0xFF4ADE80;
			case "fishing" -> 0xFF38BDF8;
			default -> 0xFF56B6C2;
		};
	}

	private String trimToWidth(String text, int maxWidth) {
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		return this.font.plainSubstrByWidth(text, Math.max(8, maxWidth - this.font.width("..."))) + "...";
	}

	private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		guiGraphics.fill(x, y, x + w, y + 1, color);
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color);
		guiGraphics.fill(x, y + 1, x + 1, y + h - 1, color);
		guiGraphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}
}
