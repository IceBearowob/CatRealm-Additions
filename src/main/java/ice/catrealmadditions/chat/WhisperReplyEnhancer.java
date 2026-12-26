package ice.catrealmadditions.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects CatRealm private whisper messages ({@code [M] <我> → <target> ...} and
 * {@code [M] <sender> → <我> ...}) and appends a quick-reply / resend icon button
 * that suggests {@code /msg <player> } in chat.
 */
public final class WhisperReplyEnhancer {
	private static final String CATREALM_ME_KEY = "plugins.chat_manager.me";
	private static final Pattern VALID_PLAYER_NAME = Pattern.compile("^\\.?[A-Za-z0-9_]{1,16}$");
	private static final Pattern NAME_TOKEN_PATTERN = Pattern.compile("(?<![A-Za-z0-9_])(\\.?[A-Za-z0-9_]{1,16})(?![A-Za-z0-9_])");
	private static final Pattern TRAILING_PAREN_NAME_PATTERN = Pattern.compile("\\((\\.?[A-Za-z0-9_]{1,16})\\)\\s*$");
	private static final Pattern PAREN_NAME_PATTERN = Pattern.compile("\\((\\.?[A-Za-z0-9_]{1,16})\\)");
	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern PLAYER_HEAD_FALLBACK_PATTERN = Pattern.compile("\\[(?:[^\\[\\]]+\\s+head|unknown player head)]", Pattern.CASE_INSENSITIVE);
	private static final Pattern MSG_COMMAND_TARGET = Pattern.compile("^/?(?i)(?:msg|tell|w)\\s+(\\.?[A-Za-z0-9_]{1,16})(?:\\s|$)");
	private static final Pattern PLAYER_SHOW_TARGET = Pattern.compile("^/?(?i)player\\s+show\\s+(\\.?[A-Za-z0-9_]{1,16})(?:\\s|$)");

	private static final Pattern WHISPER_HEADER_PATTERN = Pattern.compile(
			"^(?:\\s*\\[\\d{2}:\\d{2}(?::\\d{2})?])?"
					+ "\\s*(?:(?:\\[(?i:M|MSG|W|PM|私訊|密語|Whisper)]|\\p{Co}+|[\\u200B-\\u200D\\uFEFF])\\s*)*"
					+ "<([^<>]{1,96})>\\s*(?:→|➜)\\s*<([^<>]{1,96})>(?:\\s|$)"
	);
	private static final Pattern CATREALM_WHISPER_HEADER_PATTERN = Pattern.compile(
			"^[^<>]{0,32}<([^<>]{1,96})>\\s*(?:→|➜)\\s*<([^<>]{1,96})>(?:\\s|$)"
	);

	private static final Map<String, String> BUILTIN_ALIASES = Map.of(
			"系統貓", "system_cat"
	);

	private WhisperReplyEnhancer() {
	}

	public enum Direction {
		OUTGOING,
		INCOMING
	}

	public record ParsedWhisper(
			Direction direction,
			String rawPartyText,
			int partyStart,
			int partyEnd
	) {
	}

	public static Component enhance(Component original, Component transformed, ChatLinkContext context) {
		if (!context.config().enabled || !context.config().whisperReply) {
			return transformed;
		}
		if (alreadyHasWhisperReplyButton(original) || alreadyHasWhisperReplyButton(transformed)) {
			return transformed;
		}

		ParsedWhisper parsed = parseHeader(original, context.fullMessageText());
		if (parsed == null) {
			return transformed;
		}

		String targetName = resolveTargetUsername(original, transformed, parsed, context);
		if (targetName == null || !isValidPlayerName(targetName)) {
			return transformed;
		}

		String cleanedParty = extractCleanPartyDisplayText(original, parsed);
		if (!cleanedParty.isEmpty()) {
			WhisperTargetTracker.rememberAlias(cleanedParty, targetName);
		}

		MutableComponent button = buildReplyButton(parsed.direction(), targetName);
		return Component.empty().append(transformed).append(button);
	}

	public static @Nullable ParsedWhisper parseHeader(String fullMessageText) {
		return parseHeader(null, fullMessageText);
	}

	public static @Nullable ParsedWhisper parseHeader(@Nullable Component original, String fullMessageText) {
		if (fullMessageText.isEmpty() || (!fullMessageText.contains("→") && !fullMessageText.contains("➜"))) {
			return null;
		}
		boolean hasCatRealmMe = original != null && hasChatManagerMeKey(original);
		Matcher matcher = (hasCatRealmMe ? CATREALM_WHISPER_HEADER_PATTERN : WHISPER_HEADER_PATTERN).matcher(fullMessageText);
		if (!matcher.find()) {
			return null;
		}

		String firstRaw = matcher.group(1);
		String secondRaw = matcher.group(2);
		boolean firstIsSelf = isSelfLabel(cleanPartyDisplayText(firstRaw))
				|| (hasCatRealmMe && spanContainsChatManagerMeKey(original, matcher.start(1), matcher.end(1)));
		boolean secondIsSelf = isSelfLabel(cleanPartyDisplayText(secondRaw))
				|| (hasCatRealmMe && spanContainsChatManagerMeKey(original, matcher.start(2), matcher.end(2)));
		if (firstIsSelf == secondIsSelf) {
			return null;
		}

		if (firstIsSelf) {
			return new ParsedWhisper(Direction.OUTGOING, secondRaw, matcher.start(2), matcher.end(2));
		}
		return new ParsedWhisper(Direction.INCOMING, firstRaw, matcher.start(1), matcher.end(1));
	}

	static String cleanPartyDisplayText(String raw) {
		if (raw.isEmpty()) {
			return "";
		}
		String stripped = LEGACY_FORMATTING_PATTERN.matcher(raw).replaceAll("");
		stripped = PLAYER_HEAD_FALLBACK_PATTERN.matcher(stripped).replaceAll("");
		StringBuilder sb = new StringBuilder(stripped.length());
		for (int i = 0; i < stripped.length(); ) {
			int cp = stripped.codePointAt(i);
			int type = Character.getType(cp);
			if (type != Character.PRIVATE_USE && type != Character.FORMAT) {
				sb.appendCodePoint(cp);
			}
			i += Character.charCount(cp);
		}
		return sb.toString().trim();
	}

	private static boolean isSelfLabel(String cleaned) {
		return cleaned.equals("我")
				|| cleaned.equals(CATREALM_ME_KEY)
				|| cleaned.equalsIgnoreCase("me")
				|| cleaned.equalsIgnoreCase("you");
	}

	private static boolean hasChatManagerMeKey(Component node) {
		if (node.getContents() instanceof TranslatableContents translatable) {
			if (CATREALM_ME_KEY.equals(translatable.getKey())) {
				return true;
			}
			for (Object arg : translatable.getArgs()) {
				if (arg instanceof Component argComponent && hasChatManagerMeKey(argComponent)) {
					return true;
				}
			}
		}
		for (Component sibling : node.getSiblings()) {
			if (hasChatManagerMeKey(sibling)) {
				return true;
			}
		}
		return false;
	}

	private static boolean spanContainsChatManagerMeKey(Component root, int spanStart, int spanEnd) {
		int[] cursor = new int[]{0};
		return walkForMeKey(root, cursor, spanStart, spanEnd);
	}

	private static boolean walkForMeKey(Component node, int[] cursor, int spanStart, int spanEnd) {
		int start = cursor[0];
		int selfLen = node.plainCopy().getString().length();
		int end = start + selfLen;
		cursor[0] = end;

		boolean overlaps = selfLen > 0
				? (start < spanEnd && end > spanStart)
				: (start >= spanStart && start <= spanEnd);
		if (overlaps && node.getContents() instanceof TranslatableContents translatable
				&& CATREALM_ME_KEY.equals(translatable.getKey())) {
			return true;
		}
		for (Component sibling : node.getSiblings()) {
			if (walkForMeKey(sibling, cursor, spanStart, spanEnd)) {
				return true;
			}
		}
		return false;
	}

	private static String extractCleanPartyDisplayText(Component original, ParsedWhisper parsed) {
		String defaultFontText = extractDefaultFontTextInSpan(original, parsed.partyStart(), parsed.partyEnd());
		String cleaned = cleanPartyDisplayText(defaultFontText);
		if (!cleaned.isEmpty()) {
			return cleaned;
		}
		return cleanPartyDisplayText(parsed.rawPartyText());
	}

	private static String extractDefaultFontTextInSpan(Component root, int spanStart, int spanEnd) {
		StringBuilder sb = new StringBuilder();
		int[] cursor = new int[]{0};
		collectDefaultFontText(root, Style.EMPTY, cursor, spanStart, spanEnd, sb);
		return sb.toString();
	}

	private static void collectDefaultFontText(
			Component node,
			Style parentStyle,
			int[] cursor,
			int spanStart,
			int spanEnd,
			StringBuilder out
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		int start = cursor[0];
		String selfText = node.plainCopy().getString();
		int end = start + selfText.length();
		cursor[0] = end;

		if (!selfText.isEmpty() && start < spanEnd && end > spanStart
				&& !(node.getContents() instanceof ObjectContents)
				&& FontDescription.DEFAULT.equals(effectiveStyle.getFont())) {
			int sliceStart = Math.max(0, spanStart - start);
			int sliceEnd = Math.min(selfText.length(), spanEnd - start);
			if (sliceEnd > sliceStart) {
				out.append(selfText, sliceStart, sliceEnd);
			}
		}

		for (Component sibling : node.getSiblings()) {
			collectDefaultFontText(sibling, effectiveStyle, cursor, spanStart, spanEnd, out);
		}
	}

	private static @Nullable String resolveTargetUsername(
			Component original,
			Component transformed,
			ParsedWhisper parsed,
			ChatLinkContext context
	) {
		// 1. Inspect component metadata inside the <party> span (PlayerSprite, ClickEvent, insertion, HoverEvent).
		String fromOriginalTree = extractTargetFromComponentSpan(original, parsed.partyStart(), parsed.partyEnd(), context.players());
		if (fromOriginalTree != null) {
			return fromOriginalTree;
		}
		if (transformed != original) {
			String fromTransformedTree = extractTargetFromComponentSpan(transformed, parsed.partyStart(), parsed.partyEnd(), context.players());
			if (fromTransformedTree != null) {
				return fromTransformedTree;
			}
		}

		// 2. Match cleaned display text (stripping custom-font rank glyphs) against GatewayPlayerIndex and Tab names.
		String cleaned = extractCleanPartyDisplayText(original, parsed);
		if (!cleaned.isEmpty()) {
			String fromText = resolveFromDisplayText(cleaned, context);
			if (fromText != null) {
				return fromText;
			}
		}
		String rawCleaned = cleanPartyDisplayText(parsed.rawPartyText());
		if (!rawCleaned.isEmpty() && !rawCleaned.equals(cleaned)) {
			String fromRaw = resolveFromDisplayText(rawCleaned, context);
			if (fromRaw != null) {
				return fromRaw;
			}
		}

		// 3. Fall back to recent outgoing /msg target or session alias cache.
		if (parsed.direction() == Direction.OUTGOING) {
			String recentOutgoing = WhisperTargetTracker.peekRecentOutgoingTarget();
			if (recentOutgoing != null && isValidPlayerName(recentOutgoing)) {
				return recentOutgoing;
			}
		}
		if (!cleaned.isEmpty()) {
			String cached = WhisperTargetTracker.lookupAlias(cleaned);
			if (cached != null && isValidPlayerName(cached)) {
				return cached;
			}
		}

		// 4. Well-known CatRealm server bot aliases and direct valid usernames.
		if (!cleaned.isEmpty()) {
			String builtIn = BUILTIN_ALIASES.get(cleaned);
			if (builtIn != null) {
				return builtIn;
			}
			if (isValidPlayerName(cleaned)) {
				return cleaned;
			}
		}

		return null;
	}

	private static @Nullable String resolveFromDisplayText(String cleaned, ChatLinkContext context) {
		// Format: "Nickname (RealName)" or "Nickname(RealName)" (prefer trailing real-ID suffix)
		Matcher trailingParen = TRAILING_PAREN_NAME_PATTERN.matcher(cleaned);
		if (trailingParen.find()) {
			String candidate = trailingParen.group(1);
			if (isValidPlayerName(candidate)) {
				return candidate;
			}
		}
		Matcher paren = PAREN_NAME_PATTERN.matcher(cleaned);
		if (paren.find()) {
			String candidate = paren.group(1);
			if (isValidPlayerName(candidate)) {
				return candidate;
			}
		}

		GatewayPlayerIndex.Snapshot players = context.players();
		GatewayPlayerIndex.PlayerEntry exactName = players.findByName(cleaned);
		if (exactName != null) {
			return exactName.name();
		}
		GatewayPlayerIndex.PlayerEntry exactNick = players.findByNick(cleaned);
		if (exactNick != null) {
			return exactNick.name();
		}

		String fromTab = context.findByTabDisplayName(cleaned);
		if (fromTab != null && isValidPlayerName(fromTab)) {
			return fromTab;
		}

		// Token scan for names with rank text prefixes (e.g. "[VIP] MohDragon")
		Matcher tokenMatcher = NAME_TOKEN_PATTERN.matcher(cleaned);
		while (tokenMatcher.find()) {
			String token = tokenMatcher.group(1);
			GatewayPlayerIndex.PlayerEntry entry = players.findByName(token);
			if (entry == null && token.startsWith(".") && token.length() > 1) {
				entry = players.findByName(token.substring(1));
			}
			if (entry != null) {
				return entry.name();
			}
		}

		// Longest-first Gateway nickname substring match inside the <party> tag
		List<String> sortedNicks = players.sortedNicks();
		if (!sortedNicks.isEmpty()) {
			String lowerCleaned = cleaned.toLowerCase(Locale.ROOT);
			for (String nick : sortedNicks) {
				if (lowerCleaned.contains(nick.toLowerCase(Locale.ROOT))) {
					GatewayPlayerIndex.PlayerEntry entry = players.findByNick(nick);
					if (entry != null) {
						return entry.name();
					}
				}
			}
		}

		return null;
	}

	private static @Nullable String extractTargetFromComponentSpan(
			Component root,
			int partyStart,
			int partyEnd,
			GatewayPlayerIndex.Snapshot players
	) {
		int[] cursor = new int[]{0};
		return walkSpan(root, Style.EMPTY, cursor, partyStart, partyEnd, players);
	}

	private static @Nullable String walkSpan(
			Component node,
			Style parentStyle,
			int[] cursor,
			int partyStart,
			int partyEnd,
			GatewayPlayerIndex.Snapshot players
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		int start = cursor[0];
		int selfLen = node.plainCopy().getString().length();
		int end = start + selfLen;
		cursor[0] = end;

		boolean overlaps = selfLen > 0
				? (start < partyEnd && end > partyStart)
				: (start >= partyStart && start <= partyEnd);

		if (overlaps) {
			if (node.getContents() instanceof ObjectContents objectContents
					&& objectContents.contents() instanceof PlayerSprite sprite) {
				String fromSprite = extractFromPlayerSprite(sprite, players);
				if (fromSprite != null) {
					return fromSprite;
				}
			}
			String fromStyle = extractFromStyle(effectiveStyle, players);
			if (fromStyle != null) {
				return fromStyle;
			}
			if (node.getContents() instanceof TranslatableContents translatable) {
				for (Object arg : translatable.getArgs()) {
					if (arg instanceof Component argComponent) {
						String fromArg = extractAnyTargetFromSubtree(argComponent, effectiveStyle, players);
						if (fromArg != null) {
							return fromArg;
						}
					}
				}
			}
		}

		for (Component sibling : node.getSiblings()) {
			String found = walkSpan(sibling, effectiveStyle, cursor, partyStart, partyEnd, players);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static @Nullable String extractAnyTargetFromSubtree(
			Component node,
			Style parentStyle,
			GatewayPlayerIndex.Snapshot players
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		if (node.getContents() instanceof ObjectContents objectContents
				&& objectContents.contents() instanceof PlayerSprite sprite) {
			String fromSprite = extractFromPlayerSprite(sprite, players);
			if (fromSprite != null) {
				return fromSprite;
			}
		}
		String fromStyle = extractFromStyle(effectiveStyle, players);
		if (fromStyle != null) {
			return fromStyle;
		}
		for (Component sibling : node.getSiblings()) {
			String found = extractAnyTargetFromSubtree(sibling, effectiveStyle, players);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static @Nullable String extractFromPlayerSprite(PlayerSprite sprite, GatewayPlayerIndex.Snapshot players) {
		var profile = sprite.player();
		var optionalName = profile.name();
		if (optionalName.isPresent() && isValidPlayerName(optionalName.get())) {
			return optionalName.get();
		}
		String partialName = profile.partialProfile().name();
		if (partialName != null && isValidPlayerName(partialName)) {
			return partialName;
		}
		UUID uuid = profile.partialProfile().id();
		if (uuid != null) {
			GatewayPlayerIndex.PlayerEntry entry = players.findByUuid(uuid);
			if (entry != null && isValidPlayerName(entry.name())) {
				return entry.name();
			}
		}
		return null;
	}

	private static @Nullable String extractFromStyle(Style style, GatewayPlayerIndex.Snapshot players) {
		ClickEvent clickEvent = style.getClickEvent();
		if (clickEvent instanceof ClickEvent.SuggestCommand suggest) {
			String target = extractCommandTarget(suggest.command(), MSG_COMMAND_TARGET);
			if (target != null) {
				return target;
			}
		} else if (clickEvent instanceof ClickEvent.RunCommand run) {
			String target = extractCommandTarget(run.command(), PLAYER_SHOW_TARGET);
			if (target != null) {
				return target;
			}
			target = extractCommandTarget(run.command(), MSG_COMMAND_TARGET);
			if (target != null) {
				return target;
			}
		}

		String insertion = style.getInsertion();
		if (insertion != null && isValidPlayerName(insertion.trim())) {
			return insertion.trim();
		}

		HoverEvent hoverEvent = style.getHoverEvent();
		if (hoverEvent instanceof HoverEvent.ShowText showText) {
			String hoverText = showText.value().getString();
			String fromHover = extractTargetFromHoverText(hoverText, players);
			if (fromHover != null) {
				return fromHover;
			}
		}
		return null;
	}

	private static @Nullable String extractTargetFromHoverText(String hoverText, GatewayPlayerIndex.Snapshot players) {
		if (hoverText.isBlank()) {
			return null;
		}
		for (String line : hoverText.split("\\R")) {
			String trimmed = line.trim();
			String fromCmd = extractCommandTarget(trimmed, MSG_COMMAND_TARGET);
			if (fromCmd != null) {
				return fromCmd;
			}
			fromCmd = extractCommandTarget(trimmed, PLAYER_SHOW_TARGET);
			if (fromCmd != null) {
				return fromCmd;
			}
			Matcher paren = PAREN_NAME_PATTERN.matcher(trimmed);
			if (paren.find()) {
				return paren.group(1);
			}
		}
		Matcher tokenMatcher = NAME_TOKEN_PATTERN.matcher(hoverText);
		while (tokenMatcher.find()) {
			String token = tokenMatcher.group(1);
			GatewayPlayerIndex.PlayerEntry entry = players.findByName(token);
			if (entry != null) {
				return entry.name();
			}
		}
		return null;
	}

	private static @Nullable String extractCommandTarget(String command, Pattern pattern) {
		Matcher matcher = pattern.matcher(command.trim());
		if (!matcher.find()) {
			return null;
		}
		String candidate = matcher.group(1);
		return isValidPlayerName(candidate) ? candidate : null;
	}

	private static boolean alreadyHasWhisperReplyButton(Component root) {
		if (containsOurWhisperIcon(root, Style.EMPTY)) {
			return true;
		}
		LastLeaf last = findLastNonBlankLeaf(root, Style.EMPTY);
		if (last == null) {
			return false;
		}
		if (last.style().getClickEvent() instanceof ClickEvent.SuggestCommand suggest) {
			return MSG_COMMAND_TARGET.matcher(suggest.command().trim()).find();
		}
		return false;
	}

	private static boolean containsOurWhisperIcon(Component node, Style parentStyle) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		if (ChatLinkIcons.ICON_FONT.equals(effectiveStyle.getFont())) {
			String selfText = node.plainCopy().getString();
			if (selfText.contains(ChatLinkIcons.RESEND_GLYPH) || selfText.contains(ChatLinkIcons.REPLY_GLYPH)) {
				return true;
			}
		}
		for (Component sibling : node.getSiblings()) {
			if (containsOurWhisperIcon(sibling, effectiveStyle)) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable LastLeaf findLastNonBlankLeaf(Component node, Style parentStyle) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		LastLeaf last = null;
		String selfText = node.plainCopy().getString();
		if (!selfText.isBlank()) {
			last = new LastLeaf(selfText, effectiveStyle);
		}
		for (Component sibling : node.getSiblings()) {
			LastLeaf childLast = findLastNonBlankLeaf(sibling, effectiveStyle);
			if (childLast != null) {
				last = childLast;
			}
		}
		return last;
	}

	private static MutableComponent buildReplyButton(Direction direction, String targetName) {
		String command = "/msg " + targetName;
		String labelKey = direction == Direction.OUTGOING
				? "gui.catrealm-additions.chat_links.hover.whisper_resend"
				: "gui.catrealm-additions.chat_links.hover.whisper_reply";

		MutableComponent tooltip = ChatLinkIcons.actionHint(
						Component.translatable(labelKey).withStyle(ChatFormatting.WHITE))
				.append(Component.literal("\n"))
				.append(ChatLinkIcons.commandPreview(command));

		ClickEvent clickEvent = new ClickEvent.SuggestCommand(command + " ");
		HoverEvent hoverEvent = new HoverEvent.ShowText(tooltip);

		MutableComponent icon = direction == Direction.OUTGOING
				? ChatLinkIcons.resendIcon()
				: ChatLinkIcons.replyIcon();

		return Component.literal(" ")
				.withStyle(Style.EMPTY)
				.append(icon
						.withStyle(style -> style
								.withClickEvent(clickEvent)
								.withHoverEvent(hoverEvent)));
	}

	static boolean isValidPlayerName(String candidate) {
		return VALID_PLAYER_NAME.matcher(candidate).matches();
	}

	private record LastLeaf(String text, Style style) {
	}
}
