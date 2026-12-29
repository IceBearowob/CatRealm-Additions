package ice.catrealmadditions.chat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Recursively transforms chat {@link Component} trees, attaching clickable shortcuts
 * to plain-text spans while preserving all existing colors, fonts, and server click events.
 */
public final class ChatComponentTransformer {
	private static final List<ChatLinkRule> DEFAULT_RULES = List.of(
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
		Component transformed = transformNode(message, context, false, null, false);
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

		// If a dimmed backtick code-span container wraps multiple plain-text siblings
		// (e.g. {"text":"","color":"#BF3F3F","extra":[{"text":"/mail msg "},{"text":"Ice_CatBear 12"}]}),
		// treat the entire code-span subtree as one slash command when it starts with '/'.
		List<Component> originalSiblings = node.getSiblings();
		if (!hasClickEvent && isCodeSpan && context.config().commandLinks && !originalSiblings.isEmpty()
				&& isPurePlainCodeSpanSubtree(node, effectiveColor)) {
			String combined = node.getString();
			ChatLinkMatch wholeMatch = CommandLinkRule.matchCodeSpanText(combined);
			if (wholeMatch != null) {
				return buildSplitComponent(combined, style, List.of(wholeMatch));
			}
			// Non-slash code span (e.g. `123`) must not be turned into a command.
			// Still allow normal recursion if needed, or return unchanged when not a command.
		}

		boolean siblingsChanged = false;
		List<Component> workingSiblings = mergeAdjacentCodeSpanSiblings(originalSiblings, effectiveColor, hasClickEvent);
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

	private static boolean isPurePlainCodeSpanSubtree(Component node, @Nullable TextColor expectedColor) {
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

	private static List<Component> mergeAdjacentCodeSpanSiblings(
			List<Component> siblings,
			@Nullable TextColor parentColor,
			boolean parentHasClick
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
				while (j < siblings.size()) {
					Component next = siblings.get(j);
					TextColor nextColor = next.getStyle().getColor();
					if (isMergeableCodeSpanLeaf(next, nextColor, parentColor)
							&& firstColor != null && nextColor != null
							&& firstColor.getValue() == nextColor.getValue()
							&& first.getStyle().equals(next.getStyle())) {
						j++;
					} else {
						break;
					}
				}
				if (j - i > 1) {
					if (merged == null) {
						merged = new ArrayList<>(siblings.subList(0, i));
					}
					StringBuilder sb = new StringBuilder();
					for (int k = i; k < j; k++) {
						sb.append(((PlainTextContents) siblings.get(k).getContents()).text());
					}
					merged.add(Component.literal(sb.toString()).withStyle(first.getStyle()));
					i = j;
					continue;
				}
			}
			if (merged != null) {
				merged.add(first);
			}
			i++;
		}
		return merged != null ? merged : siblings;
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
	private static boolean isMyCompassChatClickWrapper(Component node) {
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
