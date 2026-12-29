package ice.catrealmadditions.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Prepends an inline 8x8 CatRealm player face glyph inside chat sender headers
 * ({@code [^] <[rank]name> ...}) and whisper target headers ({@code [M] <我> → <[rank]name> ...}
 * / {@code [M] <[rank]name> → <我> ...}).
 *
 * <p>Messages whose player face is still fetching or returns 404 are left completely untouched;
 * newly fetched faces are backfilled into recent chat lines once ready.
 */
public final class PlayerHeadEnhancer {
	public static final String HEAD_GLYPH = "\uE005";

	private static final int MAX_PREFIX_CHARS_BEFORE_TAG = 48;
	private static final int MAX_TAG_CONTENT_CHARS = 96;
	private static final int MAX_NICKNAME_QUERY_CHARS = 32;
	private static final Pattern PREFIX_TIMESTAMP = Pattern.compile("^\\s*\\[\\d{2}:\\d{2}(?::\\d{2})?]\\s*");
	private static final Pattern PREFIX_CHANNEL_TAG = Pattern.compile("^(?:\\[[^\\[\\]]{1,12}]\\s*)+");

	private PlayerHeadEnhancer() {
	}

	@FunctionalInterface
	public interface FaceLookup {
		PlayerFaceCache.LookupResult lookup(String query);
	}

	@FunctionalInterface
	public interface PendingConsumer {
		void accept(Component targetComponent, String cacheKey, int insertOffset);
	}

	public record HeaderTarget(int insertOffset, int tagEnd, String rawTagText, String playerQuery) {
	}

	public static Component enhance(
			Component original,
			Component transformed,
			ChatLinkContext context,
			FaceLookup faceLookup,
			@Nullable PendingConsumer onPending
	) {
		if (!context.config().enabled || !context.config().showPlayerHeads) {
			return transformed;
		}

		HeaderTarget target = findHeaderTarget(original, transformed, context);
		if (target == null) {
			return transformed;
		}
		if (hasExistingHeadInSpan(transformed, target.insertOffset(), target.tagEnd())) {
			return transformed;
		}

		PlayerFaceCache.LookupResult result = faceLookup.lookup(target.playerQuery());
		if (result.state() == PlayerFaceCache.LookupState.READY && PlayerFaceCache.isValidCacheKey(result.cacheKey())) {
			return insertHeadAtOffset(transformed, target.insertOffset(), result.cacheKey());
		}
		if (result.state() == PlayerFaceCache.LookupState.PENDING
				&& onPending != null
				&& PlayerFaceCache.isValidCacheKey(result.cacheKey())) {
			onPending.accept(transformed, result.cacheKey(), target.insertOffset());
		}
		// PENDING and NOT_FOUND leave the message completely untouched.
		return transformed;
	}

	public static @Nullable HeaderTarget findHeaderTarget(
			Component original,
			Component transformed,
			ChatLinkContext context
	) {
		String fullText = context.fullMessageText();
		if (fullText.isEmpty() || fullText.indexOf('<') < 0) {
			return null;
		}

		// Case 1: Whisper header ([M] <我> → <target> ... or [M] <sender> → <我> ...)
		WhisperReplyEnhancer.ParsedWhisper whisper = WhisperReplyEnhancer.parseHeader(original, fullText);
		if (whisper != null) {
			String query = resolveWhisperQuery(original, transformed, whisper, context);
			if (query == null) {
				return null;
			}
			return new HeaderTarget(whisper.partyStart(), whisper.partyEnd(), whisper.rawPartyText(), query);
		}

		// Case 2: Normal channel chat header ([^] <[rank]sender> msg, [HH:mm] <sender> msg, <sender> msg)
		int openIdx = fullText.indexOf('<');
		if (openIdx < 0 || openIdx > MAX_PREFIX_CHARS_BEFORE_TAG) {
			return null;
		}
		int closeIdx = fullText.indexOf('>', openIdx + 1);
		if (closeIdx < 0 || closeIdx - openIdx - 1 < 1 || closeIdx - openIdx - 1 > MAX_TAG_CONTENT_CHARS) {
			return null;
		}
		if (fullText.indexOf('<', openIdx + 1) >= 0 && fullText.indexOf('<', openIdx + 1) < closeIdx) {
			return null;
		}
		if (closeIdx + 1 < fullText.length() && !Character.isWhitespace(fullText.charAt(closeIdx + 1))) {
			return null;
		}
		if (isFollowedByWhisperArrow(fullText, closeIdx + 1)) {
			return null;
		}
		if (!isValidChannelPrefix(original, fullText, openIdx)) {
			return null;
		}

		int tagStart = openIdx + 1;
		String rawTag = fullText.substring(tagStart, closeIdx);
		String query = resolveNormalHeaderQuery(original, transformed, tagStart, closeIdx, rawTag, context);
		if (query == null) {
			return null;
		}
		return new HeaderTarget(tagStart, closeIdx, rawTag, query);
	}

	private static boolean isFollowedByWhisperArrow(String fullText, int afterCloseIdx) {
		int i = afterCloseIdx;
		while (i < fullText.length() && Character.isWhitespace(fullText.charAt(i))) {
			i++;
		}
		if (i >= fullText.length()) {
			return false;
		}
		char c = fullText.charAt(i);
		return c == '→' || c == '➜';
	}

	private static boolean isValidChannelPrefix(Component original, String fullText, int openIdx) {
		if (openIdx == 0) {
			return true;
		}
		// Ignore custom-font channel badge glyphs (e.g. CatRealm [^] / [!] icons rendered via custom fonts).
		String defaultFontPrefix = WhisperReplyEnhancer.extractDefaultFontTextInSpan(original, 0, openIdx);
		String cleaned = WhisperReplyEnhancer.cleanPartyDisplayText(defaultFontPrefix);
		if (cleaned.isEmpty()) {
			return true;
		}
		cleaned = PREFIX_TIMESTAMP.matcher(cleaned).replaceFirst("");
		cleaned = PREFIX_CHANNEL_TAG.matcher(cleaned).replaceFirst("");
		return cleaned.trim().isEmpty();
	}

	private static @Nullable String resolveWhisperQuery(
			Component original,
			Component transformed,
			WhisperReplyEnhancer.ParsedWhisper whisper,
			ChatLinkContext context
	) {
		String resolvedUsername = WhisperReplyEnhancer.resolveTargetUsername(original, transformed, whisper, context);
		if (resolvedUsername != null) {
			return preferUuidOrName(resolvedUsername, context.players());
		}
		String cleaned = WhisperReplyEnhancer.extractCleanPartyDisplayText(original, whisper);
		return fallbackNicknameQuery(cleaned);
	}

	private static @Nullable String resolveNormalHeaderQuery(
			Component original,
			Component transformed,
			int tagStart,
			int tagEnd,
			String rawTag,
			ChatLinkContext context
	) {
		String cleaned = WhisperReplyEnhancer.extractCleanDisplayTextInSpan(original, tagStart, tagEnd, rawTag);
		if (cleaned.isEmpty() || WhisperReplyEnhancer.isSelfLabel(cleaned)) {
			return null;
		}

		// 1. Metadata in the header span (ClickEvent / insertion / HoverEvent / PlayerLinkRule)
		String fromOrig = WhisperReplyEnhancer.extractTargetFromComponentSpan(original, tagStart, tagEnd, context.players());
		if (fromOrig != null) {
			return preferUuidOrName(fromOrig, context.players());
		}
		if (transformed != original) {
			String fromTransformed = WhisperReplyEnhancer.extractTargetFromComponentSpan(transformed, tagStart, tagEnd, context.players());
			if (fromTransformed != null) {
				return preferUuidOrName(fromTransformed, context.players());
			}
		}

		// 2. GatewayPlayerIndex / Tab display name / parenthesized real ID
		String fromDisplay = WhisperReplyEnhancer.resolveFromDisplayText(cleaned, context);
		if (fromDisplay != null) {
			return preferUuidOrName(fromDisplay, context.players());
		}
		String rawCleaned = WhisperReplyEnhancer.cleanPartyDisplayText(rawTag);
		if (!rawCleaned.isEmpty() && !rawCleaned.equals(cleaned)) {
			String fromRaw = WhisperReplyEnhancer.resolveFromDisplayText(rawCleaned, context);
			if (fromRaw != null) {
				return preferUuidOrName(fromRaw, context.players());
			}
		}

		// 3. Built-in bot aliases or direct valid username
		String builtin = WhisperReplyEnhancer.lookupBuiltinAlias(cleaned);
		if (builtin != null) {
			return preferUuidOrName(builtin, context.players());
		}
		if (WhisperReplyEnhancer.isValidPlayerName(cleaned)) {
			return preferUuidOrName(cleaned, context.players());
		}

		// 4. Direct nickname lookup via CatRealm web API (/discord/face/{nickname}); non-players return 404 and stay untouched.
		return fallbackNicknameQuery(cleaned);
	}

	private static String preferUuidOrName(String username, GatewayPlayerIndex.Snapshot players) {
		GatewayPlayerIndex.PlayerEntry entry = players.findByName(username);
		if (entry != null && entry.uuid() != null) {
			return entry.uuid().toString();
		}
		return username;
	}

	private static @Nullable String fallbackNicknameQuery(String cleaned) {
		if (cleaned.isEmpty() || cleaned.length() > MAX_NICKNAME_QUERY_CHARS || WhisperReplyEnhancer.isSelfLabel(cleaned)) {
			return null;
		}
		if (cleaned.indexOf(':') >= 0) {
			return null;
		}
		return PlayerFaceCache.normalizeQuery(cleaned);
	}

	public static Component insertHeadAtOffset(Component root, int targetOffset, String cacheKey) {
		if (targetOffset < 0 || !PlayerFaceCache.isValidCacheKey(cacheKey)) {
			return root;
		}
		MutableComponent head = createHeadComponent(cacheKey);
		int[] cursor = new int[]{0};
		boolean[] inserted = new boolean[]{false};
		Component updated = insertRecursive(root, targetOffset, head, cursor, inserted);
		return inserted[0] ? updated : root;
	}

	public static MutableComponent createHeadComponent(String cacheKey) {
		Style headStyle = Style.EMPTY
				.withFont(new FontDescription.Resource(PlayerFaceCache.fontIdForKey(cacheKey)))
				.withColor(ChatFormatting.WHITE)
				.withBold(false)
				.withItalic(false)
				.withUnderlined(false)
				.withStrikethrough(false)
				.withObfuscated(false);
		return Component.literal(HEAD_GLYPH).withStyle(headStyle);
	}

	private static Component insertRecursive(
			Component node,
			int targetOffset,
			MutableComponent head,
			int[] cursor,
			boolean[] inserted
	) {
		if (inserted[0]) {
			return node;
		}

		int start = cursor[0];
		String selfText = node.plainCopy().getString();
		int end = start + selfText.length();
		cursor[0] = end;

		if (node.getContents() instanceof PlainTextContents plain) {
			String text = plain.text();
			if (!text.isEmpty()) {
				if (start < targetOffset && targetOffset < end) {
					int local = targetOffset - start;
					MutableComponent split = Component.empty().withStyle(node.getStyle());
					split.append(Component.literal(text.substring(0, local)));
					split.append(head.copy());
					split.append(Component.literal(text.substring(local)));
					for (Component sibling : node.getSiblings()) {
						split.append(sibling);
					}
					inserted[0] = true;
					return split;
				}
				if (start == targetOffset) {
					inserted[0] = true;
					return Component.empty().append(head.copy()).append(node);
				}
			}
		} else if (!selfText.isEmpty() && start == targetOffset) {
			inserted[0] = true;
			return Component.empty().append(head.copy()).append(node);
		}

		List<Component> siblings = node.getSiblings();
		if (siblings.isEmpty()) {
			return node;
		}
		boolean anyChanged = false;
		List<Component> updatedSiblings = new ArrayList<>(siblings.size());
		for (Component sibling : siblings) {
			Component updated = insertRecursive(sibling, targetOffset, head, cursor, inserted);
			if (updated != sibling) {
				anyChanged = true;
			}
			updatedSiblings.add(updated);
		}
		if (!anyChanged) {
			return node;
		}
		MutableComponent copy = node.plainCopy().withStyle(node.getStyle());
		for (Component sibling : updatedSiblings) {
			copy.append(sibling);
		}
		return copy;
	}

	static boolean hasExistingHeadInSpan(Component root, int spanStart, int spanEnd) {
		return walkForExistingHead(root, Style.EMPTY, new int[]{0}, spanStart, spanEnd);
	}

	private static boolean walkForExistingHead(
			Component node,
			Style parentStyle,
			int[] cursor,
			int spanStart,
			int spanEnd
	) {
		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		int start = cursor[0];
		String selfText = node.plainCopy().getString();
		int end = start + selfText.length();
		cursor[0] = end;

		boolean overlaps = !selfText.isEmpty()
				? (start < spanEnd && end > spanStart)
				: (start >= spanStart && start <= spanEnd);
		if (overlaps) {
			if (node.getContents() instanceof ObjectContents objectContents
					&& objectContents.contents() instanceof PlayerSprite) {
				return true;
			}
			if (effectiveStyle.getFont() instanceof FontDescription.Resource resource
					&& PlayerFaceCache.extractCacheKey(resource.id()) != null) {
				return true;
			}
		}
		for (Component sibling : node.getSiblings()) {
			if (walkForExistingHead(sibling, effectiveStyle, cursor, spanStart, spanEnd)) {
				return true;
			}
		}
		return false;
	}
}
