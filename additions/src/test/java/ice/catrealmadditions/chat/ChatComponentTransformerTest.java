package ice.catrealmadditions.chat;

import ice.catrealmcore.compat.ModCompat;
import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatComponentTransformerTest {
	private static final ChatComponentTransformer TRANSFORMER = ChatComponentTransformer.createDefault();

	@BeforeEach
	@AfterEach
	void clearWhisperTracker() {
		WhisperTargetTracker.clear();
		ModCompat.resetModLoadedCheckerForTest();
	}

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
	void onlyBacktickCommandsAreRecognizedAndBareCommandsAreIgnored() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Bare commands in plain chat (white or vanilla gray) must not be recognized
		Component bareWhite = Component.literal("<billy_07806> /fishing quit").withStyle(ChatFormatting.WHITE);
		Component bareWhiteOut = TRANSFORMER.transform(bareWhite, ChatLinkContext.create(cfg, bareWhite.getString(), samplePlayers()));
		assertEquals("<billy_07806> /fishing quit", bareWhiteOut.getString());
		assertTrue(collectLeaves(bareWhiteOut, Style.EMPTY).stream()
				.filter(s -> s.text().contains("/fishing quit"))
				.allMatch(s -> s.style().getClickEvent() == null));

		Component bareGray = Component.literal("可以輸入 /to by nekofumi_yuyu 過來看看！").withStyle(ChatFormatting.GRAY);
		Component bareGrayOut = TRANSFORMER.transform(bareGray, ChatLinkContext.create(cfg, bareGray.getString(), samplePlayers()));
		assertFalse(bareGrayOut.getString().contains(ChatLinkIcons.COMMAND_GLYPH));
		assertTrue(collectLeaves(bareGrayOut, Style.EMPTY).stream()
				.noneMatch(s -> s.style().getClickEvent() instanceof ClickEvent.Custom));

		// Text between two non-command backtick spans must not be mispaired as a command
		Component separateSpans = Component.literal("`hello` /menu `world`");
		Component separateOut = TRANSFORMER.transform(separateSpans, ChatLinkContext.create(cfg, separateSpans.getString(), samplePlayers()));
		assertFalse(separateOut.getString().contains(ChatLinkIcons.COMMAND_GLYPH));
		assertTrue(collectLeaves(separateOut, Style.EMPTY).stream().noneMatch(s -> s.style().getClickEvent() != null));

		// Literal backtick-wrapped command is recognized with confirm click event
		Component literalInput = Component.literal("可以輸入 `/to by nekofumi_yuyu` 過來看看！");
		Component literalOutput = TRANSFORMER.transform(literalInput, ChatLinkContext.create(cfg, literalInput.getString(), samplePlayers()));
		assertEquals("可以輸入 " + ChatLinkIcons.COMMAND_GLYPH + " /to by nekofumi_yuyu 過來看看！", literalOutput.getString());
		LeafSpan cmdSpan = collectLeaves(literalOutput, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /to by nekofumi_yuyu"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom custom = assertInstanceOf(ClickEvent.Custom.class, cmdSpan.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_COMMAND_ID, custom.id());
		assertTrue(custom.payload().isPresent());
		assertEquals("/to by nekofumi_yuyu", assertInstanceOf(StringTag.class, custom.payload().get()).value());

		// Server-rendered dimmed gray (#BFBFBF) backtick code span is recognized with confirm click event
		Component codeSpanInput = Component.empty().withStyle(ChatFormatting.WHITE)
				.append(Component.literal("<billy_07806> "))
				.append(Component.literal("/fishing quit").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF))));
		Component codeSpanOutput = TRANSFORMER.transform(codeSpanInput, ChatLinkContext.create(cfg, codeSpanInput.getString(), samplePlayers()));
		assertEquals("<billy_07806> " + ChatLinkIcons.COMMAND_GLYPH + " /fishing quit", codeSpanOutput.getString());
		LeafSpan fishingSpan = collectLeaves(codeSpanOutput, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /fishing quit"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom fishingClick = assertInstanceOf(ClickEvent.Custom.class, fishingSpan.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_COMMAND_ID, fishingClick.id());
		assertEquals("/fishing quit", assertInstanceOf(StringTag.class, fishingClick.payload().orElseThrow()).value());
		HoverEvent.ShowText confirmHover = assertInstanceOf(HoverEvent.ShowText.class, fishingSpan.style().getHoverEvent());
		assertTrue(confirmHover.value().getString().contains("gui.catrealm-additions.chat_links.hover.command_action"));
		assertFalse(confirmHover.value().getString().contains("warning_caution"));

		// Any valid backtick-wrapped slash command is allowed (no KNOWN_PLAYER_ROOTS allowlist or CAUTION banner)
		Component customCmd = Component.literal("試試 `/customcmd foo 123` 吧");
		Component customCmdOut = TRANSFORMER.transform(customCmd, ChatLinkContext.create(cfg, customCmd.getString(), samplePlayers()));
		LeafSpan customLeaf = collectLeaves(customCmdOut, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /customcmd foo 123"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom customClick = assertInstanceOf(ClickEvent.Custom.class, customLeaf.style().getClickEvent());
		assertEquals("/customcmd foo 123", assertInstanceOf(StringTag.class, customClick.payload().orElseThrow()).value());
		HoverEvent.ShowText customHover = assertInstanceOf(HoverEvent.ShowText.class, customLeaf.style().getHoverEvent());
		assertFalse(customHover.value().getString().contains("warning_caution"));

		// When skipCommandConfirm is enabled, hover text switches to direct execution
		cfg.skipCommandConfirm = true;
		Component directOutput = TRANSFORMER.transform(codeSpanInput, ChatLinkContext.create(cfg, codeSpanInput.getString(), samplePlayers()));
		LeafSpan directSpan = collectLeaves(directOutput, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /fishing quit"))
				.findFirst()
				.orElseThrow();
		HoverEvent.ShowText directHover = assertInstanceOf(HoverEvent.ShowText.class, directSpan.style().getHoverEvent());
		assertTrue(directHover.value().getString().contains("gui.catrealm-additions.chat_links.hover.command_action_direct"));
		assertFalse(directHover.value().getString().contains("warning_caution"));
	}

	@Test
	void mailPayCommandWithBackticksOrCodeSpanIsNotHijackedByPlayerRule() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Case 1: Plain red command without backticks is ignored as a command
		Component plainRedCommand = Component.literal("/mail pay Ice_CatBear").withStyle(ChatFormatting.RED);
		Component plainRedOut = TRANSFORMER.transform(plainRedCommand, ChatLinkContext.create(cfg, plainRedCommand.getString(), samplePlayers()));
		assertFalse(plainRedOut.getString().contains(ChatLinkIcons.COMMAND_GLYPH));
		assertTrue(collectLeaves(plainRedOut, Style.EMPTY).stream()
				.noneMatch(s -> s.style().getClickEvent() instanceof ClickEvent.Custom));

		// Case 2: Server stripped backticks and rendered in dimmed red (#BF3F3F)
		Component redCommand = Component.literal("/mail pay Ice_CatBear")
				.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBF3F3F)));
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

		// Case 3: Literal backtick-wrapped command in chat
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
	void unknownCommandIsIgnoredAndHttpsUrlMatchesWebLinkNotCommand() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component input = Component.literal("不要亂打 /notacatrealmcmd arg 和 https://catrealm.net/menu");
		Component output = TRANSFORMER.transform(input, ChatLinkContext.create(cfg, input.getString(), GatewayPlayerIndex.Snapshot.EMPTY));

		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);
		assertTrue(leaves.stream().noneMatch(s -> s.text().contains("/notacatrealmcmd") && s.style().getClickEvent() != null));

		LeafSpan urlLeaf = leaves.stream()
				.filter(s -> s.text().equals("https://catrealm.net/menu"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom urlClick = assertInstanceOf(ClickEvent.Custom.class, urlLeaf.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_URL_ID, urlClick.id());
		assertEquals("https://catrealm.net/menu", assertInstanceOf(StringTag.class, urlClick.payload().orElseThrow()).value());
		assertEquals(TextColor.fromLegacyFormat(ChatFormatting.BLUE), urlLeaf.style().getColor());
	}

	@Test
	void matchesRankAdjacentJavaNameBedrockLeadingDotAndNicknameFormat() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("<\uE100MohDragon> hi .JakeMitten4510 & AAAAAAAAAA (Ice_CatBear)");
		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));

		assertEquals(msg.getString(), output.getString());
		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);

		assertRunCommand(leaves, "<\uE100MohDragon>", "/player show MohDragon");
		assertRunCommand(leaves, ".JakeMitten4510", "/player show .JakeMitten4510");
		assertRunCommand(leaves, "AAAAAAAAAA", "/player show Ice_CatBear");
		assertRunCommand(leaves, "Ice_CatBear", "/player show Ice_CatBear");
	}

	@Test
	void mailNotificationLinksOnlySubjectAndDoesNotLinkSenderOrBody() {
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
		// Only [希望和你成為朋友] should be clickable (/mail); sender and prefix text must not be clickable
		assertRunCommand(leaves, "[希望和你成為朋友]", "/mail");
		for (LeafSpan leaf : leaves) {
			if (!leaf.text().equals("[希望和你成為朋友]")) {
				assertEquals(null, leaf.style().getClickEvent(), "Unexpected click on non-subject leaf: " + leaf.text());
			}
		}

		// Split siblings for mail subject and full-width brackets
		Component splitMail = Component.literal("收到了由 '").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(".JakeMitten4510").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("' 發送來的新郵件 ").withStyle(ChatFormatting.GOLD))
				.append(Component.literal("【").withStyle(ChatFormatting.GOLD))
				.append(Component.literal("測試信件").withStyle(ChatFormatting.YELLOW))
				.append(Component.literal("】").withStyle(ChatFormatting.GOLD));
		Component splitOut = TRANSFORMER.transform(splitMail, ChatLinkContext.create(cfg, splitMail.getString(), samplePlayers()));
		List<LeafSpan> splitLeaves = collectLeaves(splitOut, Style.EMPTY);
		assertRunCommand(splitLeaves, "【", "/mail");
		assertRunCommand(splitLeaves, "測試信件", "/mail");
		assertRunCommand(splitLeaves, "】", "/mail");
		assertEquals(null, splitLeaves.stream().filter(s -> s.text().equals(".JakeMitten4510")).findFirst().orElseThrow().style().getClickEvent());
		assertEquals(null, splitLeaves.stream().filter(s -> s.text().equals("' 發送來的新郵件 ")).findFirst().orElseThrow().style().getClickEvent());

		// Full-width bracket subject extraction
		assertEquals("測試信件", ChatLinkContext.extractMailSubject("收到了由 'Steve' 發送來的新郵件 【測試信件】"));
		assertEquals("標題為空", ChatLinkContext.extractMailSubject("收到了由 'AAAAAAAAAA (Ice_CatBear)' 發送來的新郵件 [標題為空]"));
	}

	@Test
	void translatableMailNotificationLinksOnlySubjectArgumentAndNotEntireLine() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription imageFont = new FontDescription.Resource(Identifier.withDefaultNamespace("image"));
		FontDescription emojiFont = new FontDescription.Resource(Identifier.withDefaultNamespace("emoji"));

		// Exact structure from CatRealm /cradd chat debug:
		// translation{key='plugins.player_database.received_new_mail_from', args=[sender, [AA]]}
		Component senderArg = Component.empty()
				.append(Component.empty().append(Component.literal("8").withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withFont(imageFont))))
				.append(Component.literal(" "))
				.append(Component.empty().withStyle(Style.EMPTY.withBold(true))
						.append(Component.literal("IceBear").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF4848))))
						.append(Component.empty().withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBF7F00)))
								.append(Component.literal(" (Ice_CatBear)"))))
				.append(Component.literal(" "))
				.append(Component.empty().append(Component.literal("\uF098").withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withFont(emojiFont))));

		Component subjectArg = Component.empty()
				.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xE59900)))
				.append(Component.empty()
						.append(Component.literal("["))
						.append(Component.literal("AA"))
						.append(Component.literal("]")));

		Component msg = Component.empty().withStyle(ChatFormatting.GOLD)
				.append(Component.empty().append(Component.literal("0").withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withFont(imageFont))))
				.append(Component.literal(" "))
				.append(Component.translatableWithFallback(
						MailLinkRule.MAIL_TRANSLATION_KEY,
						"收到了由 '%s' 發送來的新郵件 %s",
						senderArg,
						subjectArg
				));

		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));
		Component mailNode = output.getSiblings().get(2);
		assertEquals(null, mailNode.getStyle().getClickEvent(), "Entire translation node must not be clickable");
		assertEquals(null, mailNode.getStyle().getHoverEvent(), "Entire translation node must not carry mail hover");

		var translatable = assertInstanceOf(net.minecraft.network.chat.contents.TranslatableContents.class, mailNode.getContents());
		Component outSender = assertInstanceOf(Component.class, translatable.getArgs()[0]);
		Component outSubject = assertInstanceOf(Component.class, translatable.getArgs()[1]);

		assertTrue(collectLeaves(outSender, Style.EMPTY).stream().allMatch(s -> s.style().getClickEvent() == null),
				"Sender arg must not inherit /mail click event");

		List<LeafSpan> subjectLeaves = collectLeaves(outSubject, Style.EMPTY);
		assertRunCommand(subjectLeaves, "[", "/mail");
		assertRunCommand(subjectLeaves, "AA", "/mail");
		assertRunCommand(subjectLeaves, "]", "/mail");
		HoverEvent.ShowText hover = assertInstanceOf(HoverEvent.ShowText.class, outSubject.getStyle().getHoverEvent());
		var subjectHoverLine = assertInstanceOf(
				net.minecraft.network.chat.contents.TranslatableContents.class,
				hover.value().getSiblings().getFirst().getContents()
		);
		assertEquals("gui.catrealm-additions.chat_links.hover.mail_subject", subjectHoverLine.getKey());
		assertEquals("AA", subjectHoverLine.getArgs()[0]);
		assertEquals(TextColor.fromRgb(0xE59900), outSubject.getStyle().getColor());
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

	@Test
	void outgoingWhisperWithPlayerSpriteAndSystemCatAppendsResendButton() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.empty()
				.append(Component.literal("\uE010 "))
				.append(Component.literal("<我> → <"))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("system_cat"), true)))
				.append(Component.literal("\uE020系統貓").withStyle(ChatFormatting.GREEN))
				.append(Component.literal("> 1"));

		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		assertTrue(output.getString().endsWith(" " + ChatLinkIcons.RESEND_GLYPH));

		LeafSpan resendLeaf = findGlyphLeaf(output, ChatLinkIcons.RESEND_GLYPH);
		assertEquals(0x5B5B5B, resendLeaf.style().getColor().getValue());
		ClickEvent.SuggestCommand suggest = assertInstanceOf(ClickEvent.SuggestCommand.class, resendLeaf.style().getClickEvent());
		assertEquals("/msg system_cat ", suggest.command());
		HoverEvent.ShowText hover = assertInstanceOf(HoverEvent.ShowText.class, resendLeaf.style().getHoverEvent());
		assertTrue(hover.value().getString().contains("/msg system_cat"));
	}

	@Test
	void outgoingWhisperResolvesGatewayNicknameAndBuiltinSystemCatFallback() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Gateway friend nickname
		Component nickWhisper = Component.literal("[M] <我> → <\uE100AAAAAAAAAA> hello `/menu`");
		Component nickOut = TRANSFORMER.transform(nickWhisper, ChatLinkContext.create(cfg, nickWhisper.getString(), samplePlayers()));
		LeafSpan nickResend = findGlyphLeaf(nickOut, ChatLinkIcons.RESEND_GLYPH);
		ClickEvent.SuggestCommand nickSuggest = assertInstanceOf(ClickEvent.SuggestCommand.class, nickResend.style().getClickEvent());
		assertEquals("/msg Ice_CatBear ", nickSuggest.command());
		// Backtick command inside the whisper body still works
		assertTrue(collectLeaves(nickOut, Style.EMPTY).stream()
				.anyMatch(s -> s.style().getClickEvent() instanceof ClickEvent.Custom));

		// Built-in 系統貓 fallback when no PlayerSprite or Gateway entry is present
		Component botWhisper = Component.literal("\uE010 <我> → <\uE020系統貓> 1");
		Component botOut = TRANSFORMER.transform(botWhisper, ChatLinkContext.create(cfg, botWhisper.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		ClickEvent.SuggestCommand botSuggest = assertInstanceOf(ClickEvent.SuggestCommand.class, findGlyphLeaf(botOut, ChatLinkIcons.RESEND_GLYPH).style().getClickEvent());
		assertEquals("/msg system_cat ", botSuggest.command());
	}

	@Test
	void incomingWhisperWithTimestampAndBedrockDotNameAppendsBlueReplyButton() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("[01:25:30] \uE010 <\uE101.JakeMitten4510> → <我> 嗨嗨");

		Component output = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), samplePlayers()));
		LeafSpan replyLeaf = findGlyphLeaf(output, ChatLinkIcons.REPLY_GLYPH);
		assertEquals(0x1970B6, replyLeaf.style().getColor().getValue());
		ClickEvent.SuggestCommand suggest = assertInstanceOf(ClickEvent.SuggestCommand.class, replyLeaf.style().getClickEvent());
		assertEquals("/msg .JakeMitten4510 ", suggest.command());

		// Incoming whisper with parenthesized Chinese nickname and PlayerSprite
		Component cjkNickMsg = Component.empty()
				.append(Component.literal("\uE010 <"))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("1020_bring"), true)))
				.append(Component.literal("\uE0201020(期末版)> → <我> 冰熊安"));
		Component cjkNickOut = TRANSFORMER.transform(cjkNickMsg, ChatLinkContext.create(cfg, cjkNickMsg.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		LeafSpan cjkReplyLeaf = findGlyphLeaf(cjkNickOut, ChatLinkIcons.REPLY_GLYPH);
		assertEquals(0x1970B6, cjkReplyLeaf.style().getColor().getValue());
		assertEquals("/msg 1020_bring ", assertInstanceOf(ClickEvent.SuggestCommand.class, cjkReplyLeaf.style().getClickEvent()).command());
	}

	@Test
	void whisperTargetTrackerResolvesUnknownNicknameAndCachesForIncomingReply() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		WhisperTargetTracker.recordOutgoingCommand("msg secret_npc 你好");

		Component outgoing = Component.literal("[M] <我> → <神祕NPC> 你好");
		Component outTransformed = TRANSFORMER.transform(outgoing, ChatLinkContext.create(cfg, outgoing.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		assertEquals("/msg secret_npc ", assertInstanceOf(ClickEvent.SuggestCommand.class, findGlyphLeaf(outTransformed, ChatLinkIcons.RESEND_GLYPH).style().getClickEvent()).command());

		// Subsequent incoming whisper from the same nickname resolves from session cache
		Component incoming = Component.literal("[M] <神祕NPC> → <我> 收到");
		Component inTransformed = TRANSFORMER.transform(incoming, ChatLinkContext.create(cfg, incoming.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		assertEquals("/msg secret_npc ", assertInstanceOf(ClickEvent.SuggestCommand.class, findGlyphLeaf(inTransformed, ChatLinkIcons.REPLY_GLYPH).style().getClickEvent()).command());
	}

	@Test
	void whisperResolvesFromTabDisplayNameMap() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("[M] <小貓咪> → <我> 測試");
		ChatLinkContext ctx = ChatLinkContext.create(
				cfg,
				msg.getString(),
				GatewayPlayerIndex.Snapshot.EMPTY,
				Map.of("小貓咪", "TabCatPlayer")
		);

		Component output = TRANSFORMER.transform(msg, ctx);
		assertEquals("/msg TabCatPlayer ", assertInstanceOf(ClickEvent.SuggestCommand.class, findGlyphLeaf(output, ChatLinkIcons.REPLY_GLYPH).style().getClickEvent()).command());
	}

	@Test
	void whisperButtonSkipsNonWhispersExistingReplyButtonsAndDisabledConfig() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Normal chat and leave messages should not get a reply button
		Component normal = Component.literal("<MohDragon> <我> → <系統貓> 1");
		Component normalOut = TRANSFORMER.transform(normal, ChatLinkContext.create(cfg, normal.getString(), samplePlayers()));
		assertFalse(normalOut.getString().contains(ChatLinkIcons.RESEND_GLYPH));
		assertFalse(normalOut.getString().contains(ChatLinkIcons.REPLY_GLYPH));

		// Already has a trailing /msg SuggestCommand button (e.g. from another mod)
		Component alreadyHasBtn = Component.literal("[M] <我> → <系統貓> 1 ")
				.append(Component.literal("➦").withStyle(Style.EMPTY.withClickEvent(new ClickEvent.SuggestCommand("/msg system_cat "))));
		Component dedupOut = TRANSFORMER.transform(alreadyHasBtn, ChatLinkContext.create(cfg, alreadyHasBtn.getString(), samplePlayers()));
		assertFalse(dedupOut.getString().contains(ChatLinkIcons.RESEND_GLYPH));
		assertFalse(dedupOut.getString().contains(ChatLinkIcons.REPLY_GLYPH));

		// Config toggle disabled
		cfg.whisperReply = false;
		Component whisper = Component.literal("[M] <我> → <系統貓> 1");
		Component disabledOut = TRANSFORMER.transform(whisper, ChatLinkContext.create(cfg, whisper.getString(), samplePlayers()));
		assertFalse(disabledOut.getString().contains(ChatLinkIcons.RESEND_GLYPH));
		assertFalse(disabledOut.getString().contains(ChatLinkIcons.REPLY_GLYPH));
	}

	@Test
	void realCatRealmWhisperWithServerPuaBadgeChatManagerMeAndCustomFontRankIcon() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription serverBadgeFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "badges"));
		FontDescription serverRankFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "ranks"));

		// Exact structure captured from CatRealm /cradd chat debug (including colliding \uE003 server badge!)
		Component realOutgoing = Component.empty()
				.append(Component.empty().withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)))
						.append(Component.empty()
								.append(Component.empty().append(Component.literal("\uE003")
										.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)).withFont(serverBadgeFont))))
								.append(Component.literal(" "))
								.append(Component.empty()
										.append(Component.literal("<"))
										.append(Component.translatable("plugins.chat_manager.me"))
										.append(Component.literal("> → "))
										.append(Component.literal("<"))
										.append(Component.empty().append(Component.literal("7")
												.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)).withFont(serverRankFont))))
										.append(Component.literal("系統貓").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x5B9632))))
										.append(Component.empty().withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)))
												.append(Component.literal("(system_cat)")))
										.append(Component.literal(">")))
								.append(Component.literal(" "))
								.append(Component.literal("a"))));

		Component out = TRANSFORMER.transform(realOutgoing, ChatLinkContext.create(cfg, realOutgoing.getString(), GatewayPlayerIndex.Snapshot.EMPTY));
		LeafSpan resendLeaf = collectLeaves(out, Style.EMPTY).stream()
				.filter(s -> s.text().equals(ChatLinkIcons.RESEND_GLYPH)
						&& ChatLinkIcons.ICON_FONT.equals(s.style().getFont()))
				.findFirst()
				.orElseThrow(() -> new AssertionError("Missing catrealm-additions resend glyph"));
		assertEquals("/msg system_cat ", assertInstanceOf(ClickEvent.SuggestCommand.class, resendLeaf.style().getClickEvent()).command());

		// Incoming whisper with custom-font ASCII rank digit '7' prepended to player name (no real-ID suffix)
		Component realIncoming = Component.empty()
				.append(Component.literal("M").withStyle(Style.EMPTY.withFont(serverBadgeFont)))
				.append(Component.literal(" <"))
				.append(Component.literal("7").withStyle(Style.EMPTY.withFont(serverRankFont)))
				.append(Component.literal("MohDragon"))
				.append(Component.literal("> → <"))
				.append(Component.translatable("plugins.chat_manager.me"))
				.append(Component.literal("> 安安"));

		Component inOut = TRANSFORMER.transform(realIncoming, ChatLinkContext.create(cfg, realIncoming.getString(), samplePlayers()));
		LeafSpan replyLeaf = findGlyphLeaf(inOut, ChatLinkIcons.REPLY_GLYPH);
		assertEquals(0x1970B6, replyLeaf.style().getColor().getValue());
		assertEquals("/msg MohDragon ", assertInstanceOf(ClickEvent.SuggestCommand.class, replyLeaf.style().getClickEvent()).command());
	}

	@Test
	void myCompassClickToWhisperWrapperCoexistsWithCommandAndPlayerLinksAndSkipsWhisperReply() {
		ModCompat.setModLoadedCheckerForTest(modId -> ModCompat.MYCOMPASS_MOD_ID.equals(modId));
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// 1. Player chat line wrapped by MyCompass ChatClicks.clickable(...)
		Component myCompassHover = Component.translatable("myfriends.chat.whisper", "/msg MohDragon ")
				.withStyle(ChatFormatting.GRAY);
		Component wrappedChat = Component.empty()
				.append(Component.literal("<MohDragon> 請輸入 `/to by nekofumi_yuyu` 找我"))
				.withStyle(style -> style
						.withClickEvent(new ClickEvent.SuggestCommand("/msg MohDragon "))
						.withHoverEvent(new HoverEvent.ShowText(myCompassHover)));

		Component out = TRANSFORMER.transform(wrappedChat, ChatLinkContext.create(cfg, wrappedChat.getString(), samplePlayers()));
		List<LeafSpan> leaves = collectLeaves(out, Style.EMPTY);

		// Player header <> and command inside the wrapped line still get CatRealm Additions click events
		assertRunCommand(leaves, "<MohDragon>", "/player show MohDragon");
		LeafSpan cmdSpan = leaves.stream()
				.filter(s -> s.text().equals(" /to by nekofumi_yuyu"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom cmdClick = assertInstanceOf(ClickEvent.Custom.class, cmdSpan.style().getClickEvent());
		assertEquals("/to by nekofumi_yuyu", assertInstanceOf(StringTag.class, cmdClick.payload().orElseThrow()).value());

		// Unmatched prose keeps MyCompass's click-to-whisper fallback
		LeafSpan tailSpan = leaves.stream()
				.filter(s -> s.text().equals(" 找我"))
				.findFirst()
				.orElseThrow();
		ClickEvent.SuggestCommand fallbackWhisper = assertInstanceOf(ClickEvent.SuggestCommand.class, tailSpan.style().getClickEvent());
		assertEquals("/msg MohDragon ", fallbackWhisper.command());

		// 2. Whisper reply button is suppressed when MyCompass is installed
		Component whisper = Component.literal("[M] <MohDragon> → <我> 哈囉");
		Component whisperOut = TRANSFORMER.transform(whisper, ChatLinkContext.create(cfg, whisper.getString(), samplePlayers()));
		assertFalse(whisperOut.getString().contains(ChatLinkIcons.REPLY_GLYPH));
		assertFalse(whisperOut.getString().contains(ChatLinkIcons.RESEND_GLYPH));

		// 3. MyCompass RoomInvite mail wrapper (RunCommand) is preserved untouched
		ClickEvent inviteClick = new ClickEvent.RunCommand("/mycompass room invite 1");
		Component inviteMail = Component.empty()
				.append(Component.literal("收到了由 'MohDragon' 發送來的新郵件 [邀請你加入他的房間]"))
				.withStyle(style -> style
						.withClickEvent(inviteClick)
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("mycompass.invite.hover", "MohDragon"))));
		Component inviteOut = TRANSFORMER.transform(inviteMail, ChatLinkContext.create(cfg, inviteMail.getString(), samplePlayers()));
		assertTrue(collectLeaves(inviteOut, Style.EMPTY).stream()
				.allMatch(s -> inviteClick.equals(s.style().getClickEvent())));

		// 4. Plain mail notification skips built-in /mail click under MyCompass and does not link sender player
		Component plainMail = Component.literal("收到了由 'MohDragon' 發送來的新郵件 [哈囉]");
		Component plainMailOut = TRANSFORMER.transform(plainMail, ChatLinkContext.create(cfg, plainMail.getString(), samplePlayers()));
		List<LeafSpan> plainMailLeaves = collectLeaves(plainMailOut, Style.EMPTY);
		assertTrue(plainMailLeaves.stream().allMatch(s -> s.style().getClickEvent() == null));
	}

	@Test
	void playerHoverShowsOnlyActionHintAndCommandPreview() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		GatewayPlayerIndex.Snapshot players = GatewayPlayerIndex.fromEntries(List.of(
				new GatewayPlayerIndex.PlayerEntry(
						"Ice_CatBear",
						UUID.fromString("dc21480e-91c4-4228-a4d3-8b01e7604080"),
						"IceBear",
						GatewayPlayerIndex.Relation.ROOM_MEMBER,
						true,
						false,
						false,
						""
				)
		));

		Component msg = Component.literal("<IceBear(Ice_CatBear)> hi");
		Component out = TRANSFORMER.transform(msg, ChatLinkContext.create(cfg, msg.getString(), players));
		List<LeafSpan> leaves = collectLeaves(out, Style.EMPTY);

		LeafSpan headerLeaf = leaves.stream().filter(s -> s.text().equals("<IceBear(Ice_CatBear)>")).findFirst().orElseThrow();
		assertEquals("/player show Ice_CatBear", assertInstanceOf(ClickEvent.RunCommand.class, headerLeaf.style().getClickEvent()).command());
		HoverEvent.ShowText hover = assertInstanceOf(HoverEvent.ShowText.class, headerLeaf.style().getHoverEvent());
		String[] lines = hover.value().getString().split("\\R");
		assertEquals(2, lines.length);
		assertEquals(ChatLinkIcons.LEFT_CLICK_GLYPH + " gui.catrealm-additions.chat_links.hover.player_action", lines[0]);
		assertEquals(ChatLinkIcons.COMMAND_GLYPH + " /player show Ice_CatBear", lines[1]);

		// Direct player-show and mail click extractors bypass vanilla's confirmation screen safely
		assertEquals("Ice_CatBear", ChatLinkService.extractDirectPlayerShowTarget("/player show Ice_CatBear"));
		assertEquals(".catniplive", ChatLinkService.extractDirectPlayerShowTarget("player show .catniplive"));
		assertEquals(".EyedKnot6060", ChatLinkService.extractDirectPlayerShowTarget("/player show .EyedKnot6060"));
		assertEquals(null, ChatLinkService.extractDirectPlayerShowTarget("/mail"));
		assertEquals(null, ChatLinkService.extractDirectPlayerShowTarget("/player show Ice_CatBear extra"));
		assertEquals(null, ChatLinkService.extractDirectPlayerShowTarget("/player rank Ice_CatBear"));
		assertEquals("mail", ChatLinkService.extractDirectCommand("/mail"));
		assertEquals("mail", ChatLinkService.extractDirectCommand("mail"));
		assertEquals("player show Ice_CatBear", ChatLinkService.extractDirectCommand("/player show Ice_CatBear"));
		assertEquals(null, ChatLinkService.extractDirectCommand("/mail pay Ice_CatBear"));
		assertEquals(null, ChatLinkService.extractDirectCommand("/fishing quit"));
	}

	@Test
	void whisperPartyPlayersAreClickableAcrossEntireAngleBracketsEvenWhenOfflineOrNotInGatewayIndex() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription serverBadgeFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "badges"));
		FontDescription serverRankFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "ranks"));

		// 1. Outgoing whisper to 系統貓(system_cat) with empty GatewayPlayerIndex
		Component systemCatWhisper = Component.empty()
				.append(Component.empty().withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)))
						.append(Component.literal("\uE003").withStyle(Style.EMPTY.withFont(serverBadgeFont)))
						.append(Component.literal(" <"))
						.append(Component.translatable("plugins.chat_manager.me"))
						.append(Component.literal("> → <"))
						.append(Component.literal("7").withStyle(Style.EMPTY.withFont(serverRankFont)))
						.append(Component.literal("系統貓").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x5B9632))))
						.append(Component.literal("(system_cat)"))
						.append(Component.literal("> a")));

		Component sysOut = TRANSFORMER.transform(
				systemCatWhisper,
				ChatLinkContext.create(cfg, systemCatWhisper.getString(), GatewayPlayerIndex.Snapshot.EMPTY)
		);
		List<LeafSpan> sysLeaves = collectLeaves(sysOut, Style.EMPTY);
		assertRunCommand(sysLeaves, "<", "/player show system_cat");
		assertRunCommand(sysLeaves, "7", "/player show system_cat");
		assertRunCommand(sysLeaves, "系統貓", "/player show system_cat");
		assertRunCommand(sysLeaves, "(system_cat)", "/player show system_cat");
		assertRunCommand(sysLeaves, ">", "/player show system_cat");
		LeafSpan sysLeaf = sysLeaves.stream().filter(s -> s.text().equals("系統貓")).findFirst().orElseThrow();
		String[] sysHoverLines = assertInstanceOf(HoverEvent.ShowText.class, sysLeaf.style().getHoverEvent())
				.value().getString().split("\\R");
		assertEquals(2, sysHoverLines.length);
		assertEquals(ChatLinkIcons.LEFT_CLICK_GLYPH + " gui.catrealm-additions.chat_links.hover.player_action", sysHoverLines[0]);
		assertEquals(ChatLinkIcons.COMMAND_GLYPH + " /player show system_cat", sysHoverLines[1]);
		// Body text outside <...> must not inherit the player click event
		LeafSpan bodyLeaf = sysLeaves.stream().filter(s -> s.text().equals(" a")).findFirst().orElseThrow();
		assertEquals(null, bodyLeaf.style().getClickEvent());

		// 2. Outgoing whisper to offline Bedrock player <.catniplive> even when whisperReply button is disabled
		cfg.whisperReply = false;
		Component bedrockWhisper = Component.literal("[M] <我> → <.catniplive> a");
		Component bedrockOut = TRANSFORMER.transform(
				bedrockWhisper,
				ChatLinkContext.create(cfg, bedrockWhisper.getString(), GatewayPlayerIndex.Snapshot.EMPTY)
		);
		List<LeafSpan> bedrockLeaves = collectLeaves(bedrockOut, Style.EMPTY);
		assertRunCommand(bedrockLeaves, "<.catniplive>", "/player show .catniplive");
		assertTrue(bedrockLeaves.stream().filter(s -> s.text().contains("我")).allMatch(s -> s.style().getClickEvent() == null));

		// 3. Incoming whisper with Tab display nickname resolved to real username
		Component incomingNick = Component.literal("[M] <小貓咪> → <我> 哈囉");
		Component incomingOut = TRANSFORMER.transform(
				incomingNick,
				ChatLinkContext.create(cfg, incomingNick.getString(), GatewayPlayerIndex.Snapshot.EMPTY, Map.of("小貓咪", "TabCatPlayer"))
		);
		assertRunCommand(collectLeaves(incomingOut, Style.EMPTY), "<小貓咪>", "/player show TabCatPlayer");
	}

	@Test
	void normalChatBedrockAndJavaHeadersLinkEntireAngleBracketsIncludingInsertedPlayerHead() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription rankFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "ranks"));
		PlayerHeadEnhancer.FaceLookup readyFaces = query -> new PlayerFaceCache.LookupResult(
				PlayerFaceCache.LookupState.READY,
				PlayerFaceCache.computeCacheKey(query)
		);

		// 1. Cross-server global chat Bedrock player: <[head][flame]PizzaOvO(.EyedKnot6060)> [sticker]
		//    Not present in GatewayPlayerIndex / local Tab list.
		Component bedrockChat = Component.empty()
				.append(Component.literal("<"))
				.append(Component.literal("\uE020").withStyle(Style.EMPTY.withFont(rankFont)))
				.append(Component.literal("PizzaOvO").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF55FF))))
				.append(Component.literal("(.EyedKnot6060)").withStyle(ChatFormatting.GRAY))
				.append(Component.literal("> 貼圖"));

		Component bedrockOut = TRANSFORMER.transform(
				bedrockChat,
				ChatLinkContext.create(cfg, bedrockChat.getString(), GatewayPlayerIndex.Snapshot.EMPTY),
				readyFaces,
				null
		);
		List<LeafSpan> bedrockLeaves = collectLeaves(bedrockOut, Style.EMPTY);
		assertRunCommand(bedrockLeaves, "<", "/player show .EyedKnot6060");
		assertRunCommand(bedrockLeaves, PlayerHeadEnhancer.HEAD_GLYPH, "/player show .EyedKnot6060");
		assertRunCommand(bedrockLeaves, "\uE020", "/player show .EyedKnot6060");
		assertRunCommand(bedrockLeaves, "PizzaOvO", "/player show .EyedKnot6060");
		assertRunCommand(bedrockLeaves, "(.EyedKnot6060)", "/player show .EyedKnot6060");
		assertRunCommand(bedrockLeaves, ">", "/player show .EyedKnot6060");
		LeafSpan bodyAfterHeader = bedrockLeaves.stream().filter(s -> s.text().equals(" 貼圖")).findFirst().orElseThrow();
		assertEquals(null, bodyAfterHeader.style().getClickEvent());

		// 2. Bedrock ID split across separate siblings inside <...> still resolves with leading dot
		Component splitBedrockChat = Component.empty()
				.append(Component.literal("<"))
				.append(Component.literal("PizzaOvO"))
				.append(Component.literal("("))
				.append(Component.literal("."))
				.append(Component.literal("EyedKnot6060"))
				.append(Component.literal(")"))
				.append(Component.literal("> hi"));
		Component splitBedrockOut = TRANSFORMER.transform(
				splitBedrockChat,
				ChatLinkContext.create(cfg, splitBedrockChat.getString(), GatewayPlayerIndex.Snapshot.EMPTY)
		);
		List<LeafSpan> splitLeaves = collectLeaves(splitBedrockOut, Style.EMPTY);
		assertRunCommand(splitLeaves, "<", "/player show .EyedKnot6060");
		assertRunCommand(splitLeaves, "PizzaOvO", "/player show .EyedKnot6060");
		assertRunCommand(splitLeaves, ".", "/player show .EyedKnot6060");
		assertRunCommand(splitLeaves, "EyedKnot6060", "/player show .EyedKnot6060");
		assertRunCommand(splitLeaves, ">", "/player show .EyedKnot6060");

		// 3. Cross-server Java player header <[icon]Ghost_Sister> + async head backfill inherits click & hover
		Component javaChat = Component.empty()
				.append(Component.literal("<"))
				.append(Component.literal("\uE021").withStyle(Style.EMPTY.withFont(rankFont)))
				.append(Component.literal("Ghost_Sister"))
				.append(Component.literal("> 撤離前又出了一個3星"));
		Component[] pendingTarget = new Component[1];
		String[] pendingKey = new String[1];
		int[] pendingOffset = new int[]{-1};
		Component javaOut = TRANSFORMER.transform(
				javaChat,
				ChatLinkContext.create(cfg, javaChat.getString(), GatewayPlayerIndex.Snapshot.EMPTY),
				q -> new PlayerFaceCache.LookupResult(PlayerFaceCache.LookupState.PENDING, PlayerFaceCache.computeCacheKey(q)),
				(target, key, offset) -> {
					pendingTarget[0] = target;
					pendingKey[0] = key;
					pendingOffset[0] = offset;
				}
		);
		assertFalse(javaOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
		assertEquals(javaOut, pendingTarget[0]);
		Component backfilled = PlayerHeadEnhancer.insertHeadAtOffset(pendingTarget[0], pendingOffset[0], pendingKey[0]);
		List<LeafSpan> backfilledLeaves = collectLeaves(backfilled, Style.EMPTY);
		assertRunCommand(backfilledLeaves, "<", "/player show Ghost_Sister");
		assertRunCommand(backfilledLeaves, PlayerHeadEnhancer.HEAD_GLYPH, "/player show Ghost_Sister");
		assertRunCommand(backfilledLeaves, "\uE021", "/player show Ghost_Sister");
		assertRunCommand(backfilledLeaves, "Ghost_Sister", "/player show Ghost_Sister");
		assertRunCommand(backfilledLeaves, ">", "/player show Ghost_Sister");
		assertEquals(null, backfilledLeaves.stream().filter(s -> s.text().equals(" 撤離前又出了一個3星")).findFirst().orElseThrow().style().getClickEvent());
	}

	@Test
	void commandsSplitByServerInjectedPlayerSpriteAreParsedInFullAndNonCommandSpritesPreserved() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription imageFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("minecraft", "image"));

		// 1. Exact structure from CatRealm /cradd chat debug:
		//    {extra=[literal("/mail pay ", #BFBFBF), ObjectContents[PlayerSprite](white), literal("Ice_CatBear 1", #BFBFBF)]}
		Component exactBugMsg = Component.empty()
				.append(Component.literal("\u0088").withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withFont(imageFont)))
				.append(Component.literal(" "))
				.append(Component.literal("<"))
				.append(Component.literal("C").withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withFont(imageFont)))
				.append(Component.literal("Ice_CatBear").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF4848))))
				.append(Component.literal(">"))
				.append(Component.literal(" "))
				.append(Component.empty()
						.append(Component.literal("/mail pay ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF))))
						.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("Ice_CatBear"), true))
								.withStyle(ChatFormatting.WHITE))
						.append(Component.literal("Ice_CatBear 1").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)))));

		Component exactOut = TRANSFORMER.transform(exactBugMsg, ChatLinkContext.create(cfg, exactBugMsg.getString(), samplePlayers()));
		List<LeafSpan> exactLeaves = collectLeaves(exactOut, Style.EMPTY);
		LeafSpan cmdLeaf = exactLeaves.stream()
				.filter(s -> s.text().equals(" /mail pay Ice_CatBear 1"))
				.findFirst()
				.orElseThrow(() -> new AssertionError("Expected full /mail pay Ice_CatBear 1 chip, got: " + exactOut.getString()));
		ClickEvent.Custom cmdClick = assertInstanceOf(ClickEvent.Custom.class, cmdLeaf.style().getClickEvent());
		assertEquals("/mail pay Ice_CatBear 1", assertInstanceOf(StringTag.class, cmdClick.payload().orElseThrow()).value());

		// 2. Parent-colored code-span container wrapping PlayerSprite
		Component parentColoredCodeSpan = Component.empty()
				.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF)))
				.append(Component.literal("/mail pay "))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("Ice_CatBear"), true))
						.withStyle(ChatFormatting.WHITE))
				.append(Component.literal("Ice_CatBear 1"));
		Component parentColoredOut = TRANSFORMER.transform(
				parentColoredCodeSpan,
				ChatLinkContext.create(cfg, parentColoredCodeSpan.getString(), samplePlayers())
		);
		LeafSpan parentCmdLeaf = collectLeaves(parentColoredOut, Style.EMPTY).stream()
				.filter(s -> s.text().equals(" /mail pay Ice_CatBear 1"))
				.findFirst()
				.orElseThrow();
		assertEquals("/mail pay Ice_CatBear 1",
				assertInstanceOf(StringTag.class,
						assertInstanceOf(ClickEvent.Custom.class, parentCmdLeaf.style().getClickEvent()).payload().orElseThrow()).value());

		// 3. Bare (non-code-span) command split by PlayerSprite must NOT be turned into a command chip
		Component bareSplit = Component.empty()
				.append(Component.literal("找 "))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("MohDragon"), true))
						.withStyle(ChatFormatting.WHITE))
				.append(Component.literal("MohDragon 輸入 /mail pay "))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("Ice_CatBear"), true))
						.withStyle(ChatFormatting.WHITE))
				.append(Component.literal("Ice_CatBear 1 謝謝"));
		Component bareOut = TRANSFORMER.transform(bareSplit, ChatLinkContext.create(cfg, bareSplit.getString(), samplePlayers()));
		assertFalse(bareOut.getString().contains(ChatLinkIcons.COMMAND_GLYPH));
		assertEquals(2, countPlayerSprites(bareOut), "PlayerSprites outside code spans must be preserved");

		// 4. Non-command dimmed code span with PlayerSprite must preserve the PlayerSprite
		Component nonCmdCodeSpan = Component.empty()
				.append(Component.literal("hello ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF))))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("Ice_CatBear"), true))
						.withStyle(ChatFormatting.WHITE))
				.append(Component.literal("Ice_CatBear").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF))));
		Component nonCmdOut = TRANSFORMER.transform(nonCmdCodeSpan, ChatLinkContext.create(cfg, nonCmdCodeSpan.getString(), samplePlayers()));
		assertEquals(1, countPlayerSprites(nonCmdOut));
	}

	@Test
	void inlineDiscordImageWithInsertionUrlBecomesClickableWhilePreservingPixelColors() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		String imageUrl = "https://cdn.discordapp.com/emojis/1560982860687740959.png?size=48";
		FontDescription imageFont = new FontDescription.Resource(Identifier.withDefaultNamespace("image"));
		TextColor pixelRed = TextColor.fromRgb(0xE20215);

		Component inlineImage = Component.empty()
				.withStyle(Style.EMPTY.withInsertion(imageUrl))
				.append(Component.empty()
						.append(Component.empty()
								.withStyle(Style.EMPTY.withFont(imageFont))
								.append(Component.literal("ĕ").withStyle(Style.EMPTY.withColor(pixelRed)))
								.append(Component.literal("ē"))));

		Component message = Component.empty()
				.append(Component.literal("<Ice_CatBear> "))
				.append(inlineImage);

		Component output = TRANSFORMER.transform(message, ChatLinkContext.create(cfg, message.getString(), samplePlayers()));
		List<LeafSpan> leaves = collectLeaves(output, Style.EMPTY);

		LeafSpan redPixel = leaves.stream()
				.filter(s -> s.text().equals("ĕ"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom click = assertInstanceOf(ClickEvent.Custom.class, redPixel.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_URL_ID, click.id());
		assertEquals(imageUrl, assertInstanceOf(StringTag.class, click.payload().orElseThrow()).value());
		assertEquals(pixelRed, redPixel.style().getColor(), "Inline image pixel colors must not be overwritten");
		assertEquals(imageUrl, redPixel.style().getInsertion(), "Original insertion URL must remain intact");
		assertEquals(imageFont, redPixel.style().getFont());
		HoverEvent.ShowText hover = assertInstanceOf(HoverEvent.ShowText.class, redPixel.style().getHoverEvent());
		assertTrue(hover.value().getString().contains(imageUrl));

		// When webLinks is disabled, inline image stays non-clickable.
		cfg.webLinks = false;
		Component disabledOut = TRANSFORMER.transform(message, ChatLinkContext.create(cfg, message.getString(), samplePlayers()));
		LeafSpan disabledPixel = collectLeaves(disabledOut, Style.EMPTY).stream()
				.filter(s -> s.text().equals("ĕ"))
				.findFirst()
				.orElseThrow();
		assertEquals(null, disabledPixel.style().getClickEvent());
	}

	@Test
	void inlineDiscordImageInsideMyCompassWrapperStillBecomesClickable() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		String attachmentUrl = "https://cdn.discordapp.com/attachments/111/222/cat.png";
		FontDescription imageFont = new FontDescription.Resource(Identifier.withDefaultNamespace("image"));

		Component wrapped = Component.empty()
				.withStyle(Style.EMPTY
						.withClickEvent(new ClickEvent.SuggestCommand("/msg MohDragon "))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("myfriends.chat.whisper"))))
				.append(Component.literal("<MohDragon> "))
				.append(Component.empty()
						.withStyle(Style.EMPTY.withInsertion(attachmentUrl))
						.append(Component.empty()
								.withStyle(Style.EMPTY.withFont(imageFont))
								.append(Component.literal("ĕ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFFFFFF))))));

		Component output = TRANSFORMER.transform(wrapped, ChatLinkContext.create(cfg, wrapped.getString(), samplePlayers()));
		LeafSpan pixel = collectLeaves(output, Style.EMPTY).stream()
				.filter(s -> s.text().equals("ĕ"))
				.findFirst()
				.orElseThrow();
		ClickEvent.Custom click = assertInstanceOf(ClickEvent.Custom.class, pixel.style().getClickEvent());
		assertEquals(ChatLinkService.CONFIRM_URL_ID, click.id());
		assertEquals(attachmentUrl, assertInstanceOf(StringTag.class, click.payload().orElseThrow()).value());
	}

	@Test
	void translatableChatWrapperIsNotFalselyBoundAsWholeHeaderLink() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component wrapped = Component.translatableWithFallback(
				"chat.type.text",
				"<%s> %s",
				Component.literal("MohDragon"),
				Component.literal("hello world")
		);

		Component output = TRANSFORMER.transform(
				wrapped,
				ChatLinkContext.create(cfg, wrapped.getString(), samplePlayers())
		);
		assertEquals(null, output.getStyle().getClickEvent(),
				"Outer TranslatableContents chat wrapper must not be bound as a header link");
	}

	@Test
	void mergeWithOnlinePlayersReusesGatewayNickIndexWhenNoNickConflicts() {
		GatewayPlayerIndex.Snapshot gateway = samplePlayers();
		GatewayPlayerIndex.PlayerEntry online = GatewayPlayerIndex.PlayerEntry.onlinePlayer(
				"FreshOnlinePlayer",
				UUID.fromString("99999999-9999-9999-9999-999999999999")
		);
		GatewayPlayerIndex.Snapshot merged = GatewayPlayerIndex.mergeWithOnlinePlayers(gateway, List.of(online));
		assertTrue(merged.byLowerNick() == gateway.byLowerNick(), "Expected nick map reuse when online players have no nicks");
		assertTrue(merged.sortedLowerNicks() == gateway.sortedLowerNicks(), "Expected sortedLowerNicks reuse");
		assertEquals("FreshOnlinePlayer", merged.findByName("freshonlineplayer").name());
		assertEquals("Ice_CatBear", merged.findByNick("aaaaaaaaaa").name());

		// When an online player's real name shadows an existing nick, nick map is rebuilt cleanly
		GatewayPlayerIndex.PlayerEntry shadowingOnline = GatewayPlayerIndex.PlayerEntry.onlinePlayer("AAAAAAAAAA", null);
		GatewayPlayerIndex.Snapshot rebuilt = GatewayPlayerIndex.mergeWithOnlinePlayers(gateway, List.of(shadowingOnline));
		assertEquals(null, rebuilt.findByNick("AAAAAAAAAA"));
		assertEquals("AAAAAAAAAA", rebuilt.findByName("AAAAAAAAAA").name());
	}

	private static int countPlayerSprites(Component component) {
		int count = (component.getContents() instanceof net.minecraft.network.chat.contents.ObjectContents obj
				&& obj.contents() instanceof PlayerSprite) ? 1 : 0;
		for (Component sibling : component.getSiblings()) {
			count += countPlayerSprites(sibling);
		}
		return count;
	}

	private static LeafSpan findGlyphLeaf(Component component, String glyph) {
		return collectLeaves(component, Style.EMPTY).stream()
				.filter(s -> s.text().equals(glyph))
				.findFirst()
				.orElseThrow(() -> new AssertionError("Missing glyph " + glyph + " in: " + component.getString()));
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
