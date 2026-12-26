package ice.catrealmadditions.chat;

import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatComponentTransformerTest {
	private static final ChatComponentTransformer TRANSFORMER = ChatComponentTransformer.createDefault();

	private static GatewayPlayerIndex.Snapshot samplePlayers() {
		return GatewayPlayerIndex.fromEntries(List.of(
				new GatewayPlayerIndex.PlayerEntry(
						"nekofumi_yuyu",
						UUID.fromString("5eba1869-12b7-454b-b963-ecb092baa68a"),
						null,
						GatewayPlayerIndex.Relation.FRIEND,
						true,
						false,
						false,
						"公傳點好友"
				),
				new GatewayPlayerIndex.PlayerEntry(
						"MohDragon",
						UUID.fromString("11111111-2222-3333-4444-555555555555"),
						null,
						GatewayPlayerIndex.Relation.ONLINE,
						true,
						false,
						false,
						""
				),
				new GatewayPlayerIndex.PlayerEntry(
						".JakeMitten4510",
						UUID.fromString("22222222-3333-4444-5555-666666666666"),
						null,
						GatewayPlayerIndex.Relation.ONLINE,
						true,
						false,
						false,
						""
				),
				new GatewayPlayerIndex.PlayerEntry(
						"Ice_CatBear",
						UUID.fromString("33333333-4444-5555-6666-777777777777"),
						"AAAAAAAAAA",
						GatewayPlayerIndex.Relation.FRIEND,
						true,
						false,
						false,
						""
				)
		));
	}

	@Test
	void commandLinksAlwaysUseConfirmCustomClickEventAndCommandChipDisplay() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component input = Component.literal("可以輸入 /to by nekofumi_yuyu 過來看看！");
		Component output = TRANSFORMER.transform(input, ChatLinkContext.create(cfg, input.getString(), samplePlayers()));

		assertEquals("可以輸入 " + ChatLinkIcons.COMMAND_GLYPH + " /to by nekofumi_yuyu 過來看看！", output.getString());
		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);

		LeafSpan cmdSpan = leaves.stream()
				.filter(s -> s.text().equals(" /to by nekofumi_yuyu"))
				.findFirst()
				.orElseThrow();

		ClickEvent.Custom custom = assertInstanceOf(ClickEvent.Custom.class, cmdSpan.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_COMMAND_ID, custom.id());
		assertTrue(custom.payload().isPresent());
		assertEquals("/to by nekofumi_yuyu", assertInstanceOf(StringTag.class, custom.payload().get()).value());
	}

	@Test
	void mailPayCommandWithOrWithoutBackticksIsNotHijackedByPlayerRule() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Case 1: Server already stripped backticks and rendered in red
		Component redCommand = Component.literal("/mail pay Ice_CatBear").withStyle(ChatFormatting.RED);
		Component redOut = TRANSFORMER.transform(redCommand, ChatLinkContext.create(cfg, redCommand.getString(), samplePlayers()));
		assertEquals(ChatLinkIcons.COMMAND_GLYPH + " /mail pay Ice_CatBear", redOut.getString());
		List<LeafSpan> redLeaves = collectLeaves(redOut, Style.EMPTY);
		assertTrue(redLeaves.stream().noneMatch(s -> s.style().getClickEvent() instanceof ClickEvent.RunCommand));
		LeafSpan redCmdLeaf = redLeaves.stream()
				.filter(s -> s.text().equals(" /mail pay Ice_CatBear"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom redClick = assertInstanceOf(ClickEvent.Custom.class, redCmdLeaf.style().getClickEvent());
		assertEquals("/mail pay Ice_CatBear", assertInstanceOf(StringTag.class, redClick.payload().orElseThrow()).value());

		// Case 2: Literal backtick-wrapped command in chat
		Component backtickCommand = Component.literal("請執行 `/mail pay Ice_CatBear` 付款");
		Component btOut = TRANSFORMER.transform(backtickCommand, ChatLinkContext.create(cfg, backtickCommand.getString(), samplePlayers()));
		assertEquals("請執行 " + ChatLinkIcons.COMMAND_GLYPH + " /mail pay Ice_CatBear 付款", btOut.getString());
		List<LeafSpan> btLeaves = collectLeaves(btOut, Style.EMPTY);
		LeafSpan btCmdLeaf = btLeaves.stream()
				.filter(s -> s.text().equals(" /mail pay Ice_CatBear"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom btClick = assertInstanceOf(ClickEvent.Custom.class, btCmdLeaf.style().getClickEvent());
		assertEquals("/mail pay Ice_CatBear", assertInstanceOf(StringTag.class, btClick.payload().orElseThrow()).value());
	}

	@Test
	void serverDimmedCodeSpanMatchesEntireSlashCommandAndIgnoresNonSlashCode() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// OP chat (#FF5555) with backtick code span (#BF3F3F) containing extra trailing args
		Component opMsg = Component.empty().withStyle(ChatFormatting.RED)
				.append(Component.literal("<Ice_CatBear> "))
				.append(Component.literal("/mail msg TW_starshine 10")
						.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBF3F3F))));
		Component opOut = TRANSFORMER.transform(opMsg, ChatLinkContext.create(cfg, opMsg.getString(), samplePlayers()));
		assertEquals("<Ice_CatBear> " + ChatLinkIcons.COMMAND_GLYPH + " /mail msg TW_starshine 10", opOut.getString());

		List<LeafSpan> opLeaves = collectLeaves(opOut, Style.EMPTY);
		LeafSpan fullCmd = opLeaves.stream()
				.filter(s -> s.text().equals(" /mail msg TW_starshine 10"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom fullClick = assertInstanceOf(ClickEvent.Custom.class, fullCmd.style().getClickEvent());
		assertEquals("/mail msg TW_starshine 10", assertInstanceOf(StringTag.class, fullClick.payload().orElseThrow()).value());

		// Normal chat (#FFFFFF) with backtick code span (#BFBFBF) that does NOT start with '/'
		Component nonSlashCode = Component.empty()
				.append(Component.literal("123").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF))))
				.append(Component.literal("123").withStyle(ChatFormatting.WHITE));
		Component nonSlashOut = TRANSFORMER.transform(nonSlashCode, ChatLinkContext.create(cfg, nonSlashCode.getString(), samplePlayers()));
		assertEquals("123123", nonSlashOut.getString());
		assertTrue(collectLeaves(nonSlashOut, Style.EMPTY).stream().noneMatch(s -> s.style().getClickEvent() != null));

		// Adventure-style parent container with #BF3F3F color wrapping child/split siblings
		Component wrappedParent = Component.empty()
				.append(Component.literal("<Ice_CatBear> ").withStyle(ChatFormatting.RED))
				.append(Component.empty().withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBF3F3F)))
						.append(Component.literal("/mail msg "))
						.append(Component.literal("Ice_CatBear 12")));
		Component wrappedOut = TRANSFORMER.transform(wrappedParent, ChatLinkContext.create(cfg, wrappedParent.getString(), samplePlayers()));
		assertEquals("<Ice_CatBear> " + ChatLinkIcons.COMMAND_GLYPH + " /mail msg Ice_CatBear 12", wrappedOut.getString());
		LeafSpan wrappedCmd = collectLeaves(wrappedOut, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /mail msg Ice_CatBear 12"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom wrappedClick = assertInstanceOf(ClickEvent.Custom.class, wrappedCmd.style().getClickEvent());
		assertEquals("/mail msg Ice_CatBear 12", assertInstanceOf(StringTag.class, wrappedClick.payload().orElseThrow()).value());
	}

	@Test
	void unknownCommandAndUrlAreNotMatchedAsCommands() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component ignored = Component.literal("不要亂打 /notacatrealmcmd arg 和 https://catrealm.net/menu");
		Component output = TRANSFORMER.transform(ignored, ChatLinkContext.create(cfg, ignored.getString(), GatewayPlayerIndex.Snapshot.EMPTY));

		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);
		assertTrue(leaves.stream().noneMatch(s -> s.style().getClickEvent() != null));
	}

	@Test
	void matchesRankAdjacentJavaNameBedrockLeadingDotAndNicknameFormat() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("<\uE100MohDragon> hi .JakeMitten4510 & AAAAAAAAAA (Ice_CatBear)");
		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));

		assertEquals(msg.getString(), output.getString());
		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);

		assertRunCommand(leaves, "MohDragon", "/player show MohDragon");
		assertRunCommand(leaves, ".JakeMitten4510", "/player show .JakeMitten4510");
		assertRunCommand(leaves, "AAAAAAAAAA", "/player show Ice_CatBear");
		assertRunCommand(leaves, "Ice_CatBear", "/player show Ice_CatBear");
	}

	@Test
	void mailNotificationSplitsSenderToPlayerShowAndMailBodyToMail() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("[00:10:44] ")
				.append(Component.literal("收到了由 '\uE101 \uE102.JakeMitten4510 \uE103' 發送來的新郵件 [希望和你成為朋友]")
						.withStyle(ChatFormatting.GOLD));

		ChatLinkContext ctx = ChatLinkContext.create(cfg, msg.getString(), samplePlayers());
		assertTrue(ctx.mailNotification());
		assertEquals("希望和你成為朋友", ctx.mailSubject());

		Component output = TRANSFORMER.transform(msg, ctx);
		assertEquals(msg.getString(), output.getString());

		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);
		assertRunCommand(leaves, ".JakeMitten4510", "/player show .JakeMitten4510");

		LeafSpan mailTail = leaves.stream()
				.filter(s -> s.text().contains("發送來的新郵件 [希望和你成為朋友]"))
				.findFirst()
				.orElseThrow();
		ClickEvent.RunCommand mailClick = assertInstanceOf(ClickEvent.RunCommand.class, mailTail.style().getClickEvent());
		assertEquals("/mail", mailClick.command());

		// Full-width bracket subject extraction
		assertEquals("測試信件", ChatLinkContext.extractMailSubject("收到了由 'Steve' 發送來的新郵件 【測試信件】"));
		assertEquals("標題為空", ChatLinkContext.extractMailSubject("收到了由 'AAAAAAAAAA (Ice_CatBear)' 發送來的新郵件 [標題為空]"));
	}

	@Test
	void neverOverwritesExistingServerClickEvent() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		ClickEvent originalClick = new ClickEvent.RunCommand("/custom server action");
		Component msg = Component.literal("/to by nekofumi_yuyu")
				.withStyle(Style.EMPTY.withClickEvent(originalClick));

		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));
		assertEquals(originalClick, output.getStyle().getClickEvent());
	}

	@Test
	void respectsDisabledConfigToggle() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		cfg.enabled = false;
		Component msg = Component.literal("/menu MohDragon");

		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));
		assertFalse(collectLeaves(output, Style.EMPTY).stream().anyMatch(s -> s.style().getClickEvent() != null));
	}

	private static void assertRunCommand(List<LeafSpan> leaves, String expectedText, String expectedCommand) {
		LeafSpan span = leaves.stream()
				.filter(s -> s.text().equals(expectedText))
				.findFirst()
				.orElseThrow(() -> new AssertionError("Missing span for text: " + expectedText));
		ClickEvent.RunCommand run = assertInstanceOf(ClickEvent.RunCommand.class, span.style().getClickEvent());
		assertEquals(expectedCommand, run.command());
	}

	private static List<LeafSpan> collectLeaves(Component component, Style parentStyle) {
		Style effective = component.getStyle().applyTo(parentStyle);
		List<LeafSpan> result = new ArrayList<>();
		String text = ChatComponentTransformer.firstPlainText(component);
		if (text != null && !text.isEmpty()) {
			result.add(new LeafSpan(text, effective));
		}
		for (Component sibling : component.getSiblings()) {
			result.addAll(collectLeaves(sibling, effective));
		}
		return result;
	}

	private record LeafSpan(String text, Style style) {
	}
}
