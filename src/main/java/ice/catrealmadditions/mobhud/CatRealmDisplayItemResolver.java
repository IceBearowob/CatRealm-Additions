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

/**
 * Resolves display names for world-placed {@link Display.ItemDisplay} entities that carry
 * CatRealm custom models without an explicit item/custom name (which Jade would otherwise show as "Paper").
 */
public final class CatRealmDisplayItemResolver {
	private record CustomModelKey(Item item, CustomModelData customModelData) {
	}

	private record KnownModelRule(String suffix, String translationKey) {
	}

	private static final String MANA_BALL_MODEL_SEGMENT = "magic_system/mana_ball";
	private static final String MANA_BALL_TRANSLATION_KEY = "jade.catrealm-additions.prop.mana_ball";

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
		String normalized = normalizeModelPath(rawPath);
		return normalized.equals(MANA_BALL_MODEL_SEGMENT)
				|| normalized.endsWith("/" + MANA_BALL_MODEL_SEGMENT)
				|| normalized.startsWith(MANA_BALL_MODEL_SEGMENT + "/")
				|| normalized.contains("/" + MANA_BALL_MODEL_SEGMENT + "/");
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
