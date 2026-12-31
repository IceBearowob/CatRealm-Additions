package ice.catrealmcore.config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;

/**
 * Config list row base class for Minecraft 26.1.2 - 26.3.
 */
public abstract class ConfigRowBase extends ContainerObjectSelectionList.Entry<CatRealmConfigUi.ConfigRow> {
	@Override
	public final void extractContent(
			GuiGraphicsExtractor guiGraphics,
			int mouseX,
			int mouseY,
			boolean hovered,
			float partialTick
	) {
		extractRowContent(guiGraphics, mouseX, mouseY, hovered, partialTick);
	}

	protected abstract void extractRowContent(
			GuiGraphicsExtractor guiGraphics,
			int mouseX,
			int mouseY,
			boolean hovered,
			float partialTick
	);
}
