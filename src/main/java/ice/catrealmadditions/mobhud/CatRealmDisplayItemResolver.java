package ice.catrealmadditions.mobhud;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves display names for world-placed {@link Display.ItemDisplay} entities that carry
 * CatRealm custom models without an explicit item/custom name (which Jade would otherwise show as "Paper").
 */
public final class CatRealmDisplayItemResolver {
	public enum SpellEffectCategory {
		NONE,
		MAGIC_SUMMON,
		MAGIC_ENTITY
	}

	private record CustomModelKey(Item item, CustomModelData customModelData) {
	}

	private record KnownModelRule(String suffix, String translationKey) {
	}

	private static final String MANA_BALL_MODEL_SEGMENT = "magic_system/mana_ball";
	private static final String MANA_BALL_TRANSLATION_KEY = "jade.catrealm-additions.prop.mana_ball";
	private static final String MAGIC_FX_MODEL_SEGMENT = "magic_fx";
	private static final String SPELL_FX_MODEL_SEGMENT = "spell_fx";
	private static final String SPELL_SUMMON_MODEL_SEGMENT = "spell_fx/a";
	private static final String SPELL_ENTITY_MODEL_SEGMENT = "spell_fx/b";
	private static final List<String> VISUAL_EFFECT_SEGMENTS = List.of(
			MAGIC_FX_MODEL_SEGMENT, SPELL_FX_MODEL_SEGMENT, "battle_fx", "emergency_fx", "boss_trial_fx"
	);
	public static final String MAGIC_CIRCLE_TRANSLATION_KEY = "jade.catrealm-additions.prop.magic_circle";
	public static final String MAGIC_ENTITY_TRANSLATION_KEY = "jade.catrealm-additions.prop.magic_entity";
	public static final String MAGIC_SUMMON_TRANSLATION_KEY = "jade.catrealm-additions.prop.magic_summon";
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
			new KnownModelRule("infinite_labyrinth/pad_dormant", "jade.catrealm-additions.prop.labyrinth_pad_dormant"),
			new KnownModelRule("infinite_labyrinth/pad_climb", "jade.catrealm-additions.prop.labyrinth_pad_climb"),
			new KnownModelRule("infinite_labyrinth/pad_extract", "jade.catrealm-additions.prop.labyrinth_pad_extract"),
			new KnownModelRule("infinite_labyrinth/prop/pot", "jade.catrealm-additions.prop.labyrinth_pot"),
			new KnownModelRule("infinite_labyrinth/prop/remains", "jade.catrealm-additions.prop.labyrinth_remains"),
			new KnownModelRule("infinite_labyrinth/prop/fountain_dry", "jade.catrealm-additions.prop.labyrinth_fountain_dry"),
			new KnownModelRule("infinite_labyrinth/prop/fountain", "jade.catrealm-additions.prop.labyrinth_fountain"),
			new KnownModelRule("armageddon_war/crystal", "jade.catrealm-additions.prop.armageddon_crystal")
	);

	private static boolean initialized;
	private static volatile Map<Identifier, Component> byItemModel = Map.of();
	private static volatile Map<CustomModelKey, Component> byCustomModelData = Map.of();

	private CatRealmDisplayItemResolver() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		// Passively index Gateway items whenever loaded (works even when official special_sync is installed).
		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.items().onLoaded(() -> rebuildIndex(gateway.items().all()));
		gateway.onClosed(CatRealmDisplayItemResolver::clear);
	}

	public static void clear() {
		byItemModel = Map.of();
		byCustomModelData = Map.of();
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
		return hasPathSegment(normalizeModelPath(rawPath), MANA_BALL_MODEL_SEGMENT);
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
		String normalized = normalizeModelPath(rawPath);
		for (String segment : VISUAL_EFFECT_SEGMENTS) {
			if (hasPathSegment(normalized, segment)) {
				return true;
			}
		}
		return false;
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
		String normalized = normalizeModelPath(rawPath);
		if (!hasPathSegment(normalized, MAGIC_FX_MODEL_SEGMENT)) {
			return -1;
		}
		String leaf = modelLeaf(normalized);
		if ((leaf.equals("sigil") || leaf.startsWith("sigil_")) && !leaf.equals("sigil_fill")) {
			return 0;
		}
		if (leaf.equals("disc") || leaf.startsWith("disc_")) {
			return 1;
		}
		if (leaf.equals("ring") || leaf.startsWith("ring_")
				|| leaf.equals("rune") || leaf.startsWith("rune_")) {
			return 2;
		}
		return -1;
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
		String normalized = normalizeModelPath(rawPath);
		String leaf = modelLeaf(normalized);
		String stem = stripTrailingDigits(leaf);
		if (hasPathSegment(normalized, MAGIC_FX_MODEL_SEGMENT)) {
			if (MAGIC_FX_SUMMON_MODELS.contains(leaf)) {
				return SpellEffectCategory.MAGIC_SUMMON;
			}
			if (MAGIC_FX_ENTITY_STEMS.contains(leaf)
					|| MAGIC_FX_ENTITY_STEMS.contains(stem)
					|| leaf.startsWith("funnel_")) {
				return SpellEffectCategory.MAGIC_ENTITY;
			}
			return SpellEffectCategory.NONE;
		}
		if (hasPathSegment(normalized, SPELL_SUMMON_MODEL_SEGMENT)) {
			return (SPELL_A_SUMMON_BODIES.contains(leaf) || SPELL_A_SUMMON_PARTS.contains(leaf))
					? SpellEffectCategory.MAGIC_SUMMON
					: SpellEffectCategory.NONE;
		}
		if (hasPathSegment(normalized, SPELL_ENTITY_MODEL_SEGMENT)) {
			return SPELL_B_ENTITY_STEMS.contains(stem)
					? SpellEffectCategory.MAGIC_ENTITY
					: SpellEffectCategory.NONE;
		}
		return SpellEffectCategory.NONE;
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
		if (itemModel != null && hasPathSegment(normalizeModelPath(itemModel.getPath()), SPELL_SUMMON_MODEL_SEGMENT)) {
			return spellEffectModelPartPriority(itemModel.getPath());
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String entry : cmd.strings()) {
				if (hasPathSegment(normalizeModelPath(entry), SPELL_SUMMON_MODEL_SEGMENT)) {
					return spellEffectModelPartPriority(entry);
				}
			}
		}
		return 0;
	}

	static int spellEffectModelPartPriority(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return 1;
		}
		return SPELL_A_SUMMON_PARTS.contains(modelLeaf(normalizeModelPath(rawPath))) ? 1 : 0;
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
		return value.substring(0, end);
	}

	private static boolean hasPathSegment(String normalized, String segment) {
		return normalized.equals(segment)
				|| normalized.endsWith("/" + segment)
				|| normalized.startsWith(segment + "/")
				|| normalized.contains("/" + segment + "/");
	}

	public static Optional<Component> resolveKnownModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return Optional.empty();
		}
		if (isManaBallModelPath(rawPath)) {
			return Optional.of(Component.translatable(MANA_BALL_TRANSLATION_KEY));
		}
		String normalized = normalizeModelPath(rawPath);
		for (KnownModelRule rule : KNOWN_MODEL_RULES) {
			if (normalized.equals(rule.suffix()) || normalized.endsWith("/" + rule.suffix())) {
				return Optional.of(Component.translatable(rule.translationKey()));
			}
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
	}

	public static boolean hasExplicitName(ItemStack stack) {
		if (stack.has(DataComponents.CUSTOM_NAME)) {
			return true;
		}
		Component currentItemName = stack.get(DataComponents.ITEM_NAME);
		Component defaultItemName = stack.getItem().components().get(DataComponents.ITEM_NAME);
		return !Objects.equals(currentItemName, defaultItemName);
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
