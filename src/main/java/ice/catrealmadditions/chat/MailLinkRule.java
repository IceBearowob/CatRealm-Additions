package ice.catrealmadditions.chat;

import ice.catrealmadditions.compat.ModCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns CatRealm new-mail notification segments into clickable {@code /mail} shortcuts
 * while yielding sender player-name spans to {@link PlayerLinkRule} via lower priority.
 */
public final class MailLinkRule implements ChatLinkRule {
	private static final String MAIL_COMMAND = "/mail";
	private static final Pattern LEADING_TIMESTAMP_PATTERN = Pattern.compile("^\\s*\\[\\d{2}:\\d{2}(?::\\d{2})?]\\s*");

	@Override
	public List<ChatLinkMatch> findMatches(String text, ChatLinkContext context) {
		if (!context.config().mailLinks || !context.mailNotification() || ModCompat.shouldSkipMailLinks()) {
			return List.of();
		}

		int start = 0;
		Matcher tsMatcher = LEADING_TIMESTAMP_PATTERN.matcher(text);
		if (tsMatcher.find()) {
			start = tsMatcher.end();
		}

		int end = text.length();
		while (start < end && Character.isWhitespace(text.charAt(start))) {
			start++;
		}
		while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
			end--;
		}
		if (end <= start) {
			return List.of();
		}

		ClickEvent clickEvent = new ClickEvent.RunCommand(MAIL_COMMAND);
		HoverEvent hoverEvent = buildHover(context.mailSubject());
		return List.of(new ChatLinkMatch(
				start,
				end,
				ChatLinkMatch.PRIORITY_MAIL,
				clickEvent,
				hoverEvent,
				null
		));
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
