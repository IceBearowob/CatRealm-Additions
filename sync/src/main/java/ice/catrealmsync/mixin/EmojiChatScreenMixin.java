package ice.catrealmsync.mixin;

import cat.realm.gateway.api.Emoji;
import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.emoji.EmojiChatDispatcher;
import ice.catrealmsync.emoji.EmojiChatHelper;
import ice.catrealmsync.emoji.EmojiChatScreenRenderBridge;
import ice.catrealmsync.emoji.EmojiSyncManager;
import ice.catrealmsync.emoji.ui.EmojiPickerPanel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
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
public abstract class EmojiChatScreenMixin extends Screen implements EmojiChatScreenRenderBridge {
	@Unique
	private static final int ICON_BUTTON_SIZE = 12;
	@Unique
	private static final int ICON_BUTTON_GAP = 2;
	@Unique
	private static final int ICON_COLOR_IDLE = 0xFFA8A8A8;
	@Unique
	private static final int ICON_COLOR_ACTIVE = 0xFFFFFFFF;
	@Unique
	private static final Component STICKER_BUTTON_TOOLTIP =
			Component.translatable("gui.catrealm-sync.emoji.button.sticker");
	@Unique
	private static final Component EMOJI_BUTTON_TOOLTIP =
			Component.translatable("gui.catrealm-sync.emoji.button.emoji");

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
	private @Nullable EmojiPickerPanel catrealmsync$picker;

	@Unique
	private int catrealmsync$stickerBtnX;

	@Unique
	private int catrealmsync$emojiBtnX;

	@Unique
	private int catrealmsync$btnY;

	protected EmojiChatScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void catrealmsync$onInit(CallbackInfo ci) {
		if (!EmojiSyncManager.shouldShowChatButton()) {
			catrealmsync$picker = null;
			return;
		}

		catrealmsync$emojiBtnX = this.width - ICON_BUTTON_SIZE - 3;
		catrealmsync$stickerBtnX = catrealmsync$emojiBtnX - ICON_BUTTON_SIZE - ICON_BUTTON_GAP;
		catrealmsync$btnY = this.height - 14;

		this.input.setWidth(Math.max(40, catrealmsync$stickerBtnX - 8));

		if (catrealmsync$picker == null) {
			catrealmsync$picker = new EmojiPickerPanel(
					this.font,
					this::catrealmsync$onEmojiSelected,
					() -> this.input.getValue()
			);
		}
		catrealmsync$picker.layout(this.width, this.height);
		this.addWidget(catrealmsync$picker);
	}

	@Override
	public void catrealmsync$renderOverlay(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
		if (catrealmsync$picker == null || !EmojiSyncManager.shouldShowChatButton()) {
			return;
		}

		guiGraphics.nextStratum();
		boolean open = catrealmsync$picker.isOpen();
		EmojiSyncManager.CategoryTab activeTab = catrealmsync$picker.getActiveTab();

		boolean hoverSticker = catrealmsync$isOverStickerButton(mouseX, mouseY);
		boolean activeSticker = open && activeTab == EmojiSyncManager.CategoryTab.STICKER;
		int stickerColor = (hoverSticker || activeSticker) ? ICON_COLOR_ACTIVE : ICON_COLOR_IDLE;
		catrealmsync$drawPixelIcon(
				guiGraphics,
				STICKER_ICON,
				catrealmsync$stickerBtnX + 1,
				catrealmsync$btnY + 1,
				stickerColor
		);

		boolean hoverEmoji = catrealmsync$isOverEmojiButton(mouseX, mouseY);
		boolean activeEmoji = open && activeTab != EmojiSyncManager.CategoryTab.STICKER;
		int emojiColor = (hoverEmoji || activeEmoji) ? ICON_COLOR_ACTIVE : ICON_COLOR_IDLE;
		catrealmsync$drawPixelIcon(
				guiGraphics,
				EMOJI_ICON,
				catrealmsync$emojiBtnX + 1,
				catrealmsync$btnY + 1,
				emojiColor
		);

		if (hoverSticker) {
			guiGraphics.setTooltipForNextFrame(
					this.font,
					STICKER_BUTTON_TOOLTIP,
					mouseX,
					mouseY
			);
		} else if (hoverEmoji) {
			guiGraphics.setTooltipForNextFrame(
					this.font,
					EMOJI_BUTTON_TOOLTIP,
					mouseX,
					mouseY
			);
		}

		catrealmsync$picker.render(guiGraphics, mouseX, mouseY, partialTick);
	}

	@Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
	private void catrealmsync$onHandleChatInput(String message, boolean addToRecentChat, CallbackInfo ci) {
		if (!EmojiSyncManager.shouldShowChatButton()) {
			return;
		}
		String normalized = this.normalizeChatMessage(message);
		if (normalized.isEmpty()) {
			return;
		}
		List<String> segments = EmojiChatHelper.splitMessageForCatRealm(normalized);
		if (segments.size() <= 1 && !EmojiChatDispatcher.hasPendingOrCooldown()) {
			return;
		}

		if (addToRecentChat) {
			ChatComponent chat = McScreenCompat.getChat(this.minecraft);
			if (chat != null) {
				chat.addRecentChat(normalized);
			}
		}
		EmojiChatDispatcher.sendSequentially(segments);
		ci.cancel();
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void catrealmsync$onMouseClicked(
			MouseButtonEvent event,
			boolean doubleClick,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (catrealmsync$picker == null || !EmojiSyncManager.shouldShowChatButton()) {
			return;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && catrealmsync$isOverStickerButton(event.x(), event.y())) {
			catrealmsync$picker.toggleTab(EmojiSyncManager.CategoryTab.STICKER);
			if (!catrealmsync$picker.isOpen()) {
				this.setFocused(this.input);
			}
			cir.setReturnValue(true);
			return;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && catrealmsync$isOverEmojiButton(event.x(), event.y())) {
			catrealmsync$picker.toggleTab(EmojiSyncManager.CategoryTab.EMOJI);
			if (!catrealmsync$picker.isOpen()) {
				this.setFocused(this.input);
			}
			cir.setReturnValue(true);
			return;
		}

		if (catrealmsync$picker.isOpen()) {
			if (catrealmsync$picker.isMouseOver(event.x(), event.y())) {
				boolean handled = catrealmsync$picker.mouseClicked(event, doubleClick);
				if (catrealmsync$picker.isSearchFocused() || catrealmsync$picker.isDraggingScrollbar()) {
					this.setFocused(catrealmsync$picker);
					if (catrealmsync$picker.isDraggingScrollbar()) {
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
			catrealmsync$picker.setOpen(false);
			this.setFocused(this.input);
		}
	}

	@Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
	private void catrealmsync$onMouseScrolled(
			double mouseX,
			double mouseY,
			double horizontalAmount,
			double verticalAmount,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (catrealmsync$picker != null
				&& catrealmsync$picker.isOpen()
				&& catrealmsync$picker.isMouseOver(mouseX, mouseY)) {
			catrealmsync$picker.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void catrealmsync$onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
		if (catrealmsync$picker == null || !catrealmsync$picker.isOpen()) {
			return;
		}
		if (event.isEscape()) {
			catrealmsync$picker.setOpen(false);
			this.setFocused(this.input);
			cir.setReturnValue(true);
			return;
		}
		if (catrealmsync$picker.isSearchFocused()) {
			if (catrealmsync$picker.keyPressed(event) || catrealmsync$isSearchConsumedKey(event)) {
				cir.setReturnValue(true);
			}
		}
	}

	@Unique
	private static boolean catrealmsync$isSearchConsumedKey(KeyEvent event) {
		int key = event.key();
		return key == InputConstants.KEY_RETURN
				|| key == InputConstants.KEY_NUMPADENTER
				|| key == InputConstants.KEY_UP
				|| key == InputConstants.KEY_DOWN
				|| key == InputConstants.KEY_TAB;
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void catrealmsync$onRemoved(CallbackInfo ci) {
		if (catrealmsync$picker != null) {
			catrealmsync$picker.setOpen(false);
		}
	}

	@Unique
	private void catrealmsync$onEmojiSelected(Emoji emoji, boolean shiftDown) {
		CatRealmSyncConfig.EmojiSyncConfig config = CatRealmSyncConfig.get().emojiSync;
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
			if (catrealmsync$picker != null) {
				catrealmsync$picker.setOpen(false);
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
		if (catrealmsync$picker != null) {
			catrealmsync$picker.setOpen(false);
		}
		this.setFocused(this.input);
	}

	@Unique
	private static void catrealmsync$drawPixelIcon(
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
	private boolean catrealmsync$isOverStickerButton(double mx, double my) {
		return mx >= catrealmsync$stickerBtnX
				&& mx < catrealmsync$stickerBtnX + ICON_BUTTON_SIZE
				&& my >= catrealmsync$btnY
				&& my < catrealmsync$btnY + ICON_BUTTON_SIZE;
	}

	@Unique
	private boolean catrealmsync$isOverEmojiButton(double mx, double my) {
		return mx >= catrealmsync$emojiBtnX
				&& mx < catrealmsync$emojiBtnX + ICON_BUTTON_SIZE
				&& my >= catrealmsync$btnY
				&& my < catrealmsync$btnY + ICON_BUTTON_SIZE;
	}
}
