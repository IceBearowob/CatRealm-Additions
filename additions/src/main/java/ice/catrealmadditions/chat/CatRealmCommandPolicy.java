package ice.catrealmadditions.chat;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validates and normalizes CatRealm chat slash commands.
 */
public final class CatRealmCommandPolicy {
	private static final int MAX_COMMAND_LENGTH = 256;

	private static final Pattern COMMAND_ROOT_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9_:-]{0,63}");
	private static final Pattern IDENTIFIER_ARG_PATTERN = Pattern.compile("[A-Za-z0-9_\\-]{1,64}");

	private CatRealmCommandPolicy() {
	}

	public record Evaluation(String normalizedCommand) {
		public String withoutLeadingSlash() {
			return normalizedCommand.startsWith("/") ? normalizedCommand.substring(1) : normalizedCommand;
		}
	}

	/**
	 * Validates and normalizes a candidate slash command.
	 */
	public static @Nullable Evaluation evaluate(@Nullable String rawCommand) {
		return evaluate(rawCommand, false);
	}

	/**
	 * Validates and normalizes a candidate slash command, preserving its arguments.
	 */
	public static @Nullable Evaluation evaluate(@Nullable String rawCommand, boolean backtickQuoted) {
		if (rawCommand == null) {
			return null;
		}
		String trimmed = rawCommand.trim();
		if (trimmed.length() < 2 || trimmed.length() > MAX_COMMAND_LENGTH || !trimmed.startsWith("/")) {
			return null;
		}
		for (int i = 0; i < trimmed.length(); i++) {
			if (Character.isISOControl(trimmed.charAt(i))) {
				return null;
			}
		}

		String body = trimmed.substring(1).trim();
		if (body.isEmpty()) {
			return null;
		}

		int firstSpace = 0;
		while (firstSpace < body.length() && !Character.isWhitespace(body.charAt(firstSpace))) {
			firstSpace++;
		}
		String rootToken = body.substring(0, firstSpace);
		if (!COMMAND_ROOT_PATTERN.matcher(rootToken).matches()) {
			return null;
		}

		String root = stripPluginNamespace(rootToken).toLowerCase(Locale.ROOT);
		if (root.isEmpty() || root.indexOf(':') >= 0 || !Character.isLetter(root.charAt(0))) {
			return null;
		}

		String normalizedBody = rootToken.indexOf(':') >= 0
				? root + body.substring(firstSpace)
				: body;
		return new Evaluation("/" + normalizedBody);
	}

	private static String stripPluginNamespace(String rootToken) {
		int colon = rootToken.indexOf(':');
		if (colon < 0) {
			return rootToken;
		}
		String namespace = rootToken.substring(0, colon).toLowerCase(Locale.ROOT);
		if (!IDENTIFIER_ARG_PATTERN.matcher(namespace).matches()) {
			return "";
		}
		return rootToken.substring(colon + 1);
	}
}
