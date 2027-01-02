package ice.catrealmadditions.gui;

import com.mojang.serialization.MapCodec;
import ice.catrealmadditions.chat.ChatLinkIcons;
import ice.catrealmadditions.gui.CatRealmGuiSplitClickEnhancer.GuiProfile;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.core.Holder;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.ServerLinks;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmGuiSplitClickEnhancerTest {
	@BeforeAll
	static void bootstrapRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@AfterEach
	void tearDown() {
		CatRealmGuiSplitClickEnhancer.clearState();
	}

	@Test
	void detectsSelectActionLineWithLeadingIconsAndSpaces() {
		assertTrue(CatRealmGuiSplitClickEnhancer.isSelectActionLine("\uE001 選擇操作"));
		assertTrue(CatRealmGuiSplitClickEnhancer.isSelectActionLine("  選擇操作  "));
		assertTrue(CatRealmGuiSplitClickEnhancer.isSelectActionLine(new String(Character.toChars(0xF0001)) + "\uE123 選擇操作"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isSelectActionLine(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 選擇操作"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isSelectActionLine("標題為空"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isSelectActionLine("選擇操作後送出"));
	}

	@Test
	void rewritesSelectActionTooltipLinesForAllProfilesAndIsIdempotent() {
		// Mail compose
		List<Component> mailLines = new ArrayList<>(List.of(
				Component.literal("標題為空"),
				Component.empty(),
				Component.literal("內文為空"),
				Component.empty(),
				Component.literal("\uE010 選擇操作"),
				Component.literal("Minecraft")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(mailLines, GuiProfile.MAIL_COMPOSE));
		assertEquals(7, mailLines.size());
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 編輯標題", mailLines.get(4).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 編輯內文", mailLines.get(5).getString());
		assertFalse(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(mailLines, GuiProfile.MAIL_COMPOSE));

		// Player picker (shield / friend add)
		List<Component> playerLines = new ArrayList<>(List.of(
				Component.literal("星光光 (Tw_starshine)"),
				Component.literal("b6c78530-318c-411d-a2e8-04e72bf84e5d"),
				Component.empty(),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(playerLines, GuiProfile.PLAYER_PICKER));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 選擇此玩家", playerLines.get(3).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 顯示玩家狀態", playerLines.get(4).getString());

		// Beacon (right-click stays "選擇操作" and must remain idempotent)
		List<Component> beaconLines = new ArrayList<>(List.of(
				Component.literal("jojo"),
				Component.literal("主世界 / -34701 / 74 / -92140"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(beaconLines, GuiProfile.BEACON));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 傳送到此信標", beaconLines.get(2).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 選擇操作", beaconLines.get(3).getString());
		assertFalse(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(beaconLines, GuiProfile.BEACON));

		// Land
		List<Component> landLines = new ArrayList<>(List.of(
				Component.literal("\uE101 主世界 / -216 / 158"),
				Component.literal("宣告時間 818 天 之前"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(landLines, GuiProfile.LAND));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 傳送到領地中央", landLines.get(2).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 選擇操作", landLines.get(3).getString());
		assertFalse(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(landLines, GuiProfile.LAND));

		// Room mode
		List<Component> modeLines = new ArrayList<>(List.of(
				Component.literal("魔幻之塔"),
				Component.empty(),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(modeLines, GuiProfile.ROOM_MODE));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 選擇此模式", modeLines.get(2).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 查看說明", modeLines.get(3).getString());

		// Main menu rank/live button
		List<Component> rankLiveLines = new ArrayList<>(List.of(
				Component.literal("\uE102 允許上鏡"),
				Component.literal("銅牌"),
				Component.literal("\uE020 4 賽季/剩 30 天"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(rankLiveLines, GuiProfile.MENU_RANK_LIVE));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 牌位與直播", rankLiveLines.get(3).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 購買牌位點數", rankLiveLines.get(4).getString());

		// Monthly card (/to set / clear)
		List<Component> monthlyCardLines = new ArrayList<>(List.of(
				Component.literal("購買月卡！"),
				Component.literal("當前月卡還剩 525 天"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.rewriteTooltipLines(monthlyCardLines, GuiProfile.MONTHLY_CARD_WARP));
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 將傳送位置設定成當前位置", monthlyCardLines.get(2).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 清除已設定的傳送位置", monthlyCardLines.get(3).getString());
	}

	@Test
	void interceptsMatchingMailDialogAndAutoCancelsReturnDialog() {
		Identifier titleActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_title");
		Identifier bodyActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_body");
		Identifier cancelActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_cancel");
		MultiActionDialog dialog = multiDialog(
				"選擇操作",
				List.of(
						customButton("編輯標題", titleActionId),
						customButton("編輯內文", bodyActionId)
				),
				cancelActionId
		);

		AtomicReference<Identifier> sentCustomId = new AtomicReference<>();
		AtomicReference<String> sentCommand = new AtomicReference<>();
		DialogConnectionAccess access = fakeAccess(sentCustomId, sentCommand);

		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MAIL_COMPOSE, GuiProfile.MAIL_COMPOSE.rightLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialog, access, null, 1_500L));
		assertEquals(bodyActionId, sentCustomId.get());

		// Pressing Esc inside edit dialog returns to 選擇操作 -> auto-dispatch its exit/cancel action once
		sentCustomId.set(null);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialog, access, null, 2_000L));
		assertEquals(cancelActionId, sentCustomId.get());

		// Bypass consumed: subsequent 選擇操作 without pending click opens normally
		sentCustomId.set(null);
		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialog, access, null, 2_100L));
		assertNull(sentCustomId.get());

		// Expired pending action does not intercept
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MAIL_COMPOSE, GuiProfile.MAIL_COMPOSE.leftActionLabel(), 1_000L);
		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialog, access, null, 4_000L));

		// Expired bypassReturn does not auto-cancel a later dialog
		sentCustomId.set(null);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MAIL_COMPOSE, GuiProfile.MAIL_COMPOSE.rightLabel(), 10_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialog, access, null, 10_500L));
		assertEquals(bodyActionId, sentCustomId.get());
		sentCustomId.set(null);
		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(
				dialog,
				access,
				null,
				10_500L + CatRealmGuiSplitClickEnhancer.BYPASS_RETURN_TTL_MS + 1L
		));
		assertNull(sentCustomId.get());
	}

	@Test
	void interceptsPlayerPickerBeaconLandRoomModeAndMenuRankLiveDialogs() {
		AtomicReference<Identifier> sentCustomId = new AtomicReference<>();
		AtomicReference<String> sentCommand = new AtomicReference<>();
		DialogConnectionAccess access = fakeAccess(sentCustomId, sentCommand);

		// Player picker (left = 選擇此玩家, right = 顯示玩家狀態)
		MultiActionDialog playerDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("選擇此玩家", "/shield add 12345cat"),
						commandButton("顯示玩家狀態", "/player show 12345cat")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.PLAYER_PICKER, GuiProfile.PLAYER_PICKER.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(playerDialog, access, null, 1_100L));
		assertEquals("shield add 12345cat", sentCommand.get());

		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.PLAYER_PICKER, GuiProfile.PLAYER_PICKER.rightLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(playerDialog, access, null, 1_100L));
		assertEquals("player show 12345cat", sentCommand.get());

		// Beacon (left = 傳送到此信標, no return bypass so subsequent right-click dialog opens normally)
		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		MultiActionDialog beaconDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("傳送到此信標", "/beacon go jojo"),
						commandButton("修改信標名稱", "/beacon rename jojo")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.BEACON, GuiProfile.BEACON.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(beaconDialog, access, null, 1_100L));
		assertEquals("beacon go jojo", sentCommand.get());
		sentCommand.set(null);
		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(beaconDialog, access, null, 1_200L));
		assertNull(sentCommand.get());

		// Land (tooltip shows 傳送到領地中央, dialog button is 傳送到領地, no return bypass)
		MultiActionDialog landDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("傳送到領地", "/land go normal,-216,158"),
						commandButton("管理權限", "/land license normal,-216,158")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.LAND, GuiProfile.LAND.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(landDialog, access, null, 1_100L));
		assertEquals("land go normal,-216,158", sentCommand.get());
		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(landDialog, access, null, 1_200L));

		// Room mode (left = 選擇此模式, right = 查看說明)
		MultiActionDialog modeDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("選擇此模式", "/room mode magic_tower"),
						commandButton("查看說明", "/room help magic_tower")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.ROOM_MODE, GuiProfile.ROOM_MODE.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(modeDialog, access, null, 1_100L));
		assertEquals("room mode magic_tower", sentCommand.get());

		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.ROOM_MODE, GuiProfile.ROOM_MODE.rightLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(modeDialog, access, null, 1_100L));
		assertEquals("room help magic_tower", sentCommand.get());

		// Main menu rank/live (left = 牌位與直播, right = 購買牌位點數)
		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		MultiActionDialog rankLiveDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("牌位與直播", "/menu live"),
						commandButton("購買牌位點數", "/rank")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MENU_RANK_LIVE, GuiProfile.MENU_RANK_LIVE.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(rankLiveDialog, access, null, 1_100L));
		assertEquals("menu live", sentCommand.get());

		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MENU_RANK_LIVE, GuiProfile.MENU_RANK_LIVE.rightLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(rankLiveDialog, access, null, 1_100L));
		assertEquals("rank", sentCommand.get());

		// Monthly card warp (left = 將傳送位置設定成當前位置, right = 清除已設定的傳送位置)
		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		MultiActionDialog monthlyCardDialog = multiDialog(
				"選擇操作",
				List.of(
						commandButton("將傳送位置設定成當前位置", "/to set"),
						commandButton("清除已設定的傳送位置", "/to clear")
				),
				null
		);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MONTHLY_CARD_WARP, GuiProfile.MONTHLY_CARD_WARP.leftActionLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(monthlyCardDialog, access, null, 1_100L));
		assertEquals("to set", sentCommand.get());

		CatRealmGuiSplitClickEnhancer.clearState();
		sentCommand.set(null);
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MONTHLY_CARD_WARP, GuiProfile.MONTHLY_CARD_WARP.rightLabel(), 1_000L);
		assertTrue(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(monthlyCardDialog, access, null, 1_100L));
		assertEquals("to clear", sentCommand.get());
	}

	@Test
	void matchesContainerAnchorsAndItemPredicatesAcrossProfiles() {
		// Mail compose anchors & editor slots
		Identifier moneyOff = Identifier.withDefaultNamespace("menu/mail/money_off");
		Identifier moneyOn = Identifier.withDefaultNamespace("menu/mail/money_on");
		Identifier sendOff = Identifier.withDefaultNamespace("menu/send_off");
		Identifier emptyModel = Identifier.withDefaultNamespace("menu/empty");
		Identifier otherModel = Identifier.withDefaultNamespace("menu/other");

		assertTrue(CatRealmGuiSplitClickEnhancer.isMailComposeAnchorSlots(54, moneyOff, sendOff, "發送郵件"));
		assertTrue(CatRealmGuiSplitClickEnhancer.isMailComposeAnchorSlots(54, moneyOn, sendOff, "發送郵件"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMailComposeAnchorSlots(27, moneyOff, sendOff, "發送郵件"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMailComposeAnchorSlots(54, emptyModel, sendOff, "發送郵件"));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMailComposeAnchorSlots(54, moneyOff, emptyModel, "其他按鈕"));

		for (int slot : new int[]{3, 4, 5, 12, 13, 14}) {
			assertTrue(CatRealmGuiSplitClickEnhancer.isMailEditorSlotIndex(slot));
		}
		assertFalse(CatRealmGuiSplitClickEnhancer.isMailEditorSlotIndex(0));

		ItemLore selectActionLore = new ItemLore(List.of(Component.literal("\uE001 選擇操作")));
		assertTrue(CatRealmGuiSplitClickEnhancer.isMailActionButton(emptyModel, selectActionLore));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMailActionButton(otherModel, selectActionLore));

		// Player picker layout & wrapped UUID lore
		assertTrue(CatRealmGuiSplitClickEnhancer.isPlayerPickerAnchorLayout(54, false, false, true, true, true));
		assertFalse(CatRealmGuiSplitClickEnhancer.isPlayerPickerAnchorLayout(54, false, true, true, true, true));
		assertFalse(CatRealmGuiSplitClickEnhancer.isPlayerPickerAnchorLayout(45, false, false, true, true, true));
		ItemLore wrappedUuidLore = new ItemLore(List.of(
				Component.literal("b6c78530-318c-411d-a2e8-04e7"),
				Component.literal("2bf84e5d"),
				Component.empty(),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.isPlayerPickerLore(wrappedUuidLore));
		assertFalse(CatRealmGuiSplitClickEnhancer.isPlayerPickerLore(selectActionLore));

		// Beacon layout & 3D coordinates lore
		assertTrue(CatRealmGuiSplitClickEnhancer.isBeaconAnchorLayout(54, false, true, true, true));
		assertFalse(CatRealmGuiSplitClickEnhancer.isBeaconAnchorLayout(54, true, true, true, true));
		ItemLore beaconLore = new ItemLore(List.of(
				Component.literal("主世界 / -34701 / 74 / -92140"),
				Component.literal("\uE020 加入時間 96 天 之前"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.isBeaconLore(beaconLore));
		assertFalse(CatRealmGuiSplitClickEnhancer.isBeaconLore(wrappedUuidLore));

		// Land layout (45 slots) & 2D coordinates / lore marker
		assertTrue(CatRealmGuiSplitClickEnhancer.isLandAnchorLayout(45, false, true, true, true, true, true));
		assertFalse(CatRealmGuiSplitClickEnhancer.isLandAnchorLayout(54, false, true, true, true, true, true));
		assertTrue(CatRealmGuiSplitClickEnhancer.isLandItem("\uE101 主世界 / -216 / 158", selectActionLore));
		assertTrue(CatRealmGuiSplitClickEnhancer.isLandItem("我的領地", new ItemLore(List.of(
				Component.literal("\uE020 宣告時間 818 天 之前"),
				Component.literal("\uE010 選擇操作")
		))));
		assertFalse(CatRealmGuiSplitClickEnhancer.isLandItem("一般物品", selectActionLore));

		// Main menu rank/live item
		assertTrue(CatRealmGuiSplitClickEnhancer.isMenuRankLiveItem("\uE102 允許上鏡", selectActionLore));
		assertTrue(CatRealmGuiSplitClickEnhancer.isMenuRankLiveItem("銅牌", new ItemLore(List.of(
				Component.literal("\uE020 4 賽季/剩 30 天"),
				Component.literal("\uE010 選擇操作")
		))));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMenuRankLiveItem("信標", selectActionLore));

		// Monthly card warp item
		ItemLore monthlyCardLore = new ItemLore(List.of(
				Component.literal("\uE020 當前月卡還剩 525 天 14 時 53 分 27 秒"),
				Component.literal("設定 /to by 開放所有人傳送"),
				Component.literal("\uE010 選擇操作")
		));
		assertTrue(CatRealmGuiSplitClickEnhancer.isMonthlyCardWarpItem("購買月卡！", monthlyCardLore));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMonthlyCardWarpItem("購買月卡！", selectActionLore));
		assertFalse(CatRealmGuiSplitClickEnhancer.isMonthlyCardWarpItem("其他物品", monthlyCardLore));

		// Room mode slot indices (cols 1-8 only) and tightened column-0 tab layout
		assertFalse(CatRealmGuiSplitClickEnhancer.isRoomModeSlotIndex(0));
		assertFalse(CatRealmGuiSplitClickEnhancer.isRoomModeSlotIndex(45));
		assertTrue(CatRealmGuiSplitClickEnhancer.isRoomModeSlotIndex(1));
		assertTrue(CatRealmGuiSplitClickEnhancer.isRoomModeSlotIndex(13));
		assertTrue(CatRealmGuiSplitClickEnhancer.isRoomModeSlotIndex(53));

		assertTrue(CatRealmGuiSplitClickEnhancer.isRoomModeTabLayout(
				54,
				List.of("PVE", "PVP", "任務", "限定", "節慶", "其他"),
				false
		));
		// Reject uniform decorative border in column 0
		assertFalse(CatRealmGuiSplitClickEnhancer.isRoomModeTabLayout(
				54,
				List.of("邊框", "邊框", "邊框", "邊框", "邊框"),
				false
		));
		// Reject blank tab names or tabs carrying 選擇操作
		assertFalse(CatRealmGuiSplitClickEnhancer.isRoomModeTabLayout(
				54,
				List.of("PVE", "   ", "任務", "限定", "節慶"),
				false
		));
		assertFalse(CatRealmGuiSplitClickEnhancer.isRoomModeTabLayout(
				54,
				List.of("PVE", "PVP", "任務", "限定", "節慶"),
				true
		));
	}

	@Test
	void ignoresUnrelatedMultiActionDialog() {
		MultiActionDialog unrelated = multiDialog(
				"其他選單",
				List.of(
						customButton("編輯標題", Identifier.fromNamespaceAndPath("catrealm", "a")),
						customButton("編輯內文", Identifier.fromNamespaceAndPath("catrealm", "b"))
				),
				null
		);
		AtomicReference<Identifier> sentCustomId = new AtomicReference<>();
		AtomicReference<String> sentCommand = new AtomicReference<>();
		CatRealmGuiSplitClickEnhancer.setPending(GuiProfile.MAIL_COMPOSE, GuiProfile.MAIL_COMPOSE.leftActionLabel(), 1_000L);

		assertFalse(CatRealmGuiSplitClickEnhancer.tryInterceptDialog(unrelated, fakeAccess(sentCustomId, sentCommand), null, 1_100L));
		assertNull(sentCustomId.get());
	}

	private static ActionButton customButton(String label, Identifier id) {
		return new ActionButton(
				new CommonButtonData(Component.literal(label), CommonButtonData.DEFAULT_WIDTH),
				Optional.of(stubAction(new ClickEvent.Custom(id, Optional.empty())))
		);
	}

	private static ActionButton commandButton(String label, String command) {
		return new ActionButton(
				new CommonButtonData(Component.literal(label), CommonButtonData.DEFAULT_WIDTH),
				Optional.of(stubAction(new ClickEvent.RunCommand(command)))
		);
	}

	private static MultiActionDialog multiDialog(String title, List<ActionButton> buttons, Identifier cancelId) {
		CommonDialogData common = new CommonDialogData(
				Component.literal(title),
				Optional.empty(),
				true,
				false,
				DialogAction.CLOSE,
				List.of(),
				List.of()
		);
		Optional<ActionButton> exitAction = cancelId == null
				? Optional.empty()
				: Optional.of(customButton("取消", cancelId));
		return new MultiActionDialog(common, buttons, exitAction, 1);
	}

	private static Action stubAction(ClickEvent event) {
		return new Action() {
			@Override
			public MapCodec<? extends Action> codec() {
				throw new UnsupportedOperationException();
			}

			@Override
			public Optional<ClickEvent> createAction(Map<String, ValueGetter> inputs) {
				return Optional.of(event);
			}
		};
	}

	private static DialogConnectionAccess fakeAccess(
			AtomicReference<Identifier> sentCustomId,
			AtomicReference<String> sentCommand
	) {
		return new DialogConnectionAccess() {
			@Override
			public void disconnect(Component reason) {
			}

			@Override
			public void runCommand(String command, Screen previousScreen) {
				sentCommand.set(command);
			}

			@Override
			public void openDialog(Holder<Dialog> dialog, Screen previousScreen) {
			}

			@Override
			public void sendCustomAction(Identifier id, Optional<Tag> payload) {
				sentCustomId.set(id);
			}

			@Override
			public ServerLinks serverLinks() {
				return ServerLinks.EMPTY;
			}
		};
	}
}
