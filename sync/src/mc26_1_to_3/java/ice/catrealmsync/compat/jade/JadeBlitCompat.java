package ice.catrealmsync.compat.jade;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import snownee.jade.api.ui.IDisplayHelper;

/**
 * Jade sprite blitting compatibility for Minecraft 26.1.2 - 26.3.
 */
final class JadeBlitCompat {
	private JadeBlitCompat() {
	}

	static void blitSprite(
			IDisplayHelper helper,
			GuiGraphicsExtractor graphics,
			Identifier sprite,
			int x,
			int y,
			int width,
			int height
	) {
		helper.blitSprite(graphics, RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height);
	}
}
