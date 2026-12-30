package ice.catrealmadditions.chat;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ice.catrealmadditions.CatRealmAdditionsClient;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.PlainTextRenderable;
import net.minecraft.client.gui.font.SingleSpriteSource;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Matrix4fc;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders a cached CatRealm player face PNG as an inline 8x8 chat glyph matching vanilla
 * {@code PlayerGlyphProvider} metrics and drop shadow.
 */
public final class PlayerFaceGlyph {
	// 8px face width + 1px spacing for drop shadow so adjacent rank icons / letters do not collide.
	private static final GlyphInfo GLYPH_INFO = GlyphInfo.simple(9.0F);
	private static final GlyphRenderTypes RENDER_TYPES = GlyphRenderTypes.createForColorTexture(
			Identifier.fromNamespaceAndPath(CatRealmAdditionsClient.MOD_ID, "player_face")
	);
	private static final Map<String, GlyphSource> SOURCE_CACHE = new ConcurrentHashMap<>();

	private PlayerFaceGlyph() {
	}

	public static GlyphSource sourceForKey(String cacheKey) {
		return SOURCE_CACHE.computeIfAbsent(cacheKey, key -> new SingleSpriteSource(new FaceBakedGlyph(key)));
	}

	private record FaceBakedGlyph(String cacheKey) implements BakedGlyph {
		@Override
		public GlyphInfo info() {
			return GLYPH_INFO;
		}

		@Override
		public TextRenderable.Styled createGlyph(
				float x,
				float y,
				int color,
				int shadowColor,
				Style style,
				float boldOffset,
				float shadowOffset
		) {
			// Keep the face true-color even inside colored/gradient chat styles while preserving chat fade alpha.
			int faceColor = ARGB.color(ARGB.alpha(color), 0xFFFFFF);
			return new FaceRenderable(this.cacheKey, x, y, faceColor, shadowColor, shadowOffset, style);
		}
	}

	private record FaceRenderable(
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
			return RENDER_TYPES.select(displayMode);
		}

		@Override
		public GuiPipeline guiPipeline() {
			return RENDER_TYPES.guiPipeline();
		}

		@Override
		public GpuTextureView textureView() {
			return PlayerFaceCache.get().getTextureViewOrPlaceholder(this.cacheKey);
		}
	}
}
