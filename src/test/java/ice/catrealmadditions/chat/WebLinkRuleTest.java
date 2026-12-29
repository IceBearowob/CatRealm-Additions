package ice.catrealmadditions.chat;

import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebLinkRuleTest {
	private final WebLinkRule rule = new WebLinkRule();

	private static ChatLinkContext defaultContext(String text) {
		return ChatLinkContext.create(new CatRealmConfig.ChatLinksConfig(), text, GatewayPlayerIndex.Snapshot.EMPTY);
	}

	@Test
	void matchesStandardDiscordAndYoutubeHttpsUrlsInBlue() {
		String text = "看這個 https://www.youtube.com/watch?v=wPUbv26AnMw 和 https://discord.gg/XdGzTBvED7";
		List<ChatLinkMatch> matches = rule.findMatches(text, defaultContext(text));

		assertEquals(2, matches.size());

		ChatLinkMatch yt = matches.get(0);
		assertEquals("https://www.youtube.com/watch?v=wPUbv26AnMw", text.substring(yt.start(), yt.end()));
		assertEquals(ChatLinkMatch.PRIORITY_URL, yt.priority());
		assertEquals("https://www.youtube.com/watch?v=wPUbv26AnMw", extractConfirmUrl(yt.clickEvent()));
		assertNotNull(yt.displayOverride());
		assertEquals(TextColor.fromLegacyFormat(ChatFormatting.BLUE), yt.displayOverride().getStyle().getColor());
		assertTrue(extractHoverText(yt.hoverEvent()).contains("https://www.youtube.com/watch?v=wPUbv26AnMw"));

		ChatLinkMatch dc = matches.get(1);
		assertEquals("https://discord.gg/XdGzTBvED7", text.substring(dc.start(), dc.end()));
		assertEquals("https://discord.gg/XdGzTBvED7", extractConfirmUrl(dc.clickEvent()));
	}

	@Test
	void ignoresHttpAndBareDomainsAndRejectsUnsafeSchemes() {
		String text = "catrealm.net http://catrealm.net www.youtube.com javascript:alert(1) file:///etc/passwd";
		List<ChatLinkMatch> matches = rule.findMatches(text, defaultContext(text));
		assertTrue(matches.isEmpty());

		assertNull(WebLinkRule.parseValidHttpsUri("http://catrealm.net"));
		assertNull(WebLinkRule.parseValidHttpsUri("catrealm.net"));
		assertNull(WebLinkRule.parseValidHttpsUri("https://localhost/test"));
		assertNull(WebLinkRule.parseValidHttpsUri("https://user@catrealm.net"));
		assertNull(WebLinkRule.parseValidHttpsUri("https://catrealm.net/has space"));
		assertNotNull(WebLinkRule.parseValidHttpsUri("HTTPS://catrealm.net/wiki"));
	}

	@Test
	void trimsTrailingPunctuationAndPreservesBalancedParentheses() {
		String text = "參考（https://en.wikipedia.org/wiki/Cat_(disambiguation)），或是 (https://catrealm.net/wiki)!";
		List<ChatLinkMatch> matches = rule.findMatches(text, defaultContext(text));

		assertEquals(2, matches.size());
		assertEquals("https://en.wikipedia.org/wiki/Cat_(disambiguation)",
				text.substring(matches.get(0).start(), matches.get(0).end()));
		assertEquals("https://catrealm.net/wiki",
				text.substring(matches.get(1).start(), matches.get(1).end()));
	}

	@Test
	void matchesLongDiscordAttachmentUrlAndWrapsTooltipLines() {
		String url = "https://cdn.discordapp.com/attachments/973112474477944905/1587527097881206936/2026-12-30-01-45-30.gif";
		List<ChatLinkMatch> matches = rule.findMatches(url, defaultContext(url));

		assertEquals(1, matches.size());
		assertEquals(url, extractConfirmUrl(matches.get(0).clickEvent()));

		String wrapped = WebLinkRule.formatWrappedUrl(url).getString();
		assertTrue(wrapped.contains("\n"));
		assertEquals(url, wrapped.replace("\n", ""));
	}

	@Test
	void respectsDisabledWebLinksConfig() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		cfg.webLinks = false;
		String text = "https://discord.gg/XdGzTBvED7";
		List<ChatLinkMatch> matches = rule.findMatches(text, ChatLinkContext.create(cfg, text, GatewayPlayerIndex.Snapshot.EMPTY));
		assertTrue(matches.isEmpty());
	}

	@Test
	void normalizesUppercaseHttpsScheme() {
		URI uri = WebLinkRule.parseValidHttpsUri("HTTPS://catrealm.net/test");
		assertNotNull(uri);
		assertEquals("https", uri.getScheme());
		assertEquals("https://catrealm.net/test", WebLinkRule.normalizeHttpsUrl("HTTPS://catrealm.net/test"));
	}

	private static String extractConfirmUrl(ClickEvent event) {
		ClickEvent.Custom custom = assertInstanceOf(ClickEvent.Custom.class, event);
		assertEquals(ChatLinkService.CONFIRM_URL_ID, custom.id());
		return assertInstanceOf(StringTag.class, custom.payload().orElseThrow()).value();
	}

	private static String extractHoverText(HoverEvent hoverEvent) {
		HoverEvent.ShowText showText = assertInstanceOf(HoverEvent.ShowText.class, hoverEvent);
		return showText.value().getString();
	}
}
