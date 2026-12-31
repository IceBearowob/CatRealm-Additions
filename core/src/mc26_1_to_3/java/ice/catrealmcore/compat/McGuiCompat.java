package ice.catrealmcore.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * GUI rendering compatibility for Minecraft 26.1.2 - 26.3.
 */
public final class McGuiCompat {
	private McGuiCompat() {
	}

	public static void blitTextured(
			GuiGraphicsExtractor guiGraphics,
			Identifier texture,
			int x,
			int y,
			float u,
			float v,
			int width,
			int height,
			int textureWidth,
			int textureHeight
	) {
		guiGraphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, textureWidth, textureHeight);
	}

	public static void blitTextured(
			GuiGraphicsExtractor guiGraphics,
			Identifier texture,
			int x,
			int y,
			float u,
			float v,
			int width,
			int height,
			int uWidth,
			int vHeight,
			int textureWidth,
			int textureHeight
	) {
		guiGraphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, uWidth, vHeight, textureWidth, textureHeight);
	}

	public static void blitTextured(
			GuiGraphicsExtractor guiGraphics,
			Identifier texture,
			int x,
			int y,
			float u,
			float v,
			int width,
			int height,
			int uWidth,
			int vHeight,
			int textureWidth,
			int textureHeight,
			int color
	) {
		guiGraphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, uWidth, vHeight, textureWidth, textureHeight, color);
	}

	public static void extractWidget(
			AbstractWidget widget,
			GuiGraphicsExtractor guiGraphics,
			int mouseX,
			int mouseY,
			float partialTick
	) {
		widget.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
	}

	public static void extractEditBox(
			EditBox editBox,
			GuiGraphicsExtractor guiGraphics,
			int mouseX,
			int mouseY,
			float partialTick
	) {
		editBox.extractWidgetRenderState(guiGraphics, mouseX, mouseY, partialTick);
	}

	public static SimpleSoundInstance uiSound(Holder<SoundEvent> sound) {
		return SimpleSoundInstance.forUI(sound, 1.0F);
	}
}
