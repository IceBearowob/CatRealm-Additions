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
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
	private static volatile Set<Integer> radarHiddenDeadEntityIds = Set.of();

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

	public static void markDirty() {
		dirty = true;
	}

	public static void clear() {
		CACHE.clear();
		dirty = false;
		tickCounter = 0;
		radarMobsByEntityId = Map.of();
		radarFurnitureByEntityId = Map.of();
		radarHiddenDeadEntityIds = Set.of();
	}

	public static int getTrackedMobCount() {
		return radarMobsByEntityId.size();
	}

	public static int getTrackedPropCount() {
		return radarFurnitureByEntityId.size();
	}

	private static boolean isRadarActive() {
		return ModCompat.isXaeroMinimapLoaded()
				&& (CatRealmServerTracker.isOnCatRealm() || CatRealmGatewayBridge.isGatewayReady())
				&& CatRealmConfig.get().xaeroRadar.enabled;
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
		if (crosshairCached.isPresent()) {
			return CatRealmDisplayItemResolver.resolveMobName(crosshairCached.get(), entity)
					.orElseGet(entity::getName);
		}
		return null;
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

	/**
	 * Collapses stacked/co-located magic circle center {@link Display.ItemDisplay} layers
	 * (such as {@code sigil_*}, {@code disc_*}, {@code ring_*}) into one deterministic center marker.
	 */
	static Map<Integer, Component> selectMagicCircleRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_CIRCLE_DEDUPE_XZ_DIST_SQR, MAGIC_CIRCLE_DEDUPE_Y_TOLERANCE);
	}

	/**
	 * Collapses multi-part magic summon models (e.g. body + hands under {@code spell_fx/a/*})
	 * into one deterministic body-anchored marker.
	 */
	static Map<Integer, Component> selectMagicSummonRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_SUMMON_DEDUPE_XZ_DIST_SQR, MAGIC_SUMMON_DEDUPE_Y_TOLERANCE);
	}

	/**
	 * Deduplicates stacked layers of the same floating magic entity while keeping separate orbs visible.
	 */
	static Map<Integer, Component> selectMagicEntityRepresentatives(List<MagicCircleCandidate> candidates) {
		return selectClusteredRepresentatives(candidates, MAGIC_ENTITY_DEDUPE_XZ_DIST_SQR, MAGIC_ENTITY_DEDUPE_Y_TOLERANCE);
	}

	private static Map<Integer, Component> selectClusteredRepresentatives(
			List<MagicCircleCandidate> candidates,
			double maxXzDistSqr,
			double maxYDelta
	) {
		if (candidates.isEmpty()) {
			return Map.of();
		}
		List<MagicCircleCandidate> ordered = new ArrayList<>(candidates);
		ordered.sort(Comparator.comparingInt(MagicCircleCandidate::priority)
				.thenComparingInt(MagicCircleCandidate::entityId));

		List<Vec3Pos> chosenCenters = new ArrayList<>();
		Map<Integer, Component> selected = new HashMap<>();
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
		return Map.copyOf(selected);
	}

	static boolean isEntitySkeletonStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Identifier model = stack.get(DataComponents.ITEM_MODEL);
		return model != null && model.getPath().toLowerCase(Locale.ROOT).contains("entity_skeleton");
	}

	static boolean isDeadSkeletonStack(@Nullable ItemStack stack) {
		if (!isEntitySkeletonStack(stack)) {
			return false;
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd == null) {
			return false;
		}
		for (String token : cmd.strings()) {
			if (isDeathStateToken(token)) {
				return true;
			}
		}
		return false;
	}

	static boolean isDeathStateToken(@Nullable String token) {
		if (token == null || token.isBlank()) {
			return false;
		}
		String normalized = token.trim().toLowerCase(Locale.ROOT);
		return normalized.equals("death")
				|| normalized.equals("dead")
				|| normalized.endsWith("_death")
				|| normalized.startsWith("death_");
	}

	public static boolean isDeadMobLook(MobLook mob) {
		return mob.maxHealth() > 0.0F && mob.health() <= 0.0F;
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
		if (isEntitySkeletonStack(display.getItemStack())) {
			return true;
		}
		Entity vehicle = display.getVehicle();
		return vehicle instanceof Display.ItemDisplay parent && isEntitySkeletonStack(parent.getItemStack());
	}

	public static boolean hasNearbyDeadSkeleton(@Nullable Entity entity) {
		if (entity == null || entity.level() == null) {
			return false;
		}
		Entity vehicle = entity.getVehicle();
		if (vehicle instanceof Display.ItemDisplay parent && isDeadSkeletonStack(parent.getItemStack())) {
			return true;
		}
		for (Entity passenger : entity.getPassengers()) {
			if (passenger instanceof Display.ItemDisplay child && isDeadSkeletonStack(child.getItemStack())) {
				return true;
			}
		}
		List<Display.ItemDisplay> nearby = entity.level().getEntitiesOfClass(
				Display.ItemDisplay.class,
				entity.getBoundingBox().inflate(0.8, DEAD_MOB_Y_TOLERANCE, 0.8),
				display -> !display.isRemoved() && isDeadSkeletonStack(display.getItemStack())
		);
		for (Display.ItemDisplay display : nearby) {
			double dx = entity.getX() - display.getX();
			double dz = entity.getZ() - display.getZ();
			if (dx * dx + dz * dz <= DEAD_MOB_XZ_DIST_SQR) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable Component resolveFurnitureName(Display.ItemDisplay display) {
		if (isPartOfEntitySkeleton(display)) {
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
		if (level == null || player == null || !isRadarActive()) {
			if (!radarMobsByEntityId.isEmpty()) {
				radarMobsByEntityId = Map.of();
			}
			if (!radarFurnitureByEntityId.isEmpty()) {
				radarFurnitureByEntityId = Map.of();
			}
			if (!radarHiddenDeadEntityIds.isEmpty()) {
				radarHiddenDeadEntityIds = Set.of();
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
		CatRealmConfig.XaeroRadarConfig radarConfig = CatRealmConfig.get().xaeroRadar;
		boolean showFurniture = radarConfig.showFurniture;
		boolean showManaBalls = radarConfig.showManaBalls;
		boolean showMagicCircles = radarConfig.showMagicCircles;
		boolean showMagicEntities = radarConfig.showMagicEntities;
		boolean showMagicSummons = radarConfig.showMagicSummons;
		boolean showAnyDisplayProp = showFurniture || showManaBalls || showMagicCircles || showMagicEntities || showMagicSummons;

		List<Interaction> interactions = gatewayReady
				? level.getEntitiesOfClass(Interaction.class, scanBox, entity -> !entity.isRemoved() && !entity.isSpectator())
				: List.of();

		List<Display.ItemDisplay> itemDisplays = level.getEntitiesOfClass(
				Display.ItemDisplay.class,
				scanBox,
				entity -> !entity.isRemoved()
		);

		List<Vec3Pos> furniturePositions = List.of();
		List<FurnitureCandidate> displayPropCandidates = List.of();
		List<MagicCircleCandidate> magicCircleCandidates = List.of();
		List<MagicCircleCandidate> magicSummonCandidates = List.of();
		List<MagicCircleCandidate> magicEntityCandidates = List.of();
		List<Vec3Pos> deadSkeletonPositions = List.of();
		Set<Integer> deadSkeletonIds = Set.of();
		Map<Integer, Component> skeletonNameByEntityId = Map.of();
		List<CatRealmDisplayItemResolver.SkeletonAnchor> skeletonAnchors = List.of();
		if (!itemDisplays.isEmpty()) {
			furniturePositions = new ArrayList<>();
			deadSkeletonPositions = new ArrayList<>();
			deadSkeletonIds = new HashSet<>();
			skeletonNameByEntityId = new HashMap<>();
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
				if (isDeadSkeletonStack(stack)) {
					deadSkeletonIds.add(display.getId());
					deadSkeletonPositions.add(new Vec3Pos(display.getX(), display.getY(), display.getZ()));
					continue;
				}
				Optional<CatRealmDisplayItemResolver.EntitySkeletonInfo> skeletonInfo =
						CatRealmDisplayItemResolver.resolveEntitySkeletonStack(stack);
				if (skeletonInfo.isPresent()) {
					CatRealmDisplayItemResolver.EntitySkeletonInfo info = skeletonInfo.get();
					skeletonNameByEntityId.put(display.getId(), info.name());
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
									CatRealmDisplayItemResolver.spellEffectPartPriority(stack),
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
				radarHiddenDeadEntityIds = Set.of();
			}
		} else {
			rebuildHiddenDeadEntities(level, scanBox, deadSkeletonIds, deadSkeletonPositions);
		}

		if (gatewayReady) {
			if (fullScan && !interactions.isEmpty() && !CACHE.isUnsupported()) {
				queryUnresolvedInteractions(player, interactions, furniturePositions, deadSkeletonIds, deadSkeletonPositions);
			}
			rebuildRepresentatives(
					level,
					scanBox,
					interactions,
					deadSkeletonIds,
					deadSkeletonPositions,
					skeletonNameByEntityId,
					skeletonAnchors
			);
		} else if (!radarMobsByEntityId.isEmpty()) {
			radarMobsByEntityId = Map.of();
		}

		if (showAnyDisplayProp) {
			Map<Integer, Component> props = selectFurnitureRepresentatives(displayPropCandidates);
			Map<Integer, Component> circles = selectMagicCircleRepresentatives(magicCircleCandidates);
			Map<Integer, Component> summons = selectMagicSummonRepresentatives(magicSummonCandidates);
			Map<Integer, Component> magicEntities = selectMagicEntityRepresentatives(magicEntityCandidates);
			int total = props.size() + circles.size() + summons.size() + magicEntities.size();
			if (total == 0) {
				radarFurnitureByEntityId = Map.of();
			} else {
				Map<Integer, Component> merged = new HashMap<>(total);
				merged.putAll(props);
				merged.putAll(circles);
				merged.putAll(summons);
				merged.putAll(magicEntities);
				radarFurnitureByEntityId = Map.copyOf(merged);
			}
		} else if (!radarFurnitureByEntityId.isEmpty()) {
			radarFurnitureByEntityId = Map.of();
		}
	}

	private static void rebuildHiddenDeadEntities(
			ClientLevel level,
			AABB scanBox,
			Set<Integer> deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions
	) {
		List<LivingEntity> livingEntities = level.getEntitiesOfClass(
				LivingEntity.class,
				scanBox,
				entity -> !(entity instanceof Player) && !entity.isRemoved()
		);
		if (livingEntities.isEmpty()) {
			radarHiddenDeadEntityIds = Set.of();
			return;
		}
		Set<Integer> hidden = new HashSet<>();
		for (LivingEntity living : livingEntities) {
			if (living.isDeadOrDying()
					|| hasPassengerInSet(living, deadSkeletonIds)
					|| (living.isInvisible() && isNearAny(living, deadSkeletonPositions, DEAD_MOB_XZ_DIST_SQR, DEAD_MOB_Y_TOLERANCE))) {
				hidden.add(living.getId());
			}
		}
		radarHiddenDeadEntityIds = hidden.isEmpty() ? Set.of() : Set.copyOf(hidden);
	}

	private static void queryUnresolvedInteractions(
			LocalPlayer player,
			List<Interaction> interactions,
			List<Vec3Pos> furniturePositions,
			Set<Integer> deadSkeletonIds,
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
			Set<Integer> deadSkeletonIds,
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

	private static boolean hasPassengerInSet(Entity entity, Set<Integer> entityIds) {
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
			Map<Integer, Component> skeletonNameByEntityId,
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
			ClientLevel level,
			AABB scanBox,
			List<Interaction> interactions,
			Set<Integer> deadSkeletonIds,
			List<Vec3Pos> deadSkeletonPositions,
			Map<Integer, Component> skeletonNameByEntityId,
			List<CatRealmDisplayItemResolver.SkeletonAnchor> skeletonAnchors
	) {
		List<ConfirmedCandidate> confirmed = new ArrayList<>();
		List<Vec3Pos> confirmedInteractionPositions = new ArrayList<>();
		for (Interaction interaction : interactions) {
			if (isAssociatedWithDeadSkeleton(interaction, deadSkeletonIds, deadSkeletonPositions)) {
				continue;
			}
			Optional<MobLook> cached = CACHE.getCached(interaction.getUUID());
			if (cached.isEmpty()) {
				continue;
			}
			MobLook mob = cached.get();
			if (isDeadMobLook(mob)) {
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

		Map<Integer, Component> selected = selectRepresentatives(confirmed);
		if (skeletonAnchors.isEmpty()) {
			radarMobsByEntityId = selected;
			return;
		}

		// Also label unnamed invisible LivingEntity summons when they carry a known skeleton without a confirmed Interaction.
		List<LivingEntity> invisibleLiving = level.getEntitiesOfClass(
				LivingEntity.class,
				scanBox,
				entity -> !(entity instanceof Player)
						&& !(entity instanceof ArmorStand)
						&& !entity.isRemoved()
						&& entity.isInvisible()
						&& !entity.isDeadOrDying()
						&& entity.getCustomName() == null
						&& !radarHiddenDeadEntityIds.contains(entity.getId())
		);
		if (invisibleLiving.isEmpty()) {
			radarMobsByEntityId = selected;
			return;
		}
		Map<Integer, Component> merged = null;
		for (LivingEntity living : invisibleLiving) {
			if (isAssociatedWithDeadSkeleton(living, deadSkeletonIds, deadSkeletonPositions)
					|| isNearAny(living, confirmedInteractionPositions, DEAD_MOB_XZ_DIST_SQR, DEAD_MOB_Y_TOLERANCE)) {
				continue;
			}
			Component skeletonName = resolveSkeletonNameForEntity(living, skeletonNameByEntityId, skeletonAnchors);
			if (skeletonName == null) {
				continue;
			}
			if (merged == null) {
				merged = new HashMap<>(selected);
			}
			merged.putIfAbsent(living.getId(), skeletonName);
		}
		radarMobsByEntityId = merged != null ? Map.copyOf(merged) : selected;
	}
}
