package ice.catrealmadditions.wiki;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Renders scrollable CatRealm Wiki item/creature documentation (portrait, infobox, wrapped paragraphs,
 * structured tables, and 3x3 crafting recipe grids) with cached layout to avoid per-frame allocations.
 */
final class WikiDocRenderer {
	private static final int SUBPANEL_BG_COLOR = 0xCC1A202B;
	private static final int BORDER_COLOR = 0xFF3A4354;
	private static final int ACCENT_GOLD = 0xFFF5B041;
	private static final int TEXT_PRIMARY = 0xFFF2F5FA;
	private static final int TEXT_SECONDARY = 0xFFB8C2D4;
	private static final int TEXT_MUTED = 0xFF7D8798;
	private static final int SCROLLBAR_TRACK = 0x44FFFFFF;
	private static final int SCROLLBAR_THUMB = 0xAA9AA7BE;
	private static final int RECIPE_BOX_HEIGHT = 70;

	private record RenderedLine(FormattedCharSequence text, int color, int xOffset, int yOffset) {
	}

	private record DividerLine(int yOffset) {
	}

	private record LaidOutRow(List<List<FormattedCharSequence>> cells, int height, boolean header) {
	}

	private record LaidOutTable(int[] colWidths, List<LaidOutRow> rows, int xOffset, int yOffset, int totalHeight) {
	}

	private record LaidOutRecipe(
			WikiData.CraftingRecipe recipe,
			int yOffset,
			int boxWidth,
			int boxHeight,
			String titleText,
			String outputText,
			List<String> summaryLines
	) {
	}

	private record DocLayout(
			int innerW,
			boolean hasCreatureImageSlot,
			int portraitSize,
			int portraitYOffset,
			List<RenderedLine> lines,
			List<LaidOutTable> tables,
			List<LaidOutRecipe> recipes,
			List<DividerLine> dividers,
			int totalContentH
	) {
	}

	private final WikiData.ResolvedEntry entry;

	private @Nullable DocLayout cachedLayout;
	private @Nullable Font cachedFont;

	private int scrollOffset;
	private int maxScroll;
	private boolean draggingScrollbar;
	private double scrollGrabOffsetY;
	private int scrollTrackX;
	private int scrollTrackY;
	private int scrollTrackH;
	private int scrollThumbY;
	private int scrollThumbH;

	WikiDocRenderer(WikiData.ResolvedEntry entry) {
		this.entry = entry;
	}

	void resetScroll() {
		this.scrollOffset = 0;
		this.draggingScrollbar = false;
	}

	void invalidateLayout() {
		this.cachedLayout = null;
		this.cachedFont = null;
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			int viewX,
			int viewY,
			int viewW,
			int viewH,
			@Nullable String activePortraitPath
	) {
		int innerW = viewW - 18;
		guiGraphics.fill(viewX, viewY, viewX + viewW, viewY + viewH, SUBPANEL_BG_COLOR);
		drawBorder(guiGraphics, viewX, viewY, viewW, viewH, BORDER_COLOR);

		boolean hasCreatureImageSlot = entry.creature() != null && activePortraitPath != null && innerW >= 260;
		DocLayout layout = getOrBuildLayout(font, innerW, hasCreatureImageSlot);

		WikiDataManager.LoadedImage portrait = hasCreatureImageSlot
				? WikiDataManager.get().getOrRequestImage(activePortraitPath, entry.baseUrl())
				: null;

		this.maxScroll = Math.max(0, layout.totalContentH() - viewH);
		this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll);

		int contentX = viewX + 8;
		int mouseX = guiGraphics.mouseX();
		int mouseY = guiGraphics.mouseY();
		boolean pointerInView = isInside(mouseX, mouseY, viewX + 1, viewY + 1, viewW - 2, viewH - 2);
		WikiData.RecipeSlot hoveredRecipeSlot = null;

		guiGraphics.enableScissor(viewX + 1, viewY + 1, viewX + viewW - 1, viewY + viewH - 1);
		try {
			if (layout.hasCreatureImageSlot()) {
				int portraitSize = layout.portraitSize();
				int px = contentX;
				int py = viewY + layout.portraitYOffset() - scrollOffset;
				if (py + portraitSize >= viewY && py <= viewY + viewH) {
					guiGraphics.fill(px, py, px + portraitSize, py + portraitSize, 0xFF10131A);
					drawBorder(guiGraphics, px, py, portraitSize, portraitSize, BORDER_COLOR);
					if (portrait != null) {
						CatRealmWikiScreen.blitFittedTexture(
								guiGraphics,
								portrait.resources(),
								portrait.width(),
								portrait.height(),
								px,
								py,
								portraitSize,
								portraitSize
						);
					} else {
						int accent = entry.creature() != null
								? CatRealmWikiIndexScreen.creatureAccentColor(entry.creature().category())
								: ACCENT_GOLD;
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

			for (DividerLine divider : layout.dividers()) {
				int drawY = viewY + divider.yOffset() - scrollOffset;
				if (drawY >= viewY && drawY <= viewY + viewH) {
					guiGraphics.fill(contentX, drawY, contentX + innerW, drawY + 1, BORDER_COLOR);
				}
			}

			for (RenderedLine line : layout.lines()) {
				int drawY = viewY + line.yOffset() - scrollOffset;
				if (drawY + 10 < viewY || drawY > viewY + viewH) {
					continue;
				}
				guiGraphics.text(font, line.text(), contentX + line.xOffset(), drawY, line.color());
			}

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
							guiGraphics.text(font, seq, colX + 4, textY, cellColor);
							textY += 10;
						}
						colX += cw;
					}
					rowY += row.height();
				}
				drawBorder(guiGraphics, tableLeft, tableTop, tableW, table.totalHeight(), BORDER_COLOR);
			}

			for (LaidOutRecipe item : layout.recipes()) {
				int boxTop = viewY + item.yOffset() - scrollOffset;
				int boxBottom = boxTop + item.boxHeight();
				if (boxBottom < viewY || boxTop > viewY + viewH) {
					continue;
				}
				WikiData.RecipeSlot hit = renderCraftingRecipeBox(
						guiGraphics,
						font,
						item,
						contentX,
						boxTop,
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
					font,
					List.of(Component.literal(hoveredRecipeSlot.displayLabel()).withStyle(ChatFormatting.GOLD)),
					mouseX,
					mouseY
			);
		}

		if (maxScroll > 0) {
			scrollTrackX = viewX + viewW - 7;
			scrollTrackY = viewY + 3;
			scrollTrackH = Math.max(1, viewH - 6);
			scrollThumbH = Math.max(18, (int) ((long) scrollTrackH * viewH / Math.max(1, layout.totalContentH())));
			int travel = Math.max(1, scrollTrackH - scrollThumbH);
			scrollThumbY = scrollTrackY + (int) ((long) travel * scrollOffset / maxScroll);
			boolean overTrack = draggingScrollbar
					|| isInside(mouseX, mouseY, scrollTrackX - 3, scrollTrackY, 10, scrollTrackH);
			guiGraphics.fill(scrollTrackX, scrollTrackY, scrollTrackX + 4, scrollTrackY + scrollTrackH, SCROLLBAR_TRACK);
			int thumbColor = draggingScrollbar ? ACCENT_GOLD : (overTrack ? 0xDDCCD7EA : SCROLLBAR_THUMB);
			guiGraphics.fill(scrollTrackX, scrollThumbY, scrollTrackX + 4, scrollThumbY + scrollThumbH, thumbColor);
		} else {
			scrollTrackH = 0;
		}

		Component tip = Component.translatable("gui.catrealm-additions.wiki.item_footer_tip");
		guiGraphics.text(font, trimToWidth(font, tip.getString(), viewW), viewX, viewY + viewH + 4, TEXT_MUTED);
	}

	boolean mouseClicked(double mx, double my) {
		if (maxScroll > 0 && scrollTrackH > 0
				&& isInside(mx, my, scrollTrackX - 3, scrollTrackY, 10, scrollTrackH)) {
			draggingScrollbar = true;
			if (my >= scrollThumbY && my < scrollThumbY + scrollThumbH) {
				scrollGrabOffsetY = my - scrollThumbY;
			} else {
				scrollGrabOffsetY = scrollThumbH * 0.5;
				updateScrollFromMouseY(my);
			}
			return true;
		}
		return false;
	}

	boolean mouseDragged(double mouseY) {
		if (draggingScrollbar) {
			updateScrollFromMouseY(mouseY);
			return true;
		}
		return false;
	}

	boolean mouseReleased() {
		if (draggingScrollbar) {
			draggingScrollbar = false;
			return true;
		}
		return false;
	}

	boolean mouseScrolled(double verticalAmount) {
		if (maxScroll > 0) {
			this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.round(verticalAmount * 22), 0, maxScroll);
			return true;
		}
		return false;
	}

	private void updateScrollFromMouseY(double mouseY) {
		if (maxScroll <= 0 || scrollTrackH <= 0) {
			return;
		}
		int travel = Math.max(1, scrollTrackH - scrollThumbH);
		double thumbTop = mouseY - scrollGrabOffsetY;
		double fraction = Math.clamp((thumbTop - scrollTrackY) / (double) travel, 0.0, 1.0);
		this.scrollOffset = Math.clamp((int) Math.round(fraction * maxScroll), 0, maxScroll);
	}

	private DocLayout getOrBuildLayout(Font font, int innerW, boolean hasCreatureImageSlot) {
		DocLayout existing = this.cachedLayout;
		if (existing != null
				&& this.cachedFont == font
				&& existing.innerW() == innerW
				&& existing.hasCreatureImageSlot() == hasCreatureImageSlot) {
			return existing;
		}
		DocLayout built = buildLayout(font, innerW, hasCreatureImageSlot);
		this.cachedLayout = built;
		this.cachedFont = font;
		return built;
	}

	private DocLayout buildLayout(Font font, int innerW, boolean hasCreatureImageSlot) {
		List<RenderedLine> renderedLines = new ArrayList<>();
		List<LaidOutTable> renderedTables = new ArrayList<>();
		List<LaidOutRecipe> renderedRecipes = new ArrayList<>();
		List<DividerLine> dividers = new ArrayList<>();
		int cursorY = 8;

		// 1. Overview row (for creatures: optional framed 2D portrait + intro + infobox; avoids clipped 3D boss models)
		String what = entry.itemWhat();
		List<WikiData.KeyValue> infobox = entry.itemInfobox();
		int portraitSize = hasCreatureImageSlot ? 72 : 0;
		int portraitYOffset = cursorY;
		int textStartX = hasCreatureImageSlot ? portraitSize + 10 : 0;
		int overviewW = innerW - textStartX;
		boolean sideBySide = !what.isBlank() && !infobox.isEmpty() && overviewW >= 260;
		if (sideBySide) {
			int gap = 10;
			int leftW = (int) Math.round(overviewW * 0.48);
			int rightW = overviewW - leftW - gap;

			int leftY = cursorY + 2;
			for (String line : wrapLines(what, leftW, font::width)) {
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
			LaidOutTable infoTable = layoutTable(font, infoHeaders, rows, rightW, textStartX + leftW + gap, cursorY);
			renderedTables.add(infoTable);

			cursorY = Math.max(Math.max(leftY, cursorY + infoTable.totalHeight()), cursorY + portraitSize) + 6;
		} else {
			int textY = cursorY;
			if (!what.isBlank()) {
				for (String line : wrapLines(what, overviewW, font::width)) {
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
				LaidOutTable infoTable = layoutTable(font, infoHeaders, rows, innerW, 0, cursorY);
				renderedTables.add(infoTable);
				cursorY += infoTable.totalHeight() + 6;
			}
		}

		// 2. How to obtain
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
			cursorY = appendDocSection(
					font,
					obtainTitleKey,
					obtain,
					obtainRecipe,
					obtainTable,
					innerW,
					cursorY,
					renderedLines,
					renderedRecipes,
					renderedTables
			);
		}

		// 3. How to use
		List<String> usage = entry.itemUsageLines();
		WikiData.Table usageTable = entry.itemUsageTable();
		WikiData.CraftingRecipe usageRecipe = entry.itemUsageRecipe();
		if (!usage.isEmpty() || usageTable != null || usageRecipe != null) {
			String usageTitleKey = entry.isCreature()
					? "gui.catrealm-additions.wiki.creature.usage"
					: "gui.catrealm-additions.wiki.field.usage";
			cursorY = appendDocSection(
					font,
					usageTitleKey,
					usage,
					usageRecipe,
					usageTable,
					innerW,
					cursorY,
					renderedLines,
					renderedRecipes,
					renderedTables
			);
		}

		return new DocLayout(
				innerW,
				hasCreatureImageSlot,
				portraitSize,
				portraitYOffset,
				List.copyOf(renderedLines),
				List.copyOf(renderedTables),
				List.copyOf(renderedRecipes),
				List.copyOf(dividers),
				cursorY + 6
		);
	}

	private static int appendDocSection(
			Font font,
			String titleKey,
			List<String> lines,
			WikiData.@Nullable CraftingRecipe recipe,
			WikiData.@Nullable Table table,
			int innerW,
			int cursorY,
			List<RenderedLine> outLines,
			List<LaidOutRecipe> outRecipes,
			List<LaidOutTable> outTables
	) {
		outLines.add(new RenderedLine(
				Component.translatable(titleKey).withStyle(ChatFormatting.BOLD).getVisualOrderText(),
				ACCENT_GOLD,
				0,
				cursorY
		));
		cursorY += 13;
		for (String line : lines) {
			boolean bulleted = lines.size() > 1;
			int textX = bulleted ? 8 : 0;
			int wrapW = innerW - textX;
			if (bulleted) {
				outLines.add(new RenderedLine(Component.literal("•").getVisualOrderText(), TEXT_MUTED, 0, cursorY));
			}
			for (String wrapped : wrapLines(line, wrapW, font::width)) {
				outLines.add(new RenderedLine(Component.literal(wrapped).getVisualOrderText(), TEXT_SECONDARY, textX, cursorY));
				cursorY += 11;
			}
			cursorY += 2;
		}
		if (recipe != null) {
			cursorY += 2;
			outRecipes.add(layoutRecipe(font, recipe, cursorY, innerW, RECIPE_BOX_HEIGHT));
			cursorY += RECIPE_BOX_HEIGHT + 6;
		}
		if (table != null) {
			cursorY += 2;
			LaidOutTable laid = layoutTable(font, table.headers(), table.rows(), innerW, 0, cursorY);
			outTables.add(laid);
			cursorY += laid.totalHeight() + 4;
		}
		return cursorY + 4;
	}

	private static LaidOutRecipe layoutRecipe(
			Font font,
			WikiData.CraftingRecipe recipe,
			int yOffset,
			int boxWidth,
			int boxHeight
	) {
		int gridSize = 18 * 3 + 2 * 2;
		int infoOffset = 7 + gridSize + 8 + 18 + 22 + 10;
		int infoW = boxWidth - infoOffset - 7;
		if (infoW < 72) {
			return new LaidOutRecipe(recipe, yOffset, boxWidth, boxHeight, "", "", List.of());
		}
		String title = trimToWidth(font, Component.translatable(
				recipe.shapeless()
						? "gui.catrealm-additions.wiki.recipe.shapeless"
						: "gui.catrealm-additions.wiki.recipe.shaped"
		).getString(), infoW);
		String output = trimToWidth(font, Component.translatable(
				"gui.catrealm-additions.wiki.recipe.output",
				recipe.output().displayLabel()
		).getString(), infoW);
		List<String> summaryLines = List.copyOf(wrapLines(summarizeRecipeIngredients(recipe), infoW, font::width));
		return new LaidOutRecipe(recipe, yOffset, boxWidth, boxHeight, title, output, summaryLines);
	}

	private WikiData.@Nullable RecipeSlot renderCraftingRecipeBox(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			LaidOutRecipe laid,
			int x,
			int y,
			int mouseX,
			int mouseY
	) {
		WikiData.CraftingRecipe recipe = laid.recipe();
		int w = laid.boxWidth();
		int h = laid.boxHeight();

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
			renderRecipeSlotCell(guiGraphics, font, slot, sx, sy, slotSize, false, hovered);
		}

		int arrowX = gridX + gridSize + 8;
		int arrowCenterY = y + h / 2;
		guiGraphics.centeredText(font, "→", arrowX + 6, arrowCenterY - 4, TEXT_MUTED);

		int outSize = 22;
		int outX = arrowX + 18;
		int outY = y + (h - outSize) / 2;
		boolean outHovered = isInside(mouseX, mouseY, outX, outY, outSize, outSize);
		if (outHovered) {
			hoveredSlot = recipe.output();
		}
		renderRecipeSlotCell(guiGraphics, font, recipe.output(), outX, outY, outSize, true, outHovered);

		if (!laid.titleText().isEmpty()) {
			int infoX = outX + outSize + 10;
			int curY = y + 8;
			guiGraphics.text(font, laid.titleText(), infoX, curY, ACCENT_GOLD);
			curY += 12;
			guiGraphics.text(font, laid.outputText(), infoX, curY, TEXT_PRIMARY);
			curY += 12;
			for (String line : laid.summaryLines()) {
				if (curY + 10 > y + h - 5) {
					break;
				}
				guiGraphics.text(font, line, infoX, curY, TEXT_MUTED);
				curY += 10;
			}
		}

		return hoveredSlot;
	}

	private void renderRecipeSlotCell(
			GuiGraphicsExtractor guiGraphics,
			Font font,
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
			CatRealmWikiScreen.blitFittedTexture(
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
					output ? ACCENT_GOLD : TEXT_SECONDARY
			);
		}

		if (slot.count() > 1) {
			String countStr = Integer.toString(slot.count());
			int cw = font.width(countStr);
			guiGraphics.text(font, countStr, x + size - cw - 1, y + size - 9, TEXT_PRIMARY);
		}
	}

	private static LaidOutTable layoutTable(
			Font font,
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
			LaidOutRow headerRow = layoutSingleRow(font, headers, colWidths, true);
			laidRows.add(headerRow);
			totalH += headerRow.height();
		}
		for (List<String> row : rows) {
			LaidOutRow dataRow = layoutSingleRow(font, row, colWidths, false);
			laidRows.add(dataRow);
			totalH += dataRow.height();
		}
		return new LaidOutTable(colWidths, List.copyOf(laidRows), xOffset, yOffset, totalH);
	}

	private static LaidOutRow layoutSingleRow(Font font, List<String> rawCells, int[] colWidths, boolean header) {
		List<List<FormattedCharSequence>> wrappedCells = new ArrayList<>(colWidths.length);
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
			wrappedCells.add(lines);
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

			if (!current.isEmpty() && !isClosingPunctuation(c)) {
				result.add(current.toString().stripTrailing());
				current.setLength(0);
				if (token.equals(" ")) {
					i = tokenEnd;
				}
				continue;
			}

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

	static String trimToWidth(Font font, String text, int maxWidth) {
		if (font.width(text) <= maxWidth) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(8, maxWidth - font.width("..."))) + "...";
	}

	static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		guiGraphics.fill(x, y, x + w, y + 1, color);
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color);
		guiGraphics.fill(x, y + 1, x + 1, y + h - 1, color);
		guiGraphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}
}
