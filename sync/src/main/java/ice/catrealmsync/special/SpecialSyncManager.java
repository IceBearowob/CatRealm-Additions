package ice.catrealmsync.special;

import cat.realm.gateway.api.CustomItem;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmsync.CatRealmSyncClient;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import ice.catrealmsync.mixin.CreativeModeTabAccessor;
import ice.catrealmsync.mixin.CreativeModeTabsAccessor;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTabOutput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Manages CatRealm custom items synced from CatrealmGateway and populates CatRealm creative tabs.
 */
public final class SpecialSyncManager {
	private static final Comparator<CustomItem> ITEM_ORDER = (a, b) -> {
		int cmp = Integer.compare(a.order(), b.order());
		return cmp != 0 ? cmp : a.key().compareTo(b.key());
	};

	private static boolean initialized;
	private static volatile Snapshot currentSnapshot = Snapshot.EMPTY;
	private static final EnumMap<SpecialTabCategory, CreativeModeTab> REGISTERED_TABS = new EnumMap<>(SpecialTabCategory.class);

	private SpecialSyncManager() {
	}

	public record Snapshot(
			List<CustomItem> allItems,
			Map<SpecialTabCategory, List<CustomItem>> byCategory,
			Map<ResourceKey<CreativeModeTab>, List<CustomItem>> ungroupedByVanillaTab,
			Map<ResourceKey<CreativeModeTab>, List<CustomItem>> byVanillaTab,
			int variantCount
	) {
		public static final Snapshot EMPTY = new Snapshot(List.of(), Map.of(), Map.of(), Map.of(), 0);

		public int itemCount() {
			return allItems.size();
		}

		public int activeCategoryCount() {
			int count = 0;
			for (List<CustomItem> items : byCategory.values()) {
				if (!items.isEmpty()) {
					count++;
				}
			}
			return count;
		}
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		for (SpecialTabCategory category : SpecialTabCategory.values()) {
			CreativeModeTab tab = FabricCreativeModeTab.builder()
					.title(category.displayName())
					.icon(() -> resolveCategoryIcon(category))
					.displayItems((parameters, output) -> populateCategoryTab(category, output))
					.build();
			Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, category.registryKey(), tab);
			REGISTERED_TABS.put(category, tab);
		}

		CreativeModeTabEvents.MODIFY_OUTPUT_ALL.register(SpecialSyncManager::onModifyVanillaTab);
		SyncGatewayBridge.setItemsHandlers(SpecialSyncManager::onItemsLoaded, SpecialSyncManager::onDisconnected);
	}

	public static Snapshot getSnapshot() {
		return currentSnapshot;
	}

	public static Snapshot buildSnapshot(@Nullable Collection<CustomItem> rawItems) {
		if (rawItems == null || rawItems.isEmpty()) {
			return Snapshot.EMPTY;
		}

		List<CustomItem> sorted = new ArrayList<>(rawItems);
		sorted.sort(ITEM_ORDER);

		EnumMap<SpecialTabCategory, List<CustomItem>> categoryBuckets = new EnumMap<>(SpecialTabCategory.class);
		Map<ResourceKey<CreativeModeTab>, List<CustomItem>> ungroupedVanillaBuckets = new HashMap<>();
		Map<ResourceKey<CreativeModeTab>, List<CustomItem>> allVanillaBuckets = new HashMap<>();
		int variants = 0;

		for (CustomItem item : sorted) {
			SpecialTabCategory category = SpecialTabCategory.fromGroup(item.group());
			ResourceKey<CreativeModeTab> vanillaTab = SpecialTabCategory.resolveVanillaTab(item.tab());

			if (category != null) {
				categoryBuckets.computeIfAbsent(category, ignored -> new ArrayList<>()).add(item);
			} else if (vanillaTab != null) {
				ungroupedVanillaBuckets.computeIfAbsent(vanillaTab, ignored -> new ArrayList<>()).add(item);
			}

			if (vanillaTab != null) {
				allVanillaBuckets.computeIfAbsent(vanillaTab, ignored -> new ArrayList<>()).add(item);
			}

			variants += item.variants().size();
		}

		Map<SpecialTabCategory, List<CustomItem>> immutableCategories = new EnumMap<>(SpecialTabCategory.class);
		for (Map.Entry<SpecialTabCategory, List<CustomItem>> entry : categoryBuckets.entrySet()) {
			immutableCategories.put(entry.getKey(), List.copyOf(entry.getValue()));
		}

		Map<ResourceKey<CreativeModeTab>, List<CustomItem>> immutableUngroupedVanilla = new HashMap<>();
		for (Map.Entry<ResourceKey<CreativeModeTab>, List<CustomItem>> entry : ungroupedVanillaBuckets.entrySet()) {
			immutableUngroupedVanilla.put(entry.getKey(), List.copyOf(entry.getValue()));
		}

		Map<ResourceKey<CreativeModeTab>, List<CustomItem>> immutableAllVanilla = new HashMap<>();
		for (Map.Entry<ResourceKey<CreativeModeTab>, List<CustomItem>> entry : allVanillaBuckets.entrySet()) {
			immutableAllVanilla.put(entry.getKey(), List.copyOf(entry.getValue()));
		}

		return new Snapshot(
				List.copyOf(sorted),
				Map.copyOf(immutableCategories),
				Map.copyOf(immutableUngroupedVanilla),
				Map.copyOf(immutableAllVanilla),
				variants
		);
	}

	private static void onItemsLoaded(List<CustomItem> items) {
		Snapshot next = buildSnapshot(items);
		currentSnapshot = next;
		CatRealmSyncClient.LOGGER.info(
				"[CRAdd] SpecialSync loaded {} items ({} variants) across {} CatRealm tabs.",
				next.itemCount(),
				next.variantCount(),
				next.activeCategoryCount()
		);
		scheduleCreativeTabRebuild();
	}

	private static void onDisconnected() {
		if (currentSnapshot.itemCount() == 0) {
			return;
		}
		currentSnapshot = Snapshot.EMPTY;
		scheduleCreativeTabRebuild();
	}

	private static void populateCategoryTab(SpecialTabCategory category, CreativeModeTab.Output output) {
		CatRealmSyncConfig.SpecialSyncConfig config = CatRealmSyncConfig.get().specialSync;
		if (!config.enabled || !config.addCatRealmTabs) {
			return;
		}
		List<CustomItem> items = currentSnapshot.byCategory().get(category);
		if (items == null || items.isEmpty()) {
			return;
		}

		Set<ItemStack> parentSeen = ItemStackLinkedSet.createTypeAndComponentsSet();
		Set<ItemStack> searchSeen = ItemStackLinkedSet.createTypeAndComponentsSet();
		emitItems(items, output, parentSeen, searchSeen);
	}

	private static void onModifyVanillaTab(CreativeModeTab tab, FabricCreativeModeTabOutput output) {
		CatRealmSyncConfig.SpecialSyncConfig config = CatRealmSyncConfig.get().specialSync;
		if (!config.enabled) {
			return;
		}

		ResourceKey<CreativeModeTab> tabKey = BuiltInRegistries.CREATIVE_MODE_TAB.getResourceKey(tab).orElse(null);
		if (tabKey == null) {
			return;
		}

		// Ungrouped CatRealm items (group == null) belong directly in their vanilla creative tab;
		// when addToVanillaTabs is enabled, grouped items are also mirrored into vanilla tabs.
		List<CustomItem> items = config.addToVanillaTabs
				? currentSnapshot.byVanillaTab().get(tabKey)
				: currentSnapshot.ungroupedByVanillaTab().get(tabKey);
		if (items == null || items.isEmpty()) {
			return;
		}

		Set<ItemStack> parentSeen = ItemStackLinkedSet.createTypeAndComponentsSet();
		parentSeen.addAll(output.getDisplayStacks());
		Set<ItemStack> searchSeen = ItemStackLinkedSet.createTypeAndComponentsSet();
		searchSeen.addAll(output.getSearchTabStacks());

		emitItems(items, output, parentSeen, searchSeen);
	}

	private static void emitItems(
			List<CustomItem> items,
			CreativeModeTab.Output output,
			Set<ItemStack> parentSeen,
			Set<ItemStack> searchSeen
	) {
		for (CustomItem item : items) {
			ItemStack mainStack = sanitizeForCreative(item.stack());
			if (mainStack != null) {
				boolean addParent = parentSeen.add(mainStack);
				boolean addSearch = searchSeen.add(mainStack);
				if (addParent && addSearch) {
					output.accept(mainStack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
				} else if (addParent) {
					output.accept(mainStack, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
				} else if (addSearch) {
					output.accept(mainStack, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);
				}
			}

			List<ItemStack> variants = item.variants();
			if (!variants.isEmpty()) {
				for (ItemStack variant : variants) {
					ItemStack sanitized = sanitizeForCreative(variant);
					if (sanitized != null && searchSeen.add(sanitized)) {
						output.accept(sanitized, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);
					}
				}
			}
		}
	}

	private static @Nullable ItemStack sanitizeForCreative(@Nullable ItemStack raw) {
		if (raw == null || raw.isEmpty()) {
			return null;
		}
		ItemStack copy = raw.copy();
		if (copy.getCount() != 1) {
			copy.setCount(1);
		}
		return copy;
	}

	public static void scheduleCreativeTabRebuild() {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> rebuildCreativeTabsOnClient(client));
	}

	private static ItemStack resolveCategoryIcon(SpecialTabCategory category) {
		Snapshot snapshot = currentSnapshot;
		List<CustomItem> categoryItems = snapshot.byCategory().get(category);

		for (String preferredKey : category.preferredIconKeys()) {
			ItemStack matched = findStackByKey(categoryItems, preferredKey);
			if (matched != null) {
				return matched;
			}
			matched = findStackByKey(snapshot.allItems(), preferredKey);
			if (matched != null) {
				return matched;
			}
		}

		if (categoryItems != null) {
			for (CustomItem item : categoryItems) {
				ItemStack candidate = sanitizeForCreative(item.stack());
				if (candidate != null) {
					return candidate;
				}
			}
		}

		return category.createFallbackIcon();
	}

	private static @Nullable ItemStack findStackByKey(@Nullable List<CustomItem> items, String key) {
		if (items == null || items.isEmpty()) {
			return null;
		}
		for (CustomItem item : items) {
			if (key.equalsIgnoreCase(item.key())) {
				ItemStack candidate = sanitizeForCreative(item.stack());
				if (candidate != null) {
					return candidate;
				}
			}
		}
		return null;
	}

	private static void rebuildCreativeTabsOnClient(Minecraft client) {
		for (CreativeModeTab tab : REGISTERED_TABS.values()) {
			((CreativeModeTabAccessor) tab).catrealmadditions$setIconItemStack(null);
		}
		CreativeModeTabsAccessor.catrealmadditions$setCachedParameters(null);

		ClientPacketListener connection = client.getConnection();
		LocalPlayer player = client.player;
		if (connection == null || player == null) {
			return;
		}

		FeatureFlagSet features = connection.enabledFeatures();
		boolean showOpTab = player.canUseGameMasterBlocks() && client.options.operatorItemsTab().get();
		boolean rebuilt = CreativeModeTabs.tryRebuildTabContents(features, showOpTab, connection.registryAccess());
		if (rebuilt) {
			List<ItemStack> searchItems = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
			connection.searchTrees().updateCreativeTooltips(connection.registryAccess(), searchItems);
			connection.searchTrees().updateCreativeTags(searchItems);
		}

		if (McScreenCompat.getScreen(client) instanceof CreativeModeInventoryScreen) {
			McScreenCompat.setScreen(client, new CreativeModeInventoryScreen(player, features, showOpTab));
		}
	}
}
