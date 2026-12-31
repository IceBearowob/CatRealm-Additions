package ice.catrealmsync.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Bridge invoked by version-specific {@code EmojiChatScreenRenderMixin} to render the emoji overlay.
 */
public interface EmojiChatScreenRenderBridge {
	void catrealmsync$renderOverlay(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick);
}
