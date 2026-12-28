package ice.catrealmadditions.mixin.compat.xaero;

import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xaero.hud.category.FilterObjectCategory;
import xaero.hud.category.rule.resolver.ObjectCategoryRuleResolver;
import xaero.hud.minimap.radar.category.EntityRadarCategory;

/**
 * Excludes CatRealm display entities and non-representative interaction hitboxes from Xaero's
 * entity radar without modifying the user's Xaero category configuration.
 */
@Mixin(value = ObjectCategoryRuleResolver.class, remap = false)
public abstract class XaeroRadarCategoryResolverMixin {
	@Inject(method = "resolve", at = @At("HEAD"), cancellable = true, require = 0)
	private <E, P, C extends FilterObjectCategory<E, P, ?, C>> void catrealmadditions$filterCatRealmRadarEntities(
			C category,
			E object,
			P context,
			CallbackInfoReturnable<C> cir
	) {
		if (category instanceof EntityRadarCategory
				&& object instanceof Entity entity
				&& CatRealmRadarMobService.shouldHideOnRadar(entity)) {
			cir.setReturnValue(null);
		}
	}
}
