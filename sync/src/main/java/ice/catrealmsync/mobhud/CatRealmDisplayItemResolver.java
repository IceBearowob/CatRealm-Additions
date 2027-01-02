package ice.catrealmsync.mobhud;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomItem;
import cat.realm.gateway.api.MobLook;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.util.ItemStackUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Resolves display names for world-placed {@link Display.ItemDisplay} entities that carry
 * CatRealm custom models without an explicit item/custom name (which Jade would otherwise show as "Paper"),
 * and provides shared skeleton/dead-mob inspection helpers without pulling in optional Xaero radar state.
 */
public final class CatRealmDisplayItemResolver {
	public enum SpellEffectCategory {
		NONE,
		MAGIC_SUMMON,
		MAGIC_ENTITY
	}

	private record CustomModelKey(Item item, CustomModelData customModelData) {
	}

	private record KnownModelRule(String suffix, Component component) {
		KnownModelRule(String suffix, String translationKey) {
			this(suffix, Component.translatable(translationKey));
		}
	}

	private record ModelPathClassification(
			boolean entitySkeleton,
			boolean entitySkeletonAvatar,
			boolean avatarSkeletonSegment,
			@Nullable String staticSkeletonId,
			boolean manaBall,
			boolean visualEffect,
			int magicCirclePriority,
			SpellEffectCategory spellEffectCategory,
			boolean spellSummonPath,
			int spellEffectPartPriority,
			@Nullable Component knownModelComponent
	) {
	}

	private record DeadSkeletonCacheEntry(int levelIdentity, boolean dead, long expiresAtMs) {
	}

	private record SkeletonNameCacheEntry(int levelIdentity, @Nullable Component name, long expiresAtMs) {
	}

	public record EntitySkeletonInfo(String skeletonId, boolean avatar, Component name) {
	}

	public record SkeletonAnchor(int entityId, double x, double y, double z, boolean avatar, Component name) {
	}

	private static final String ENTITY_SKELETON_MODEL_SEGMENT = "entity_skeleton";
	private static final String LABYRINTH_CREATURE_SKELETON_PREFIX = "labyrinth_creature_";
	private static final String LABYRINTH_SKELETON_PREFIX = "labyrinth_";
	private static final String LEISURE_FISHING_SKELETON_PREFIX = "leisure_fishing_";
	private static final double SKELETON_AVATAR_MIN_XZ_RANGE = 1.25;
	private static final double SKELETON_AVATAR_XZ_MARGIN = 0.75;
	private static final double SKELETON_AVATAR_Y_BELOW = 1.0;
	private static final double SKELETON_AVATAR_Y_ABOVE = 1.5;
	private static final double SKELETON_PART_XZ_MARGIN = 1.0;
	private static final double SKELETON_PART_Y_BELOW = 1.0;
	private static final double SKELETON_PART_Y_ABOVE = 1.25;
	private static final double DEAD_MOB_XZ_DIST_SQR = 0.64;
	private static final double DEAD_MOB_Y_TOLERANCE = 1.5;
	private static final long NEARBY_SKELETON_CACHE_TTL_MS = 200L;
	private static final int MAX_NEARBY_SKELETON_CACHE_ENTRIES = 64;
	private static final int MAX_MODEL_PATH_CACHE_ENTRIES = 2048;

	// Fallback names for entity_skeleton mobs whose Gateway MobLook#name() is null and that do not
	// map directly to a server entities.*/creatures.* prefix translation key.
	private static final Map<String, String> KNOWN_ENTITY_SKELETON_KEYS = Map.ofEntries(
			// Armageddon War
			Map.entry("armageddon_demon", "jade.catrealm-sync.mob.armageddon_demon"),
			Map.entry("armageddon_divine", "jade.catrealm-sync.mob.armageddon_divine"),
			// Boss Trial
			Map.entry("boss_trial_axeman", "jade.catrealm-sync.mob.boss_trial_axeman"),
			Map.entry("boss_trial_crossbowman", "jade.catrealm-sync.mob.boss_trial_crossbowman"),
			Map.entry("boss_trial_banner", "jade.catrealm-sync.mob.boss_trial_banner"),
			Map.entry("boss_trial_grand_banner", "jade.catrealm-sync.mob.boss_trial_grand_banner"),
			Map.entry("boss_trial_spear", "jade.catrealm-sync.mob.boss_trial_spear"),
			Map.entry("boss_trial_envoy_fire", "jade.catrealm-sync.mob.boss_trial_envoy_fire"),
			Map.entry("boss_trial_envoy_frost", "jade.catrealm-sync.mob.boss_trial_envoy_frost"),
			Map.entry("boss_trial_envoy_wind", "jade.catrealm-sync.mob.boss_trial_envoy_wind"),
			Map.entry("boss_trial_core_fire", "jade.catrealm-sync.mob.boss_trial_core_fire"),
			Map.entry("boss_trial_core_frost", "jade.catrealm-sync.mob.boss_trial_core_frost"),
			Map.entry("boss_trial_core_wind", "jade.catrealm-sync.mob.boss_trial_core_wind"),
			Map.entry("boss_trial_warlord", "jade.catrealm-sync.mob.boss_trial_warlord"),
			Map.entry("boss_trial_mage", "jade.catrealm-sync.mob.boss_trial_mage"),
			Map.entry("boss_trial_colossus", "jade.catrealm-sync.mob.boss_trial_colossus"),
			// Emergency Task
			Map.entry("emergency_bouncer", "jade.catrealm-sync.mob.emergency_bouncer"),
			Map.entry("emergency_gorge", "jade.catrealm-sync.mob.emergency_gorge"),
			Map.entry("emergency_strider", "jade.catrealm-sync.mob.emergency_strider"),
			// Infinite Labyrinth non-catalog summons & hazards
			Map.entry("labyrinth_bonetrap", "jade.catrealm-sync.mob.labyrinth_bonetrap"),
			Map.entry("labyrinth_shadowtrap", "jade.catrealm-sync.mob.labyrinth_shadowtrap"),
			Map.entry("labyrinth_slagpuddle", "jade.catrealm-sync.mob.labyrinth_slagpuddle"),
			Map.entry("labyrinth_starfall", "jade.catrealm-sync.mob.labyrinth_starfall"),
			Map.entry("labyrinth_wardcage", "jade.catrealm-sync.mob.labyrinth_wardcage"),
			// Cat Dragon & System Cat
			Map.entry("nekodragon_cat", "jade.catrealm-sync.mob.nekodragon_cat"),
			Map.entry("nekodragon_girl", "jade.catrealm-sync.mob.nekodragon_girl"),
			Map.entry("nekodragon_dragon", "jade.catrealm-sync.mob.nekodragon_dragon"),
			Map.entry("system_cat", "jade.catrealm-sync.mob.system_cat")
	);

	private static final String MANA_BALL_MODEL_SEGMENT = "magic_system/mana_ball";
	private static final String MANA_BALL_TRANSLATION_KEY = "jade.catrealm-sync.prop.mana_ball";
	private static final Component MANA_BALL_COMPONENT = Component.translatable(MANA_BALL_TRANSLATION_KEY);
	private static final String MAGIC_FX_MODEL_SEGMENT = "magic_fx";
	private static final String SPELL_FX_MODEL_SEGMENT = "spell_fx";
	private static final String SPELL_SUMMON_MODEL_SEGMENT = "spell_fx/a";
	private static final String SPELL_ENTITY_MODEL_SEGMENT = "spell_fx/b";
	private static final List<String> VISUAL_EFFECT_SEGMENTS = List.of(
			MAGIC_FX_MODEL_SEGMENT, SPELL_FX_MODEL_SEGMENT, "battle_fx", "emergency_fx", "boss_trial_fx"
	);
	public static final String MAGIC_CIRCLE_TRANSLATION_KEY = "jade.catrealm-sync.prop.magic_circle";
	public static final String MAGIC_ENTITY_TRANSLATION_KEY = "jade.catrealm-sync.prop.magic_entity";
	public static final String MAGIC_SUMMON_TRANSLATION_KEY = "jade.catrealm-sync.prop.magic_summon";
	// shortcut: resourcepack fx whitelist, update if CatRealm adds new summon/entity fx models
	private static final Set<String> MAGIC_FX_SUMMON_MODELS = Set.of("beast", "bird", "idol");
	private static final Set<String> MAGIC_FX_ENTITY_STEMS = Set.of(
			"funnel", "darkorb", "sky_darkorb", "orb", "sun",
			"boulder", "fist", "prism", "rift", "cloud", "cloud_b", "asterism"
	);
	private static final Set<String> SPELL_A_SUMMON_BODIES = Set.of(
			"r2d", "r20d", "r37d", "r45a", "r53b", "r58e",
			"r66e", "r70a", "r74a", "r78d", "r82a", "r87c", "rodarc"
	);
	private static final Set<String> SPELL_A_SUMMON_PARTS = Set.of(
			"r2dl", "r2dr", "r2dtail", "r20dl", "r20dr", "r20dtail", "r37dl", "r37dr", "r37dtail",
			"r45a1", "r45a2", "r45a3", "r70ahand", "r78dsmall"
	);
	private static final Set<String> SPELL_B_ENTITY_STEMS = Set.of(
			"bb_shot", "bb_orb", "bb_orbit", "bb_rift", "bb_cloud"
	);

	// Non-SpecialSync world props from Labyrinth Expedition (labyrinth-pads & labyrinth-props).
	private static final List<KnownModelRule> KNOWN_MODEL_RULES = List.of(
			new KnownModelRule("infinite_labyrinth/pad_dormant", "jade.catrealm-sync.prop.labyrinth_pad_dormant"),
			new KnownModelRule("infinite_labyrinth/pad_climb", "jade.catrealm-sync.prop.labyrinth_pad_climb"),
			new KnownModelRule("infinite_labyrinth/pad_extract", "jade.catrealm-sync.prop.labyrinth_pad_extract"),
			new KnownModelRule("infinite_labyrinth/prop/pot", "jade.catrealm-sync.prop.labyrinth_pot"),
			new KnownModelRule("infinite_labyrinth/prop/remains", "jade.catrealm-sync.prop.labyrinth_remains"),
			new KnownModelRule("infinite_labyrinth/prop/fountain_dry", "jade.catrealm-sync.prop.labyrinth_fountain_dry"),
			new KnownModelRule("infinite_labyrinth/prop/fountain", "jade.catrealm-sync.prop.labyrinth_fountain"),
			new KnownModelRule("armageddon_war/crystal", "jade.catrealm-sync.prop.armageddon_crystal")
	);

	private static boolean initialized;
	private static volatile Map<Identifier, Component> byItemModel = Map.of();
	private static volatile Map<CustomModelKey, Component> byCustomModelData = Map.of();
	private static final ConcurrentHashMap<String, ModelPathClassification> MODEL_PATH_CACHE = new ConcurrentHashMap<>();
	private static final ConcurrentHashMap<Integer, DeadSkeletonCacheEntry> DEAD_SKELETON_CACHE = new ConcurrentHashMap<>();
	private static final ConcurrentHashMap<Integer, SkeletonNameCacheEntry> SKELETON_NAME_CACHE = new ConcurrentHashMap<>();

	private CatRealmDisplayItemResolver() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		// Passively index Gateway items whenever loaded (works even when official special_sync / MyCompass is installed).
		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.items().onLoaded(() -> rebuildIndex(gateway.items().all()));
		gateway.onClosed(CatRealmDisplayItemResolver::clear);
		List<CustomItem> existing = gateway.items().all();
		if (!existing.isEmpty()) {
			rebuildIndex(existing);
		}
	}

	public static void clear() {
		byItemModel = Map.of();
		byCustomModelData = Map.of();
		MODEL_PATH_CACHE.clear();
		DEAD_SKELETON_CACHE.clear();
		SKELETON_NAME_CACHE.clear();
	}

	public static Optional<Component> resolve(Display.ItemDisplay itemDisplay) {
		if (!CatRealmMobLookService.isActive()) {
			return Optional.empty();
		}
		return resolveStack(itemDisplay.getItemStack());
	}

	public static Optional<Component> resolveStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return Optional.empty();
		}
		if (hasExplicitName(stack)) {
			return Optional.empty();
		}

		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			Component catalogMatch = byItemModel.get(itemModel);
			if (catalogMatch != null) {
				return Optional.of(catalogMatch);
			}
			Optional<Component> known = resolveKnownModelPath(itemModel.getPath());
			if (known.isPresent()) {
				return known;
			}
		}

		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			Component catalogMatch = byCustomModelData.get(new CustomModelKey(stack.getItem(), cmd));
			if (catalogMatch != null) {
				return Optional.of(catalogMatch);
			}
			for (String entry : cmd.strings()) {
				Optional<Component> known = resolveKnownModelPath(entry);
				if (known.isPresent()) {
					return known;
				}
			}
		}

		return Optional.empty();
	}

	public static boolean isEntitySkeletonStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Identifier model = stack.get(DataComponents.ITEM_MODEL);
		return model != null && classifyModelPath(model.getPath()).entitySkeleton();
	}

	public static boolean isDeadSkeletonStack(@Nullable ItemStack stack) {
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

	public static boolean isDeathStateToken(@Nullable String token) {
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
		if (hasAttachedDeadSkeleton(entity)) {
			return true;
		}
		return scanNearbyDeadSkeleton(entity);
	}

	/**
	 * Cached variant of {@link #hasNearbyDeadSkeleton(Entity)} (200ms TTL) for hot per-frame callers such as Jade.
	 */
	public static boolean hasNearbyDeadSkeletonCached(@Nullable Entity entity) {
		if (entity == null || entity.level() == null) {
			return false;
		}
		if (hasAttachedDeadSkeleton(entity)) {
			return true;
		}
		int entityId = entity.getId();
		int levelId = System.identityHashCode(entity.level());
		long now = System.currentTimeMillis();
		DeadSkeletonCacheEntry cached = DEAD_SKELETON_CACHE.get(entityId);
		if (cached != null && cached.levelIdentity() == levelId && now < cached.expiresAtMs()) {
			return cached.dead();
		}
		boolean dead = scanNearbyDeadSkeleton(entity);
		if (DEAD_SKELETON_CACHE.size() >= MAX_NEARBY_SKELETON_CACHE_ENTRIES) {
			DEAD_SKELETON_CACHE.clear();
		}
		DEAD_SKELETON_CACHE.put(entityId, new DeadSkeletonCacheEntry(levelId, dead, now + NEARBY_SKELETON_CACHE_TTL_MS));
		return dead;
	}

	private static boolean hasAttachedDeadSkeleton(Entity entity) {
		Entity vehicle = entity.getVehicle();
		if (vehicle instanceof Display.ItemDisplay parent && isDeadSkeletonStack(parent.getItemStack())) {
			return true;
		}
		for (Entity passenger : entity.getPassengers()) {
			if (passenger instanceof Display.ItemDisplay child && isDeadSkeletonStack(child.getItemStack())) {
				return true;
			}
		}
		return false;
	}

	private static boolean scanNearbyDeadSkeleton(Entity entity) {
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

	public static boolean isManaBallStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null && isManaBallModelPath(itemModel.getPath())) {
			return true;
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				if (isManaBallModelPath(entry)) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean isManaBallModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return false;
		}
		return classifyModelPath(rawPath).manaBall();
	}

	public static boolean isVisualEffectStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null && isVisualEffectModelPath(itemModel.getPath())) {
			return true;
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				if (isVisualEffectModelPath(entry)) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean isVisualEffectModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return false;
		}
		return classifyModelPath(rawPath).visualEffect();
	}

	/**
	 * Returns a priority rank ({@code 0}=sigil, {@code 1}=disc, {@code 2}=ring) if the stack
	 * represents a magic circle center display model, or {@code -1} otherwise.
	 */
	public static int magicCircleCenterPriority(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return -1;
		}
		int best = -1;
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			best = magicCircleCenterModelPriority(itemModel.getPath());
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				int priority = magicCircleCenterModelPriority(entry);
				if (priority >= 0 && (best < 0 || priority < best)) {
					best = priority;
				}
			}
		}
		return best;
	}

	public static boolean isMagicCircleCenterModelPath(@Nullable String rawPath) {
		return magicCircleCenterModelPriority(rawPath) >= 0;
	}

	static int magicCircleCenterModelPriority(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return -1;
		}
		return classifyModelPath(rawPath).magicCirclePriority();
	}

	public static SpellEffectCategory classifySpellEffectStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return SpellEffectCategory.NONE;
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			SpellEffectCategory category = classifySpellEffectModelPath(itemModel.getPath());
			if (category != SpellEffectCategory.NONE) {
				return category;
			}
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				SpellEffectCategory category = classifySpellEffectModelPath(entry);
				if (category != SpellEffectCategory.NONE) {
					return category;
				}
			}
		}
		return SpellEffectCategory.NONE;
	}

	public static SpellEffectCategory classifySpellEffectModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return SpellEffectCategory.NONE;
		}
		return classifyModelPath(rawPath).spellEffectCategory();
	}

	/**
	 * Returns {@code 0} for main spell/summon bodies and {@code 1} for secondary appendages
	 * (e.g. {@code r70ahand}) so spatial deduplication keeps the body as the radar anchor.
	 */
	public static int spellEffectPartPriority(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return 1;
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			ModelPathClassification c = classifyModelPath(itemModel.getPath());
			if (c.spellSummonPath()) {
				return c.spellEffectPartPriority();
			}
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				if (entry == null || entry.isBlank()) {
					continue;
				}
				ModelPathClassification c = classifyModelPath(entry);
				if (c.spellSummonPath()) {
					return c.spellEffectPartPriority();
				}
			}
		}
		return 0;
	}

	static int spellEffectModelPartPriority(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return 1;
		}
		return classifyModelPath(rawPath).spellEffectPartPriority();
	}

	private static ModelPathClassification classifyModelPath(String rawPath) {
		ModelPathClassification cached = MODEL_PATH_CACHE.get(rawPath);
		if (cached != null) {
			return cached;
		}
		ModelPathClassification computed = computeModelPathClassification(rawPath);
		if (MODEL_PATH_CACHE.size() >= MAX_MODEL_PATH_CACHE_ENTRIES) {
			MODEL_PATH_CACHE.clear();
		}
		MODEL_PATH_CACHE.putIfAbsent(rawPath, computed);
		return computed;
	}

	private static ModelPathClassification computeModelPathClassification(String rawPath) {
		String normalized = normalizeModelPath(rawPath);
		boolean entitySkeleton = normalized.contains(ENTITY_SKELETON_MODEL_SEGMENT);
		boolean entitySkeletonAvatar = normalized.equals(ENTITY_SKELETON_MODEL_SEGMENT + "/avatar")
				|| normalized.endsWith("/" + ENTITY_SKELETON_MODEL_SEGMENT + "/avatar");

		boolean avatarSkeletonSegment = false;
		String staticSkeletonId = null;
		if (entitySkeleton) {
			String segment = extractSkeletonSegment(normalized);
			if ("avatar".equals(segment)) {
				avatarSkeletonSegment = true;
			} else if (segment != null && !segment.isEmpty()) {
				staticSkeletonId = segment;
			}
		}

		boolean manaBall = hasPathSegment(normalized, MANA_BALL_MODEL_SEGMENT);
		boolean visualEffect = false;
		for (String segment : VISUAL_EFFECT_SEGMENTS) {
			if (hasPathSegment(normalized, segment)) {
				visualEffect = true;
				break;
			}
		}

		String leaf = modelLeaf(normalized);
		boolean hasMagicFx = hasPathSegment(normalized, MAGIC_FX_MODEL_SEGMENT);
		boolean spellSummonPath = hasPathSegment(normalized, SPELL_SUMMON_MODEL_SEGMENT);

		int magicCirclePriority = -1;
		if (hasMagicFx) {
			if ((leaf.equals("sigil") || leaf.startsWith("sigil_")) && !leaf.equals("sigil_fill")) {
				magicCirclePriority = 0;
			} else if (leaf.equals("disc") || leaf.startsWith("disc_")) {
				magicCirclePriority = 1;
			} else if (leaf.equals("ring") || leaf.startsWith("ring_")
					|| leaf.equals("rune") || leaf.startsWith("rune_")) {
				magicCirclePriority = 2;
			}
		}

		SpellEffectCategory spellCategory = SpellEffectCategory.NONE;
		if (hasMagicFx) {
			if (MAGIC_FX_SUMMON_MODELS.contains(leaf)) {
				spellCategory = SpellEffectCategory.MAGIC_SUMMON;
			} else {
				String stem = stripTrailingDigits(leaf);
				if (MAGIC_FX_ENTITY_STEMS.contains(leaf)
						|| MAGIC_FX_ENTITY_STEMS.contains(stem)
						|| leaf.startsWith("funnel_")) {
					spellCategory = SpellEffectCategory.MAGIC_ENTITY;
				}
			}
		} else if (spellSummonPath) {
			if (SPELL_A_SUMMON_BODIES.contains(leaf) || SPELL_A_SUMMON_PARTS.contains(leaf)) {
				spellCategory = SpellEffectCategory.MAGIC_SUMMON;
			}
		} else if (hasPathSegment(normalized, SPELL_ENTITY_MODEL_SEGMENT)) {
			String stem = stripTrailingDigits(leaf);
			if (SPELL_B_ENTITY_STEMS.contains(stem)) {
				spellCategory = SpellEffectCategory.MAGIC_ENTITY;
			}
		}

		int spellEffectPartPriority = SPELL_A_SUMMON_PARTS.contains(leaf) ? 1 : 0;

		Component knownModelComponent = null;
		if (manaBall) {
			knownModelComponent = MANA_BALL_COMPONENT;
		} else {
			for (KnownModelRule rule : KNOWN_MODEL_RULES) {
				if (endsWithPathSuffix(normalized, rule.suffix())) {
					knownModelComponent = rule.component();
					break;
				}
			}
		}

		return new ModelPathClassification(
				entitySkeleton,
				entitySkeletonAvatar,
				avatarSkeletonSegment,
				staticSkeletonId,
				manaBall,
				visualEffect,
				magicCirclePriority,
				spellCategory,
				spellSummonPath,
				spellEffectPartPriority,
				knownModelComponent
		);
	}

	private static @Nullable String extractSkeletonSegment(String normalized) {
		int segLen = ENTITY_SKELETON_MODEL_SEGMENT.length();
		int restStart;
		if (normalized.startsWith(ENTITY_SKELETON_MODEL_SEGMENT)
				&& normalized.length() > segLen
				&& normalized.charAt(segLen) == '/') {
			restStart = segLen + 1;
		} else {
			int pos = 0;
			restStart = -1;
			while (true) {
				int idx = normalized.indexOf(ENTITY_SKELETON_MODEL_SEGMENT, pos);
				if (idx < 0) {
					break;
				}
				int after = idx + segLen;
				if (idx > 0 && normalized.charAt(idx - 1) == '/'
						&& after < normalized.length() && normalized.charAt(after) == '/') {
					restStart = after + 1;
					break;
				}
				pos = idx + 1;
			}
		}
		if (restStart < 0 || restStart >= normalized.length()) {
			return null;
		}
		int slash = normalized.indexOf('/', restStart);
		String segment = slash >= 0 ? normalized.substring(restStart, slash) : normalized.substring(restStart);
		return segment.isEmpty() ? null : segment;
	}

	private static String modelLeaf(String normalized) {
		int lastSlash = normalized.lastIndexOf('/');
		return lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
	}

	private static String stripTrailingDigits(String value) {
		int end = value.length();
		while (end > 0 && Character.isDigit(value.charAt(end - 1))) {
			end--;
		}
		return end == value.length() ? value : value.substring(0, end);
	}

	static boolean hasPathSegment(String normalized, String segment) {
		int segLen = segment.length();
		int normLen = normalized.length();
		if (segLen == 0 || segLen > normLen) {
			return false;
		}
		int pos = 0;
		while (true) {
			int idx = normalized.indexOf(segment, pos);
			if (idx < 0) {
				return false;
			}
			boolean startOk = idx == 0 || normalized.charAt(idx - 1) == '/';
			int end = idx + segLen;
			boolean endOk = end == normLen || normalized.charAt(end) == '/';
			if (startOk && endOk) {
				return true;
			}
			pos = idx + 1;
		}
	}

	private static boolean endsWithPathSuffix(String normalized, String suffix) {
		int sufLen = suffix.length();
		int normLen = normalized.length();
		if (normLen < sufLen || !normalized.endsWith(suffix)) {
			return false;
		}
		return normLen == sufLen || normalized.charAt(normLen - sufLen - 1) == '/';
	}

	public static Optional<Component> resolveKnownModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return Optional.empty();
		}
		return Optional.ofNullable(classifyModelPath(rawPath).knownModelComponent());
	}

	/**
	 * Resolves the display name of a confirmed {@link MobLook}, preferring Gateway's name,
	 * then the entity's custom name, and finally an attached or nearby known {@code entity_skeleton}.
	 */
	public static Optional<Component> resolveMobName(MobLook mob, @Nullable Entity entity) {
		Component mobName = mob.name();
		if (mobName != null && !mobName.getString().isBlank()) {
			return Optional.of(mobName);
		}
		if (entity != null) {
			Component customName = entity.getCustomName();
			if (customName != null && !customName.getString().isBlank()) {
				return Optional.of(customName);
			}
			return resolveNearbyEntitySkeletonName(entity);
		}
		return Optional.empty();
	}

	public static Optional<EntitySkeletonInfo> resolveEntitySkeletonStack(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return Optional.empty();
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		List<String> cmdStrings = cmd != null ? cmd.strings() : null;
		if (itemModel != null) {
			String rawPath = itemModel.getPath();
			String skeletonId = extractEntitySkeletonId(rawPath, cmdStrings);
			Optional<Component> resolved = resolveKnownEntitySkeletonId(skeletonId);
			if (resolved.isPresent()) {
				return Optional.of(new EntitySkeletonInfo(
						skeletonId,
						isEntitySkeletonAvatarModelPath(rawPath),
						resolved.get()
				));
			}
		}
		if (cmdStrings != null) {
			for (String entry : cmdStrings) {
				String skeletonId = extractEntitySkeletonId(entry, cmdStrings);
				Optional<Component> resolved = resolveKnownEntitySkeletonId(skeletonId);
				if (resolved.isPresent()) {
					return Optional.of(new EntitySkeletonInfo(
							skeletonId,
							isEntitySkeletonAvatarModelPath(entry),
							resolved.get()
					));
				}
			}
		}
		return Optional.empty();
	}

	public static Optional<Component> resolveNearbyEntitySkeletonName(@Nullable Entity entity) {
		if (entity == null || entity.level() == null) {
			return Optional.empty();
		}
		Entity vehicle = entity.getVehicle();
		if (vehicle instanceof Display.ItemDisplay parent && !isDeadSkeletonStack(parent.getItemStack())) {
			Optional<EntitySkeletonInfo> info = resolveEntitySkeletonStack(parent.getItemStack());
			if (info.isPresent()) {
				return Optional.of(info.get().name());
			}
		}
		for (Entity passenger : entity.getPassengers()) {
			if (passenger instanceof Display.ItemDisplay child && !isDeadSkeletonStack(child.getItemStack())) {
				Optional<EntitySkeletonInfo> info = resolveEntitySkeletonStack(child.getItemStack());
				if (info.isPresent()) {
					return Optional.of(info.get().name());
				}
			}
		}

		int entityId = entity.getId();
		int levelId = System.identityHashCode(entity.level());
		long now = System.currentTimeMillis();
		SkeletonNameCacheEntry cached = SKELETON_NAME_CACHE.get(entityId);
		if (cached != null && cached.levelIdentity() == levelId && now < cached.expiresAtMs()) {
			return Optional.ofNullable(cached.name());
		}

		Component resolved = scanNearbyEntitySkeletonName(entity);
		if (SKELETON_NAME_CACHE.size() >= MAX_NEARBY_SKELETON_CACHE_ENTRIES) {
			SKELETON_NAME_CACHE.clear();
		}
		SKELETON_NAME_CACHE.put(entityId, new SkeletonNameCacheEntry(levelId, resolved, now + NEARBY_SKELETON_CACHE_TTL_MS));
		return Optional.ofNullable(resolved);
	}

	private static @Nullable Component scanNearbyEntitySkeletonName(Entity entity) {
		AABB box = entity.getBoundingBox();
		List<Display.ItemDisplay> nearby = entity.level().getEntitiesOfClass(
				Display.ItemDisplay.class,
				box.inflate(SKELETON_AVATAR_MIN_XZ_RANGE, SKELETON_AVATAR_Y_ABOVE, SKELETON_AVATAR_MIN_XZ_RANGE),
				display -> !display.isRemoved()
		);
		if (nearby.isEmpty()) {
			return null;
		}
		List<SkeletonAnchor> anchors = new ArrayList<>();
		for (Display.ItemDisplay display : nearby) {
			ItemStack stack = display.getItemStack();
			if (isDeadSkeletonStack(stack)) {
				continue;
			}
			resolveEntitySkeletonStack(stack).ifPresent(info -> anchors.add(new SkeletonAnchor(
					display.getId(),
					display.getX(),
					display.getY(),
					display.getZ(),
					info.avatar(),
					info.name()
			)));
		}
		if (anchors.isEmpty()) {
			return null;
		}
		return selectClosestSkeletonName(
				entity.getX(),
				entity.getY(),
				entity.getZ(),
				box.minX,
				box.minY,
				box.minZ,
				box.maxX,
				box.maxY,
				box.maxZ,
				anchors
		);
	}

	static @Nullable Component selectClosestSkeletonName(
			double entityX,
			double entityY,
			double entityZ,
			double minX,
			double minY,
			double minZ,
			double maxX,
			double maxY,
			double maxZ,
			List<SkeletonAnchor> anchors
	) {
		if (anchors.isEmpty()) {
			return null;
		}
		double halfWidth = (maxX - minX) * 0.5;
		double halfDepth = (maxZ - minZ) * 0.5;
		double maxAvatarXz = Math.max(SKELETON_AVATAR_MIN_XZ_RANGE, Math.max(halfWidth, halfDepth) + SKELETON_AVATAR_XZ_MARGIN);
		double maxAvatarXzSqr = maxAvatarXz * maxAvatarXz;
		double avatarMinY = minY - SKELETON_AVATAR_Y_BELOW;
		double avatarMaxY = maxY + SKELETON_AVATAR_Y_ABOVE;

		double partMinX = minX - SKELETON_PART_XZ_MARGIN;
		double partMaxX = maxX + SKELETON_PART_XZ_MARGIN;
		double partMinY = minY - SKELETON_PART_Y_BELOW;
		double partMaxY = maxY + SKELETON_PART_Y_ABOVE;
		double partMinZ = minZ - SKELETON_PART_XZ_MARGIN;
		double partMaxZ = maxZ + SKELETON_PART_XZ_MARGIN;
		double centerX = (minX + maxX) * 0.5;
		double centerY = (minY + maxY) * 0.5;
		double centerZ = (minZ + maxZ) * 0.5;

		SkeletonAnchor bestAvatar = null;
		double bestAvatarScore = Double.MAX_VALUE;
		SkeletonAnchor bestPart = null;
		double bestPartScore = Double.MAX_VALUE;

		for (SkeletonAnchor anchor : anchors) {
			if (anchor.avatar()) {
				if (anchor.y() < avatarMinY || anchor.y() > avatarMaxY) {
					continue;
				}
				double dx = anchor.x() - entityX;
				double dz = anchor.z() - entityZ;
				double xzSqr = dx * dx + dz * dz;
				if (xzSqr > maxAvatarXzSqr) {
					continue;
				}
				double dy = anchor.y() - entityY;
				double score = xzSqr + 0.25 * dy * dy;
				if (bestAvatar == null || score < bestAvatarScore
						|| (score == bestAvatarScore && anchor.entityId() < bestAvatar.entityId())) {
					bestAvatar = anchor;
					bestAvatarScore = score;
				}
			} else {
				if (anchor.x() < partMinX || anchor.x() > partMaxX
						|| anchor.y() < partMinY || anchor.y() > partMaxY
						|| anchor.z() < partMinZ || anchor.z() > partMaxZ) {
					continue;
				}
				double dx = anchor.x() - centerX;
				double dy = anchor.y() - centerY;
				double dz = anchor.z() - centerZ;
				double score = dx * dx + dy * dy + dz * dz;
				if (bestPart == null || score < bestPartScore
						|| (score == bestPartScore && anchor.entityId() < bestPart.entityId())) {
					bestPart = anchor;
					bestPartScore = score;
				}
			}
		}
		if (bestAvatar != null) {
			return bestAvatar.name();
		}
		return bestPart != null ? bestPart.name() : null;
	}

	static boolean isEntitySkeletonAvatarModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return false;
		}
		return classifyModelPath(rawPath).entitySkeletonAvatar();
	}

	static @Nullable String extractEntitySkeletonId(@Nullable String rawPath, @Nullable List<String> cmdStrings) {
		if (rawPath == null || rawPath.isBlank()) {
			return null;
		}
		ModelPathClassification c = classifyModelPath(rawPath);
		if (c.avatarSkeletonSegment()) {
			if (cmdStrings != null) {
				for (String token : cmdStrings) {
					if (token != null && !token.isBlank()) {
						return token.trim().toLowerCase(Locale.ROOT);
					}
				}
			}
			return null;
		}
		return c.staticSkeletonId();
	}

	static @Nullable String resolveServerSkeletonTranslationKey(String normalizedSkeletonId) {
		if (normalizedSkeletonId.startsWith(LABYRINTH_CREATURE_SKELETON_PREFIX)
				&& normalizedSkeletonId.length() > LABYRINTH_CREATURE_SKELETON_PREFIX.length()) {
			return "creatures.infinite_labyrinth."
					+ normalizedSkeletonId.substring(LABYRINTH_CREATURE_SKELETON_PREFIX.length());
		}
		if (normalizedSkeletonId.startsWith(LABYRINTH_SKELETON_PREFIX)
				&& normalizedSkeletonId.length() > LABYRINTH_SKELETON_PREFIX.length()) {
			return "entities.infinite_labyrinth."
					+ normalizedSkeletonId.substring(LABYRINTH_SKELETON_PREFIX.length());
		}
		if (normalizedSkeletonId.startsWith(LEISURE_FISHING_SKELETON_PREFIX)
				&& normalizedSkeletonId.length() > LEISURE_FISHING_SKELETON_PREFIX.length()) {
			return "entities.leisure_fishing."
					+ normalizedSkeletonId.substring(LEISURE_FISHING_SKELETON_PREFIX.length());
		}
		return null;
	}

	static Optional<Component> resolveKnownEntitySkeletonId(@Nullable String skeletonId) {
		return resolveKnownEntitySkeletonId(skeletonId, key -> Language.getInstance().has(key));
	}

	static Optional<Component> resolveKnownEntitySkeletonId(
			@Nullable String skeletonId,
			Predicate<String> hasServerTranslation
	) {
		if (skeletonId == null || skeletonId.isBlank()) {
			return Optional.empty();
		}
		String normalized = skeletonId.trim().toLowerCase(Locale.ROOT);
		String explicitKey = KNOWN_ENTITY_SKELETON_KEYS.get(normalized);
		if (explicitKey != null) {
			return Optional.of(Component.translatable(explicitKey));
		}
		String serverKey = resolveServerSkeletonTranslationKey(normalized);
		if (serverKey != null && hasServerTranslation.test(serverKey)) {
			return Optional.of(Component.translatable(serverKey));
		}
		return Optional.empty();
	}

	static String normalizeModelPath(String rawPath) {
		String s = rawPath.trim().toLowerCase(Locale.ROOT).replace('\\', '/');
		int colon = s.indexOf(':');
		if (colon >= 0) {
			s = s.substring(colon + 1);
		}
		while (s.startsWith("/")) {
			s = s.substring(1);
		}
		if (s.endsWith(".json")) {
			s = s.substring(0, s.length() - 5);
		} else if (s.endsWith(".png")) {
			s = s.substring(0, s.length() - 4);
		}
		return s;
	}

	private static void rebuildIndex(List<CustomItem> items) {
		Map<Identifier, Component> nextModels = new HashMap<>();
		Map<CustomModelKey, Component> nextCmd = new HashMap<>();
		for (CustomItem item : items) {
			indexCandidate(item.stack(), nextModels, nextCmd);
			for (ItemStack variant : item.variants()) {
				indexCandidate(variant, nextModels, nextCmd);
			}
		}
		byItemModel = Map.copyOf(nextModels);
		byCustomModelData = Map.copyOf(nextCmd);
		MODEL_PATH_CACHE.clear();
		DEAD_SKELETON_CACHE.clear();
		SKELETON_NAME_CACHE.clear();
		if (ModCompat.isXaeroMinimapLoaded()) {
			CatRealmRadarMobService.markDirty();
		}
	}

	public static boolean hasExplicitName(ItemStack stack) {
		return ItemStackUtils.hasExplicitName(stack);
	}

	private static void indexCandidate(
			@Nullable ItemStack stack,
			Map<Identifier, Component> models,
			Map<CustomModelKey, Component> cmds
	) {
		if (stack == null || stack.isEmpty()) {
			return;
		}
		if (!hasExplicitName(stack)) {
			return;
		}
		Component name = stack.getHoverName();
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			models.putIfAbsent(itemModel, name);
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			cmds.putIfAbsent(new CustomModelKey(stack.getItem(), cmd), name);
		}
	}
}
