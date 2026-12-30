package ice.catrealmadditions.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Matches {@code https://} URLs in plain chat text, renders them in Minecraft blue
 * ({@link ChatFormatting#BLUE}), and binds a confirmation click event that opens
 * {@link net.minecraft.client.gui.screens.ConfirmLinkScreen}.
 */
public final class WebLinkRule implements ChatLinkRule {
	private static final String HTTPS_PREFIX = "https://";
	private static final int HTTPS_PREFIX_LEN = HTTPS_PREFIX.length();
	private static final int TOOLTIP_URL_WRAP_WIDTH = 72;

	@Override
	public List<ChatLinkMatch> findMatches(String text, ChatLinkContext context) {
		if (!context.config().webLinks || text.length() <= HTTPS_PREFIX_LEN) {
			return List.of();
		}

		List<ChatLinkMatch> matches = new ArrayList<>();
		int searchFrom = 0;
		int len = text.length();

		while (searchFrom < len) {
			int start = findHttpsPrefixIgnoreCase(text, searchFrom);
			if (start < 0) {
				break;
			}
			if (start > 0 && isAsciiWordOrSchemeChar(text.charAt(start - 1))) {
				searchFrom = start + HTTPS_PREFIX_LEN;
				continue;
			}

			int end = start + HTTPS_PREFIX_LEN;
			while (end < len && !isUrlStopChar(text.charAt(end))) {
				end++;
			}

			end = trimTrailingPunctuation(text, start, end);
			if (end <= start + HTTPS_PREFIX_LEN) {
				searchFrom = start + HTTPS_PREFIX_LEN;
				continue;
			}

			String matchedText = text.substring(start, end);
			URI uri = parseValidHttpsUri(matchedText);
			if (uri == null) {
				searchFrom = end;
				continue;
			}

			String canonicalUrl = uri.toASCIIString();
			String displayUrl = uri.toString();
			ClickEvent clickEvent = ChatLinkService.createConfirmUrlClickEvent(canonicalUrl);
			HoverEvent hoverEvent = buildLinkHover(displayUrl);
			MutableComponent blueDisplay = Component.literal(matchedText)
					.withStyle(Style.EMPTY.withColor(ChatFormatting.BLUE));

			matches.add(new ChatLinkMatch(
					start,
					end,
					ChatLinkMatch.PRIORITY_URL,
					clickEvent,
					hoverEvent,
					canonicalUrl,
					blueDisplay
			));
			searchFrom = end;
		}

		return matches;
	}

	/**
	 * Validates and parses a strict {@code https://} URI with a dotted hostname and no userinfo.
	 */
	public static @Nullable URI parseValidHttpsUri(@Nullable String rawUrl) {
		if (rawUrl == null || rawUrl.length() <= HTTPS_PREFIX_LEN) {
			return null;
		}
		String trimmed = rawUrl.trim();
		if (trimmed.length() <= HTTPS_PREFIX_LEN || !startsWithHttpsIgnoreCase(trimmed)) {
			return null;
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (Character.isWhitespace(c) || c < 0x20 || c == 0x7F) {
				return null;
			}
		}

		String normalized = HTTPS_PREFIX + trimmed.substring(HTTPS_PREFIX_LEN);
		URI uri;
		try {
			uri = URI.create(normalized);
		} catch (IllegalArgumentException e) {
			return null;
		}

		if (!uri.isAbsolute() || !"https".equalsIgnoreCase(uri.getScheme())) {
			return null;
		}
		if (uri.getRawUserInfo() != null) {
			return null;
		}
		String host = uri.getHost();
		if (!isValidHost(host)) {
			return null;
		}
		return uri;
	}

	public static @Nullable String normalizeHttpsUrl(@Nullable String rawUrl) {
		URI uri = parseValidHttpsUri(rawUrl);
		return uri != null ? uri.toASCIIString() : null;
	}

	public static HoverEvent buildLinkHover(String url) {
		return buildHover("gui.catrealm-additions.chat_links.hover.url_action", url);
	}

	public static HoverEvent buildImageLinkHover(String url) {
		return buildHover("gui.catrealm-additions.chat_links.hover.image_url_action", url);
	}

	private static HoverEvent buildHover(String actionKey, String url) {
		MutableComponent tooltip = Component.empty()
				.append(ChatLinkIcons.actionHint(
						Component.translatable(actionKey).withStyle(ChatFormatting.WHITE)))
				.append(Component.literal("\n"))
				.append(formatWrappedUrl(url));
		return new HoverEvent.ShowText(tooltip);
	}

	static MutableComponent formatWrappedUrl(String url) {
		if (url.length() <= TOOLTIP_URL_WRAP_WIDTH) {
			return Component.literal(url).withStyle(ChatFormatting.BLUE);
		}
		StringBuilder wrapped = new StringBuilder(url.length() + (url.length() / TOOLTIP_URL_WRAP_WIDTH));
		for (int i = 0; i < url.length(); i += TOOLTIP_URL_WRAP_WIDTH) {
			if (i > 0) {
				wrapped.append('\n');
			}
			wrapped.append(url, i, Math.min(url.length(), i + TOOLTIP_URL_WRAP_WIDTH));
		}
		return Component.literal(wrapped.toString()).withStyle(ChatFormatting.BLUE);
	}

	private static boolean startsWithHttpsIgnoreCase(String text) {
		return text.regionMatches(true, 0, HTTPS_PREFIX, 0, HTTPS_PREFIX_LEN);
	}

	private static int findHttpsPrefixIgnoreCase(String text, int fromIndex) {
		int limit = text.length() - HTTPS_PREFIX_LEN;
		for (int i = fromIndex; i <= limit; i++) {
			char c = text.charAt(i);
			if ((c == 'h' || c == 'H') && text.regionMatches(true, i, HTTPS_PREFIX, 0, HTTPS_PREFIX_LEN)) {
				return i;
			}
		}
		return -1;
	}

	private static boolean isAsciiWordOrSchemeChar(char c) {
		return (c >= 'a' && c <= 'z')
				|| (c >= 'A' && c <= 'Z')
				|| (c >= '0' && c <= '9')
				|| c == '_'
				|| c == ':';
	}

	private static boolean isUrlStopChar(char c) {
		if (Character.isWhitespace(c) || c < 0x20 || c == 0x7F) {
			return true;
		}
		return switch (c) {
			case '<', '>', '"', '\'', '`', '\\', '{', '}', '|',
					'，', '。', '、', '！', '？', '：', '；',
					'（', '）', '【', '】', '「', '」', '『', '』', '《', '》', '〈', '〉' -> true;
			default -> false;
		};
	}

	private static int trimTrailingPunctuation(String text, int start, int end) {
		while (end > start + HTTPS_PREFIX_LEN) {
			char last = text.charAt(end - 1);
			if (last == '.' || last == ',' || last == ';' || last == ':' || last == '!' || last == '?') {
				end--;
				continue;
			}
			if (last == ')' && hasUnmatchedClosing(text, start, end, '(', ')')) {
				end--;
				continue;
			}
			if (last == ']' && hasUnmatchedClosing(text, start, end, '[', ']')) {
				end--;
				continue;
			}
			break;
		}
		return end;
	}

	private static boolean hasUnmatchedClosing(String text, int start, int end, char openChar, char closeChar) {
		int open = 0;
		int close = 0;
		for (int i = start; i < end; i++) {
			char c = text.charAt(i);
			if (c == openChar) {
				open++;
			} else if (c == closeChar) {
				close++;
			}
		}
		return close > open;
	}

	private static boolean isValidHost(@Nullable String host) {
		if (host == null || host.isEmpty()) {
			return false;
		}
		String lower = host.toLowerCase(Locale.ROOT);
		int dot = lower.indexOf('.');
		if (dot <= 0 || lower.endsWith(".") || lower.contains("..")) {
			return false;
		}
		// Ensure the final TLD label has at least 2 ASCII letters (or valid punycode xn--).
		String tld = lower.substring(lower.lastIndexOf('.') + 1);
		if (tld.length() < 2) {
			return false;
		}
		if (tld.startsWith("xn--")) {
			return tld.length() > 4;
		}
		for (int i = 0; i < tld.length(); i++) {
			char c = tld.charAt(i);
			if (c < 'a' || c > 'z') {
				return false;
			}
		}
		return true;
	}
}
