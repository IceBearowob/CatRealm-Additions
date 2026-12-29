package ice.catrealmadditions.wiki;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * In-game CatRealm Wiki viewer for magic weapons (stats + H.264 Baseline MP4 skill previews)
 * and CatRealm custom items, with a direct link to open the full Wiki page in the browser.
 */
public final class CatRealmWikiScreen extends Screen {
	private static final int BACKDROP_COLOR = 0xA80A0C10;
	private static final int PANEL_BG_COLOR = 0xF214171D;
	private static final int HEADER_BG_COLOR = 0xFF1B202A;
	private static final int SUBPANEL_BG_COLOR = 0xCC1A202B;
	private static final int BORDER_COLOR = 0xFF3A4354;
	private static final int ACCENT_GOLD = 0xFFF5B041;
	private static final int TEXT_PRIMARY = 0xFFF2F5FA;
	private static final int TEXT_SECONDARY = 0xFFB8C2D4;
	private static final int TEXT_MUTED = 0xFF7D8798;
	private static final int SCROLLBAR_TRACK = 0x44FFFFFF;
	private static final int SCROLLBAR_THUMB = 0xAA9AA7BE;

	private static final int HEADER_HEIGHT = 38;
	private static final int PADDING = 12;
	static final long OPEN_ANIM_DURATION_MS = 220L;
	private static final DecimalFormat CD_FORMAT = new DecimalFormat("0.##");

	private static final int CONTROL_BTN_BG = 0xFF232A38;
	private static final int SEEK_TRACK_COLOR = 0x44FFFFFF;

	private final @Nullable Screen parent;
	private final WikiData.ResolvedEntry entry;
	private final ItemStack displayStack;
	private final long openedAtMs = System.currentTimeMillis();

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;

	private int selectedSkillIndex;
	private int selectedVariantIndex;
	private boolean showWeaponOverview;
	private @Nullable Button previewModeButton;
	private @Nullable Button overviewModeButton;
	private final List<Button> skillButtons = new ArrayList<>();
	private final List<Button> variantButtons = new ArrayList<>();

	private @Nullable Mp4SkillPlayer mp4Player;
	private boolean preservedSlowMotion;
	private boolean mp4ControlsActive;
	private boolean draggingSeekBar;
	private boolean playingBeforeSeekDrag;
	private int videoBoxX;
	private int videoBoxY;
	private int videoBoxW;
	private int videoBoxH;
	private int seekBarX;
	private int seekBarY;
	private int seekBarW;
	private int seekBarH;
	private int playBtnX;
	private int playBtnY;
	private int playBtnW;
	private int playBtnH;
	private int replayBtnX;
	private int replayBtnY;
	private int replayBtnW;
	private int replayBtnH;
	private int speedBtnX;
	private int speedBtnY;
	private int speedBtnW;
	private int speedBtnH;

	private int scrollOffset;
	private int maxScroll;
	private boolean draggingDocScrollbar;
	private double docScrollGrabOffsetY;
	private int docScrollTrackX;
	private int docScrollTrackY;
	private int docScrollTrackH;
	private int docScrollThumbY;
	private int docScrollThumbH;

	public CatRealmWikiScreen(
			@Nullable Screen parent,
			WikiData.ResolvedEntry entry,
			ItemStack displayStack
	) {
		super(Component.literal(entry.title()));
		this.parent = parent;
		this.entry = entry;
		this.displayStack = displayStack.copy();
	}

	@Override
	protected void init() {
		boolean wideItem = !entry.isMagicWeapon() && (entry.hasTables() || entry.hasRecipes() || !entry.itemInfobox().isEmpty());
		boolean hasItemElements = !entry.isMagicWeapon() && (!entry.elements().isEmpty() || entry.imageVariants().size() > 1);
		this.panelW = entry.isMagicWeapon()
				? Math.min(500, Math.max(280, this.width - 24))
				: (wideItem
						? Math.min(480, Math.max(280, this.width - 24))
						: Math.min(410, Math.max(260, this.width - 28)));
		this.panelH = (entry.isMagicWeapon() || hasItemElements)
				? Math.min(300, Math.max(195, this.height - 28))
				: (wideItem
						? Math.min(285, Math.max(190, this.height - 28))
						: Math.min(240, Math.max(175, this.height - 32)));
		this.panelX = (this.width - this.panelW) / 2;
		this.panelY = (this.height - this.panelH) / 2;

		int closeW = 20;
		int closeX = panelX + panelW - PADDING - closeW;
		int btnY = panelY + 9;
		this.addRenderableWidget(Button.builder(Component.literal("✕"), btn -> onClose())
				.bounds(closeX, btnY, closeW, 20)
				.build());

		int nextRightX = closeX;
		URI wikiUri = entry.buildPageUri();
		if (wikiUri != null) {
			int openW = 88;
			int openX = nextRightX - openW - 5;
			this.addRenderableWidget(Button.builder(
							Component.translatable("gui.catrealm-additions.wiki.open_browser"),
							btn -> ConfirmLinkScreen.confirmLinkNow(this, wikiUri, true)
					)
					.bounds(openX, btnY, openW, 20)
					.build());
			nextRightX = openX;
		}

		int indexW = 48;
		int indexX = nextRightX - indexW - 5;
		this.addRenderableWidget(Button.builder(
						Component.translatable("gui.catrealm-additions.wiki.open_index"),
						btn -> openWikiIndex()
				)
				.bounds(indexX, btnY, indexW, 20)
				.build());

		this.skillButtons.clear();
		this.variantButtons.clear();
		this.previewModeButton = null;
		this.overviewModeButton = null;
		if (entry.isMagicWeapon() && entry.weapon() != null) {
			if (entry.hasItemOverview()) {
				int modeW = 54;
				int modeGap = 4;
				int modeY = panelY + HEADER_HEIGHT + 5;
				int overviewX = panelX + panelW - PADDING - modeW;
				int previewX = overviewX - modeGap - modeW;
				this.previewModeButton = Button.builder(
								Component.translatable("gui.catrealm-additions.wiki.tab.skills"),
								btn -> setWeaponOverview(false)
						)
						.bounds(previewX, modeY, modeW, 16)
						.build();
				this.overviewModeButton = Button.builder(
								Component.translatable("gui.catrealm-additions.wiki.tab.overview"),
								btn -> setWeaponOverview(true)
						)
						.bounds(overviewX, modeY, modeW, 16)
						.build();
				this.previewModeButton.active = showWeaponOverview;
				this.overviewModeButton.active = !showWeaponOverview;
				this.addRenderableWidget(this.previewModeButton);
				this.addRenderableWidget(this.overviewModeButton);
			}

			List<WikiData.MagicSkill> skills = entry.weapon().skills();
			if (!showWeaponOverview && !skills.isEmpty()) {
				selectedSkillIndex = Math.clamp(selectedSkillIndex, 0, skills.size() - 1);
				int tabAreaW = panelW - PADDING * 2;
				int gap = 6;
				int tabW = (tabAreaW - gap * (skills.size() - 1)) / skills.size();
				int tabY = panelY + HEADER_HEIGHT + 24;
				for (int i = 0; i < skills.size(); i++) {
					final int idx = i;
					WikiData.MagicSkill sk = skills.get(i);
					Component label = Component.literal(stageLabel(sk.stage()) + " · " + sk.name());
					Button tabBtn = Button.builder(label, btn -> selectSkill(idx))
							.bounds(panelX + PADDING + i * (tabW + gap), tabY, tabW, 20)
							.build();
					tabBtn.active = (idx != selectedSkillIndex);
					this.addRenderableWidget(tabBtn);
					this.skillButtons.add(tabBtn);
				}
			}
		}

		if (!entry.isMagicWeapon()) {
			List<WikiData.KeyValue> variants = entry.imageVariants();
			if (variants.size() > 1) {
				selectedVariantIndex = Math.clamp(selectedVariantIndex, 0, variants.size() - 1);
				int modeY = panelY + HEADER_HEIGHT + 5;
				int modeGap = 4;
				int curRight = panelX + panelW - PADDING;
				Button[] created = new Button[variants.size()];
				for (int i = variants.size() - 1; i >= 0; i--) {
					final int idx = i;
					String label = variants.get(i).key();
					int btnW = Math.max(42, this.font.width(label) + 14);
					curRight -= btnW;
					Button vBtn = Button.builder(Component.literal(label), btn -> selectVariant(idx))
							.bounds(curRight, modeY, btnW, 16)
							.build();
					vBtn.active = (idx != selectedVariantIndex);
					created[i] = vBtn;
					curRight -= modeGap;
				}
				for (Button vBtn : created) {
					this.addRenderableWidget(vBtn);
					this.variantButtons.add(vBtn);
				}
			}

			int footerBtnW = 86;
			Component doneLabel = this.parent instanceof CatRealmWikiIndexScreen
					? Component.translatable("gui.catrealm-additions.wiki.back_index")
					: CommonComponents.GUI_DONE;
			this.addRenderableWidget(Button.builder(doneLabel, btn -> onClose())
					.bounds(panelX + (panelW - footerBtnW) / 2, panelY + panelH - 26, footerBtnW, 18)
					.build());
		}
	}

	private void selectVariant(int index) {
		List<WikiData.KeyValue> variants = entry.imageVariants();
		if (variants.size() <= 1) {
			return;
		}
		int clamped = Math.clamp(index, 0, variants.size() - 1);
		if (clamped == selectedVariantIndex) {
			return;
		}
		selectedVariantIndex = clamped;
		for (int i = 0; i < variantButtons.size(); i++) {
			variantButtons.get(i).active = (i != selectedVariantIndex);
		}
	}

	private @Nullable String activeImagePath() {
		List<WikiData.KeyValue> variants = entry.imageVariants();
		if (!variants.isEmpty()) {
			return variants.get(Math.clamp(selectedVariantIndex, 0, variants.size() - 1)).value();
		}
		return entry.image();
	}

	private void openWikiIndex() {
		closeMp4Player();
		if (this.parent instanceof CatRealmWikiIndexScreen) {
			this.minecraft.gui.setScreen(this.parent);
			return;
		}
		this.minecraft.gui.setScreen(new CatRealmWikiIndexScreen(
				this.parent,
				CatRealmWikiIndexScreen.defaultTabFor(entry),
				""
		));
	}

	private void setWeaponOverview(boolean overview) {
		if (!entry.hasItemOverview() || this.showWeaponOverview == overview) {
			return;
		}
		this.showWeaponOverview = overview;
		this.scrollOffset = 0;
		this.draggingSeekBar = false;
		if (overview && this.mp4Player != null) {
			this.mp4Player.setPlaying(false);
		}
		this.rebuildWidgets();
	}

	private void selectSkill(int index) {
		if (entry.weapon() == null || entry.weapon().skills().isEmpty()) {
			return;
		}
		int clamped = Math.clamp(index, 0, entry.weapon().skills().size() - 1);
		if (clamped == selectedSkillIndex) {
			return;
		}
		selectedSkillIndex = clamped;
		draggingSeekBar = false;
		for (int i = 0; i < skillButtons.size(); i++) {
			skillButtons.get(i).active = (i != selectedSkillIndex);
		}
	}

	private Mp4SkillPlayer getOrCreateMp4Player() {
		if (this.mp4Player == null) {
			Mp4SkillPlayer created = new Mp4SkillPlayer();
			created.setSlowMotion(this.preservedSlowMotion);
			this.mp4Player = created;
		}
		return this.mp4Player;
	}

	private void closeMp4Player() {
		this.draggingSeekBar = false;
		this.mp4ControlsActive = false;
		if (this.mp4Player != null) {
			this.preservedSlowMotion = this.mp4Player.isSlowMotion();
			this.mp4Player.close();
			this.mp4Player = null;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
		if (entry.image() != null || entry.hasRecipes()) {
			WikiDataManager.get().processPendingImageUploads();
		}
		double openProgress = computeOpenAnimProgress(System.currentTimeMillis() - openedAtMs, OPEN_ANIM_DURATION_MS);
		double eased = easeOutCubic(openProgress);
		boolean animating = openProgress < 1.0;

		guiGraphics.fill(0, 0, this.width, this.height, animating ? scaleAlpha(BACKDROP_COLOR, eased) : BACKDROP_COLOR);

		if (animating) {
			float scale = (float) (0.88 + 0.12 * eased);
			float offsetY = (float) (12.0 * (1.0 - eased));
			float cx = panelX + panelW * 0.5f;
			float cy = panelY + panelH * 0.5f;
			var pose = guiGraphics.pose();
			pose.pushMatrix();
			pose.translate(cx, cy + offsetY);
			pose.scale(scale, scale);
			pose.translate(-cx, -cy);
		}
		try {
			int borderColor = animating ? lerpColor(ACCENT_GOLD, BORDER_COLOR, eased) : BORDER_COLOR;
			guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG_COLOR);
			guiGraphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + HEADER_HEIGHT, HEADER_BG_COLOR);
			guiGraphics.fill(panelX + 1, panelY + HEADER_HEIGHT, panelX + panelW - 1, panelY + HEADER_HEIGHT + 1, BORDER_COLOR);
			drawBorder(guiGraphics, panelX, panelY, panelW, panelH, borderColor);

			renderHeader(guiGraphics);

			if (entry.isMagicWeapon() && entry.weapon() != null) {
				renderMagicWeaponBody(guiGraphics, entry.weapon());
			} else {
				renderItemDocBody(guiGraphics);
			}

			super.extractRenderState(guiGraphics);
		} finally {
			if (animating) {
				guiGraphics.pose().popMatrix();
			}
		}
	}

	private void renderHeader(GuiGraphicsExtractor guiGraphics) {
		int iconX = panelX + PADDING;
		int iconY = panelY + 11;
		WikiDataManager.LoadedImage headerImage = displayStack.isEmpty()
				? WikiDataManager.get().getOrRequestImage(activeImagePath(), entry.baseUrl())
				: null;
		if (!displayStack.isEmpty()) {
			guiGraphics.fakeItem(displayStack, iconX, iconY);
		} else if (headerImage != null) {
			guiGraphics.fill(iconX - 1, iconY - 1, iconX + 17, iconY + 17, 0xFF10131A);
			drawBorder(guiGraphics, iconX - 1, iconY - 1, 18, 18, BORDER_COLOR);
			blitFittedTexture(guiGraphics, headerImage.resources(), headerImage.width(), headerImage.height(), iconX - 1, iconY - 1, 18, 18);
		} else {
			int accent = entry.creature() != null
					? CatRealmWikiIndexScreen.creatureAccentColor(entry.creature().category())
					: ACCENT_GOLD;
			guiGraphics.fill(iconX, iconY, iconX + 16, iconY + 16, (accent & 0x00FFFFFF) | 0x2B000000);
			drawBorder(guiGraphics, iconX, iconY, 16, 16, accent);
			String glyph = entry.title().isEmpty() ? "?" : entry.title().substring(0, 1);
			guiGraphics.centeredText(this.font, Component.literal(glyph).withStyle(ChatFormatting.BOLD), iconX + 8, iconY + 4, accent);
		}
		int textX = iconX + 22;
		int rightLimit = entry.buildPageUri() != null ? panelX + panelW - 186 : panelX + panelW - 92;
		int maxHeaderW = Math.max(60, rightLimit - textX);
		int titleY = panelY + 8;

		WikiData.MagicWeapon weapon = entry.isMagicWeapon() ? entry.weapon() : null;
		WikiData.CreatureDoc creature = entry.creature();
		if (weapon != null) {
			int rarityColor = rarityColor(weapon.rarity());
			String rarityText = rarityLabel(weapon.rarity());
			int rarityW = this.font.width(rarityText) + 10;
			int maxTitleW = Math.max(40, maxHeaderW - rarityW - 6);
			Component titleComp = trimBoldToWidth(entry.title(), maxTitleW);
			guiGraphics.text(this.font, titleComp, textX, titleY, ACCENT_GOLD);

			int badgeX = textX + this.font.width(titleComp) + 6;
			guiGraphics.fill(badgeX, titleY - 2, badgeX + rarityW, titleY + 11, (rarityColor & 0x00FFFFFF) | 0x33000000);
			drawBorder(guiGraphics, badgeX, titleY - 2, rarityW, 13, rarityColor);
			guiGraphics.text(this.font, rarityText, badgeX + 5, titleY, rarityColor);
		} else if (creature != null && !creature.badge().isBlank()) {
			int badgeColor = CatRealmWikiIndexScreen.creatureAccentColor(creature.category());
			String badgeText = creature.badge();
			int badgeW = this.font.width(badgeText) + 10;
			int maxTitleW = Math.max(40, maxHeaderW - badgeW - 6);
			Component titleComp = trimBoldToWidth(entry.title(), maxTitleW);
			guiGraphics.text(this.font, titleComp, textX, titleY, ACCENT_GOLD);

			int badgeX = textX + this.font.width(titleComp) + 6;
			guiGraphics.fill(badgeX, titleY - 2, badgeX + badgeW, titleY + 11, (badgeColor & 0x00FFFFFF) | 0x33000000);
			drawBorder(guiGraphics, badgeX, titleY - 2, badgeW, 13, badgeColor);
			guiGraphics.text(this.font, badgeText, badgeX + 5, titleY, badgeColor);
		} else {
			Component titleComp = trimBoldToWidth(entry.title(), maxHeaderW);
			guiGraphics.text(this.font, titleComp, textX, titleY, ACCENT_GOLD);
		}

		String subtitle;
		if (weapon != null && !weapon.enName().isBlank()) {
			subtitle = weapon.enName() + " · " + entry.itemKey();
		} else if (creature != null) {
			subtitle = creature.categoryLabel() + " · " + creature.key();
		} else {
			subtitle = entry.itemKey();
		}
		guiGraphics.text(this.font, trimToWidth(subtitle, maxHeaderW), textX, panelY + 22, TEXT_MUTED);
	}

	private void renderElementPills(
			GuiGraphicsExtractor guiGraphics,
			List<String> elements,
			WikiData.WikiIndex index,
			int startX,
			int y
	) {
		int curX = startX;
		for (String elKey : elements) {
			WikiData.ElementMeta el = index.elements().get(elKey);
			String label = el != null ? el.name() : elKey;
			int rgb = el != null ? el.colorRgb() : 0xCCCCCC;
			int argb = 0xFF000000 | rgb;
			int pillW = this.font.width(label) + 10;
			guiGraphics.fill(curX, y - 2, curX + pillW, y + 11, (rgb & 0x00FFFFFF) | 0x2E000000);
			drawBorder(guiGraphics, curX, y - 2, pillW, 13, argb);
			guiGraphics.text(this.font, label, curX + 5, y, argb);
			curX += pillW + 5;
		}
	}

	private void renderMagicWeaponBody(GuiGraphicsExtractor guiGraphics, WikiData.MagicWeapon weapon) {
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		int metaY = panelY + HEADER_HEIGHT + 8;

		// Element pills (rarity badge lives in the header beside the title to avoid confusion with elements)
		renderElementPills(guiGraphics, weapon.elements(), index, panelX + PADDING, metaY);

		// Right-aligned skill count hint (only when mode switcher buttons are absent)
		if (!entry.hasItemOverview()) {
			Component countText = Component.translatable("gui.catrealm-additions.wiki.skill_count", weapon.skills().size());
			guiGraphics.text(
					this.font,
					countText,
					panelX + panelW - PADDING - this.font.width(countText),
					metaY,
					TEXT_MUTED
			);
		}

		if (showWeaponOverview && entry.hasItemOverview()) {
			mp4ControlsActive = false;
			renderItemDocBody(guiGraphics, panelY + HEADER_HEIGHT + 26, panelH - HEADER_HEIGHT - 46);
			return;
		}

		List<WikiData.MagicSkill> skills = weapon.skills();
		if (skills.isEmpty()) {
			mp4ControlsActive = false;
			return;
		}
		WikiData.MagicSkill skill = skills.get(Math.clamp(selectedSkillIndex, 0, skills.size() - 1));

		int contentTop = panelY + HEADER_HEIGHT + 50;
		int contentBottom = panelY + panelH - 22;
		int contentH = Math.max(80, contentBottom - contentTop);
		int contentW = panelW - PADDING * 2;

		boolean hasMp4 = CatRealmConfig.get().wiki.playSkillPreview
				&& skill.hasBaselineMp4()
				&& !WikiDataManager.get().isSkillMp4Failed(skill.key())
				&& (mp4Player == null || !mp4Player.isFailedFor(skill.key()));
		boolean showDirectionHint = hasMp4 && contentH >= 145;
		int reservedControlsH = hasMp4 ? (showDirectionHint ? 33 : 23) : 0;

		// Split layout: left large 16:9 MP4 preview (+ controls), right skill details
		int maxPreviewW = Math.min(284, Math.max(176, (int) (contentW * 0.58)));
		int maxVideoH = Math.max(54, contentH - reservedControlsH);
		int previewH = Math.min(maxVideoH, Math.round(maxPreviewW * 9f / 16f));
		int previewW = Math.min(maxPreviewW, Math.round(previewH * 16f / 9f));
		int previewX = panelX + PADDING;
		int previewY = contentTop;

		renderSkillPreviewBox(guiGraphics, skill, previewX, previewY, previewW, previewH, showDirectionHint);

		int infoX = previewX + previewW + 10;
		int infoW = Math.max(96, panelX + panelW - PADDING - infoX);
		int infoH = Math.min(contentH, previewH + (mp4ControlsActive ? reservedControlsH : 0));
		renderSkillDetails(guiGraphics, skill, index, infoX, contentTop, infoW, infoH);

		// Bottom tip
		Component tip = Component.translatable("gui.catrealm-additions.wiki.magic_footer_tip");
		guiGraphics.text(this.font, trimToWidth(tip.getString(), contentW), panelX + PADDING, panelY + panelH - 14, TEXT_MUTED);
	}

	private void renderSkillPreviewBox(
			GuiGraphicsExtractor guiGraphics,
			WikiData.MagicSkill skill,
			int x,
			int y,
			int w,
			int h,
			boolean showDirectionHint
	) {
		mp4ControlsActive = false;
		videoBoxX = x;
		videoBoxY = y;
		videoBoxW = w;
		videoBoxH = h;

		guiGraphics.fill(x, y, x + w, y + h, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, x, y, w, h, BORDER_COLOR);

		if (!CatRealmConfig.get().wiki.playSkillPreview) {
			guiGraphics.centeredText(
					this.font,
					Component.translatable("gui.catrealm-additions.wiki.preview_disabled"),
					x + w / 2,
					y + h / 2 - 4,
					TEXT_MUTED
			);
			return;
		}

		WikiDataManager manager = WikiDataManager.get();
		if (!skill.hasBaselineMp4() || manager.isSkillMp4Failed(skill.key())) {
			renderCenteredPreviewStatus(guiGraphics, Component.translatable("gui.catrealm-additions.wiki.preview_unavailable"), x, y, w, h);
			return;
		}

		Path cachedMp4 = manager.getOrRequestSkillMp4(skill, entry.baseUrl());
		if (cachedMp4 == null) {
			Component status = manager.isSkillMp4Failed(skill.key())
					? Component.translatable("gui.catrealm-additions.wiki.preview_unavailable")
					: loadingMessageForSkill(skill);
			renderCenteredPreviewStatus(guiGraphics, status, x, y, w, h);
			return;
		}

		Mp4SkillPlayer player = getOrCreateMp4Player();
		player.bind(skill, cachedMp4);
		player.renderUpdate();

		if (player.isFailedFor(skill.key())) {
			renderCenteredPreviewStatus(guiGraphics, Component.translatable("gui.catrealm-additions.wiki.preview_unavailable"), x, y, w, h);
			return;
		}

		if (player.isReady() && player.textureResources() != null) {
			blitFittedTexture(guiGraphics, player.textureResources(), player.videoWidth(), player.videoHeight(), x, y, w, h);
			if (!player.isPlaying()) {
				drawPausedBadge(guiGraphics, x, y, w, h);
			}
			renderMp4Controls(guiGraphics, player, x, y + h + 2, w, showDirectionHint);
			return;
		}
		renderCenteredPreviewStatus(guiGraphics, loadingMessageForSkill(skill), x, y, w, h);
	}

	static void blitFittedTexture(
			GuiGraphicsExtractor guiGraphics,
			net.minecraft.client.renderer.texture.TextureResources resources,
			int srcW,
			int srcH,
			int x,
			int y,
			int w,
			int h
	) {
		int pad = 2;
		int boxW = w - pad * 2;
		int boxH = h - pad * 2;
		double scale = Math.min((double) boxW / Math.max(1, srcW), (double) boxH / Math.max(1, srcH));
		int drawW = Math.max(1, (int) Math.round(srcW * scale));
		int drawH = Math.max(1, (int) Math.round(srcH * scale));
		int drawX = x + (w - drawW) / 2;
		int drawY = y + (h - drawH) / 2;
		guiGraphics.blit(
				resources.textureView(),
				resources.sampler(),
				drawX,
				drawY,
				drawX + drawW,
				drawY + drawH,
				0f,
				1f,
				0f,
				1f
		);
	}

	private void drawPausedBadge(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h) {
		int badgeW = 24;
		int badgeH = 18;
		int bx = x + (w - badgeW) / 2;
		int by = y + (h - badgeH) / 2;
		guiGraphics.fill(bx, by, bx + badgeW, by + badgeH, 0xAA0D1016);
		drawBorder(guiGraphics, bx, by, badgeW, badgeH, BORDER_COLOR);
		guiGraphics.centeredText(this.font, "▶", bx + badgeW / 2 + 1, by + 5, TEXT_PRIMARY);
	}

	private void renderMp4Controls(
			GuiGraphicsExtractor guiGraphics,
			Mp4SkillPlayer player,
			int x,
			int topY,
			int w,
			boolean showDirectionHint
	) {
		mp4ControlsActive = true;

		// Seek / progress bar (7px clickable hitbox, 3px visible track)
		seekBarX = x;
		seekBarY = topY;
		seekBarW = w;
		seekBarH = 7;

		int trackY = topY + 2;
		int trackH = 3;
		guiGraphics.fill(seekBarX, trackY, seekBarX + seekBarW, trackY + trackH, SEEK_TRACK_COLOR);
		int filledW = Math.clamp(Math.round(seekBarW * player.progress()), 0, seekBarW);
		if (filledW > 0) {
			guiGraphics.fill(seekBarX, trackY, seekBarX + filledW, trackY + trackH, ACCENT_GOLD);
		}
		int knobX = Math.clamp(seekBarX + filledW - 2, seekBarX, seekBarX + seekBarW - 4);
		guiGraphics.fill(knobX, trackY - 1, knobX + 4, trackY + trackH + 1, draggingSeekBar ? 0xFFFFFFFF : TEXT_PRIMARY);

		// Compact control row (13px tall)
		int rowY = topY + 8;
		int btnH = 13;
		int curX = x;

		playBtnX = curX;
		playBtnY = rowY;
		playBtnW = 16;
		playBtnH = btnH;
		drawCompactControlButton(guiGraphics, playBtnX, playBtnY, playBtnW, playBtnH, player.isPlaying() ? "⏸" : "▶", false);
		curX += playBtnW + 3;

		replayBtnX = curX;
		replayBtnY = rowY;
		replayBtnW = 16;
		replayBtnH = btnH;
		drawCompactControlButton(guiGraphics, replayBtnX, replayBtnY, replayBtnW, replayBtnH, "↺", false);
		curX += replayBtnW + 3;

		boolean slow = player.isSlowMotion();
		String speedText = slow ? "0.35x" : "1.0x";
		speedBtnX = curX;
		speedBtnY = rowY;
		speedBtnW = Math.max(30, this.font.width(speedText) + 8);
		speedBtnH = btnH;
		drawCompactControlButton(guiGraphics, speedBtnX, speedBtnY, speedBtnW, speedBtnH, speedText, slow);

		// Right-aligned playback timer (e.g. 0.8s / 2.4s)
		String timeLabel = formatPlaybackTime(player.currentTimeSec(), player.durationSec());
		int timeW = this.font.width(timeLabel);
		int timeX = x + w - timeW;
		if (timeX > speedBtnX + speedBtnW + 4) {
			guiGraphics.text(this.font, timeLabel, timeX, rowY + 3, TEXT_MUTED);
		}

		if (showDirectionHint) {
			Component hint = Component.translatable("gui.catrealm-additions.wiki.preview_direction_hint");
			guiGraphics.text(this.font, trimToWidth(hint.getString(), w), x, rowY + btnH + 2, TEXT_MUTED);
		}
	}

	private void drawCompactControlButton(
			GuiGraphicsExtractor guiGraphics,
			int bx,
			int by,
			int bw,
			int bh,
			String label,
			boolean highlighted
	) {
		guiGraphics.fill(bx, by, bx + bw, by + bh, highlighted ? 0x44F5B041 : CONTROL_BTN_BG);
		drawBorder(guiGraphics, bx, by, bw, bh, highlighted ? ACCENT_GOLD : BORDER_COLOR);
		guiGraphics.centeredText(this.font, label, bx + bw / 2, by + 2, highlighted ? ACCENT_GOLD : TEXT_PRIMARY);
	}

	private void renderCenteredPreviewStatus(
			GuiGraphicsExtractor guiGraphics,
			Component status,
			int x,
			int y,
			int w,
			int h
	) {
		List<FormattedCharSequence> wrapped = this.font.split(status, Math.max(60, w - 16));
		int startY = y + Math.max(6, (h - wrapped.size() * 11) / 2);
		for (int i = 0; i < wrapped.size(); i++) {
			guiGraphics.centeredText(this.font, wrapped.get(i), x + w / 2, startY + i * 11, TEXT_MUTED);
		}
	}

	private static Component loadingMessageForSkill(WikiData.MagicSkill skill) {
		if (skill.previewMeta() != null && skill.previewMeta().bytes() > 0) {
			int kb = Math.max(1, (int) Math.round(skill.previewMeta().bytes() / 1024.0));
			return Component.translatable("gui.catrealm-additions.wiki.preview_loading_size", kb);
		}
		return Component.translatable("gui.catrealm-additions.wiki.preview_loading");
	}

	static String formatPlaybackTime(double currentSec, double durationSec) {
		double clampedDur = Math.max(0.0, durationSec);
		double clampedCur = Math.clamp(currentSec, 0.0, clampedDur);
		return String.format(Locale.ROOT, "%.1fs / %.1fs", clampedCur, clampedDur);
	}

	private void renderSkillDetails(
			GuiGraphicsExtractor guiGraphics,
			WikiData.MagicSkill skill,
			WikiData.WikiIndex index,
			int x,
			int y,
			int w,
			int h
	) {
		guiGraphics.fill(x, y, x + w, y + h, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, x, y, w, h, BORDER_COLOR);

		int innerX = x + 8;
		int innerW = Math.max(40, w - 16);
		int curY = y + 8;

		guiGraphics.text(
				this.font,
				Component.literal(skill.name()).withStyle(ChatFormatting.BOLD),
				innerX,
				curY,
				TEXT_PRIMARY
		);
		curY += 12;

		String stageAndCd = stageLabel(skill.stage()) + " · "
				+ Component.translatable("gui.catrealm-additions.wiki.cooldown", CD_FORMAT.format(skill.cooldown())).getString();
		guiGraphics.text(this.font, trimToWidth(stageAndCd, innerW), innerX, curY, TEXT_MUTED);
		curY += 13;

		// Mana cost pills
		if (!skill.costs().isEmpty()) {
			int costX = innerX;
			for (Map.Entry<String, Integer> costEntry : skill.costs().entrySet()) {
				WikiData.ElementMeta el = index.elements().get(costEntry.getKey());
				String label = (el != null ? el.name() : costEntry.getKey()) + " " + costEntry.getValue();
				int rgb = el != null ? el.colorRgb() : 0xCCCCCC;
				int argb = 0xFF000000 | rgb;
				int pillW = this.font.width(label) + 8;
				if (costX + pillW > x + w - 6 && costX > innerX) {
					costX = innerX;
					curY += 15;
				}
				guiGraphics.fill(costX, curY - 1, costX + pillW, curY + 11, (rgb & 0x00FFFFFF) | 0x2E000000);
				drawBorder(guiGraphics, costX, curY - 1, pillW, 12, argb);
				guiGraphics.text(this.font, label, costX + 4, curY + 1, argb);
				costX += pillW + 4;
			}
			curY += 18;
		}

		// Divider
		guiGraphics.fill(innerX, curY - 2, x + w - 8, curY - 1, BORDER_COLOR);
		curY += 4;

		// Description
		List<String> descLines = wrapText(skill.description(), innerW);
		for (String line : descLines) {
			if (curY + 10 > y + h - 6) {
				break;
			}
			guiGraphics.text(this.font, line, innerX, curY, TEXT_SECONDARY);
			curY += 11;
		}
	}

	private void renderItemDocBody(GuiGraphicsExtractor guiGraphics) {
		List<String> elements = entry.elements();
		boolean hasVariantBar = entry.imageVariants().size() > 1;
		if (!elements.isEmpty()) {
			WikiData.WikiIndex index = WikiDataManager.get().getIndex();
			renderElementPills(guiGraphics, elements, index, panelX + PADDING, panelY + HEADER_HEIGHT + 8);
			renderItemDocBody(guiGraphics, panelY + HEADER_HEIGHT + 26, panelH - HEADER_HEIGHT - 68);
			return;
		}
		if (hasVariantBar) {
			String activeLabel = entry.imageVariants().get(Math.clamp(selectedVariantIndex, 0, entry.imageVariants().size() - 1)).key();
			guiGraphics.text(
					this.font,
					Component.translatable("gui.catrealm-additions.wiki.variant_current", activeLabel),
					panelX + PADDING,
					panelY + HEADER_HEIGHT + 9,
					TEXT_MUTED
			);
			renderItemDocBody(guiGraphics, panelY + HEADER_HEIGHT + 26, panelH - HEADER_HEIGHT - 68);
			return;
		}
		renderItemDocBody(guiGraphics, panelY + HEADER_HEIGHT + 8, panelH - HEADER_HEIGHT - 50);
	}

	private void renderItemDocBody(GuiGraphicsExtractor guiGraphics, int viewY, int viewH) {
		int viewX = panelX + PADDING;
		int viewW = panelW - PADDING * 2;
		int innerW = viewW - 18;

		guiGraphics.fill(viewX, viewY, viewX + viewW, viewY + viewH, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, viewX, viewY, viewW, viewH, BORDER_COLOR);

		record RenderedLine(FormattedCharSequence text, int color, int xOffset, int yOffset) {
		}
		record DividerLine(int yOffset) {
		}
		record RenderedRecipe(WikiData.CraftingRecipe recipe, int yOffset, int boxWidth, int boxHeight) {
		}

		List<RenderedLine> renderedLines = new ArrayList<>();
		List<LaidOutTable> renderedTables = new ArrayList<>();
		List<RenderedRecipe> renderedRecipes = new ArrayList<>();
		List<DividerLine> dividers = new ArrayList<>();
		int cursorY = 8;

		// 1. Overview row (for creatures: optional framed 2D portrait + intro + infobox; avoids clipped 3D boss models)
		String what = entry.itemWhat();
		List<WikiData.KeyValue> infobox = entry.itemInfobox();
		String activePortraitPath = activeImagePath();
		WikiDataManager.LoadedImage portrait = entry.creature() != null
				? WikiDataManager.get().getOrRequestImage(activePortraitPath, entry.baseUrl())
				: null;
		boolean hasCreatureImageSlot = entry.creature() != null && activePortraitPath != null && innerW >= 260;
		int portraitSize = hasCreatureImageSlot ? 72 : 0;
		int portraitXOffset = 0;
		int portraitYOffset = cursorY;
		int textStartX = hasCreatureImageSlot ? portraitSize + 10 : 0;
		int overviewW = innerW - textStartX;
		boolean sideBySide = !what.isBlank() && !infobox.isEmpty() && overviewW >= 260;
		if (sideBySide) {
			int gap = 10;
			int leftW = (int) Math.round(overviewW * 0.48);
			int rightW = overviewW - leftW - gap;

			int leftY = cursorY + 2;
			for (String line : wrapText(what, leftW)) {
				renderedLines.add(new RenderedLine(Component.literal(line).getVisualOrderText(), TEXT_PRIMARY, textStartX, leftY));
				leftY += 11;
			}

			List<List<String>> rows = new ArrayList<>(infobox.size());
			for (WikiData.KeyValue kv : infobox) {
				rows.add(List.of(kv.key(), kv.value()));
			}
			List<String> infoHeaders = List.of(
					Component.translatable("gui.catrealm-additions.wiki.table.item_col").getString(),
					Component.translatable("gui.catrealm-additions.wiki.table.value_col").getString()
			);
			LaidOutTable infoTable = layoutTable(infoHeaders, rows, rightW, textStartX + leftW + gap, cursorY);
			renderedTables.add(infoTable);

			cursorY = Math.max(Math.max(leftY, cursorY + infoTable.totalHeight()), cursorY + portraitSize) + 6;
		} else {
			int textY = cursorY;
			if (!what.isBlank()) {
				for (String line : wrapText(what, overviewW)) {
					renderedLines.add(new RenderedLine(Component.literal(line).getVisualOrderText(), TEXT_PRIMARY, textStartX, textY));
					textY += 11;
				}
				textY += 6;
			}
			cursorY = Math.max(textY, cursorY + portraitSize + (hasCreatureImageSlot ? 6 : 0));
			if (!infobox.isEmpty()) {
				List<List<String>> rows = new ArrayList<>(infobox.size());
				for (WikiData.KeyValue kv : infobox) {
					rows.add(List.of(kv.key(), kv.value()));
				}
				List<String> infoHeaders = List.of(
						Component.translatable("gui.catrealm-additions.wiki.table.item_col").getString(),
						Component.translatable("gui.catrealm-additions.wiki.table.value_col").getString()
				);
				LaidOutTable infoTable = layoutTable(infoHeaders, rows, innerW, 0, cursorY);
				renderedTables.add(infoTable);
				cursorY += infoTable.totalHeight() + 6;
			}
		}

		// 2. How to obtain (獲取方式)
		List<String> obtain = entry.itemObtainLines();
		WikiData.Table obtainTable = entry.itemObtainTable();
		WikiData.CraftingRecipe obtainRecipe = entry.itemObtainRecipe();
		if ((!obtain.isEmpty() || obtainTable != null || obtainRecipe != null) && cursorY > 10) {
			dividers.add(new DividerLine(cursorY));
			cursorY += 7;
		}
		if (!obtain.isEmpty() || obtainTable != null || obtainRecipe != null) {
			String obtainTitleKey = entry.isCreature()
					? "gui.catrealm-additions.wiki.creature.obtain"
					: "gui.catrealm-additions.wiki.field.obtain";
			renderedLines.add(new RenderedLine(
					Component.translatable(obtainTitleKey).withStyle(ChatFormatting.BOLD).getVisualOrderText(),
					ACCENT_GOLD,
					0,
					cursorY
			));
			cursorY += 13;
			for (String line : obtain) {
				boolean bulleted = obtain.size() > 1;
				int textX = bulleted ? 8 : 0;
				int wrapW = innerW - textX;
				if (bulleted) {
					renderedLines.add(new RenderedLine(Component.literal("•").getVisualOrderText(), TEXT_MUTED, 0, cursorY));
				}
				for (String wrapped : wrapText(line, wrapW)) {
					renderedLines.add(new RenderedLine(Component.literal(wrapped).getVisualOrderText(), TEXT_SECONDARY, textX, cursorY));
					cursorY += 11;
				}
				cursorY += 2;
			}
			if (obtainRecipe != null) {
				cursorY += 2;
				int recipeH = 70;
				renderedRecipes.add(new RenderedRecipe(obtainRecipe, cursorY, innerW, recipeH));
				cursorY += recipeH + 6;
			}
			if (obtainTable != null) {
				cursorY += 2;
				LaidOutTable laid = layoutTable(obtainTable.headers(), obtainTable.rows(), innerW, 0, cursorY);
				renderedTables.add(laid);
				cursorY += laid.totalHeight() + 4;
			}
			cursorY += 4;
		}

		// 3. How to use (使用方法)
		List<String> usage = entry.itemUsageLines();
		WikiData.Table usageTable = entry.itemUsageTable();
		WikiData.CraftingRecipe usageRecipe = entry.itemUsageRecipe();
		if (!usage.isEmpty() || usageTable != null || usageRecipe != null) {
			String usageTitleKey = entry.isCreature()
					? "gui.catrealm-additions.wiki.creature.usage"
					: "gui.catrealm-additions.wiki.field.usage";
			renderedLines.add(new RenderedLine(
					Component.translatable(usageTitleKey).withStyle(ChatFormatting.BOLD).getVisualOrderText(),
					ACCENT_GOLD,
					0,
					cursorY
			));
			cursorY += 13;
			for (String line : usage) {
				boolean bulleted = usage.size() > 1;
				int textX = bulleted ? 8 : 0;
				int wrapW = innerW - textX;
				if (bulleted) {
					renderedLines.add(new RenderedLine(Component.literal("•").getVisualOrderText(), TEXT_MUTED, 0, cursorY));
				}
				for (String wrapped : wrapText(line, wrapW)) {
					renderedLines.add(new RenderedLine(Component.literal(wrapped).getVisualOrderText(), TEXT_SECONDARY, textX, cursorY));
					cursorY += 11;
				}
				cursorY += 2;
			}
			if (usageRecipe != null) {
				cursorY += 2;
				int recipeH = 70;
				renderedRecipes.add(new RenderedRecipe(usageRecipe, cursorY, innerW, recipeH));
				cursorY += recipeH + 6;
			}
			if (usageTable != null) {
				cursorY += 2;
				LaidOutTable laid = layoutTable(usageTable.headers(), usageTable.rows(), innerW, 0, cursorY);
				renderedTables.add(laid);
				cursorY += laid.totalHeight() + 4;
			}
			cursorY += 4;
		}

		int totalContentH = cursorY + 6;
		this.maxScroll = Math.max(0, totalContentH - viewH);
		this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll);

		int contentX = viewX + 8;
		int mouseX = guiGraphics.mouseX();
		int mouseY = guiGraphics.mouseY();
		boolean pointerInView = isInside(mouseX, mouseY, viewX + 1, viewY + 1, viewW - 2, viewH - 2);
		WikiData.RecipeSlot hoveredRecipeSlot = null;

		guiGraphics.enableScissor(viewX + 1, viewY + 1, viewX + viewW - 1, viewY + viewH - 1);
		try {
			if (hasCreatureImageSlot) {
				int px = contentX + portraitXOffset;
				int py = viewY + portraitYOffset - scrollOffset;
				if (py + portraitSize >= viewY && py <= viewY + viewH) {
					guiGraphics.fill(px, py, px + portraitSize, py + portraitSize, 0xFF10131A);
					drawBorder(guiGraphics, px, py, portraitSize, portraitSize, BORDER_COLOR);
					if (portrait != null) {
						blitFittedTexture(guiGraphics, portrait.resources(), portrait.width(), portrait.height(), px, py, portraitSize, portraitSize);
					} else {
						int accent = entry.creature() != null
								? CatRealmWikiIndexScreen.creatureAccentColor(entry.creature().category())
								: ACCENT_GOLD;
						String glyph = entry.title().isEmpty() ? "?" : entry.title().substring(0, 1);
						guiGraphics.centeredText(this.font, Component.literal(glyph).withStyle(ChatFormatting.BOLD), px + portraitSize / 2, py + portraitSize / 2 - 4, accent);
					}
				}
			}

			for (DividerLine divider : dividers) {
				int drawY = viewY + divider.yOffset() - scrollOffset;
				if (drawY >= viewY && drawY <= viewY + viewH) {
					guiGraphics.fill(contentX, drawY, contentX + innerW, drawY + 1, BORDER_COLOR);
				}
			}

			for (RenderedLine line : renderedLines) {
				int drawY = viewY + line.yOffset() - scrollOffset;
				if (drawY + 10 < viewY || drawY > viewY + viewH) {
					continue;
				}
				guiGraphics.text(this.font, line.text(), contentX + line.xOffset(), drawY, line.color());
			}

			for (LaidOutTable table : renderedTables) {
				int tableTop = viewY + table.yOffset() - scrollOffset;
				int tableBottom = tableTop + table.totalHeight();
				if (tableBottom < viewY || tableTop > viewY + viewH) {
					continue;
				}
				int tableLeft = contentX + table.xOffset();
				int tableW = 0;
				for (int cw : table.colWidths()) {
					tableW += cw;
				}

				int rowY = tableTop;
				for (int r = 0; r < table.rows().size(); r++) {
					LaidOutRow row = table.rows().get(r);
					int bg = row.header() ? 0xFF232B3A : ((r % 2 == 0) ? 0x551F2633 : 0x33161B24);
					guiGraphics.fill(tableLeft, rowY, tableLeft + tableW, rowY + row.height(), bg);
					if (r > 0) {
						guiGraphics.fill(tableLeft, rowY, tableLeft + tableW, rowY + 1, 0xFF2E3748);
					}

					int colX = tableLeft;
					for (int c = 0; c < table.colWidths().length; c++) {
						int cw = table.colWidths()[c];
						if (c > 0) {
							guiGraphics.fill(colX, rowY, colX + 1, rowY + row.height(), 0xFF2E3748);
						}
						List<FormattedCharSequence> cellLines = c < row.cells().size() ? row.cells().get(c) : List.of();
						int cellColor = row.header() ? ACCENT_GOLD : (c == 0 ? TEXT_PRIMARY : TEXT_SECONDARY);
						int textY = rowY + 3;
						for (FormattedCharSequence seq : cellLines) {
							guiGraphics.text(this.font, seq, colX + 4, textY, cellColor);
							textY += 10;
						}
						colX += cw;
					}
					rowY += row.height();
				}
				drawBorder(guiGraphics, tableLeft, tableTop, tableW, table.totalHeight(), BORDER_COLOR);
			}

			for (RenderedRecipe item : renderedRecipes) {
				int boxTop = viewY + item.yOffset() - scrollOffset;
				int boxBottom = boxTop + item.boxHeight();
				if (boxBottom < viewY || boxTop > viewY + viewH) {
					continue;
				}
				WikiData.RecipeSlot hit = renderCraftingRecipeBox(
						guiGraphics,
						item.recipe(),
						contentX,
						boxTop,
						item.boxWidth(),
						item.boxHeight(),
						pointerInView ? mouseX : -1,
						pointerInView ? mouseY : -1
				);
				if (hit != null) {
					hoveredRecipeSlot = hit;
				}
			}
		} finally {
			guiGraphics.disableScissor();
		}

		if (hoveredRecipeSlot != null) {
			guiGraphics.setComponentTooltipForNextFrame(
					this.font,
					List.of(Component.literal(hoveredRecipeSlot.displayLabel()).withStyle(ChatFormatting.GOLD)),
					mouseX,
					mouseY
			);
		}

		if (maxScroll > 0) {
			docScrollTrackX = viewX + viewW - 7;
			docScrollTrackY = viewY + 3;
			docScrollTrackH = Math.max(1, viewH - 6);
			docScrollThumbH = Math.max(18, (int) ((long) docScrollTrackH * viewH / Math.max(1, totalContentH)));
			int travel = Math.max(1, docScrollTrackH - docScrollThumbH);
			docScrollThumbY = docScrollTrackY + (int) ((long) travel * scrollOffset / maxScroll);
			boolean overTrack = draggingDocScrollbar
					|| isInside(guiGraphics.mouseX(), guiGraphics.mouseY(), docScrollTrackX - 3, docScrollTrackY, 10, docScrollTrackH);
			guiGraphics.fill(docScrollTrackX, docScrollTrackY, docScrollTrackX + 4, docScrollTrackY + docScrollTrackH, SCROLLBAR_TRACK);
			int thumbColor = draggingDocScrollbar ? ACCENT_GOLD : (overTrack ? 0xDDCCD7EA : SCROLLBAR_THUMB);
			guiGraphics.fill(docScrollTrackX, docScrollThumbY, docScrollTrackX + 4, docScrollThumbY + docScrollThumbH, thumbColor);
		} else {
			docScrollTrackH = 0;
		}

		Component tip = Component.translatable("gui.catrealm-additions.wiki.item_footer_tip");
		guiGraphics.text(this.font, trimToWidth(tip.getString(), viewW), viewX, viewY + viewH + 4, TEXT_MUTED);
	}

	private WikiData.@Nullable RecipeSlot renderCraftingRecipeBox(
			GuiGraphicsExtractor guiGraphics,
			WikiData.CraftingRecipe recipe,
			int x,
			int y,
			int w,
			int h,
			int mouseX,
			int mouseY
	) {
		guiGraphics.fill(x, y, x + w, y + h, 0xCC12161E);
		drawBorder(guiGraphics, x, y, w, h, BORDER_COLOR);

		int slotSize = 18;
		int slotGap = 2;
		int gridSize = slotSize * 3 + slotGap * 2;
		int gridX = x + 7;
		int gridY = y + (h - gridSize) / 2;

		WikiData.RecipeSlot hoveredSlot = null;
		for (int i = 0; i < WikiData.CraftingRecipe.GRID_SIZE; i++) {
			int col = i % 3;
			int row = i / 3;
			int sx = gridX + col * (slotSize + slotGap);
			int sy = gridY + row * (slotSize + slotGap);
			WikiData.RecipeSlot slot = i < recipe.slots().size() ? recipe.slots().get(i) : null;
			boolean hovered = slot != null && isInside(mouseX, mouseY, sx, sy, slotSize, slotSize);
			if (hovered) {
				hoveredSlot = slot;
			}
			renderRecipeSlotCell(guiGraphics, slot, sx, sy, slotSize, false, hovered);
		}

		int arrowX = gridX + gridSize + 8;
		int arrowCenterY = y + h / 2;
		guiGraphics.centeredText(this.font, "→", arrowX + 6, arrowCenterY - 4, TEXT_MUTED);

		int outSize = 22;
		int outX = arrowX + 18;
		int outY = y + (h - outSize) / 2;
		boolean outHovered = isInside(mouseX, mouseY, outX, outY, outSize, outSize);
		if (outHovered) {
			hoveredSlot = recipe.output();
		}
		renderRecipeSlotCell(guiGraphics, recipe.output(), outX, outY, outSize, true, outHovered);

		int infoX = outX + outSize + 10;
		int infoW = x + w - infoX - 7;
		if (infoW >= 72) {
			int curY = y + 8;
			String title = Component.translatable(
					recipe.shapeless()
							? "gui.catrealm-additions.wiki.recipe.shapeless"
							: "gui.catrealm-additions.wiki.recipe.shaped"
			).getString();
			guiGraphics.text(this.font, trimToWidth(title, infoW), infoX, curY, ACCENT_GOLD);
			curY += 12;

			String outText = Component.translatable(
					"gui.catrealm-additions.wiki.recipe.output",
					recipe.output().displayLabel()
			).getString();
			guiGraphics.text(this.font, trimToWidth(outText, infoW), infoX, curY, TEXT_PRIMARY);
			curY += 12;

			String summary = summarizeRecipeIngredients(recipe);
			for (String line : wrapText(summary, infoW)) {
				if (curY + 10 > y + h - 5) {
					break;
				}
				guiGraphics.text(this.font, line, infoX, curY, TEXT_MUTED);
				curY += 10;
			}
		}

		return hoveredSlot;
	}

	private void renderRecipeSlotCell(
			GuiGraphicsExtractor guiGraphics,
			WikiData.@Nullable RecipeSlot slot,
			int x,
			int y,
			int size,
			boolean output,
			boolean hovered
	) {
		int bg = slot == null ? 0xFF0E1117 : (hovered ? 0xFF283244 : 0xFF171D28);
		int border = hovered ? ACCENT_GOLD : (output ? 0xAAF5B041 : BORDER_COLOR);
		guiGraphics.fill(x, y, x + size, y + size, bg);
		drawBorder(guiGraphics, x, y, size, size, border);
		if (slot == null) {
			return;
		}

		int pad = output ? 3 : 2;
		int iconBox = size - pad * 2;
		WikiDataManager.LoadedImage img = slot.icon() != null
				? WikiDataManager.get().getOrRequestImage(slot.icon(), entry.baseUrl())
				: null;
		if (img != null) {
			blitFittedTexture(guiGraphics, img.resources(), img.width(), img.height(), x + pad, y + pad, iconBox, iconBox);
		} else {
			String glyph = slot.name().substring(0, 1);
			guiGraphics.centeredText(
					this.font,
					Component.literal(glyph).withStyle(ChatFormatting.BOLD),
					x + size / 2,
					y + (size - 8) / 2,
					output ? ACCENT_GOLD : TEXT_SECONDARY
			);
		}

		if (slot.count() > 1) {
			String countStr = Integer.toString(slot.count());
			int cw = this.font.width(countStr);
			guiGraphics.text(this.font, countStr, x + size - cw - 1, y + size - 9, TEXT_PRIMARY);
		}
	}

	static String summarizeRecipeIngredients(WikiData.CraftingRecipe recipe) {
		Map<String, Integer> counts = new java.util.LinkedHashMap<>();
		for (WikiData.RecipeSlot slot : recipe.slots()) {
			if (slot != null) {
				counts.merge(slot.name(), Math.max(1, slot.count()), Integer::sum);
			}
		}
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Integer> e : counts.entrySet()) {
			if (!sb.isEmpty()) {
				sb.append(" · ");
			}
			sb.append(e.getKey()).append(" × ").append(e.getValue());
		}
		return sb.toString();
	}

	private record LaidOutRow(List<List<FormattedCharSequence>> cells, int height, boolean header) {
	}

	private record LaidOutTable(int[] colWidths, List<LaidOutRow> rows, int xOffset, int yOffset, int totalHeight) {
	}

	private LaidOutTable layoutTable(List<String> headers, List<List<String>> rows, int totalW, int xOffset, int yOffset) {
		int[] colWidths = computeColumnWidths(this.font, headers, rows, totalW);
		List<LaidOutRow> laidRows = new ArrayList<>(rows.size() + (headers.isEmpty() ? 0 : 1));
		int totalH = 0;

		if (!headers.isEmpty()) {
			LaidOutRow headerRow = layoutSingleRow(headers, colWidths, true);
			laidRows.add(headerRow);
			totalH += headerRow.height();
		}
		for (List<String> row : rows) {
			LaidOutRow dataRow = layoutSingleRow(row, colWidths, false);
			laidRows.add(dataRow);
			totalH += dataRow.height();
		}
		return new LaidOutTable(colWidths, List.copyOf(laidRows), xOffset, yOffset, totalH);
	}

	private LaidOutRow layoutSingleRow(List<String> rawCells, int[] colWidths, boolean header) {
		List<List<FormattedCharSequence>> wrappedCells = new ArrayList<>(colWidths.length);
		int maxLines = 1;
		for (int c = 0; c < colWidths.length; c++) {
			String text = c < rawCells.size() ? rawCells.get(c) : "";
			int cellTextW = Math.max(16, colWidths[c] - 8);
			List<String> rawLines = text.isEmpty() ? List.of() : wrapText(text, cellTextW);
			List<FormattedCharSequence> lines = new ArrayList<>(rawLines.size());
			for (String rawLine : rawLines) {
				Component comp = header
						? Component.literal(rawLine).withStyle(ChatFormatting.BOLD)
						: Component.literal(rawLine);
				lines.add(comp.getVisualOrderText());
			}
			wrappedCells.add(lines);
			maxLines = Math.max(maxLines, lines.size());
		}
		int rowHeight = maxLines * 10 + 6;
		return new LaidOutRow(List.copyOf(wrappedCells), rowHeight, header);
	}

	private List<String> wrapText(String text, int maxWidth) {
		return wrapLines(text, maxWidth, this.font::width);
	}

	/**
	 * CJK-aware line wrapper that avoids vanilla Font.split's habit of breaking right after
	 * short prefixes or ASCII spaces when followed by a long unbroken CJK clause.
	 */
	static List<String> wrapLines(String text, int maxWidth, ToIntFunction<String> widthFn) {
		if (text == null || text.isEmpty()) {
			return List.of();
		}
		int limit = Math.max(16, maxWidth);
		List<String> result = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		int i = 0;
		int len = text.length();

		while (i < len) {
			char c = text.charAt(i);
			if (c == '\n') {
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				i++;
				continue;
			}
			if (current.isEmpty() && c == ' ') {
				i++;
				continue;
			}

			// Group contiguous ASCII word/number tokens so e.g. "100" or "/shop" stays intact when possible
			int tokenEnd = i + 1;
			if (isAsciiWordChar(c)) {
				while (tokenEnd < len && isAsciiWordChar(text.charAt(tokenEnd))) {
					tokenEnd++;
				}
			}
			String token = text.substring(i, tokenEnd);
			String candidate = current + token;

			if (widthFn.applyAsInt(candidate) <= limit) {
				current.append(token);
				i = tokenEnd;
				continue;
			}

			// If current line has content, wrap before this token (unless it's closing punctuation)
			if (!current.isEmpty() && !isClosingPunctuation(c)) {
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				if (token.equals(" ")) {
					i = tokenEnd;
				}
				continue;
			}

			// Single oversized ASCII token or closing punctuation: emit char-by-char if needed
			if (token.length() > 1 && current.isEmpty()) {
				int cut = 1;
				while (cut < token.length() && widthFn.applyAsInt(token.substring(0, cut + 1)) <= limit) {
					cut++;
				}
				result.add(token.substring(0, cut));
				i += cut;
			} else {
				current.append(token);
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				i = tokenEnd;
			}
		}

		if (!current.isEmpty()) {
			result.add(current.toString().stripTrailing());
		}
		return result;
	}

	private static boolean isAsciiWordChar(char c) {
		return (c >= '0' && c <= '9')
				|| (c >= 'A' && c <= 'Z')
				|| (c >= 'a' && c <= 'z')
				|| c == '_' || c == '.' || c == '/' || c == '-' || c == '%' || c == '+';
	}

	private static boolean isClosingPunctuation(char c) {
		return c == '。' || c == '，' || c == '、' || c == '；' || c == '：'
				|| c == '！' || c == '？' || c == '）' || c == '」' || c == '』'
				|| c == '】' || c == '》' || c == '〉' || c == ')' || c == ',' || c == '.';
	}

	private static int[] computeColumnWidths(net.minecraft.client.gui.Font font, List<String> headers, List<List<String>> rows, int totalW) {
		int cols = !headers.isEmpty() ? headers.size() : (rows.isEmpty() ? 0 : rows.getFirst().size());
		if (cols <= 0) {
			return new int[0];
		}
		int[] desired = new int[cols];
		for (int c = 0; c < cols; c++) {
			int maxW = c < headers.size() ? font.width(headers.get(c)) + 10 : 28;
			for (List<String> row : rows) {
				if (c < row.size()) {
					maxW = Math.max(maxW, Math.min(200, font.width(row.get(c)) + 10));
				}
			}
			desired[c] = Math.max(36, maxW);
		}
		int sumDesired = 0;
		for (int d : desired) {
			sumDesired += d;
		}
		int[] widths = new int[cols];
		int used = 0;
		int minColW = Math.max(32, totalW / (cols * 3));
		for (int c = 0; c < cols; c++) {
			int w = (c == cols - 1)
					? Math.max(minColW, totalW - used)
					: Math.max(minColW, (int) Math.round((double) desired[c] * totalW / Math.max(1, sumDesired)));
			widths[c] = w;
			used += w;
		}
		if (used > totalW && cols > 1) {
			int excess = used - totalW;
			int widestIdx = 0;
			for (int c = 1; c < cols; c++) {
				if (widths[c] > widths[widestIdx]) {
					widestIdx = c;
				}
			}
			widths[widestIdx] = Math.max(minColW, widths[widestIdx] - excess);
		}
		return widths;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();

			if ((!entry.isMagicWeapon() || showWeaponOverview) && maxScroll > 0 && docScrollTrackH > 0
					&& isInside(mx, my, docScrollTrackX - 3, docScrollTrackY, 10, docScrollTrackH)) {
				draggingDocScrollbar = true;
				if (my >= docScrollThumbY && my < docScrollThumbY + docScrollThumbH) {
					docScrollGrabOffsetY = my - docScrollThumbY;
				} else {
					docScrollGrabOffsetY = docScrollThumbH * 0.5;
					updateDocScrollFromMouseY(my);
				}
				return true;
			}

			if (mp4ControlsActive && mp4Player != null && !showWeaponOverview) {
				if (isInside(mx, my, seekBarX, seekBarY - 1, seekBarW, seekBarH + 2)) {
					draggingSeekBar = true;
					playingBeforeSeekDrag = mp4Player.isPlaying();
					mp4Player.setPlaying(false);
					seekMp4FromMouseX(mx);
					return true;
				}
				if (isInside(mx, my, playBtnX, playBtnY, playBtnW, playBtnH)
						|| isInside(mx, my, videoBoxX, videoBoxY, videoBoxW, videoBoxH)) {
					mp4Player.togglePause();
					return true;
				}
				if (isInside(mx, my, replayBtnX, replayBtnY, replayBtnW, replayBtnH)) {
					mp4Player.restart();
					return true;
				}
				if (isInside(mx, my, speedBtnX, speedBtnY, speedBtnW, speedBtnH)) {
					mp4Player.toggleSlowMotion();
					preservedSlowMotion = mp4Player.isSlowMotion();
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (draggingDocScrollbar) {
			updateDocScrollFromMouseY(event.y());
			return true;
		}
		if (draggingSeekBar && mp4Player != null && seekBarW > 0) {
			seekMp4FromMouseX(event.x());
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingDocScrollbar) {
			draggingDocScrollbar = false;
			return true;
		}
		if (draggingSeekBar) {
			draggingSeekBar = false;
			if (mp4Player != null && playingBeforeSeekDrag) {
				mp4Player.setPlaying(true);
			}
			return true;
		}
		return super.mouseReleased(event);
	}

	private void updateDocScrollFromMouseY(double mouseY) {
		if (maxScroll <= 0 || docScrollTrackH <= 0) {
			return;
		}
		int travel = Math.max(1, docScrollTrackH - docScrollThumbH);
		double thumbTop = mouseY - docScrollGrabOffsetY;
		double fraction = Math.clamp((thumbTop - docScrollTrackY) / (double) travel, 0.0, 1.0);
		this.scrollOffset = Math.clamp((int) Math.round(fraction * maxScroll), 0, maxScroll);
	}

	private void seekMp4FromMouseX(double mouseX) {
		if (mp4Player == null || seekBarW <= 0) {
			return;
		}
		double fraction = (mouseX - seekBarX) / (double) seekBarW;
		mp4Player.seekNormalized(fraction);
	}

	private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if ((!entry.isMagicWeapon() || showWeaponOverview) && maxScroll > 0) {
			this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.round(verticalAmount * 22), 0, maxScroll);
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
		if (entry.isMagicWeapon() && entry.weapon() != null) {
			int key = event.key();
			if (key == InputConstants.KEY_TAB && entry.hasItemOverview()) {
				setWeaponOverview(!showWeaponOverview);
				return true;
			}
			if (!showWeaponOverview && !entry.weapon().skills().isEmpty()) {
				if (key == InputConstants.KEY_SPACE && mp4ControlsActive && mp4Player != null) {
					mp4Player.togglePause();
					return true;
				}
				if (key == InputConstants.KEY_LEFT) {
					selectSkill(selectedSkillIndex - 1);
					return true;
				}
				if (key == InputConstants.KEY_RIGHT) {
					selectSkill(selectedSkillIndex + 1);
					return true;
				}
				if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_3) {
					selectSkill(key - InputConstants.KEY_1);
					return true;
				}
			}
		} else if (entry.imageVariants().size() > 1) {
			int key = event.key();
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
		closeMp4Player();
		super.removed();
	}

	@Override
	public void onClose() {
		closeMp4Player();
		WikiPonderController.notifyWikiScreenClosed();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private String trimToWidth(String text, int maxWidth) {
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		return this.font.plainSubstrByWidth(text, Math.max(8, maxWidth - this.font.width("..."))) + "...";
	}

	private Component trimBoldToWidth(String text, int maxWidth) {
		Component full = Component.literal(text).withStyle(ChatFormatting.BOLD);
		if (this.font.width(full) <= maxWidth) {
			return full;
		}
		Component ellipsis = Component.literal("...").withStyle(ChatFormatting.BOLD);
		int ellipsisW = this.font.width(ellipsis);
		int len = text.length();
		while (len > 1) {
			len--;
			Component candidate = Component.literal(text.substring(0, len) + "...").withStyle(ChatFormatting.BOLD);
			if (this.font.width(candidate) <= maxWidth) {
				return candidate;
			}
		}
		return ellipsisW <= maxWidth ? ellipsis : Component.literal(text.substring(0, Math.min(1, text.length()))).withStyle(ChatFormatting.BOLD);
	}

	private static String stageLabel(int stage) {
		return switch (stage) {
			case 1 -> Component.translatable("gui.catrealm-additions.wiki.stage.1").getString();
			case 2 -> Component.translatable("gui.catrealm-additions.wiki.stage.2").getString();
			case 3 -> Component.translatable("gui.catrealm-additions.wiki.stage.3").getString();
			default -> "#" + stage;
		};
	}

	private static String rarityLabel(String rarity) {
		return switch (rarity) {
			case "rare" -> Component.translatable("gui.catrealm-additions.wiki.rarity.rare").getString();
			case "legendary" -> Component.translatable("gui.catrealm-additions.wiki.rarity.legendary").getString();
			case "mythic" -> Component.translatable("gui.catrealm-additions.wiki.rarity.mythic").getString();
			default -> Component.translatable("gui.catrealm-additions.wiki.rarity.common").getString();
		};
	}

	private static int rarityColor(String rarity) {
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

	private static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		guiGraphics.fill(x, y, x + w, y + 1, color);
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color);
		guiGraphics.fill(x, y + 1, x + 1, y + h - 1, color);
		guiGraphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}
}
