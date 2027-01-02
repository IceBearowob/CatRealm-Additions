package ice.catrealmsync.emoji;

import cat.realm.gateway.api.Emoji;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmojiChatHelperTest {
	private static final Emoji SAMPLE_EMOJI = new Emoji(
			1344341008397107311L,
			false,
			"cat_wave",
			"",
			URI.create("https://cdn.discordapp.com/emojis/1344341008397107311.webp?size=48&name=cat_wave"),
			URI.create("https://cdn.discordapp.com/emojis/1344341008397107311.png"),
			URI.create("https://cdn.discordapp.com/emojis/1344341008397107311.gif")
	);

	private static final Emoji SAMPLE_STICKER = new Emoji(
			1372931209462255687L,
			true,
			"貓咪敬禮",
			"😺 🫡",
			URI.create("https://media.discordapp.net/stickers/1372931209462255687.png?size=160"),
			URI.create("https://media.discordapp.net/stickers/1372931209462255687.png"),
			null
	);

	@Test
	void clickActionSendsImmediatelyWhenEmptyOrChannelPrefix() {
		var empty = EmojiChatHelper.resolveClickAction("", SAMPLE_EMOJI, false, true);
		assertEquals(EmojiChatHelper.ActionType.SEND_IMMEDIATELY, empty.type());
		assertEquals(SAMPLE_EMOJI.message().toString(), empty.text());

		var globalChannel = EmojiChatHelper.resolveClickAction("@", SAMPLE_EMOJI, false, true);
		assertEquals(EmojiChatHelper.ActionType.SEND_IMMEDIATELY, globalChannel.type());
		assertEquals("@" + SAMPLE_EMOJI.message(), globalChannel.text());

		var whisper = EmojiChatHelper.resolveClickAction("/msg IceBear", SAMPLE_STICKER, false, true);
		assertEquals(EmojiChatHelper.ActionType.SEND_IMMEDIATELY, whisper.type());
		assertEquals("/msg IceBear " + SAMPLE_STICKER.message(), whisper.text());
	}

	@Test
	void clickActionInsertsOnShiftOrExistingText() {
		var shiftEmpty = EmojiChatHelper.resolveClickAction("", SAMPLE_EMOJI, true, true);
		assertEquals(EmojiChatHelper.ActionType.INSERT_INTO_INPUT, shiftEmpty.type());
		assertEquals(SAMPLE_EMOJI.message().toString(), shiftEmpty.text());

		var typed = EmojiChatHelper.resolveClickAction("@哈囉", SAMPLE_EMOJI, false, true);
		assertEquals(EmojiChatHelper.ActionType.INSERT_INTO_INPUT, typed.type());
		assertEquals(SAMPLE_EMOJI.message().toString(), typed.text());

		var prefixDisabled = EmojiChatHelper.resolveClickAction("@", SAMPLE_EMOJI, false, false);
		assertEquals(EmojiChatHelper.ActionType.INSERT_INTO_INPUT, prefixDisabled.type());
	}

	@Test
	void searchMatchesNameAndTagsCaseInsensitively() {
		assertTrue(EmojiChatHelper.matchesQuery(SAMPLE_EMOJI, ""));
		assertTrue(EmojiChatHelper.matchesQuery(SAMPLE_EMOJI, "CAT"));
		assertTrue(EmojiChatHelper.matchesQuery(SAMPLE_STICKER, "敬禮 😺"));
		assertFalse(EmojiChatHelper.matchesQuery(SAMPLE_STICKER, "敬禮 dog"));

		String[] tokens = EmojiChatHelper.tokenizeQuery("  敬禮\t😺  ");
		assertEquals(2, tokens.length);
		assertEquals("敬禮", tokens[0]);
		assertEquals("😺", tokens[1]);
		assertTrue(EmojiChatHelper.matchesPrecomputed("貓咪敬禮", "😺 🫡", tokens));
		assertFalse(EmojiChatHelper.matchesPrecomputed("cat_wave", "", tokens));
		assertEquals(0, EmojiChatHelper.tokenizeQuery("   ").length);
	}

	@Test
	void validatesAllowedDiscordHostsOnly() {
		assertTrue(EmojiChatHelper.isAllowedDiscordUri(SAMPLE_EMOJI.image()));
		assertTrue(EmojiChatHelper.isAllowedDiscordUri(SAMPLE_STICKER.image()));
		assertFalse(EmojiChatHelper.isAllowedDiscordUri(URI.create("http://cdn.discordapp.com/emojis/1.png")));
		assertFalse(EmojiChatHelper.isAllowedDiscordUri(URI.create("https://cdn.discordapp.com:443/emojis/1.png")));
		assertFalse(EmojiChatHelper.isAllowedDiscordUri(URI.create("https://user@cdn.discordapp.com/emojis/1.png")));
		assertFalse(EmojiChatHelper.isAllowedDiscordUri(URI.create("https://evil.example.com/a.png")));
	}

	@Test
	void thumbnailSizeAppendedSafely() {
		assertEquals(
				URI.create("https://cdn.discordapp.com/emojis/1344341008397107311.png?size=64"),
				EmojiChatHelper.withThumbnailSize(SAMPLE_EMOJI.image(), 64)
		);
		assertEquals(
				SAMPLE_EMOJI.message(),
				EmojiChatHelper.withThumbnailSize(SAMPLE_EMOJI.message(), 64)
		);
	}

	@Test
	void snapshotFiltersInvalidAndSplitsStickers() {
		Emoji invalid = new Emoji(
				999L,
				false,
				"bad",
				"",
				URI.create("https://evil.example.com/x.png"),
				URI.create("https://evil.example.com/x.png"),
				null
		);
		EmojiSyncManager.Snapshot snapshot = EmojiSyncManager.buildSnapshot(List.of(SAMPLE_STICKER, invalid, SAMPLE_EMOJI));
		assertEquals(2, snapshot.totalCount());
		assertEquals(1, snapshot.emojiCount());
		assertEquals(1, snapshot.stickerCount());
		assertEquals("cat_wave", snapshot.emojis().getFirst().name());
		assertEquals("貓咪敬禮", snapshot.stickers().getFirst().name());
		assertEquals("cat_wave", snapshot.searchIndex().get(SAMPLE_EMOJI.id()).lowerName());
		assertEquals("😺 🫡", snapshot.searchIndex().get(SAMPLE_STICKER.id()).lowerTags());
	}

	@Test
	void splitsTextAndEmojiIntoOrderedSegments() {
		String emojiUrl = "https://media.discordapp.net/emojis/1560982864852426803.webp?size=48&quality=lossless";
		String stickerUrl = "https://media.discordapp.net/stickers/1372931209462255687.png?size=160";

		// 1. 文字 + 貼圖/表情
		assertEquals(
				List.of("喵", emojiUrl),
				EmojiChatHelper.splitMessageForCatRealm("喵 " + emojiUrl)
		);

		// 2. 文字1 + 貼圖/表情 + 文字2
		assertEquals(
				List.of("文字1", emojiUrl, "文字2"),
				EmojiChatHelper.splitMessageForCatRealm("文字1 " + emojiUrl + " 文字2")
		);

		// 保留頻道前綴 (@, !, #, $, ^)
		assertEquals(
				List.of("@早安", "@" + emojiUrl, "@大家"),
				EmojiChatHelper.splitMessageForCatRealm("@早安 " + emojiUrl + " 大家")
		);

		// 保留密語前綴 (/msg)
		assertEquals(
				List.of("/msg Alice 哈囉", "/msg Alice " + stickerUrl, "/msg Alice 晚安"),
				EmojiChatHelper.splitMessageForCatRealm("/msg Alice 哈囉 " + stickerUrl + " 晚安")
		);

		// 多個表情連續
		assertEquals(
				List.of("前", emojiUrl, stickerUrl, "後"),
				EmojiChatHelper.splitMessageForCatRealm("前 " + emojiUrl + " " + stickerUrl + " 後")
		);

		// 單純網址與一般指令不拆段
		assertEquals(List.of("@" + emojiUrl), EmojiChatHelper.splitMessageForCatRealm("@" + emojiUrl));
		assertEquals(List.of("/cradd status"), EmojiChatHelper.splitMessageForCatRealm("/cradd status"));
		assertEquals(List.of("純文字訊息"), EmojiChatHelper.splitMessageForCatRealm("純文字訊息"));
	}

	@Test
	void chatButtonHiddenWhenEmojiSyncNotInitialized() {
		assertFalse(EmojiSyncManager.shouldShowChatButton());
	}
}
