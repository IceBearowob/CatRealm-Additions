package ice.catrealmcore.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Cross-version Screen base bridging {@code extractRenderState} across Minecraft 26.1.2 - 26.3.
 */
public abstract class CompatScreen extends Screen {
	protected CompatScreen(Component title) {
		super(title);
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
		extractScreen(guiGraphics, mouseX, mouseY, partialTick);
	}

	protected abstract void extractScreen(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick);
}
