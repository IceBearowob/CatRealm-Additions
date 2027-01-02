package ice.catrealmsync.mobhud;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.MobLook;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.server.CatRealmServerTracker;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks nearby CatRealm custom mob {@link Interaction} hitboxes and recognized furniture
 * {@link Display.ItemDisplay} entities for Xaero's Minimap radar.
 */
public final class CatRealmRadarMobService {
	private static final int SCAN_INTERVAL_TICKS = 10;
	private static final int MIN_DIRTY_REBUILD_INTERVAL_TICKS = 2;
	private static final int MAX_QUERIES_PER_SCAN = 6;
	private static final double SCAN_HORIZONTAL_RADIUS = 96.0;
	private static final double SCAN_VERTICAL_RADIUS = 48.0;
	private static final double FURNITURE_XZ_DIST_SQR = 0.16;
	private static final double FURNITURE_Y_TOLERANCE = 1.0;
	private static final double MAGIC_CIRCLE_DEDUPE_XZ_DIST_SQR = 4.0;
	private static final double MAGIC_CIRCLE_DEDUPE_Y_TOLERANCE = 8.0;
	private static final double MAGIC_SUMMON_DEDUPE_XZ_DIST_SQR = 2.25;
	private static final double MAGIC_SUMMON_DEDUPE_Y_TOLERANCE = 2.5;
	private static final double MAGIC_ENTITY_DEDUPE_XZ_DIST_SQR = 0.36;
	private static final double MAGIC_ENTITY_DEDUPE_Y_TOLERANCE = 1.0;
	private static final double DEAD_MOB_XZ_DIST_SQR = 0.64;
	private static final double DEAD_MOB_Y_TOLERANCE = 1.5;
	private static final Component MAGIC_CIRCLE_NAME =
			Component.translatable(CatRealmDisplayItemResolver.MAGIC_CIRCLE_TRANSLATION_KEY);
	private static final Component MAGIC_SUMMON_NAME =
			Component.translatable(CatRealmDisplayItemResolver.MAGIC_SUMMON_TRANSLATION_KEY);
	private static final Component MAGIC_ENTITY_NAME =
			Component.translatable(CatRealmDisplayItemResolver.MAGIC_ENTITY_TRANSLATION_KEY);

	private static final long MOB_REFRESH_INTERVAL_MS = 10_000L;
	private static final long NEGATIVE_CACHE_TTL_MS = 60_000L;
	private static final long ENTRY_EXPIRE_MS = 60_000L;
	private static final int MAX_CACHE_ENTRIES = 1024;

	private static final MobLookCache CACHE = new MobLookCache(
			uuid -> CatrealmGateway.get().lookMob(uuid),
			System::currentTimeMillis,
			NEGATIVE_CACHE_TTL_MS,
			ENTRY_EXPIRE_MS,
			MAX_CACHE_ENTRIES,
			CatRealmRadarMobService::markDirty
	);

	private static boolean initialized;
	private static @Nullable ClientLevel lastLevel;
	private static int tickCounter;
	private static int lastScanTick = -SCAN_INTERVAL_TICKS;
	private static volatile boolean radarActive;
	private static volatile boolean dirty;
	private static volatile Int2ObjectMap<Component> radarMobsByEntityId = Int2ObjectMaps.emptyMap();
	private static volatile Int2ObjectMap<Component> radarFurnitureByEntityId = Int2ObjectMaps.emptyMap();
	private static volatile IntSet radarHiddenDeadEntityIds = IntSets.emptySet();

	record ConfirmedCandidate(int entityId, UUID mobUuid, @Nullable Integer vehicleId, Component name) {
	}

	record FurnitureCandidate(int entityId, int blockX, int blockY, int blockZ, Component name) {
	}

	record MagicCircleCandidate(int entityId, double x, double y, double z, int priority, Component name) {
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

	public static void refreshActiveState() {
		radarActive = computeRadarActive();
	}

	public static void markDirty() {
		radarActive = computeRadarActive();
		dirty = true;
	}

	public static void clear() {
		CACHE.clear();
		radarActive = false;
		dirty = false;
		tickCounter = 0;
		lastScanTick = -SCAN_INTERVAL_TICKS;
		radarMobsByEntityId = Int2ObjectMaps.emptyMap();
		radarFurnitureByEntityId = Int2ObjectMaps.emptyMap();
		radarHiddenDeadEntityIds = IntSets.emptySet();
	}

	public static int getTrackedMobCount() {
		return radarMobsByEntityId.size();
	}

	public static int getTrackedPropCount() {
		return radarFurnitureByEntityId.size();
	}

	private static boolean computeRadarActive() {
		return ModCompat.isXaeroMinimapLoaded()
				&& (CatRealmServerTracker.isOnCatRealm() || SyncGatewayBridge.isGatewayReady())
				&& CatRealmSyncConfig.get().xaeroRadar.enabled;
	}

	/**
	 * Returns {@code true} if Xaero's radar should omit this entity on CatRealm.
	 * Hides mob model {@link Display.ItemDisplay} bones, {@link Display.TextDisplay}/{@link Display.BlockDisplay},
	 * and non-representative {@link Interaction} hitboxes while optionally allowing recognized furniture.
	 */
	public static boolean shouldHideOnRadar(@Nullable Entity entity) {
		if (entity == null || !radarActive) {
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
		if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
			return living.isDeadOrDying() || radarHiddenDeadEntityIds.contains(entity.getId());
		}
		return false;
	}

	/**
	 * Returns {@code true} if this entity is a confirmed CatRealm custom mob representative on radar.
	 */
	public static boolean isConfirmedRadarMob(@Nullable Entity entity) {
		return entity != null
				&& radarActive
				&& radarMobsByEntityId.containsKey(entity.getId());
	}

	/**
	 * Returns {@code true} if this entity has a CatRealm-resolved radar label (confirmed mob or furniture).
	 */
	public static boolean isNamedRadarEntity(@Nullable Entity entity) {
		if (entity == null || !radarActive) {
			return false;
		}
		int id = entity.getId();
		return radarMobsByEntityId.containsKey(id) || radarFurnitureByEntityId.containsKey(id);
	}

	/**
	 * Returns the CatRealm display name for Xaero's radar label, or {@code null} to keep default.
	 * Strictly lock-free O(1) lookup for render-thread callers.
	 */
	public static @Nullable Component getRadarDisplayName(@Nullable Entity entity) {
		if (entity == null || !radarActive) {
			return null;
		}
		int id = entity.getId();
		Component mobName = radarMobsByEntityId.get(id);
		if (mobName != null) {
			return mobName;
		}
		return radarFurnitureByEntityId.get(id);
	}

	/**
	 * Selects one deterministic representative entity per mob (lowest entity ID per {@code mobUuid}
	 * and per non-null {@code vehicleId}) so multi-hitbox mobs appear once on the minimap.
	 */
	static Int2ObjectMap<Component> selectRepresentatives(List<ConfirmedCandidate> candidates) {
		if (candidates.isEmpty()) {
			return Int2ObjectMaps.emptyMap();
		}
		List<ConfirmedCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(ConfirmedCandidate::entityId));

		Set<UUID> seenMobUuids = new HashSet<>(ordered.size());
		IntSet seenVehicles = new IntOpenHashSet();
		Int2ObjectOpenHashMap<Component> selected = new Int2ObjectOpenHashMap<>(ordered.size());

		for (ConfirmedCandidate candidate : ordered) {
			if (!seenMobUuids.add(candidate.mobUuid())) {
				continue;
			}
			Integer vehicleId = candidate.vehicleId();
			if (vehicleId != null && !seenVehicles.add(vehicleId.intValue())) {
				continue;
			}
			selected.put(candidate.entityId(), candidate.name());
		}
		return Int2ObjectMaps.unmodifiable(selected);
	}

	/**
	 * Deduplicates multi-part furniture {@link Display.ItemDisplay} entities that share the same
	 * block coordinates and resolved name.
	 */
	static Int2ObjectMap<Component> selectFurnitureRepresentatives(List<FurnitureCandidate> candidates) {
		if (candidates.isEmpty()) {
			return Int2ObjectMaps.emptyMap();
		}
		List<FurnitureCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(FurnitureCandidate::entityId));

		Set<FurnitureDedupeKey> seen = new HashSet<>(ordered.size());
		Int2ObjectOpenHashMap<Component> selected = new Int2ObjectOpenHashMap<>(ordered.size());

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
		return Int2ObjectMaps.unmodifiable(selected);
	}

	/**
	 * Collapses stacked/co-located magic circle center {@link Display.ItemDisplay} layers
	 * (such as {@code sigil_*}, {@code disc_*}, {@code ring_*}) into one deterministic center marker.
	 */
	static Int2ObjectMap<Component> selectMagicCircleRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_CIRCLE_DEDUPE_XZ_DIST_SQR, MAGIC_CIRCLE_DEDUPE_Y_TOLERANCE);
	}

	/**
	 * Collapses multi-part magic summon models (e.g. body + hands under {@code spell_fx/a/*})
	 * into one deterministic body-anchored marker.
	 */
	static Int2ObjectMap<Component> selectMagicSummonRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_SUMMON_DEDUPE_XZ_DIST_SQR, MAGIC_SUMMON_DEDUPE_Y_TOLERANCE);
	}

	/**
	 * Deduplicates stacked layers of the same floating magic entity while keeping separate orbs visible.
	 */
	static Int2ObjectMap<Component> selectMagicEntityRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_ENTITY_DEDUPE_XZ_DIST_SQR, MAGIC_ENTITY_DEDUPE_Y_TOLERANCE);
	}

	private static Int2ObjectMap<Component> selectClusteredRepresentatives(
			List<MagicCircleCandidate> candidates,
			double maxXzDistSqr,
			double maxYDelta
	) {
		if (candidates.isEmpty()) {
			return Int2ObjectMaps.emptyMap();
		}
		List<MagicCircleCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(MagicCircleCandidate::priority)
				.thenComparingInt(MagicCircleCandidate::entityId));

		List<Vec3Pos> chosenCenters = new ArrayList<>();
		Int2ObjectOpenHashMap<Component> selected = new Int2ObjectOpenHashMap<>();
		for (MagicCircleCandidate candidate : ordered) {
			boolean merged = false;
			for (Vec3Pos center : chosenCenters) {
				if (Math.abs(candidate.y() - center.y()) > maxYDelta) {
					continue;
				}
				double dx = candidate.x() - center.x();
				double dz = candidate.z() - center.z();
				if (dx * dx + dz * dz <= maxXzDistSqr) {
					merged = true;
					break;
				}
			}
			if (!merged) {
				chosenCenters.add(new Vec3Pos(candidate.x(), candidate.y(), candidate.z()));
				selected.put(candidate.entityId(), candidate.name());
			}
		}
		return Int2ObjectMaps.unmodifiable(selected);
	}

	static boolean isEntitySkeletonStack(@Nullable ItemStack stack) {
		return CatRealmDisplayItemResolver.isEntitySkeletonStack(stack);
	}

	static boolean isDeadSkeletonStack(@Nullable ItemStack stack) {
		return CatRealmDisplayItemResolver.isDeadSkeletonStack(stack);
	}

	static boolean isDeathStateToken(@Nullable String token) {
		return CatRealmDisplayItemResolver.isDeathStateToken(token);
	}

	public static boolean isDeadMobLook(MobLook mob) {
		return CatRealmDisplayItemResolver.isDeadMobLook(mob);
	}

	static @Nullable Component resolveRadarMobName(MobLook mob, @Nullable Component entityCustomName) {
		Component mobName = mob.name();
		if (mobName != null && !mobName.getString().isBlank()) {
			return mobName;
		}
		if (entityCustomName != null && !entityCustomName.getString().isBlank()) {
			return entityCustomName;
		}
		return null;
	}

	public static boolean isPartOfEntitySkeleton(Display.ItemDisplay display) {
		return CatRealmDisplayItemResolver.isPartOfEntitySkeleton(display);
	}

	public static boolean hasNearbyDeadSkeleton(@Nullable Entity entity) {
		return CatRealmDisplayItemResolver.hasNearbyDeadSkeleton(entity);
	}

	private static @Nullable Component resolveFurnitureName(Display.ItemDisplay display) {
		if (CatRealmDisplayItemResolver.isPartOfEntitySkeleton(display)) {
			return null;
		}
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
		boolean active = level != null && player != null && computeRadarActive();
		radarActive = active;
		if (!active) {
			if (!radarMobsByEntityId.isEmpty()) {
				radarMobsByEntityId = Int2ObjectMaps.emptyMap();
			}
			if (!radarFurnitureByEntityId.isEmpty()) {
				radarFurnitureByEntityId = Int2ObjectMaps.emptyMap();
			}
			if (!radarHiddenDeadEntityIds.isEmpty()) {
				radarHiddenDeadEntityIds = IntSets.emptySet();
			}
			return;
		}

		tickCounter++;
		boolean fullScan = (tickCounter % SCAN_INTERVAL_TICKS) == 1;
		boolean needsRebuild = dirty && (tickCounter - lastScanTick) >= MIN_DIRTY_REBUILD_INTERVAL_TICKS;
		if (!fullScan && !needsRebuild) {
			return;
		}
		dirty = false;
		lastScanTick = tickCounter;

		AABB scanBox = player.getBoundingBox().inflate(SCAN_HORIZONTAL_RADIUS, SCAN_VERTICAL_RADIUS, SCAN_HORIZONTAL_RADIUS);
		boolean gatewayReady = SyncGatewayBridge.isGatewayReady();
		CatRealmSyncConfig.XaeroRadarConfig radarConfig = CatRealmSyncConfig.get().xaeroRadar;
		boolean showFurniture = radarConfig.showFurniture;
		boolean showManaBalls = radarConfig.showManaBalls;
		boolean showMagicCircles = radarConfig.showMagicCircles;
		boolean showMagicEntities = radarConfig.showMagicEntities;
		boolean showMagicSummons = radarConfig.showMagicSummons;
		boolean showAnyDisplayProp = showFurniture || showManaBalls || showMagicCircles || showMagicEntities || showMagicSummons;

		List<Interaction> interactions = gatewayReady ? new ArrayList<>() : List.of();
		List<Display.ItemDisplay> itemDisplays = new ArrayList<>();
		List<LivingEntity> nearbyLiving = new ArrayList<>();

		for (Entity entity : level.entitiesForRendering()) {
			if (entity.isRemoved() || !scanBox.intersects(entity.getBoundingBox())) {
				continue;
			}
			if (entity instanceof Display.ItemDisplay display) {
				itemDisplays.add(display);
			} else if (gatewayReady && entity instanceof Interaction interaction) {
				if (!interaction.isSpectator()) {
					interactions.add(interaction);
				}
			} else if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
				nearbyLiving.add(living);
			}
		}

		List<Vec3Pos> furniturePositions = List.of();
		List<FurnitureCandidate> displayPropCandidates = List.of();
		List<MagicCircleCandidate> magicCircleCandidates = List.of();
		List<MagicCircleCandidate> magicSummonCandidates = List.of();
		List<MagicCircleCandidate> magicEntityCandidates = List.of();
		List<Vec3Pos> deadSkeletonPositions = List.of();
		IntSet deadSkeletonIds = IntSets.emptySet();
		Int2ObjectMap<Component> skeletonNameByEntityId = Int2ObjectMaps.emptyMap();
		List<CatRealmDisplayItemResolver.SkeletonAnchor> skeletonAnchors = List.of();
		if (!itemDisplays.isEmpty()) {
			furniturePositions = new ArrayList<>();
			deadSkeletonPositions = new ArrayList<>();
			IntOpenHashSet deadIds = new IntOpenHashSet();
			deadSkeletonIds = deadIds;
			Int2ObjectOpenHashMap<Component> skeletonNames = new Int2ObjectOpenHashMap<>();
			skeletonNameByEntityId = skeletonNames;
			skeletonAnchors = new ArrayList<>();
			if (showFurniture || showManaBalls) {
				displayPropCandidates = new ArrayList<>();
			}
			if (showMagicCircles) {
				magicCircleCandidates = new ArrayList<>();
			}
			if (showMagicSummons) {
				magicSummonCandidates = new ArrayList<>();
			}
			if (showMagicEntities) {
				magicEntityCandidates = new ArrayList<>();
			}
			for (Display.ItemDisplay display : itemDisplays) {
				ItemStack stack = display.getItemStack();
				if (CatRealmDisplayItemResolver.isDeadSkeletonStack(stack)) {
					deadIds.add(display.getId());
					deadSkeletonPositions.add(new Vec3Pos(display.getX(), display.getY(), display.getZ()));
					continue;
				}
				Optional<CatRealmDisplayItemResolver.EntitySkeletonInfo> skeletonInfo =
						CatRealmDisplayItemResolver.resolveEntitySkeletonStack(stack);
				if (skeletonInfo.isPresent()) {
					CatRealmDisplayItemResolver.EntitySkeletonInfo info = skeletonInfo.get();
					skeletonNames.put(display.getId(), info.name());
					skeletonAnchors.add(new CatRealmDisplayItemResolver.SkeletonAnchor(
							display.getId(),
							display.getX(),
							display.getY(),
							display.getZ(),
							info.avatar(),
							info.name()
					));
					continue;
				}
				if (CatRealmDisplayItemResolver.isVisualEffectStack(stack)) {
					if (showMagicCircles) {
						int priority = CatRealmDisplayItemResolver.magicCircleCenterPriority(stack);
						if (priority >= 0) {
							magicCircleCandidates.add(new MagicCircleCandidate(
									display.getId(),
									display.getX(),
									display.getY(),
									display.getZ(),
									priority,
									MAGIC_CIRCLE_NAME
							));
							continue;
						}
					}
					if (showMagicSummons || showMagicEntities) {
						CatRealmDisplayItemResolver.SpellEffectCategory spellCategory =
								CatRealmDisplayItemResolver.classifySpellEffectStack(stack);
						if (spellCategory == CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON && showMagicSummons) {
							magicSummonCandidates.add(new MagicCircleCandidate(
									display.getId(),
									display.getX(),
									display.getY(),
									display.getZ(),
									CatRealmDisplayItemResolver.spellEffectPartPriority(stack),
									MAGIC_SUMMON_NAME
							));
						} else if (spellCategory == CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY && showMagicEntities) {
							magicEntityCandidates.add(new MagicCircleCandidate(
									display.getId(),
									display.getX(),
									display.getY(),
									display.getZ(),
									0,
									MAGIC_ENTITY_NAME
							));
						}
					}
					continue;
				}
				Component name = resolveFurnitureName(display);
				if (name == null) {
					continue;
				}
				boolean isManaBall = CatRealmDisplayItemResolver.isManaBallStack(stack);
				if (!isManaBall) {
					furniturePositions.add(new Vec3Pos(display.getX(), display.getY(), display.getZ()));
				}
				if (isManaBall ? showManaBalls : showFurniture) {
					displayPropCandidates.add(new FurnitureCandidate(
							display.getId(),
							Mth.floor(display.getX()),
							Mth.floor(display.getY()),
							Mth.floor(display.getZ()),
							name
					));
				}
			}
		}

		if (deadSkeletonPositions.isEmpty()) {
			if (!radarHiddenDeadEntityIds.isEmpty()) {
				radarHiddenDeadEntityIds = IntSets.emptySet();
			}
		} else {
			rebuildHiddenDeadEntities(nearbyLiving, deadSkeletonIds, deadSkeletonPositions);
		}

		if (gatewayReady) {
			if (fullScan && !interactions.isEmpty() && !CACHE.isUnsupported()) {
				queryUnresolvedInteractions(player, interactions, furniturePositions, deadSkeletonIds, deadSkeletonPositions);
			}
			rebuildRepresentatives(
					nearbyLiving,
					interactions,
					deadSkeletonIds,
					deadSkeletonPositions,
					skeletonNameByEntityId,
					skeletonAnchors
			);
		} else if (!radarMobsByEntityId.isEmpty()) {
			radarMobsByEntityId = Int2ObjectMaps.emptyMap();
		}

		if (showAnyDisplayProp) {
			Int2ObjectMap<Component> props = selectFurnitureRepresentatives(displayPropCandidates);
			Int2ObjectMap<Component> circles = selectMagicCircleRepresentatives(magicCircleCandidates);
			Int2ObjectMap<Component> summons = selectMagicSummonRepresentatives(magicSummonCandidates);
			Int2ObjectMap<Component> magicEntities = selectMagicEntityRepresentatives(magicEntityCandidates);
			int total = props.size() + circles.size() + summons.size() + magicEntities.size();
			if (total == 0) {
				radarFurnitureByEntityId = Int2ObjectMaps.emptyMap();
			} else {
				Int2ObjectOpenHashMap<Component> merged = new Int2ObjectOpenHashMap<>(total);
				merged.putAll(props);
				merged.putAll(circles);
				merged.putAll(summons);
				merged.putAll(magicEntities);
				radarFurnitureByEntityId = Int2ObjectMaps.unmodifiable(merged);
			}
		} else if (!radarFurnitureByEntityId.isEmpty()) {
			radarFurnitureByEntityId = Int2ObjectMaps.emptyMap();
		}
	}

	private static void rebuildHiddenDeadEntities(
			List<LivingEntity> livingEntities,
			IntSet deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions
	) {
		if (livingEntities.isEmpty()) {
			radarHiddenDeadEntityIds = IntSets.emptySet();
			return;
		}
		IntOpenHashSet hidden = null;
		for (LivingEntity living : livingEntities) {
			if (living.isDeadOrDying()
					|| hasPassengerInSet(living, deadSkeletonIds)
					|| (living.isInvisible() && isNearAny(living, deadSkeletonPositions, DEAD_MOB_XZ_DIST_SQR, DEAD_MOB_Y_TOLERANCE))) {
				if (hidden == null) {
					hidden = new IntOpenHashSet();
				}
				hidden.add(living.getId());
			}
		}
		radarHiddenDeadEntityIds = hidden == null ? IntSets.emptySet() : IntSets.unmodifiable(hidden);
	}

	private static void queryUnresolvedInteractions(
			LocalPlayer player,
			List<Interaction> interactions,
			List<Vec3Pos> furniturePositions,
			IntSet deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions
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
			if (isAssociatedWithDeadSkeleton(interaction, deadSkeletonIds, deadSkeletonPositions)) {
				continue;
			}
			// Skip stationary furniture hitboxes before issuing Gateway RPCs without poisoning negative cache.
			if (!furniturePositions.isEmpty()
					&& CACHE.getCached(interaction.getUUID()).isEmpty()
					&& isNearAny(interaction, furniturePositions, FURNITURE_XZ_DIST_SQR, FURNITURE_Y_TOLERANCE)) {
				continue;
			}
			CACHE.getOrRequest(interaction.getUUID(), MOB_REFRESH_INTERVAL_MS);
			dispatched++;
		}
	}

	private static boolean isAssociatedWithDeadSkeleton(
			Entity entity,
			IntSet deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions
	) {
		if (deadSkeletonIds.isEmpty() && deadSkeletonPositions.isEmpty()) {
			return false;
		}
		Entity vehicle = entity.getVehicle();
		if (vehicle != null && deadSkeletonIds.contains(vehicle.getId())) {
			return true;
		}
		if (hasPassengerInSet(entity, deadSkeletonIds)) {
			return true;
		}
		return isNearAny(entity, deadSkeletonPositions, DEAD_MOB_XZ_DIST_SQR, DEAD_MOB_Y_TOLERANCE);
	}

	private static boolean hasPassengerInSet(Entity entity, IntSet entityIds) {
		if (entityIds.isEmpty()) {
			return false;
		}
		for (Entity passenger : entity.getPassengers()) {
			if (entityIds.contains(passenger.getId())) {
				return true;
			}
		}
		return false;
	}

	private static boolean isNearAny(Entity entity, List<Vec3Pos> positions, double maxXzDistSqr, double maxYDelta) {
		double ex = entity.getX();
		double ey = entity.getY();
		double ez = entity.getZ();
		for (Vec3Pos pos : positions) {
			if (Math.abs(ey - pos.y()) > maxYDelta) {
				continue;
			}
			double dx = ex - pos.x();
			double dz = ez - pos.z();
			if (dx * dx + dz * dz <= maxXzDistSqr) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable Component resolveSkeletonNameForEntity(
			Entity entity,
			Int2ObjectMap<Component> skeletonNameByEntityId,
			List<CatRealmDisplayItemResolver.SkeletonAnchor> skeletonAnchors
	) {
		if (skeletonNameByEntityId.isEmpty() && skeletonAnchors.isEmpty()) {
			return null;
		}
		Entity vehicle = entity.getVehicle();
		if (vehicle != null) {
			Component direct = skeletonNameByEntityId.get(vehicle.getId());
			if (direct != null) {
				return direct;
			}
		}
		for (Entity passenger : entity.getPassengers()) {
			Component direct = skeletonNameByEntityId.get(passenger.getId());
			if (direct != null) {
				return direct;
			}
		}
		AABB box = entity.getBoundingBox();
		return CatRealmDisplayItemResolver.selectClosestSkeletonName(
				entity.getX(),
				entity.getY(),
				entity.getZ(),
				box.minX,
				box.minY,
				box.minZ,
				box.maxX,
				box.maxY,
				box.maxZ,
				skeletonAnchors
		);
	}

	private static void rebuildRepresentatives(
			List<LivingEntity> nearbyLiving,
			List<Interaction> interactions,
			IntSet deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions,
			Int2ObjectMap<Component> skeletonNameByEntityId,
			List<CatRealmDisplayItemResolver.SkeletonAnchor> skeletonAnchors
	) {
		boolean mobLookActive = CatRealmMobLookService.isActive();
		List<ConfirmedCandidate> confirmed = new ArrayList<>();
		List<Vec3Pos> confirmedInteractionPositions = new ArrayList<>();
		for (Interaction interaction : interactions) {
			if (isAssociatedWithDeadSkeleton(interaction, deadSkeletonIds, deadSkeletonPositions)) {
				continue;
			}
			Optional<MobLook> cached = CACHE.getCached(interaction.getUUID());
			if (cached.isEmpty() && mobLookActive) {
				cached = CatRealmMobLookService.getCached(interaction);
			}
			if (cached.isEmpty()) {
				continue;
			}
			MobLook mob = cached.get();
			if (CatRealmDisplayItemResolver.isDeadMobLook(mob)) {
				continue;
			}
			Component resolvedName = resolveRadarMobName(mob, interaction.getCustomName());
			if (resolvedName == null) {
				resolvedName = resolveSkeletonNameForEntity(interaction, skeletonNameByEntityId, skeletonAnchors);
			}
			if (resolvedName == null) {
				continue;
			}
			Entity vehicle = interaction.getVehicle();
			UUID canonicalUuid = mob.uuid() != null ? mob.uuid() : interaction.getUUID();
			confirmed.add(new ConfirmedCandidate(
					interaction.getId(),
					canonicalUuid,
					vehicle != null ? vehicle.getId() : null,
					resolvedName
			));
			confirmedInteractionPositions.add(new Vec3Pos(interaction.getX(), interaction.getY(), interaction.getZ()));
		}

		Int2ObjectMap<Component> selected = selectRepresentatives(confirmed);
		Int2ObjectOpenHashMap<Component> merged = null;

		// Pre-merge any crosshair-aimed custom mob confirmed via CatRealmMobLookService so render-thread lookups stay lock-free O(1).
		if (mobLookActive) {
			Entity aimed = CatRealmMobLookService.getLastAimedEntity();
			if (aimed != null
					&& !selected.containsKey(aimed.getId())
					&& !isAssociatedWithDeadSkeleton(aimed, deadSkeletonIds, deadSkeletonPositions)) {
				Optional<MobLook> aimedMob = CatRealmMobLookService.getCached(aimed);
				if (aimedMob.isPresent() && !CatRealmDisplayItemResolver.isDeadMobLook(aimedMob.get())) {
					Component name = resolveRadarMobName(aimedMob.get(), aimed.getCustomName());
					if (name == null) {
						name = resolveSkeletonNameForEntity(aimed, skeletonNameByEntityId, skeletonAnchors);
					}
					if (name == null) {
						name = aimed.getName();
					}
					merged = new Int2ObjectOpenHashMap<>(selected);
					merged.put(aimed.getId(), name);
				}
			}
		}

		if (!skeletonAnchors.isEmpty() && !nearbyLiving.isEmpty()) {
			// Also label unnamed invisible LivingEntity summons when they carry a known skeleton without a confirmed Interaction.
			for (LivingEntity living : nearbyLiving) {
				if (living instanceof ArmorStand
						|| !living.isInvisible()
						|| living.isDeadOrDying()
						|| living.getCustomName() != null
						|| radarHiddenDeadEntityIds.contains(living.getId())) {
					continue;
				}
				if (isAssociatedWithDeadSkeleton(living, deadSkeletonIds, deadSkeletonPositions)
						|| isNearAny(living, confirmedInteractionPositions, DEAD_MOB_XZ_DIST_SQR, DEAD_MOB_Y_TOLERANCE)) {
					continue;
				}
				Component skeletonName = resolveSkeletonNameForEntity(living, skeletonNameByEntityId, skeletonAnchors);
				if (skeletonName == null) {
					continue;
				}
				if (merged == null) {
					merged = new Int2ObjectOpenHashMap<>(selected);
				}
				merged.putIfAbsent(living.getId(), skeletonName);
			}
		}

		radarMobsByEntityId = merged != null ? Int2ObjectMaps.unmodifiable(merged) : selected;
	}
}
