package ice.catrealmadditions.emoji.ui;

import cat.realm.gateway.api.Emoji;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.EmojiChatHelper;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.narration.NarrationTrigger;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Floating emoji and sticker picker overlay anchored above the chat bar.
 * Renders visible cells lazily and plays animated GIFs only while hovered.
 */
public final class EmojiPickerPanel implements GuiEventListener, NarratableEntry {
	private static final int BG_COLOR = 0xEA14171D;
	private static final int BORDER_COLOR = 0xFF3A4354;
	private static final int HEADER_BG_COLOR = 0xFF1B202A;
	private static final int TAB_ACTIVE_COLOR = 0xFFF5B041;
	private static final int TAB_HOVER_COLOR = 0x44FFFFFF;
	private static final int CELL_BG_COLOR = 0x55242B38;
	private static final int CELL_HOVER_BG_COLOR = 0x99354055;
	private static final int CELL_HOVER_BORDER = 0xFFF5B041;
	private static final int SCROLLBAR_TRACK = 0x44FFFFFF;
	private static final int SCROLLBAR_THUMB = 0xAA9AA7BE;
	private static final int SCROLLBAR_THUMB_ACTIVE = 0xFFF5B041;

	private static final int HEADER_HEIGHT = 20;
	private static final int SEARCH_ROW_HEIGHT = 20;
	private static final int PADDING = 6;
	private static final int SCROLLBAR_WIDTH = 5;

	private final Font font;
	private final BiConsumer<Emoji, Boolean> onEmojiSelected;
	private final Supplier<String> currentChatInputSupplier;
	private final EditBox searchBox;

	private boolean open;
	private boolean focused;
	private int x;
	private int y;
	private int width;
	private int height;

	private EmojiSyncManager.CategoryTab activeTab = EmojiSyncManager.CategoryTab.EMOJI;
	private List<Emoji> visibleEntries = List.of();
	private int scrollOffset;
	private boolean draggingScrollbar;
	private double dragStartY;
	private int dragStartScroll;

	private long hoveredEmojiId = Long.MIN_VALUE;
	private long hoverStartMs;
	private EmojiSyncManager.@Nullable Snapshot lastSnapshot;

	public EmojiPickerPanel(
			Font font,
			BiConsumer<Emoji, Boolean> onEmojiSelected,
			Supplier<String> currentChatInputSupplier
	) {
		this.font = font;
		this.onEmojiSelected = onEmojiSelected;
		this.currentChatInputSupplier = currentChatInputSupplier;
		this.searchBox = new EditBox(
				font,
				0,
				0,
				120,
				14,
				Component.translatable("gui.catrealm-additions.emoji.search")
		);
		this.searchBox.setMaxLength(64);
		this.searchBox.setBordered(true);
		this.searchBox.setHint(Component.translatable("gui.catrealm-additions.emoji.search_hint")
				.withStyle(ChatFormatting.DARK_GRAY));
		this.searchBox.setResponder(ignored -> {
			scrollOffset = 0;
			refreshEntries();
		});
	}

	public void layout(int screenWidth, int screenHeight) {
		this.width = Math.min(260, Math.max(180, screenWidth - 12));
		this.height = Math.min(220, Math.max(136, screenHeight - 36));
		this.x = Math.max(4, screenWidth - this.width - 4);
		this.y = Math.max(4, screenHeight - 18 - this.height);
		updateSearchBoxBounds();
		clampScroll();
	}

	public boolean isOpen() {
		return open;
	}

	public void setOpen(boolean shouldOpen) {
		if (this.open == shouldOpen) {
			return;
		}
		this.open = shouldOpen;
		this.draggingScrollbar = false;
		if (shouldOpen) {
			if (activeTab == EmojiSyncManager.CategoryTab.RECENT && !EmojiSyncManager.hasRecentEmojis()) {
				activeTab = EmojiSyncManager.CategoryTab.EMOJI;
			} else if (EmojiSyncManager.hasRecentEmojis() && searchBox.getValue().isEmpty()
					&& activeTab == EmojiSyncManager.CategoryTab.EMOJI && lastSnapshot == null) {
				activeTab = EmojiSyncManager.CategoryTab.RECENT;
			}
			searchBox.setFocused(false);
			refreshEntries();
		} else {
			searchBox.setFocused(false);
			hoveredEmojiId = Long.MIN_VALUE;
		}
	}

	public EmojiSyncManager.CategoryTab getActiveTab() {
		return activeTab;
	}

	public void toggleTab(EmojiSyncManager.CategoryTab tab) {
		if (open && activeTab == tab) {
			setOpen(false);
			return;
		}
		activeTab = tab;
		scrollOffset = 0;
		if (!open) {
			open = true;
			draggingScrollbar = false;
			searchBox.setFocused(false);
		}
		refreshEntries();
	}

	public boolean isSearchFocused() {
		return open && searchBox.isFocused();
	}

	public boolean isDraggingScrollbar() {
		return open && draggingScrollbar;
	}

	public void render(GuiGraphicsExtractor guiGraphics) {
		if (!open) {
			return;
		}

		EmojiImageCache.get().processPendingUploads();
		syncEntriesIfSnapshotChanged();

		int mouseX = guiGraphics.mouseX();
		int mouseY = guiGraphics.mouseY();

		// Panel background & border
		guiGraphics.fill(x, y, x + width, y + height, BG_COLOR);
		drawBorder(guiGraphics, x, y, width, height, BORDER_COLOR);

		// Header tabs
		renderHeader(guiGraphics, mouseX, mouseY);

		// Search box & optional clear button
		updateSearchBoxBounds();
		searchBox.extractWidgetRenderState(guiGraphics);
		if (!searchBox.getValue().isEmpty()) {
			int clearX = x + width - PADDING - 14;
			int clearY = y + HEADER_HEIGHT + 3;
			boolean overClear = isInside(mouseX, mouseY, clearX, clearY, 14, 14);
			guiGraphics.fill(clearX, clearY, clearX + 14, clearY + 14, overClear ? 0x66FFFFFF : 0x33FFFFFF);
			guiGraphics.centeredText(font, Component.literal("×"), clearX + 7, clearY + 3, 0xFFE6EBF5);
		}

		// Grid content
		renderGrid(guiGraphics, mouseX, mouseY);
	}

	private void renderHeader(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
		guiGraphics.fill(x + 1, y + 1, x + width - 1, y + HEADER_HEIGHT, HEADER_BG_COLOR);
		guiGraphics.fill(x + 1, y + HEADER_HEIGHT, x + width - 1, y + HEADER_HEIGHT + 1, BORDER_COLOR);

		EmojiSyncManager.CategoryTab[] tabs = EmojiSyncManager.CategoryTab.values();
		int tabWidth = (width - 2) / tabs.length;
		EmojiSyncManager.Snapshot snapshot = EmojiSyncManager.getSnapshot();

		for (int i = 0; i < tabs.length; i++) {
			EmojiSyncManager.CategoryTab tab = tabs[i];
			int tabX = x + 1 + i * tabWidth;
			int tabW = (i == tabs.length - 1) ? (x + width - 1 - tabX) : tabWidth;
			boolean active = (tab == activeTab);
			boolean hovered = isInside(mouseX, mouseY, tabX, y + 1, tabW, HEADER_HEIGHT - 1);

			if (hovered && !active) {
				guiGraphics.fill(tabX, y + 1, tabX + tabW, y + HEADER_HEIGHT, TAB_HOVER_COLOR);
			}

			Component label = tabLabel(tab, snapshot);
			int textColor = active ? TAB_ACTIVE_COLOR : (hovered ? 0xFFFFFFFF : 0xFFB5BFCE);
			guiGraphics.centeredText(font, label, tabX + tabW / 2, y + 6, textColor);

			if (active) {
				guiGraphics.fill(tabX + 4, y + HEADER_HEIGHT - 2, tabX + tabW - 4, y + HEADER_HEIGHT, TAB_ACTIVE_COLOR);
			}
		}
	}

	private void renderGrid(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
		GridLayout grid = gridLayout();

		if (visibleEntries.isEmpty()) {
			hoveredEmojiId = Long.MIN_VALUE;
			renderEmptyState(guiGraphics, grid, mouseX, mouseY);
			return;
		}

		int cellSize = grid.cellSize();
		int gap = grid.gap();
		int cols = grid.cols();
		int rowHeight = grid.rowHeight();
		int totalRows = grid.totalRows(visibleEntries.size());
		int contentHeight = grid.contentHeight(visibleEntries.size());
		int maxScroll = grid.maxScroll(visibleEntries.size());
		scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);

		int firstRow = Math.max(0, scrollOffset / rowHeight);
		int lastRow = Math.min(totalRows - 1, (scrollOffset + grid.height()) / rowHeight);
		int prefetchLastRow = Math.min(totalRows - 1, lastRow + 1);

		Emoji hoveredEmoji = null;
		boolean mouseInGrid = isInside(mouseX, mouseY, grid.x(), grid.y(), grid.width(), grid.height());
		boolean allowHoverAnim = CatRealmConfig.get().emojiSync.animateGifOnHover;
		EmojiImageCache cache = EmojiImageCache.get();

		guiGraphics.enableScissor(grid.x(), grid.y(), grid.x() + grid.width(), grid.y() + grid.height());
		try {
			for (int row = firstRow; row <= prefetchLastRow; row++) {
				int drawY = grid.y() + row * rowHeight - scrollOffset;
				for (int col = 0; col < cols; col++) {
					int index = row * cols + col;
					if (index >= visibleEntries.size()) {
						break;
					}
					Emoji emoji = visibleEntries.get(index);
					EmojiImageCache.StaticTexture staticTex = cache.getOrRequestStatic(emoji);
					if (row > lastRow) {
						continue;
					}

					int drawX = grid.x() + col * (cellSize + gap);
					boolean cellHovered = mouseInGrid && isInside(mouseX, mouseY, drawX, drawY, cellSize, cellSize);
					if (cellHovered) {
						hoveredEmoji = emoji;
					}

					guiGraphics.fill(
							drawX,
							drawY,
							drawX + cellSize,
							drawY + cellSize,
							cellHovered ? CELL_HOVER_BG_COLOR : CELL_BG_COLOR
					);
					if (cellHovered) {
						drawBorder(guiGraphics, drawX, drawY, cellSize, cellSize, CELL_HOVER_BORDER);
					}

					int innerPad = 3;
					int boxX = drawX + innerPad;
					int boxY = drawY + innerPad;
					int boxSize = cellSize - innerPad * 2;

					boolean drewAnimated = false;
					if (cellHovered && allowHoverAnim && emoji.animation() != null) {
						if (hoveredEmojiId != emoji.id()) {
							hoveredEmojiId = emoji.id();
							hoverStartMs = System.currentTimeMillis();
						}
						EmojiImageCache.AnimatedTexture animTex = cache.getOrRequestAnimation(emoji);
						if (animTex != null) {
							long elapsed = System.currentTimeMillis() - hoverStartMs;
							int frameIdx = animTex.frameIndexAt(elapsed);
							int fCol = frameIdx % animTex.cols();
							int fRow = frameIdx / animTex.cols();
							float u0 = fCol / (float) animTex.cols();
							float u1 = (fCol + 1) / (float) animTex.cols();
							float v0 = fRow / (float) animTex.rows();
							float v1 = (fRow + 1) / (float) animTex.rows();
							drawAspectFit(
									guiGraphics,
									animTex.resources().textureView(),
									animTex.resources().sampler(),
									boxX,
									boxY,
									boxSize,
									animTex.frameWidth(),
									animTex.frameHeight(),
									u0,
									u1,
									v0,
									v1
							);
							drewAnimated = true;
						}
					}

					if (!drewAnimated) {
						if (staticTex != null) {
							drawAspectFit(
									guiGraphics,
									staticTex.resources().textureView(),
									staticTex.resources().sampler(),
									boxX,
									boxY,
									boxSize,
									staticTex.width(),
									staticTex.height(),
									0f,
									1f,
									0f,
									1f
							);
						} else {
							String placeholder = cache.isStaticFailed(emoji.id()) ? "!" : "...";
							int color = cache.isStaticFailed(emoji.id()) ? 0xFFE57373 : 0xFF7D8798;
							guiGraphics.centeredText(
									font,
									Component.literal(placeholder),
									drawX + cellSize / 2,
									drawY + (cellSize - 8) / 2,
									color
							);
						}
					}

					// Tiny indicator dot for animated emojis when not hovered
					if (emoji.animation() != null) {
						guiGraphics.fill(drawX + cellSize - 5, drawY + 2, drawX + cellSize - 2, drawY + 5, 0xCC58D68D);
					}
				}
			}
		} finally {
			guiGraphics.disableScissor();
		}

		if (hoveredEmoji == null) {
			hoveredEmojiId = Long.MIN_VALUE;
		} else {
			if (hoveredEmojiId != hoveredEmoji.id()) {
				hoveredEmojiId = hoveredEmoji.id();
				hoverStartMs = System.currentTimeMillis();
			}
			renderEmojiTooltip(guiGraphics, hoveredEmoji, mouseX, mouseY);
		}

		// Scrollbar
		if (maxScroll > 0) {
			int trackX = x + width - PADDING - SCROLLBAR_WIDTH + 2;
			guiGraphics.fill(trackX, grid.y(), trackX + SCROLLBAR_WIDTH, grid.y() + grid.height(), SCROLLBAR_TRACK);
			int thumbH = Math.max(18, (int) ((long) grid.height() * grid.height() / Math.max(1, contentHeight)));
			int thumbY = grid.y() + (int) ((long) (grid.height() - thumbH) * scrollOffset / maxScroll);
			boolean overThumb = draggingScrollbar || isInside(mouseX, mouseY, trackX - 1, thumbY, SCROLLBAR_WIDTH + 2, thumbH);
			guiGraphics.fill(
					trackX,
					thumbY,
					trackX + SCROLLBAR_WIDTH,
					thumbY + thumbH,
					overThumb ? SCROLLBAR_THUMB_ACTIVE : SCROLLBAR_THUMB
			);
		}
	}

	private void renderEmptyState(
			GuiGraphicsExtractor guiGraphics,
			GridLayout grid,
			int mouseX,
			int mouseY
	) {
		int centerX = grid.x() + grid.width() / 2;
		int centerY = grid.y() + grid.height() / 2 - 10;

		CatRealmGatewayBridge.SyncState state = CatRealmGatewayBridge.getEmojisState();
		Component message;
		boolean showRetry = false;

		if (state == CatRealmGatewayBridge.SyncState.LOADING) {
			message = Component.translatable("gui.catrealm-additions.emoji.loading");
		} else if (state == CatRealmGatewayBridge.SyncState.UNSUPPORTED) {
			message = Component.translatable("gui.catrealm-additions.emoji.unsupported");
		} else if (state == CatRealmGatewayBridge.SyncState.FAILED) {
			message = Component.translatable("gui.catrealm-additions.emoji.failed");
			showRetry = CatRealmGatewayBridge.isGatewayReady();
		} else if (!searchBox.getValue().isBlank()) {
			message = Component.translatable("gui.catrealm-additions.emoji.no_results");
		} else if (activeTab == EmojiSyncManager.CategoryTab.RECENT) {
			message = Component.translatable("gui.catrealm-additions.emoji.no_recent");
		} else if (state == CatRealmGatewayBridge.SyncState.LOADED && activeTab == EmojiSyncManager.CategoryTab.STICKER) {
			message = Component.translatable("gui.catrealm-additions.emoji.no_stickers");
		} else if (state == CatRealmGatewayBridge.SyncState.LOADED && activeTab == EmojiSyncManager.CategoryTab.EMOJI) {
			message = Component.translatable("gui.catrealm-additions.emoji.no_emojis");
		} else {
			message = Component.translatable("gui.catrealm-additions.emoji.empty");
			showRetry = CatRealmGatewayBridge.isGatewayReady();
		}

		guiGraphics.centeredText(font, message, centerX, centerY, 0xFFB0BACB);

		if (showRetry) {
			Rect retry = retryButtonRect(grid);
			boolean hovered = isInside(mouseX, mouseY, retry.x(), retry.y(), retry.w(), retry.h());
			guiGraphics.fill(retry.x(), retry.y(), retry.x() + retry.w(), retry.y() + retry.h(), hovered ? 0xFF3E4B63 : 0xFF2B3445);
			drawBorder(guiGraphics, retry.x(), retry.y(), retry.w(), retry.h(), hovered ? TAB_ACTIVE_COLOR : BORDER_COLOR);
			guiGraphics.centeredText(
					font,
					Component.translatable("gui.catrealm-additions.emoji.retry"),
					centerX,
					retry.y() + 4,
					0xFFFFFFFF
			);
		}
	}

	private void renderEmojiTooltip(GuiGraphicsExtractor guiGraphics, Emoji emoji, int mouseX, int mouseY) {
		List<Component> lines = new ArrayList<>(4);
		lines.add(Component.literal(emoji.name()).withStyle(ChatFormatting.GOLD));

		Component typeLabel = emoji.sticker()
				? Component.translatable("gui.catrealm-additions.emoji.type.sticker")
				: Component.translatable("gui.catrealm-additions.emoji.type.emoji");
		if (emoji.animation() != null) {
			lines.add(Component.empty()
					.append(typeLabel.copy().withStyle(ChatFormatting.GRAY))
					.append(Component.literal(" "))
					.append(Component.translatable("gui.catrealm-additions.emoji.type.animated")
							.withStyle(ChatFormatting.GREEN)));
		} else {
			lines.add(typeLabel.copy().withStyle(ChatFormatting.GRAY));
		}

		if (!emoji.tags().isBlank()) {
			lines.add(Component.literal(emoji.tags()).withStyle(ChatFormatting.DARK_GRAY));
		}

		boolean directSend = EmojiChatHelper.isDirectSendInput(
				currentChatInputSupplier.get(),
				CatRealmConfig.get().emojiSync.keepChannelPrefix
		);
		Component hint = directSend
				? Component.translatable("gui.catrealm-additions.emoji.hint.send")
				: Component.translatable("gui.catrealm-additions.emoji.hint.insert");
		lines.add(hint.copy().withStyle(ChatFormatting.AQUA));

		guiGraphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!open || !isMouseOver(event.x(), event.y())) {
			return false;
		}

		double mx = event.x();
		double my = event.y();

		// Header tabs
		if (my >= y + 1 && my <= y + HEADER_HEIGHT) {
			EmojiSyncManager.CategoryTab[] tabs = EmojiSyncManager.CategoryTab.values();
			int tabWidth = (width - 2) / tabs.length;
			int idx = Math.clamp((int) ((mx - (x + 1)) / Math.max(1, tabWidth)), 0, tabs.length - 1);
			if (tabs[idx] != activeTab) {
				activeTab = tabs[idx];
				scrollOffset = 0;
				refreshEntries();
			}
			searchBox.setFocused(false);
			return true;
		}

		// Clear search button
		if (!searchBox.getValue().isEmpty()) {
			int clearX = x + width - PADDING - 14;
			int clearY = y + HEADER_HEIGHT + 3;
			if (isInside(mx, my, clearX, clearY, 14, 14)) {
				searchBox.setValue("");
				searchBox.setFocused(true);
				return true;
			}
		}

		// Search box click
		if (searchBox.isMouseOver(mx, my)) {
			searchBox.setFocused(true);
			searchBox.mouseClicked(event, doubleClick);
			return true;
		}
		searchBox.setFocused(false);

		GridLayout grid = gridLayout();

		// Empty state retry button
		if (visibleEntries.isEmpty()) {
			if (CatRealmGatewayBridge.isGatewayReady()) {
				Rect retry = retryButtonRect(grid);
				if (isInside(mx, my, retry.x(), retry.y(), retry.w(), retry.h())) {
					CatRealmGatewayBridge.requestEmojis();
					return true;
				}
			}
			return true;
		}

		// Scrollbar click/drag
		int maxScroll = grid.maxScroll(visibleEntries.size());
		if (maxScroll > 0) {
			int trackX = x + width - PADDING - SCROLLBAR_WIDTH + 2;
			if (isInside(mx, my, trackX - 2, grid.y(), SCROLLBAR_WIDTH + 4, grid.height())) {
				draggingScrollbar = true;
				dragStartY = my;
				dragStartScroll = scrollOffset;
				return true;
			}
		}

		// Emoji cell click
		if (event.isLeftMouse() && isInside(mx, my, grid.x(), grid.y(), grid.width(), grid.height())) {
			Emoji clicked = findEmojiAt(grid, mx, my);
			if (clicked != null) {
				onEmojiSelected.accept(clicked, event.hasShiftDown());
				return true;
			}
		}

		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingScrollbar) {
			draggingScrollbar = false;
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (!open || !draggingScrollbar) {
			return false;
		}
		int maxScroll = computeMaxScroll();
		if (maxScroll <= 0) {
			return true;
		}
		int gridH = gridHeight();
		int contentH = gridH + maxScroll;
		int thumbH = Math.max(18, (int) ((long) gridH * gridH / Math.max(1, contentH)));
		int usableTrack = Math.max(1, gridH - thumbH);
		double deltaY = event.y() - dragStartY;
		scrollOffset = Math.clamp(dragStartScroll + (int) Math.round(deltaY * maxScroll / usableTrack), 0, maxScroll);
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!open || !isMouseOver(mouseX, mouseY)) {
			return false;
		}
		int step = currentCellSize() / 2 + 6;
		scrollOffset = Math.clamp(scrollOffset - (int) Math.round(verticalAmount * step), 0, computeMaxScroll());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!open) {
			return false;
		}
		if (event.isEscape()) {
			setOpen(false);
			return true;
		}
		if (searchBox.isFocused()) {
			return searchBox.keyPressed(event);
		}
		return false;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (open && searchBox.isFocused()) {
			return searchBox.charTyped(event);
		}
		return false;
	}

	@Override
	public boolean preeditUpdated(PreeditEvent event) {
		if (open && searchBox.isFocused()) {
			return searchBox.preeditUpdated(event);
		}
		return false;
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		return open && isInside(mouseX, mouseY, x, y, width, height);
	}

	@Override
	public void setFocused(boolean focused) {
		this.focused = focused;
		if (!focused) {
			searchBox.setFocused(false);
		}
	}

	@Override
	public boolean isFocused() {
		return focused;
	}

	@Override
	public NarrationPriority narrationPriority(NarrationTrigger trigger) {
		return NarrationPriority.NONE;
	}

	@Override
	public void updateNarration(NarrationElementOutput output) {
		// No extra narration required
	}

	private void syncEntriesIfSnapshotChanged() {
		EmojiSyncManager.Snapshot snapshot = EmojiSyncManager.getSnapshot();
		if (snapshot != lastSnapshot) {
			lastSnapshot = snapshot;
			refreshEntries();
		}
	}

	private void refreshEntries() {
		visibleEntries = EmojiSyncManager.query(activeTab, searchBox.getValue());
		clampScroll();
	}

	private void updateSearchBoxBounds() {
		int clearReserve = searchBox.getValue().isEmpty() ? 0 : 16;
		searchBox.setX(x + PADDING);
		searchBox.setY(y + HEADER_HEIGHT + 3);
		searchBox.setWidth(Math.max(40, width - PADDING * 2 - clearReserve));
	}

	private int gridHeight() {
		return Math.max(40, height - HEADER_HEIGHT - SEARCH_ROW_HEIGHT - PADDING - 4);
	}

	private int currentCellSize() {
		return activeTab == EmojiSyncManager.CategoryTab.STICKER ? 52 : 30;
	}

	private GridLayout gridLayout() {
		int gx = x + PADDING;
		int gy = y + HEADER_HEIGHT + SEARCH_ROW_HEIGHT + 3;
		int gw = Math.max(40, width - PADDING * 2 - SCROLLBAR_WIDTH - 2);
		int gh = gridHeight();
		int cellSize = currentCellSize();
		int gap = 4;
		int cols = Math.max(1, (gw + gap) / (cellSize + gap));
		return new GridLayout(gx, gy, gw, gh, cellSize, gap, cols);
	}

	private static Rect retryButtonRect(GridLayout grid) {
		int btnW = 68;
		int btnH = 16;
		int centerX = grid.x() + grid.width() / 2;
		int centerY = grid.y() + grid.height() / 2 - 10;
		return new Rect(centerX - btnW / 2, centerY + 16, btnW, btnH);
	}

	private int computeMaxScroll() {
		return gridLayout().maxScroll(visibleEntries.size());
	}

	private void clampScroll() {
		scrollOffset = Math.clamp(scrollOffset, 0, computeMaxScroll());
	}

	private @Nullable Emoji findEmojiAt(GridLayout grid, double mx, double my) {
		int relX = (int) (mx - grid.x());
		int relY = (int) (my - grid.y()) + scrollOffset;
		if (relX < 0 || relY < 0) {
			return null;
		}
		int stride = grid.rowHeight();
		int col = relX / stride;
		int row = relY / stride;
		if (col >= grid.cols() || (relX % stride) >= grid.cellSize() || (relY % stride) >= grid.cellSize()) {
			return null;
		}
		int index = row * grid.cols() + col;
		if (index < 0 || index >= visibleEntries.size()) {
			return null;
		}
		return visibleEntries.get(index);
	}

	private record GridLayout(int x, int y, int width, int height, int cellSize, int gap, int cols) {
		int rowHeight() {
			return cellSize + gap;
		}

		int totalRows(int count) {
			return (count + cols - 1) / cols;
		}

		int contentHeight(int count) {
			return count <= 0 ? 0 : totalRows(count) * rowHeight() - gap;
		}

		int maxScroll(int count) {
			return Math.max(0, contentHeight(count) - height);
		}
	}

	private record Rect(int x, int y, int w, int h) {
	}

	private static Component tabLabel(EmojiSyncManager.CategoryTab tab, EmojiSyncManager.Snapshot snapshot) {
		return switch (tab) {
			case RECENT -> Component.translatable("gui.catrealm-additions.emoji.tab.recent");
			case EMOJI -> Component.translatable("gui.catrealm-additions.emoji.tab.emoji", snapshot.emojiCount());
			case STICKER -> Component.translatable("gui.catrealm-additions.emoji.tab.sticker", snapshot.stickerCount());
		};
	}

	private static void drawAspectFit(
			GuiGraphicsExtractor guiGraphics,
			com.mojang.renderpearl.api.textures.GpuTextureView view,
			com.mojang.renderpearl.api.textures.GpuSampler sampler,
			int boxX,
			int boxY,
			int boxSize,
			int srcWidth,
			int srcHeight,
			float u0,
			float u1,
			float v0,
			float v1
	) {
		int drawW = boxSize;
		int drawH = boxSize;
		if (srcWidth > 0 && srcHeight > 0 && srcWidth != srcHeight) {
			if (srcWidth > srcHeight) {
				drawH = Math.max(1, Math.round((float) boxSize * srcHeight / srcWidth));
			} else {
				drawW = Math.max(1, Math.round((float) boxSize * srcWidth / srcHeight));
			}
		}
		int x0 = boxX + (boxSize - drawW) / 2;
		int y0 = boxY + (boxSize - drawH) / 2;
		guiGraphics.blit(view, sampler, x0, y0, x0 + drawW, y0 + drawH, u0, u1, v0, v1);
	}

	private static void drawBorder(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int color) {
		guiGraphics.fill(x, y, x + w, y + 1, color);
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color);
		guiGraphics.fill(x, y + 1, x + 1, y + h - 1, color);
		guiGraphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	private static boolean isInside(double px, double py, int rx, int ry, int rw, int rh) {
		return px >= rx && px < rx + rw && py >= ry && py < ry + rh;
	}
}
