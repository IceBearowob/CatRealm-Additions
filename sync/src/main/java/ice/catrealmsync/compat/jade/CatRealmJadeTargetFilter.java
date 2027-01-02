package ice.catrealmsync.compat.jade;

import cat.realm.gateway.api.MobLook;
import ice.catrealmsync.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

/**
 * Shared Jade target filter across Minecraft versions so confirmed live CatRealm custom mobs
 * (such as {@code minecraft:interaction} hitboxes) are targetable while skeleton parts,
 * visual effects, and dead/fallen custom mobs are ignored.
 */
public final class CatRealmJadeTargetFilter {
	private CatRealmJadeTargetFilter() {
	}

	public static boolean filterTarget(Entity target, Entity viewEntity, boolean currentResult) {
		if (!CatRealmMobLookService.isActive()) {
			return currentResult;
		}
		if (target instanceof Display.ItemDisplay itemDisplay
				&& (CatRealmDisplayItemResolver.isPartOfEntitySkeleton(itemDisplay)
				|| CatRealmDisplayItemResolver.isVisualEffectStack(itemDisplay.getItemStack()))) {
			return false;
		}
		Optional<MobLook> cached = CatRealmMobLookService.getCached(target);
		if (cached.isPresent()
				&& (CatRealmDisplayItemResolver.isDeadMobLook(cached.get())
				|| CatRealmDisplayItemResolver.hasNearbyDeadSkeletonCached(target))) {
			return false;
		}
		if (currentResult) {
			return true;
		}
		if (target.isRemoved() || target.isSpectator() || target == viewEntity.getVehicle()) {
			return false;
		}
		return cached.isPresent();
	}
}
