package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.PlayerFaceCache;
import ice.catrealmadditions.chat.PlayerFaceGlyph;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.network.chat.FontDescription;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Resolves {@code catrealm-additions:player_face/<hash>} font descriptions to inline 8x8 player face glyphs.
 */
@Mixin(targets = "net.minecraft.client.gui.font.FontManager$CachedFontProvider")
public abstract class FontManagerCachedFontProviderMixin {
	@Inject(
			method = "getGlyphSource(Lnet/minecraft/network/chat/FontDescription;)Lnet/minecraft/client/gui/GlyphSource;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void catrealmadditions$resolvePlayerFaceGlyph(
			FontDescription fontDescription,
			CallbackInfoReturnable<GlyphSource> cir
	) {
		if (fontDescription instanceof FontDescription.Resource resource) {
			String cacheKey = PlayerFaceCache.extractCacheKey(resource.id());
			if (cacheKey != null) {
				cir.setReturnValue(PlayerFaceGlyph.sourceForKey(cacheKey));
			}
		}
	}
}
