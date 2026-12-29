package ice.catrealmadditions.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Matches known player names (including Bedrock leading-dot names and rank-icon adjacent names)
 * and known Gateway nicknames in chat text, linking them to {@code /player show <name>}.
 */
public final class PlayerLinkRule implements ChatLinkRule {
	static final Pattern NAME_TOKEN_PATTERN = Pattern.compile("(?<![A-Za-z0-9_])(\\.?[A-Za-z0-9_]{1,16})(?![A-Za-z0-9_])");

	@Override
	public List<ChatLinkMatch> findMatches(String text, ChatLinkContext context) {
		if (!context.config().playerLinks || context.mailNotification() || context.players().playerCount() == 0) {
			return List.of();
		}

		List<ChatLinkMatch> matches = new ArrayList<>();
		GatewayPlayerIndex.Snapshot players = context.players();

		// 1. Fast token scan for real Java/Bedrock player names
		Matcher matcher = NAME_TOKEN_PATTERN.matcher(text);
		while (matcher.find()) {
			int start = matcher.start(1);
			int end = matcher.end(1);
			String token = matcher.group(1);

			GatewayPlayerIndex.PlayerEntry entry = players.findByName(token);
			if (entry == null) {
				// If a leading '.' was sentence punctuation immediately followed by a Java player name,
				// try the name without the leading dot.
				if (token.startsWith(".") && token.length() > 1) {
					entry = players.findByName(token.substring(1));
					if (entry != null) {
						start += 1;
						token = token.substring(1);
					}
				}
			}
			if (entry == null) {
				continue;
			}

			// Guard very short 1-2 character names so common English words aren't false-matched in prose.
			if (token.length() <= 2 && !isEnclosedLikePlayerTag(text, start, end)) {
				continue;
			}

			matches.add(createMatch(start, end, entry));
		}

		// 2. Scan known Gateway nicknames (longest first) for friends/members
		List<String> sortedNicks = players.sortedNicks();
		if (!sortedNicks.isEmpty()) {
			String lowerText = text.toLowerCase(Locale.ROOT);
			for (String nick : sortedNicks) {
				String lowerNick = nick.toLowerCase(Locale.ROOT);
				int searchFrom = 0;
				while (searchFrom < lowerText.length()) {
					int found = lowerText.indexOf(lowerNick, searchFrom);
					if (found < 0) {
						break;
					}
					int end = found + lowerNick.length();
					if (hasValidNickBoundary(text, found, end)) {
						GatewayPlayerIndex.PlayerEntry entry = players.findByNick(nick);
						if (entry != null) {
							matches.add(createMatch(found, end, entry));
						}
					}
					searchFrom = end;
				}
			}
		}

		return matches;
	}

	private static boolean isEnclosedLikePlayerTag(String text, int start, int end) {
		char before = start > 0 ? text.charAt(start - 1) : '\0';
		char after = end < text.length() ? text.charAt(end) : '\0';
		boolean leftTag = before == '<' || before == '(' || before == '\'' || before == '"'
				|| before == '[' || Character.getType(before) == Character.PRIVATE_USE;
		boolean rightTag = after == '>' || after == ')' || after == '\'' || after == '"'
				|| after == ']' || after == ' ' || after == '\0';
		return leftTag && rightTag;
	}

	private static boolean hasValidNickBoundary(String text, int start, int end) {
		if (start > 0 && isAsciiWordChar(text.charAt(start)) && isAsciiWordChar(text.charAt(start - 1))) {
			return false;
		}
		if (end < text.length() && isAsciiWordChar(text.charAt(end - 1)) && isAsciiWordChar(text.charAt(end))) {
			return false;
		}
		return true;
	}

	private static boolean isAsciiWordChar(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
	}

	private static ChatLinkMatch createMatch(
			int start,
			int end,
			GatewayPlayerIndex.PlayerEntry entry
	) {
		ClickEvent clickEvent = createPlayerClickEvent(entry.name());
		HoverEvent hoverEvent = buildPlayerHover(entry.name());
		return new ChatLinkMatch(
				start,
				end,
				ChatLinkMatch.PRIORITY_PLAYER,
				clickEvent,
				hoverEvent,
				entry.name()
		);
	}

	static ClickEvent createPlayerClickEvent(String playerName) {
		return new ClickEvent.RunCommand("/player show " + playerName);
	}

	static HoverEvent buildPlayerHover(String playerName) {
		String command = "/player show " + playerName;
		MutableComponent tooltip = ChatLinkIcons.actionHint(
						Component.translatable("gui.catrealm-additions.chat_links.hover.player_action")
								.withStyle(ChatFormatting.WHITE))
				.append(Component.literal("\n"))
				.append(ChatLinkIcons.commandPreview(command));

		return new HoverEvent.ShowText(tooltip);
	}
}
