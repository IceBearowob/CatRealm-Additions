package ice.catrealmadditions.chat;

import java.util.List;

/**
 * Produces candidate clickable spans for a single plain-text segment.
 */
@FunctionalInterface
public interface ChatLinkRule {
	List<ChatLinkMatch> findMatches(String text, ChatLinkContext context);
}
