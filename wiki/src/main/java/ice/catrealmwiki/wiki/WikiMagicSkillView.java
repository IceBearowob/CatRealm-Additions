package ice.catrealmwiki.wiki;

import ice.catrealmwiki.config.CatRealmWikiConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Renders the magic weapon skills strip, 16:9 H.264 Baseline MP4 preview with playback controls,
 * and scrollable skill details panel for {@link CatRealmWikiScreen}.
 */
final class WikiMagicSkillView {
	private static final DecimalFormat CD_FORMAT = new DecimalFormat("0.##");

	private int selectedSkillIndex;
	private final WikiScrollbar descScrollbar = new WikiScrollbar(3, 14);
	private @Nullable String cachedDescSkillKey;
	private int cachedDescWidth = -1;
	private @Nullable Font cachedDescFont;
	private List<String> cachedDescLines = List.of();

	private @Nullable Mp4SkillPlayer mp4Player;
	private boolean preservedSlowMotion;
	private boolean mp4ControlsActive;
	private boolean draggingSeekBar;
	private boolean playingBeforeSeekDrag;

	private final List<WikiUi.Rect> skillCardRects = new ArrayList<>();
	private WikiUi.Rect skillDetailsRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect videoBoxRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect seekBarRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect playBtnRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect replayBtnRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect speedBtnRect = WikiUi.Rect.EMPTY;

	void resetForNewEntry() {
		this.draggingSeekBar = false;
		this.mp4ControlsActive = false;
		if (this.mp4Player != null) {
			this.preservedSlowMotion = this.mp4Player.isSlowMotion();
			this.mp4Player.unbind();
		}
		this.selectedSkillIndex = 0;
		this.descScrollbar.reset();
		this.cachedDescSkillKey = null;
		this.cachedDescWidth = -1;
		this.cachedDescFont = null;
		this.cachedDescLines = List.of();
	}

	void pauseForOverview() {
		this.draggingSeekBar = false;
		this.descScrollbar.stopDragging();
		this.mp4ControlsActive = false;
		if (this.mp4Player != null) {
			this.mp4Player.setPlaying(false);
		}
	}

	void close() {
		this.draggingSeekBar = false;
		this.descScrollbar.stopDragging();
		this.mp4ControlsActive = false;
		if (this.mp4Player != null) {
			this.preservedSlowMotion = this.mp4Player.isSlowMotion();
			this.mp4Player.close();
			this.mp4Player = null;
		}
	}

	boolean selectSkill(WikiData.MagicWeapon weapon, int index) {
		if (weapon.skills().isEmpty()) {
			return false;
		}
		int clamped = Math.clamp(index, 0, weapon.skills().size() - 1);
		if (clamped == this.selectedSkillIndex) {
			return false;
		}
		this.selectedSkillIndex = clamped;
		this.descScrollbar.reset();
		this.draggingSeekBar = false;
		return true;
	}

	int selectedSkillIndex() {
		return this.selectedSkillIndex;
	}

	boolean togglePauseIfActive() {
		if (this.mp4ControlsActive && this.mp4Player != null) {
			this.mp4Player.togglePause();
			return true;
		}
		return false;
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			WikiData.MagicWeapon weapon,
			String baseUrl,
			int bodyX,
			int stripY,
			int bodyW,
			int panelBottomY,
			int mx,
			int my
	) {
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		List<WikiData.MagicSkill> skills = weapon.skills();
		this.skillCardRects.clear();
		if (skills.isEmpty()) {
			this.mp4ControlsActive = false;
			return;
		}
		this.selectedSkillIndex = Math.clamp(this.selectedSkillIndex, 0, skills.size() - 1);

		int stripH = 26;
		int gap = 5;
		int cardW = (bodyW - gap * (skills.size() - 1)) / skills.size();

		for (int i = 0; i < skills.size(); i++) {
			WikiData.MagicSkill sk = skills.get(i);
			int cx = bodyX + i * (cardW + gap);
			int cw = (i == skills.size() - 1) ? (bodyX + bodyW - cx) : cardW;
			WikiUi.Rect r = new WikiUi.Rect(cx, stripY, cw, stripH);
			this.skillCardRects.add(r);
			boolean selected = i == this.selectedSkillIndex;
			boolean hovered = r.contains(mx, my);

			guiGraphics.fill(cx, stripY, cx + cw, stripY + stripH,
					selected ? WikiUi.ACCENT_GOLD_BG : (hovered ? WikiUi.SURFACE_HOVER_COLOR : WikiUi.SURFACE_BG_COLOR));
			if (selected || hovered) {
				WikiUi.drawBorder(guiGraphics, cx, stripY, cw, stripH, selected ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_STRONG);
			}
			String topLine = stageLabel(sk.stage()) + " · " + sk.name();
			String cdLine = Component.translatable("gui.catrealm-wiki.wiki.cooldown", CD_FORMAT.format(sk.cooldown())).getString();
			guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, topLine, cw - 10),
					cx + 6, stripY + 4, selected ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_PRIMARY);
			guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, cdLine, cw - 10),
					cx + 6, stripY + 15, WikiUi.TEXT_MUTED);
		}

		WikiData.MagicSkill skill = skills.get(this.selectedSkillIndex);
		int contentTop = stripY + stripH + 8;
		int contentBottom = panelBottomY - 18;
		int contentH = Math.max(84, contentBottom - contentTop);

		boolean hasMp4 = CatRealmWikiConfig.get().playSkillPreview
				&& skill.hasBaselineMp4()
				&& !WikiDataManager.get().isSkillMp4Failed(skill.key())
				&& (mp4Player == null || !mp4Player.isFailedFor(skill.key()));
		boolean showDirectionHint = hasMp4 && contentH >= 150;
		int reservedControlsH = hasMp4 ? (showDirectionHint ? 33 : 23) : 0;

		int maxPreviewW = Math.min(296, Math.max(168, (int) (bodyW * 0.58)));
		int maxVideoH = Math.max(54, contentH - reservedControlsH);
		int previewH = Math.min(maxVideoH, Math.round(maxPreviewW * 9f / 16f));
		int previewW = Math.min(maxPreviewW, Math.round(previewH * 16f / 9f));

		renderPreviewBox(guiGraphics, font, skill, baseUrl, bodyX, contentTop, previewW, previewH, showDirectionHint, mx, my);

		int infoX = bodyX + previewW + 8;
		int infoW = Math.max(96, bodyX + bodyW - infoX);
		int infoH = Math.max(previewH + (mp4ControlsActive ? reservedControlsH : 0), Math.min(contentH, 210));
		this.skillDetailsRect = new WikiUi.Rect(infoX, contentTop, infoW, Math.min(contentH, infoH));
		renderSkillDetails(guiGraphics, font, skill, index, this.skillDetailsRect, mx, my);

		Component tip = Component.translatable("gui.catrealm-wiki.wiki.magic_footer_tip");
		guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, tip.getString(), bodyW), bodyX, panelBottomY - 12, WikiUi.TEXT_MUTED);
	}

	private void renderPreviewBox(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			WikiData.MagicSkill skill,
			String baseUrl,
			int x,
			int y,
			int w,
			int h,
			boolean showDirectionHint,
			int mx,
			int my
	) {
		this.mp4ControlsActive = false;
		this.videoBoxRect = new WikiUi.Rect(x, y, w, h);

		guiGraphics.fill(x, y, x + w, y + h, WikiUi.SURFACE_DEEP_COLOR);
		WikiUi.drawBorder(guiGraphics, x, y, w, h, WikiUi.BORDER_SUBTLE);

		if (!CatRealmWikiConfig.get().playSkillPreview) {
			guiGraphics.centeredText(
					font,
					Component.translatable("gui.catrealm-wiki.wiki.preview_disabled"),
					x + w / 2,
					y + h / 2 - 4,
					WikiUi.TEXT_MUTED
			);
			return;
		}

		WikiDataManager manager = WikiDataManager.get();
		if (!skill.hasBaselineMp4() || manager.isSkillMp4Failed(skill.key())) {
			renderCenteredStatus(guiGraphics, font, Component.translatable("gui.catrealm-wiki.wiki.preview_unavailable"), x, y, w, h);
			return;
		}

		Path cachedMp4 = manager.getOrRequestSkillMp4(skill, baseUrl);
		if (cachedMp4 == null) {
			Component status = manager.isSkillMp4Failed(skill.key())
					? Component.translatable("gui.catrealm-wiki.wiki.preview_unavailable")
					: loadingMessageForSkill(skill);
			renderCenteredStatus(guiGraphics, font, status, x, y, w, h);
			return;
		}

		Mp4SkillPlayer player = getOrCreatePlayer();
		player.bind(skill, cachedMp4);
		player.renderUpdate();

		if (player.isFailedFor(skill.key())) {
			renderCenteredStatus(guiGraphics, font, Component.translatable("gui.catrealm-wiki.wiki.preview_unavailable"), x, y, w, h);
			return;
		}

		if (player.isReady() && player.textureResources() != null) {
			WikiUi.blitFittedTexture(guiGraphics, player.textureResources(), player.videoWidth(), player.videoHeight(), x, y, w, h);
			if (!player.isPlaying()) {
				drawPausedBadge(guiGraphics, font, x, y, w, h);
			}
			renderMp4Controls(guiGraphics, font, player, x, y + h + 2, w, showDirectionHint, mx, my);
			return;
		}
		renderCenteredStatus(guiGraphics, font, loadingMessageForSkill(skill), x, y, w, h);
	}

	private void renderMp4Controls(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			Mp4SkillPlayer player,
			int x,
			int topY,
			int w,
			boolean showDirectionHint,
			int mx,
			int my
	) {
		this.mp4ControlsActive = true;
		this.seekBarRect = new WikiUi.Rect(x, topY, w, 7);

		int trackY = topY + 2;
		int trackH = 3;
		guiGraphics.fill(x, trackY, x + w, trackY + trackH, WikiUi.SEEK_TRACK_COLOR);
		int filledW = Math.clamp(Math.round(w * player.progress()), 0, w);
		if (filledW > 0) {
			guiGraphics.fill(x, trackY, x + filledW, trackY + trackH, WikiUi.ACCENT_GOLD);
		}
		int knobX = Math.clamp(x + filledW - 2, x, x + w - 4);
		guiGraphics.fill(knobX, trackY - 1, knobX + 4, trackY + trackH + 1, draggingSeekBar ? 0xFFFFFFFF : WikiUi.TEXT_PRIMARY);

		int rowY = topY + 8;
		int btnH = 13;
		int curX = x;

		this.playBtnRect = new WikiUi.Rect(curX, rowY, 16, btnH);
		WikiUi.drawCompactControlButton(guiGraphics, font, playBtnRect, player.isPlaying() ? "⏸" : "▶", false, playBtnRect.contains(mx, my));
		curX += 19;

		this.replayBtnRect = new WikiUi.Rect(curX, rowY, 16, btnH);
		WikiUi.drawCompactControlButton(guiGraphics, font, replayBtnRect, "↺", false, replayBtnRect.contains(mx, my));
		curX += 19;

		boolean slow = player.isSlowMotion();
		String speedText = slow ? "0.35x" : "1.0x";
		int speedW = Math.max(30, font.width(speedText) + 8);
		this.speedBtnRect = new WikiUi.Rect(curX, rowY, speedW, btnH);
		WikiUi.drawCompactControlButton(guiGraphics, font, speedBtnRect, speedText, slow, speedBtnRect.contains(mx, my));

		String timeLabel = CatRealmWikiScreen.formatPlaybackTime(player.currentTimeSec(), player.durationSec());
		int timeW = font.width(timeLabel);
		int timeX = x + w - timeW;
		if (timeX > speedBtnRect.x() + speedBtnRect.w() + 4) {
			guiGraphics.text(font, timeLabel, timeX, rowY + 3, WikiUi.TEXT_MUTED);
		}

		if (showDirectionHint) {
			Component hint = Component.translatable("gui.catrealm-wiki.wiki.preview_direction_hint");
			guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, hint.getString(), w), x, rowY + btnH + 2, WikiUi.TEXT_MUTED);
		}
	}

	private void renderSkillDetails(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			WikiData.MagicSkill skill,
			WikiData.WikiIndex index,
			WikiUi.Rect box,
			int mx,
			int my
	) {
		guiGraphics.fill(box.x(), box.y(), box.x() + box.w(), box.y() + box.h(), WikiUi.SURFACE_BG_COLOR);

		int innerX = box.x() + 8;
		int innerW = Math.max(40, box.w() - 18);
		int curY = box.y() + 8;

		guiGraphics.text(font, Component.literal(skill.name()).withStyle(ChatFormatting.BOLD), innerX, curY, WikiUi.TEXT_PRIMARY);
		curY += 12;

		String stageAndCd = stageLabel(skill.stage()) + " · "
				+ Component.translatable("gui.catrealm-wiki.wiki.cooldown", CD_FORMAT.format(skill.cooldown())).getString();
		guiGraphics.text(font, WikiDocRenderer.trimToWidth(font, stageAndCd, innerW), innerX, curY, WikiUi.TEXT_MUTED);
		curY += 13;

		if (!skill.costs().isEmpty()) {
			int costX = innerX;
			for (Map.Entry<String, Integer> costEntry : skill.costs().entrySet()) {
				WikiData.ElementMeta el = index.elements().get(costEntry.getKey());
				String label = (el != null ? el.name() : costEntry.getKey()) + " " + costEntry.getValue();
				int rgb = el != null ? el.colorRgb() : 0xCCCCCC;
				int argb = 0xFF000000 | rgb;
				int pillW = font.width(label) + 8;
				if (costX + pillW > box.x() + box.w() - 6 && costX > innerX) {
					costX = innerX;
					curY += 15;
				}
				guiGraphics.fill(costX, curY - 1, costX + pillW, curY + 11, (rgb & 0x00FFFFFF) | 0x2A000000);
				WikiUi.drawBorder(guiGraphics, costX, curY - 1, pillW, 12, (rgb & 0x00FFFFFF) | 0xAA000000);
				guiGraphics.text(font, label, costX + 4, curY + 1, argb);
				costX += pillW + 4;
			}
			curY += 17;
		}

		guiGraphics.fill(innerX, curY - 2, box.x() + box.w() - 8, curY - 1, WikiUi.BORDER_SUBTLE);
		curY += 4;

		int descTop = curY;
		int descH = Math.max(20, box.y() + box.h() - 6 - descTop);
		List<String> descLines;
		if (skill.key().equals(this.cachedDescSkillKey)
				&& this.cachedDescWidth == innerW
				&& this.cachedDescFont == font) {
			descLines = this.cachedDescLines;
		} else {
			descLines = List.copyOf(WikiDocRenderer.wrapLines(skill.description(), innerW, font::width));
			this.cachedDescSkillKey = skill.key();
			this.cachedDescWidth = innerW;
			this.cachedDescFont = font;
			this.cachedDescLines = descLines;
		}
		int totalDescH = descLines.size() * 11;
		this.descScrollbar.updateBounds(totalDescH, descH);

		guiGraphics.enableScissor(innerX, descTop, box.x() + box.w() - 4, descTop + descH);
		try {
			int lineY = descTop - this.descScrollbar.offset();
			for (String line : descLines) {
				if (lineY + 10 >= descTop && lineY <= descTop + descH) {
					guiGraphics.text(font, line, innerX, lineY, WikiUi.TEXT_SECONDARY);
				}
				lineY += 11;
			}
		} finally {
			guiGraphics.disableScissor();
		}

		this.descScrollbar.render(guiGraphics, box.x() + box.w() - 5, descTop, descH, descH, mx, my);
	}

	boolean mouseClicked(WikiData.MagicWeapon weapon, double mx, double my, Runnable onSkillChanged) {
		for (int i = 0; i < skillCardRects.size(); i++) {
			if (skillCardRects.get(i).contains(mx, my)) {
				if (selectSkill(weapon, i)) {
					onSkillChanged.run();
				}
				return true;
			}
		}
		if (descScrollbar.mouseClicked(mx, my)) {
			return true;
		}
		if (mp4ControlsActive && mp4Player != null) {
			if (WikiUi.isInside(mx, my, seekBarRect.x(), seekBarRect.y() - 1, seekBarRect.w(), seekBarRect.h() + 2)) {
				draggingSeekBar = true;
				playingBeforeSeekDrag = mp4Player.isPlaying();
				mp4Player.setPlaying(false);
				seekFromMouseX(mx);
				return true;
			}
			if (playBtnRect.contains(mx, my) || videoBoxRect.contains(mx, my)) {
				mp4Player.togglePause();
				return true;
			}
			if (replayBtnRect.contains(mx, my)) {
				mp4Player.restart();
				return true;
			}
			if (speedBtnRect.contains(mx, my)) {
				mp4Player.toggleSlowMotion();
				preservedSlowMotion = mp4Player.isSlowMotion();
				return true;
			}
		}
		return false;
	}

	boolean mouseDragged(double mouseX, double mouseY) {
		if (descScrollbar.mouseDragged(mouseY)) {
			return true;
		}
		if (draggingSeekBar && mp4Player != null && seekBarRect.w() > 0) {
			seekFromMouseX(mouseX);
			return true;
		}
		return false;
	}

	boolean mouseReleased() {
		if (descScrollbar.mouseReleased()) {
			return true;
		}
		if (draggingSeekBar) {
			draggingSeekBar = false;
			if (mp4Player != null && playingBeforeSeekDrag) {
				mp4Player.setPlaying(true);
			}
			return true;
		}
		return false;
	}

	boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
		return skillDetailsRect.contains(mouseX, mouseY) && descScrollbar.scrollByWheel(verticalAmount, 16);
	}

	private void seekFromMouseX(double mouseX) {
		if (mp4Player == null || seekBarRect.w() <= 0) {
			return;
		}
		mp4Player.seekNormalized((mouseX - seekBarRect.x()) / (double) seekBarRect.w());
	}

	private Mp4SkillPlayer getOrCreatePlayer() {
		if (this.mp4Player == null) {
			Mp4SkillPlayer created = new Mp4SkillPlayer();
			created.setSlowMotion(this.preservedSlowMotion);
			this.mp4Player = created;
		}
		return this.mp4Player;
	}

	private static void drawPausedBadge(GuiGraphicsExtractor guiGraphics, Font font, int x, int y, int w, int h) {
		int badgeW = 24;
		int badgeH = 18;
		int bx = x + (w - badgeW) / 2;
		int by = y + (h - badgeH) / 2;
		guiGraphics.fill(bx, by, bx + badgeW, by + badgeH, 0xAA0D1016);
		WikiUi.drawBorder(guiGraphics, bx, by, badgeW, badgeH, WikiUi.BORDER_STRONG);
		guiGraphics.centeredText(font, "▶", bx + badgeW / 2 + 1, by + 5, WikiUi.TEXT_PRIMARY);
	}

	private static void renderCenteredStatus(GuiGraphicsExtractor guiGraphics, Font font, Component status, int x, int y, int w, int h) {
		List<FormattedCharSequence> wrapped = font.split(status, Math.max(60, w - 16));
		int startY = y + Math.max(6, (h - wrapped.size() * 11) / 2);
		for (int i = 0; i < wrapped.size(); i++) {
			guiGraphics.centeredText(font, wrapped.get(i), x + w / 2, startY + i * 11, WikiUi.TEXT_MUTED);
		}
	}

	private static Component loadingMessageForSkill(WikiData.MagicSkill skill) {
		if (skill.previewMeta() != null && skill.previewMeta().bytes() > 0) {
			int kb = Math.max(1, (int) Math.round(skill.previewMeta().bytes() / 1024.0));
			return Component.translatable("gui.catrealm-wiki.wiki.preview_loading_size", kb);
		}
		return Component.translatable("gui.catrealm-wiki.wiki.preview_loading");
	}

	private static String stageLabel(int stage) {
		return switch (stage) {
			case 1 -> Component.translatable("gui.catrealm-wiki.wiki.stage.1").getString();
			case 2 -> Component.translatable("gui.catrealm-wiki.wiki.stage.2").getString();
			case 3 -> Component.translatable("gui.catrealm-wiki.wiki.stage.3").getString();
			default -> "#" + stage;
		};
	}
}
