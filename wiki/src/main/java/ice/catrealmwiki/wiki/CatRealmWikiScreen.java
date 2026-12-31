package ice.catrealmwiki.wiki;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.compat.CompatScreen;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.compat.McTextureHandle;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
import java.util.function.ToIntFunction;

/**
 * Unified Master-Detail in-game CatRealm Wiki screen coordinating the collapsible
 * {@link WikiSidebarPanel}, {@link WikiCategoryPopover}, {@link WikiMagicSkillView},
 * {@link WikiDocRenderer}, and {@link WikiPortraitLightbox}.
 */
public final class CatRealmWikiScreen extends CompatScreen {
	private static final int HEADER_HEIGHT = 38;
	private static final int PADDING = 10;
	private static final int NARROW_BREAKPOINT = 470;
	static final long OPEN_ANIM_DURATION_MS = 220L;

	private record HistoryItem(WikiData.ResolvedEntry entry, ItemStack stack, int variantIndex) {
	}

	private final @Nullable Screen parent;
	private final long openedAtMs = System.currentTimeMillis();

	private final WikiSidebarPanel sidebar;
	private final WikiCategoryPopover categoryPopover = new WikiCategoryPopover();
	private final WikiMagicSkillView magicSkillView = new WikiMagicSkillView();
	private final WikiPortraitLightbox portraitLightbox = new WikiPortraitLightbox();

	private boolean sidebarOpen;
	private WikiData.@Nullable ResolvedEntry entry;
	private ItemStack displayStack = ItemStack.EMPTY;
	private @Nullable WikiDocRenderer docRenderer;
	private final List<HistoryItem> history = new ArrayList<>();
	private int historyIndex = -1;

	private int selectedVariantIndex;
	private boolean showWeaponOverview;

	// Layout geometry
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int sidebarX;
	private int sidebarW;
	private int detailX;
	private int detailW;
	private boolean showBothColumns;
	private boolean showSidebar;
	private boolean showDetail;

	// Detail header interactive rects
	private WikiUi.Rect sidebarToggleRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect historyBackRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect historyForwardRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect modeSkillsRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect modeOverviewRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect openBrowserRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect closeBtnRect = WikiUi.Rect.EMPTY;

	/**
	 * Opens the Wiki directly on a specific resolved item/weapon/creature (e.g. via Ponder [W]).
	 * Starts with the catalog sidebar collapsed for focused viewing; user can expand it in-place.
	 */
	public CatRealmWikiScreen(
			@Nullable Screen parent,
			WikiData.ResolvedEntry entry,
			ItemStack displayStack
	) {
		this(parent, entry, displayStack, null);
	}

	public CatRealmWikiScreen(
			@Nullable Screen parent,
			WikiData.ResolvedEntry entry,
			ItemStack displayStack,
			@Nullable String preferredVariant
	) {
		super(Component.literal(entry.title()));
		this.parent = parent;
		this.sidebarOpen = false;
		this.sidebar = new WikiSidebarPanel(CatRealmWikiIndexScreen.defaultTabFor(entry), "");
		ItemStack headerStack = entry.isCreature() ? ItemStack.EMPTY : displayStack.copy();
		setActiveEntryInternal(entry, headerStack, resolveInitialVariantIndex(entry, preferredVariant), true);
	}

	private CatRealmWikiScreen(
			@Nullable Screen parent,
			CatRealmWikiIndexScreen.Tab initialTab,
			@Nullable String initialQuery
	) {
		super(Component.translatable("gui.catrealm-wiki.wiki.index.title"));
		this.parent = parent;
		this.sidebarOpen = true;
		this.sidebar = new WikiSidebarPanel(initialTab, initialQuery != null ? initialQuery.trim() : "");
	}

	/**
	 * Opens the unified Master-Detail Wiki in catalog mode with the left sidebar expanded.
	 */
	public static CatRealmWikiScreen forCatalog(
			@Nullable Screen parent,
			CatRealmWikiIndexScreen.Tab initialTab,
			@Nullable String initialQuery
	) {
		return new CatRealmWikiScreen(parent, initialTab, initialQuery);
	}

	@Override
	protected void init() {
		if (this.docRenderer != null) {
			this.docRenderer.invalidateLayout();
		}
		this.sidebar.init(this.font, this::addWidget);
		this.categoryPopover.init(this.font, this::addWidget);

		if (this.entry == null && !this.sidebar.filteredEntries().isEmpty()) {
			CatRealmWikiIndexScreen.CatalogEntry first = this.sidebar.filteredEntries().getFirst();
			ItemStack stack = first.kind() == CatRealmWikiIndexScreen.Tab.CREATURES
					? ItemStack.EMPTY
					: WikiItemResolver.getDisplayStack(first.key());
			setActiveEntryInternal(first.resolved(), stack, 0, true);
		}
		computeLayout();
	}

	private void computeLayout() {
		boolean canSplit = this.width >= NARROW_BREAKPOINT;
		this.showBothColumns = this.sidebarOpen && canSplit;
		this.showSidebar = this.sidebarOpen;
		this.showDetail = !this.sidebarOpen || canSplit;

		if (this.showBothColumns) {
			this.panelW = Math.min(680, Math.max(450, this.width - 20));
			this.panelH = Math.min(380, Math.max(220, this.height - 22));
			this.sidebarW = Math.clamp((int) Math.round(this.panelW * 0.31), 160, 204);
			this.detailW = this.panelW - this.sidebarW;
		} else if (this.showSidebar) {
			this.panelW = Math.min(440, Math.max(260, this.width - 20));
			this.panelH = Math.min(360, Math.max(210, this.height - 22));
			this.sidebarW = this.panelW;
			this.detailW = 0;
		} else {
			this.panelW = Math.min(560, Math.max(280, this.width - 20));
			this.panelH = Math.min(360, Math.max(210, this.height - 22));
			this.sidebarW = 0;
			this.detailW = this.panelW;
		}

		this.panelX = (this.width - this.panelW) / 2;
		this.panelY = (this.height - this.panelH) / 2;
		this.sidebarX = this.panelX;
		this.detailX = this.panelX + (this.showBothColumns ? this.sidebarW : 0);

		this.sidebar.layout(this.showSidebar, this.sidebarX, this.panelY, this.sidebarW, this.panelH);
		layoutHeaderGeometry();
		syncInputWidgets();
	}

	private void layoutHeaderGeometry() {
		if (!this.showDetail) {
			return;
		}
		int btnY = this.panelY + 10;
		int btnH = 18;
		int leftX = this.detailX + PADDING;

		String toggleLabel = this.sidebarOpen
				? "◧"
				: "◧ " + Component.translatable("gui.catrealm-wiki.wiki.sidebar.show").getString();
		int toggleW = Math.max(20, this.font.width(toggleLabel) + 10);
		this.sidebarToggleRect = new WikiUi.Rect(leftX, btnY, toggleW, btnH);
		leftX += toggleW + 4;

		this.historyBackRect = new WikiUi.Rect(leftX, btnY, 16, btnH);
		leftX += 18;
		this.historyForwardRect = new WikiUi.Rect(leftX, btnY, 16, btnH);

		int rightX = this.detailX + this.detailW - PADDING;
		this.closeBtnRect = new WikiUi.Rect(rightX - 18, btnY, 18, btnH);
		rightX -= 22;

		URI wikiUri = this.entry != null ? this.entry.buildPageUri() : null;
		if (wikiUri != null) {
			String webLabel = Component.translatable("gui.catrealm-wiki.wiki.open_browser").getString();
			int webW = Math.max(54, this.font.width(webLabel) + 12);
			this.openBrowserRect = new WikiUi.Rect(rightX - webW, btnY, webW, btnH);
			rightX -= webW + 5;
		} else {
			this.openBrowserRect = WikiUi.Rect.EMPTY;
		}

		if (this.entry != null && this.entry.isMagicWeapon() && this.entry.hasItemOverview()) {
			String overviewLbl = Component.translatable("gui.catrealm-wiki.wiki.tab.overview").getString();
			String skillsLbl = Component.translatable("gui.catrealm-wiki.wiki.tab.skills").getString();
			int ovW = Math.max(38, this.font.width(overviewLbl) + 10);
			int skW = Math.max(38, this.font.width(skillsLbl) + 10);
			this.modeOverviewRect = new WikiUi.Rect(rightX - ovW, btnY, ovW, btnH);
			this.modeSkillsRect = new WikiUi.Rect(rightX - ovW - skW - 1, btnY, skW, btnH);
		} else {
			this.modeSkillsRect = WikiUi.Rect.EMPTY;
			this.modeOverviewRect = WikiUi.Rect.EMPTY;
		}
	}

	private void syncInputWidgets() {
		boolean overlayOpen = this.categoryPopover.isOpen() || this.portraitLightbox.isOpen();
		this.sidebar.syncInput(this.showSidebar, this.showSidebar && !overlayOpen);
		this.categoryPopover.syncInput(this.sidebar.currentCategories().size());
	}

	static int resolveInitialVariantIndex(WikiData.ResolvedEntry entry, @Nullable String preferredVariant) {
		if (preferredVariant == null || preferredVariant.isBlank()) {
			return 0;
		}
		List<WikiData.KeyValue> variants = entry.imageVariants();
		String needle = preferredVariant.trim();
		for (int i = 0; i < variants.size(); i++) {
			if (needle.equalsIgnoreCase(variants.get(i).key().trim())) {
				return i;
			}
		}
		return 0;
	}

	private void setActiveEntryInternal(
			WikiData.ResolvedEntry target,
			ItemStack stack,
			int variantIndex,
			boolean pushHistory
	) {
		if (this.entry != null && this.entry.itemKey().equals(target.itemKey())) {
			return;
		}
		this.magicSkillView.resetForNewEntry();
		this.entry = target;
		this.displayStack = stack.copy();
		this.docRenderer = new WikiDocRenderer(target);
		List<WikiData.KeyValue> variants = target.imageVariants();
		this.selectedVariantIndex = variants.isEmpty() ? 0 : Math.clamp(variantIndex, 0, variants.size() - 1);
		this.showWeaponOverview = false;
		this.portraitLightbox.close();

		if (pushHistory) {
			while (this.history.size() > this.historyIndex + 1) {
				this.history.removeLast();
			}
			this.history.add(new HistoryItem(target, this.displayStack.copy(), this.selectedVariantIndex));
			this.historyIndex = this.history.size() - 1;
		}
		if (this.font != null) {
			layoutHeaderGeometry();
		}
	}

	private void navigateToEntry(WikiData.ResolvedEntry target, @Nullable ItemStack explicitStack, boolean pushHistory) {
		ItemStack stack = explicitStack != null
				? explicitStack
				: (target.isCreature() ? ItemStack.EMPTY : WikiItemResolver.getDisplayStack(target.itemKey()));
		setActiveEntryInternal(target, stack, 0, pushHistory);
		if (this.width < NARROW_BREAKPOINT && this.sidebarOpen) {
			this.sidebarOpen = false;
			computeLayout();
		}
	}

	private void goHistory(int delta) {
		int next = this.historyIndex + delta;
		if (next < 0 || next >= this.history.size()) {
			return;
		}
		this.historyIndex = next;
		HistoryItem item = this.history.get(next);
		setActiveEntryInternal(item.entry(), item.stack(), item.variantIndex(), false);
		WikiUi.playClickSound(this.minecraft);
	}

	private void toggleSidebar() {
		this.sidebarOpen = !this.sidebarOpen;
		this.categoryPopover.close();
		computeLayout();
		WikiUi.playClickSound(this.minecraft);
	}

	private void selectVariant(int index) {
		if (this.entry == null) {
			return;
		}
		List<WikiData.KeyValue> variants = this.entry.imageVariants();
		if (variants.size() <= 1) {
			return;
		}
		int clamped = Math.clamp(index, 0, variants.size() - 1);
		if (clamped != this.selectedVariantIndex) {
			this.selectedVariantIndex = clamped;
			if (this.historyIndex >= 0 && this.historyIndex < this.history.size()) {
				this.history.set(this.historyIndex, new HistoryItem(this.entry, this.displayStack.copy(), clamped));
			}
			WikiUi.playClickSound(this.minecraft);
		}
	}

	private @Nullable String activeImagePath() {
		if (this.entry == null) {
			return null;
		}
		List<WikiData.KeyValue> variants = this.entry.imageVariants();
		if (!variants.isEmpty()) {
			return variants.get(Math.clamp(this.selectedVariantIndex, 0, variants.size() - 1)).value();
		}
		return this.entry.image();
	}

	private void setWeaponOverview(boolean overview) {
		if (this.entry == null || !this.entry.hasItemOverview() || this.showWeaponOverview == overview) {
			return;
		}
		this.showWeaponOverview = overview;
		if (this.docRenderer != null) {
			this.docRenderer.resetScroll();
		}
		if (overview) {
			this.magicSkillView.pauseForOverview();
		}
		WikiUi.playClickSound(this.minecraft);
	}

	@Override
	protected void extractScreen(GuiGraphicsExtractor guiGraphics, int mx, int my, float partialTick) {
		WikiDataManager.get().processPendingImageUploads();
		double openProgress = computeOpenAnimProgress(System.currentTimeMillis() - openedAtMs, OPEN_ANIM_DURATION_MS);
		double eased = easeOutCubic(openProgress);
		boolean animating = openProgress < 1.0;

		guiGraphics.fill(0, 0, this.width, this.height,
				animating ? scaleAlpha(WikiUi.BACKDROP_COLOR, eased) : WikiUi.BACKDROP_COLOR);

		if (animating) {
			float scale = (float) (0.91 + 0.09 * eased);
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
			int outerBorder = animating ? lerpColor(WikiUi.ACCENT_GOLD, WikiUi.BORDER_SUBTLE, eased) : WikiUi.BORDER_SUBTLE;
			guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, WikiUi.PANEL_BG_COLOR);
			WikiUi.drawBorder(guiGraphics, panelX, panelY, panelW, panelH, outerBorder);

			boolean overlayActive = this.categoryPopover.isOpen() || this.portraitLightbox.isOpen();
			int effMx = overlayActive ? -1 : mx;
			int effMy = overlayActive ? -1 : my;

			if (this.showSidebar) {
				String activeKey = this.entry != null ? this.entry.itemKey() : null;
				this.sidebar.render(guiGraphics, this.font, activeKey, this.categoryPopover.isOpen(), effMx, effMy, partialTick);
			}
			if (this.showBothColumns) {
				guiGraphics.fill(panelX + sidebarW, panelY + 1, panelX + sidebarW + 1, panelY + panelH - 1, WikiUi.BORDER_SUBTLE);
			}
			if (this.showDetail) {
				renderDetailPane(guiGraphics, effMx, effMy);
			}

			if (this.categoryPopover.isOpen()) {
				this.categoryPopover.render(
						guiGraphics,
						this.font,
						panelX,
						panelY,
						panelW,
						panelH,
						this.sidebar.filterDropdownBottomY(),
						this.sidebar.currentCategories(),
						this.sidebar.activeSubCategory(),
						mx,
						my,
						partialTick
				);
			}
			if (this.portraitLightbox.isOpen()) {
				this.portraitLightbox.render(
						guiGraphics,
						this.font,
						this.width,
						this.height,
						this.entry,
						activeImagePath(),
						this.selectedVariantIndex,
						mx,
						my
				);
			}
		} finally {
			if (animating) {
				guiGraphics.pose().popMatrix();
			}
		}
	}

	private void renderDetailPane(GuiGraphicsExtractor guiGraphics, int mx, int my) {
		guiGraphics.fill(detailX + 1, panelY + 1, detailX + detailW - 1, panelY + HEADER_HEIGHT, WikiUi.HEADER_BG_COLOR);
		guiGraphics.fill(detailX + 1, panelY + HEADER_HEIGHT, detailX + detailW - 1, panelY + HEADER_HEIGHT + 1, WikiUi.BORDER_SUBTLE);

		renderDetailHeader(guiGraphics, mx, my);

		if (this.entry == null) {
			guiGraphics.centeredText(this.font,
					Component.translatable("gui.catrealm-wiki.wiki.index.empty"),
					detailX + detailW / 2,
					panelY + HEADER_HEIGHT + (panelH - HEADER_HEIGHT) / 2 - 4,
					WikiUi.TEXT_MUTED);
			return;
		}

		if (this.entry.isMagicWeapon() && this.entry.weapon() != null && !this.showWeaponOverview) {
			this.magicSkillView.render(
					guiGraphics,
					this.font,
					this.entry.weapon(),
					this.entry.baseUrl(),
					detailX + PADDING,
					panelY + HEADER_HEIGHT + 8,
					detailW - PADDING * 2,
					panelY + panelH,
					mx,
					my
			);
		} else {
			if (this.entry.isMagicWeapon()) {
				this.magicSkillView.pauseForOverview();
			}
			renderDocBody(guiGraphics, mx, my);
		}
	}

	private void renderDetailHeader(GuiGraphicsExtractor guiGraphics, int mx, int my) {
		String toggleLabel = this.sidebarOpen
				? "◧"
				: "◧ " + Component.translatable("gui.catrealm-wiki.wiki.sidebar.show").getString();
		WikiUi.drawFlatButton(guiGraphics, this.font, sidebarToggleRect, toggleLabel, sidebarToggleRect.contains(mx, my), false, true);

		boolean canBack = this.historyIndex > 0;
		boolean canFwd = this.historyIndex < this.history.size() - 1;
		WikiUi.drawFlatButton(guiGraphics, this.font, historyBackRect, "‹", canBack && historyBackRect.contains(mx, my), false, canBack);
		WikiUi.drawFlatButton(guiGraphics, this.font, historyForwardRect, "›", canFwd && historyForwardRect.contains(mx, my), false, canFwd);

		WikiUi.drawFlatButton(guiGraphics, this.font, closeBtnRect, "✕", closeBtnRect.contains(mx, my), false, true);
		if (openBrowserRect.w() > 0) {
			WikiUi.drawFlatButton(guiGraphics, this.font, openBrowserRect,
					Component.translatable("gui.catrealm-wiki.wiki.open_browser").getString(),
					openBrowserRect.contains(mx, my), false, true);
		}
		if (modeSkillsRect.w() > 0 && modeOverviewRect.w() > 0) {
			WikiUi.drawFlatButton(guiGraphics, this.font, modeSkillsRect,
					Component.translatable("gui.catrealm-wiki.wiki.tab.skills").getString(),
					modeSkillsRect.contains(mx, my), !this.showWeaponOverview, true);
			WikiUi.drawFlatButton(guiGraphics, this.font, modeOverviewRect,
					Component.translatable("gui.catrealm-wiki.wiki.tab.overview").getString(),
					modeOverviewRect.contains(mx, my), this.showWeaponOverview, true);
		}

		if (this.entry == null) {
			return;
		}

		int iconX = historyForwardRect.x() + historyForwardRect.w() + 8;
		int iconY = panelY + 11;
		int rightLimit = modeSkillsRect.w() > 0
				? modeSkillsRect.x() - 6
				: (openBrowserRect.w() > 0 ? openBrowserRect.x() - 6 : closeBtnRect.x() - 6);

		WikiDataManager.LoadedImage headerImg = displayStack.isEmpty()
				? WikiDataManager.get().getOrRequestImage(activeImagePath(), entry.baseUrl())
				: null;
		if (!displayStack.isEmpty()) {
			guiGraphics.fakeItem(displayStack, iconX, iconY);
		} else if (headerImg != null) {
			guiGraphics.fill(iconX - 1, iconY - 1, iconX + 17, iconY + 17, WikiUi.SURFACE_DEEP_COLOR);
			WikiUi.drawBorder(guiGraphics, iconX - 1, iconY - 1, 18, 18, WikiUi.BORDER_SUBTLE);
			WikiUi.blitFittedTexture(guiGraphics, headerImg.resources(), headerImg.width(), headerImg.height(), iconX, iconY, 16, 16);
		} else {
			int accent = entry.creature() != null
					? CatRealmWikiIndexScreen.creatureAccentColor(entry.creature().category())
					: WikiUi.ACCENT_GOLD;
			guiGraphics.fill(iconX, iconY, iconX + 16, iconY + 16, (accent & 0x00FFFFFF) | 0x26000000);
			WikiUi.drawBorder(guiGraphics, iconX, iconY, 16, 16, accent);
			String glyph = entry.title().isEmpty() ? "?" : entry.title().substring(0, 1);
			guiGraphics.centeredText(this.font, Component.literal(glyph).withStyle(ChatFormatting.BOLD), iconX + 8, iconY + 4, accent);
		}

		int textX = iconX + 22;
		int maxHeaderW = Math.max(40, rightLimit - textX);
		int titleY = panelY + 8;

		WikiData.MagicWeapon weapon = entry.isMagicWeapon() ? entry.weapon() : null;
		WikiData.CreatureDoc creature = entry.creature();
		String badgeText = null;
		int badgeColor = WikiUi.ACCENT_GOLD;
		if (weapon != null) {
			badgeText = rarityLabel(weapon.rarity());
			badgeColor = rarityColor(weapon.rarity());
		} else if (creature != null && !creature.badge().isBlank()) {
			badgeText = creature.badge();
			badgeColor = CatRealmWikiIndexScreen.creatureAccentColor(creature.category());
		}

		int curX = textX;
		if (badgeText != null) {
			int badgeW = this.font.width(badgeText) + 8;
			int maxTitleW = Math.max(32, maxHeaderW - badgeW - 6);
			Component titleComp = WikiUi.trimBoldToWidth(this.font, entry.title(), maxTitleW);
			guiGraphics.text(this.font, titleComp, curX, titleY, WikiUi.ACCENT_GOLD);
			curX += this.font.width(titleComp) + 5;
			guiGraphics.fill(curX, titleY - 1, curX + badgeW, titleY + 10, (badgeColor & 0x00FFFFFF) | 0x28000000);
			WikiUi.drawBorder(guiGraphics, curX, titleY - 1, badgeW, 11, (badgeColor & 0x00FFFFFF) | 0xAA000000);
			guiGraphics.text(this.font, badgeText, curX + 4, titleY + 1, badgeColor);
			curX += badgeW + 4;
		} else {
			Component titleComp = WikiUi.trimBoldToWidth(this.font, entry.title(), maxHeaderW);
			guiGraphics.text(this.font, titleComp, curX, titleY, WikiUi.ACCENT_GOLD);
			curX += this.font.width(titleComp) + 5;
		}

		if (!entry.elements().isEmpty() && curX < rightLimit - 24) {
			WikiData.WikiIndex index = WikiDataManager.get().getIndex();
			for (String elKey : entry.elements()) {
				WikiData.ElementMeta el = index.elements().get(elKey);
				String lbl = el != null ? el.name() : elKey;
				int rgb = el != null ? el.colorRgb() : 0xCCCCCC;
				int argb = 0xFF000000 | rgb;
				int pw = this.font.width(lbl) + 6;
				if (curX + pw > rightLimit) {
					break;
				}
				guiGraphics.fill(curX, titleY - 1, curX + pw, titleY + 10, (rgb & 0x00FFFFFF) | 0x26000000);
				guiGraphics.text(this.font, lbl, curX + 3, titleY + 1, argb);
				curX += pw + 3;
			}
		}

		String subtitle;
		if (weapon != null && !weapon.enName().isBlank()) {
			subtitle = weapon.enName() + " · " + entry.itemKey();
		} else if (creature != null) {
			subtitle = creature.categoryLabel() + " · " + creature.key();
		} else {
			subtitle = entry.itemKey();
		}
		guiGraphics.text(this.font, WikiDocRenderer.trimToWidth(this.font, subtitle, maxHeaderW), textX, panelY + 23, WikiUi.TEXT_MUTED);
	}

	private void renderDocBody(GuiGraphicsExtractor guiGraphics, int mx, int my) {
		if (this.docRenderer == null) {
			return;
		}
		int viewX = detailX + PADDING - 2;
		int viewY = panelY + HEADER_HEIGHT + 6;
		int viewW = detailW - PADDING * 2 + 4;
		int viewH = Math.max(60, panelH - HEADER_HEIGHT - 22);
		this.docRenderer.render(guiGraphics, this.font, viewX, viewY, viewW, viewH, activeImagePath(), this.selectedVariantIndex, mx, my);

		Component tip = Component.translatable("gui.catrealm-wiki.wiki.item_footer_tip");
		guiGraphics.text(this.font, WikiDocRenderer.trimToWidth(this.font, tip.getString(), detailW - PADDING * 2),
				detailX + PADDING, panelY + panelH - 12, WikiUi.TEXT_MUTED);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == InputConstants.MOUSE_BUTTON_4) {
			goHistory(-1);
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_5) {
			goHistory(1);
			return true;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return super.mouseClicked(event, doubleClick);
		}
		double mx = event.x();
		double my = event.y();

		// 1. Lightbox modal
		if (this.portraitLightbox.isOpen()) {
			switch (this.portraitLightbox.mouseClicked(mx, my)) {
				case WikiPortraitLightbox.ClickAction.Close() -> {
					syncInputWidgets();
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiPortraitLightbox.ClickAction.SelectVariant sv -> selectVariant(sv.index());
				case WikiPortraitLightbox.ClickAction.Handled() -> {
				}
			}
			return true;
		}

		// 2. Category popover
		if (this.categoryPopover.isOpen()) {
			switch (this.categoryPopover.mouseClicked(event, doubleClick, this::setFocused)) {
				case WikiCategoryPopover.ClickAction.Close() -> {
					syncInputWidgets();
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiCategoryPopover.ClickAction.SelectCategory sc -> {
					this.sidebar.selectCategory(sc.categoryKey());
					computeLayout();
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiCategoryPopover.ClickAction.Handled() -> {
				}
			}
			return true;
		}

		// 3. Left catalog sidebar
		if (this.showSidebar && this.sidebar.containsPoint(mx, my)) {
			switch (this.sidebar.mouseClicked(event, doubleClick, this::setFocused)) {
				case WikiSidebarPanel.ClickAction.TabChanged() -> {
					this.categoryPopover.close();
					this.categoryPopover.resetQuery();
					computeLayout();
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiSidebarPanel.ClickAction.FilterChanged() -> {
					computeLayout();
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiSidebarPanel.ClickAction.TogglePopover() -> {
					EditBox toFocus = this.categoryPopover.toggle(this.sidebar.currentCategories());
					syncInputWidgets();
					if (toFocus != null) {
						this.setFocused(toFocus);
					}
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiSidebarPanel.ClickAction.SelectEntry se -> {
					CatRealmWikiIndexScreen.CatalogEntry clicked = se.entry();
					ItemStack stack = clicked.kind() == CatRealmWikiIndexScreen.Tab.CREATURES
							? ItemStack.EMPTY
							: WikiItemResolver.getDisplayStack(clicked.key());
					navigateToEntry(clicked.resolved(), stack, true);
					WikiUi.playClickSound(this.minecraft);
				}
				case WikiSidebarPanel.ClickAction.Handled() -> {
				}
			}
			return true;
		}

		this.sidebar.blurSearch(this::setFocused);

		// 4. Right detail pane
		if (this.showDetail) {
			if (sidebarToggleRect.contains(mx, my)) {
				toggleSidebar();
				return true;
			}
			if (historyBackRect.contains(mx, my)) {
				goHistory(-1);
				return true;
			}
			if (historyForwardRect.contains(mx, my)) {
				goHistory(1);
				return true;
			}
			if (closeBtnRect.contains(mx, my)) {
				WikiUi.playClickSound(this.minecraft);
				onClose();
				return true;
			}
			if (openBrowserRect.w() > 0 && openBrowserRect.contains(mx, my) && this.entry != null) {
				URI uri = this.entry.buildPageUri();
				if (uri != null) {
					WikiUi.playClickSound(this.minecraft);
					ConfirmLinkScreen.confirmLinkNow(this, uri, true);
				}
				return true;
			}
			if (modeSkillsRect.w() > 0 && modeSkillsRect.contains(mx, my)) {
				setWeaponOverview(false);
				return true;
			}
			if (modeOverviewRect.w() > 0 && modeOverviewRect.contains(mx, my)) {
				setWeaponOverview(true);
				return true;
			}

			if (this.entry != null && this.entry.isMagicWeapon() && this.entry.weapon() != null && !this.showWeaponOverview) {
				if (this.magicSkillView.mouseClicked(this.entry.weapon(), mx, my, () -> WikiUi.playClickSound(this.minecraft))) {
					return true;
				}
			} else if (this.docRenderer != null) {
				WikiDocRenderer.ClickResult result = this.docRenderer.mouseClicked(mx, my);
				if (result != null) {
					switch (result) {
						case WikiDocRenderer.ClickResult.OpenLightbox() -> {
							this.portraitLightbox.open();
							syncInputWidgets();
							WikiUi.playClickSound(this.minecraft);
						}
						case WikiDocRenderer.ClickResult.SelectVariant sv -> selectVariant(sv.index());
						case WikiDocRenderer.ClickResult.Navigate nav -> {
							navigateToEntry(nav.target(), null, true);
							WikiUi.playClickSound(this.minecraft);
						}
						case WikiDocRenderer.ClickResult.Handled() -> {
						}
					}
					return true;
				}
			}
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (this.categoryPopover.mouseDragged(event.y())) {
			return true;
		}
		if (this.sidebar.mouseDragged(event.y())) {
			return true;
		}
		if (this.docRenderer != null && this.docRenderer.mouseDragged(event.y())) {
			return true;
		}
		if (this.magicSkillView.mouseDragged(event.x())) {
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.categoryPopover.mouseReleased()) {
			return true;
		}
		if (this.sidebar.mouseReleased()) {
			return true;
		}
		if (this.docRenderer != null && this.docRenderer.mouseReleased()) {
			return true;
		}
		if (this.magicSkillView.mouseReleased()) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (this.portraitLightbox.isOpen()) {
			return true;
		}
		if (this.categoryPopover.isOpen()) {
			this.categoryPopover.mouseScrolled(mouseX, mouseY, verticalAmount);
			return true;
		}
		if (this.showSidebar && this.sidebar.mouseScrolled(mouseX, mouseY, verticalAmount)) {
			return true;
		}
		if (this.showDetail && this.entry != null) {
			if (this.entry.isMagicWeapon() && !this.showWeaponOverview) {
				if (this.magicSkillView.mouseScrolled(mouseX, mouseY, verticalAmount)) {
					return true;
				}
			} else if (this.docRenderer != null && this.docRenderer.mouseScrolled(verticalAmount)) {
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			if (this.portraitLightbox.isOpen()) {
				this.portraitLightbox.close();
				syncInputWidgets();
				return true;
			}
			if (this.categoryPopover.isOpen()) {
				this.categoryPopover.close();
				syncInputWidgets();
				return true;
			}
			onClose();
			return true;
		}

		if (event.key() == InputConstants.KEY_F && event.hasControlDown()) {
			this.categoryPopover.close();
			this.portraitLightbox.close();
			if (!this.sidebarOpen) {
				this.sidebarOpen = true;
				computeLayout();
			} else {
				syncInputWidgets();
			}
			EditBox box = this.sidebar.searchBox();
			if (box != null) {
				this.setFocused(box);
			}
			return true;
		}

		if (this.sidebar.isSearchFocused() || this.categoryPopover.isSearchFocused()) {
			return super.keyPressed(event);
		}

		int key = event.key();
		if (this.showSidebar && !this.categoryPopover.isOpen() && !this.portraitLightbox.isOpen()) {
			if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
				String curKey = this.entry != null ? this.entry.itemKey() : null;
				CatRealmWikiIndexScreen.CatalogEntry next = this.sidebar.stepSelection(curKey, key == InputConstants.KEY_DOWN ? 1 : -1);
				if (next != null) {
					ItemStack stack = next.kind() == CatRealmWikiIndexScreen.Tab.CREATURES
							? ItemStack.EMPTY
							: WikiItemResolver.getDisplayStack(next.key());
					setActiveEntryInternal(next.resolved(), stack, 0, true);
				}
				return true;
			}
		}

		if (this.entry != null && this.entry.isMagicWeapon() && this.entry.weapon() != null) {
			if (key == InputConstants.KEY_TAB && this.entry.hasItemOverview()) {
				setWeaponOverview(!this.showWeaponOverview);
				return true;
			}
			if (!this.showWeaponOverview && !this.entry.weapon().skills().isEmpty()) {
				if (key == InputConstants.KEY_SPACE && this.magicSkillView.togglePauseIfActive()) {
					return true;
				}
				if (key == InputConstants.KEY_LEFT) {
					if (this.magicSkillView.selectSkill(this.entry.weapon(), this.magicSkillView.selectedSkillIndex() - 1)) {
						WikiUi.playClickSound(this.minecraft);
					}
					return true;
				}
				if (key == InputConstants.KEY_RIGHT) {
					if (this.magicSkillView.selectSkill(this.entry.weapon(), this.magicSkillView.selectedSkillIndex() + 1)) {
						WikiUi.playClickSound(this.minecraft);
					}
					return true;
				}
				if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_3) {
					if (this.magicSkillView.selectSkill(this.entry.weapon(), key - InputConstants.KEY_1)) {
						WikiUi.playClickSound(this.minecraft);
					}
					return true;
				}
			}
		} else if (this.entry != null && this.entry.imageVariants().size() > 1) {
			if (key == InputConstants.KEY_LEFT) {
				selectVariant(selectedVariantIndex - 1);
				return true;
			}
			if (key == InputConstants.KEY_RIGHT) {
				selectVariant(selectedVariantIndex + 1);
				return true;
			}
			if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_3) {
				selectVariant(key - InputConstants.KEY_1);
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public void removed() {
		this.magicSkillView.close();
		super.removed();
	}

	@Override
	public void onClose() {
		this.magicSkillView.close();
		WikiPonderController.notifyWikiScreenClosed();
		McScreenCompat.setScreen(this.minecraft, this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	static void blitFittedTexture(
			GuiGraphicsExtractor guiGraphics,
			McTextureHandle resources,
			int srcW,
			int srcH,
			int x,
			int y,
			int w,
			int h
	) {
		WikiUi.blitFittedTexture(guiGraphics, resources, srcW, srcH, x, y, w, h);
	}

	static String formatPlaybackTime(double currentSec, double durationSec) {
		double clampedDur = Math.max(0.0, durationSec);
		double clampedCur = Math.clamp(currentSec, 0.0, clampedDur);
		return String.format(Locale.ROOT, "%.1fs / %.1fs", clampedCur, clampedDur);
	}

	static String summarizeRecipeIngredients(WikiData.CraftingRecipe recipe) {
		return WikiDocRenderer.summarizeRecipeIngredients(recipe);
	}

	static List<String> wrapLines(String text, int maxWidth, ToIntFunction<String> widthFn) {
		return WikiDocRenderer.wrapLines(text, maxWidth, widthFn);
	}

	static String rarityLabel(String rarity) {
		return switch (rarity) {
			case "rare" -> Component.translatable("gui.catrealm-wiki.wiki.rarity.rare").getString();
			case "legendary" -> Component.translatable("gui.catrealm-wiki.wiki.rarity.legendary").getString();
			case "mythic" -> Component.translatable("gui.catrealm-wiki.wiki.rarity.mythic").getString();
			default -> Component.translatable("gui.catrealm-wiki.wiki.rarity.common").getString();
		};
	}

	static int rarityColor(String rarity) {
		return switch (rarity) {
			case "rare" -> 0xFF55C4FF;
			case "legendary" -> 0xFFFFB74D;
			case "mythic" -> 0xFFC084FC;
			default -> 0xFFB8C2D4;
		};
	}

	static double computeOpenAnimProgress(long elapsedMs, long durationMs) {
		if (durationMs <= 0L) {
			return 1.0;
		}
		return Math.clamp(elapsedMs / (double) durationMs, 0.0, 1.0);
	}

	static double easeOutCubic(double t) {
		double inv = 1.0 - Math.clamp(t, 0.0, 1.0);
		return 1.0 - inv * inv * inv;
	}

	static int scaleAlpha(int argb, double factor) {
		int alpha = (argb >>> 24) & 0xFF;
		int scaled = Math.clamp((int) Math.round(alpha * Math.clamp(factor, 0.0, 1.0)), 0, 255);
		return (scaled << 24) | (argb & 0x00FFFFFF);
	}

	static int lerpColor(int fromArgb, int toArgb, double t) {
		double clamped = Math.clamp(t, 0.0, 1.0);
		int a = (int) Math.round(((fromArgb >>> 24) & 0xFF) + (((toArgb >>> 24) & 0xFF) - ((fromArgb >>> 24) & 0xFF)) * clamped);
		int r = (int) Math.round(((fromArgb >>> 16) & 0xFF) + (((toArgb >>> 16) & 0xFF) - ((fromArgb >>> 16) & 0xFF)) * clamped);
		int g = (int) Math.round(((fromArgb >>> 8) & 0xFF) + (((toArgb >>> 8) & 0xFF) - ((fromArgb >>> 8) & 0xFF)) * clamped);
		int b = (int) Math.round((fromArgb & 0xFF) + ((toArgb & 0xFF) - (fromArgb & 0xFF)) * clamped);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}
}
