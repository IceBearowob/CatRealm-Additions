package ice.catrealmadditions.gui;

import com.mojang.serialization.MapCodec;
import ice.catrealmadditions.chat.ChatLinkIcons;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailComposeGuiEnhancerTest {
	@BeforeAll
	static void bootstrapRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@AfterEach
	void tearDown() {
		MailComposeGuiEnhancer.clearState();
	}

	@Test
	void detectsSelectActionLineWithLeadingIconsAndSpaces() {
		assertTrue(MailComposeGuiEnhancer.isSelectActionLine("\uE001 選擇操作"));
		assertTrue(MailComposeGuiEnhancer.isSelectActionLine("  選擇操作  "));
		assertTrue(MailComposeGuiEnhancer.isSelectActionLine(new String(Character.toChars(0xF0001)) + "\uE123 選擇操作"));
		assertFalse(MailComposeGuiEnhancer.isSelectActionLine("標題為空"));
		assertFalse(MailComposeGuiEnhancer.isSelectActionLine("選擇操作後送出"));
	}

	@Test
	void rewritesSelectActionTooltipLineIntoLeftAndRightClickHints() {
		List<Component> lines = new ArrayList<>(List.of(
				Component.literal("標題為空"),
				Component.empty(),
				Component.literal("內文為空"),
				Component.empty(),
				Component.literal("\uE010 選擇操作"),
				Component.literal("Minecraft")
		));

		assertTrue(MailComposeGuiEnhancer.rewriteTooltipLines(lines));
		assertEquals(7, lines.size());
		assertEquals("標題為空", lines.get(0).getString());
		assertEquals(ChatLinkIcons.MOUSE_LEFT_GLYPH + " 編輯標題", lines.get(4).getString());
		assertEquals(ChatLinkIcons.MOUSE_RIGHT_GLYPH + " 編輯內文", lines.get(5).getString());
		assertEquals("Minecraft", lines.get(6).getString());
	}

	@Test
	void interceptsMatchingMailDialogAndAutoCancelsReturnDialog() {
		Identifier titleActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_title");
		Identifier bodyActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_body");
		Identifier cancelActionId = Identifier.fromNamespaceAndPath("catrealm", "mail_cancel");
		MultiActionDialog dialog = mailDialog("選擇操作", titleActionId, bodyActionId, cancelActionId);

		AtomicReference<Identifier> sentCustomId = new AtomicReference<>();
		DialogConnectionAccess access = fakeAccess(sentCustomId);

		MailComposeGuiEnhancer.setPending(MailComposeGuiEnhancer.ActionTarget.BODY, 1_000L);
		assertTrue(MailComposeGuiEnhancer.tryInterceptDialog(dialog, access, null, 1_500L));
		assertEquals(bodyActionId, sentCustomId.get());

		// Pressing Esc inside edit dialog returns to 選擇操作 -> auto-dispatch its exit/cancel action once
		sentCustomId.set(null);
		assertTrue(MailComposeGuiEnhancer.tryInterceptDialog(dialog, access, null, 2_000L));
		assertEquals(cancelActionId, sentCustomId.get());

		// Bypass consumed: subsequent 選擇操作 without pending click opens normally
		sentCustomId.set(null);
		assertFalse(MailComposeGuiEnhancer.tryInterceptDialog(dialog, access, null, 2_100L));
		assertEquals(null, sentCustomId.get());

		// Expired pending action does not intercept
		MailComposeGuiEnhancer.setPending(MailComposeGuiEnhancer.ActionTarget.TITLE, 1_000L);
		assertFalse(MailComposeGuiEnhancer.tryInterceptDialog(dialog, access, null, 4_000L));
	}

	@Test
	void matchesOnlyMailComposeContainerAnchorsAndEditorSlots() {
		Identifier moneyOff = Identifier.withDefaultNamespace("menu/mail/money_off");
		Identifier moneyOn = Identifier.withDefaultNamespace("menu/mail/money_on");
		Identifier sendOff = Identifier.withDefaultNamespace("menu/send_off");
		Identifier emptyModel = Identifier.withDefaultNamespace("menu/empty");
		Identifier otherModel = Identifier.withDefaultNamespace("menu/other");

		assertTrue(MailComposeGuiEnhancer.isMailComposeAnchorSlots(54, moneyOff, sendOff, "發送郵件"));
		assertTrue(MailComposeGuiEnhancer.isMailComposeAnchorSlots(54, moneyOn, sendOff, "發送郵件"));
		assertFalse(MailComposeGuiEnhancer.isMailComposeAnchorSlots(27, moneyOff, sendOff, "發送郵件"));
		assertFalse(MailComposeGuiEnhancer.isMailComposeAnchorSlots(54, emptyModel, sendOff, "發送郵件"));
		assertFalse(MailComposeGuiEnhancer.isMailComposeAnchorSlots(54, moneyOff, emptyModel, "其他按鈕"));

		for (int slot : new int[]{3, 4, 5, 12, 13, 14}) {
			assertTrue(MailComposeGuiEnhancer.isMailEditorSlotIndex(slot));
		}
		assertFalse(MailComposeGuiEnhancer.isMailEditorSlotIndex(0));
		assertFalse(MailComposeGuiEnhancer.isMailEditorSlotIndex(47));
		assertFalse(MailComposeGuiEnhancer.isMailEditorSlotIndex(51));

		ItemLore selectActionLore = new ItemLore(List.of(Component.literal("\uE001 選擇操作")));
		assertTrue(MailComposeGuiEnhancer.isMailActionButton(emptyModel, selectActionLore));
		assertFalse(MailComposeGuiEnhancer.isMailActionButton(otherModel, selectActionLore));
		assertFalse(MailComposeGuiEnhancer.isMailActionButton(emptyModel, new ItemLore(List.of(Component.literal("編輯收件人")))));
	}

	@Test
	void ignoresUnrelatedMultiActionDialog() {
		MultiActionDialog unrelated = mailDialog(
				"其他選單",
				Identifier.fromNamespaceAndPath("catrealm", "a"),
				Identifier.fromNamespaceAndPath("catrealm", "b"),
				null
		);
		AtomicReference<Identifier> sentCustomId = new AtomicReference<>();
		MailComposeGuiEnhancer.setPending(MailComposeGuiEnhancer.ActionTarget.TITLE, 1_000L);

		assertFalse(MailComposeGuiEnhancer.tryInterceptDialog(unrelated, fakeAccess(sentCustomId), null, 1_100L));
		assertEquals(null, sentCustomId.get());
	}

	private static MultiActionDialog mailDialog(String title, Identifier titleId, Identifier bodyId, Identifier cancelId) {
		CommonDialogData common = new CommonDialogData(
				Component.literal(title),
				Optional.empty(),
				true,
				false,
				DialogAction.CLOSE,
				List.of(),
				List.of()
		);
		ActionButton editTitle = new ActionButton(
				new CommonButtonData(Component.literal("編輯標題"), CommonButtonData.DEFAULT_WIDTH),
				Optional.of(stubAction(new ClickEvent.Custom(titleId, Optional.empty())))
		);
		ActionButton editBody = new ActionButton(
				new CommonButtonData(Component.literal("編輯內文"), CommonButtonData.DEFAULT_WIDTH),
				Optional.of(stubAction(new ClickEvent.Custom(bodyId, Optional.empty())))
		);
		Optional<ActionButton> exitAction = cancelId == null
				? Optional.empty()
				: Optional.of(new ActionButton(
						new CommonButtonData(Component.literal("取消"), CommonButtonData.DEFAULT_WIDTH),
						Optional.of(stubAction(new ClickEvent.Custom(cancelId, Optional.empty())))
				));
		return new MultiActionDialog(common, List.of(editTitle, editBody), exitAction, 1);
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

	private static DialogConnectionAccess fakeAccess(AtomicReference<Identifier> sentCustomId) {
		return new DialogConnectionAccess() {
			@Override
			public void disconnect(Component reason) {
			}

			@Override
			public void runCommand(String command, Screen previousScreen) {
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
