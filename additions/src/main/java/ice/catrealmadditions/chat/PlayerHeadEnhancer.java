package ice.catrealmadditions.chat;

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

	record NormalHeaderSpan(int openIdx, int closeIdx, String rawTag) {
	}

	public static Component enhance(
			Component original,
			Component transformed,
			ChatLinkContext context,
			FaceLookup faceLookup,
			@Nullable PendingConsumer onPending
	) {
		return enhance(
				original,
				transformed,
				context,
				WhisperReplyEnhancer.resolveHeaderOnce(original, context),
				faceLookup,
				onPending
		);
	}

	static Component enhance(
			Component original,
			Component transformed,
			ChatLinkContext context,
			WhisperReplyEnhancer.ResolvedHeader resolved,
			FaceLookup faceLookup,
			@Nullable PendingConsumer onPending
	) {
		if (!context.config().enabled || !context.config().showPlayerHeads) {
			return transformed;
		}

		HeaderTarget target = findHeaderTarget(original, transformed, context, resolved);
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
		return findHeaderTarget(original, transformed, context, WhisperReplyEnhancer.resolveHeaderOnce(original, context));
	}

	private static @Nullable HeaderTarget findHeaderTarget(
			Component original,
			Component transformed,
			ChatLinkContext context,
			WhisperReplyEnhancer.ResolvedHeader resolved
	) {
		// Case 1: Whisper header ([M] <我> → <target> ... or [M] <sender> → <我> ...)
		WhisperReplyEnhancer.ParsedWhisper whisper = resolved.whisper();
		if (whisper != null) {
			String username = resolved.resolvedUsername();
			if (username == null && transformed != original) {
				username = WhisperReplyEnhancer.extractTargetFromComponentSpan(
						transformed,
						whisper.partyStart(),
						whisper.partyEnd(),
						context.players()
				);
			}
			String query;
			if (username != null) {
				query = preferUuidOrName(username, context.players());
			} else {
				String cleaned = resolved.cleanedPartyText() != null
						? resolved.cleanedPartyText()
						: WhisperReplyEnhancer.extractCleanPartyDisplayText(original, whisper);
				query = fallbackNicknameQuery(cleaned);
			}
			if (query == null) {
				return null;
			}
			return new HeaderTarget(whisper.partyStart(), whisper.partyEnd(), whisper.rawPartyText(), query);
		}

		// Case 2: Normal channel chat header ([^] <[rank]sender> msg, [HH:mm] <sender> msg, <sender> msg)
		NormalHeaderSpan header = resolved.normalHeader();
		if (header == null) {
			return null;
		}
		int tagStart = header.openIdx() + 1;
		String username = resolved.resolvedUsername();
		if (username == null && transformed != original) {
			username = WhisperReplyEnhancer.extractTargetFromComponentSpan(
					transformed,
					tagStart,
					header.closeIdx(),
					context.players()
			);
		}
		String query;
		if (username != null) {
			query = preferUuidOrName(username, context.players());
		} else {
			String cleaned = WhisperReplyEnhancer.extractCleanDisplayTextInSpan(
					original,
					tagStart,
					header.closeIdx(),
					header.rawTag()
			);
			query = fallbackNicknameQuery(cleaned);
		}
		if (query == null) {
			return null;
		}
		return new HeaderTarget(tagStart, header.closeIdx(), header.rawTag(), query);
	}

	static @Nullable NormalHeaderSpan findNormalHeaderSpan(Component original, String fullText) {
		if (fullText.isEmpty()) {
			return null;
		}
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
		return new NormalHeaderSpan(openIdx, closeIdx, fullText.substring(openIdx + 1, closeIdx));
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

	static @Nullable String resolveNormalHeaderUsername(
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

		// 1. Metadata in the header span (PlayerSprite / ClickEvent / insertion / HoverEvent)
		String fromOrig = WhisperReplyEnhancer.extractTargetFromComponentSpan(original, tagStart, tagEnd, context.players());
		if (fromOrig != null) {
			return fromOrig;
		}
		if (transformed != original) {
			String fromTransformed = WhisperReplyEnhancer.extractTargetFromComponentSpan(transformed, tagStart, tagEnd, context.players());
			if (fromTransformed != null) {
				return fromTransformed;
			}
		}

		// 2. Parenthesized real ID (including Bedrock .name), GatewayPlayerIndex, or Tab display name
		String fromDisplay = WhisperReplyEnhancer.resolveFromDisplayText(cleaned, context);
		if (fromDisplay != null) {
			return fromDisplay;
		}
		String rawCleaned = WhisperReplyEnhancer.cleanPartyDisplayText(rawTag);
		if (!rawCleaned.isEmpty() && !rawCleaned.equals(cleaned)) {
			String fromRaw = WhisperReplyEnhancer.resolveFromDisplayText(rawCleaned, context);
			if (fromRaw != null) {
				return fromRaw;
			}
		}

		// 3. Built-in bot aliases or direct valid Java/Bedrock username
		String builtin = WhisperReplyEnhancer.lookupBuiltinAlias(cleaned);
		if (builtin != null) {
			return builtin;
		}
		if (WhisperReplyEnhancer.isValidPlayerName(cleaned)) {
			return cleaned;
		}
		if (!rawCleaned.isEmpty() && !rawCleaned.equals(cleaned) && WhisperReplyEnhancer.isValidPlayerName(rawCleaned)) {
			return rawCleaned;
		}
		return null;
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
		Component updated = insertRecursive(root, Style.EMPTY, targetOffset, head, cursor, inserted);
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

	private static MutableComponent applyInteractionFrom(MutableComponent head, Style effectiveStyle) {
		ClickEvent click = effectiveStyle.getClickEvent();
		HoverEvent hover = effectiveStyle.getHoverEvent();
		String insertion = effectiveStyle.getInsertion();
		if (click == null && hover == null && insertion == null) {
			return head;
		}
		return head.withStyle(style -> {
			Style updated = style;
			if (click != null) {
				updated = updated.withClickEvent(click);
			}
			if (hover != null) {
				updated = updated.withHoverEvent(hover);
			}
			if (insertion != null) {
				updated = updated.withInsertion(insertion);
			}
			return updated;
		});
	}

	private static Component insertRecursive(
			Component node,
			Style parentStyle,
			int targetOffset,
			MutableComponent head,
			int[] cursor,
			boolean[] inserted
	) {
		if (inserted[0]) {
			return node;
		}

		Style effectiveStyle = node.getStyle().applyTo(parentStyle);
		int start = cursor[0];
		String selfText = WhisperReplyEnhancer.selfText(node);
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
					return Component.empty().append(applyInteractionFrom(head.copy(), effectiveStyle)).append(node);
				}
			}
		} else if (node.getContents() instanceof TranslatableContents) {
			if (!selfText.isEmpty() && start == targetOffset && !selfText.startsWith("<")) {
				inserted[0] = true;
				return Component.empty().append(applyInteractionFrom(head.copy(), effectiveStyle)).append(node);
			}
		} else if (!selfText.isEmpty() && start == targetOffset) {
			inserted[0] = true;
			return Component.empty().append(applyInteractionFrom(head.copy(), effectiveStyle)).append(node);
		}

		List<Component> siblings = node.getSiblings();
		if (siblings.isEmpty()) {
			return node;
		}
		boolean anyChanged = false;
		List<Component> updatedSiblings = new ArrayList<>(siblings.size());
		for (Component sibling : siblings) {
			Component updated = insertRecursive(sibling, effectiveStyle, targetOffset, head, cursor, inserted);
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
		String selfText = WhisperReplyEnhancer.selfText(node);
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
