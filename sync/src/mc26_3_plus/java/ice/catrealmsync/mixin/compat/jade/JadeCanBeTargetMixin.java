package ice.catrealmsync.mixin.compat.jade;

import ice.catrealmsync.compat.jade.CatRealmJadeTargetFilter;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import snownee.jade.Jade;

/**
 * Allows Jade (26.3+) to target live confirmed CatRealm custom mobs (such as {@code minecraft:interaction}
 * entities) while hiding entity-skeleton display parts and dead/fallen custom mobs.
 */
@Mixin(value = Jade.class, remap = false)
public abstract class JadeCanBeTargetMixin {
	@Inject(method = "canBeTarget", at = @At("RETURN"), cancellable = true)
	private static void catrealmadditions$allowConfirmedCustomMob(
			Entity target,
			Entity viewEntity,
			CallbackInfoReturnable<Boolean> cir
	) {
		boolean filtered = CatRealmJadeTargetFilter.filterTarget(target, viewEntity, cir.getReturnValueZ());
		if (filtered != cir.getReturnValueZ()) {
			cir.setReturnValue(filtered);
		}
	}
}
