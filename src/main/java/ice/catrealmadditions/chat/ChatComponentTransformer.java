package ice.catrealmadditions.chat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Recursively transforms chat {@link Component} trees, attaching clickable shortcuts
 * to plain-text spans while preserving all existing colors, fonts, and server click events.
 */
public final class ChatComponentTransformer {
	private static final Identifier MINECRAFT_IMAGE_FONT_ID = Identifier.withDefaultNamespace("image");

	private static final List<ChatLinkRule> DEFAULT_RULES = List.of(
			new WebLinkRule(),
			new CommandLinkRule(),
			new PlayerLinkRule(),
			new MailLinkRule()
	);

	private final List<ChatLinkRule> rules;

	public ChatComponentTransformer(List<ChatLinkRule> rules) {
		this.rules = List.copyOf(rules);
	}

	public static ChatComponentTransformer createDefault() {
		return new ChatComponentTransformer(DEFAULT_RULES);
	}

	public Component transform(Component message, ChatLinkContext context) {
		return transform(message, context, PlayerFaceCache.get()::requestFace, null);
	}

	public Component transform(
			Component message,
			ChatLinkContext context,
			PlayerHeadEnhancer.FaceLookup faceLookup,
			PlayerHeadEnhancer.@Nullable PendingConsumer onPendingHead
	) {
		if (!context.config().enabled) {
			return message;
		}
		Component withSpanLinks = WhisperReplyEnhancer.linkHeaderPlayer(message, context);
		withSpanLinks = MailLinkRule.linkMailSubject(withSpanLinks, context);
		Component transformed = transformNode(withSpanLinks, context, false, null, false);
		Component withWhisper = WhisperReplyEnhancer.enhance(message, transformed, context);
		return PlayerHeadEnhancer.enhance(message, withWhisper, context, faceLookup, onPendingHead);
	}

	private Component transformNode(
			Component node,
			ChatLinkContext context,
			boolean inheritedClickEvent,
			@Nullable TextColor inheritedColor,
			boolean inheritedCodeSpan
	) {
		Style style = node.getStyle();
		boolean isMyCompassWrapper = isMyCompassChatClickWrapper(node);
		boolean hasClickEvent = inheritedClickEvent || (!isMyCompassWrapper && style.getClickEvent() != null);
		TextColor nodeColor = style.getColor();
		TextColor effectiveColor = nodeColor != null ? nodeColor : inheritedColor;
		boolean isCodeSpan = nodeColor != null
				? CommandLinkRule.isCodeSpanColor(nodeColor, inheritedColor)
				: (inheritedCodeSpan || CommandLinkRule.isCodeSpanColor(effectiveColor, null));

		// CatRealm renders inline Discord images (emojis, stickers, attachments) as a container
		// carrying insertion="https://..." over a subtree rendered with font=minecraft:image.
		// Attach our confirmation click + image-link hover on the container while preserving
		// pixel colors, font, and insertion untouched, and skip text scanning on the pixel glyphs.
		List<Component> originalSiblings = node.getSiblings();
		if (!hasClickEvent && context.config().webLinks && isClickableInlineImageNode(node, style)) {
			String imageUrl = WebLinkRule.normalizeHttpsUrl(style.getInsertion());
			if (imageUrl != null) {
				Style updatedStyle = style.withClickEvent(ChatLinkService.createConfirmUrlClickEvent(imageUrl));
				if (style.getHoverEvent() == null) {
					updatedStyle = updatedStyle.withHoverEvent(WebLinkRule.buildImageLinkHover(imageUrl));
				}
				MutableComponent copy = node.plainCopy().withStyle(updatedStyle);
				for (Component sibling : originalSiblings) {
					copy.append(sibling);
				}
				return copy;
			}
		}

		// If a dimmed backtick code-span container wraps multiple plain-text siblings
		// (e.g. {"text":"","color":"#BF3F3F","extra":[{"text":"/mail msg "},{"text":"Ice_CatBear 12"}]}),
		// treat the entire code-span subtree as one slash command when it starts with '/' —
		// including when the server injects an inline PlayerSprite before a player-name argument.
		if (!hasClickEvent && isCodeSpan && context.config().commandLinks && !originalSiblings.isEmpty()
				&& isPurePlainCodeSpanSubtree(node, effectiveColor)) {
			String combined = extractPlainCodeSpanText(node);
			ChatLinkMatch wholeMatch = CommandLinkRule.matchCodeSpanText(combined);
			if (wholeMatch != null) {
				return buildSplitComponent(combined, style, List.of(wholeMatch));
			}
			// Non-slash code span (e.g. `123`) must not be turned into a command.
			// Still allow normal recursion so any PlayerSprite or player link is preserved.
		}

		boolean siblingsChanged = false;
		List<Component> workingSiblings = mergeAdjacentCodeSpanSiblings(
				originalSiblings,
				effectiveColor,
				hasClickEvent,
				context.config().commandLinks
		);
		workingSiblings = mergeBareCommandsAcrossPlayerSprites(
				workingSiblings,
				effectiveColor,
				hasClickEvent,
				context
		);
		if (workingSiblings != originalSiblings) {
			siblingsChanged = true;
		}
		List<Component> transformedSiblings = null;
		if (!workingSiblings.isEmpty()) {
			transformedSiblings = new ArrayList<>(workingSiblings.size());
			for (Component sibling : workingSiblings) {
				Component updated = transformNode(sibling, context, hasClickEvent, effectiveColor, isCodeSpan);
				if (updated != sibling) {
					siblingsChanged = true;
				}
				transformedSiblings.add(updated);
			}
		}

		// Handle TranslatableContents arguments recursively without altering translation keys.
		if (node.getContents() instanceof TranslatableContents translatable) {
			Object[] args = translatable.getArgs();
			boolean argsChanged = false;
			Object[] nextArgs = args;
			if (args.length > 0) {
				nextArgs = new Object[args.length];
				for (int i = 0; i < args.length; i++) {
					Object arg = args[i];
					if (arg instanceof Component argComponent) {
						Component updatedArg = transformNode(argComponent, context, hasClickEvent, effectiveColor, isCodeSpan);
						if (updatedArg != argComponent) {
							argsChanged = true;
						}
						nextArgs[i] = updatedArg;
					} else {
						nextArgs[i] = arg;
					}
				}
			}
			if (!argsChanged && !siblingsChanged) {
				return node;
			}
			MutableComponent rebuilt = Component.translatableWithFallback(
					translatable.getKey(),
					translatable.getFallback(),
					nextArgs
			).withStyle(style);
			if (transformedSiblings != null) {
				for (Component sibling : transformedSiblings) {
					rebuilt.append(sibling);
				}
			}
			return rebuilt;
		}

		// Only split and enhance plain-text nodes that do not already have a click event.
		if (!hasClickEvent && node.getContents() instanceof PlainTextContents plain) {
			String text = plain.text();
			if (!text.isEmpty()) {
				ChatLinkContext nodeContext = context.withCodeSpan(isCodeSpan);
				List<ChatLinkMatch> resolved = collectAndResolveMatches(text, nodeContext);
				if (!resolved.isEmpty()) {
					MutableComponent container = buildSplitComponent(text, style, resolved);
					if (transformedSiblings != null) {
						for (Component sibling : transformedSiblings) {
							container.append(sibling);
						}
					}
					return container;
				}
			}
		}

		if (!siblingsChanged) {
			return node;
		}

		MutableComponent copy = node.plainCopy().withStyle(style);
		if (transformedSiblings != null) {
			for (Component sibling : transformedSiblings) {
				copy.append(sibling);
			}
		}
		return copy;
	}

	private static boolean isClickableInlineImageNode(Component node, Style style) {
		String insertion = style.getInsertion();
		if (insertion == null || WebLinkRule.parseValidHttpsUri(insertion) == null) {
			return false;
		}
		return containsImageFont(node);
	}

	private static boolean containsImageFont(Component node) {
		FontDescription font = node.getStyle().getFont();
		if (font instanceof FontDescription.Resource resource && MINECRAFT_IMAGE_FONT_ID.equals(resource.id())) {
			return true;
		}
		for (Component sibling : node.getSiblings()) {
			if (containsImageFont(sibling)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isPurePlainCodeSpanSubtree(Component node, @Nullable TextColor expectedColor) {
		if (isPlainPlayerSpriteLeaf(node)) {
			return true;
		}
		if (!(node.getContents() instanceof PlainTextContents)) {
			return false;
		}
		Style style = node.getStyle();
		if (style.getClickEvent() != null) {
			return false;
		}
		TextColor color = style.getColor();
		if (color != null && expectedColor != null && color.getValue() != expectedColor.getValue()) {
			return false;
		}
		for (Component sibling : node.getSiblings()) {
			if (!isPurePlainCodeSpanSubtree(sibling, expectedColor)) {
				return false;
			}
		}
		return true;
	}

	private static String extractPlainCodeSpanText(Component node) {
		StringBuilder sb = new StringBuilder();
		appendPlainCodeSpanText(node, sb);
		return sb.toString();
	}

	private static void appendPlainCodeSpanText(Component node, StringBuilder sb) {
		if (node.getContents() instanceof PlainTextContents plain) {
			sb.append(plain.text());
		}
		for (Component sibling : node.getSiblings()) {
			appendPlainCodeSpanText(sibling, sb);
		}
	}

	private static List<Component> mergeAdjacentCodeSpanSiblings(
			List<Component> siblings,
			@Nullable TextColor parentColor,
			boolean parentHasClick,
			boolean commandLinksEnabled
	) {
		if (parentHasClick || siblings.size() < 2) {
			return siblings;
		}
		List<Component> merged = null;
		int i = 0;
		while (i < siblings.size()) {
			Component first = siblings.get(i);
			TextColor firstColor = first.getStyle().getColor();
			if (isMergeableCodeSpanLeaf(first, firstColor, parentColor)) {
				int j = i + 1;
				boolean hasSprite = false;
				while (j < siblings.size()) {
					Component next = siblings.get(j);
					TextColor nextColor = next.getStyle().getColor();
					if (isMergeableCodeSpanLeaf(next, nextColor, parentColor)
							&& firstColor != null && nextColor != null
							&& firstColor.getValue() == nextColor.getValue()
							&& first.getStyle().equals(next.getStyle())) {
						j++;
					} else if (isPlainPlayerSpriteLeaf(next)) {
						hasSprite = true;
						j++;
					} else {
						break;
					}
				}
				// Never swallow trailing PlayerSprites outside the code span.
				while (j > i + 1 && isPlainPlayerSpriteLeaf(siblings.get(j - 1))) {
					j--;
				}
				if (hasSprite) {
					hasSprite = false;
					for (int k = i; k < j; k++) {
						if (isPlainPlayerSpriteLeaf(siblings.get(k))) {
							hasSprite = true;
							break;
						}
					}
				}
				if (j - i > 1) {
					StringBuilder sb = new StringBuilder();
					for (int k = i; k < j; k++) {
						if (siblings.get(k).getContents() instanceof PlainTextContents plain) {
							sb.append(plain.text());
						}
					}
					String combined = sb.toString();
					// Only collapse server-injected PlayerSprites inside a code span when the
					// combined text actually forms a valid slash command; otherwise keep sprites intact.
					if (!hasSprite || (commandLinksEnabled && CommandLinkRule.matchCodeSpanText(combined) != null)) {
						if (merged == null) {
							merged = new ArrayList<>(siblings.subList(0, i));
						}
						merged.add(Component.literal(combined).withStyle(first.getStyle()));
						i = j;
						continue;
					}
				}
			}
			if (merged != null) {
				merged.add(first);
			}
			i++;
		}
		return merged != null ? merged : siblings;
	}

	private List<Component> mergeBareCommandsAcrossPlayerSprites(
			List<Component> siblings,
			@Nullable TextColor parentColor,
			boolean parentHasClick,
			ChatLinkContext context
	) {
		if (parentHasClick || !context.config().commandLinks || siblings.size() < 3) {
			return siblings;
		}
		CommandLinkRule commandRule = findCommandRule();
		if (commandRule == null) {
			return siblings;
		}

		List<Component> merged = null;
		int i = 0;
		while (i < siblings.size()) {
			Component first = siblings.get(i);
			if (isMergeablePlainTextLeaf(first, parentColor)) {
				int j = i + 1;
				while (j < siblings.size()) {
					Component next = siblings.get(j);
					if ((isMergeablePlainTextLeaf(next, parentColor) && first.getStyle().equals(next.getStyle()))
							|| isPlainPlayerSpriteLeaf(next)) {
						j++;
					} else {
						break;
					}
				}
				while (j > i + 1 && isPlainPlayerSpriteLeaf(siblings.get(j - 1))) {
					j--;
				}

				List<SpritePosition> spritePositions = new ArrayList<>();
				StringBuilder combinedBuilder = new StringBuilder();
				for (int k = i; k < j; k++) {
					Component item = siblings.get(k);
					if (item.getContents() instanceof PlainTextContents plain) {
						combinedBuilder.append(plain.text());
					} else if (isPlainPlayerSpriteLeaf(item)) {
						spritePositions.add(new SpritePosition(k, combinedBuilder.length()));
					}
				}

				if (!spritePositions.isEmpty()) {
					String combined = combinedBuilder.toString();
					if (combined.indexOf('/') >= 0) {
						List<ChatLinkMatch> matches = commandRule.findMatches(combined, context.withCodeSpan(false));
						Set<Integer> swallowedIndices = new HashSet<>();
						for (SpritePosition sp : spritePositions) {
							for (ChatLinkMatch match : matches) {
								if (match.start() < sp.charOffset() && sp.charOffset() < match.end()) {
									swallowedIndices.add(sp.siblingIndex());
									break;
								}
							}
						}
						if (!swallowedIndices.isEmpty()) {
							if (merged == null) {
								merged = new ArrayList<>(siblings.subList(0, i));
							}
							StringBuilder chunk = new StringBuilder();
							for (int k = i; k < j; k++) {
								Component item = siblings.get(k);
								if (item.getContents() instanceof PlainTextContents plain) {
									chunk.append(plain.text());
								} else if (!swallowedIndices.contains(k)) {
									if (!chunk.isEmpty()) {
										merged.add(Component.literal(chunk.toString()).withStyle(first.getStyle()));
										chunk.setLength(0);
									}
									merged.add(item);
								}
							}
							if (!chunk.isEmpty()) {
								merged.add(Component.literal(chunk.toString()).withStyle(first.getStyle()));
							}
							i = j;
							continue;
						}
					}
				}
			}
			if (merged != null) {
				merged.add(first);
			}
			i++;
		}
		return merged != null ? merged : siblings;
	}

	private @Nullable CommandLinkRule findCommandRule() {
		for (ChatLinkRule rule : this.rules) {
			if (rule instanceof CommandLinkRule commandRule) {
				return commandRule;
			}
		}
		return null;
	}

	private static boolean isMergeableCodeSpanLeaf(
			Component node,
			@Nullable TextColor nodeColor,
			@Nullable TextColor parentColor
	) {
		return node.getSiblings().isEmpty()
				&& node.getContents() instanceof PlainTextContents
				&& node.getStyle().getClickEvent() == null
				&& nodeColor != null
				&& CommandLinkRule.isCodeSpanColor(nodeColor, parentColor);
	}

	private static boolean isMergeablePlainTextLeaf(Component node, @Nullable TextColor parentColor) {
		return node.getSiblings().isEmpty()
				&& node.getContents() instanceof PlainTextContents
				&& node.getStyle().getClickEvent() == null
				&& !CommandLinkRule.isCodeSpanColor(node.getStyle().getColor(), parentColor);
	}

	private static boolean isPlainPlayerSpriteLeaf(Component node) {
		return node.getSiblings().isEmpty()
				&& node.getStyle().getClickEvent() == null
				&& node.getContents() instanceof ObjectContents obj
				&& obj.contents() instanceof PlayerSprite;
	}

	private record SpritePosition(int siblingIndex, int charOffset) {
	}

	private List<ChatLinkMatch> collectAndResolveMatches(String text, ChatLinkContext context) {
		List<ChatLinkMatch> raw = new ArrayList<>();
		for (ChatLinkRule rule : this.rules) {
			List<ChatLinkMatch> found = rule.findMatches(text, context);
			for (ChatLinkMatch match : found) {
				if (match.isValidFor(text.length())) {
					raw.add(match);
				}
			}
		}
		if (raw.isEmpty()) {
			return List.of();
		}

		// Sort by descending priority, then longer span first, then earlier start.
		raw.sort(Comparator.comparingInt(ChatLinkMatch::priority).reversed()
				.thenComparingInt(m -> -(m.end() - m.start()))
				.thenComparingInt(ChatLinkMatch::start));

		// Accept matches in priority order; lower-priority matches (such as MailLinkRule)
		// are split around already-claimed higher-priority spans (such as PlayerLinkRule).
		List<ChatLinkMatch> accepted = new ArrayList<>();
		for (ChatLinkMatch candidate : raw) {
			if (candidate.priority() <= ChatLinkMatch.PRIORITY_MAIL) {
				addWithGapSplitting(accepted, candidate);
			} else if (!overlapsAny(accepted, candidate.start(), candidate.end())) {
				accepted.add(candidate);
			}
		}

		accepted.sort(Comparator.comparingInt(ChatLinkMatch::start));
		return accepted;
	}

	private static void addWithGapSplitting(List<ChatLinkMatch> accepted, ChatLinkMatch candidate) {
		List<int[]> gaps = List.of(new int[]{candidate.start(), candidate.end()});
		for (ChatLinkMatch existing : accepted) {
			List<int[]> nextGaps = new ArrayList<>();
			for (int[] gap : gaps) {
				int gs = gap[0];
				int ge = gap[1];
				if (existing.end() <= gs || existing.start() >= ge) {
					nextGaps.add(gap);
				} else {
					if (existing.start() > gs) {
						nextGaps.add(new int[]{gs, existing.start()});
					}
					if (existing.end() < ge) {
						nextGaps.add(new int[]{existing.end(), ge});
					}
				}
			}
			gaps = nextGaps;
			if (gaps.isEmpty()) {
				return;
			}
		}

		for (int[] gap : gaps) {
			if (gap[1] > gap[0]) {
				accepted.add(new ChatLinkMatch(
						gap[0],
						gap[1],
						candidate.priority(),
						candidate.clickEvent(),
						candidate.hoverEvent(),
						candidate.insertion()
				));
			}
		}
	}

	private static boolean overlapsAny(List<ChatLinkMatch> accepted, int start, int end) {
		for (ChatLinkMatch existing : accepted) {
			if (start < existing.end() && end > existing.start()) {
				return true;
			}
		}
		return false;
	}

	private static MutableComponent buildSplitComponent(String text, Style baseStyle, List<ChatLinkMatch> matches) {
		MutableComponent container = Component.empty().withStyle(baseStyle);
		int cursor = 0;

		for (ChatLinkMatch match : matches) {
			if (match.start() > cursor) {
				container.append(Component.literal(text.substring(cursor, match.start())));
			}
			Style matchStyle = Style.EMPTY.withClickEvent(match.clickEvent());
			if (match.hoverEvent() != null && baseStyle.getHoverEvent() == null) {
				matchStyle = matchStyle.withHoverEvent(match.hoverEvent());
			}
			if (match.insertion() != null && baseStyle.getInsertion() == null) {
				matchStyle = matchStyle.withInsertion(match.insertion());
			}
			final Style appliedStyle = matchStyle;
			MutableComponent segment = match.displayOverride() != null
					? match.displayOverride().copy()
					: Component.literal(text.substring(match.start(), match.end()));
			container.append(segment.withStyle(existing -> appliedStyle.applyTo(existing)));
			cursor = match.end();
		}

		if (cursor < text.length()) {
			container.append(Component.literal(text.substring(cursor)));
		}
		return container;
	}

	public static @Nullable String firstPlainText(Component component) {
		return component.getContents() instanceof PlainTextContents plain ? plain.text() : null;
	}

	/**
	 * Detects MyCompass's outer click-to-whisper wrapper ({@code Component.empty()} carrying
	 * {@code SuggestCommand("/msg ...")} and {@code myfriends.chat.whisper} hover text) so
	 * CatRealm Additions can still enhance inner command/player/mail spans while preserving
	 * MyCompass's click-to-whisper fallback on unmatched text.
	 */
	static boolean isMyCompassChatClickWrapper(Component node) {
		if (!(node.getContents() instanceof PlainTextContents plain) || !plain.text().isEmpty()) {
			return false;
		}
		Style style = node.getStyle();
		if (!(style.getClickEvent() instanceof ClickEvent.SuggestCommand suggest)
				|| !suggest.command().startsWith("/msg ")) {
			return false;
		}
		if (!(style.getHoverEvent() instanceof HoverEvent.ShowText showText)) {
			return false;
		}
		return showText.value().getContents() instanceof TranslatableContents translatable
				&& "myfriends.chat.whisper".equals(translatable.getKey());
	}
}
