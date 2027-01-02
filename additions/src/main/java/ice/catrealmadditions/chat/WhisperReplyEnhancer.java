package ice.catrealmadditions.chat;

import ice.catrealmcore.compat.ModCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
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
	private static final Pattern TRAILING_PAREN_NAME_PATTERN = Pattern.compile("\\(\\s*(\\.?[A-Za-z0-9_]{1,16})\\s*\\)\\s*$");
	private static final Pattern PAREN_NAME_PATTERN = Pattern.compile("\\(\\s*(\\.?[A-Za-z0-9_]{1,16})\\s*\\)");
	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern PLAYER_HEAD_FALLBACK_PATTERN = Pattern.compile("\\[(?:[^\\[\\]]+\\s+head|unknown player head)]", Pattern.CASE_INSENSITIVE);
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

	record ResolvedHeader(
			@Nullable ParsedWhisper whisper,
			PlayerHeadEnhancer.@Nullable NormalHeaderSpan normalHeader,
			@Nullable String resolvedUsername,
			@Nullable String cleanedPartyText
	) {
		static final ResolvedHeader NONE = new ResolvedHeader(null, null, null, null);
	}

	static String selfText(Component node) {
		if (node.getContents() instanceof PlainTextContents plain) {
			return plain.text();
		}
		return node.plainCopy().getString();
	}

	static ResolvedHeader resolveHeaderOnce(Component original, ChatLinkContext context) {
		var cfg = context.config();
		if (!cfg.enabled || (!cfg.playerLinks && !cfg.whisperReply && !cfg.showPlayerHeads)) {
			return ResolvedHeader.NONE;
		}
		String fullText = context.fullMessageText();
		if (fullText.isEmpty() || fullText.indexOf('<') < 0) {
			return ResolvedHeader.NONE;
		}

		ParsedWhisper whisper = parseHeader(original, fullText);
		if (whisper != null) {
			String targetName = resolveTargetUsername(original, original, whisper, context);
			String cleanedParty = extractCleanPartyDisplayText(original, whisper);
			if (targetName != null && isValidPlayerName(targetName) && !cleanedParty.isEmpty()) {
				WhisperTargetTracker.rememberAlias(cleanedParty, targetName);
			}
			return new ResolvedHeader(whisper, null, targetName, cleanedParty);
		}

		PlayerHeadEnhancer.NormalHeaderSpan normal = PlayerHeadEnhancer.findNormalHeaderSpan(original, fullText);
		if (normal != null) {
			String targetName = PlayerHeadEnhancer.resolveNormalHeaderUsername(
					original,
					original,
					normal.openIdx() + 1,
					normal.closeIdx(),
					normal.rawTag(),
					context
			);
			return new ResolvedHeader(null, normal, targetName, null);
		}
		return ResolvedHeader.NONE;
	}

	/**
	 * Makes the entire {@code <...>} player header tag (including {@code <}, rank icons,
	 * nickname, parenthesized Bedrock/Java ID, and {@code >}) clickable to open
	 * {@code /player show <name>}, for both whisper party tags and normal channel sender tags.
	 */
	public static Component linkHeaderPlayer(Component original, ChatLinkContext context) {
		return linkHeaderPlayer(original, context, resolveHeaderOnce(original, context));
	}

	static Component linkHeaderPlayer(Component original, ChatLinkContext context, ResolvedHeader resolved) {
		if (!context.config().enabled || !context.config().playerLinks) {
			return original;
		}

		// Case 1: Whisper header (<我> → <party> or <party> → <我>)
		ParsedWhisper parsed = resolved.whisper();
		if (parsed != null) {
			String targetName = resolved.resolvedUsername();
			if (targetName == null || !isValidPlayerName(targetName)) {
				return original;
			}
			int bracketStart = Math.max(0, parsed.partyStart() - 1);
			int bracketEnd = Math.min(context.fullMessageText().length(), parsed.partyEnd() + 1);
			HoverEvent existingHover = findExistingRealHoverInSpan(original, parsed.partyStart(), parsed.partyEnd());
			return attachLinkToSpan(
					original,
					bracketStart,
					bracketEnd,
					PlayerLinkRule.createPlayerClickEvent(targetName),
					existingHover != null ? existingHover : PlayerLinkRule.buildPlayerHover(targetName),
					targetName
			);
		}

		// Case 2: Normal channel chat header ([^] <[rank]sender> msg, <[rank]Nick(.BedrockID)> msg)
		PlayerHeadEnhancer.NormalHeaderSpan header = resolved.normalHeader();
		if (header == null) {
			return original;
		}
		String targetName = resolved.resolvedUsername();
		if (targetName == null || !isValidPlayerName(targetName)) {
			return original;
		}
		int tagStart = header.openIdx() + 1;
		int tagEnd = header.closeIdx();
		HoverEvent existingHover = findExistingRealHoverInSpan(original, tagStart, tagEnd);
		return attachLinkToSpan(
				original,
				header.openIdx(),
				header.closeIdx() + 1,
				PlayerLinkRule.createPlayerClickEvent(targetName),
				existingHover != null ? existingHover : PlayerLinkRule.buildPlayerHover(targetName),
				targetName
		);
	}

	public static Component enhance(Component original, Component transformed, ChatLinkContext context) {
		return enhance(original, transformed, context, resolveHeaderOnce(original, context));
	}

	static Component enhance(
			Component original,
			Component transformed,
			ChatLinkContext context,
			ResolvedHeader resolved
	) {
		if (!context.config().enabled || !context.config().whisperReply || ModCompat.shouldSkipWhisperReply()) {
			return transformed;
		}
		if (alreadyHasWhisperReplyButton(original) || alreadyHasWhisperReplyButton(transformed)) {
			return transformed;
		}

		ParsedWhisper parsed = resolved.whisper();
		if (parsed == null) {
			return transformed;
		}

		String targetName = resolved.resolvedUsername();
		if (targetName == null && transformed != original) {
			targetName = extractTargetFromComponentSpan(transformed, parsed.partyStart(), parsed.partyEnd(), context.players());
		}
		if (targetName == null || !isValidPlayerName(targetName)) {
			return transformed;
		}

		String cleanedParty = resolved.cleanedPartyText();
		if (cleanedParty != null && !cleanedParty.isEmpty()) {
			WhisperTargetTracker.rememberAlias(cleanedParty, targetName);
		}

		MutableComponent button = buildReplyButton(parsed.direction(), targetName);
		return Component.empty().append(transformed).append(button);
	}

	private static @Nullable HoverEvent findExistingRealHoverInSpan(Component root, int spanStart, int spanEnd) {
		@Nullable HoverEvent[] found = new HoverEvent[1];
		walkComponentSpan(root, spanStart, spanEnd, (node, effectiveStyle, selfText, start) -> {
			if (!ChatComponentTransformer.isMyCompassChatClickWrapper(node)) {
				HoverEvent hover = node.getStyle().getHoverEvent();
				if (hover != null) {
					found[0] = hover;
					return true;
				}
			}
			return false;
		});
		return found[0];
	}

	static Component attachLinkToSpan(
			Component root,
			int spanStart,
			int spanEnd,
			ClickEvent clickEvent,
			HoverEvent hoverEvent,
			@Nullable String insertion
	) {
		if (spanEnd <= spanStart) {
			return root;
		}
		return attachLinkRecursive(
				root,
				Style.EMPTY,
				false,
				false,
				new int[]{0},
				spanStart,
				spanEnd,
				clickEvent,
				hoverEvent,
				insertion
		);
	}

	private static Component attachLinkRecursive(
			Component node,
			Style parentStyle,
			boolean inheritedClickEvent,
			boolean inheritedRealHover,
			int[] cursor,
			int spanStart,
			int spanEnd,
			ClickEvent clickEvent,
			HoverEvent hoverEvent,
			@Nullable String insertion
	) {
		Style nodeStyle = node.getStyle();
		boolean isMyCompassWrapper = ChatComponentTransformer.isMyCompassChatClickWrapper(node);
		boolean hasClickEvent = inheritedClickEvent || (!isMyCompassWrapper && nodeStyle.getClickEvent() != null);
		boolean hasRealHover = inheritedRealHover || (!isMyCompassWrapper && nodeStyle.getHoverEvent() != null);
		Style effectiveStyle = nodeStyle.applyTo(parentStyle);

		int start = cursor[0];
		String selfText = selfText(node);
		int end = start + selfText.length();
		cursor[0] = end;

		List<Component> originalSiblings = node.getSiblings();
		boolean siblingsChanged = false;
		List<Component> updatedSiblings = null;
		if (!originalSiblings.isEmpty()) {
			updatedSiblings = new ArrayList<>(originalSiblings.size());
			for (Component sibling : originalSiblings) {
				Component updated = attachLinkRecursive(
						sibling,
						effectiveStyle,
						hasClickEvent,
						hasRealHover,
						cursor,
						spanStart,
						spanEnd,
						clickEvent,
						hoverEvent,
						insertion
				);
				if (updated != sibling) {
					siblingsChanged = true;
				}
				updatedSiblings.add(updated);
			}
		}

		boolean overlapsSelf;
		if (!selfText.isEmpty()) {
			if (node.getContents() instanceof TranslatableContents) {
				// Never bind a larger TranslatableContents wrapper (e.g. "<%s> %s") as a header link;
				// only bind it if the entire translatable lies inside [spanStart, spanEnd).
				overlapsSelf = start >= spanStart && end <= spanEnd;
			} else {
				overlapsSelf = start < spanEnd && end > spanStart;
			}
		} else {
			overlapsSelf = node.getContents() instanceof ObjectContents && start >= spanStart && start < spanEnd;
		}

		if (!hasClickEvent && overlapsSelf) {
			Style linkStyle = Style.EMPTY.withClickEvent(clickEvent);
			if (!hasRealHover) {
				linkStyle = linkStyle.withHoverEvent(hoverEvent);
			}
			if (insertion != null && effectiveStyle.getInsertion() == null) {
				linkStyle = linkStyle.withInsertion(insertion);
			}
			final Style appliedLink = linkStyle;

			if (node.getContents() instanceof PlainTextContents plain) {
				String text = plain.text();
				int localStart = Math.max(0, spanStart - start);
				int localEnd = Math.min(text.length(), spanEnd - start);
				if (localStart > 0 || localEnd < text.length()) {
					MutableComponent split = Component.empty().withStyle(nodeStyle);
					if (localStart > 0) {
						split.append(Component.literal(text.substring(0, localStart)));
					}
					split.append(Component.literal(text.substring(localStart, localEnd)).withStyle(appliedLink));
					if (localEnd < text.length()) {
						split.append(Component.literal(text.substring(localEnd)));
					}
					if (updatedSiblings != null) {
						for (Component sibling : updatedSiblings) {
							split.append(sibling);
						}
					}
					return split;
				}
			}

			if (updatedSiblings != null) {
				MutableComponent container = Component.empty().withStyle(nodeStyle);
				container.append(node.plainCopy().withStyle(appliedLink));
				for (Component sibling : updatedSiblings) {
					container.append(sibling);
				}
				return container;
			}
			return node.plainCopy().withStyle(existing -> appliedLink.applyTo(nodeStyle));
		}

		if (!siblingsChanged) {
			return node;
		}
		MutableComponent copy = node.plainCopy().withStyle(nodeStyle);
		if (updatedSiblings != null) {
			for (Component sibling : updatedSiblings) {
				copy.append(sibling);
			}
		}
		return copy;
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

	static boolean isSelfLabel(String cleaned) {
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
		return walkComponentSpan(root, spanStart, spanEnd, (node, effectiveStyle, selfText, start) ->
				node.getContents() instanceof TranslatableContents translatable
						&& CATREALM_ME_KEY.equals(translatable.getKey()));
	}

	static String extractCleanPartyDisplayText(Component original, ParsedWhisper parsed) {
		return extractCleanDisplayTextInSpan(original, parsed.partyStart(), parsed.partyEnd(), parsed.rawPartyText());
	}

	static String extractCleanDisplayTextInSpan(Component original, int spanStart, int spanEnd, String rawFallback) {
		String defaultFontText = extractDefaultFontTextInSpan(original, spanStart, spanEnd);
		String cleaned = cleanPartyDisplayText(defaultFontText);
		if (!cleaned.isEmpty()) {
			return cleaned;
		}
		return cleanPartyDisplayText(rawFallback);
	}

	static String extractDefaultFontTextInSpan(Component root, int spanStart, int spanEnd) {
		StringBuilder sb = new StringBuilder();
		walkComponentSpan(root, spanStart, spanEnd, (node, effectiveStyle, selfText, start) -> {
			if (!selfText.isEmpty()
					&& !(node.getContents() instanceof ObjectContents)
					&& FontDescription.DEFAULT.equals(effectiveStyle.getFont())) {
				int sliceStart = Math.max(0, spanStart - start);
				int sliceEnd = Math.min(selfText.length(), spanEnd - start);
				if (sliceEnd > sliceStart) {
					sb.append(selfText, sliceStart, sliceEnd);
				}
			}
			return false;
		});
		return sb.toString();
	}

	@FunctionalInterface
	private interface SpanVisitor {
		/** Returns {@code true} to stop traversal early. */
		boolean visit(Component node, Style effectiveStyle, String selfText, int nodeStart);
	}

	private static boolean walkComponentSpan(Component root, int spanStart, int spanEnd, SpanVisitor visitor) {
		return walkComponentSpan(root, Style.EMPTY, new int[]{0}, spanStart, spanEnd, visitor);
	}

	private static boolean walkComponentSpan(
			Component node,
			Style parentStyle,
			int[] cursor,
			int spanStart,
			int spanEnd,
			SpanVisitor visitor
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		int start = cursor[0];
		String selfText = selfText(node);
		int end = start + selfText.length();
		cursor[0] = end;

		boolean overlaps = !selfText.isEmpty()
				? (start < spanEnd && end > spanStart)
				: (start >= spanStart && start <= spanEnd);
		if (overlaps && visitor.visit(node, effectiveStyle, selfText, start)) {
			return true;
		}
		for (Component sibling : node.getSiblings()) {
			if (walkComponentSpan(sibling, effectiveStyle, cursor, spanStart, spanEnd, visitor)) {
				return true;
			}
		}
		return false;
	}

	static @Nullable String resolveTargetUsername(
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

	static @Nullable String resolveFromDisplayText(String cleaned, ChatLinkContext context) {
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
		Matcher tokenMatcher = PlayerLinkRule.NAME_TOKEN_PATTERN.matcher(cleaned);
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
		List<GatewayPlayerIndex.LowerNickEntry> sortedNicks = players.sortedLowerNicks();
		if (!sortedNicks.isEmpty()) {
			String lowerCleaned = cleaned.toLowerCase(Locale.ROOT);
			for (GatewayPlayerIndex.LowerNickEntry nickEntry : sortedNicks) {
				if (lowerCleaned.contains(nickEntry.lowerNick())) {
					return nickEntry.entry().name();
				}
			}
		}

		return null;
	}

	static @Nullable String extractTargetFromComponentSpan(
			Component root,
			int partyStart,
			int partyEnd,
			GatewayPlayerIndex.Snapshot players
	) {
		@Nullable String[] found = new String[1];
		walkComponentSpan(root, partyStart, partyEnd, (node, effectiveStyle, selfText, start) -> {
			String direct = extractDirectTarget(node, effectiveStyle, players);
			if (direct != null) {
				found[0] = direct;
				return true;
			}
			if (node.getContents() instanceof TranslatableContents translatable) {
				for (Object arg : translatable.getArgs()) {
					if (arg instanceof Component argComponent) {
						String fromArg = extractAnyTargetFromSubtree(argComponent, effectiveStyle, players);
						if (fromArg != null) {
							found[0] = fromArg;
							return true;
						}
					}
				}
			}
			return false;
		});
		return found[0];
	}

	private static @Nullable String extractAnyTargetFromSubtree(
			Component node,
			Style parentStyle,
			GatewayPlayerIndex.Snapshot players
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		String direct = extractDirectTarget(node, effectiveStyle, players);
		if (direct != null) {
			return direct;
		}
		for (Component sibling : node.getSiblings()) {
			String found = extractAnyTargetFromSubtree(sibling, effectiveStyle, players);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static @Nullable String extractDirectTarget(
			Component node,
			Style effectiveStyle,
			GatewayPlayerIndex.Snapshot players
	) {
		if (node.getContents() instanceof ObjectContents objectContents
				&& objectContents.contents() instanceof PlayerSprite sprite) {
			String fromSprite = extractFromPlayerSprite(sprite, players);
			if (fromSprite != null) {
				return fromSprite;
			}
		}
		return extractFromStyle(effectiveStyle, players);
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
			String target = extractCommandTarget(suggest.command(), WhisperTargetTracker.WHISPER_COMMAND_TARGET);
			if (target != null) {
				return target;
			}
		} else if (clickEvent instanceof ClickEvent.RunCommand run) {
			String target = extractCommandTarget(run.command(), PLAYER_SHOW_TARGET);
			if (target != null) {
				return target;
			}
			target = extractCommandTarget(run.command(), WhisperTargetTracker.WHISPER_COMMAND_TARGET);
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
			String fromCmd = extractCommandTarget(trimmed, WhisperTargetTracker.WHISPER_COMMAND_TARGET);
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
		Matcher tokenMatcher = PlayerLinkRule.NAME_TOKEN_PATTERN.matcher(hoverText);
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
			return WhisperTargetTracker.WHISPER_COMMAND_TARGET.matcher(suggest.command().trim()).find();
		}
		return false;
	}

	private static boolean containsOurWhisperIcon(Component node, Style parentStyle) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		if (ChatLinkIcons.ICON_FONT.equals(effectiveStyle.getFont())) {
			String selfText = selfText(node);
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
		String selfText = selfText(node);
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

	static @Nullable String lookupBuiltinAlias(String cleaned) {
		return BUILTIN_ALIASES.get(cleaned);
	}

	static boolean isValidPlayerName(String candidate) {
		return VALID_PLAYER_NAME.matcher(candidate).matches();
	}

	private record LastLeaf(String text, Style style) {
	}
}
