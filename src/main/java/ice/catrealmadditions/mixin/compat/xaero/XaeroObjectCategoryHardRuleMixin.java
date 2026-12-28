package ice.catrealmadditions.mixin.compat.xaero;

import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xaero.hud.category.rule.ObjectCategoryHardRule;
import xaero.hud.minimap.radar.category.rule.EntityRadarCategoryHardRules;

/**
 * Treats confirmed CatRealm custom mob hitboxes as living, named entities in Xaero's radar
 * category rules so they render under Living even when the user hides the Other category.
 */
@Mixin(value = ObjectCategoryHardRule.class, remap = false)
public abstract class XaeroObjectCategoryHardRuleMixin {
	@Inject(method = "isFollowedBy", at = @At("RETURN"), cancellable = true, require = 0)
	private void catrealmadditions$matchConfirmedCatRealmMob(
			Object object,
			Object context,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (cir.getReturnValueZ()) {
			return;
		}
		if (object instanceof Entity entity) {
			if ((Object) this == EntityRadarCategoryHardRules.IS_LIVING
					&& CatRealmRadarMobService.isConfirmedRadarMob(entity)) {
				cir.setReturnValue(true);
			} else if ((Object) this == EntityRadarCategoryHardRules.HAS_CUSTOM_NAME
					&& CatRealmRadarMobService.isNamedRadarEntity(entity)) {
				cir.setReturnValue(true);
			}
		}
	}
}
