package ice.catrealmwiki.wiki;

import ice.catrealmcore.compat.McScreenCompat;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Catalog data model, category grouping, and filtering logic for the unified Master-Detail
 * {@link CatRealmWikiScreen}. Retained as a lightweight forwarding {@link Screen} for callers
 * that construct it directly.
 */
public final class CatRealmWikiIndexScreen extends Screen {
	static final String OTHER_SMALL_ITEMS_KEY = "__other_small_items__";
	static final int SMALL_ITEM_GROUP_THRESHOLD = 2;

	public enum Tab {
		CREATURES,
		WEAPONS,
		ITEMS,
		ALL
	}

	record CatalogEntry(
			Tab kind,
			String key,
			String title,
			String subtitle,
			String badge,
			int accentArgb,
			String subCategory,
			String rawSubCategory,
			String rarity,
			List<String> elements,
			String searchBlob,
			WikiData.ResolvedEntry resolved
	) {
	}

	record CategoryOption(String key, String label, int count, int accentArgb) {
	}

	private static final List<String[]> CREATURE_CATEGORIES = List.of(
			new String[]{"boss_trial", "gui.catrealm-wiki.wiki.index.subfilter.boss_trial"},
			new String[]{"emergency_task", "gui.catrealm-wiki.wiki.index.subfilter.emergency_task"},
			new String[]{"labyrinth_boss", "gui.catrealm-wiki.wiki.index.subfilter.labyrinth_boss"},
			new String[]{"labyrinth_hostile", "gui.catrealm-wiki.wiki.index.subfilter.labyrinth_hostile"},
			new String[]{"labyrinth_friendly", "gui.catrealm-wiki.wiki.index.subfilter.labyrinth_friendly"},
			new String[]{"fishing", "gui.catrealm-wiki.wiki.index.subfilter.fishing"},
			new String[]{"other", "gui.catrealm-wiki.wiki.index.subfilter.other"}
	);

	private final @Nullable Screen parent;
	private final Tab initialTab;
	private final String initialQuery;

	public CatRealmWikiIndexScreen(@Nullable Screen parent) {
		this(parent, Tab.CREATURES, "");
	}

	public CatRealmWikiIndexScreen(@Nullable Screen parent, Tab initialTab, @Nullable String initialQuery) {
		super(Component.translatable("gui.catrealm-wiki.wiki.index.title"));
		this.parent = parent;
		this.initialTab = initialTab;
		this.initialQuery = initialQuery != null ? initialQuery.trim() : "";
	}

	@Override
	protected void init() {
		if (this.minecraft != null) {
			McScreenCompat.setScreen(this.minecraft, CatRealmWikiScreen.forCatalog(this.parent, this.initialTab, this.initialQuery));
		}
	}

	public static Tab defaultTabFor(WikiData.ResolvedEntry entry) {
		if (entry.isCreature()) {
			return Tab.CREATURES;
		}
		if (entry.isMagicWeapon()) {
			return Tab.WEAPONS;
		}
		return Tab.ITEMS;
	}

	static List<CatalogEntry> buildCatalogEntries(WikiData.WikiIndex index) {
		List<CatalogEntry> list = new ArrayList<>(
				index.creatures().size() + index.magicWeapons().size() + index.items().size()
		);

		for (WikiData.CreatureDoc creature : index.creatures().values()) {
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forCreature(
					creature,
					index.pages().get(creature.pagePath()),
					index.baseUrl()
			);
			String subtitle = buildCreatureSubtitle(creature);
			String blob = (creature.name() + " " + creature.key() + " " + creature.categoryLabel()
					+ " " + creature.badge() + " " + subtitle + " " + creature.what()).toLowerCase(Locale.ROOT);
			list.add(new CatalogEntry(
					Tab.CREATURES,
					creature.key(),
					creature.name(),
					subtitle,
					creature.badge(),
					creatureAccentColor(creature.category()),
					creature.category(),
					creature.category(),
					"",
					List.of(),
					blob,
					resolved
			));
		}

		for (WikiData.MagicWeapon weapon : index.magicWeapons().values()) {
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forWeapon(
					weapon,
					index.pages().get(weapon.pagePath()),
					index.baseUrl()
			);
			StringBuilder elemNames = new StringBuilder();
			for (String elKey : weapon.elements()) {
				WikiData.ElementMeta el = index.elements().get(elKey);
				if (!elemNames.isEmpty()) {
					elemNames.append('・');
				}
				elemNames.append(el != null ? el.name() : elKey);
			}
			String subtitle = weapon.enName().isBlank()
					? elemNames.toString()
					: (elemNames.isEmpty() ? weapon.enName() : elemNames + " · " + weapon.enName());
			String badge = CatRealmWikiScreen.rarityLabel(weapon.rarity());
			String blob = (weapon.name() + " " + weapon.enName() + " " + weapon.itemKey()
					+ " " + elemNames + " " + badge).toLowerCase(Locale.ROOT);
			String primaryEl = weapon.elements().isEmpty() ? "" : weapon.elements().getFirst();
			list.add(new CatalogEntry(
					Tab.WEAPONS,
					weapon.itemKey(),
					weapon.name(),
					subtitle,
					badge,
					CatRealmWikiScreen.rarityColor(weapon.rarity()),
					primaryEl,
					primaryEl,
					weapon.rarity().toLowerCase(Locale.ROOT),
					weapon.elements(),
					blob,
					resolved
			));
		}

		String fallbackItemBadge = Component.translatable("gui.catrealm-wiki.wiki.index.fallback_item_badge").getString();
		Map<String, Integer> itemGroupCounts = new HashMap<>();
		for (WikiData.ItemDoc item : index.items().values()) {
			WikiData.PageDoc page = index.pages().get(item.pagePath());
			String pageTitle = page != null && !page.title().isBlank() ? page.title() : fallbackItemBadge;
			itemGroupCounts.merge(pageTitle, 1, Integer::sum);
		}

		for (WikiData.ItemDoc item : index.items().values()) {
			WikiData.PageDoc page = index.pages().get(item.pagePath());
			WikiData.ResolvedEntry resolved = WikiData.ResolvedEntry.forItem(item, page, index.baseUrl());
			String pageTitle = page != null && !page.title().isBlank() ? page.title() : fallbackItemBadge;
			boolean isSmallGroup = itemGroupCounts.getOrDefault(pageTitle, 0) <= SMALL_ITEM_GROUP_THRESHOLD;
			String effectiveSubCategory = isSmallGroup ? OTHER_SMALL_ITEMS_KEY : pageTitle;
			String subtitle = !item.obtain().isBlank() ? item.obtain() : item.itemKey();
			String blob = (item.name() + " " + item.itemKey() + " " + pageTitle
					+ " " + item.obtain() + " " + item.what()).toLowerCase(Locale.ROOT);
			list.add(new CatalogEntry(
					Tab.ITEMS,
					item.itemKey(),
					item.name(),
					subtitle,
					pageTitle,
					itemGroupAccentColor(pageTitle),
					effectiveSubCategory,
					pageTitle,
					"",
					item.elements(),
					blob,
					resolved
			));
		}

		return List.copyOf(list);
	}

	static List<CategoryOption> buildCategories(List<CatalogEntry> entries, Tab tab, WikiData.WikiIndex index) {
		if (tab == Tab.ALL) {
			return List.of();
		}
		if (tab == Tab.CREATURES) {
			Map<String, Integer> counts = new HashMap<>();
			for (CatalogEntry entry : entries) {
				if (entry.kind() == Tab.CREATURES) {
					counts.merge(entry.subCategory(), 1, Integer::sum);
				}
			}
			List<CategoryOption> options = new ArrayList<>();
			for (String[] pair : CREATURE_CATEGORIES) {
				int count = counts.getOrDefault(pair[0], 0);
				if (count > 0) {
					String label = Component.translatable(pair[1]).getString();
					options.add(new CategoryOption(pair[0], label, count, creatureAccentColor(pair[0])));
				}
			}
			return List.copyOf(options);
		}
		if (tab == Tab.WEAPONS) {
			Map<String, Integer> counts = new LinkedHashMap<>();
			for (String elKey : index.elements().keySet()) {
				counts.put(elKey, 0);
			}
			for (CatalogEntry entry : entries) {
				if (entry.kind() == Tab.WEAPONS) {
					for (String elKey : entry.elements()) {
						counts.merge(elKey, 1, Integer::sum);
					}
				}
			}
			List<CategoryOption> options = new ArrayList<>();
			for (Map.Entry<String, Integer> e : counts.entrySet()) {
				if (e.getValue() <= 0) {
					continue;
				}
				WikiData.ElementMeta meta = index.elements().get(e.getKey());
				String label = meta != null ? meta.name() : e.getKey();
				int argb = meta != null ? (0xFF000000 | meta.colorRgb()) : 0xFFCBD5E1;
				options.add(new CategoryOption(e.getKey(), label, e.getValue(), argb));
			}
			return List.copyOf(options);
		}
		// Tab.ITEMS: sort major categories by count descending, append merged small items bucket at the end
		Map<String, Integer> counts = new HashMap<>();
		int otherSmallCount = 0;
		for (CatalogEntry entry : entries) {
			if (entry.kind() == Tab.ITEMS) {
				if (OTHER_SMALL_ITEMS_KEY.equals(entry.subCategory())) {
					otherSmallCount++;
				} else {
					counts.merge(entry.subCategory(), 1, Integer::sum);
				}
			}
		}
		List<CategoryOption> options = new ArrayList<>(counts.size() + (otherSmallCount > 0 ? 1 : 0));
		counts.entrySet().stream()
				.sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
						.thenComparing(Map.Entry::getKey))
				.forEach(e -> options.add(new CategoryOption(
						e.getKey(),
						e.getKey(),
						e.getValue(),
						itemGroupAccentColor(e.getKey())
				)));
		if (otherSmallCount > 0) {
			String otherLabel = Component.translatable("gui.catrealm-wiki.wiki.filter.other_items").getString();
			options.add(new CategoryOption(OTHER_SMALL_ITEMS_KEY, otherLabel, otherSmallCount, 0xFF94A3B8));
		}
		return List.copyOf(options);
	}

	static List<CatalogEntry> filterEntries(
			List<CatalogEntry> entries,
			Tab tab,
			@Nullable String subCategory,
			@Nullable String rawQuery
	) {
		return filterEntries(entries, tab, subCategory, "", rawQuery);
	}

	static List<CatalogEntry> filterEntries(
			List<CatalogEntry> entries,
			Tab tab,
			@Nullable String subCategory,
			@Nullable String rarityFilter,
			@Nullable String rawQuery
	) {
		String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
		String[] tokens = query.isEmpty() ? new String[0] : query.split("\\s+");
		String subFilter = subCategory == null ? "" : subCategory.trim();
		String subFilterLower = subFilter.toLowerCase(Locale.ROOT);
		String rarFilter = rarityFilter == null ? "" : rarityFilter.trim().toLowerCase(Locale.ROOT);

		List<CatalogEntry> out = new ArrayList<>();
		for (CatalogEntry entry : entries) {
			if (tab != Tab.ALL && entry.kind() != tab) {
				continue;
			}
			if (tab == Tab.CREATURES && !subFilterLower.isEmpty()
					&& !subFilterLower.equals(entry.subCategory().toLowerCase(Locale.ROOT))) {
				continue;
			}
			if (tab == Tab.WEAPONS) {
				if (!subFilterLower.isEmpty() && !entry.elements().contains(subFilterLower)) {
					continue;
				}
				if (!rarFilter.isEmpty() && !rarFilter.equals(entry.rarity())) {
					continue;
				}
			}
			if (tab == Tab.ITEMS && !subFilter.isEmpty()
					&& !subFilter.equals(entry.subCategory())
					&& !subFilter.equals(entry.rawSubCategory())) {
				continue;
			}
			boolean matched = true;
			for (String token : tokens) {
				if (!token.isEmpty() && !entry.searchBlob().contains(token)) {
					matched = false;
					break;
				}
			}
			if (matched) {
				out.add(entry);
			}
		}
		return List.copyOf(out);
	}

	private static String buildCreatureSubtitle(WikiData.CreatureDoc creature) {
		StringBuilder sb = new StringBuilder(creature.categoryLabel());
		for (WikiData.KeyValue kv : creature.infobox()) {
			String k = kv.key();
			if (k.contains("區域") || k.contains("海域") || k.contains("樓層") || k.contains("捕獲方式")) {
				sb.append(" · ").append(kv.value());
				if (sb.length() >= 34) {
					break;
				}
			}
		}
		return sb.toString();
	}

	static int creatureAccentColor(String category) {
		return switch (category) {
			case "boss_trial" -> 0xFFF5B041;
			case "emergency_task" -> 0xFFE06C75;
			case "labyrinth_boss" -> 0xFFC084FC;
			case "labyrinth_hostile" -> 0xFFFB923C;
			case "labyrinth_friendly" -> 0xFF4ADE80;
			case "fishing" -> 0xFF38BDF8;
			default -> 0xFF56B6C2;
		};
	}

	static int itemGroupAccentColor(String groupTitle) {
		if (groupTitle.contains("海洋") || groupTitle.contains("釣魚")) {
			return 0xFF38BDF8;
		}
		if (groupTitle.contains("魔力") || groupTitle.contains("魔法")) {
			return 0xFF60A5FA;
		}
		if (groupTitle.contains("附魔") || groupTitle.contains("精煉")) {
			return 0xFFA78BFA;
		}
		if (groupTitle.contains("迷宮") || groupTitle.contains("遺物") || groupTitle.contains("鑰匙")) {
			return 0xFFFB923C;
		}
		if (groupTitle.contains("家具") || groupTitle.contains("寶箱")) {
			return 0xFFF5B041;
		}
		if (groupTitle.contains("頭飾") || groupTitle.contains("玩偶") || groupTitle.contains("造型")) {
			return 0xFFF472B6;
		}
		if (groupTitle.contains("能力卡") || groupTitle.contains("賽季")) {
			return 0xFF34D399;
		}
		return 0xFF8FA3BF;
	}
}
