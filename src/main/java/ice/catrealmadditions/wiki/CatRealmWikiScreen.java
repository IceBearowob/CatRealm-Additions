package ice.catrealmadditions.wiki;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * In-game CatRealm Wiki viewer for magic weapons (stats + animated GIF skill previews)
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
	private static final DecimalFormat CD_FORMAT = new DecimalFormat("0.##");

	private final @Nullable Screen parent;
	private final WikiData.ResolvedEntry entry;
	private final ItemStack displayStack;

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;

	private int selectedSkillIndex;
	private long skillSelectedAtMs = System.currentTimeMillis();
	private final List<Button> skillButtons = new ArrayList<>();

	private int scrollOffset;
	private int maxScroll;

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
		boolean wideItem = !entry.isMagicWeapon() && (entry.hasTables() || !entry.itemInfobox().isEmpty());
		this.panelW = entry.isMagicWeapon()
				? Math.min(500, Math.max(280, this.width - 24))
				: (wideItem
						? Math.min(480, Math.max(280, this.width - 24))
						: Math.min(410, Math.max(260, this.width - 28)));
		this.panelH = entry.isMagicWeapon()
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

		URI wikiUri = entry.buildPageUri();
		if (wikiUri != null) {
			int openW = 92;
			int openX = closeX - openW - 6;
			this.addRenderableWidget(Button.builder(
							Component.translatable("gui.catrealm-additions.wiki.open_browser"),
							btn -> ConfirmLinkScreen.confirmLinkNow(this, wikiUri, true)
					)
					.bounds(openX, btnY, openW, 20)
					.build());
		}

		this.skillButtons.clear();
		if (entry.isMagicWeapon() && entry.weapon() != null) {
			List<WikiData.MagicSkill> skills = entry.weapon().skills();
			if (!skills.isEmpty()) {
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
			int footerBtnW = 80;
			this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> onClose())
					.bounds(panelX + (panelW - footerBtnW) / 2, panelY + panelH - 26, footerBtnW, 18)
					.build());
		}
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
		skillSelectedAtMs = System.currentTimeMillis();
		for (int i = 0; i < skillButtons.size(); i++) {
			skillButtons.get(i).active = (i != selectedSkillIndex);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
		if (entry.isMagicWeapon()) {
			WikiDataManager.get().processPendingUploads();
		}

		guiGraphics.fill(0, 0, this.width, this.height, BACKDROP_COLOR);
		guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG_COLOR);
		guiGraphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + HEADER_HEIGHT, HEADER_BG_COLOR);
		guiGraphics.fill(panelX + 1, panelY + HEADER_HEIGHT, panelX + panelW - 1, panelY + HEADER_HEIGHT + 1, BORDER_COLOR);
		drawBorder(guiGraphics, panelX, panelY, panelW, panelH, BORDER_COLOR);

		renderHeader(guiGraphics);

		if (entry.isMagicWeapon() && entry.weapon() != null) {
			renderMagicWeaponBody(guiGraphics, entry.weapon());
		} else {
			renderItemDocBody(guiGraphics);
		}

		super.extractRenderState(guiGraphics);
	}

	private void renderHeader(GuiGraphicsExtractor guiGraphics) {
		int iconX = panelX + PADDING;
		int iconY = panelY + 11;
		if (!displayStack.isEmpty()) {
			guiGraphics.fakeItem(displayStack, iconX, iconY);
		}
		int textX = iconX + 22;
		int maxTitleW = panelW - 155;
		String title = trimToWidth(entry.title(), Math.max(60, maxTitleW));
		guiGraphics.text(this.font, Component.literal(title).withStyle(ChatFormatting.BOLD), textX, panelY + 9, ACCENT_GOLD);

		String subtitle = entry.isMagicWeapon() && entry.weapon() != null && !entry.weapon().enName().isBlank()
				? entry.weapon().enName() + " · " + entry.itemKey()
				: entry.itemKey();
		guiGraphics.text(this.font, trimToWidth(subtitle, Math.max(60, maxTitleW)), textX, panelY + 21, TEXT_MUTED);
	}

	private void renderMagicWeaponBody(GuiGraphicsExtractor guiGraphics, WikiData.MagicWeapon weapon) {
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		int metaY = panelY + HEADER_HEIGHT + 8;
		int curX = panelX + PADDING;

		// Rarity badge
		int rarityColor = rarityColor(weapon.rarity());
		String rarityText = rarityLabel(weapon.rarity());
		int rarityW = this.font.width(rarityText) + 10;
		guiGraphics.fill(curX, metaY - 2, curX + rarityW, metaY + 11, (rarityColor & 0x00FFFFFF) | 0x33000000);
		drawBorder(guiGraphics, curX, metaY - 2, rarityW, 13, rarityColor);
		guiGraphics.text(this.font, rarityText, curX + 5, metaY, rarityColor);
		curX += rarityW + 6;

		// Element pills
		for (String elKey : weapon.elements()) {
			WikiData.ElementMeta el = index.elements().get(elKey);
			String label = el != null ? el.name() : elKey;
			int rgb = el != null ? el.colorRgb() : 0xCCCCCC;
			int argb = 0xFF000000 | rgb;
			int pillW = this.font.width(label) + 10;
			guiGraphics.fill(curX, metaY - 2, curX + pillW, metaY + 11, (rgb & 0x00FFFFFF) | 0x2E000000);
			drawBorder(guiGraphics, curX, metaY - 2, pillW, 13, argb);
			guiGraphics.text(this.font, label, curX + 5, metaY, argb);
			curX += pillW + 5;
		}

		// Right-aligned skill count hint
		Component countText = Component.translatable("gui.catrealm-additions.wiki.skill_count", weapon.skills().size());
		guiGraphics.text(
				this.font,
				countText,
				panelX + panelW - PADDING - this.font.width(countText),
				metaY,
				TEXT_MUTED
		);

		List<WikiData.MagicSkill> skills = weapon.skills();
		if (skills.isEmpty()) {
			return;
		}
		WikiData.MagicSkill skill = skills.get(Math.clamp(selectedSkillIndex, 0, skills.size() - 1));

		int contentTop = panelY + HEADER_HEIGHT + 50;
		int contentBottom = panelY + panelH - 22;
		int contentH = Math.max(80, contentBottom - contentTop);
		int contentW = panelW - PADDING * 2;

		// Split layout: left large 16:9 GIF preview, right skill details
		int previewW = Math.min(284, Math.max(176, (int) (contentW * 0.58)));
		int previewH = Math.min(contentH, Math.round(previewW * 9f / 16f));
		previewW = Math.min(previewW, Math.round(previewH * 16f / 9f));
		int previewX = panelX + PADDING;
		int previewY = contentTop;

		renderSkillPreviewBox(guiGraphics, skill, previewX, previewY, previewW, previewH);

		int infoX = previewX + previewW + 10;
		int infoW = Math.max(96, panelX + panelW - PADDING - infoX);
		renderSkillDetails(guiGraphics, skill, index, infoX, contentTop, infoW, previewH);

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
			int h
	) {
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
		WikiDataManager.AnimatedPreview anim = manager.getOrRequestSkillPreview(skill, entry.baseUrl());
		if (anim != null) {
			long elapsed = System.currentTimeMillis() - skillSelectedAtMs;
			int frameIdx = anim.frameIndexAt(elapsed);
			int fCol = frameIdx % anim.cols();
			int fRow = frameIdx / anim.cols();
			float u0 = fCol / (float) anim.cols();
			float u1 = (fCol + 1) / (float) anim.cols();
			float v0 = fRow / (float) anim.rows();
			float v1 = (fRow + 1) / (float) anim.rows();

			int pad = 2;
			int boxW = w - pad * 2;
			int boxH = h - pad * 2;
			double scale = Math.min((double) boxW / Math.max(1, anim.frameWidth()), (double) boxH / Math.max(1, anim.frameHeight()));
			int drawW = Math.max(1, (int) Math.round(anim.frameWidth() * scale));
			int drawH = Math.max(1, (int) Math.round(anim.frameHeight() * scale));
			int drawX = x + (w - drawW) / 2;
			int drawY = y + (h - drawH) / 2;
			guiGraphics.blit(
					anim.resources().textureView(),
					anim.resources().sampler(),
					drawX,
					drawY,
					drawX + drawW,
					drawY + drawH,
					u0,
					u1,
					v0,
					v1
			);
			return;
		}

		Component status = (skill.previewGif() == null || manager.isSkillPreviewFailed(skill.key()))
				? Component.translatable("gui.catrealm-additions.wiki.preview_unavailable")
				: Component.translatable("gui.catrealm-additions.wiki.preview_loading");
		List<FormattedCharSequence> wrapped = this.font.split(status, Math.max(60, w - 16));
		int startY = y + Math.max(6, (h - wrapped.size() * 11) / 2);
		for (int i = 0; i < wrapped.size(); i++) {
			guiGraphics.centeredText(this.font, wrapped.get(i), x + w / 2, startY + i * 11, TEXT_MUTED);
		}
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
		int viewX = panelX + PADDING;
		int viewY = panelY + HEADER_HEIGHT + 8;
		int viewW = panelW - PADDING * 2;
		int viewH = panelH - HEADER_HEIGHT - 50;
		int innerW = viewW - 18;

		guiGraphics.fill(viewX, viewY, viewX + viewW, viewY + viewH, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, viewX, viewY, viewW, viewH, BORDER_COLOR);

		record RenderedLine(FormattedCharSequence text, int color, int xOffset, int yOffset) {
		}
		record DividerLine(int yOffset) {
		}

		List<RenderedLine> renderedLines = new ArrayList<>();
		List<LaidOutTable> renderedTables = new ArrayList<>();
		List<DividerLine> dividers = new ArrayList<>();
		int cursorY = 8;

		// 1. Overview row (matches Wiki layout: left intro text without heading + right infobox table)
		String what = entry.itemWhat();
		List<WikiData.KeyValue> infobox = entry.itemInfobox();
		boolean sideBySide = !what.isBlank() && !infobox.isEmpty() && innerW >= 290;
		if (sideBySide) {
			int gap = 10;
			int leftW = (int) Math.round(innerW * 0.50);
			int rightW = innerW - leftW - gap;

			int leftY = cursorY + 2;
			for (String line : wrapText(what, leftW)) {
				renderedLines.add(new RenderedLine(Component.literal(line).getVisualOrderText(), TEXT_PRIMARY, 0, leftY));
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
			LaidOutTable infoTable = layoutTable(infoHeaders, rows, rightW, leftW + gap, cursorY);
			renderedTables.add(infoTable);

			cursorY = Math.max(leftY, cursorY + infoTable.totalHeight()) + 6;
		} else {
			if (!what.isBlank()) {
				for (String line : wrapText(what, innerW)) {
					renderedLines.add(new RenderedLine(Component.literal(line).getVisualOrderText(), TEXT_PRIMARY, 0, cursorY));
					cursorY += 11;
				}
				cursorY += 6;
			}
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
		if ((!obtain.isEmpty() || obtainTable != null) && cursorY > 10) {
			dividers.add(new DividerLine(cursorY));
			cursorY += 7;
		}
		if (!obtain.isEmpty() || obtainTable != null) {
			renderedLines.add(new RenderedLine(
					Component.translatable("gui.catrealm-additions.wiki.field.obtain").withStyle(ChatFormatting.BOLD).getVisualOrderText(),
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
		if (!usage.isEmpty() || usageTable != null) {
			renderedLines.add(new RenderedLine(
					Component.translatable("gui.catrealm-additions.wiki.field.usage").withStyle(ChatFormatting.BOLD).getVisualOrderText(),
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
		guiGraphics.enableScissor(viewX + 1, viewY + 1, viewX + viewW - 1, viewY + viewH - 1);
		try {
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
		} finally {
			guiGraphics.disableScissor();
		}

		if (maxScroll > 0) {
			int trackX = viewX + viewW - 6;
			guiGraphics.fill(trackX, viewY + 3, trackX + 3, viewY + viewH - 3, SCROLLBAR_TRACK);
			int trackH = viewH - 6;
			int thumbH = Math.max(18, (int) ((long) trackH * viewH / Math.max(1, totalContentH)));
			int thumbY = viewY + 3 + (int) ((long) (trackH - thumbH) * scrollOffset / maxScroll);
			guiGraphics.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, SCROLLBAR_THUMB);
		}

		Component tip = Component.translatable("gui.catrealm-additions.wiki.item_footer_tip");
		guiGraphics.text(this.font, trimToWidth(tip.getString(), viewW), viewX, viewY + viewH + 4, TEXT_MUTED);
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
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!entry.isMagicWeapon() && maxScroll > 0) {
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
		if (entry.isMagicWeapon() && entry.weapon() != null && !entry.weapon().skills().isEmpty()) {
			int key = event.key();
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

	private String trimToWidth(String text, int maxWidth) {
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		return this.font.plainSubstrByWidth(text, Math.max(8, maxWidth - this.font.width("..."))) + "...";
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

	private static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		guiGraphics.fill(x, y, x + w, y + 1, color);
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color);
		guiGraphics.fill(x, y + 1, x + 1, y + h - 1, color);
		guiGraphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}
}
