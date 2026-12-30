package ice.catrealmadditions.chat;

import ice.catrealmadditions.CatRealmAdditionsClient;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;

/**
 * Provides custom bitmap-font icons (left-click mouse and terminal command prompt)
 * for chat hover tooltips and confirmation screens.
 */
public final class ChatLinkIcons {
	public static final Identifier FONT_ID = Identifier.fromNamespaceAndPath(CatRealmAdditionsClient.MOD_ID, "icons");
	public static final FontDescription ICON_FONT = new FontDescription.Resource(FONT_ID);
	public static final String LEFT_CLICK_GLYPH = "\uE001";
	public static final String COMMAND_GLYPH = "\uE002";
	public static final String RESEND_GLYPH = "\uE003";
	public static final String REPLY_GLYPH = "\uE004";
	public static final String MOUSE_LEFT_GLYPH = "\uE005";
	public static final String MOUSE_RIGHT_GLYPH = "\uE006";
	private static final TextColor RESEND_ICON_COLOR = TextColor.fromRgb(0x5B5B5B);
	private static final TextColor REPLY_ICON_COLOR = TextColor.fromRgb(0x1970B6);

	private ChatLinkIcons() {
	}

	public static MutableComponent leftClickIcon() {
		return Component.literal(LEFT_CLICK_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT).withColor(ChatFormatting.WHITE));
	}

	public static MutableComponent mouseLeftIcon() {
		return Component.literal(MOUSE_LEFT_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT).withColor(ChatFormatting.WHITE).withItalic(false));
	}

	public static MutableComponent mouseRightIcon() {
		return Component.literal(MOUSE_RIGHT_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT).withColor(ChatFormatting.WHITE).withItalic(false));
	}

	public static MutableComponent commandIcon() {
		return Component.literal(COMMAND_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT).withColor(ChatFormatting.WHITE));
	}

	public static MutableComponent resendIcon() {
		return Component.literal(RESEND_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT)
						.withColor(RESEND_ICON_COLOR)
						.withBold(false)
						.withItalic(false)
						.withUnderlined(false)
						.withStrikethrough(false));
	}

	public static MutableComponent replyIcon() {
		return Component.literal(REPLY_GLYPH)
				.withStyle(Style.EMPTY.withFont(ICON_FONT)
						.withColor(REPLY_ICON_COLOR)
						.withBold(false)
						.withItalic(false)
						.withUnderlined(false)
						.withStrikethrough(false));
	}

	public static MutableComponent actionHint(Component label) {
		return Component.empty()
				.append(leftClickIcon())
				.append(Component.literal(" ").withStyle(ChatFormatting.WHITE))
				.append(label);
	}

	public static MutableComponent commandPreview(String commandWithSlash) {
		return Component.empty()
				.append(commandIcon())
				.append(Component.literal(" " + commandWithSlash).withStyle(ChatFormatting.DARK_GRAY));
	}

	public static MutableComponent commandChip(String commandWithSlash) {
		return Component.empty()
				.append(commandIcon())
				.append(Component.literal(" " + commandWithSlash)
						.withStyle(Style.EMPTY.withColor(ChatFormatting.GRAY)
								.withBold(false)
								.withItalic(false)
								.withUnderlined(false)));
	}
}
