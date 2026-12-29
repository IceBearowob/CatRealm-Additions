package ice.catrealmadditions.chat;

import ice.catrealmadditions.compat.ModCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Turns only the bracketed subject (e.g. {@code [希望和你成為朋友]}) of CatRealm
 * new-mail notifications into a clickable {@code /mail} shortcut.
 */
public final class MailLinkRule implements ChatLinkRule {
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
				|| !context.mailNotification()
				|| ModCompat.shouldSkipMailLinks()) {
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
