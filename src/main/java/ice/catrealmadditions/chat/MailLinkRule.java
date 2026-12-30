package ice.catrealmadditions.chat;

import ice.catrealmadditions.compat.ModCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns only the bracketed subject (e.g. {@code [希望和你成為朋友]}) of CatRealm
 * new-mail notifications into a clickable {@code /mail} shortcut.
 */
public final class MailLinkRule implements ChatLinkRule {
	static final String MAIL_TRANSLATION_KEY = "plugins.player_database.received_new_mail_from";
	private static final String MAIL_COMMAND = "/mail";

	@Override
	public List<ChatLinkMatch> findMatches(String text, ChatLinkContext context) {
		return List.of();
	}

	/**
	 * Links only the bracketed mail subject span ({@code [subject]} / {@code 【subject】})
	 * across the component tree without overwriting any existing server click event.
	 */
	public static Component linkMailSubject(Component root, ChatLinkContext context) {
		if (!context.config().enabled
				|| !context.config().mailLinks
				|| ModCompat.shouldSkipMailLinks()) {
			return root;
		}
		boolean[] matchedTranslation = {false};
		Component translatedResult = linkMailTranslationNode(root, context, false, false, matchedTranslation);
		if (matchedTranslation[0]) {
			return translatedResult;
		}
		if (!context.mailNotification()) {
			return root;
		}
		int start = context.mailSubjectStart();
		int end = context.mailSubjectEnd();
		if (start < 0 || end <= start) {
			return root;
		}
		return WhisperReplyEnhancer.attachLinkToSpan(
				root,
				start,
				end,
				new ClickEvent.RunCommand(MAIL_COMMAND),
				buildHover(context.mailSubject()),
				null
		);
	}

	private static Component linkMailTranslationNode(
			Component node,
			ChatLinkContext context,
			boolean inheritedClickEvent,
			boolean inheritedRealHover,
			boolean[] matchedTranslation
	) {
		Style style = node.getStyle();
		boolean isMyCompassWrapper = ChatComponentTransformer.isMyCompassChatClickWrapper(node);
		boolean hasClickEvent = inheritedClickEvent || (!isMyCompassWrapper && style.getClickEvent() != null);
		boolean hasRealHover = inheritedRealHover || (!isMyCompassWrapper && style.getHoverEvent() != null);

		if (node.getContents() instanceof TranslatableContents translatable
				&& MAIL_TRANSLATION_KEY.equals(translatable.getKey())) {
			matchedTranslation[0] = true;
			Object[] args = translatable.getArgs();
			if (hasClickEvent || args.length < 2 || !(args[1] instanceof Component subjectArg)) {
				return node;
			}
			String subject = context.mailSubject();
			if (subject == null || subject.isBlank()) {
				subject = extractSubjectFromComponent(subjectArg);
			}
			Component linkedSubject = applyLinkToSubject(
					subjectArg,
					new ClickEvent.RunCommand(MAIL_COMMAND),
					buildHover(subject),
					hasRealHover
			);
			if (linkedSubject == subjectArg) {
				return node;
			}
			Object[] nextArgs = args.clone();
			nextArgs[1] = linkedSubject;
			MutableComponent rebuilt = Component.translatableWithFallback(
					translatable.getKey(),
					translatable.getFallback(),
					nextArgs
			).withStyle(style);
			for (Component sibling : node.getSiblings()) {
				rebuilt.append(sibling);
			}
			return rebuilt;
		}

		List<Component> siblings = node.getSiblings();
		if (siblings.isEmpty()) {
			return node;
		}
		boolean changed = false;
		List<Component> updatedSiblings = new ArrayList<>(siblings.size());
		for (Component sibling : siblings) {
			Component updated = linkMailTranslationNode(sibling, context, hasClickEvent, hasRealHover, matchedTranslation);
			if (updated != sibling) {
				changed = true;
			}
			updatedSiblings.add(updated);
		}
		if (!changed) {
			return node;
		}
		MutableComponent copy = node.plainCopy().withStyle(style);
		for (Component sibling : updatedSiblings) {
			copy.append(sibling);
		}
		return copy;
	}

	private static Component applyLinkToSubject(
			Component subjectComp,
			ClickEvent clickEvent,
			HoverEvent hoverEvent,
			boolean inheritedRealHover
	) {
		Style style = subjectComp.getStyle();
		if (style.getClickEvent() != null) {
			return subjectComp;
		}
		boolean hasRealHover = inheritedRealHover || style.getHoverEvent() != null;
		Style updated = style.withClickEvent(clickEvent);
		if (!hasRealHover) {
			updated = updated.withHoverEvent(hoverEvent);
		}
		MutableComponent copy = subjectComp.plainCopy().withStyle(updated);
		for (Component sibling : subjectComp.getSiblings()) {
			copy.append(sibling);
		}
		return copy;
	}

	private static @Nullable String extractSubjectFromComponent(Component subjectComp) {
		String raw = subjectComp.getString().trim();
		if (raw.length() >= 2
				&& ((raw.startsWith("[") && raw.endsWith("]"))
				|| (raw.startsWith("【") && raw.endsWith("】")))) {
			raw = raw.substring(1, raw.length() - 1).trim();
		}
		return raw.isEmpty() ? null : raw;
	}

	private static HoverEvent buildHover(@Nullable String subject) {
		MutableComponent tooltip = Component.empty();
		if (subject != null && !subject.isBlank()) {
			ChatFormatting subjectColor = subject.equals("標題為空") ? ChatFormatting.GRAY : ChatFormatting.GOLD;
			tooltip.append(Component.translatable("gui.catrealm-additions.chat_links.hover.mail_subject", subject)
							.withStyle(subjectColor))
					.append(Component.literal("\n\n"));
		}
		tooltip.append(ChatLinkIcons.actionHint(
						Component.translatable("gui.catrealm-additions.chat_links.hover.mail_action")
								.withStyle(ChatFormatting.WHITE)))
				.append(Component.literal("\n"))
				.append(ChatLinkIcons.commandPreview(MAIL_COMMAND));
		return new HoverEvent.ShowText(tooltip);
	}
}
