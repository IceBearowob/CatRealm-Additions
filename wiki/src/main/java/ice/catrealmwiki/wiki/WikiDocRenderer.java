package ice.catrealmwiki.wiki;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Renders scrollable CatRealm Wiki item/creature documentation with card-based sections,
 * compact key-value infoboxes, interactive creature portrait lightbox + variant toggles,
 * structured tables, and JEI-style clickable 3x3 crafting recipe grids.
 */
final class WikiDocRenderer {
	private static final int LINK_COLOR = 0xFFF5D08A;
	private static final int RECIPE_BOX_HEIGHT = 72;
	private static final int CARD_PAD = 8;
	private static final int SECTION_GAP = 7;

	sealed interface ClickResult {
		record Handled() implements ClickResult {
		}

		record OpenLightbox() implements ClickResult {
		}

		record SelectVariant(int index) implements ClickResult {
		}

		record Navigate(WikiData.ResolvedEntry target) implements ClickResult {
		}
	}

	private record SectionCard(int yOffset, int height) {
	}

	private record AccentTitle(Component text, int yOffset) {
	}

	private record RenderedLine(FormattedCharSequence text, int color, int xOffset, int yOffset) {
	}

	private record LaidOutInfoboxRow(
			List<FormattedCharSequence> keyLines,
			List<FormattedCharSequence> valueLines,
			int xOffset,
			int yOffset,
			int keyWidth,
			int width,
			int height
	) {
	}

	private record LaidOutInfobox(
			int xOffset,
			int yOffset,
			int width,
			int height,
			List<LaidOutInfoboxRow> rows,
			List<Integer> rowDividers,
			List<int[]> colDividers
	) {
	}

	private record LaidOutCell(
			List<FormattedCharSequence> lines,
			WikiData.@Nullable ResolvedEntry linkedEntry
	) {
	}

	private record LaidOutRow(List<LaidOutCell> cells, int height, boolean header) {
	}

	private record LaidOutTable(int[] colWidths, List<LaidOutRow> rows, int xOffset, int yOffset, int totalHeight) {
	}

	private record ResolvedRecipeSlot(
			WikiData.@Nullable RecipeSlot slot,
			WikiData.@Nullable ResolvedEntry linkedEntry,
			@Nullable String displayStackKey
	) {
	}

	private record LaidOutRecipe(
			List<ResolvedRecipeSlot> slots,
			ResolvedRecipeSlot output,
			int xOffset,
			int yOffset,
			int boxWidth,
			int boxHeight,
			String titleText,
			String outputText,
			List<String> summaryLines
	) {
	}

	private record VariantPillRect(int index, String label, int xOffset, int yOffset, int width, int height) {
	}

	private record DocLayout(
			int innerW,
			boolean hasCreaturePortrait,
			int portraitSize,
			int portraitXOffset,
			int portraitYOffset,
			List<VariantPillRect> variantPills,
			List<SectionCard> cards,
			List<AccentTitle> titles,
			List<RenderedLine> lines,
			@Nullable LaidOutInfobox infobox,
			List<LaidOutTable> tables,
			List<LaidOutRecipe> recipes,
			int totalContentH
	) {
	}

	private record HitBox(int x, int y, int w, int h, ClickResult action) {
	}

	private final WikiData.ResolvedEntry entry;

	private @Nullable DocLayout cachedLayout;
	private @Nullable Font cachedFont;
	private WikiData.@Nullable WikiIndex cachedIndex;

	private final WikiScrollbar scrollbar = new WikiScrollbar(4, 18);
	private int lastViewX;
	private int lastViewY;
	private int lastViewW;
	private int lastViewH;
	private final List<HitBox> activeHitBoxes = new ArrayList<>();

	WikiDocRenderer(WikiData.ResolvedEntry entry) {
		this.entry = entry;
	}

	void resetScroll() {
		this.scrollbar.reset();
	}

	void invalidateLayout() {
		this.cachedLayout = null;
		this.cachedFont = null;
		this.cachedIndex = null;
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			int viewX,
			int viewY,
			int viewW,
			int viewH,
			@Nullable String activePortraitPath,
			int selectedVariantIndex,
			int mouseX,
			int mouseY
	) {
		this.lastViewX = viewX;
		this.lastViewY = viewY;
		this.lastViewW = viewW;
		this.lastViewH = viewH;
		this.activeHitBoxes.clear();

		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		int innerW = Math.max(120, viewW - 14);
		boolean hasCreaturePortrait = entry.creature() != null && activePortraitPath != null && innerW >= 220;
		DocLayout layout = getOrBuildLayout(font, innerW, hasCreaturePortrait, index);

		WikiDataManager.LoadedImage portrait = hasCreaturePortrait
				? WikiDataManager.get().getOrRequestImage(activePortraitPath, entry.baseUrl())
				: null;

		this.scrollbar.updateBounds(layout.totalContentH(), viewH);
		int scrollOffset = this.scrollbar.offset();

		int contentX = viewX + 2;
		boolean pointerInView = !this.scrollbar.isDragging()
				&& WikiUi.isInside(mouseX, mouseY, viewX, viewY, viewW - (this.scrollbar.isScrollable() ? 8 : 0), viewH);
		List<Component> tooltipLines = null;

		guiGraphics.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);
		try {
			// 1. Section card backgrounds
			for (SectionCard card : layout.cards()) {
				int top = viewY + card.yOffset() - scrollOffset;
				int bottom = top + card.height();
				if (bottom < viewY || top > viewY + viewH) {
					continue;
				}
				guiGraphics.fill(contentX, top, contentX + innerW, bottom, WikiUi.SURFACE_BG_COLOR);
			}

			// 2. Creature portrait (88x88) + clickable lightbox trigger + inline variant pills
			if (layout.hasCreaturePortrait()) {
				int portraitSize = layout.portraitSize();
				int px = contentX + layout.portraitXOffset();
				int py = viewY + layout.portraitYOffset() - scrollOffset;
				if (py + portraitSize >= viewY && py <= viewY + viewH) {
					boolean hovered = pointerInView && WikiUi.isInside(mouseX, mouseY, px, py, portraitSize, portraitSize);
					guiGraphics.fill(px, py, px + portraitSize, py + portraitSize, WikiUi.SURFACE_DEEP_COLOR);
					WikiUi.drawBorder(guiGraphics, px, py, portraitSize, portraitSize, hovered ? WikiUi.ACCENT_GOLD : WikiUi.BORDER_SUBTLE);
					if (portrait != null) {
						WikiUi.blitFittedTexture(
								guiGraphics,
								portrait.resources(),
								portrait.width(),
								portrait.height(),
								px + 2,
								py + 2,
								portraitSize - 4,
								portraitSize - 4
						);
						this.activeHitBoxes.add(new HitBox(px, py, portraitSize, portraitSize, new ClickResult.OpenLightbox()));
						String zoomLabel = Component.translatable("gui.catrealm-wiki.wiki.portrait.zoom_hint").getString();
						int zw = font.width(zoomLabel) + 6;
						int zx = px + portraitSize - zw - 2;
						int zy = py + portraitSize - 12;
						guiGraphics.fill(zx, zy, zx + zw, zy + 10, hovered ? 0xCC1B2230 : 0x9910141C);
						guiGraphics.text(font, zoomLabel, zx + 3, zy + 1, hovered ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_MUTED);
					} else {
						int accent = entry.creature() != null
								? CatRealmWikiIndexScreen.creatureAccentColor(entry.creature().category())
								: WikiUi.ACCENT_GOLD;
						String glyph = entry.title().isEmpty() ? "?" : entry.title().substring(0, 1);
						guiGraphics.centeredText(
								font,
								Component.literal(glyph).withStyle(ChatFormatting.BOLD),
								px + portraitSize / 2,
								py + portraitSize / 2 - 4,
								accent
						);
					}
				}
			}

			for (VariantPillRect pill : layout.variantPills()) {
				int px = contentX + pill.xOffset();
				int py = viewY + pill.yOffset() - scrollOffset;
				if (py + pill.height() < viewY || py > viewY + viewH) {
					continue;
				}
				boolean active = pill.index() == selectedVariantIndex;
				boolean hovered = pointerInView && WikiUi.isInside(mouseX, mouseY, px, py, pill.width(), pill.height());
				int bg = active ? WikiUi.ACCENT_GOLD_BG : (hovered ? 0xFF283244 : WikiUi.SURFACE_DEEP_COLOR);
				int border = active ? WikiUi.ACCENT_GOLD : (hovered ? WikiUi.BORDER_STRONG : WikiUi.BORDER_SUBTLE);
				int textColor = active ? WikiUi.ACCENT_GOLD : (hovered ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_SECONDARY);
				guiGraphics.fill(px, py, px + pill.width(), py + pill.height(), bg);
				WikiUi.drawBorder(guiGraphics, px, py, pill.width(), pill.height(), border);
				guiGraphics.centeredText(font, pill.label(), px + pill.width() / 2, py + 3, textColor);
				this.activeHitBoxes.add(new HitBox(px, py, pill.width(), pill.height(), new ClickResult.SelectVariant(pill.index())));
			}

			// 3. Section titles with 2px left gold accent bar
			for (AccentTitle title : layout.titles()) {
				int ty = viewY + title.yOffset() - scrollOffset;
				if (ty + 12 < viewY || ty > viewY + viewH) {
					continue;
				}
				guiGraphics.fill(contentX + CARD_PAD, ty, contentX + CARD_PAD + 2, ty + 9, WikiUi.ACCENT_GOLD);
				guiGraphics.text(font, title.text(), contentX + CARD_PAD + 6, ty, WikiUi.ACCENT_GOLD);
			}

			// 4. Text lines
			for (RenderedLine line : layout.lines()) {
				int drawY = viewY + line.yOffset() - scrollOffset;
				if (drawY + 10 < viewY || drawY > viewY + viewH) {
					continue;
				}
				guiGraphics.text(font, line.text(), contentX + line.xOffset(), drawY, line.color());
			}

			// 5. Compact adaptive key-value infobox card (full-width for long rows, 2-col only when both fit on 1 line)
			LaidOutInfobox infobox = layout.infobox();
			if (infobox != null) {
				int top = viewY + infobox.yOffset() - scrollOffset;
				int bottom = top + infobox.height();
				if (bottom >= viewY && top <= viewY + viewH) {
					int left = contentX + infobox.xOffset();
					guiGraphics.fill(left, top, left + infobox.width(), bottom, WikiUi.SURFACE_DEEP_COLOR);
					WikiUi.drawBorder(guiGraphics, left, top, infobox.width(), infobox.height(), WikiUi.BORDER_SUBTLE);
					for (int divY : infobox.rowDividers()) {
						guiGraphics.fill(left + 5, top + divY, left + infobox.width() - 5, top + divY + 1, 0xFF1D2432);
					}
					for (int[] vDiv : infobox.colDividers()) {
						guiGraphics.fill(left + vDiv[0], top + vDiv[1], left + vDiv[0] + 1, top + vDiv[2], 0xFF1D2432);
					}
					for (LaidOutInfoboxRow row : infobox.rows()) {
						int rx = left + row.xOffset();
						int ry = top + row.yOffset();
						int keyY = ry;
						for (FormattedCharSequence keySeq : row.keyLines()) {
							guiGraphics.text(font, keySeq, rx, keyY, WikiUi.TEXT_MUTED);
							keyY += 10;
						}
						int valY = ry;
						int valX = rx + row.keyWidth() + 6;
						for (FormattedCharSequence seq : row.valueLines()) {
							guiGraphics.text(font, seq, valX, valY, WikiUi.TEXT_PRIMARY);
							valY += 10;
						}
					}
				}
			}

			// 6. Structured tables with pre-resolved clickable Wiki cross-links
			for (LaidOutTable table : layout.tables()) {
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
					int bg = row.header() ? 0xFF212838 : ((r % 2 == 0) ? 0xFF151A24 : 0xFF12161F);
					guiGraphics.fill(tableLeft, rowY, tableLeft + tableW, rowY + row.height(), bg);
					if (r > 0) {
						guiGraphics.fill(tableLeft, rowY, tableLeft + tableW, rowY + 1, 0xFF232B3A);
					}

					int colX = tableLeft;
					for (int c = 0; c < table.colWidths().length; c++) {
						int cw = table.colWidths()[c];
						if (c > 0) {
							guiGraphics.fill(colX, rowY, colX + 1, rowY + row.height(), 0xFF232B3A);
						}
						LaidOutCell cell = c < row.cells().size() ? row.cells().get(c) : null;
						if (cell != null) {
							WikiData.ResolvedEntry linked = cell.linkedEntry();
							boolean cellHovered = linked != null && pointerInView
									&& WikiUi.isInside(mouseX, mouseY, colX, rowY, cw, row.height());
							if (linked != null) {
								this.activeHitBoxes.add(new HitBox(colX, rowY, cw, row.height(), new ClickResult.Navigate(linked)));
								if (cellHovered) {
									guiGraphics.fill(colX + 1, rowY + 1, colX + cw, rowY + row.height(), WikiUi.ACCENT_GOLD_BG);
									tooltipLines = List.of(
											Component.literal(linked.title()).withStyle(ChatFormatting.GOLD),
											Component.translatable("gui.catrealm-wiki.wiki.recipe.click_hint")
													.withStyle(ChatFormatting.GRAY)
									);
								}
							}
							int cellColor;
							if (row.header()) {
								cellColor = WikiUi.ACCENT_GOLD;
							} else if (linked != null) {
								cellColor = cellHovered ? WikiUi.ACCENT_GOLD : LINK_COLOR;
							} else {
								cellColor = c == 0 ? WikiUi.TEXT_PRIMARY : WikiUi.TEXT_SECONDARY;
							}
							int textY = rowY + 3;
							for (FormattedCharSequence seq : cell.lines()) {
								guiGraphics.text(font, seq, colX + 4, textY, cellColor);
								textY += 10;
							}
						}
						colX += cw;
					}
					rowY += row.height();
				}
				WikiUi.drawBorder(guiGraphics, tableLeft, tableTop, tableW, table.totalHeight(), WikiUi.BORDER_SUBTLE);
			}

			// 7. Clickable 3x3 Crafting Recipes
			for (LaidOutRecipe item : layout.recipes()) {
				int boxTop = viewY + item.yOffset() - scrollOffset;
				int boxBottom = boxTop + item.boxHeight();
				if (boxBottom < viewY || boxTop > viewY + viewH) {
					continue;
				}
				List<Component> slotTip = renderCraftingRecipeBox(
						guiGraphics,
						font,
						item,
						contentX + item.xOffset(),
						boxTop,
						pointerInView ? mouseX : -1,
						pointerInView ? mouseY : -1
				);
				if (slotTip != null) {
					tooltipLines = slotTip;
				}
			}
		} finally {
			guiGraphics.disableScissor();
		}

		if (tooltipLines != null) {
			guiGraphics.setComponentTooltipForNextFrame(font, tooltipLines, mouseX, mouseY);
		}

		this.scrollbar.render(guiGraphics, viewX + viewW - 6, viewY + 2, viewH - 4, viewH, mouseX, mouseY);
	}

	@Nullable ClickResult mouseClicked(double mx, double my) {
		if (this.scrollbar.mouseClicked(mx, my)) {
			return new ClickResult.Handled();
		}
		if (WikiUi.isInside(mx, my, lastViewX, lastViewY, lastViewW, lastViewH)) {
			for (int i = activeHitBoxes.size() - 1; i >= 0; i--) {
				HitBox hit = activeHitBoxes.get(i);
				if (WikiUi.isInside(mx, my, hit.x(), hit.y(), hit.w(), hit.h())) {
					return hit.action();
				}
			}
		}
		return null;
	}

	boolean mouseDragged(double mouseY) {
		return this.scrollbar.mouseDragged(mouseY);
	}

	boolean mouseReleased() {
		return this.scrollbar.mouseReleased();
	}

	boolean mouseScrolled(double verticalAmount) {
		return this.scrollbar.scrollByWheel(verticalAmount, 24);
	}

	private DocLayout getOrBuildLayout(Font font, int innerW, boolean hasCreaturePortrait, WikiData.WikiIndex index) {
		DocLayout existing = this.cachedLayout;
		if (existing != null
				&& this.cachedFont == font
				&& this.cachedIndex == index
				&& existing.innerW() == innerW
				&& existing.hasCreaturePortrait() == hasCreaturePortrait) {
			return existing;
		}
		DocLayout built = buildLayout(font, innerW, hasCreaturePortrait, index);
		this.cachedLayout = built;
		this.cachedFont = font;
		this.cachedIndex = index;
		return built;
	}

	private DocLayout buildLayout(Font font, int innerW, boolean hasCreaturePortrait, WikiData.WikiIndex index) {
		List<SectionCard> cards = new ArrayList<>();
		List<AccentTitle> titles = new ArrayList<>();
		List<RenderedLine> renderedLines = new ArrayList<>();
		List<LaidOutTable> renderedTables = new ArrayList<>();
		List<LaidOutRecipe> renderedRecipes = new ArrayList<>();
		List<VariantPillRect> variantPills = new ArrayList<>();
		LaidOutInfobox laidInfobox = null;

		int cursorY = 4;
		int cardInnerW = Math.max(80, innerW - CARD_PAD * 2);

		// 1. Overview card (portrait + variant pills + intro + compact key-value infobox)
		String what = entry.itemWhat();
		List<WikiData.KeyValue> infobox = entry.itemInfobox();
		List<WikiData.KeyValue> variants = entry.imageVariants();
		int portraitSize = hasCreaturePortrait ? 88 : 0;
		int portraitXOffset = CARD_PAD;
		int portraitYOffset = cursorY + CARD_PAD;

		boolean hasOverviewContent = hasCreaturePortrait || !what.isBlank() || !infobox.isEmpty() || variants.size() > 1;
		if (hasOverviewContent) {
			int cardStartY = cursorY;
			int textX = hasCreaturePortrait ? CARD_PAD + portraitSize + 10 : CARD_PAD;
			int rightW = Math.max(80, innerW - textX - CARD_PAD);

			int leftColBottom = portraitYOffset + portraitSize;
			if (variants.size() > 1) {
				if (hasCreaturePortrait) {
					int pillY = leftColBottom + 5;
					int pillH = 14;
					int gap = 3;
					int totalW = -gap;
					int[] widths = new int[variants.size()];
					for (int i = 0; i < variants.size(); i++) {
						widths[i] = Math.max(24, font.width(variants.get(i).key()) + 8);
						totalW += widths[i] + gap;
					}
					int curX = portraitXOffset + Math.max(0, (portraitSize - totalW) / 2);
					int maxRight = portraitXOffset + portraitSize + 2;
					for (int i = 0; i < variants.size(); i++) {
						if (curX + widths[i] > maxRight && curX > portraitXOffset) {
							curX = portraitXOffset;
							pillY += pillH + 3;
						}
						variantPills.add(new VariantPillRect(i, variants.get(i).key(), curX, pillY, widths[i], pillH));
						curX += widths[i] + gap;
					}
					leftColBottom = pillY + pillH;
				} else {
					int pillY = cursorY + CARD_PAD;
					int curX = CARD_PAD;
					for (int i = 0; i < variants.size(); i++) {
						String lbl = variants.get(i).key();
						int pw = Math.max(28, font.width(lbl) + 10);
						variantPills.add(new VariantPillRect(i, lbl, curX, pillY, pw, 14));
						curX += pw + 4;
					}
					leftColBottom = pillY + 18;
				}
			}

			int rightY = hasCreaturePortrait ? (cursorY + CARD_PAD) : (variants.size() > 1 ? leftColBottom + 4 : cursorY + CARD_PAD);
			if (!what.isBlank()) {
				for (String line : wrapLines(what, rightW, font::width)) {
					renderedLines.add(new RenderedLine(Component.literal(line).getVisualOrderText(), WikiUi.TEXT_PRIMARY, textX, rightY));
					rightY += 11;
				}
				rightY += 6;
			}

			if (!infobox.isEmpty()) {
				int boxX = hasCreaturePortrait && rightW >= 180 ? textX : CARD_PAD;
				int boxW = hasCreaturePortrait && rightW >= 180 ? rightW : cardInnerW;
				int boxY = hasCreaturePortrait && rightW >= 180 ? rightY : Math.max(rightY, leftColBottom + 6);
				laidInfobox = layoutInfobox(font, infobox, boxX, boxY, boxW);
				rightY = boxY + laidInfobox.height();
			}

			int cardEndY = Math.max(leftColBottom, rightY) + CARD_PAD;
			cards.add(new SectionCard(cardStartY, cardEndY - cardStartY));
			cursorY = cardEndY + SECTION_GAP;
		}

		// 2. Obtain section card
		List<String> obtain = entry.itemObtainLines();
		WikiData.Table obtainTable = entry.itemObtainTable();
		WikiData.CraftingRecipe obtainRecipe = entry.itemObtainRecipe();
		if (!obtain.isEmpty() || obtainTable != null || obtainRecipe != null) {
			String obtainTitleKey = entry.isCreature()
					? "gui.catrealm-wiki.wiki.creature.obtain"
					: "gui.catrealm-wiki.wiki.field.obtain";
			cursorY = appendSectionCard(
					font,
					index,
					obtainTitleKey,
					obtain,
					obtainRecipe,
					obtainTable,
					cardInnerW,
					cursorY,
					cards,
					titles,
					renderedLines,
					renderedRecipes,
					renderedTables
			);
		}

		// 3. Usage section card
		List<String> usage = entry.itemUsageLines();
		WikiData.Table usageTable = entry.itemUsageTable();
		WikiData.CraftingRecipe usageRecipe = entry.itemUsageRecipe();
		if (!usage.isEmpty() || usageTable != null || usageRecipe != null) {
			String usageTitleKey = entry.isCreature()
					? "gui.catrealm-wiki.wiki.creature.usage"
					: "gui.catrealm-wiki.wiki.field.usage";
			cursorY = appendSectionCard(
					font,
					index,
					usageTitleKey,
					usage,
					usageRecipe,
					usageTable,
					cardInnerW,
					cursorY,
					cards,
					titles,
					renderedLines,
					renderedRecipes,
					renderedTables
			);
		}

		return new DocLayout(
				innerW,
				hasCreaturePortrait,
				portraitSize,
				portraitXOffset,
				portraitYOffset,
				List.copyOf(variantPills),
				List.copyOf(cards),
				List.copyOf(titles),
				List.copyOf(renderedLines),
				laidInfobox,
				List.copyOf(renderedTables),
				List.copyOf(renderedRecipes),
				cursorY + 2
		);
	}

	private static LaidOutInfobox layoutInfobox(
			Font font,
			List<WikiData.KeyValue> infobox,
			int xOffset,
			int yOffset,
			int width
	) {
		int pad = 6;
		int innerW = Math.max(60, width - pad * 2);
		boolean allowPairing = innerW >= 240 && infobox.size() >= 2;
		int colGap = 12;
		int halfW = (innerW - colGap) / 2;

		// Precompute whether each entry fits cleanly on a single line in half-width,
		// and find a shared aligned key column width for full-width rows.
		boolean[] fitsHalf = new boolean[infobox.size()];
		int maxFullKeyW = 0;
		for (int i = 0; i < infobox.size(); i++) {
			WikiData.KeyValue kv = infobox.get(i);
			int kw = font.width(kv.key());
			int vw = font.width(kv.value());
			fitsHalf[i] = allowPairing && (kw + 8 + vw <= halfW);
			if (!fitsHalf[i]) {
				maxFullKeyW = Math.max(maxFullKeyW, kw);
			}
		}
		int alignedFullKeyW = maxFullKeyW == 0
				? 0
				: Math.clamp(maxFullKeyW, 36, Math.max(40, (int) Math.round(innerW * 0.45)));

		List<LaidOutInfoboxRow> rows = new ArrayList<>(infobox.size());
		List<Integer> rowDividers = new ArrayList<>();
		List<int[]> colDividers = new ArrayList<>();
		int curY = pad;
		int i = 0;
		while (i < infobox.size()) {
			if (i > 0) {
				rowDividers.add(curY - 3);
			}
			boolean pairWithNext = fitsHalf[i] && i + 1 < infobox.size() && fitsHalf[i + 1];
			if (pairWithNext) {
				WikiData.KeyValue leftKv = infobox.get(i);
				WikiData.KeyValue rightKv = infobox.get(i + 1);
				LaidOutInfoboxRow leftRow = layoutSingleInfoboxCell(font, leftKv, pad, curY, halfW, font.width(leftKv.key()));
				LaidOutInfoboxRow rightRow = layoutSingleInfoboxCell(font, rightKv, pad + halfW + colGap, curY, halfW, font.width(rightKv.key()));
				rows.add(leftRow);
				rows.add(rightRow);
				int rowH = Math.max(leftRow.height(), rightRow.height());
				colDividers.add(new int[]{pad + halfW + colGap / 2, curY - 1, curY + rowH - 1});
				curY += rowH + 6;
				i += 2;
			} else {
				WikiData.KeyValue kv = infobox.get(i);
				int keyW = alignedFullKeyW > 0 ? alignedFullKeyW : Math.min(innerW / 2, font.width(kv.key()));
				LaidOutInfoboxRow row = layoutSingleInfoboxCell(font, kv, pad, curY, innerW, keyW);
				rows.add(row);
				curY += row.height() + 6;
				i++;
			}
		}
		int totalH = Math.max(pad * 2 + 10, curY + pad - 6);
		return new LaidOutInfobox(xOffset, yOffset, width, totalH, List.copyOf(rows), List.copyOf(rowDividers), List.copyOf(colDividers));
	}

	private static LaidOutInfoboxRow layoutSingleInfoboxCell(
			Font font,
			WikiData.KeyValue kv,
			int xOffset,
			int yOffset,
			int colW,
			int targetKeyW
	) {
		int keyW = Math.clamp(targetKeyW, 24, Math.max(24, colW - 36));
		int valW = Math.max(24, colW - keyW - 6);
		List<String> wrappedKeys = wrapLines(kv.key(), keyW, font::width);
		List<FormattedCharSequence> keySeqs = new ArrayList<>(Math.max(1, wrappedKeys.size()));
		for (String line : wrappedKeys) {
			keySeqs.add(Component.literal(line).getVisualOrderText());
		}
		List<String> wrappedVals = wrapLines(kv.value(), valW, font::width);
		List<FormattedCharSequence> valSeqs = new ArrayList<>(Math.max(1, wrappedVals.size()));
		for (String line : wrappedVals) {
			valSeqs.add(Component.literal(line).getVisualOrderText());
		}
		int lines = Math.max(1, Math.max(keySeqs.size(), valSeqs.size()));
		return new LaidOutInfoboxRow(List.copyOf(keySeqs), List.copyOf(valSeqs), xOffset, yOffset, keyW, colW, lines * 10);
	}

	private int appendSectionCard(
			Font font,
			WikiData.WikiIndex index,
			String titleKey,
			List<String> lines,
			WikiData.@Nullable CraftingRecipe recipe,
			WikiData.@Nullable Table table,
			int cardInnerW,
			int startY,
			List<SectionCard> outCards,
			List<AccentTitle> outTitles,
			List<RenderedLine> outLines,
			List<LaidOutRecipe> outRecipes,
			List<LaidOutTable> outTables
	) {
		int cursorY = startY + CARD_PAD;
		outTitles.add(new AccentTitle(Component.translatable(titleKey).withStyle(ChatFormatting.BOLD), cursorY));
		cursorY += 14;

		for (String line : lines) {
			boolean bulleted = lines.size() > 1;
			int textX = CARD_PAD + (bulleted ? 8 : 0);
			int wrapW = cardInnerW - (bulleted ? 8 : 0);
			if (bulleted) {
				outLines.add(new RenderedLine(Component.literal("•").getVisualOrderText(), WikiUi.TEXT_MUTED, CARD_PAD, cursorY));
			}
			for (String wrapped : wrapLines(line, wrapW, font::width)) {
				outLines.add(new RenderedLine(Component.literal(wrapped).getVisualOrderText(), WikiUi.TEXT_SECONDARY, textX, cursorY));
				cursorY += 11;
			}
			cursorY += 2;
		}
		if (recipe != null) {
			cursorY += 2;
			outRecipes.add(layoutRecipe(font, index, recipe, CARD_PAD, cursorY, cardInnerW, RECIPE_BOX_HEIGHT));
			cursorY += RECIPE_BOX_HEIGHT + 5;
		}
		if (table != null) {
			cursorY += 2;
			LaidOutTable laid = layoutTable(font, index, table.headers(), table.rows(), cardInnerW, CARD_PAD, cursorY);
			outTables.add(laid);
			cursorY += laid.totalHeight() + 3;
		}
		int endY = cursorY + CARD_PAD - 2;
		outCards.add(new SectionCard(startY, endY - startY));
		return endY + SECTION_GAP;
	}

	private LaidOutRecipe layoutRecipe(
			Font font,
			WikiData.WikiIndex index,
			WikiData.CraftingRecipe recipe,
			int xOffset,
			int yOffset,
			int boxWidth,
			int boxHeight
	) {
		List<ResolvedRecipeSlot> resolvedSlots = new ArrayList<>(WikiData.CraftingRecipe.GRID_SIZE);
		for (int i = 0; i < WikiData.CraftingRecipe.GRID_SIZE; i++) {
			WikiData.RecipeSlot slot = i < recipe.slots().size() ? recipe.slots().get(i) : null;
			resolvedSlots.add(resolveRecipeSlot(slot, index));
		}
		ResolvedRecipeSlot resolvedOutput = resolveRecipeSlot(recipe.output(), index);

		int gridSize = 18 * 3 + 2 * 2;
		int infoOffset = 7 + gridSize + 8 + 18 + 22 + 10;
		int infoW = boxWidth - infoOffset - 7;
		if (infoW < 64) {
			return new LaidOutRecipe(List.copyOf(resolvedSlots), resolvedOutput, xOffset, yOffset, boxWidth, boxHeight, "", "", List.of());
		}
		String title = trimToWidth(font, Component.translatable(
				recipe.shapeless()
						? "gui.catrealm-wiki.wiki.recipe.shapeless"
						: "gui.catrealm-wiki.wiki.recipe.shaped"
		).getString(), infoW);
		String output = trimToWidth(font, Component.translatable(
				"gui.catrealm-wiki.wiki.recipe.output",
				recipe.output().displayLabel()
		).getString(), infoW);
		List<String> summaryLines = List.copyOf(wrapLines(summarizeRecipeIngredients(recipe), infoW, font::width));
		return new LaidOutRecipe(List.copyOf(resolvedSlots), resolvedOutput, xOffset, yOffset, boxWidth, boxHeight, title, output, summaryLines);
	}

	private ResolvedRecipeSlot resolveRecipeSlot(WikiData.@Nullable RecipeSlot slot, WikiData.WikiIndex index) {
		if (slot == null) {
			return new ResolvedRecipeSlot(null, null, null);
		}
		String normalized = WikiItemResolver.normalizeDisplayName(slot.name());
		WikiData.ResolvedEntry exact = normalized.isEmpty() ? null : index.resolveByNormalizedName(normalized);
		WikiData.ResolvedEntry linked = (exact != null && !exact.itemKey().equals(this.entry.itemKey())) ? exact : null;
		String displayStackKey = (exact != null && !exact.isCreature()) ? exact.itemKey() : null;
		return new ResolvedRecipeSlot(slot, linked, displayStackKey);
	}

	private @Nullable List<Component> renderCraftingRecipeBox(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			LaidOutRecipe laid,
			int x,
			int y,
			int mouseX,
			int mouseY
	) {
		int w = laid.boxWidth();
		int h = laid.boxHeight();

		guiGraphics.fill(x, y, x + w, y + h, WikiUi.SURFACE_DEEP_COLOR);
		WikiUi.drawBorder(guiGraphics, x, y, w, h, WikiUi.BORDER_SUBTLE);

		int slotSize = 18;
		int slotGap = 2;
		int gridSize = slotSize * 3 + slotGap * 2;
		int gridX = x + 7;
		int gridY = y + (h - gridSize) / 2;

		List<Component> hoveredTip = null;
		for (int i = 0; i < laid.slots().size(); i++) {
			int col = i % 3;
			int row = i / 3;
			int sx = gridX + col * (slotSize + slotGap);
			int sy = gridY + row * (slotSize + slotGap);
			List<Component> tip = renderRecipeSlotCell(guiGraphics, font, laid.slots().get(i), sx, sy, slotSize, false, mouseX, mouseY);
			if (tip != null) {
				hoveredTip = tip;
			}
		}

		int arrowX = gridX + gridSize + 8;
		int arrowCenterY = y + h / 2;
		guiGraphics.centeredText(font, "→", arrowX + 6, arrowCenterY - 4, WikiUi.TEXT_MUTED);

		int outSize = 22;
		int outX = arrowX + 18;
		int outY = y + (h - outSize) / 2;
		List<Component> outTip = renderRecipeSlotCell(guiGraphics, font, laid.output(), outX, outY, outSize, true, mouseX, mouseY);
		if (outTip != null) {
			hoveredTip = outTip;
		}

		if (!laid.titleText().isEmpty()) {
			int infoX = outX + outSize + 10;
			int curY = y + 8;
			guiGraphics.text(font, laid.titleText(), infoX, curY, WikiUi.ACCENT_GOLD);
			curY += 12;
			guiGraphics.text(font, laid.outputText(), infoX, curY, WikiUi.TEXT_PRIMARY);
			curY += 12;
			for (String line : laid.summaryLines()) {
				if (curY + 10 > y + h - 5) {
					break;
				}
				guiGraphics.text(font, line, infoX, curY, WikiUi.TEXT_MUTED);
				curY += 10;
			}
		}

		return hoveredTip;
	}

	private @Nullable List<Component> renderRecipeSlotCell(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			ResolvedRecipeSlot resolvedSlot,
			int x,
			int y,
			int size,
			boolean output,
			int mouseX,
			int mouseY
	) {
		WikiData.RecipeSlot slot = resolvedSlot.slot();
		boolean hovered = slot != null && WikiUi.isInside(mouseX, mouseY, x, y, size, size);
		WikiData.ResolvedEntry linked = resolvedSlot.linkedEntry();
		boolean clickable = linked != null;

		int bg = slot == null ? 0xFF0C0F15 : (hovered ? 0xFF283244 : 0xFF171D28);
		int border;
		if (hovered) {
			border = WikiUi.ACCENT_GOLD;
		} else if (output) {
			border = 0xAAF5B041;
		} else if (clickable) {
			border = 0x77F5B041;
		} else {
			border = WikiUi.BORDER_SUBTLE;
		}
		guiGraphics.fill(x, y, x + size, y + size, bg);
		WikiUi.drawBorder(guiGraphics, x, y, size, size, border);
		if (slot == null) {
			return null;
		}

		if (clickable) {
			this.activeHitBoxes.add(new HitBox(x, y, size, size, new ClickResult.Navigate(linked)));
		}

		// Prefer instant in-game ItemStack rendering before remote PNG download
		ItemStack liveStack = resolvedSlot.displayStackKey() != null
				? WikiItemResolver.getDisplayStackView(resolvedSlot.displayStackKey())
				: ItemStack.EMPTY;
		if (!liveStack.isEmpty()) {
			guiGraphics.fakeItem(liveStack, x + (size - 16) / 2, y + (size - 16) / 2);
		} else {
			int pad = output ? 3 : 2;
			int iconBox = size - pad * 2;
			WikiDataManager.LoadedImage img = slot.icon() != null
					? WikiDataManager.get().getOrRequestImage(slot.icon(), entry.baseUrl())
					: null;
			if (img != null) {
				WikiUi.blitFittedTexture(
						guiGraphics,
						img.resources(),
						img.width(),
						img.height(),
						x + pad,
						y + pad,
						iconBox,
						iconBox
				);
			} else {
				String glyph = slot.name().substring(0, 1);
				guiGraphics.centeredText(
						font,
						Component.literal(glyph).withStyle(ChatFormatting.BOLD),
						x + size / 2,
						y + (size - 8) / 2,
						output ? WikiUi.ACCENT_GOLD : WikiUi.TEXT_SECONDARY
				);
			}
		}

		if (clickable) {
			guiGraphics.fill(x + size - 3, y + 1, x + size - 1, y + 3, WikiUi.ACCENT_GOLD);
		}

		if (slot.count() > 1) {
			String countStr = Integer.toString(slot.count());
			int cw = font.width(countStr);
			guiGraphics.text(font, countStr, x + size - cw - 1, y + size - 9, WikiUi.TEXT_PRIMARY);
		}

		if (!hovered) {
			return null;
		}
		if (clickable) {
			return List.of(
					Component.literal(slot.displayLabel()).withStyle(ChatFormatting.GOLD),
					Component.translatable("gui.catrealm-wiki.wiki.recipe.click_hint").withStyle(ChatFormatting.GRAY)
			);
		}
		return List.of(Component.literal(slot.displayLabel()).withStyle(ChatFormatting.GOLD));
	}

	private WikiData.@Nullable ResolvedEntry resolveLinkedEntry(@Nullable String rawLabel, WikiData.WikiIndex index) {
		if (rawLabel == null || rawLabel.isBlank()) {
			return null;
		}
		String normalized = WikiItemResolver.normalizeDisplayName(rawLabel);
		if (normalized.isEmpty()) {
			return null;
		}
		WikiData.ResolvedEntry found = index.resolveByNormalizedName(normalized);
		if (found == null || found.itemKey().equals(this.entry.itemKey())) {
			return null;
		}
		return found;
	}

	private LaidOutTable layoutTable(
			Font font,
			WikiData.WikiIndex index,
			List<String> headers,
			List<List<String>> rows,
			int totalW,
			int xOffset,
			int yOffset
	) {
		int[] colWidths = computeColumnWidths(font, headers, rows, totalW);
		List<LaidOutRow> laidRows = new ArrayList<>(rows.size() + (headers.isEmpty() ? 0 : 1));
		int totalH = 0;

		if (!headers.isEmpty()) {
			LaidOutRow headerRow = layoutSingleRow(font, index, headers, colWidths, true);
			laidRows.add(headerRow);
			totalH += headerRow.height();
		}
		for (List<String> row : rows) {
			LaidOutRow dataRow = layoutSingleRow(font, index, row, colWidths, false);
			laidRows.add(dataRow);
			totalH += dataRow.height();
		}
		return new LaidOutTable(colWidths, List.copyOf(laidRows), xOffset, yOffset, totalH);
	}

	private LaidOutRow layoutSingleRow(Font font, WikiData.WikiIndex index, List<String> rawCells, int[] colWidths, boolean header) {
		List<LaidOutCell> wrappedCells = new ArrayList<>(colWidths.length);
		int maxLines = 1;
		for (int c = 0; c < colWidths.length; c++) {
			String text = c < rawCells.size() ? rawCells.get(c) : "";
			int cellTextW = Math.max(16, colWidths[c] - 8);
			List<String> rawLines = text.isEmpty() ? List.of() : wrapLines(text, cellTextW, font::width);
			List<FormattedCharSequence> lines = new ArrayList<>(rawLines.size());
			for (String rawLine : rawLines) {
				Component comp = header
						? Component.literal(rawLine).withStyle(ChatFormatting.BOLD)
						: Component.literal(rawLine);
				lines.add(comp.getVisualOrderText());
			}
			WikiData.ResolvedEntry linked = (!header && !text.isBlank() && text.length() <= 24)
					? resolveLinkedEntry(text, index)
					: null;
			wrappedCells.add(new LaidOutCell(List.copyOf(lines), linked));
			maxLines = Math.max(maxLines, lines.size());
		}
		int rowHeight = maxLines * 10 + 6;
		return new LaidOutRow(List.copyOf(wrappedCells), rowHeight, header);
	}

	private static int[] computeColumnWidths(Font font, List<String> headers, List<List<String>> rows, int totalW) {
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
		return computeColumnWidths(desired, totalW);
	}

	static int[] computeColumnWidths(int[] desired, int totalW) {
		int cols = desired.length;
		if (cols <= 0) {
			return new int[0];
		}
		int safeTotalW = Math.max(cols, totalW);
		int sumDesired = 0;
		for (int d : desired) {
			sumDesired += Math.max(1, d);
		}
		int[] widths = new int[cols];
		int used = 0;
		int minColW = Math.min(32, Math.max(1, safeTotalW / cols));
		for (int c = 0; c < cols; c++) {
			int w = (c == cols - 1)
					? Math.max(minColW, safeTotalW - used)
					: Math.max(minColW, (int) Math.round((double) Math.max(1, desired[c]) * safeTotalW / Math.max(1, sumDesired)));
			widths[c] = w;
			used += w;
		}
		while (used > safeTotalW) {
			int excess = used - safeTotalW;
			int reducibleTotal = 0;
			for (int w : widths) {
				if (w > minColW) {
					reducibleTotal += (w - minColW);
				}
			}
			if (reducibleTotal <= 0) {
				break;
			}
			int trimmed = 0;
			for (int c = 0; c < cols && trimmed < excess; c++) {
				int avail = widths[c] - minColW;
				if (avail <= 0) {
					continue;
				}
				int share = Math.max(1, (int) Math.round((double) avail * excess / reducibleTotal));
				int cut = Math.min(avail, Math.min(share, excess - trimmed));
				widths[c] -= cut;
				trimmed += cut;
			}
			used -= trimmed;
			if (trimmed == 0) {
				break;
			}
		}
		return widths;
	}

	static String summarizeRecipeIngredients(WikiData.CraftingRecipe recipe) {
		Map<String, Integer> counts = new LinkedHashMap<>();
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

	/**
	 * CJK-aware line wrapper that avoids vanilla Font.split's habit of breaking right after
	 * short prefixes or ASCII spaces when followed by a long unbroken CJK clause.
	 * Tracks incremental line width in O(L) instead of re-measuring from index 0 per token.
	 */
	static List<String> wrapLines(String text, int maxWidth, ToIntFunction<String> widthFn) {
		if (text == null || text.isEmpty()) {
			return List.of();
		}
		int limit = Math.max(16, maxWidth);
		List<String> result = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		int lineWidth = 0;
		int i = 0;
		int len = text.length();

		while (i < len) {
			char c = text.charAt(i);
			if (c == '\n') {
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				lineWidth = 0;
				i++;
				continue;
			}
			if (current.isEmpty() && c == ' ') {
				i++;
				continue;
			}

			int tokenEnd = i + 1;
			if (isAsciiWordChar(c)) {
				while (tokenEnd < len && isAsciiWordChar(text.charAt(tokenEnd))) {
					tokenEnd++;
				}
			}
			String token = text.substring(i, tokenEnd);
			int tokenWidth = widthFn.applyAsInt(token);

			if (lineWidth + tokenWidth <= limit) {
				current.append(token);
				lineWidth += tokenWidth;
				i = tokenEnd;
				continue;
			}

			if (!current.isEmpty() && !isClosingPunctuation(c)) {
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				lineWidth = 0;
				if (token.equals(" ")) {
					i = tokenEnd;
				}
				continue;
			}

			if (token.length() > 1 && current.isEmpty()) {
				int cut = 1;
				int cutWidth = widthFn.applyAsInt(token.substring(0, 1));
				while (cut < token.length()) {
					int charW = widthFn.applyAsInt(token.substring(cut, cut + 1));
					if (cutWidth + charW > limit) {
						break;
					}
					cutWidth += charW;
					cut++;
				}
				result.add(token.substring(0, cut));
				i += cut;
			} else {
				current.append(token);
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				lineWidth = 0;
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

	static String trimToWidth(Font font, String text, int maxWidth) {
		if (font.width(text) <= maxWidth) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(8, maxWidth - font.width("..."))) + "...";
	}
}
