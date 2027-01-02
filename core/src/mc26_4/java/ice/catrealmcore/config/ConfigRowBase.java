package ice.catrealmcore.config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;

/**
 * Config list row base class for Minecraft 26.4+.
 */
public abstract class ConfigRowBase extends ContainerObjectSelectionList.Entry<CatRealmConfigUi.ConfigRow> {
	@Override
	public final void extractContent(GuiGraphicsExtractor guiGraphics, boolean hovered) {
		extractRowContent(guiGraphics, guiGraphics.mouseX(), guiGraphics.mouseY(), hovered, 0.0F);
	}

	protected abstract void extractRowContent(
			GuiGraphicsExtractor guiGraphics,
			int mouseX,
			int mouseY,
			boolean hovered,
			float partialTick
	);
}
