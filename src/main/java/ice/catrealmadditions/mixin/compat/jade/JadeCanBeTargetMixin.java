package ice.catrealmadditions.mixin.compat.jade;

import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import snownee.jade.Jade;

/**
 * Allows Jade to target confirmed CatRealm custom mobs (such as {@code minecraft:interaction} entities)
 * without unhiding unrelated interaction entities in the user's Jade config.
 */
@Mixin(value = Jade.class, remap = false)
public abstract class JadeCanBeTargetMixin {
	@Inject(method = "canBeTarget", at = @At("RETURN"), cancellable = true)
	private static void catrealmadditions$allowConfirmedCustomMob(
			Entity target,
			Entity viewEntity,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (cir.getReturnValueZ()) {
			return;
		}
		if (target.isRemoved() || target.isSpectator() || target == viewEntity.getVehicle()) {
			return;
		}
		if (CatRealmMobLookService.isConfirmedCustomMob(target)) {
			cir.setReturnValue(true);
		}
	}
}
