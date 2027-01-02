package ice.catrealmadditions.chat;

import ice.catrealmcore.compat.ModCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;

/**
 * Turns only the bracketed subject (e.g. {@code [希望和你成為朋友]}) of CatRealm
 * new-mail notifications into a clickable {@code /mail} shortcut.
 */
public final class MailLinkRule {
	static final String MAIL_TRANSLATION_KEY = "plugins.player_database.received_new_mail_from";
	private static final String MAIL_COMMAND = "/mail";

	private MailLinkRule() {
	}

	static boolean isEnabled(ChatLinkContext context) {
		return context.config().enabled
				&& context.config().mailLinks
				&& !ModCompat.shouldSkipMailLinks();
	}

	/**
	 * Links the subject argument of a {@link #MAIL_TRANSLATION_KEY} translatable node inline
	 * during {@link ChatComponentTransformer}'s main tree pass.
	 */
	static Component linkSubjectArg(
			Component subjectArg,
			ChatLinkContext context,
			boolean inheritedClickEvent,
			boolean inheritedRealHover
	) {
		if (inheritedClickEvent) {
			return subjectArg;
		}
		String subject = context.mailSubject();
		if (subject == null || subject.isBlank()) {
			subject = extractSubjectFromComponent(subjectArg);
		}
		return applyLinkToSubject(
				subjectArg,
				new ClickEvent.RunCommand(MAIL_COMMAND),
				buildHover(subject),
				inheritedRealHover
		);
	}

	/**
	 * Links only the bracketed mail subject span ({@code [subject]} / {@code 【subject】})
	 * in plain-text new-mail notifications without overwriting any existing server click event.
	 */
	static Component linkPlainMailSubject(Component root, ChatLinkContext context) {
		if (!isEnabled(context) || !context.mailNotification()) {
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
