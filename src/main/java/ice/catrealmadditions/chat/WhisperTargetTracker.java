package ice.catrealmadditions.chat;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracks recent outgoing whisper targets ({@code /msg}, {@code /tell}, {@code /w}) and
 * session-level display-name to username aliases so whisper quick-reply buttons resolve
 * accurately even for nicknames or server bots absent from Gateway or Tab lists.
 */
public final class WhisperTargetTracker {
	static final long RECENT_OUTGOING_WINDOW_MS = 5_000L;
	private static final int MAX_ALIAS_ENTRIES = 256;
	private static final Pattern WHISPER_COMMAND_PATTERN = Pattern.compile(
			"^/?(?i)(?:msg|tell|w)\\s+(\\.?[A-Za-z0-9_]{1,16})(?:\\s+.*)?$"
	);

	private static final Map<String, String> DISPLAY_TO_USERNAME = new ConcurrentHashMap<>();
	private static volatile @Nullable String lastOutgoingTarget;
	private static volatile long lastOutgoingTimestampMs;

	private WhisperTargetTracker() {
	}

	public static void recordOutgoingCommand(@Nullable String command) {
		recordOutgoingCommand(command, System.currentTimeMillis());
	}

	public static void recordOutgoingCommand(@Nullable String command, long nowMs) {
		if (command == null || command.isBlank()) {
			return;
		}
		Matcher matcher = WHISPER_COMMAND_PATTERN.matcher(command.trim());
		if (!matcher.matches()) {
			return;
		}
		lastOutgoingTarget = matcher.group(1);
		lastOutgoingTimestampMs = nowMs;
	}

	public static @Nullable String peekRecentOutgoingTarget() {
		return peekRecentOutgoingTarget(System.currentTimeMillis());
	}

	public static @Nullable String peekRecentOutgoingTarget(long nowMs) {
		String target = lastOutgoingTarget;
		if (target == null) {
			return null;
		}
		long elapsed = nowMs - lastOutgoingTimestampMs;
		if (elapsed < 0 || elapsed > RECENT_OUTGOING_WINDOW_MS) {
			return null;
		}
		return target;
	}

	public static void rememberAlias(@Nullable String cleanedDisplayName, @Nullable String username) {
		if (cleanedDisplayName == null || username == null) {
			return;
		}
		String key = cleanedDisplayName.trim().toLowerCase(Locale.ROOT);
		String value = username.trim();
		if (key.isEmpty() || value.isEmpty() || key.equalsIgnoreCase(value)) {
			return;
		}
		if (DISPLAY_TO_USERNAME.size() >= MAX_ALIAS_ENTRIES && !DISPLAY_TO_USERNAME.containsKey(key)) {
			DISPLAY_TO_USERNAME.clear();
		}
		DISPLAY_TO_USERNAME.put(key, value);
	}

	public static @Nullable String lookupAlias(@Nullable String cleanedDisplayName) {
		if (cleanedDisplayName == null) {
			return null;
		}
		String key = cleanedDisplayName.trim().toLowerCase(Locale.ROOT);
		if (key.isEmpty()) {
			return null;
		}
		return DISPLAY_TO_USERNAME.get(key);
	}

	public static void clear() {
		lastOutgoingTarget = null;
		lastOutgoingTimestampMs = 0L;
		DISPLAY_TO_USERNAME.clear();
	}
}
