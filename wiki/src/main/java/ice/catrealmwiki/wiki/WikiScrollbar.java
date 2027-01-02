package ice.catrealmwiki.wiki;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Reusable vertical scrollbar state, metric computation, rendering, and drag/wheel controller
 * shared across Wiki scrollable panels.
 */
final class WikiScrollbar {
	private static final int HOVER_THUMB_COLOR = 0xDDCCD7EA;

	private final int trackWidth;
	private final int minThumbHeight;

	private int offset;
	private int maxScroll;
	private boolean dragging;
	private double grabOffsetY;

	private int trackX;
	private int trackY;
	private int trackH;
	private int thumbY;
	private int thumbH;

	WikiScrollbar(int trackWidth, int minThumbHeight) {
		this.trackWidth = trackWidth;
		this.minThumbHeight = minThumbHeight;
	}

	int offset() {
		return this.offset;
	}

	int maxScroll() {
		return this.maxScroll;
	}

	boolean isScrollable() {
		return this.maxScroll > 0;
	}

	boolean isDragging() {
		return this.dragging;
	}

	void reset() {
		this.offset = 0;
		this.dragging = false;
	}

	void stopDragging() {
		this.dragging = false;
	}

	void setOffset(int offset) {
		this.offset = Math.clamp(offset, 0, this.maxScroll);
	}

	void updateBounds(int totalContentHeight, int viewportHeight) {
		this.maxScroll = Math.max(0, totalContentHeight - viewportHeight);
		this.offset = Math.clamp(this.offset, 0, this.maxScroll);
	}

	void updateMetrics(int trackX, int trackY, int trackH, int viewportHeight) {
		if (this.maxScroll <= 0 || trackH <= 0) {
			this.trackH = 0;
			return;
		}
		int totalH = viewportHeight + this.maxScroll;
		this.trackX = trackX;
		this.trackY = trackY;
		this.trackH = Math.max(1, trackH);
		this.thumbH = Math.max(this.minThumbHeight, (int) ((long) this.trackH * viewportHeight / Math.max(1, totalH)));
		int travel = Math.max(1, this.trackH - this.thumbH);
		this.thumbY = this.trackY + (int) ((long) travel * this.offset / this.maxScroll);
	}

	void render(GuiGraphicsExtractor guiGraphics, int trackX, int trackY, int trackH, int viewportHeight, int mx, int my) {
		updateMetrics(trackX, trackY, trackH, viewportHeight);
		if (this.maxScroll <= 0 || this.trackH <= 0) {
			return;
		}
		boolean overTrack = this.dragging || isOverTrack(mx, my);
		guiGraphics.fill(this.trackX, this.trackY, this.trackX + this.trackWidth, this.trackY + this.trackH, WikiUi.SCROLLBAR_TRACK);
		int thumbColor = this.dragging ? WikiUi.ACCENT_GOLD : (overTrack ? HOVER_THUMB_COLOR : WikiUi.SCROLLBAR_THUMB);
		guiGraphics.fill(this.trackX, this.thumbY, this.trackX + this.trackWidth, this.thumbY + this.thumbH, thumbColor);
	}

	boolean mouseClicked(double mx, double my) {
		if (this.maxScroll <= 0 || this.trackH <= 0 || !isOverTrack(mx, my)) {
			return false;
		}
		this.dragging = true;
		if (my >= this.thumbY && my < this.thumbY + this.thumbH) {
			this.grabOffsetY = my - this.thumbY;
		} else {
			this.grabOffsetY = this.thumbH * 0.5;
			updateOffsetFromMouseY(my);
		}
		return true;
	}

	boolean mouseDragged(double mouseY) {
		if (!this.dragging) {
			return false;
		}
		updateOffsetFromMouseY(mouseY);
		return true;
	}

	boolean mouseReleased() {
		if (!this.dragging) {
			return false;
		}
		this.dragging = false;
		return true;
	}

	boolean scrollByWheel(double verticalAmount, int pixelsPerStep) {
		if (this.maxScroll <= 0) {
			return false;
		}
		this.offset = Math.clamp(this.offset - (int) Math.round(verticalAmount * pixelsPerStep), 0, this.maxScroll);
		return true;
	}

	private boolean isOverTrack(double mx, double my) {
		return WikiUi.isInside(mx, my, this.trackX - 3, this.trackY, this.trackWidth + 6, this.trackH);
	}

	private void updateOffsetFromMouseY(double mouseY) {
		if (this.maxScroll <= 0 || this.trackH <= 0) {
			return;
		}
		int travel = Math.max(1, this.trackH - this.thumbH);
		double fraction = Math.clamp((mouseY - this.grabOffsetY - this.trackY) / (double) travel, 0.0, 1.0);
		this.offset = Math.clamp((int) Math.round(fraction * this.maxScroll), 0, this.maxScroll);
	}
}
