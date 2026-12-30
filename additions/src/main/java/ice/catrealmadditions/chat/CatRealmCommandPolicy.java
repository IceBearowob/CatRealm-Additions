package ice.catrealmadditions.chat;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Classifies and validates CatRealm chat commands.
 * Because every chat command link opens a confirmation screen before executing,
 * all known CatRealm player commands are supported; commands involving teleportation,
 * spending, or state mutation are tagged {@link SafetyLevel#CAUTION} so the
 * confirmation screen displays a prominent warning.
 */
public final class CatRealmCommandPolicy {
	private static final int MAX_COMMAND_LENGTH = 256;

	private static final Pattern COMMAND_ROOT_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9_:-]{0,63}");
	private static final Pattern PLAYER_NAME_PATTERN = Pattern.compile("\\.?[A-Za-z0-9_]{1,16}");
	private static final Pattern PAGE_PATTERN = Pattern.compile("[1-9][0-9]?");
	private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d{1,12}");
	private static final Pattern IDENTIFIER_ARG_PATTERN = Pattern.compile("[A-Za-z0-9_\\-]{1,64}");
	private static final Pattern LAND_POS_PATTERN = Pattern.compile("(?:normal|nether|end|overworld|the_nether|the_end),-?\\d{1,6},-?\\d{1,6}");
	private static final Pattern GROUP_OR_TILDE_PATTERN = Pattern.compile("~|[1-9][0-9]?");
	private static final Pattern NON_SPACE_ARG_PATTERN = Pattern.compile("[^\\p{Cntrl}\\s]{1,60}");
	private static final Pattern BOOL_OR_DEF_PATTERN = Pattern.compile("true|false|def");

	private static final Set<String> GUIDE_CATEGORIES = Set.of(
			"creature", "material", "recipe", "enchant", "accessory", "plush", "island"
	);
	private static final Set<String> SIGN_SHEETS = Set.of(
			"opening", "normal", "monthly", "king", "newbie"
	);
	private static final Set<String> MENU_MODES = Set.of(
			"pve", "pvp", "task", "limited", "festival"
	);
	private static final Set<String> MENU_LIVE_ARGS = Set.of("off", "look");

	private static final Set<String> KNOWN_PLAYER_ROOTS = Set.of(
			"adless", "advancements", "armageddon", "auction", "award", "beacon", "buff",
			"code", "coin", "companion", "config", "detached", "event", "fishing",
			"friend", "global", "go", "guide", "help", "img", "knowledge", "land",
			"linkdiscord", "live", "log", "mahjong", "mail", "menu", "mini", "mode",
			"msg", "parkour", "pass", "player", "pool", "pvp", "raffle", "rank",
			"room", "rule", "shield", "shop", "sign", "sort", "soul", "special",
			"task", "tell", "to", "trail", "w"
	);

	private static final Set<String> CAUTION_ROOTS = Set.of(
			"go", "msg", "tell", "w", "code", "linkdiscord", "sort", "soul"
	);

	private static final Set<String> CAUTION_SUBCOMMANDS = Set.of(
			"by", "go", "track", "untrack", "pay", "buy", "bid", "remove", "delete",
			"clear", "regenerate", "exchange", "kick", "transfer", "set", "add",
			"ask", "agree", "reject", "unbind", "bind", "create", "rename", "note",
			"icon", "detached", "group", "groups", "license", "do", "senddraft",
			"attach", "collect", "read", "invite", "join", "exit", "queue", "stop",
			"new", "msg", "off", "on", "extend", "loop"
	);

	private CatRealmCommandPolicy() {
	}

	public enum SafetyLevel {
		SAFE_GUI,
		CAUTION
	}

	public record Evaluation(String normalizedCommand, SafetyLevel safetyLevel) {
		public boolean isCaution() {
			return safetyLevel == SafetyLevel.CAUTION;
		}

		public String withoutLeadingSlash() {
			return normalizedCommand.startsWith("/") ? normalizedCommand.substring(1) : normalizedCommand;
		}
	}

	/**
	 * Evaluates a bare slash command extracted from normal chat text.
	 */
	public static @Nullable Evaluation evaluate(@Nullable String rawCommand) {
		return evaluate(rawCommand, false);
	}

	/**
	 * Evaluates a candidate slash command. When {@code backtickQuoted} is {@code true},
	 * the command boundary was explicitly delimited by backticks (e.g. {@code `/mail pay Ice_CatBear`}),
	 * so any known CatRealm player command with well-formed arguments is accepted.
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
		String[] tokens = body.split("\\s+");
		if (tokens.length == 0) {
			return null;
		}

		String rootToken = tokens[0];
		if (!COMMAND_ROOT_PATTERN.matcher(rootToken).matches()) {
			return null;
		}
		String root = stripPluginNamespace(rootToken).toLowerCase(Locale.ROOT);
		if (root.isEmpty()) {
			return null;
		}

		if (backtickQuoted) {
			SafetyLevel level = KNOWN_PLAYER_ROOTS.contains(root)
					? classifyStructured(root, tokens)
					: null;
			if (level == null) {
				level = classifyBacktickFallback(root, tokens);
			}
			// Preserve exact command arguments (e.g. "/mail msg TW_starshine 10" or multi-word messages).
			String normalizedBody = rootToken.contains(":")
					? root + body.substring(rootToken.length())
					: body;
			return new Evaluation("/" + normalizedBody, level);
		}

		if (!KNOWN_PLAYER_ROOTS.contains(root)) {
			return null;
		}

		SafetyLevel level = classifyStructured(root, tokens);
		if (level == null) {
			return null;
		}

		StringBuilder normalized = new StringBuilder("/");
		normalized.append(root);
		for (int i = 1; i < tokens.length; i++) {
			normalized.append(' ').append(tokens[i]);
		}
		return new Evaluation(normalized.toString(), level);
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

	private static SafetyLevel classifyBacktickFallback(String root, String[] tokens) {
		if (CAUTION_ROOTS.contains(root)) {
			return SafetyLevel.CAUTION;
		}
		for (int i = 1; i < tokens.length; i++) {
			if (CAUTION_SUBCOMMANDS.contains(tokens[i].toLowerCase(Locale.ROOT))) {
				return SafetyLevel.CAUTION;
			}
		}
		return tokens.length == 1 ? SafetyLevel.SAFE_GUI : SafetyLevel.CAUTION;
	}

	private static @Nullable SafetyLevel classifyStructured(String root, String[] tokens) {
		int n = tokens.length;
		String sub1 = n >= 2 ? tokens[1].toLowerCase(Locale.ROOT) : "";
		String sub2 = n >= 3 ? tokens[2].toLowerCase(Locale.ROOT) : "";

		return switch (root) {
			case "menu" -> {
				if (n == 1 || (n == 2 && sub1.equals("more"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("mode") && MENU_MODES.contains(sub2)) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("live") && MENU_LIVE_ARGS.contains(sub2)) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "player" -> {
				if (n == 2 && (sub1.equals("show") || sub1.equals("rank") || sub1.equals("last"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("show") || sub1.equals("rank") || sub1.equals("last"))
						&& isPlayerName(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				yield null;
			}
			case "to" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("set") || sub1.equals("clear"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("by") && isPlayerName(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "go" -> (n == 2 && isPlayerName(tokens[1])) ? SafetyLevel.CAUTION : null;
			case "friend" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("capacity"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("buy") || sub1.equals("agree") || sub1.equals("reject"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("page") && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("ask") || sub1.equals("agree") || sub1.equals("reject")
						|| sub1.equals("remove") || sub1.equals("track") || sub1.equals("untrack")
						|| sub1.equals("note")) && isPlayerName(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "shield" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("capacity"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && sub1.equals("buy")) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("page") && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("add") || sub1.equals("remove") || sub1.equals("note"))
						&& isPlayerName(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "mail" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("log") || sub1.equals("show"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("senddraft") || sub1.equals("collect")
						|| sub1.equals("read") || sub1.equals("delete") || sub1.equals("clear"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && (sub1.equals("page") || sub1.equals("log")) && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("show") && isId(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("new") || sub1.equals("msg") || sub1.equals("pay"))
						&& isPlayerName(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 4 && sub1.equals("pay") && isPlayerName(tokens[2]) && isNumber(tokens[3])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && (sub1.equals("collect") || sub1.equals("read") || sub1.equals("delete")
						|| sub1.equals("clear")) && isId(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 4 && sub1.equals("attach") && isId(tokens[2]) && isId(tokens[3])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "land" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("odds"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && sub1.equals("create")) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && (sub1.equals("page") || sub1.equals("odds")) && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("go") || sub1.equals("track") || sub1.equals("untrack")
						|| sub1.equals("remove") || sub1.equals("regenerate") || sub1.equals("note")
						|| sub1.equals("icon") || sub1.equals("bind") || sub1.equals("unbind")
						|| sub1.equals("detached") || sub1.equals("group"))
						&& isLandPos(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 4 && (sub1.equals("icon") || sub1.equals("group"))
						&& isLandPos(tokens[2]) && isId(tokens[3])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("groups") && (sub2.equals("buy") || sub2.equals("rename"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n >= 3 && (sub1.equals("config") || sub1.equals("license"))
						&& GROUP_OR_TILDE_PATTERN.matcher(tokens[2]).matches() && n <= 5) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "beacon" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("capacity"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("buy") || sub1.equals("add"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("page") && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("add") || sub1.equals("go") || sub1.equals("track")
						|| sub1.equals("untrack") || sub1.equals("remove") || sub1.equals("icon")
						|| sub1.equals("note") || sub1.equals("rename"))
						&& NON_SPACE_ARG_PATTERN.matcher(tokens[2]).matches()) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 4 && sub1.equals("icon") && NON_SPACE_ARG_PATTERN.matcher(tokens[2]).matches()
						&& isId(tokens[3])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "guide" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && GUIDE_CATEGORIES.contains(sub1)) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && GUIDE_CATEGORIES.contains(sub1) && isPage(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				yield null;
			}
			case "shop" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && isId(tokens[1]) && (sub2.equals("price") || sub2.equals("total"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if ((n == 3 || (n == 4 && isNumber(tokens[3]))) && isId(tokens[1]) && sub2.equals("buy")) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "auction" -> {
				if (n == 1 || (n == 2 && isId(tokens[1]))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 4 && isId(tokens[1]) && sub2.equals("bid") && isNumber(tokens[3])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "raffle" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("coin")
						&& (sub2.equals("prizes") || sub2.equals("total") || sub2.equals("guaranteed"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("diamond") && (sub2.equals("prizes") || sub2.equals("total"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 4 && sub1.equals("diamond") && sub2.equals("prizes") && isPage(tokens[3])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n >= 3 && n <= 4 && (sub1.equals("coin") || sub1.equals("diamond"))
						&& (sub2.equals("buy") || sub2.equals("exchange") || sub2.equals("loop") || sub2.equals("mode"))) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "room" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("total") || sub1.equals("capacity")
						|| sub1.equals("waiting") || sub1.equals("members"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("help") && isId(tokens[2])) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("exit") || sub1.equals("queue") || sub1.equals("stop"))) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && (sub1.equals("join") || sub1.equals("mode")) && isId(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && (sub1.equals("invite") || sub1.equals("transfer") || sub1.equals("kick"))
						&& isPlayerName(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				if (n >= 3 && n <= 5 && sub1.equals("config") && isId(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "config", "buff" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && isId(tokens[1]) && BOOL_OR_DEF_PATTERN.matcher(sub2).matches()) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "sign" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && (sub1.equals("sheet") || sub1.equals("count") || sub1.equals("total"))
						&& SIGN_SHEETS.contains(sub2)) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 3 && sub1.equals("do") && SIGN_SHEETS.contains(sub2)) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "pass" -> {
				if (n == 1 || (n == 2 && sub1.equals("effective"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && sub1.equals("buy")) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "rank" -> {
				if (n == 1 || (n == 2 && sub1.equals("point"))) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && sub1.equals("buy")) {
					yield SafetyLevel.CAUTION;
				}
				if (n == 3 && sub1.equals("buy") && isNumber(tokens[2])) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "adless" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("extend") || sub1.equals("clear"))) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "global" -> {
				if (n == 1) {
					yield SafetyLevel.SAFE_GUI;
				}
				if (n == 2 && (sub1.equals("on") || sub1.equals("off"))) {
					yield SafetyLevel.CAUTION;
				}
				yield null;
			}
			case "help" -> {
				if (n == 1 || (n == 2 && isId(tokens[1]))) {
					yield SafetyLevel.SAFE_GUI;
				}
				yield null;
			}
			case "msg", "tell", "w" -> (n == 2 && isPlayerName(tokens[1])) ? SafetyLevel.CAUTION : null;
			case "code" -> (n == 2 && isId(tokens[1])) ? SafetyLevel.CAUTION : null;
			case "linkdiscord", "sort", "soul" -> n == 1 ? SafetyLevel.CAUTION : null;
			default -> n == 1 ? SafetyLevel.SAFE_GUI : null;
		};
	}

	private static boolean isPlayerName(String token) {
		return PLAYER_NAME_PATTERN.matcher(token).matches();
	}

	private static boolean isPage(String token) {
		return PAGE_PATTERN.matcher(token).matches();
	}

	private static boolean isNumber(String token) {
		return NUMBER_PATTERN.matcher(token).matches();
	}

	private static boolean isId(String token) {
		return IDENTIFIER_ARG_PATTERN.matcher(token).matches();
	}

	private static boolean isLandPos(String token) {
		return LAND_POS_PATTERN.matcher(token.toLowerCase(Locale.ROOT)).matches();
	}
}
