package ice.catrealmadditions.chat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChatLogCleanFeatureTest {
	private static final FontDescription CUSTOM_ICON_FONT =
			new FontDescription.Resource(Identifier.fromNamespaceAndPath("catrealm", "icons"));
	private static final FontDescription IMAGE_FONT =
			new FontDescription.Resource(Identifier.withDefaultNamespace("image"));

	@BeforeEach
	void resetLearnedIcons() {
		ChatLogCleanFeature.clearLearnedChannelIcons();
	}

	@Test
	void stripsAvatarGlyphsPreservesChannelAndAppendsRealId() {
		MutableComponent msg = Component.empty()
				.append(Component.literal("[12:34:56] "))
				.append(Component.literal("\u0084").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("\uE100").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("<"))
				.append(Component.literal("冰熊").withStyle(Style.EMPTY
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("(Ice_CatBear)\n點擊查看")))))
				.append(Component.literal("> 哈囉貓域"));

		assertEquals("[@] <冰熊(Ice_CatBear)> 哈囉貓域", ChatLogCleanFeature.formatComponent(msg));
	}

	@Test
	void doesNotDuplicateRealIdWhenSenderMatches() {
		MutableComponent msg = Component.empty()
				.append(Component.literal("\u0087").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("<"))
				.append(Component.literal("Ice_CatBear").withStyle(Style.EMPTY
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("(Ice_CatBear)")))))
				.append(Component.literal("> hi"));

		assertEquals("[^] <Ice_CatBear> hi", ChatLogCleanFeature.formatComponent(msg));
	}

	@Test
	void learnsCustomChannelIconFromLegendAndAppliesLater() {
		MutableComponent legend = Component.empty()
				.append(Component.literal("\uE999").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal(" = 房間頻道"));
		ChatLogCleanFeature.formatComponent(legend);

		MutableComponent chat = Component.empty()
				.append(Component.literal("\uE999").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("<Alice> 測試"));

		assertEquals("[!] <Alice> 測試", ChatLogCleanFeature.formatComponent(chat));
	}

	@Test
	void collapsesImagePreviewWithOpenUrlAndInsertionUrl() {
		String pixels = "ě".repeat(20);
		String openUrl = "https://cdn.discordapp.com/attachments/1/2/cat.png";
		MutableComponent withOpenUrl = Component.empty()
				.append(Component.literal("<Alice> 看圖 "))
				.append(Component.literal(pixels).withStyle(Style.EMPTY
						.withFont(IMAGE_FONT)
						.withClickEvent(new ClickEvent.OpenUrl(URI.create(openUrl)))));

		assertEquals("<Alice> 看圖 [圖片: " + openUrl + "]", ChatLogCleanFeature.formatComponent(withOpenUrl));

		String insertionUrl = "https://cdn.discordapp.com/emojis/123456.png?size=48";
		MutableComponent withInsertion = Component.empty()
				.append(Component.literal("<Alice> "))
				.append(Component.literal(pixels).withStyle(Style.EMPTY
						.withFont(IMAGE_FONT)
						.withInsertion(insertionUrl)));

		assertEquals("<Alice> [圖片: " + insertionUrl + "]", ChatLogCleanFeature.formatComponent(withInsertion));
	}

	@Test
	void omitsDuplicateUrlWhenPlainBodyAlreadyContainsIt() {
		String pixels = "ě".repeat(20);
		String url = "https://cdn.discordapp.com/attachments/1/2/cat.png";
		MutableComponent msg = Component.empty()
				.append(Component.literal("<Alice> " + url + " "))
				.append(Component.literal(pixels).withStyle(Style.EMPTY
						.withFont(IMAGE_FONT)
						.withClickEvent(new ClickEvent.OpenUrl(URI.create(url)))));

		assertEquals("<Alice> " + url + " [圖片]", ChatLogCleanFeature.formatComponent(msg));
	}

	@Test
	void collapsesStandaloneImagePreviewAndIgnoresPlainSystemMessage() {
		String pixels = "ě".repeat(24);
		MutableComponent standaloneImage = Component.literal("系統圖示 ")
				.append(Component.literal(pixels).withStyle(Style.EMPTY.withFont(IMAGE_FONT)));

		assertEquals("系統圖示 [圖片]", ChatLogCleanFeature.formatComponent(standaloneImage));
		assertNull(ChatLogCleanFeature.formatComponent(Component.literal("歡迎來到貓域伺服器！")));
	}

	@Test
	void capsLearnedChannelIconsAt64Entries() {
		for (int i = 0; i < 70; i++) {
			String glyph = String.valueOf((char) (0xE200 + i));
			MutableComponent legend = Component.empty()
					.append(Component.literal(glyph).withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
					.append(Component.literal(" = 房間頻道"));
			ChatLogCleanFeature.formatComponent(legend);
		}
		// First 64 icons are learned; 65th+ are ignored once cap is reached
		MutableComponent firstChat = Component.empty()
				.append(Component.literal("\uE200").withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("<Alice> hi"));
		assertEquals("[!] <Alice> hi", ChatLogCleanFeature.formatComponent(firstChat));

		MutableComponent overflowChat = Component.empty()
				.append(Component.literal(String.valueOf((char) (0xE200 + 69))).withStyle(Style.EMPTY.withFont(CUSTOM_ICON_FONT)))
				.append(Component.literal("<Alice> hi"));
		assertEquals("<Alice> hi", ChatLogCleanFeature.formatComponent(overflowChat));
	}
}
