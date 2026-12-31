package ice.catrealmadditions.gui;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.chat.ChatLinkIcons;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CatRealm mail compose GUI enhancer:
 * splits the "選擇操作" button into left-click (編輯標題) and right-click (編輯內文)
 * by transparently intercepting the intermediate MultiActionDialog.
 */
public final class MailComposeGuiEnhancer {
	static final String SELECT_ACTION_TEXT = "選擇操作";
	static final String EDIT_TITLE_TEXT = "編輯標題";
	static final String EDIT_BODY_TEXT = "編輯內文";
	static final String SEND_MAIL_TEXT = "發送郵件";
	static final Identifier EMPTY_MENU_MODEL = Identifier.withDefaultNamespace("menu/empty");
	static final int MAIL_CONTAINER_SIZE = 54;
	static final int MONEY_SLOT_INDEX = 47;
	static final int SEND_SLOT_INDEX = 49;
	static final int[] MAIL_EDITOR_SLOTS = {3, 4, 5, 12, 13, 14};
	static final long PENDING_TTL_MS = 2_000L;

	private static @Nullable PendingAction pendingAction;
	private static boolean bypassReturnDialog;

	public enum ActionTarget {
		TITLE(EDIT_TITLE_TEXT),
		BODY(EDIT_BODY_TEXT);

		private final String label;

		ActionTarget(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}
	}

	private record PendingAction(ActionTarget target, long expireAtMs) {
	}

	private MailComposeGuiEnhancer() {
	}

	public static void init() {
		CatRealmServerTracker.registerListener(connected -> {
			if (!connected) {
				clearState();
			}
		});

		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!CatRealmServerTracker.isOnCatRealm() || !CatRealmConfig.get().gui.mailComposeSplitClick) {
				return;
			}
			Minecraft client = Minecraft.getInstance();
			if (!client.isSameThread() || client.player == null) {
				return;
			}
			if (!(McScreenCompat.getScreen(client) instanceof AbstractContainerScreen<?> containerScreen)
					|| !isMailComposeScreen(containerScreen, client.player)
					|| !isMailEditorStackInScreen(containerScreen, stack)) {
				return;
			}
			rewriteTooltipLines(lines);
		});
	}

	public static void clearPending() {
		pendingAction = null;
	}

	public static void clearState() {
		pendingAction = null;
		bypassReturnDialog = false;
	}

	public static int onContainerSlotClick(
			AbstractContainerScreen<?> screen,
			@Nullable Slot slot,
			int button,
			ContainerInput input,
			@Nullable Player player
	) {
		if (!CatRealmServerTracker.isOnCatRealm()
				|| !CatRealmConfig.get().gui.mailComposeSplitClick
				|| player == null
				|| !isMailComposeScreen(screen, player)) {
			return button;
		}
		bypassReturnDialog = false;
		if (input != ContainerInput.PICKUP
				|| (button != 0 && button != 1)
				|| slot == null
				|| slot.container == player.getInventory()
				|| !screen.getMenu().getCarried().isEmpty()
				|| !isMailEditorSlotIndex(slot.index)) {
			return button;
		}

		ItemStack stack = slot.getItem();
		if (!isMailActionButton(stack)) {
			return button;
		}

		ActionTarget target = (button == 0) ? ActionTarget.TITLE : ActionTarget.BODY;
		setPending(target, System.currentTimeMillis());

		CatRealmAdditionsClient.LOGGER.debug(
				"[CRAdd][MailGui] Captured {} click on slot {} -> {}",
				button == 0 ? "left" : "right",
				slot.index,
				target.label()
		);
		// Always forward as left-click so servers that ignore right-click still open the action dialog.
		return 0;
	}

	public static boolean tryInterceptDialog(
			Dialog dialog,
			DialogConnectionAccess dialogAccess,
			@Nullable Screen previousScreen
	) {
		if (!CatRealmConfig.get().gui.mailComposeSplitClick) {
			return false;
		}
		return tryInterceptDialog(dialog, dialogAccess, previousScreen, System.currentTimeMillis());
	}

	static boolean tryInterceptDialog(
			Dialog dialog,
			DialogConnectionAccess dialogAccess,
			@Nullable Screen previousScreen,
			long nowMs
	) {
		if (!(dialog instanceof MultiActionDialog multiDialog)) {
			return false;
		}

		PendingAction pending = consumePendingIfValid(nowMs);
		if (pending != null) {
			Optional<ActionButton> matchedOpt = findMatchingActionButton(multiDialog, pending.target());
			if (matchedOpt.isEmpty()) {
				CatRealmAdditionsClient.LOGGER.debug(
						"[CRAdd][MailGui] Pending {} skipped: dialog '{}' did not match mail actions",
						pending.target().label(),
						multiDialog.common().title().getString()
				);
				return false;
			}

			Optional<Action> actionOpt = matchedOpt.get().action();
			if (actionOpt.isEmpty()) {
				return false;
			}
			Optional<ClickEvent> clickEventOpt = actionOpt.get().createAction(Map.of());
			if (clickEventOpt.isEmpty()) {
				return false;
			}

			ClickEvent clickEvent = clickEventOpt.get();
			if (!dispatchClickEvent(clickEvent, dialogAccess, previousScreen)) {
				CatRealmAdditionsClient.LOGGER.debug(
						"[CRAdd][MailGui] Unsupported dialog click event {}; falling back to vanilla dialog",
						clickEvent.getClass().getSimpleName()
				);
				return false;
			}

			bypassReturnDialog = true;
			CatRealmAdditionsClient.LOGGER.debug(
					"[CRAdd][MailGui] Auto-dispatched '{}' via {}",
					pending.target().label(),
					clickEvent.getClass().getSimpleName()
			);
			return true;
		}

		if (bypassReturnDialog && isMailSelectActionDialog(multiDialog)) {
			bypassReturnDialog = false;
			Optional<Action> cancelActionOpt = multiDialog.onCancel();
			if (cancelActionOpt.isPresent()) {
				Optional<ClickEvent> clickEventOpt = cancelActionOpt.get().createAction(Map.of());
				if (clickEventOpt.isPresent()) {
					ClickEvent clickEvent = clickEventOpt.get();
					if (!dispatchClickEvent(clickEvent, dialogAccess, previousScreen)) {
						CatRealmAdditionsClient.LOGGER.debug(
								"[CRAdd][MailGui] Unsupported cancel click event {}; falling back to vanilla dialog",
								clickEvent.getClass().getSimpleName()
						);
						return false;
					}
					CatRealmAdditionsClient.LOGGER.debug(
							"[CRAdd][MailGui] Auto-cancelled return dialog '{}' via {}",
							SELECT_ACTION_TEXT,
							clickEvent.getClass().getSimpleName()
					);
					return true;
				}
			}

			syncScreenIfDifferent(previousScreen);
			CatRealmAdditionsClient.LOGGER.debug(
					"[CRAdd][MailGui] Auto-dismissed return dialog '{}' (no cancel action)",
					SELECT_ACTION_TEXT
			);
			return true;
		}

		return false;
	}

	static void setPending(ActionTarget target, long nowMs) {
		pendingAction = new PendingAction(target, nowMs + PENDING_TTL_MS);
	}

	static @Nullable PendingAction consumePendingIfValid(long nowMs) {
		PendingAction current = pendingAction;
		pendingAction = null;
		if (current == null || nowMs > current.expireAtMs()) {
			return null;
		}
		return current;
	}

	static boolean isMailActionButton(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isMailActionButton(stack.get(DataComponents.ITEM_MODEL), stack.get(DataComponents.LORE));
	}

	static boolean isMailActionButton(@Nullable Identifier itemModel, @Nullable ItemLore lore) {
		if (!EMPTY_MENU_MODEL.equals(itemModel) || lore == null) {
			return false;
		}
		for (Component line : lore.lines()) {
			if (isSelectActionLine(line.getString())) {
				return true;
			}
		}
		return false;
	}

	static boolean isMailEditorSlotIndex(int slotIndex) {
		for (int index : MAIL_EDITOR_SLOTS) {
			if (index == slotIndex) {
				return true;
			}
		}
		return false;
	}

	static boolean isMailComposeAnchorSlots(
			int containerSlotCount,
			@Nullable Identifier moneyModel,
			@Nullable Identifier sendModel,
			@Nullable String sendName
	) {
		if (containerSlotCount != MAIL_CONTAINER_SIZE) {
			return false;
		}
		boolean hasMoneyAnchor = moneyModel != null && moneyModel.getPath().startsWith("menu/mail/money");
		if (!hasMoneyAnchor) {
			return false;
		}
		return (sendModel != null && sendModel.getPath().startsWith("menu/send"))
				|| SEND_MAIL_TEXT.equals(stripLeadingIconsAndTrim(sendName));
	}

	private static boolean isMailComposeScreen(AbstractContainerScreen<?> screen, Player player) {
		if (!isEligibleContainerScreen(screen)) {
			return false;
		}
		List<Slot> slots = screen.getMenu().slots;
		if (slots.size() < MAIL_CONTAINER_SIZE) {
			return false;
		}
		int containerSlotCount = 0;
		for (Slot slot : slots) {
			if (slot.container != player.getInventory()) {
				containerSlotCount++;
			}
		}
		ItemStack moneySlot = slots.get(MONEY_SLOT_INDEX).getItem();
		ItemStack sendSlot = slots.get(SEND_SLOT_INDEX).getItem();
		if (moneySlot.isEmpty() || sendSlot.isEmpty()) {
			return false;
		}
		return isMailComposeAnchorSlots(
				containerSlotCount,
				moneySlot.get(DataComponents.ITEM_MODEL),
				sendSlot.get(DataComponents.ITEM_MODEL),
				sendSlot.getHoverName().getString()
		);
	}

	private static boolean isMailEditorStackInScreen(AbstractContainerScreen<?> screen, ItemStack stack) {
		if (!isMailActionButton(stack)) {
			return false;
		}
		List<Slot> slots = screen.getMenu().slots;
		for (int index : MAIL_EDITOR_SLOTS) {
			if (index < slots.size()) {
				ItemStack slotStack = slots.get(index).getItem();
				if (slotStack == stack || ItemStack.isSameItemSameComponents(slotStack, stack)) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean rewriteTooltipLines(List<Component> lines) {
		if (lines.size() < 2) {
			return false;
		}
		for (int i = 1; i < lines.size(); i++) {
			if (isSelectActionLine(lines.get(i).getString())) {
				lines.set(i, editTitleTooltipLine());
				lines.add(i + 1, editBodyTooltipLine());
				return true;
			}
		}
		return false;
	}

	static boolean isMailSelectActionDialog(MultiActionDialog dialog) {
		return findMatchingActionButton(dialog, ActionTarget.TITLE).isPresent();
	}

	static Optional<ActionButton> findMatchingActionButton(MultiActionDialog dialog, ActionTarget target) {
		if (!SELECT_ACTION_TEXT.equals(stripLeadingIconsAndTrim(dialog.common().title().getString()))) {
			return Optional.empty();
		}
		ActionButton titleButton = null;
		ActionButton bodyButton = null;
		for (ActionButton button : dialog.actions()) {
			String label = stripLeadingIconsAndTrim(button.button().label().getString());
			if (EDIT_TITLE_TEXT.equals(label)) {
				titleButton = button;
			} else if (EDIT_BODY_TEXT.equals(label)) {
				bodyButton = button;
			}
		}
		if (titleButton == null || bodyButton == null) {
			return Optional.empty();
		}
		return Optional.of(target == ActionTarget.TITLE ? titleButton : bodyButton);
	}

	static boolean isSelectActionLine(@Nullable String raw) {
		return SELECT_ACTION_TEXT.equals(stripLeadingIconsAndTrim(raw));
	}

	static String stripLeadingIconsAndTrim(@Nullable String raw) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}
		int len = raw.length();
		int start = 0;
		while (start < len) {
			int cp = raw.codePointAt(start);
			int type = Character.getType(cp);
			if (Character.isWhitespace(cp)
					|| type == Character.PRIVATE_USE
					|| type == Character.FORMAT
					|| type == Character.CONTROL) {
				start += Character.charCount(cp);
			} else {
				break;
			}
		}
		int end = len;
		while (end > start) {
			int cp = raw.codePointBefore(end);
			if (Character.isWhitespace(cp)) {
				end -= Character.charCount(cp);
			} else {
				break;
			}
		}
		return raw.substring(start, end);
	}

	static MutableComponent editTitleTooltipLine() {
		return Component.empty()
				.append(ChatLinkIcons.mouseLeftIcon())
				.append(Component.literal(" " + EDIT_TITLE_TEXT)
						.withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withItalic(false)));
	}

	static MutableComponent editBodyTooltipLine() {
		return Component.empty()
				.append(ChatLinkIcons.mouseRightIcon())
				.append(Component.literal(" " + EDIT_BODY_TEXT)
						.withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withItalic(false)));
	}

	private static boolean isEligibleContainerScreen(@Nullable Screen screen) {
		return screen instanceof AbstractContainerScreen<?>
				&& !(screen instanceof InventoryScreen)
				&& !(screen instanceof CreativeModeInventoryScreen);
	}

	private static boolean dispatchClickEvent(
			ClickEvent clickEvent,
			DialogConnectionAccess dialogAccess,
			@Nullable Screen previousScreen
	) {
		if (clickEvent instanceof ClickEvent.Custom custom) {
			dialogAccess.sendCustomAction(custom.id(), custom.payload());
			syncScreenIfDifferent(previousScreen);
			return true;
		}
		if (clickEvent instanceof ClickEvent.RunCommand runCommand) {
			dialogAccess.runCommand(Commands.trimOptionalPrefix(runCommand.command()), previousScreen);
			return true;
		}
		if (clickEvent instanceof ClickEvent.ShowDialog showDialog) {
			dialogAccess.openDialog(showDialog.dialog(), previousScreen);
			return true;
		}
		return false;
	}

	private static void syncScreenIfDifferent(@Nullable Screen targetScreen) {
		Minecraft client = Minecraft.getInstance();
		if (client != null && McScreenCompat.getScreen(client) != targetScreen) {
			McScreenCompat.setScreen(client, targetScreen);
		}
	}
}
