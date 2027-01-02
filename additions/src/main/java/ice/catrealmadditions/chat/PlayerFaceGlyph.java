package ice.catrealmadditions.chat;

import com.mojang.blaze3d.font.GlyphInfo;
import ice.catrealmadditions.CatRealmAdditionsClient;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.SingleSpriteSource;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders a cached CatRealm player face PNG as an inline 8x8 chat glyph matching vanilla
 * {@code PlayerGlyphProvider} metrics and drop shadow.
 */
public final class PlayerFaceGlyph {
	// 8px face width + 1px spacing for drop shadow so adjacent rank icons / letters do not collide.
	private static final GlyphInfo GLYPH_INFO = GlyphInfo.simple(9.0F);
	static final GlyphRenderTypes RENDER_TYPES = GlyphRenderTypes.createForColorTexture(
			Identifier.fromNamespaceAndPath(CatRealmAdditionsClient.MOD_ID, "player_face")
	);
	private static final int MAX_SOURCE_CACHE_ENTRIES = 512;
	private static final Map<String, GlyphSource> SOURCE_CACHE = new ConcurrentHashMap<>();

	private PlayerFaceGlyph() {
	}

	public static GlyphSource sourceForKey(String cacheKey) {
		GlyphSource existing = SOURCE_CACHE.get(cacheKey);
		if (existing != null) {
			return existing;
		}
		if (SOURCE_CACHE.size() >= MAX_SOURCE_CACHE_ENTRIES) {
			SOURCE_CACHE.clear();
		}
		return SOURCE_CACHE.computeIfAbsent(cacheKey, key -> new SingleSpriteSource(new FaceBakedGlyph(key)));
	}

	public static void clearCache() {
		SOURCE_CACHE.clear();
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
			return new PlayerFaceRenderable(this.cacheKey, x, y, faceColor, shadowColor, shadowOffset, style);
		}
	}
}
