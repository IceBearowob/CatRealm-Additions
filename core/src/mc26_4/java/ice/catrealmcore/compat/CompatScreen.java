package ice.catrealmcore.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Cross-version Screen base bridging {@code extractRenderState} across Minecraft 26.1.2 - 26.4.1.
 */
public abstract class CompatScreen extends Screen {
	protected CompatScreen(Component title) {
		super(title);
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor guiGraphics) {
		extractScreen(guiGraphics, guiGraphics.mouseX(), guiGraphics.mouseY(), 0.0F);
	}

	protected abstract void extractScreen(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick);
}
