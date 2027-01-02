package ice.catrealmsync.emoji;

import cat.realm.gateway.api.Emoji;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure helper utilities for CatRealm emoji search, URL validation, chat composition,
 * and automatic splitting of mixed text + Discord emoji/sticker messages.
 */
public final class EmojiChatHelper {
	public static final int MAX_CHAT_LENGTH = 256;
	private static final String CHANNEL_PREFIXES = "^!@#$";
	private static final Pattern WHISPER_PREFIX_PATTERN = Pattern.compile("^/(?i)(msg|tell|w)\\s+\\S+$");
	private static final Pattern WHISPER_WITH_BODY_PATTERN = Pattern.compile("^(/(?i)(?:msg|tell|w)\\s+\\S+\\s+)(.+)$");
	private static final Pattern DISCORD_MEDIA_URL_PATTERN = Pattern.compile(
			"https://(?:cdn\\.discordapp\\.com|media\\.discordapp\\.net)/(?:emojis|stickers)/[^\\s]+"
	);

	private EmojiChatHelper() {
	}

	public enum ActionType {
		SEND_IMMEDIATELY,
		INSERT_INTO_INPUT
	}

	public record ChatAction(ActionType type, String text) {
	}

	public static ChatAction resolveClickAction(
			@Nullable String currentInput,
			Emoji emoji,
			boolean shiftDown,
			boolean keepChannelPrefix
	) {
		String url = emoji.message().toString();
		if (shiftDown) {
			return new ChatAction(ActionType.INSERT_INTO_INPUT, url);
		}

		String trimmed = currentInput == null ? "" : currentInput.trim();
		if (trimmed.isEmpty()) {
			return new ChatAction(ActionType.SEND_IMMEDIATELY, url);
		}

		if (keepChannelPrefix) {
			if (trimmed.length() == 1 && isChannelPrefix(trimmed.charAt(0))) {
				String combined = trimmed + url;
				if (combined.length() <= MAX_CHAT_LENGTH) {
					return new ChatAction(ActionType.SEND_IMMEDIATELY, combined);
				}
				return new ChatAction(ActionType.SEND_IMMEDIATELY, url);
			}
			if (WHISPER_PREFIX_PATTERN.matcher(trimmed).matches()) {
				String combined = trimmed + " " + url;
				if (combined.length() <= MAX_CHAT_LENGTH) {
					return new ChatAction(ActionType.SEND_IMMEDIATELY, combined);
				}
				return new ChatAction(ActionType.INSERT_INTO_INPUT, url);
			}
		}

		return new ChatAction(ActionType.INSERT_INTO_INPUT, url);
	}

	/**
	 * Splits a chat message containing text mixed with Discord emoji/sticker URLs into ordered
	 * standalone segments so CatRealm renders each emoji/sticker as an image while preserving
	 * any leading channel prefix (^, !, @, #, $) or whisper target (/msg, /tell, /w).
	 */
	public static List<String> splitMessageForCatRealm(@Nullable String rawMessage) {
		if (rawMessage == null) {
			return List.of();
		}
		String trimmed = rawMessage.trim();
		if (trimmed.isEmpty()) {
			return List.of();
		}

		String prefix = "";
		String body = trimmed;

		if (trimmed.startsWith("/")) {
			Matcher whisper = WHISPER_WITH_BODY_PATTERN.matcher(trimmed);
			if (!whisper.matches()) {
				return List.of(trimmed);
			}
			prefix = whisper.group(1);
			body = whisper.group(2);
		} else if (trimmed.length() > 1 && isChannelPrefix(trimmed.charAt(0))) {
			prefix = trimmed.substring(0, 1);
			body = trimmed.substring(1);
		}

		Matcher urlMatcher = DISCORD_MEDIA_URL_PATTERN.matcher(body);
		List<String> segments = new ArrayList<>();
		int lastEnd = 0;
		boolean foundUrl = false;

		while (urlMatcher.find()) {
			String matchedUrl = urlMatcher.group();
			if (!isValidDiscordUrlString(matchedUrl)) {
				continue;
			}
			foundUrl = true;

			String before = body.substring(lastEnd, urlMatcher.start()).trim();
			if (!before.isEmpty()) {
				segments.add(combineWithPrefix(prefix, before));
			}
			segments.add(combineWithPrefix(prefix, matchedUrl));
			lastEnd = urlMatcher.end();
		}

		if (!foundUrl) {
			return List.of(trimmed);
		}

		String after = body.substring(lastEnd).trim();
		if (!after.isEmpty()) {
			segments.add(combineWithPrefix(prefix, after));
		}

		return segments.isEmpty() ? List.of(trimmed) : List.copyOf(segments);
	}

	private static String combineWithPrefix(String prefix, String segment) {
		if (prefix.isEmpty()) {
			return segment;
		}
		String combined = prefix + segment;
		if (combined.length() <= MAX_CHAT_LENGTH) {
			return combined;
		}
		return segment.length() <= MAX_CHAT_LENGTH ? segment : combined.substring(0, MAX_CHAT_LENGTH);
	}

	private static boolean isValidDiscordUrlString(String rawUrl) {
		try {
			return isAllowedDiscordUri(URI.create(rawUrl));
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	public static boolean isDirectSendInput(@Nullable String currentInput, boolean keepChannelPrefix) {
		String trimmed = currentInput == null ? "" : currentInput.trim();
		if (trimmed.isEmpty()) {
			return true;
		}
		if (!keepChannelPrefix) {
			return false;
		}
		return (trimmed.length() == 1 && isChannelPrefix(trimmed.charAt(0)))
				|| WHISPER_PREFIX_PATTERN.matcher(trimmed).matches();
	}

	public static boolean isChannelPrefix(char c) {
		return CHANNEL_PREFIXES.indexOf(c) >= 0;
	}

	private static final String[] EMPTY_TOKENS = new String[0];

	public static String[] tokenizeQuery(@Nullable String rawQuery) {
		if (rawQuery == null || rawQuery.isBlank()) {
			return EMPTY_TOKENS;
		}
		String lower = rawQuery.toLowerCase(Locale.ROOT);
		int len = lower.length();
		List<String> tokens = null;
		int i = 0;
		while (i < len) {
			while (i < len && Character.isWhitespace(lower.charAt(i))) {
				i++;
			}
			int start = i;
			while (i < len && !Character.isWhitespace(lower.charAt(i))) {
				i++;
			}
			if (i > start) {
				if (tokens == null) {
					tokens = new ArrayList<>(4);
				}
				tokens.add(lower.substring(start, i));
			}
		}
		return tokens == null ? EMPTY_TOKENS : tokens.toArray(String[]::new);
	}

	public static boolean matchesPrecomputed(String lowerName, String lowerTags, String[] lowerTokens) {
		for (String token : lowerTokens) {
			if (!lowerName.contains(token) && !lowerTags.contains(token)) {
				return false;
			}
		}
		return true;
	}

	public static boolean matchesQuery(Emoji emoji, @Nullable String rawQuery) {
		String[] tokens = tokenizeQuery(rawQuery);
		if (tokens.length == 0) {
			return true;
		}
		String name = emoji.name().toLowerCase(Locale.ROOT);
		String tags = emoji.tags().toLowerCase(Locale.ROOT);
		return matchesPrecomputed(name, tags, tokens);
	}

	public static boolean isAllowedDiscordUri(@Nullable URI uri) {
		if (uri == null || !uri.isAbsolute()) {
			return false;
		}
		if (!"https".equalsIgnoreCase(uri.getScheme())) {
			return false;
		}
		if (uri.getRawUserInfo() != null || uri.getPort() != -1) {
			return false;
		}
		String host = uri.getHost();
		if (host == null) {
			return false;
		}
		String lowerHost = host.toLowerCase(Locale.ROOT);
		return lowerHost.equals("cdn.discordapp.com") || lowerHost.equals("media.discordapp.net");
	}

	public static URI withThumbnailSize(URI original, int size) {
		if (!isAllowedDiscordUri(original)) {
			return original;
		}
		String query = original.getRawQuery();
		if (query != null && query.contains("size=")) {
			return original;
		}
		String raw = original.toString();
		String separator = (query == null || query.isEmpty()) ? "?" : "&";
		try {
			return URI.create(raw + separator + "size=" + size);
		} catch (IllegalArgumentException e) {
			return original;
		}
	}
}
