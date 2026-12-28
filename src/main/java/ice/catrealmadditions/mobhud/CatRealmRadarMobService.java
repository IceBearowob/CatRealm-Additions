package ice.catrealmadditions.mobhud;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.MobLook;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks nearby CatRealm custom mob {@link Interaction} hitboxes and recognized furniture
 * {@link Display.ItemDisplay} entities for Xaero's Minimap radar.
 */
public final class CatRealmRadarMobService {
	private static final int SCAN_INTERVAL_TICKS = 10;
	private static final int MAX_QUERIES_PER_SCAN = 6;
	private static final double SCAN_HORIZONTAL_RADIUS = 96.0;
	private static final double SCAN_VERTICAL_RADIUS = 48.0;
	private static final double FURNITURE_XZ_DIST_SQR = 0.16;
	private static final double FURNITURE_Y_TOLERANCE = 1.0;

	private static final long MOB_REFRESH_INTERVAL_MS = 10_000L;
	private static final long NEGATIVE_CACHE_TTL_MS = 60_000L;
	private static final long ENTRY_EXPIRE_MS = 60_000L;
	private static final int MAX_CACHE_ENTRIES = 1024;

	private static final MobLookCache CACHE = new MobLookCache(
			uuid -> CatrealmGateway.get().lookMob(uuid).whenComplete((result, error) -> {
				if (error == null && result != null && result.isPresent()) {
					dirty = true;
				}
			}),
			System::currentTimeMillis,
			NEGATIVE_CACHE_TTL_MS,
			ENTRY_EXPIRE_MS,
			MAX_CACHE_ENTRIES
	);

	private static boolean initialized;
	private static @Nullable ClientLevel lastLevel;
	private static int tickCounter;
	private static volatile boolean dirty;
	private static volatile Map<Integer, Component> radarMobsByEntityId = Map.of();
	private static volatile Map<Integer, Component> radarFurnitureByEntityId = Map.of();

	record ConfirmedCandidate(int entityId, UUID mobUuid, @Nullable Integer vehicleId, Component name) {
	}

	record FurnitureCandidate(int entityId, int blockX, int blockY, int blockZ, Component name) {
	}

	private record FurnitureDedupeKey(int blockX, int blockY, int blockZ, String name) {
	}

	private record Vec3Pos(double x, double y, double z) {
	}

	private CatRealmRadarMobService() {
	}

	public static void init() {
		if (initialized || !ModCompat.isXaeroMinimapLoaded()) {
			return;
		}
		initialized = true;
		ClientTickEvents.END_CLIENT_TICK.register(CatRealmRadarMobService::onEndClientTick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
	}

	public static void markDirty() {
		dirty = true;
	}

	public static void clear() {
		CACHE.clear();
		dirty = false;
		tickCounter = 0;
		radarMobsByEntityId = Map.of();
		radarFurnitureByEntityId = Map.of();
	}

	private static boolean isRadarActive() {
		return CatRealmServerTracker.isOnCatRealm() && CatRealmConfig.get().xaeroRadar.enabled;
	}

	/**
	 * Returns {@code true} if Xaero's radar should omit this entity on CatRealm.
	 * Hides mob model {@link Display.ItemDisplay} bones, {@link Display.TextDisplay}/{@link Display.BlockDisplay},
	 * and non-representative {@link Interaction} hitboxes while optionally allowing recognized furniture.
	 */
	public static boolean shouldHideOnRadar(@Nullable Entity entity) {
		if (entity == null || !isRadarActive()) {
			return false;
		}
		if (entity instanceof Display.ItemDisplay) {
			return !radarFurnitureByEntityId.containsKey(entity.getId());
		}
		if (entity instanceof Display) {
			return true;
		}
		if (entity instanceof Interaction) {
			return !radarMobsByEntityId.containsKey(entity.getId());
		}
		return false;
	}

	/**
	 * Returns {@code true} if this entity is a confirmed CatRealm custom mob representative on radar.
	 */
	public static boolean isConfirmedRadarMob(@Nullable Entity entity) {
		return entity != null
				&& isRadarActive()
				&& radarMobsByEntityId.containsKey(entity.getId());
	}

	/**
	 * Returns {@code true} if this entity has a CatRealm-resolved radar label (confirmed mob or furniture).
	 */
	public static boolean isNamedRadarEntity(@Nullable Entity entity) {
		if (entity == null || !isRadarActive()) {
			return false;
		}
		int id = entity.getId();
		return radarMobsByEntityId.containsKey(id) || radarFurnitureByEntityId.containsKey(id);
	}

	/**
	 * Returns the CatRealm display name for Xaero's radar label, or {@code null} to keep default.
	 */
	public static @Nullable Component getRadarDisplayName(@Nullable Entity entity) {
		if (entity == null || !isRadarActive()) {
			return null;
		}
		int id = entity.getId();
		Component mobName = radarMobsByEntityId.get(id);
		if (mobName != null) {
			return mobName;
		}
		Component furnitureName = radarFurnitureByEntityId.get(id);
		if (furnitureName != null) {
			return furnitureName;
		}
		Optional<MobLook> crosshairCached = CatRealmMobLookService.getCached(entity);
		return crosshairCached.map(mob -> MobLookCache.resolveName(mob, entity.getName())).orElse(null);
	}

	/**
	 * Selects one deterministic representative entity per mob (lowest entity ID per {@code mobUuid}
	 * and per non-null {@code vehicleId}) so multi-hitbox mobs appear once on the minimap.
	 */
	static Map<Integer, Component> selectRepresentatives(List<ConfirmedCandidate> candidates) {
		if (candidates.isEmpty()) {
			return Map.of();
		}
		List<ConfirmedCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(ConfirmedCandidate::entityId));

		Set<UUID> seenMobUuids = new HashSet<>(ordered.size());
		Set<Integer> seenVehicles = new HashSet<>();
		Map<Integer, Component> selected = new HashMap<>(ordered.size());

		for (ConfirmedCandidate candidate : ordered) {
			if (!seenMobUuids.add(candidate.mobUuid())) {
				continue;
			}
			Integer vehicleId = candidate.vehicleId();
			if (vehicleId != null && !seenVehicles.add(vehicleId)) {
				continue;
			}
			selected.put(candidate.entityId(), candidate.name());
		}
		return Map.copyOf(selected);
	}

	/**
	 * Deduplicates multi-part furniture {@link Display.ItemDisplay} entities that share the same
	 * block coordinates and resolved name.
	 */
	static Map<Integer, Component> selectFurnitureRepresentatives(List<FurnitureCandidate> candidates) {
		if (candidates.isEmpty()) {
			return Map.of();
		}
		List<FurnitureCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(FurnitureCandidate::entityId));

		Set<FurnitureDedupeKey> seen = new HashSet<>(ordered.size());
		Map<Integer, Component> selected = new HashMap<>(ordered.size());

		for (FurnitureCandidate candidate : ordered) {
			FurnitureDedupeKey key = new FurnitureDedupeKey(
					candidate.blockX(),
					candidate.blockY(),
					candidate.blockZ(),
					candidate.name().getString()
			);
			if (seen.add(key)) {
				selected.put(candidate.entityId(), candidate.name());
			}
		}
		return Map.copyOf(selected);
	}

	private static @Nullable Component resolveFurnitureName(Display.ItemDisplay display) {
		ItemStack stack = display.getItemStack();
		if (stack == null || stack.isEmpty()) {
			return null;
		}
		if (CatRealmDisplayItemResolver.hasExplicitName(stack)) {
			return stack.getHoverName();
		}
		return CatRealmDisplayItemResolver.resolveStack(stack).orElse(null);
	}

	private static void onEndClientTick(Minecraft client) {
		if (client.level != lastLevel) {
			lastLevel = client.level;
			clear();
		}
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		if (level == null || player == null || !isRadarActive()) {
			if (!radarMobsByEntityId.isEmpty()) {
				radarMobsByEntityId = Map.of();
			}
			if (!radarFurnitureByEntityId.isEmpty()) {
				radarFurnitureByEntityId = Map.of();
			}
			return;
		}

		tickCounter++;
		boolean fullScan = (tickCounter % SCAN_INTERVAL_TICKS) == 1;
		boolean needsRebuild = dirty;
		if (!fullScan && !needsRebuild) {
			return;
		}
		dirty = false;

		AABB scanBox = player.getBoundingBox().inflate(SCAN_HORIZONTAL_RADIUS, SCAN_VERTICAL_RADIUS, SCAN_HORIZONTAL_RADIUS);
		boolean gatewayReady = CatRealmGatewayBridge.isGatewayReady();
		boolean showFurniture = CatRealmConfig.get().xaeroRadar.showFurniture;

		List<Interaction> interactions = gatewayReady
				? level.getEntitiesOfClass(Interaction.class, scanBox, entity -> !entity.isRemoved() && !entity.isSpectator())
				: List.of();

		boolean needDisplays = showFurniture || (fullScan && !interactions.isEmpty() && !CACHE.isUnsupported());
		List<Display.ItemDisplay> itemDisplays = needDisplays
				? level.getEntitiesOfClass(Display.ItemDisplay.class, scanBox, entity -> !entity.isRemoved())
				: List.of();

		List<Vec3Pos> furniturePositions = List.of();
		List<FurnitureCandidate> furnitureCandidates = List.of();
		if (!itemDisplays.isEmpty()) {
			furniturePositions = new ArrayList<>();
			if (showFurniture) {
				furnitureCandidates = new ArrayList<>();
			}
			for (Display.ItemDisplay display : itemDisplays) {
				Component name = resolveFurnitureName(display);
				if (name == null) {
					continue;
				}
				furniturePositions.add(new Vec3Pos(display.getX(), display.getY(), display.getZ()));
				if (showFurniture) {
					furnitureCandidates.add(new FurnitureCandidate(
							display.getId(),
							Mth.floor(display.getX()),
							Mth.floor(display.getY()),
							Mth.floor(display.getZ()),
							name
					));
				}
			}
		}

		if (gatewayReady) {
			if (fullScan && !interactions.isEmpty() && !CACHE.isUnsupported()) {
				queryUnresolvedInteractions(player, interactions, furniturePositions);
			}
			rebuildRepresentatives(interactions);
		} else if (!radarMobsByEntityId.isEmpty()) {
			radarMobsByEntityId = Map.of();
		}

		if (showFurniture) {
			radarFurnitureByEntityId = selectFurnitureRepresentatives(furnitureCandidates);
		} else if (!radarFurnitureByEntityId.isEmpty()) {
			radarFurnitureByEntityId = Map.of();
		}
	}

	private static void queryUnresolvedInteractions(
			LocalPlayer player,
			List<Interaction> interactions,
			List<Vec3Pos> furniturePositions
	) {
		List<Interaction> toQuery = new ArrayList<>();
		for (Interaction interaction : interactions) {
			if (CACHE.needsQuery(interaction.getUUID())) {
				toQuery.add(interaction);
			}
		}
		if (toQuery.isEmpty()) {
			return;
		}

		toQuery.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(player)));

		int dispatched = 0;
		for (Interaction interaction : toQuery) {
			if (dispatched >= MAX_QUERIES_PER_SCAN) {
				break;
			}
			// Skip stationary furniture hitboxes before issuing Gateway RPCs without poisoning negative cache.
			if (!furniturePositions.isEmpty()
					&& CACHE.getCached(interaction.getUUID()).isEmpty()
					&& isNearFurniture(interaction, furniturePositions)) {
				continue;
			}
			CACHE.getOrRequest(interaction.getUUID(), MOB_REFRESH_INTERVAL_MS);
			dispatched++;
		}
	}

	private static boolean isNearFurniture(Interaction interaction, List<Vec3Pos> furniturePositions) {
		double ix = interaction.getX();
		double iy = interaction.getY();
		double iz = interaction.getZ();
		for (Vec3Pos pos : furniturePositions) {
			if (Math.abs(iy - pos.y()) > FURNITURE_Y_TOLERANCE) {
				continue;
			}
			double dx = ix - pos.x();
			double dz = iz - pos.z();
			if (dx * dx + dz * dz <= FURNITURE_XZ_DIST_SQR) {
				return true;
			}
		}
		return false;
	}

	private static void rebuildRepresentatives(List<Interaction> interactions) {
		if (interactions.isEmpty()) {
			if (!radarMobsByEntityId.isEmpty()) {
				radarMobsByEntityId = Map.of();
			}
			return;
		}
		List<ConfirmedCandidate> confirmed = new ArrayList<>();
		for (Interaction interaction : interactions) {
			Optional<MobLook> cached = CACHE.getCached(interaction.getUUID());
			if (cached.isEmpty()) {
				continue;
			}
			MobLook mob = cached.get();
			Entity vehicle = interaction.getVehicle();
			UUID canonicalUuid = mob.uuid() != null ? mob.uuid() : interaction.getUUID();
			Component resolvedName = MobLookCache.resolveName(mob, interaction.getName());
			confirmed.add(new ConfirmedCandidate(
					interaction.getId(),
					canonicalUuid,
					vehicle != null ? vehicle.getId() : null,
					resolvedName
			));
		}
		radarMobsByEntityId = selectRepresentatives(confirmed);
	}
}
