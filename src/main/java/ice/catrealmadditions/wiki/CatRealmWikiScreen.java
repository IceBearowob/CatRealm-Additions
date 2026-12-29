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

	private static final int HEADER_HEIGHT = 38;
	private static final int PADDING = 12;
	static final long OPEN_ANIM_DURATION_MS = 220L;
	private static final DecimalFormat CD_FORMAT = new DecimalFormat("0.##");

	private static final int CONTROL_BTN_BG = 0xFF232A38;
	private static final int SEEK_TRACK_COLOR = 0x44FFFFFF;

	private final @Nullable Screen parent;
	private final WikiData.ResolvedEntry entry;
	private final ItemStack displayStack;
	private final WikiDocRenderer docRenderer;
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

	public CatRealmWikiScreen(
			@Nullable Screen parent,
			WikiData.ResolvedEntry entry,
			ItemStack displayStack
	) {
		super(Component.literal(entry.title()));
		this.parent = parent;
		this.entry = entry;
		this.displayStack = displayStack.copy();
		this.docRenderer = new WikiDocRenderer(entry);
	}

	@Override
	protected void init() {
		this.docRenderer.invalidateLayout();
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
		this.docRenderer.resetScroll();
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
		WikiDataManager.get().processPendingImageUploads();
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
			docRenderer.render(
					guiGraphics,
					this.font,
					panelX + PADDING,
					panelY + HEADER_HEIGHT + 26,
					panelW - PADDING * 2,
					panelH - HEADER_HEIGHT - 46,
					activeImagePath()
			);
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
		List<String> descLines = WikiDocRenderer.wrapLines(skill.description(), innerW, this.font::width);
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
		int viewX = panelX + PADDING;
		int viewW = panelW - PADDING * 2;
		if (!elements.isEmpty()) {
			WikiData.WikiIndex index = WikiDataManager.get().getIndex();
			renderElementPills(guiGraphics, elements, index, viewX, panelY + HEADER_HEIGHT + 8);
			docRenderer.render(guiGraphics, this.font, viewX, panelY + HEADER_HEIGHT + 26, viewW, panelH - HEADER_HEIGHT - 68, activeImagePath());
			return;
		}
		if (hasVariantBar) {
			String activeLabel = entry.imageVariants().get(Math.clamp(selectedVariantIndex, 0, entry.imageVariants().size() - 1)).key();
			guiGraphics.text(
					this.font,
					Component.translatable("gui.catrealm-additions.wiki.variant_current", activeLabel),
					viewX,
					panelY + HEADER_HEIGHT + 9,
					TEXT_MUTED
			);
			docRenderer.render(guiGraphics, this.font, viewX, panelY + HEADER_HEIGHT + 26, viewW, panelH - HEADER_HEIGHT - 68, activeImagePath());
			return;
		}
		docRenderer.render(guiGraphics, this.font, viewX, panelY + HEADER_HEIGHT + 8, viewW, panelH - HEADER_HEIGHT - 50, activeImagePath());
	}

	static String summarizeRecipeIngredients(WikiData.CraftingRecipe recipe) {
		return WikiDocRenderer.summarizeRecipeIngredients(recipe);
	}

	static List<String> wrapLines(String text, int maxWidth, ToIntFunction<String> widthFn) {
		return WikiDocRenderer.wrapLines(text, maxWidth, widthFn);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();

			if ((!entry.isMagicWeapon() || showWeaponOverview) && docRenderer.mouseClicked(mx, my)) {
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
		if (docRenderer.mouseDragged(event.y())) {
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
		if (docRenderer.mouseReleased()) {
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

	private void seekMp4FromMouseX(double mouseX) {
		if (mp4Player == null || seekBarW <= 0) {
			return;
		}
		double fraction = (mouseX - seekBarX) / (double) seekBarW;
		mp4Player.seekNormalized(fraction);
	}

	private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return WikiDocRenderer.isInside(mx, my, x, y, w, h);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if ((!entry.isMagicWeapon() || showWeaponOverview) && docRenderer.mouseScrolled(verticalAmount)) {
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
		return WikiDocRenderer.trimToWidth(this.font, text, maxWidth);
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

	static String rarityLabel(String rarity) {
		return switch (rarity) {
			case "rare" -> Component.translatable("gui.catrealm-additions.wiki.rarity.rare").getString();
			case "legendary" -> Component.translatable("gui.catrealm-additions.wiki.rarity.legendary").getString();
			case "mythic" -> Component.translatable("gui.catrealm-additions.wiki.rarity.mythic").getString();
			default -> Component.translatable("gui.catrealm-additions.wiki.rarity.common").getString();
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

	private static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		WikiDocRenderer.drawBorder(guiGraphics, x, y, w, h, color);
	}
}
