package ice.catrealmadditions.chat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.PlainTextRenderable;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Style;
import org.joml.Matrix4fc;

/**
 * Player face text renderable for Minecraft 26.3.
 */
record PlayerFaceRenderable(
		String cacheKey,
		float x,
		float y,
		int color,
		int shadowColor,
		float shadowOffset,
		Style style
) implements PlainTextRenderable {
	@Override
	public void renderSprite(
			Matrix4fc pose,
			VertexConsumer consumer,
			int packedLight,
			float xOffset,
			float yOffset,
			float z,
			int vertexColor
	) {
		float x0 = xOffset + left();
		float x1 = xOffset + right();
		float y0 = yOffset + top();
		float y1 = yOffset + bottom();
		consumer.addVertex(pose, x0, y0, z).setUv(0.0F, 0.0F).setColor(vertexColor).setLight(packedLight);
		consumer.addVertex(pose, x0, y1, z).setUv(0.0F, 1.0F).setColor(vertexColor).setLight(packedLight);
		consumer.addVertex(pose, x1, y1, z).setUv(1.0F, 1.0F).setColor(vertexColor).setLight(packedLight);
		consumer.addVertex(pose, x1, y0, z).setUv(1.0F, 0.0F).setColor(vertexColor).setLight(packedLight);
	}

	@Override
	public RenderType renderType(Font.DisplayMode displayMode) {
		return PlayerFaceGlyph.RENDER_TYPES.select(displayMode);
	}

	@Override
	public RenderPipeline guiPipeline() {
		return PlayerFaceGlyph.RENDER_TYPES.guiPipeline();
	}

	@Override
	public GpuTextureView textureView() {
		return PlayerFaceCache.get().getTextureHandleOrPlaceholder(this.cacheKey).textureView();
	}
}
