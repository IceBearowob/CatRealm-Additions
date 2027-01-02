package ice.catrealmwiki.wiki;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomItem;
import ice.catrealmcore.util.ItemStackUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves hovered {@link ItemStack}s to CatRealm Wiki entries using Gateway custom item indices,
 * model path rules, and creature redirects (filled capture bottles & supported spawn eggs).
 * Returns empty for items that have no documented Wiki entry.
 */
public final class WikiItemResolver {
	public static final String SHINY_VARIANT_LABEL = "異色";

	private static final String CAPTURE_BOTTLE_MODEL_EXACT = "infinite_labyrinth/bottle";
	private static final String CAPTURE_BOTTLE_MODEL_PREFIX = "infinite_labyrinth/bottle/";
	private static final String CAPTURE_BOTTLE_KEY_PREFIX = "infinite_labyrinth.bottle";
	private static final String SHINY_SUFFIX = "_shiny";
	private static final String NEKODRAGON_EGG_MODEL_PREFIX = "nekodragon/spawn_egg_";
	private static final String NEKODRAGON_EGG_KEY_PREFIX = "nekodragon_spawn_egg_";
	private static final String EMERGENCY_EGG_MODEL_PREFIX = "emergency_task/spawn_egg_";
	private static final String EMERGENCY_EGG_KEY_PREFIX = "emergency_task_spawn_egg_";
	private static final String BOSS_TRIAL_EGG_MODEL_PREFIX = "boss_trial/spawn_egg_";
	private static final String BOSS_TRIAL_EGG_KEY_PREFIX = "boss_trial_spawn_egg_";

	private static final Map<String, String> BOSS_TRIAL_SPAWN_EGG_TARGETS = Map.ofEntries(
			Map.entry("warlord", "boss_trial.banner_warlord"),
			Map.entry("banner_warlord", "boss_trial.banner_warlord"),
			Map.entry("axeman", "boss_trial.banner_warlord"),
			Map.entry("crossbowman", "boss_trial.banner_warlord"),
			Map.entry("banner", "boss_trial.banner_warlord"),
			Map.entry("grand_banner", "boss_trial.banner_warlord"),
			Map.entry("spear", "boss_trial.banner_warlord"),
			Map.entry("mage", "boss_trial.tri_mage"),
			Map.entry("tri_mage", "boss_trial.tri_mage"),
			Map.entry("envoy_fire", "boss_trial.tri_mage"),
			Map.entry("envoy_frost", "boss_trial.tri_mage"),
			Map.entry("envoy_wind", "boss_trial.tri_mage"),
			Map.entry("colossus", "boss_trial.crystal_colossus"),
			Map.entry("crystal_colossus", "boss_trial.crystal_colossus")
	);

	public record ResolvedTarget(WikiData.ResolvedEntry entry, @Nullable String preferredVariant) {
		public static ResolvedTarget of(WikiData.ResolvedEntry entry) {
			return new ResolvedTarget(entry, null);
		}
	}

	private record CustomModelKey(Item item, CustomModelData customModelData) {
	}

	record GatewaySnapshot(
			Map<Identifier, String> byItemModel,
			Map<CustomModelKey, String> byCustomModelData,
			Map<String, String> byNormalizedName,
			Map<String, ItemStack> displayStackByKey
	) {
		static final GatewaySnapshot EMPTY = new GatewaySnapshot(Map.of(), Map.of(), Map.of(), Map.of());
	}

	private static boolean initialized;
	private static volatile GatewaySnapshot gatewaySnapshot = GatewaySnapshot.EMPTY;

	private WikiItemResolver() {
	}

	static GatewaySnapshot currentGatewaySnapshot() {
		return gatewaySnapshot;
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		// Passively observe Gateway items (works even when official special_sync / MyCompass is installed).
		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.items().onLoaded(() -> rebuildGatewayIndex(gateway.items().all()));
		gateway.onClosed(WikiItemResolver::clearGatewayIndex);
		List<CustomItem> existing = gateway.items().all();
		if (!existing.isEmpty()) {
			rebuildGatewayIndex(existing);
		}
	}

	public static void clearGatewayIndex() {
		gatewaySnapshot = GatewaySnapshot.EMPTY;
	}

	public static ItemStack getDisplayStack(@Nullable String itemKey) {
		ItemStack stack = getDisplayStackView(itemKey);
		return !stack.isEmpty() ? stack.copy() : ItemStack.EMPTY;
	}

	/**
	 * Returns the cached read-only {@link ItemStack} without copying for per-frame UI rendering.
	 * Callers must never mutate the returned stack.
	 */
	public static ItemStack getDisplayStackView(@Nullable String itemKey) {
		if (itemKey == null || itemKey.isBlank()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = gatewaySnapshot.displayStackByKey().get(itemKey.trim().toLowerCase(Locale.ROOT));
		return stack != null && !stack.isEmpty() ? stack : ItemStack.EMPTY;
	}

	public static Optional<WikiData.ResolvedEntry> resolve(@Nullable ItemStack stack) {
		return resolveTarget(stack).map(ResolvedTarget::entry);
	}

	public static Optional<ResolvedTarget> resolveTarget(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return Optional.empty();
		}
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		if (index.isEmpty()) {
			return Optional.empty();
		}
		GatewaySnapshot snapshot = gatewaySnapshot;

		// 0a. Creature redirects via ITEM_MODEL (filled capture bottles & supported spawn eggs)
		// Runs before Gateway byItemModel so bottle variants do not hijack filled bottles back to the empty bottle doc.
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		String normalizedItemModel = itemModel != null ? normalizeModelPath(itemModel.getPath()) : "";
		if (!normalizedItemModel.isEmpty()) {
			ResolvedTarget creatureByModel = resolveCreatureTargetByModelPath(normalizedItemModel, index);
			if (creatureByModel != null) {
				if (creatureByModel.preferredVariant() == null
						&& isCaptureBottleModelPath(normalizedItemModel)
						&& isShinyInCustomData(stack)) {
					return Optional.of(new ResolvedTarget(creatureByModel.entry(), SHINY_VARIANT_LABEL));
				}
				return Optional.of(creatureByModel);
			}
		}

		// 0b. Creature redirects via CUSTOM_DATA PublicBukkitValues (Creature/Shiny or spawn egg UniqueKey)
		ResolvedTarget creatureByCustomData = resolveCreatureTargetFromCustomData(stack, normalizedItemModel, index);
		if (creatureByCustomData != null) {
			return Optional.of(creatureByCustomData);
		}

		// 1. ITEM_MODEL exact Gateway match, then path-based rule / model alias
		if (itemModel != null) {
			String gatewayKey = snapshot.byItemModel().get(itemModel);
			ResolvedTarget creatureByGatewayKey = resolveCreatureTargetByUniqueKey(
					gatewayKey, null, false, normalizedItemModel, index
			);
			if (creatureByGatewayKey != null) {
				return Optional.of(creatureByGatewayKey);
			}
			WikiData.ResolvedEntry match = resolveKeyOrModelPath(gatewayKey, itemModel.getPath(), index);
			if (match != null) {
				return Optional.of(ResolvedTarget.of(match));
			}
		}

		// 2. CUSTOM_MODEL_DATA creature redirect, Gateway match, then string model path entries
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			for (String str : cmd.strings()) {
				ResolvedTarget creatureFromCmd = resolveCreatureTargetByModelPath(str, index);
				if (creatureFromCmd != null) {
					return Optional.of(creatureFromCmd);
				}
			}
			String cmdGatewayKey = snapshot.byCustomModelData().get(new CustomModelKey(stack.getItem(), cmd));
			ResolvedTarget creatureFromCmdKey = resolveCreatureTargetByUniqueKey(
					cmdGatewayKey, null, false, normalizedItemModel, index
			);
			if (creatureFromCmdKey != null) {
				return Optional.of(creatureFromCmdKey);
			}
			WikiData.ResolvedEntry direct = index.resolveByKey(cmdGatewayKey);
			if (direct != null) {
				return Optional.of(ResolvedTarget.of(direct));
			}
			for (String str : cmd.strings()) {
				WikiData.ResolvedEntry fromPath = resolveByModelPath(str, index);
				if (fromPath != null) {
					return Optional.of(ResolvedTarget.of(fromPath));
				}
			}
		}

		// 3. Explicit display name fallback (strips dynamic star suffixes like "星界羅盤 ★★★★★")
		if (ItemStackUtils.hasExplicitName(stack)) {
			String normalizedName = normalizeDisplayName(stack.getHoverName().getString());
			if (!normalizedName.isEmpty()) {
				WikiData.ResolvedEntry gatewayByName = index.resolveByKey(snapshot.byNormalizedName().get(normalizedName));
				if (gatewayByName != null) {
					return Optional.of(ResolvedTarget.of(gatewayByName));
				}
				// O(1) fallback across all Wiki weapons and items (works offline or before Gateway items sync)
				WikiData.ResolvedEntry wikiByName = index.resolveByNormalizedName(normalizedName);
				if (wikiByName != null) {
					return Optional.of(ResolvedTarget.of(wikiByName));
				}
			}
		}

		return Optional.empty();
	}

	public static @Nullable ResolvedTarget resolveCreatureTargetByModelPath(
			@Nullable String rawModelPath,
			WikiData.WikiIndex index
	) {
		String normalized = normalizeModelPath(rawModelPath);
		if (normalized.isEmpty()) {
			return null;
		}
		if (normalized.startsWith(CAPTURE_BOTTLE_MODEL_PREFIX)) {
			return resolveFilledCaptureBottleSlug(
					normalized.substring(CAPTURE_BOTTLE_MODEL_PREFIX.length()),
					false,
					index
			);
		}
		if (normalized.startsWith(NEKODRAGON_EGG_MODEL_PREFIX)) {
			return resolveNekodragonEggSlug(normalized.substring(NEKODRAGON_EGG_MODEL_PREFIX.length()), index);
		}
		if (normalized.startsWith(EMERGENCY_EGG_MODEL_PREFIX)) {
			return resolveEmergencyEggSlug(normalized.substring(EMERGENCY_EGG_MODEL_PREFIX.length()), index);
		}
		if (normalized.startsWith(BOSS_TRIAL_EGG_MODEL_PREFIX)) {
			return resolveBossTrialEggSlug(normalized.substring(BOSS_TRIAL_EGG_MODEL_PREFIX.length()), index);
		}
		return null;
	}

	public static @Nullable ResolvedTarget resolveCreatureTargetByUniqueKey(
			@Nullable String rawUniqueKey,
			@Nullable String rawCreatureTag,
			boolean shinyTag,
			@Nullable String normalizedModelPath,
			WikiData.WikiIndex index
	) {
		String uniqueKey = rawUniqueKey != null ? rawUniqueKey.trim().toLowerCase(Locale.ROOT) : "";
		String creatureTag = rawCreatureTag != null ? rawCreatureTag.trim().toLowerCase(Locale.ROOT) : "";

		if (!creatureTag.isEmpty()
				&& (uniqueKey.startsWith(CAPTURE_BOTTLE_KEY_PREFIX) || isCaptureBottleModelPath(normalizedModelPath))) {
			ResolvedTarget bottleTarget = resolveFilledCaptureBottleSlug(creatureTag, shinyTag, index);
			if (bottleTarget != null) {
				return bottleTarget;
			}
		}

		if (uniqueKey.startsWith(NEKODRAGON_EGG_KEY_PREFIX)) {
			return resolveNekodragonEggSlug(uniqueKey.substring(NEKODRAGON_EGG_KEY_PREFIX.length()), index);
		}
		if (uniqueKey.startsWith(EMERGENCY_EGG_KEY_PREFIX)) {
			return resolveEmergencyEggSlug(uniqueKey.substring(EMERGENCY_EGG_KEY_PREFIX.length()), index);
		}
		if (uniqueKey.startsWith(BOSS_TRIAL_EGG_KEY_PREFIX)) {
			return resolveBossTrialEggSlug(uniqueKey.substring(BOSS_TRIAL_EGG_KEY_PREFIX.length()), index);
		}
		return null;
	}

	private static @Nullable ResolvedTarget resolveCreatureTargetFromCustomData(
			ItemStack stack,
			String normalizedModelPath,
			WikiData.WikiIndex index
	) {
		CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
		if (customData == null || customData.isEmpty()) {
			return null;
		}
		CompoundTag pbv = customData.copyTag().getCompoundOrEmpty("PublicBukkitValues");
		if (pbv.isEmpty()) {
			return null;
		}
		String uniqueKey = pbv.getStringOr("UniqueKey", "");
		String creature = pbv.getStringOr("Creature", "");
		boolean shiny = pbv.getBooleanOr("Shiny", false) || pbv.getByteOr("Shiny", (byte) 0) != 0;
		return resolveCreatureTargetByUniqueKey(uniqueKey, creature, shiny, normalizedModelPath, index);
	}

	private static boolean isShinyInCustomData(ItemStack stack) {
		CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
		if (customData == null || customData.isEmpty()) {
			return false;
		}
		CompoundTag pbv = customData.copyTag().getCompoundOrEmpty("PublicBukkitValues");
		return !pbv.isEmpty() && (pbv.getBooleanOr("Shiny", false) || pbv.getByteOr("Shiny", (byte) 0) != 0);
	}

	private static boolean isCaptureBottleModelPath(@Nullable String normalizedModelPath) {
		return normalizedModelPath != null
				&& (normalizedModelPath.equals(CAPTURE_BOTTLE_MODEL_EXACT)
				|| normalizedModelPath.startsWith(CAPTURE_BOTTLE_MODEL_PREFIX));
	}

	private static @Nullable ResolvedTarget resolveFilledCaptureBottleSlug(
			String rawSlug,
			boolean shinyFromTag,
			WikiData.WikiIndex index
	) {
		String slug = rawSlug.trim().toLowerCase(Locale.ROOT);
		if (slug.isEmpty() || slug.contains("/")) {
			return null;
		}
		boolean shiny = shinyFromTag;
		if (slug.endsWith(SHINY_SUFFIX) && slug.length() > SHINY_SUFFIX.length()) {
			shiny = true;
			slug = slug.substring(0, slug.length() - SHINY_SUFFIX.length());
		}
		WikiData.ResolvedEntry creature = index.resolveCreatureByKey("labyrinth.friendly." + slug);
		if (creature == null) {
			return null;
		}
		return new ResolvedTarget(creature, shiny ? SHINY_VARIANT_LABEL : null);
	}

	private static @Nullable ResolvedTarget resolveNekodragonEggSlug(String rawSlug, WikiData.WikiIndex index) {
		String slug = rawSlug.trim().toLowerCase(Locale.ROOT);
		if (slug.isEmpty() || slug.contains("/")) {
			return null;
		}
		WikiData.ResolvedEntry creature = index.resolveCreatureByKey("creature.nekodragon." + slug);
		return creature != null ? ResolvedTarget.of(creature) : null;
	}

	private static @Nullable ResolvedTarget resolveEmergencyEggSlug(String rawSlug, WikiData.WikiIndex index) {
		String slug = rawSlug.trim().toLowerCase(Locale.ROOT);
		if (slug.isEmpty() || slug.contains("/")) {
			return null;
		}
		WikiData.ResolvedEntry creature = index.resolveCreatureByKey("emergency_task." + slug);
		return creature != null ? ResolvedTarget.of(creature) : null;
	}

	private static @Nullable ResolvedTarget resolveBossTrialEggSlug(String rawSlug, WikiData.WikiIndex index) {
		String slug = rawSlug.trim().toLowerCase(Locale.ROOT);
		if (slug.isEmpty() || slug.contains("/")) {
			return null;
		}
		String creatureKey = BOSS_TRIAL_SPAWN_EGG_TARGETS.getOrDefault(slug, "boss_trial." + slug);
		WikiData.ResolvedEntry creature = index.resolveCreatureByKey(creatureKey);
		return creature != null ? ResolvedTarget.of(creature) : null;
	}

	private static WikiData.@Nullable ResolvedEntry resolveKeyOrModelPath(
			@Nullable String gatewayKey,
			String rawModelPath,
			WikiData.WikiIndex index
	) {
		WikiData.ResolvedEntry byKey = index.resolveByKey(gatewayKey);
		if (byKey != null) {
			return byKey;
		}
		return resolveByModelPath(rawModelPath, index);
	}

	public static WikiData.@Nullable ResolvedEntry resolveByModelPath(@Nullable String rawModelPath, WikiData.WikiIndex index) {
		String normalized = normalizeModelPath(rawModelPath);
		if (normalized.isEmpty()) {
			return null;
		}

		// Direct magic weapon / mana orb model paths (works offline or before Gateway sync)
		String derivedKey = deriveItemKeyFromModelPath(normalized);
		if (derivedKey != null) {
			WikiData.ResolvedEntry derived = index.resolveByKey(derivedKey);
			if (derived != null) {
				return derived;
			}
		}

		// Wiki model alias table (e.g. nekodragon/whistle_fire -> wiki.nekodragon_whistle)
		Map<String, String> modelAliases = index.modelAliases();
		String aliasKey = modelAliases.get(normalized);
		if (aliasKey != null) {
			return index.resolveByKey(aliasKey);
		}
		int slash = normalized.indexOf('/');
		while (slash >= 0 && slash + 1 < normalized.length()) {
			aliasKey = modelAliases.get(normalized.substring(slash + 1));
			if (aliasKey != null) {
				return index.resolveByKey(aliasKey);
			}
			slash = normalized.indexOf('/', slash + 1);
		}
		return null;
	}

	public static @Nullable String deriveItemKeyFromModelPath(String normalizedPath) {
		String p = stripCustomPrefix(normalizedPath);
		if (p.startsWith("magic_system/weapon/")) {
			String slug = p.substring("magic_system/weapon/".length());
			if (!slug.isEmpty() && !slug.contains("/")) {
				return "magic_system.weapon." + slug;
			}
		}
		if (p.startsWith("magic_system/orb/")) {
			String slug = p.substring("magic_system/orb/".length());
			if (!slug.isEmpty() && !slug.contains("/")) {
				return "magic_system.orb." + slug;
			}
		}
		return null;
	}

	public static String normalizeModelPath(@Nullable String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return "";
		}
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
		return stripCustomPrefix(s);
	}

	private static String stripCustomPrefix(String path) {
		if (path.startsWith("item/custom/")) {
			return path.substring("item/custom/".length());
		}
		if (path.startsWith("block/custom/")) {
			return path.substring("block/custom/".length());
		}
		if (path.startsWith("custom/")) {
			return path.substring("custom/".length());
		}
		return path;
	}

	public static String normalizeDisplayName(@Nullable String rawName) {
		if (rawName == null || rawName.isBlank()) {
			return "";
		}
		// Strip trailing Minecraft star badges like "星界羅盤 ★★★★★" or "火焰魔力水晶 ★★★"
		String s = rawName.trim();
		int end = s.length();
		while (end > 0) {
			char c = s.charAt(end - 1);
			if (c == '★' || c == '☆' || Character.isWhitespace(c)) {
				end--;
			} else {
				break;
			}
		}
		return s.substring(0, end).trim().toLowerCase(Locale.ROOT);
	}

	private static void rebuildGatewayIndex(List<CustomItem> items) {
		Map<Identifier, String> nextModels = new HashMap<>();
		Map<CustomModelKey, String> nextCmd = new HashMap<>();
		Map<String, String> nextNames = new HashMap<>();
		Map<String, ItemStack> nextStacks = new HashMap<>();
		for (CustomItem item : items) {
			String key = item.key();
			if (key == null || key.isBlank()) {
				continue;
			}
			String normalizedKey = key.trim().toLowerCase(Locale.ROOT);
			ItemStack mainStack = item.stack();
			if (mainStack != null && !mainStack.isEmpty()) {
				nextStacks.putIfAbsent(normalizedKey, mainStack.copy());
			}
			indexStack(mainStack, normalizedKey, nextModels, nextCmd, nextNames);
			for (ItemStack variant : item.variants()) {
				indexStack(variant, normalizedKey, nextModels, nextCmd, nextNames);
			}
		}
		gatewaySnapshot = new GatewaySnapshot(
				Map.copyOf(nextModels),
				Map.copyOf(nextCmd),
				Map.copyOf(nextNames),
				Map.copyOf(nextStacks)
		);
	}

	private static void indexStack(
			@Nullable ItemStack stack,
			String itemKey,
			Map<Identifier, String> models,
			Map<CustomModelKey, String> cmds,
			Map<String, String> names
	) {
		if (stack == null || stack.isEmpty()) {
			return;
		}
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			models.putIfAbsent(itemModel, itemKey);
		}
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			cmds.putIfAbsent(new CustomModelKey(stack.getItem(), cmd), itemKey);
		}
		if (ItemStackUtils.hasExplicitName(stack)) {
			String name = normalizeDisplayName(stack.getHoverName().getString());
			if (!name.isEmpty()) {
				names.putIfAbsent(name, itemKey);
			}
		}
	}
}
