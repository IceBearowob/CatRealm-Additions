package ice.catrealmsync.special;

import ice.catrealmsync.CatRealmSyncClient;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * CatRealm exclusive creative mode tab categories mapped from CustomItem.group(),
 * ordered to match CatRealm's official creative tab layout with dynamic custom item icons.
 */
public enum SpecialTabCategory {
	DECORATIONS(
			"decorations",
			"catrealm_decorations",
			"itemGroup.catrealm-sync.decorations",
			List.of("style.cat_ear.white", "style.cat_ear.pink", "style.cat_ear.black"),
			() -> Items.LANTERN
	),
	FURNITURE(
			"furniture",
			"catrealm_furniture",
			"itemGroup.catrealm-sync.furniture",
			List.of("furniture.cat_tree", "furniture.cat_bed", "furniture.cat_feeder"),
			() -> Items.OAK_STAIRS
	),
	RELICS(
			"relics",
			"catrealm_relics",
			"itemGroup.catrealm-sync.relics",
			List.of(
					"infinite_labyrinth.relic.library.grand_tome",
					"infinite_labyrinth.relic.library.bitten_book",
					"infinite_labyrinth.relic.library.scroll_pile"
			),
			() -> Items.TOTEM_OF_UNDYING
	),
	PLUSHES(
			"plushes",
			"catrealm_plushes",
			"itemGroup.catrealm-sync.plushes",
			List.of("plush.cat", "plush.system_cat"),
			() -> Items.CAT_SPAWN_EGG
	),
	MAGIC(
			"magic",
			"catrealm_magic",
			"itemGroup.catrealm-sync.magic",
			List.of(
					"magic_system.weapon.omni_codex",
					"magic_system.weapon.deepwinter_codex",
					"magic_system.mana_bottle"
			),
			() -> Items.ENCHANTED_BOOK
	),
	SEAFOOD(
			"seafood",
			"catrealm_seafood",
			"itemGroup.catrealm-sync.seafood",
			List.of("leisure_fishing.creature_lobster", "leisure_fishing.cooked_lobster"),
			() -> Items.TROPICAL_FISH
	),
	MODE_ITEMS(
			"mode_items",
			"catrealm_mode_items",
			"itemGroup.catrealm-sync.mode_items",
			List.of(
					"infinite_labyrinth.key.rare",
					"infinite_labyrinth.key.legendary",
					"infinite_labyrinth.key.mythic"
			),
			() -> Items.NETHER_STAR
	),
	MECHANISMS(
			"mechanisms",
			"catrealm_mechanisms",
			"itemGroup.catrealm-sync.mechanisms",
			List.of("command_proxy", "power_enable_alarm", "arrow_block"),
			() -> Items.REDSTONE
	),
	SEASON_WEAPONS(
			"season_weapons",
			"catrealm_season_weapons",
			"itemGroup.catrealm-sync.season_weapons",
			List.of("season.1.sword", "season.2.sword", "season.3.sword"),
			() -> Items.NETHERITE_SWORD
	);

	private static final Map<String, ResourceKey<CreativeModeTab>> VANILLA_TABS = Map.ofEntries(
			Map.entry("building_blocks", CreativeModeTabs.BUILDING_BLOCKS),
			Map.entry("colored_blocks", CreativeModeTabs.COLORED_BLOCKS),
			Map.entry("natural_blocks", CreativeModeTabs.NATURAL_BLOCKS),
			Map.entry("functional_blocks", CreativeModeTabs.FUNCTIONAL_BLOCKS),
			Map.entry("redstone_blocks", CreativeModeTabs.REDSTONE_BLOCKS),
			Map.entry("tools_and_utilities", CreativeModeTabs.TOOLS_AND_UTILITIES),
			Map.entry("combat", CreativeModeTabs.COMBAT),
			Map.entry("food_and_drinks", CreativeModeTabs.FOOD_AND_DRINKS),
			Map.entry("ingredients", CreativeModeTabs.INGREDIENTS),
			Map.entry("spawn_eggs", CreativeModeTabs.SPAWN_EGGS),
			Map.entry("op_blocks", CreativeModeTabs.OP_BLOCKS)
	);

	private final String groupKey;
	private final String tabPath;
	private final String translationKey;
	private final List<String> preferredIconKeys;
	private final Supplier<Item> fallbackIconSupplier;
	private final ResourceKey<CreativeModeTab> registryKey;

	SpecialTabCategory(
			String groupKey,
			String tabPath,
			String translationKey,
			List<String> preferredIconKeys,
			Supplier<Item> fallbackIconSupplier
	) {
		this.groupKey = groupKey;
		this.tabPath = tabPath;
		this.translationKey = translationKey;
		this.preferredIconKeys = preferredIconKeys;
		this.fallbackIconSupplier = fallbackIconSupplier;
		this.registryKey = ResourceKey.create(
				Registries.CREATIVE_MODE_TAB,
				Identifier.fromNamespaceAndPath(CatRealmSyncClient.MOD_ID, tabPath)
		);
	}

	public String groupKey() {
		return groupKey;
	}

	public String tabPath() {
		return tabPath;
	}

	public List<String> preferredIconKeys() {
		return preferredIconKeys;
	}

	public ResourceKey<CreativeModeTab> registryKey() {
		return registryKey;
	}

	public Component displayName() {
		return Component.translatable(translationKey);
	}

	public ItemStack createFallbackIcon() {
		return new ItemStack(fallbackIconSupplier.get());
	}

	public static @Nullable SpecialTabCategory fromGroup(@Nullable String rawGroup) {
		if (rawGroup == null || rawGroup.isBlank()) {
			return null;
		}
		String normalized = rawGroup.trim().toLowerCase(Locale.ROOT);
		for (SpecialTabCategory category : values()) {
			if (normalized.equals(category.groupKey)) {
				return category;
			}
		}
		return null;
	}

	public static @Nullable ResourceKey<CreativeModeTab> resolveVanillaTab(@Nullable String rawTab) {
		if (rawTab == null || rawTab.isBlank()) {
			return null;
		}
		return VANILLA_TABS.get(rawTab.trim().toLowerCase(Locale.ROOT));
	}
}
