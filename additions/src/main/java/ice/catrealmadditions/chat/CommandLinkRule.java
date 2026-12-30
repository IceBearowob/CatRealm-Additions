package ice.catrealmadditions.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Matches CatRealm slash commands in chat text — only CatRealm server-formatted backtick
 * code-span components (dimmed ~75% RGB such as {@code #BFBFBF} / {@code #BF3F3F}) and
 * literal backtick-wrapped commands — renders them with a distinct {@code >_ /command}
 * chip style, and attaches a confirmation click event so every command opens a
 * confirmation screen before executing.
 */
public final class CommandLinkRule implements ChatLinkRule {
	private static final int COLOR_TOLERANCE = 4;

	/**
	 * CatRealm renders Markdown inline code spans (`...`) by dimming the chat color to 75%
	 * (channel * 3 / 4). These are the 75%-dimmed RGB values of vanilla and CatRealm chat colors.
	 */
	private static final int[] KNOWN_CODE_SPAN_COLORS = {
			0xBFBFBF, // from #FFFFFF (normal chat)
			0xBF3F3F, // from #FF5555 (OP / red chat)
			0xBF3636, // from #FF4848 (CatRealm admin red)
			0xBFBF3F, // from #FFFF55 (yellow)
			0x3FBF3F, // from #55FF55 (green)
			0x3FBFBF, // from #55FFFF (aqua)
			0xBF7F00, // from #FFAA00 (gold)
			0xBF3FBF, // from #FF55FF (light purple)
			0x7F7F7F, // from #AAAAAA (gray)
			0xAA9F9C  // from #E3D4D1 (voice chat)
	};

	public static boolean isCodeSpanColor(@Nullable TextColor nodeColor, @Nullable TextColor inheritedColor) {
		if (nodeColor == null) {
			return false;
		}
		int rgb = nodeColor.getValue();
		int baseRgb = inheritedColor != null ? inheritedColor.getValue() : 0xFFFFFF;
		if (rgb != baseRgb && isCloseRgb(rgb, dim75(baseRgb), COLOR_TOLERANCE)) {
			return true;
		}
		for (int known : KNOWN_CODE_SPAN_COLORS) {
			if (isCloseRgb(rgb, known, COLOR_TOLERANCE)) {
				return true;
			}
		}
		return false;
	}

	private static int dim75(int rgb) {
		int r = ((rgb >> 16) & 0xFF) * 3 / 4;
		int g = ((rgb >> 8) & 0xFF) * 3 / 4;
		int b = (rgb & 0xFF) * 3 / 4;
		return (r << 16) | (g << 8) | b;
	}

	private static boolean isCloseRgb(int a, int b, int tolerance) {
		int dr = Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF));
		int dg = Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF));
		int db = Math.abs((a & 0xFF) - (b & 0xFF));
		return dr <= tolerance && dg <= tolerance && db <= tolerance;
	}

	public static @Nullable ChatLinkMatch matchCodeSpanText(String text) {
		return matchCodeSpanText(text, false);
	}

	public static @Nullable ChatLinkMatch matchCodeSpanText(String text, boolean skipConfirm) {
		int start = 0;
		int end = text.length();
		while (start < end && Character.isWhitespace(text.charAt(start))) {
			start++;
		}
		while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
			end--;
		}
		if (start < end && text.charAt(start) == '/') {
			String candidate = text.substring(start, end);
			CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(candidate, true);
			if (eval != null) {
				return createMatch(start, end, eval, skipConfirm);
			}
		}
		return null;
	}

	@Override
	public List<ChatLinkMatch> findMatches(String text, ChatLinkContext context) {
		if (!context.config().commandLinks) {
			return List.of();
		}
		boolean skipConfirm = context.config().skipCommandConfirm;

		// 0. Server-formatted backtick code span (distinct dimmed color like #BFBFBF / #BF3F3F).
		// Only match if the trimmed code span starts with '/'; otherwise leave it alone (e.g. `123`).
		if (context.codeSpanNode()) {
			ChatLinkMatch match = matchCodeSpanText(text, skipConfirm);
			return match != null ? List.of(match) : List.of();
		}

		if (text.indexOf('`') < 0) {
			return List.of();
		}

		List<ChatLinkMatch> matches = new ArrayList<>();

		// Match only literal backtick-wrapped commands (e.g. `/mail pay Ice_CatBear`).
		scanBacktickCommands(text, matches, skipConfirm);

		return matches;
	}

	private static void scanBacktickCommands(String text, List<ChatLinkMatch> matches, boolean skipConfirm) {
		int len = text.length();
		int idx = 0;
		while (idx < len) {
			int open = text.indexOf('`', idx);
			if (open < 0 || open + 2 >= len) {
				break;
			}
			int close = text.indexOf('`', open + 1);
			if (close < 0) {
				break;
			}
			String inside = text.substring(open + 1, close).trim();
			CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(inside, true);
			if (eval != null) {
				matches.add(createMatch(open, close + 1, eval, skipConfirm));
			}
			idx = close + 1;
		}
	}

	private static ChatLinkMatch createMatch(
			int start,
			int end,
			CatRealmCommandPolicy.Evaluation eval,
			boolean skipConfirm
	) {
		ClickEvent clickEvent = ChatLinkService.createConfirmCommandClickEvent(eval.normalizedCommand());
		HoverEvent hoverEvent = buildHover(eval, skipConfirm);
		Component displayChip = ChatLinkIcons.commandChip(eval.normalizedCommand());
		return new ChatLinkMatch(
				start,
				end,
				ChatLinkMatch.PRIORITY_COMMAND,
				clickEvent,
				hoverEvent,
				eval.normalizedCommand(),
				displayChip
		);
	}

	private static HoverEvent buildHover(CatRealmCommandPolicy.Evaluation eval, boolean skipConfirm) {
		String actionKey = skipConfirm
				? "gui.catrealm-additions.chat_links.hover.command_action_direct"
				: "gui.catrealm-additions.chat_links.hover.command_action";
		MutableComponent tooltip = Component.empty()
				.append(ChatLinkIcons.actionHint(
						Component.translatable(actionKey)
								.withStyle(ChatFormatting.WHITE)))
				.append(Component.literal("\n"))
				.append(ChatLinkIcons.commandPreview(eval.normalizedCommand()));

		if (eval.isCaution()) {
			tooltip.append(Component.literal("\n"))
					.append(Component.translatable("gui.catrealm-additions.chat_links.confirm.warning_caution")
							.withStyle(ChatFormatting.YELLOW));
		}
		return new HoverEvent.ShowText(tooltip);
	}
}
