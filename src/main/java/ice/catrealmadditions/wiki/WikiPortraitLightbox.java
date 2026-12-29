package ice.catrealmadditions.wiki;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Centered modal lightbox displaying an enlarged creature portrait with inline variant switching.
 */
final class WikiPortraitLightbox {
	sealed interface ClickAction {
		record Handled() implements ClickAction {
		}

		record Close() implements ClickAction {
		}

		record SelectVariant(int index) implements ClickAction {
		}
	}

	private boolean open;
	private WikiUi.Rect boxRect = WikiUi.Rect.EMPTY;
	private WikiUi.Rect closeRect = WikiUi.Rect.EMPTY;
	private final List<WikiUi.Rect> variantRects = new ArrayList<>();

	boolean isOpen() {
		return this.open;
	}

	void open() {
		this.open = true;
	}

	void close() {
		this.open = false;
	}

	void render(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			int screenW,
			int screenH,
			WikiData.@Nullable ResolvedEntry entry,
			@Nullable String activeImagePath,
			int selectedVariantIndex,
			int mx,
			int my
	) {
		if (entry == null) {
			this.open = false;
			return;
		}
		guiGraphics.fill(0, 0, screenW, screenH, 0xCC06080C);

		int boxW = Math.min(260, Math.max(180, screenW - 40));
		int imgArea = Math.min(184, Math.max(110, screenH - 110));
		List<WikiData.KeyValue> variants = entry.imageVariants();
		int varRowH = variants.size() > 1 ? 24 : 0;
		int boxH = 26 + imgArea + varRowH + 22;
		int bx = (screenW - boxW) / 2;
		int by = (screenH - boxH) / 2;
		this.boxRect = new WikiUi.Rect(bx, by, boxW, boxH);

		guiGraphics.fill(bx, by, bx + boxW, by + boxH, WikiUi.PANEL_BG_COLOR);
		WikiUi.drawBorder(guiGraphics, bx, by, boxW, boxH, WikiUi.BORDER_STRONG);

		String titleText = entry.title();
		if (variants.size() > 1) {
			titleText += " · " + variants.get(Math.clamp(selectedVariantIndex, 0, variants.size() - 1)).key();
		}
		guiGraphics.text(font, WikiUi.trimBoldToWidth(font, titleText, boxW - 34), bx + 10, by + 9, WikiUi.ACCENT_GOLD);
		this.closeRect = new WikiUi.Rect(bx + boxW - 22, by + 6, 16, 14);
		WikiUi.drawFlatButton(guiGraphics, font, closeRect, "✕", closeRect.contains(mx, my), false, true);

		int ix = bx + (boxW - imgArea) / 2;
		int iy = by + 26;
		guiGraphics.fill(ix, iy, ix + imgArea, iy + imgArea, WikiUi.SURFACE_DEEP_COLOR);
		WikiUi.drawBorder(guiGraphics, ix, iy, imgArea, imgArea, WikiUi.BORDER_SUBTLE);
		WikiDataManager.LoadedImage img = WikiDataManager.get().getOrRequestImage(activeImagePath, entry.baseUrl());
		if (img != null) {
			WikiUi.blitFittedTexture(guiGraphics, img.resources(), img.width(), img.height(),
					ix + 4, iy + 4, imgArea - 8, imgArea - 8);
		}

		this.variantRects.clear();
		if (variants.size() > 1) {
			int py = iy + imgArea + 6;
			int gap = 5;
			int totalW = -gap;
			int[] widths = new int[variants.size()];
			for (int i = 0; i < variants.size(); i++) {
				widths[i] = Math.max(36, font.width(variants.get(i).key()) + 12);
				totalW += widths[i] + gap;
			}
			int curX = bx + (boxW - totalW) / 2;
			for (int i = 0; i < variants.size(); i++) {
				WikiUi.Rect r = new WikiUi.Rect(curX, py, widths[i], 16);
				this.variantRects.add(r);
				WikiUi.drawFlatButton(guiGraphics, font, r, variants.get(i).key(), r.contains(mx, my), i == selectedVariantIndex, true);
				curX += widths[i] + gap;
			}
		}

		Component hint = Component.translatable("gui.catrealm-additions.wiki.lightbox.close_hint");
		guiGraphics.centeredText(font, WikiDocRenderer.trimToWidth(font, hint.getString(), boxW - 16),
				bx + boxW / 2, by + boxH - 14, WikiUi.TEXT_MUTED);
	}

	ClickAction mouseClicked(double mx, double my) {
		if (closeRect.contains(mx, my) || !boxRect.contains(mx, my)) {
			this.open = false;
			return new ClickAction.Close();
		}
		for (int i = 0; i < variantRects.size(); i++) {
			if (variantRects.get(i).contains(mx, my)) {
				return new ClickAction.SelectVariant(i);
			}
		}
		return new ClickAction.Handled();
	}
}
