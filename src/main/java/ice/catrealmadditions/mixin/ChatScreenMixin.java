package ice.catrealmadditions.mixin;

import cat.realm.gateway.api.Emoji;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.EmojiChatDispatcher;
import ice.catrealmadditions.emoji.EmojiChatHelper;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.emoji.ui.EmojiPickerPanel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Adds CatRealm sticker & emoji icon buttons, floating picker overlay, and automatic
 * split-sending for mixed text + Discord emoji/sticker chat messages.
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {
	@Unique
	private static final int ICON_SIZE = 10;
	@Unique
	private static final int ICON_BUTTON_SIZE = 12;
	@Unique
	private static final int ICON_BUTTON_GAP = 2;
	@Unique
	private static final int ICON_COLOR_IDLE = 0xFFA8A8A8;
	@Unique
	private static final int ICON_COLOR_ACTIVE = 0xFFFFFFFF;

	/**
	 * 10x10 pixel-art sticker icon (rounded square smiling sticker with peeled bottom-right corner).
	 */
	@Unique
	private static final String[] STICKER_ICON = {
			".########.",
			"##########",
			"##.#..#.##",
			"##.#..#.##",
			"##########",
			"##.####.##",
			"###....###",
			"#######..#",
			"######.#.#",
			".#####..#."
	};

	/**
	 * 10x10 pixel-art emoji icon (round smiling face).
	 */
	@Unique
	private static final String[] EMOJI_ICON = {
			"..######..",
			".########.",
			"##########",
			"##.#..#.##",
			"##.#..#.##",
			"##########",
			"##.####.##",
			"###....###",
			".########.",
			"..######.."
	};

	@Shadow
	protected EditBox input;

	@Shadow
	public abstract void handleChatInput(String message, boolean addToRecentChat);

	@Shadow
	public abstract String normalizeChatMessage(String message);

	@Unique
	private @Nullable EmojiPickerPanel catrealmadditions$picker;

	@Unique
	private int catrealmadditions$stickerBtnX;

	@Unique
	private int catrealmadditions$emojiBtnX;

	@Unique
	private int catrealmadditions$btnY;

	protected ChatScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void catrealmadditions$onInit(CallbackInfo ci) {
		if (!EmojiSyncManager.shouldShowChatButton()) {
			catrealmadditions$picker = null;
			return;
		}

		catrealmadditions$emojiBtnX = this.width - ICON_BUTTON_SIZE - 3;
		catrealmadditions$stickerBtnX = catrealmadditions$emojiBtnX - ICON_BUTTON_SIZE - ICON_BUTTON_GAP;
		catrealmadditions$btnY = this.height - 14;

		this.input.setWidth(Math.max(40, catrealmadditions$stickerBtnX - 8));

		if (catrealmadditions$picker == null) {
			catrealmadditions$picker = new EmojiPickerPanel(
					this.font,
					this::catrealmadditions$onEmojiSelected,
					() -> this.input.getValue()
			);
		}
		catrealmadditions$picker.layout(this.width, this.height);
		this.addWidget(catrealmadditions$picker);
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void catrealmadditions$onExtractRenderState(GuiGraphicsExtractor guiGraphics, CallbackInfo ci) {
		if (catrealmadditions$picker == null || !EmojiSyncManager.shouldShowChatButton()) {
			return;
		}

		guiGraphics.nextStratum();
		int mouseX = guiGraphics.mouseX();
		int mouseY = guiGraphics.mouseY();
		boolean open = catrealmadditions$picker.isOpen();
		EmojiSyncManager.CategoryTab activeTab = catrealmadditions$picker.getActiveTab();

		boolean hoverSticker = catrealmadditions$isOverStickerButton(mouseX, mouseY);
		boolean activeSticker = open && activeTab == EmojiSyncManager.CategoryTab.STICKER;
		int stickerColor = (hoverSticker || activeSticker) ? ICON_COLOR_ACTIVE : ICON_COLOR_IDLE;
		catrealmadditions$drawPixelIcon(
				guiGraphics,
				STICKER_ICON,
				catrealmadditions$stickerBtnX + 1,
				catrealmadditions$btnY + 1,
				stickerColor
		);

		boolean hoverEmoji = catrealmadditions$isOverEmojiButton(mouseX, mouseY);
		boolean activeEmoji = open && activeTab != EmojiSyncManager.CategoryTab.STICKER;
		int emojiColor = (hoverEmoji || activeEmoji) ? ICON_COLOR_ACTIVE : ICON_COLOR_IDLE;
		catrealmadditions$drawPixelIcon(
				guiGraphics,
				EMOJI_ICON,
				catrealmadditions$emojiBtnX + 1,
				catrealmadditions$btnY + 1,
				emojiColor
		);

		if (hoverSticker) {
			guiGraphics.setTooltipForNextFrame(
					this.font,
					Component.translatable("gui.catrealm-additions.emoji.button.sticker"),
					mouseX,
					mouseY
			);
		} else if (hoverEmoji) {
			guiGraphics.setTooltipForNextFrame(
					this.font,
					Component.translatable("gui.catrealm-additions.emoji.button.emoji"),
					mouseX,
					mouseY
			);
		}

		catrealmadditions$picker.render(guiGraphics);
	}

	@Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onHandleChatInput(String message, boolean addToRecentChat, CallbackInfo ci) {
		if (!EmojiSyncManager.shouldShowChatButton()) {
			return;
		}
		String normalized = this.normalizeChatMessage(message);
		if (normalized.isEmpty()) {
			return;
		}
		List<String> segments = EmojiChatHelper.splitMessageForCatRealm(normalized);
		if (segments.size() <= 1) {
			return;
		}

		if (addToRecentChat) {
			this.minecraft.gui.hud.getChat().addRecentChat(normalized);
		}
		EmojiChatDispatcher.sendSequentially(segments);
		ci.cancel();
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onMouseClicked(
			MouseButtonEvent event,
			boolean doubleClick,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (catrealmadditions$picker == null || !EmojiSyncManager.shouldShowChatButton()) {
			return;
		}

		if (event.isLeftMouse() && catrealmadditions$isOverStickerButton(event.x(), event.y())) {
			catrealmadditions$picker.toggleTab(EmojiSyncManager.CategoryTab.STICKER);
			if (!catrealmadditions$picker.isOpen()) {
				this.setFocused(this.input);
			}
			cir.setReturnValue(true);
			return;
		}

		if (event.isLeftMouse() && catrealmadditions$isOverEmojiButton(event.x(), event.y())) {
			catrealmadditions$picker.toggleTab(EmojiSyncManager.CategoryTab.EMOJI);
			if (!catrealmadditions$picker.isOpen()) {
				this.setFocused(this.input);
			}
			cir.setReturnValue(true);
			return;
		}

		if (catrealmadditions$picker.isOpen()) {
			if (catrealmadditions$picker.isMouseOver(event.x(), event.y())) {
				boolean handled = catrealmadditions$picker.mouseClicked(event, doubleClick);
				if (catrealmadditions$picker.isSearchFocused() || catrealmadditions$picker.isDraggingScrollbar()) {
					this.setFocused(catrealmadditions$picker);
					if (catrealmadditions$picker.isDraggingScrollbar()) {
						this.setDragging(true);
					}
				} else {
					this.setFocused(this.input);
				}
				if (handled) {
					cir.setReturnValue(true);
				}
				return;
			}
			catrealmadditions$picker.setOpen(false);
			this.setFocused(this.input);
		}
	}

	@Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onMouseScrolled(
			double mouseX,
			double mouseY,
			double horizontalAmount,
			double verticalAmount,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (catrealmadditions$picker != null
				&& catrealmadditions$picker.isOpen()
				&& catrealmadditions$picker.isMouseOver(mouseX, mouseY)) {
			catrealmadditions$picker.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
		if (catrealmadditions$picker == null || !catrealmadditions$picker.isOpen()) {
			return;
		}
		if (event.isEscape()) {
			catrealmadditions$picker.setOpen(false);
			this.setFocused(this.input);
			cir.setReturnValue(true);
			return;
		}
		if (catrealmadditions$picker.isSearchFocused()) {
			if (catrealmadditions$picker.keyPressed(event)) {
				cir.setReturnValue(true);
			}
		}
	}

	@Inject(method = "handleComponentClicked", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onHandleComponentClicked(
			Style style,
			boolean insertionMode,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (insertionMode || this.minecraft == null) {
			return;
		}
		if (style.getClickEvent() instanceof ClickEvent.Custom custom
				&& ChatLinkService.handleCustomClick(custom, this.minecraft, this)) {
			cir.setReturnValue(true);
			return;
		}
		if (style.getClickEvent() instanceof ClickEvent.RunCommand run
				&& ChatLinkService.handleDirectCommandClick(run, this.minecraft)) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void catrealmadditions$onRemoved(CallbackInfo ci) {
		if (catrealmadditions$picker != null) {
			catrealmadditions$picker.setOpen(false);
		}
	}

	@Unique
	private void catrealmadditions$onEmojiSelected(Emoji emoji, boolean shiftDown) {
		CatRealmConfig.EmojiSyncConfig config = CatRealmConfig.get().emojiSync;
		String currentInput = this.input.getValue();
		EmojiChatHelper.ChatAction action = EmojiChatHelper.resolveClickAction(
				currentInput,
				emoji,
				shiftDown,
				config.keepChannelPrefix
		);

		EmojiSyncManager.recordUsage(emoji.id());

		if (action.type() == EmojiChatHelper.ActionType.SEND_IMMEDIATELY) {
			this.handleChatInput(action.text(), true);
			if (catrealmadditions$picker != null) {
				catrealmadditions$picker.setOpen(false);
			}
			if (config.closeChatAfterSend) {
				this.input.setValue("");
				this.onClose();
			} else {
				this.input.setValue("");
				this.setFocused(this.input);
			}
			return;
		}

		String insertText = action.text();
		int cursor = this.input.getCursorPosition();
		if (cursor > 0 && cursor <= currentInput.length()) {
			char prev = currentInput.charAt(cursor - 1);
			if (!Character.isWhitespace(prev) && !EmojiChatHelper.isChannelPrefix(prev)) {
				insertText = " " + insertText;
			}
		}
		this.input.insertText(insertText);
		if (catrealmadditions$picker != null) {
			catrealmadditions$picker.setOpen(false);
		}
		this.setFocused(this.input);
	}

	@Unique
	private static void catrealmadditions$drawPixelIcon(
			GuiGraphicsExtractor guiGraphics,
			String[] bitmap,
			int originX,
			int originY,
			int color
	) {
		for (int row = 0; row < bitmap.length; row++) {
			String line = bitmap[row];
			int runStart = -1;
			for (int col = 0; col <= line.length(); col++) {
				boolean filled = col < line.length() && line.charAt(col) == '#';
				if (filled && runStart == -1) {
					runStart = col;
				} else if (!filled && runStart != -1) {
					guiGraphics.fill(originX + runStart, originY + row, originX + col, originY + row + 1, color);
					runStart = -1;
				}
			}
		}
	}

	@Unique
	private boolean catrealmadditions$isOverStickerButton(double mx, double my) {
		return mx >= catrealmadditions$stickerBtnX
				&& mx < catrealmadditions$stickerBtnX + ICON_BUTTON_SIZE
				&& my >= catrealmadditions$btnY
				&& my < catrealmadditions$btnY + ICON_BUTTON_SIZE;
	}

	@Unique
	private boolean catrealmadditions$isOverEmojiButton(double mx, double my) {
		return mx >= catrealmadditions$emojiBtnX
				&& mx < catrealmadditions$emojiBtnX + ICON_BUTTON_SIZE
				&& my >= catrealmadditions$btnY
				&& my < catrealmadditions$btnY + ICON_BUTTON_SIZE;
	}
}
