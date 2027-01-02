package ice.catrealmwiki.wiki;

import ice.catrealmcore.compat.McGuiCompat;
import ice.catrealmcore.compat.McTextureHandle;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.jspecify.annotations.Nullable;

/**
 * Shared dark-slate and warm-gold UI tokens, geometry primitives, and flat drawing helpers
 * for the in-game CatRealm Wiki components.
 */
final class WikiUi {
	static final int BACKDROP_COLOR = 0xAA080A0E;
	static final int PANEL_BG_COLOR = 0xF512151C;
	static final int SIDEBAR_BG_COLOR = 0xFA141821;
	static final int HEADER_BG_COLOR = 0xFF181D26;
	static final int SURFACE_BG_COLOR = 0xFF1A202B;
	static final int SURFACE_HOVER_COLOR = 0xFF232B3B;
	static final int SURFACE_DEEP_COLOR = 0xFF11151D;
	static final int FLAT_BTN_BG = 0xFF212836;
	static final int FLAT_BTN_HOVER = 0xFF2B3446;
	static final int BORDER_SUBTLE = 0xFF272F3E;
	static final int BORDER_STRONG = 0xFF3E4A60;
	static final int ACCENT_GOLD = 0xFFF5B041;
	static final int ACCENT_GOLD_BG = 0x26F5B041;
	static final int ACCENT_GOLD_TAB_BG = 0x18F5B041;
	static final int TEXT_PRIMARY = 0xFFF2F5FA;
	static final int TEXT_SECONDARY = 0xFFC5D0E2;
	static final int TEXT_MUTED = 0xFF8390A6;
	static final int SCROLLBAR_TRACK = 0x28FFFFFF;
	static final int SCROLLBAR_THUMB = 0x999AA7BE;
	static final int SEEK_TRACK_COLOR = 0x44FFFFFF;
	static final int SCRIM_COLOR = 0x8807090D;

	record Rect(int x, int y, int w, int h) {
		static final Rect EMPTY = new Rect(0, 0, 0, 0);

		boolean contains(double mx, double my) {
			return isInside(mx, my, x, y, w, h);
		}
	}

	private WikiUi() {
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

	static void drawFlatButton(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			Rect rect,
			String label,
			boolean hovered,
			boolean active,
			boolean enabled
	) {
		int bg;
		int border;
		int textCol;
		if (!enabled) {
			bg = 0x881A202B;
			border = BORDER_SUBTLE;
			textCol = 0x668390A6;
		} else if (active) {
			bg = ACCENT_GOLD_BG;
			border = ACCENT_GOLD;
			textCol = ACCENT_GOLD;
		} else if (hovered) {
			bg = FLAT_BTN_HOVER;
			border = BORDER_STRONG;
			textCol = TEXT_PRIMARY;
		} else {
			bg = FLAT_BTN_BG;
			border = BORDER_SUBTLE;
			textCol = TEXT_SECONDARY;
		}
		guiGraphics.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), bg);
		drawBorder(guiGraphics, rect.x(), rect.y(), rect.w(), rect.h(), border);
		guiGraphics.centeredText(font, label, rect.x() + rect.w() / 2, rect.y() + (rect.h() - 8) / 2, textCol);
	}

	static void drawCompactControlButton(
			GuiGraphicsExtractor guiGraphics,
			Font font,
			Rect rect,
			String label,
			boolean highlighted,
			boolean hovered
	) {
		int bg = highlighted ? ACCENT_GOLD_BG : (hovered ? FLAT_BTN_HOVER : FLAT_BTN_BG);
		int border = highlighted ? ACCENT_GOLD : (hovered ? BORDER_STRONG : BORDER_SUBTLE);
		guiGraphics.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), bg);
		drawBorder(guiGraphics, rect.x(), rect.y(), rect.w(), rect.h(), border);
		guiGraphics.centeredText(font, label, rect.x() + rect.w() / 2, rect.y() + 2, highlighted ? ACCENT_GOLD : TEXT_PRIMARY);
	}

	static void blitFittedTexture(
			GuiGraphicsExtractor guiGraphics,
			McTextureHandle texture,
			int srcW,
			int srcH,
			int x,
			int y,
			int w,
			int h
	) {
		int pad = 2;
		int boxW = Math.max(1, w - pad * 2);
		int boxH = Math.max(1, h - pad * 2);
		double scale = Math.min((double) boxW / Math.max(1, srcW), (double) boxH / Math.max(1, srcH));
		int drawW = Math.max(1, (int) Math.round(srcW * scale));
		int drawH = Math.max(1, (int) Math.round(srcH * scale));
		int drawX = x + (w - drawW) / 2;
		int drawY = y + (h - drawH) / 2;
		texture.blit(
				guiGraphics,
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

	static Component trimBoldToWidth(Font font, String text, int maxWidth) {
		Component full = Component.literal(text).withStyle(ChatFormatting.BOLD);
		if (font.width(full) <= maxWidth) {
			return full;
		}
		Component ellipsis = Component.literal("...").withStyle(ChatFormatting.BOLD);
		int ellipsisW = font.width(ellipsis);
		if (text.length() <= 1 || ellipsisW > maxWidth) {
			return ellipsisW <= maxWidth
					? ellipsis
					: Component.literal(text.substring(0, Math.min(1, text.length()))).withStyle(ChatFormatting.BOLD);
		}
		int lo = 1;
		int hi = text.length() - 1;
		int best = 0;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			Component candidate = Component.literal(text.substring(0, mid) + "...").withStyle(ChatFormatting.BOLD);
			if (font.width(candidate) <= maxWidth) {
				best = mid;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		return best > 0
				? Component.literal(text.substring(0, best) + "...").withStyle(ChatFormatting.BOLD)
				: ellipsis;
	}

	static void playClickSound(@Nullable Minecraft minecraft) {
		if (minecraft != null) {
			minecraft.getSoundManager().play(McGuiCompat.uiSound(SoundEvents.UI_BUTTON_CLICK));
		}
	}
}
