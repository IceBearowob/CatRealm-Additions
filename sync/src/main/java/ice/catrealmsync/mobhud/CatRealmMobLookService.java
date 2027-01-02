package ice.catrealmsync.mobhud;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.MobLook;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * Coordinates client-side crosshair probing and cached {@code CatrealmGateway#lookMob} queries
 * for HUD integrations such as Jade.
 */
public final class CatRealmMobLookService {
	private static final double EXTRA_PROBE_REACH = 4.0;
	private static final double MIN_PROBE_REACH = 8.0;

	private static final MobLookCache CACHE = new MobLookCache(uuid -> CatrealmGateway.get().lookMob(uuid));

	private static boolean initialized;
	private static @Nullable ClientLevel lastLevel;
	private static volatile @Nullable Entity lastAimedEntity;

	private CatRealmMobLookService() {
	}

	public static void init() {
		if (initialized || !ModCompat.isModLoaded(ModCompat.JADE_MOD_ID)) {
			return;
		}
		initialized = true;
		ClientTickEvents.END_CLIENT_TICK.register(CatRealmMobLookService::onEndClientTick);
	}

	public static void clear() {
		CACHE.clear();
		lastAimedEntity = null;
	}

	public static boolean isActive() {
		return ModCompat.isModLoaded(ModCompat.JADE_MOD_ID)
				&& !ModCompat.shouldSkipMobHud()
				&& CatRealmSyncConfig.get().mobHud.enabled
				&& SyncGatewayBridge.isGatewayReady();
	}

	public static @Nullable Entity getLastAimedEntity() {
		Entity entity = lastAimedEntity;
		return (entity != null && !entity.isRemoved()) ? entity : null;
	}

	public static boolean isConfirmedCustomMob(@Nullable Entity entity) {
		return getCached(entity).isPresent();
	}

	public static Optional<MobLook> getCached(@Nullable Entity entity) {
		if (!isActive() || !isCandidateEntity(entity)) {
			return Optional.empty();
		}
		return CACHE.getCached(entity.getUUID());
	}

	public static Optional<MobLook> getOrRequest(@Nullable Entity entity) {
		if (!isActive() || !isCandidateEntity(entity)) {
			return Optional.empty();
		}
		return CACHE.getOrRequest(entity.getUUID(), CatRealmSyncConfig.get().mobHud.refreshIntervalMs);
	}

	public static MobLookCache.Snapshot getSnapshot() {
		return CACHE.getSnapshot();
	}

	public static boolean isCandidateEntity(@Nullable Entity entity) {
		if (entity == null || entity.isRemoved() || entity.isSpectator()) {
			return false;
		}
		if (entity instanceof Display.ItemDisplay itemDisplay
				&& CatRealmDisplayItemResolver.isVisualEffectStack(itemDisplay.getItemStack())) {
			return false;
		}
		return !(entity instanceof Player)
				&& !(entity instanceof ItemEntity)
				&& !(entity instanceof ExperienceOrb)
				&& !(entity instanceof Projectile)
				&& !(entity instanceof LightningBolt)
				&& !(entity instanceof AreaEffectCloud);
	}

	/**
	 * Finds the entity currently under the player's crosshair, including {@code minecraft:interaction}
	 * entities and extended reach targets not occluded by solid blocks.
	 */
	public static @Nullable Entity findAimedEntity(Minecraft client) {
		Entity cameraEntity = client.getCameraEntity();
		LocalPlayer player = client.player;
		ClientLevel level = client.level;
		if (cameraEntity == null || player == null || level == null) {
			return null;
		}

		if (client.hitResult instanceof EntityHitResult entityHit) {
			Entity target = entityHit.getEntity();
			if (isCandidateEntity(target)) {
				return target;
			}
		}

		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Vec3 eyePos = cameraEntity.getEyePosition(partialTick);
		Vec3 lookVec = cameraEntity.getViewVector(partialTick);
		double reach = Math.max(
				MIN_PROBE_REACH,
				Math.max(player.entityInteractionRange(), player.blockInteractionRange()) + EXTRA_PROBE_REACH
		);
		Vec3 traceEnd = eyePos.add(lookVec.scale(reach));

		return raycastCandidateEntity(level, cameraEntity, eyePos, traceEnd);
	}

	private static void onEndClientTick(Minecraft client) {
		if (client.level != lastLevel) {
			lastLevel = client.level;
			CACHE.clear();
			lastAimedEntity = null;
		}
		if (!isActive() || client.level == null) {
			lastAimedEntity = null;
			return;
		}
		Entity aimed = findAimedEntity(client);
		lastAimedEntity = aimed;
		if (aimed != null) {
			CACHE.getOrRequest(aimed.getUUID(), CatRealmSyncConfig.get().mobHud.refreshIntervalMs);
		}
	}

	private static @Nullable Entity raycastCandidateEntity(Level level, Entity viewEntity, Vec3 start, Vec3 end) {
		AABB searchBox = new AABB(start, end).inflate(1.0);
		double bestDistSqr = Double.MAX_VALUE;
		Entity bestEntity = null;
		Vec3 bestHit = start;

		for (Entity candidate : level.getEntities(viewEntity, searchBox, entity ->
				entity != viewEntity.getVehicle() && isCandidateEntity(entity))) {
			AABB box = candidate.getBoundingBox();
			if (box.getSize() < 0.3) {
				box = box.inflate(0.3);
			}
			if (box.contains(start)) {
				bestEntity = candidate;
				bestHit = start;
				break;
			}
			Optional<Vec3> clip = box.clip(start, end);
			if (clip.isPresent()) {
				double distSqr = start.distanceToSqr(clip.get());
				if (distSqr < bestDistSqr) {
					bestDistSqr = distSqr;
					bestEntity = candidate;
					bestHit = clip.get();
				}
			}
		}

		if (bestEntity == null) {
			return null;
		}

		ClipContext occlusion = new ClipContext(
				start,
				bestHit,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				CollisionContext.of(viewEntity)
		);
		BlockHitResult occluder = level.clip(occlusion);
		if (occluder.getType() == HitResult.Type.BLOCK
				&& occluder.getLocation().distanceToSqr(start) < start.distanceToSqr(bestHit)) {
			return null;
		}
		return bestEntity;
	}
}
