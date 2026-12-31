package ice.catrealmsync.compat.jade;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import snownee.jade.api.ui.IDisplayHelper;

/**
 * Jade sprite blitting compatibility for Minecraft 26.4+.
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
		helper.blitSprite(graphics, GuiPipeline.TEXTURED, sprite, x, y, width, height);
	}
}
