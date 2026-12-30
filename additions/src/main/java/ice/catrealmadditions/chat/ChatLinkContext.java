package ice.catrealmadditions.chat;

import ice.catrealmadditions.config.CatRealmConfig;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-message context passed to all {@link ChatLinkRule} instances while transforming a chat message.
 */
public record ChatLinkContext(
		CatRealmConfig.ChatLinksConfig config,
		String fullMessageText,
		boolean mailNotification,
		@Nullable String mailSubject,
		int mailSubjectStart,
		int mailSubjectEnd,
		GatewayPlayerIndex.Snapshot players,
		Map<String, String> tabDisplayNames,
		boolean codeSpanNode
) {
	private static final String MAIL_PREFIX_MARKER = "收到了由";
	private static final String MAIL_BODY_MARKER = "發送來的新郵件";
	private static final Pattern MAIL_SUBJECT_PATTERN = Pattern.compile(
			"發送來的新郵件\\s*(\\[([^\\]]+)]|【([^】]+)】)"
	);

	public static ChatLinkContext create(
			CatRealmConfig.ChatLinksConfig config,
			String fullMessageText,
			GatewayPlayerIndex.Snapshot players
	) {
		return create(config, fullMessageText, players, Map.of());
	}

	public static ChatLinkContext create(
			CatRealmConfig.ChatLinksConfig config,
			String fullMessageText,
			GatewayPlayerIndex.Snapshot players,
			Map<String, String> tabDisplayNames
	) {
		boolean isMail = isMailNotificationText(fullMessageText);
		String subject = null;
		int subjectStart = -1;
		int subjectEnd = -1;
		if (isMail) {
			Matcher matcher = MAIL_SUBJECT_PATTERN.matcher(fullMessageText);
			if (matcher.find()) {
				String raw = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
				if (raw != null && !raw.trim().isEmpty()) {
					subject = raw.trim();
					subjectStart = matcher.start(1);
					subjectEnd = matcher.end(1);
				}
			}
		}
		return new ChatLinkContext(
				config,
				fullMessageText,
				isMail,
				subject,
				subjectStart,
				subjectEnd,
				players,
				tabDisplayNames,
				false
		);
	}

	public ChatLinkContext withCodeSpan(boolean codeSpan) {
		if (this.codeSpanNode == codeSpan) {
			return this;
		}
		return new ChatLinkContext(
				config,
				fullMessageText,
				mailNotification,
				mailSubject,
				mailSubjectStart,
				mailSubjectEnd,
				players,
				tabDisplayNames,
				codeSpan
		);
	}

	public @Nullable String findByTabDisplayName(String cleanedDisplayName) {
		if (cleanedDisplayName.isEmpty() || tabDisplayNames.isEmpty()) {
			return null;
		}
		return tabDisplayNames.get(cleanedDisplayName.toLowerCase(Locale.ROOT));
	}

	public static boolean isMailNotificationText(String fullText) {
		return fullText.contains(MAIL_PREFIX_MARKER) && fullText.contains(MAIL_BODY_MARKER);
	}

	public static @Nullable String extractMailSubject(String fullText) {
		Matcher matcher = MAIL_SUBJECT_PATTERN.matcher(fullText);
		if (!matcher.find()) {
			return null;
		}
		String subject = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
		if (subject == null) {
			return null;
		}
		String trimmed = subject.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}
