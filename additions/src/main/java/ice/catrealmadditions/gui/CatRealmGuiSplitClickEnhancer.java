package ice.catrealmadditions.gui;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.chat.ChatLinkIcons;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * CatRealm container GUI left/right split-click enhancer:
 * splits CatRealm's "選擇操作" action buttons into direct left/right click actions by
 * rewriting tooltips and transparently intercepting the intermediate MultiActionDialog.
 *
 * Supported GUIs:
 * - Mail compose: left = 編輯標題, right = 編輯內文
 * - Player picker (shield/friend add): left = 選擇此玩家, right = 顯示玩家狀態
 * - Beacon list: left = 傳送到此信標, right = 選擇操作 (pass-through)
 * - Land list: left = 傳送到領地中央 (action: 傳送到領地), right = 選擇操作 (pass-through)
 * - Room mode picker: left = 選擇此模式, right = 查看說明
 * - Main menu rank/live button: left = 牌位與直播, right = 購買牌位點數
 * - Monthly card (/to set / clear): left = 將傳送位置設定成當前位置, right = 清除已設定的傳送位置
 */
public final class CatRealmGuiSplitClickEnhancer {
	static final String SELECT_ACTION_TEXT = "選擇操作";
	static final String EDIT_TITLE_TEXT = "編輯標題";
	static final String EDIT_BODY_TEXT = "編輯內文";
	static final String SEND_MAIL_TEXT = "發送郵件";
	static final String SELECT_PLAYER_TEXT = "選擇此玩家";
	static final String SHOW_PLAYER_STATUS_TEXT = "顯示玩家狀態";
	static final String TELEPORT_BEACON_TEXT = "傳送到此信標";
	static final String TELEPORT_LAND_TOOLTIP_TEXT = "傳送到領地中央";
	static final String TELEPORT_LAND_ACTION_TEXT = "傳送到領地";
	static final String SELECT_MODE_TEXT = "選擇此模式";
	static final String VIEW_HELP_TEXT = "查看說明";
	static final String RANK_AND_LIVE_TEXT = "牌位與直播";
	static final String BUY_RANK_POINTS_TEXT = "購買牌位點數";
	static final String SET_WARP_POSITION_TEXT = "將傳送位置設定成當前位置";
	static final String CLEAR_WARP_POSITION_TEXT = "清除已設定的傳送位置";

	static final Identifier EMPTY_MENU_MODEL = Identifier.withDefaultNamespace("menu/empty");
	static final int CHEST_6_ROW_SIZE = 54;
	static final int CHEST_5_ROW_SIZE = 45;
	static final int CHEST_4_ROW_SIZE = 36;
	static final int MAIL_CONTAINER_SIZE = CHEST_6_ROW_SIZE;
	static final int MONEY_SLOT_INDEX = 47;
	static final int SEND_SLOT_INDEX = 49;
	static final int MAIN_MENU_RANK_SLOT_INDEX = 18;
	static final int[] MAIL_EDITOR_SLOTS = {3, 4, 5, 12, 13, 14};
	static final int[] ROOM_MODE_TAB_SLOTS = {0, 9, 18, 27, 36, 45};
	static final long PENDING_TTL_MS = 2_000L;
	static final long BYPASS_RETURN_TTL_MS = 3_000L;

	public interface HoveredSlotAccess {
		@Nullable Slot catrealmadditions$getHoveredSlot();
	}

	private static final Pattern UUID_PATTERN = Pattern.compile(
			"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
	);
	private static final Pattern BEACON_COORDS_PATTERN = Pattern.compile(
			"^.+?\\s*/\\s*-?\\d+\\s*/\\s*-?\\d+\\s*/\\s*-?\\d+$"
	);
	private static final Pattern LAND_COORDS_PATTERN = Pattern.compile(
			"^.+?\\s*/\\s*-?\\d+\\s*/\\s*-?\\d+$"
	);

	private static @Nullable PendingAction pendingAction;
	private static @Nullable BypassReturn bypassReturn;
	private static @Nullable Screen lastObservedScreen;

	public enum GuiProfile {
		MAIL_COMPOSE(EDIT_TITLE_TEXT, EDIT_BODY_TEXT, true, true),
		PLAYER_PICKER(SELECT_PLAYER_TEXT, SHOW_PLAYER_STATUS_TEXT, true, true),
		BEACON(TELEPORT_BEACON_TEXT, SELECT_ACTION_TEXT, false, false),
		LAND(TELEPORT_LAND_TOOLTIP_TEXT, TELEPORT_LAND_ACTION_TEXT, SELECT_ACTION_TEXT, false, false),
		ROOM_MODE(SELECT_MODE_TEXT, VIEW_HELP_TEXT, true, true),
		MENU_RANK_LIVE(RANK_AND_LIVE_TEXT, BUY_RANK_POINTS_TEXT, true, true),
		MONTHLY_CARD_WARP(SET_WARP_POSITION_TEXT, CLEAR_WARP_POSITION_TEXT, true, true);

		private final String leftTooltipLabel;
		private final String leftActionLabel;
		private final String rightLabel;
		private final boolean rightInterceptsDialog;
		private final boolean autoBypassReturnDialog;

		GuiProfile(String leftLabel, String rightLabel, boolean rightInterceptsDialog, boolean autoBypassReturnDialog) {
			this(leftLabel, leftLabel, rightLabel, rightInterceptsDialog, autoBypassReturnDialog);
		}

		GuiProfile(
				String leftTooltipLabel,
				String leftActionLabel,
				String rightLabel,
				boolean rightInterceptsDialog,
				boolean autoBypassReturnDialog
		) {
			this.leftTooltipLabel = leftTooltipLabel;
			this.leftActionLabel = leftActionLabel;
			this.rightLabel = rightLabel;
			this.rightInterceptsDialog = rightInterceptsDialog;
			this.autoBypassReturnDialog = autoBypassReturnDialog;
		}

		public String leftTooltipLabel() {
			return leftTooltipLabel;
		}

		public String leftActionLabel() {
			return leftActionLabel;
		}

		public String rightLabel() {
			return rightLabel;
		}

		public boolean rightInterceptsDialog() {
			return rightInterceptsDialog;
		}

		public boolean autoBypassReturnDialog() {
			return autoBypassReturnDialog;
		}
	}

	private record PendingAction(GuiProfile profile, String targetLabel, long expireAtMs) {
	}

	private record BypassReturn(GuiProfile profile, long expireAtMs) {
	}

	private CatRealmGuiSplitClickEnhancer() {
	}

	public static void init() {
		CatRealmServerTracker.registerListener(connected -> {
			if (!connected) {
				clearState();
				lastObservedScreen = null;
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			Screen current = McScreenCompat.getScreen(client);
			if (current == null && lastObservedScreen != null) {
				clearState();
			} else if (pendingAction != null || bypassReturn != null) {
				long now = System.currentTimeMillis();
				if (pendingAction != null && now > pendingAction.expireAtMs()) {
					pendingAction = null;
				}
				if (bypassReturn != null && now > bypassReturn.expireAtMs()) {
					bypassReturn = null;
				}
			}
			lastObservedScreen = current;
		});

		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!CatRealmServerTracker.isOnCatRealm() || !CatRealmConfig.get().gui.mailComposeSplitClick) {
				return;
			}
			Minecraft client = Minecraft.getInstance();
			if (!client.isSameThread() || client.player == null) {
				return;
			}
			if (!(McScreenCompat.getScreen(client) instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			if (!isEligibleContainerScreen(containerScreen)
					|| stack.isEmpty()
					|| !hasSelectActionLore(stack.get(DataComponents.LORE))) {
				return;
			}
			GuiProfile profile = null;
			if (containerScreen instanceof HoveredSlotAccess hoveredAccess) {
				Slot hovered = hoveredAccess.catrealmadditions$getHoveredSlot();
				if (hovered != null) {
					if (hovered.container == client.player.getInventory()) {
						return;
					}
					if (matchesSlotStack(hovered.getItem(), stack)) {
						profile = resolveProfileForSlot(containerScreen, client.player, hovered.index, stack);
					}
				}
			}
			if (profile == null) {
				profile = resolveProfileForTooltipStack(containerScreen, client.player, stack);
			}
			if (profile == null) {
				return;
			}
			rewriteTooltipLines(lines, profile);
		});
	}

	public static void clearPending() {
		pendingAction = null;
	}

	public static void clearState() {
		pendingAction = null;
		bypassReturn = null;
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
				|| !isEligibleContainerScreen(screen)) {
			return button;
		}
		clearState();
		if (input != ContainerInput.PICKUP
				|| (button != 0 && button != 1)
				|| slot == null
				|| slot.container == player.getInventory()
				|| !screen.getMenu().getCarried().isEmpty()) {
			return button;
		}

		ItemStack stack = slot.getItem();
		GuiProfile profile = resolveProfileForSlot(screen, player, slot.index, stack);
		if (profile == null) {
			return button;
		}

		if (button == 1 && !profile.rightInterceptsDialog()) {
			CatRealmAdditionsClient.LOGGER.debug(
					"[CRAdd][GuiSplit] Captured right click on {} slot {} -> pass-through '{}'",
					profile,
					slot.index,
					profile.rightLabel()
			);
			// Forward as left-click so servers that ignore right-click still open the 選擇操作 dialog.
			return 0;
		}

		String targetLabel = (button == 0) ? profile.leftActionLabel() : profile.rightLabel();
		setPending(profile, targetLabel, System.currentTimeMillis());

		CatRealmAdditionsClient.LOGGER.debug(
				"[CRAdd][GuiSplit] Captured {} click on {} slot {} -> {}",
				button == 0 ? "left" : "right",
				profile,
				slot.index,
				targetLabel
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
			Optional<ActionButton> matchedOpt = findMatchingActionButton(multiDialog, pending.profile(), pending.targetLabel());
			if (matchedOpt.isEmpty()) {
				CatRealmAdditionsClient.LOGGER.debug(
						"[CRAdd][GuiSplit] Pending {} ({}) skipped: dialog '{}' did not match expected actions",
						pending.targetLabel(),
						pending.profile(),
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
						"[CRAdd][GuiSplit] Unsupported dialog click event {}; falling back to vanilla dialog",
						clickEvent.getClass().getSimpleName()
				);
				return false;
			}

			bypassReturn = pending.profile().autoBypassReturnDialog()
					? new BypassReturn(pending.profile(), nowMs + BYPASS_RETURN_TTL_MS)
					: null;
			CatRealmAdditionsClient.LOGGER.debug(
					"[CRAdd][GuiSplit] Auto-dispatched '{}' ({}) via {}",
					pending.targetLabel(),
					pending.profile(),
					clickEvent.getClass().getSimpleName()
			);
			return true;
		}

		BypassReturn currentReturn = bypassReturn;
		if (currentReturn != null) {
			if (nowMs > currentReturn.expireAtMs()) {
				bypassReturn = null;
			} else if (matchesProfileDialog(multiDialog, currentReturn.profile())) {
				GuiProfile returnProfile = currentReturn.profile();
				bypassReturn = null;
				Optional<Action> cancelActionOpt = multiDialog.onCancel();
				if (cancelActionOpt.isPresent()) {
					Optional<ClickEvent> clickEventOpt = cancelActionOpt.get().createAction(Map.of());
					if (clickEventOpt.isPresent()) {
						ClickEvent clickEvent = clickEventOpt.get();
						if (!dispatchClickEvent(clickEvent, dialogAccess, previousScreen)) {
							CatRealmAdditionsClient.LOGGER.debug(
									"[CRAdd][GuiSplit] Unsupported cancel click event {}; falling back to vanilla dialog",
									clickEvent.getClass().getSimpleName()
							);
							return false;
						}
						CatRealmAdditionsClient.LOGGER.debug(
								"[CRAdd][GuiSplit] Auto-cancelled return dialog '{}' ({}) via {}",
								SELECT_ACTION_TEXT,
								returnProfile,
								clickEvent.getClass().getSimpleName()
						);
						return true;
					}
				}

				syncScreenIfDifferent(previousScreen);
				CatRealmAdditionsClient.LOGGER.debug(
						"[CRAdd][GuiSplit] Auto-dismissed return dialog '{}' ({}, no cancel action)",
						SELECT_ACTION_TEXT,
						returnProfile
				);
				return true;
			}
		}

		return false;
	}

	static void setPending(GuiProfile profile, String targetLabel, long nowMs) {
		pendingAction = new PendingAction(profile, targetLabel, nowMs + PENDING_TTL_MS);
	}

	static @Nullable PendingAction consumePendingIfValid(long nowMs) {
		PendingAction current = pendingAction;
		pendingAction = null;
		if (current == null || nowMs > current.expireAtMs()) {
			return null;
		}
		return current;
	}

	// ---- Slot & Item Predicates ----

	static boolean isMailActionButton(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isMailActionButton(stack.get(DataComponents.ITEM_MODEL), stack.get(DataComponents.LORE));
	}

	static boolean isMailActionButton(@Nullable Identifier itemModel, @Nullable ItemLore lore) {
		return EMPTY_MENU_MODEL.equals(itemModel) && hasSelectActionLore(lore);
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

	static boolean isPlayerPickerItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty() || !stack.is(Items.PLAYER_HEAD)) {
			return false;
		}
		return isPlayerPickerLore(stack.get(DataComponents.LORE));
	}

	static boolean isPlayerPickerLore(@Nullable ItemLore lore) {
		return hasSelectActionLore(lore) && hasUuidLore(lore);
	}

	static boolean isBeaconItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isBeaconLore(stack.get(DataComponents.LORE));
	}

	static boolean isBeaconLore(@Nullable ItemLore lore) {
		return hasSelectActionLore(lore) && hasBeaconCoordsLore(lore);
	}

	static boolean isLandItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isLandItem(stack.getHoverName().getString(), stack.get(DataComponents.LORE));
	}

	static boolean isLandItem(@Nullable String hoverName, @Nullable ItemLore lore) {
		if (!hasSelectActionLore(lore)) {
			return false;
		}
		return hasLandCoordsName(hoverName) || hasLandLoreMarker(lore);
	}

	static boolean isMenuRankLiveItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isMenuRankLiveItem(stack.getHoverName().getString(), stack.get(DataComponents.LORE));
	}

	static boolean isMenuRankLiveItem(@Nullable String hoverName, @Nullable ItemLore lore) {
		if (!hasSelectActionLore(lore)) {
			return false;
		}
		String normalizedName = stripLeadingIconsAndTrim(hoverName);
		if (normalizedName.contains("上鏡")) {
			return true;
		}
		if (lore != null) {
			for (Component line : lore.lines()) {
				String normalized = stripLeadingIconsAndTrim(line.getString());
				if (normalized.contains("賽季")) {
					return true;
				}
			}
		}
		return false;
	}

	static boolean isMonthlyCardWarpItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return isMonthlyCardWarpItem(stack.getHoverName().getString(), stack.get(DataComponents.LORE));
	}

	static boolean isMonthlyCardWarpItem(@Nullable String hoverName, @Nullable ItemLore lore) {
		if (!hasSelectActionLore(lore)) {
			return false;
		}
		String normalizedName = stripLeadingIconsAndTrim(hoverName);
		if (!normalizedName.startsWith("購買月卡")) {
			return false;
		}
		if (lore != null) {
			for (Component line : lore.lines()) {
				String text = line.getString();
				if (text.contains("月卡") || text.contains("/to by") || text.contains("有效期間內可享受到")) {
					return true;
				}
			}
		}
		return false;
	}

	static boolean isRoomModeItem(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		if (EMPTY_MENU_MODEL.equals(stack.get(DataComponents.ITEM_MODEL))) {
			return false;
		}
		ItemLore lore = stack.get(DataComponents.LORE);
		if (!hasSelectActionLore(lore)) {
			return false;
		}
		String hoverName = stack.getHoverName().getString();
		if (stripLeadingIconsAndTrim(hoverName).isEmpty()) {
			return false;
		}
		if (stack.is(Items.PLAYER_HEAD) && hasUuidLore(lore)) {
			return false;
		}
		if (hasBeaconCoordsLore(lore) || hasLandCoordsName(hoverName) || hasLandLoreMarker(lore)) {
			return false;
		}
		return !isMonthlyCardWarpItem(hoverName, lore) && !isMenuRankLiveItem(hoverName, lore);
	}

	static boolean isRoomModeSlotIndex(int slotIndex) {
		return slotIndex >= 0 && slotIndex < CHEST_6_ROW_SIZE && (slotIndex % 9) != 0;
	}

	static boolean hasSelectActionLore(@Nullable ItemLore lore) {
		if (lore == null) {
			return false;
		}
		for (Component line : lore.lines()) {
			if (isSelectActionLine(line.getString())) {
				return true;
			}
		}
		return false;
	}

	static boolean hasUuidLore(@Nullable ItemLore lore) {
		if (lore == null || lore.lines().isEmpty()) {
			return false;
		}
		StringBuilder joined = new StringBuilder();
		for (Component line : lore.lines()) {
			String text = line.getString();
			if (UUID_PATTERN.matcher(text).find()) {
				return true;
			}
			for (int i = 0; i < text.length(); i++) {
				char ch = text.charAt(i);
				if (!Character.isWhitespace(ch)) {
					joined.append(ch);
				}
			}
		}
		return UUID_PATTERN.matcher(joined).find();
	}

	static boolean hasBeaconCoordsLore(@Nullable ItemLore lore) {
		if (lore == null) {
			return false;
		}
		for (Component line : lore.lines()) {
			String normalized = stripLeadingIconsAndTrim(line.getString());
			if (BEACON_COORDS_PATTERN.matcher(normalized).matches()) {
				return true;
			}
		}
		return false;
	}

	static boolean hasLandCoordsName(@Nullable String hoverName) {
		String normalized = stripLeadingIconsAndTrim(hoverName);
		return !normalized.isEmpty() && LAND_COORDS_PATTERN.matcher(normalized).matches();
	}

	static boolean hasLandLoreMarker(@Nullable ItemLore lore) {
		if (lore == null) {
			return false;
		}
		for (Component line : lore.lines()) {
			String normalized = stripLeadingIconsAndTrim(line.getString());
			if (normalized.startsWith("宣告時間") || normalized.contains("玩家權限")) {
				return true;
			}
		}
		return false;
	}

	// ---- Container Layout Detection ----

	private static int countContainerSlots(List<Slot> slots, Player player) {
		int count = 0;
		for (Slot slot : slots) {
			if (slot.container != player.getInventory()) {
				count++;
			}
		}
		return count;
	}

	private static boolean isSlotPopulated(List<Slot> slots, int index) {
		if (index < 0 || index >= slots.size()) {
			return false;
		}
		ItemStack stack = slots.get(index).getItem();
		if (stack.isEmpty()) {
			return false;
		}
		if (EMPTY_MENU_MODEL.equals(stack.get(DataComponents.ITEM_MODEL))) {
			ItemLore lore = stack.get(DataComponents.LORE);
			boolean hasLore = lore != null && !lore.lines().isEmpty();
			boolean hasName = !stripLeadingIconsAndTrim(stack.getHoverName().getString()).isEmpty();
			return hasLore || hasName;
		}
		return true;
	}

	private static boolean isMailComposeContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != MAIL_CONTAINER_SIZE || slots.size() < MAIL_CONTAINER_SIZE) {
			return false;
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

	private static boolean isMainMenuContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != CHEST_4_ROW_SIZE || slots.size() < CHEST_4_ROW_SIZE) {
			return false;
		}
		// Main menu (/menu) populates row 2 (18..26) and row 3 (27..35) with navigation buttons.
		return isSlotPopulated(slots, MAIN_MENU_RANK_SLOT_INDEX)
				&& isSlotPopulated(slots, 19)
				&& isSlotPopulated(slots, 26)
				&& isSlotPopulated(slots, 27)
				&& isSlotPopulated(slots, 35);
	}

	private static boolean isLandContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != CHEST_5_ROW_SIZE || slots.size() < CHEST_5_ROW_SIZE) {
			return false;
		}
		return isLandAnchorLayout(
				containerSlotCount,
				isSlotPopulated(slots, 36),
				isSlotPopulated(slots, 37),
				isSlotPopulated(slots, 38),
				isSlotPopulated(slots, 39),
				isSlotPopulated(slots, 42),
				isSlotPopulated(slots, 43)
		);
	}

	static boolean isLandAnchorLayout(
			int containerSlotCount,
			boolean slot36Populated,
			boolean slot37Populated,
			boolean slot38Populated,
			boolean slot39Populated,
			boolean slot42Populated,
			boolean slot43Populated
	) {
		return containerSlotCount == CHEST_5_ROW_SIZE
				&& !slot36Populated
				&& slot37Populated
				&& slot38Populated
				&& slot39Populated
				&& slot42Populated
				&& slot43Populated;
	}

	private static boolean isPlayerPickerContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != CHEST_6_ROW_SIZE || slots.size() < CHEST_6_ROW_SIZE) {
			return false;
		}
		return isPlayerPickerAnchorLayout(
				containerSlotCount,
				isSlotPopulated(slots, 45),
				isSlotPopulated(slots, 46),
				isSlotPopulated(slots, 49),
				isSlotPopulated(slots, 51),
				isSlotPopulated(slots, 52)
		);
	}

	static boolean isPlayerPickerAnchorLayout(
			int containerSlotCount,
			boolean slot45Populated,
			boolean slot46Populated,
			boolean slot49Populated,
			boolean slot51Populated,
			boolean slot52Populated
	) {
		return containerSlotCount == CHEST_6_ROW_SIZE
				&& !slot45Populated
				&& !slot46Populated
				&& slot49Populated
				&& slot51Populated
				&& slot52Populated;
	}

	private static boolean isBeaconContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != CHEST_6_ROW_SIZE || slots.size() < CHEST_6_ROW_SIZE) {
			return false;
		}
		return isBeaconAnchorLayout(
				containerSlotCount,
				isSlotPopulated(slots, 45),
				isSlotPopulated(slots, 46),
				isSlotPopulated(slots, 51),
				isSlotPopulated(slots, 52)
		);
	}

	static boolean isBeaconAnchorLayout(
			int containerSlotCount,
			boolean slot45Populated,
			boolean slot46Populated,
			boolean slot51Populated,
			boolean slot52Populated
	) {
		return containerSlotCount == CHEST_6_ROW_SIZE
				&& !slot45Populated
				&& slot46Populated
				&& slot51Populated
				&& slot52Populated;
	}

	private static boolean isRoomModeContainer(List<Slot> slots, int containerSlotCount) {
		if (containerSlotCount != CHEST_6_ROW_SIZE || slots.size() < CHEST_6_ROW_SIZE) {
			return false;
		}
		List<@Nullable String> tabNames = new ArrayList<>(ROOM_MODE_TAB_SLOTS.length);
		boolean anyTabHasSelectAction = false;
		for (int i = 0; i < ROOM_MODE_TAB_SLOTS.length; i++) {
			int tabSlot = ROOM_MODE_TAB_SLOTS[i];
			if (!isSlotPopulated(slots, tabSlot)) {
				tabNames.add(null);
				continue;
			}
			ItemStack tabStack = slots.get(tabSlot).getItem();
			if (hasSelectActionLore(tabStack.get(DataComponents.LORE))) {
				anyTabHasSelectAction = true;
			}
			tabNames.add(tabStack.getHoverName().getString());
		}
		return isRoomModeTabLayout(containerSlotCount, tabNames, anyTabHasSelectAction);
	}

	static boolean isRoomModeTabLayout(
			int containerSlotCount,
			List<@Nullable String> tabNames,
			boolean anyTabHasSelectAction
	) {
		if (containerSlotCount != CHEST_6_ROW_SIZE || anyTabHasSelectAction || tabNames.size() < 5) {
			return false;
		}
		Set<String> distinctRequiredTabs = new HashSet<>();
		for (int i = 0; i < 5; i++) {
			String normalized = stripLeadingIconsAndTrim(tabNames.get(i));
			if (normalized.isEmpty()) {
				return false;
			}
			distinctRequiredTabs.add(normalized);
		}
		// Reject unrelated 54-slot menus whose column-0 slots are uniform decorative borders/spacers.
		return distinctRequiredTabs.size() >= 2;
	}

	private static @Nullable GuiProfile resolveProfileForSlot(
			AbstractContainerScreen<?> screen,
			Player player,
			int slotIndex,
			ItemStack stack
	) {
		if (!isEligibleContainerScreen(screen) || stack.isEmpty() || !hasSelectActionLore(stack.get(DataComponents.LORE))) {
			return null;
		}
		List<Slot> slots = screen.getMenu().slots;
		int containerSlotCount = countContainerSlots(slots, player);
		return resolveProfileForSlot(slots, containerSlotCount, slotIndex, stack);
	}

	private static @Nullable GuiProfile resolveProfileForSlot(
			List<Slot> slots,
			int containerSlotCount,
			int slotIndex,
			ItemStack stack
	) {
		if (slotIndex < 0 || slotIndex >= containerSlotCount || slotIndex >= slots.size()) {
			return null;
		}

		if (isMainMenuContainer(slots, containerSlotCount)) {
			return (slotIndex == MAIN_MENU_RANK_SLOT_INDEX && isMenuRankLiveItem(stack))
					? GuiProfile.MENU_RANK_LIVE
					: null;
		}
		if (isMonthlyCardWarpItem(stack)) {
			return GuiProfile.MONTHLY_CARD_WARP;
		}
		if (isMailComposeContainer(slots, containerSlotCount)) {
			return (isMailEditorSlotIndex(slotIndex) && isMailActionButton(stack))
					? GuiProfile.MAIL_COMPOSE
					: null;
		}
		if (isLandContainer(slots, containerSlotCount)) {
			return (slotIndex < 36 && isLandItem(stack))
					? GuiProfile.LAND
					: null;
		}
		if (isPlayerPickerContainer(slots, containerSlotCount) && slotIndex < 45 && isPlayerPickerItem(stack)) {
			return GuiProfile.PLAYER_PICKER;
		}
		if (isBeaconContainer(slots, containerSlotCount) && slotIndex < 45 && isBeaconItem(stack)) {
			return GuiProfile.BEACON;
		}
		if (isRoomModeContainer(slots, containerSlotCount) && isRoomModeSlotIndex(slotIndex) && isRoomModeItem(stack)) {
			return GuiProfile.ROOM_MODE;
		}
		return null;
	}

	private static @Nullable GuiProfile resolveProfileForTooltipStack(
			AbstractContainerScreen<?> screen,
			Player player,
			ItemStack stack
	) {
		if (!isEligibleContainerScreen(screen) || stack.isEmpty() || !hasSelectActionLore(stack.get(DataComponents.LORE))) {
			return null;
		}
		List<Slot> slots = screen.getMenu().slots;
		int containerSlotCount = countContainerSlots(slots, player);
		int limit = Math.min(containerSlotCount, slots.size());
		for (int i = 0; i < limit; i++) {
			if (matchesSlotStack(slots.get(i).getItem(), stack)) {
				GuiProfile profile = resolveProfileForSlot(slots, containerSlotCount, i, stack);
				if (profile != null) {
					return profile;
				}
			}
		}
		return null;
	}

	private static boolean matchesSlotStack(ItemStack slotStack, ItemStack target) {
		return slotStack == target || (!slotStack.isEmpty() && ItemStack.isSameItemSameComponents(slotStack, target));
	}

	// ---- Tooltip Rewriting ----

	public static boolean rewriteTooltipLines(List<Component> lines) {
		return rewriteTooltipLines(lines, GuiProfile.MAIL_COMPOSE);
	}

	public static boolean rewriteTooltipLines(List<Component> lines, GuiProfile profile) {
		if (lines.size() < 2) {
			return false;
		}
		for (int i = 1; i < lines.size(); i++) {
			String text = lines.get(i).getString();
			if (text.contains(ChatLinkIcons.MOUSE_LEFT_GLYPH) || text.contains(ChatLinkIcons.MOUSE_RIGHT_GLYPH)) {
				return false;
			}
		}
		for (int i = 1; i < lines.size(); i++) {
			if (isSelectActionLine(lines.get(i).getString())) {
				lines.set(i, mouseLeftTooltipLine(profile.leftTooltipLabel()));
				lines.add(i + 1, mouseRightTooltipLine(profile.rightLabel()));
				return true;
			}
		}
		return false;
	}

	// ---- Dialog Matching ----

	static boolean matchesProfileDialog(MultiActionDialog dialog, GuiProfile profile) {
		if (!SELECT_ACTION_TEXT.equals(stripLeadingIconsAndTrim(dialog.common().title().getString()))) {
			return false;
		}
		return switch (profile) {
			case MAIL_COMPOSE -> hasButton(dialog, EDIT_TITLE_TEXT) && hasButton(dialog, EDIT_BODY_TEXT);
			case PLAYER_PICKER -> hasButton(dialog, SELECT_PLAYER_TEXT) && hasButton(dialog, SHOW_PLAYER_STATUS_TEXT);
			case ROOM_MODE -> hasButton(dialog, SELECT_MODE_TEXT) || hasButton(dialog, VIEW_HELP_TEXT);
			case BEACON -> hasButton(dialog, TELEPORT_BEACON_TEXT);
			case LAND -> hasButton(dialog, TELEPORT_LAND_ACTION_TEXT);
			case MENU_RANK_LIVE -> hasButton(dialog, RANK_AND_LIVE_TEXT) && hasButton(dialog, BUY_RANK_POINTS_TEXT);
			case MONTHLY_CARD_WARP -> hasButton(dialog, SET_WARP_POSITION_TEXT) && hasButton(dialog, CLEAR_WARP_POSITION_TEXT);
		};
	}

	static Optional<ActionButton> findMatchingActionButton(
			MultiActionDialog dialog,
			GuiProfile profile,
			String targetLabel
	) {
		if (!matchesProfileDialog(dialog, profile)) {
			return Optional.empty();
		}
		for (ActionButton button : dialog.actions()) {
			String label = stripLeadingIconsAndTrim(button.button().label().getString());
			if (targetLabel.equals(label)) {
				return Optional.of(button);
			}
		}
		return Optional.empty();
	}

	private static boolean hasButton(MultiActionDialog dialog, String expectedLabel) {
		for (ActionButton button : dialog.actions()) {
			if (expectedLabel.equals(stripLeadingIconsAndTrim(button.button().label().getString()))) {
				return true;
			}
		}
		return false;
	}

	static boolean isSelectActionLine(@Nullable String raw) {
		if (raw == null || raw.isEmpty()) {
			return false;
		}
		if (raw.contains(ChatLinkIcons.MOUSE_LEFT_GLYPH) || raw.contains(ChatLinkIcons.MOUSE_RIGHT_GLYPH)) {
			return false;
		}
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
			if (isIgnoredEdgeCodePoint(cp)) {
				start += Character.charCount(cp);
			} else {
				break;
			}
		}
		int end = len;
		while (end > start) {
			int cp = raw.codePointBefore(end);
			if (isIgnoredEdgeCodePoint(cp)) {
				end -= Character.charCount(cp);
			} else {
				break;
			}
		}
		return raw.substring(start, end);
	}

	private static boolean isIgnoredEdgeCodePoint(int cp) {
		int type = Character.getType(cp);
		return Character.isWhitespace(cp)
				|| type == Character.PRIVATE_USE
				|| type == Character.FORMAT
				|| type == Character.CONTROL;
	}

	static MutableComponent mouseLeftTooltipLine(String label) {
		return Component.empty()
				.append(ChatLinkIcons.mouseLeftIcon())
				.append(Component.literal(" " + label)
						.withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withItalic(false)));
	}

	static MutableComponent mouseRightTooltipLine(String label) {
		return Component.empty()
				.append(ChatLinkIcons.mouseRightIcon())
				.append(Component.literal(" " + label)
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
