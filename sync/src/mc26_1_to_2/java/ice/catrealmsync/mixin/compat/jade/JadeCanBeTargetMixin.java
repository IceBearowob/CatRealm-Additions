package ice.catrealmsync.mixin.compat.jade;

import cat.realm.gateway.api.MobLook;
import ice.catrealmsync.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import ice.catrealmsync.mobhud.CatRealmRadarMobService;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import snownee.jade.overlay.RayTracing;

import java.util.Optional;

/**
 * Allows Jade (26.1.2 - 26.2) to target live confirmed CatRealm custom mobs (such as {@code minecraft:interaction}
 * entities) while hiding entity-skeleton display parts and dead/fallen custom mobs.
 */
@Mixin(value = RayTracing.class, remap = false)
public abstract class JadeCanBeTargetMixin {
	@Inject(method = "canBeTarget", at = @At("RETURN"), cancellable = true)
	private void catrealmadditions$allowConfirmedCustomMob(
			Entity target,
			Entity viewEntity,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (!CatRealmMobLookService.isActive()) {
			return;
		}
		if (target instanceof Display.ItemDisplay itemDisplay
				&& (CatRealmRadarMobService.isPartOfEntitySkeleton(itemDisplay)
				|| CatRealmDisplayItemResolver.isVisualEffectStack(itemDisplay.getItemStack()))) {
			cir.setReturnValue(false);
			return;
		}
		Optional<MobLook> cached = CatRealmMobLookService.getCached(target);
		if (cached.isPresent()
				&& (CatRealmRadarMobService.isDeadMobLook(cached.get())
				|| CatRealmRadarMobService.hasNearbyDeadSkeleton(target))) {
			cir.setReturnValue(false);
			return;
		}
		if (cir.getReturnValueZ()) {
			return;
		}
		if (target.isRemoved() || target.isSpectator() || target == viewEntity.getVehicle()) {
			return;
		}
		if (cached.isPresent()) {
			cir.setReturnValue(true);
		}
	}
}
