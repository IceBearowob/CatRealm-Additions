package ice.catrealmadditions.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Styled text traversal helper for Minecraft 26.4+ ({@code FormattedText#visitUnbounded}).
 */
final class ComponentVisitCompat {
	private ComponentVisitCompat() {
	}

	static void visitStyled(Component content, BiConsumer<Style, String> consumer) {
		content.visitUnbounded((style, text) -> {
			consumer.accept(style, text);
			return Optional.empty();
		}, Style.EMPTY);
	}
}
