package ice.catrealmadditions.chat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.jspecify.annotations.Nullable;

/**
 * Represents a clickable span inside a plain-text component segment.
 */
public record ChatLinkMatch(
		int start,
		int end,
		int priority,
		ClickEvent clickEvent,
		@Nullable HoverEvent hoverEvent,
		@Nullable String insertion,
		@Nullable Component displayOverride
) {
	public static final int PRIORITY_URL = 350;
	public static final int PRIORITY_COMMAND = 300;
	public static final int PRIORITY_PLAYER = 200;
	public static final int PRIORITY_MAIL = 100;

	public ChatLinkMatch(
			int start,
			int end,
			int priority,
			ClickEvent clickEvent,
			@Nullable HoverEvent hoverEvent,
			@Nullable String insertion
	) {
		this(start, end, priority, clickEvent, hoverEvent, insertion, null);
	}

	public boolean isValidFor(int textLength) {
		return start >= 0 && end > start && end <= textLength;
	}
}
