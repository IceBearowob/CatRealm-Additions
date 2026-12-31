package ice.catrealmadditions.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Styled text traversal helper for Minecraft 26.1.2 through 26.3 ({@code FormattedText#visit}).
 */
final class ComponentVisitCompat {
	private ComponentVisitCompat() {
	}

	static void visitStyled(Component content, BiConsumer<Style, String> consumer) {
		content.visit((style, text) -> {
			consumer.accept(style, text);
			return Optional.empty();
		}, Style.EMPTY);
	}
}
