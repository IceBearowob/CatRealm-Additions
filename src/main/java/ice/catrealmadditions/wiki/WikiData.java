package ice.catrealmadditions.wiki;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable data model and parser for CatRealm Wiki's static {@code api/wiki-items.json}.
 */
public final class WikiData {
	public static final String DEFAULT_BASE_URL = "https://icebearowob.github.io/CatRealm-Wiki";
	public static final String ALLOWED_HOST = "icebearowob.github.io";
	public static final int MIN_SCHEMA_VERSION = 9;
	private static final String MANA_ORB_KEY_PREFIX = "magic_system.orb.";
	private static final Set<String> DEFAULT_ELEMENT_KEYS = Set.of("fire", "ice", "storm", "thunder", "earth", "void");

	private WikiData() {
	}

	public record ElementMeta(String key, String name, String enName, int colorRgb) {
	}

	public record PreviewMeta(int width, int height, double fps, int bytes) {
	}

	public record MagicSkill(
			String key,
			String name,
			int stage,
			Map<String, Integer> costs,
			double cooldown,
			String description,
			@Nullable String previewMp4,
			@Nullable String mp4Codec,
			@Nullable PreviewMeta previewMeta
	) {
		public boolean hasBaselineMp4() {
			return previewMp4 != null && "h264-baseline".equals(mp4Codec);
		}
	}

	public record MagicWeapon(
			String key,
			String itemKey,
			String name,
			String enName,
			String rarity,
			String group,
			List<String> elements,
			String pagePath,
			List<MagicSkill> skills,
			@Nullable String image
	) {
	}

	public record KeyValue(String key, String value) {
	}

	public record Table(List<String> headers, List<List<String>> rows) {
		public boolean isEmpty() {
			return headers.isEmpty() || rows.isEmpty();
		}
	}

	public record RecipeSlot(String name, @Nullable String icon, int count) {
		public String displayLabel() {
			return count > 1 ? name + " × " + count : name;
		}
	}

	public record CraftingRecipe(boolean shapeless, List<@Nullable RecipeSlot> slots, RecipeSlot output) {
		public static final int GRID_SIZE = 9;
	}

	public record PageDoc(
			String title,
			String what,
			List<KeyValue> infobox,
			List<String> obtain,
			@Nullable Table obtainTable,
			@Nullable CraftingRecipe obtainRecipe,
			List<String> usage,
			@Nullable Table usageTable,
			@Nullable CraftingRecipe usageRecipe
	) {
	}

	public record ItemDoc(
			String itemKey,
			String name,
			String what,
			List<KeyValue> infobox,
			String obtain,
			@Nullable Table obtainTable,
			List<String> usage,
			@Nullable Table usageTable,
			String pagePath,
			List<String> elements,
			@Nullable String image
	) {
	}

	public record CreatureDoc(
			String key,
			String name,
			String category,
			String categoryLabel,
			String badge,
			String what,
			List<KeyValue> infobox,
			List<String> obtain,
			@Nullable Table obtainTable,
			List<String> usage,
			@Nullable Table usageTable,
			String pagePath,
			@Nullable String image,
			List<KeyValue> imageVariants
	) {
	}

	public record WikiIndex(
			int schemaVersion,
			String dataVersion,
			String baseUrl,
			Map<String, ElementMeta> elements,
			Map<String, MagicWeapon> magicWeapons,
			Map<String, PageDoc> pages,
			Map<String, ItemDoc> items,
			Map<String, CreatureDoc> creatures,
			Map<String, String> modelAliases,
			Map<String, String> keysByNormalizedName
	) {
		public static final WikiIndex EMPTY = new WikiIndex(
				1,
				"",
				DEFAULT_BASE_URL,
				Map.of(),
				Map.of(),
				Map.of(),
				Map.of(),
				Map.of(),
				Map.of(),
				Map.of()
		);

		public boolean isEmpty() {
			return magicWeapons.isEmpty() && items.isEmpty() && creatures.isEmpty();
		}

		public @Nullable ResolvedEntry resolveByKey(@Nullable String rawKey) {
			if (rawKey == null || rawKey.isBlank()) {
				return null;
			}
			String normalized = rawKey.trim().toLowerCase(Locale.ROOT);
			MagicWeapon weapon = magicWeapons.get(normalized);
			if (weapon != null) {
				PageDoc page = pages.get(weapon.pagePath());
				return ResolvedEntry.forWeapon(weapon, page, baseUrl);
			}
			ItemDoc item = items.get(normalized);
			if (item != null) {
				PageDoc page = pages.get(item.pagePath());
				return ResolvedEntry.forItem(item, page, baseUrl);
			}
			CreatureDoc creature = creatures.get(normalized);
			if (creature != null) {
				PageDoc page = pages.get(creature.pagePath());
				return ResolvedEntry.forCreature(creature, page, baseUrl);
			}
			return null;
		}

		public @Nullable ResolvedEntry resolveCreatureByKey(@Nullable String rawKey) {
			if (rawKey == null || rawKey.isBlank()) {
				return null;
			}
			CreatureDoc creature = creatures.get(rawKey.trim().toLowerCase(Locale.ROOT));
			if (creature == null) {
				return null;
			}
			PageDoc page = pages.get(creature.pagePath());
			return ResolvedEntry.forCreature(creature, page, baseUrl);
		}

		public @Nullable ResolvedEntry resolveByNormalizedName(@Nullable String normalizedName) {
			if (normalizedName == null || normalizedName.isEmpty()) {
				return null;
			}
			return resolveByKey(keysByNormalizedName.get(normalizedName));
		}
	}

	public record ResolvedEntry(
			@Nullable MagicWeapon weapon,
			@Nullable ItemDoc item,
			@Nullable CreatureDoc creature,
			@Nullable PageDoc page,
			String baseUrl
	) {
		public static ResolvedEntry forWeapon(MagicWeapon weapon, @Nullable PageDoc page, String baseUrl) {
			return new ResolvedEntry(weapon, null, null, page, baseUrl);
		}

		public static ResolvedEntry forItem(ItemDoc item, @Nullable PageDoc page, String baseUrl) {
			return new ResolvedEntry(null, item, null, page, baseUrl);
		}

		public static ResolvedEntry forCreature(CreatureDoc creature, @Nullable PageDoc page, String baseUrl) {
			return new ResolvedEntry(null, null, creature, page, baseUrl);
		}

		public boolean isMagicWeapon() {
			return weapon != null;
		}

		public boolean isCreature() {
			return creature != null;
		}

		public String itemKey() {
			if (weapon != null) {
				return weapon.itemKey();
			}
			if (item != null) {
				return item.itemKey();
			}
			return creature != null ? creature.key() : "";
		}

		public String title() {
			if (weapon != null) {
				return weapon.name();
			}
			if (item != null) {
				return item.name();
			}
			return creature != null ? creature.name() : "";
		}

		public String pagePath() {
			if (weapon != null) {
				return weapon.pagePath();
			}
			if (item != null) {
				return item.pagePath();
			}
			return creature != null ? creature.pagePath() : "";
		}

		public List<String> elements() {
			if (weapon != null) {
				return weapon.elements();
			}
			return item != null ? item.elements() : List.of();
		}

		public @Nullable String image() {
			if (creature != null && creature.image() != null) {
				return creature.image();
			}
			if (weapon != null && weapon.image() != null) {
				return weapon.image();
			}
			return item != null ? item.image() : null;
		}

		public List<KeyValue> imageVariants() {
			return creature != null ? creature.imageVariants() : List.of();
		}

		public @Nullable URI buildPageUri() {
			return resolveWikiUri(baseUrl, pagePath());
		}

		public String itemWhat() {
			if (item != null && !item.what().isBlank()) {
				return item.what();
			}
			if (creature != null && !creature.what().isBlank()) {
				return creature.what();
			}
			return page != null ? page.what() : "";
		}

		public List<String> itemObtainLines() {
			if (creature != null) {
				if (!creature.obtain().isEmpty()) {
					return creature.obtain();
				}
				return page != null ? page.obtain() : List.of();
			}
			List<String> result = new ArrayList<>(2);
			String specific = item != null ? item.obtain() : "";
			if (!specific.isBlank()) {
				result.add(specific);
				// If item-level obtain only lists a retail price, append page source line when available
				if (specific.startsWith("零售價") && !specific.contains("商店") && page != null && !page.obtain().isEmpty()) {
					result.add(page.obtain().getFirst());
				}
				return List.copyOf(result);
			}
			return page != null ? page.obtain() : List.of();
		}

		public List<KeyValue> itemInfobox() {
			if (item != null && !item.infobox().isEmpty()) {
				return item.infobox();
			}
			if (creature != null && !creature.infobox().isEmpty()) {
				return creature.infobox();
			}
			return page != null ? page.infobox() : List.of();
		}

		public @Nullable Table itemObtainTable() {
			if (creature != null) {
				if (creature.obtainTable() != null && !creature.obtainTable().isEmpty()) {
					return creature.obtainTable();
				}
				return (page != null && page.obtainTable() != null && !page.obtainTable().isEmpty())
						? page.obtainTable()
						: null;
			}
			if (item != null && item.obtainTable() != null && !item.obtainTable().isEmpty()) {
				return item.obtainTable();
			}
			// If item has its own specific obtain text (e.g. plush raffle odds), don't dump the generic page table
			if (item != null && !item.obtain().isBlank()) {
				return null;
			}
			return (page != null && page.obtainTable() != null && !page.obtainTable().isEmpty())
					? page.obtainTable()
					: null;
		}

		public List<String> itemUsageLines() {
			if (creature != null) {
				if (!creature.usage().isEmpty()) {
					return creature.usage();
				}
				return page != null ? page.usage() : List.of();
			}
			if (item != null && !item.usage().isEmpty()) {
				return item.usage();
			}
			return page != null ? page.usage() : List.of();
		}

		public @Nullable Table itemUsageTable() {
			if (creature != null) {
				if (creature.usageTable() != null && !creature.usageTable().isEmpty()) {
					return creature.usageTable();
				}
				return (page != null && page.usageTable() != null && !page.usageTable().isEmpty())
						? page.usageTable()
						: null;
			}
			if (item != null && item.usageTable() != null && !item.usageTable().isEmpty()) {
				return item.usageTable();
			}
			if (item != null && !item.usage().isEmpty()) {
				return null;
			}
			return (page != null && page.usageTable() != null && !page.usageTable().isEmpty())
					? page.usageTable()
					: null;
		}

		public @Nullable CraftingRecipe itemObtainRecipe() {
			if (creature != null) {
				return null;
			}
			return page != null ? page.obtainRecipe() : null;
		}

		public @Nullable CraftingRecipe itemUsageRecipe() {
			if (creature != null) {
				return null;
			}
			return page != null ? page.usageRecipe() : null;
		}

		public boolean hasRecipes() {
			return itemObtainRecipe() != null || itemUsageRecipe() != null;
		}

		public boolean hasTables() {
			return itemObtainTable() != null || itemUsageTable() != null;
		}

		public boolean hasItemOverview() {
			return !itemWhat().isBlank() || !itemObtainLines().isEmpty() || !itemUsageLines().isEmpty() || hasRecipes();
		}
	}

	public static @Nullable URI resolveWikiUri(@Nullable String baseUrl, @Nullable String relativePath) {
		if (relativePath == null || relativePath.isBlank()) {
			return null;
		}
		String base = (baseUrl == null || baseUrl.isBlank()) ? DEFAULT_BASE_URL : baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		String path = relativePath.trim();
		if (!path.startsWith("/")) {
			path = "/" + path;
		}
		try {
			URI uri = URI.create(base + path);
			return isAllowedWikiUri(uri) ? uri : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	public static boolean isAllowedWikiUri(@Nullable URI uri) {
		if (uri == null || uri.getHost() == null) {
			return false;
		}
		if (!"https".equalsIgnoreCase(uri.getScheme())) {
			return false;
		}
		return ALLOWED_HOST.equalsIgnoreCase(uri.getHost());
	}

	public static WikiIndex parse(String json) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		int schemaVersion = getInt(root, "schemaVersion", 1);
		String dataVersion = getString(root, "dataVersion", "");
		String baseUrl = getString(root, "baseUrl", DEFAULT_BASE_URL);
		if (!isAllowedWikiUri(resolveWikiUri(baseUrl, "/"))) {
			baseUrl = DEFAULT_BASE_URL;
		}

		Map<String, ElementMeta> elements = parseElements(root.getAsJsonObject("elements"));
		Map<String, MagicWeapon> weapons = parseMagicWeapons(root.getAsJsonObject("magicWeapons"));
		Map<String, PageDoc> pages = parsePages(root.getAsJsonObject("pages"));
		Map<String, ItemDoc> items = parseItems(root.getAsJsonObject("items"), elements);
		Map<String, CreatureDoc> creatures = parseCreatures(root.getAsJsonObject("creatures"));
		Map<String, String> modelAliases = parseStringMap(root.getAsJsonObject("modelAliases"));
		Map<String, String> keysByNormalizedName = buildNormalizedNameIndex(weapons, items);

		return new WikiIndex(
				schemaVersion,
				dataVersion,
				baseUrl,
				Collections.unmodifiableMap(elements),
				Collections.unmodifiableMap(weapons),
				Collections.unmodifiableMap(pages),
				Collections.unmodifiableMap(items),
				Collections.unmodifiableMap(creatures),
				Collections.unmodifiableMap(modelAliases),
				keysByNormalizedName
		);
	}

	private static Map<String, String> buildNormalizedNameIndex(
			Map<String, MagicWeapon> weapons,
			Map<String, ItemDoc> items
	) {
		Map<String, String> index = new HashMap<>(weapons.size() + items.size());
		for (MagicWeapon weapon : weapons.values()) {
			String normalized = WikiItemResolver.normalizeDisplayName(weapon.name());
			if (!normalized.isEmpty()) {
				index.putIfAbsent(normalized, weapon.itemKey());
			}
		}
		for (ItemDoc item : items.values()) {
			String normalized = WikiItemResolver.normalizeDisplayName(item.name());
			if (!normalized.isEmpty()) {
				index.putIfAbsent(normalized, item.itemKey());
			}
		}
		return Map.copyOf(index);
	}

	private static Map<String, ElementMeta> parseElements(@Nullable JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, ElementMeta> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject el = entry.getValue().getAsJsonObject();
			String key = entry.getKey().toLowerCase(Locale.ROOT);
			String name = getString(el, "name", key);
			String enName = getString(el, "enName", key);
			int color = parseHexRgb(getString(el, "color", "#cccccc"), 0xCCCCCC);
			map.put(key, new ElementMeta(key, name, enName, color));
		}
		return map;
	}

	private static Map<String, MagicWeapon> parseMagicWeapons(@Nullable JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, MagicWeapon> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject w = entry.getValue().getAsJsonObject();
			String itemKey = getString(w, "itemKey", entry.getKey()).toLowerCase(Locale.ROOT);
			String key = getString(w, "key", itemKey);
			String name = getString(w, "name", key);
			String enName = getString(w, "enName", "");
			String rarity = getString(w, "rarity", "common").toLowerCase(Locale.ROOT);
			String group = getString(w, "group", "").toLowerCase(Locale.ROOT);
			String pagePath = getString(w, "pagePath", "/items/magic-weapons.html");

			List<String> elems = parseStringList(w.getAsJsonArray("elements"));
			List<MagicSkill> skills = parseSkills(w.getAsJsonArray("skills"));
			String image = getNullableString(w, "image");

			map.put(itemKey, new MagicWeapon(
					key,
					itemKey,
					name,
					enName,
					rarity,
					group,
					List.copyOf(elems),
					pagePath,
					List.copyOf(skills),
					image
			));
		}
		return map;
	}

	private static List<MagicSkill> parseSkills(@Nullable JsonArray arr) {
		if (arr == null) {
			return List.of();
		}
		List<MagicSkill> list = new ArrayList<>(arr.size());
		for (JsonElement elem : arr) {
			if (!elem.isJsonObject()) {
				continue;
			}
			JsonObject sk = elem.getAsJsonObject();
			String key = getString(sk, "key", "");
			String name = getString(sk, "name", key);
			int stage = getInt(sk, "stage", 1);
			double cooldown = getDouble(sk, "cooldown", 0.0);
			String desc = getString(sk, "description", "");
			String previewMp4 = getNullableString(sk, "previewMp4");
			String mp4Codec = getNullableString(sk, "mp4Codec");
			PreviewMeta previewMeta = parsePreviewMeta(
					sk.has("previewMeta") && sk.get("previewMeta").isJsonObject()
							? sk.getAsJsonObject("previewMeta")
							: null
			);

			Map<String, Integer> costs = new LinkedHashMap<>();
			JsonObject costsObj = sk.has("costs") && sk.get("costs").isJsonObject()
					? sk.getAsJsonObject("costs")
					: null;
			if (costsObj != null) {
				for (Map.Entry<String, JsonElement> costEntry : costsObj.entrySet()) {
					if (costEntry.getValue().isJsonPrimitive()) {
						costs.put(costEntry.getKey().toLowerCase(Locale.ROOT), costEntry.getValue().getAsInt());
					}
				}
			}

			list.add(new MagicSkill(
					key,
					name,
					stage,
					Collections.unmodifiableMap(costs),
					cooldown,
					desc,
					previewMp4,
					mp4Codec,
					previewMeta
			));
		}
		return list;
	}

	private static @Nullable PreviewMeta parsePreviewMeta(@Nullable JsonObject obj) {
		if (obj == null) {
			return null;
		}
		int width = getInt(obj, "width", 0);
		int height = getInt(obj, "height", 0);
		if (width <= 0 || height <= 0) {
			return null;
		}
		double fps = getDouble(obj, "fps", 24.0);
		if (!Double.isFinite(fps) || fps <= 0.0) {
			fps = 24.0;
		}
		int bytes = Math.max(0, getInt(obj, "bytes", 0));
		return new PreviewMeta(width, height, fps, bytes);
	}

	private static Map<String, PageDoc> parsePages(@Nullable JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, PageDoc> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject p = entry.getValue().getAsJsonObject();
			String title = getString(p, "title", "");
			String what = getString(p, "what", "");
			List<KeyValue> infobox = parseInfobox(p.getAsJsonArray("infobox"));
			List<String> obtain = parseStringList(p.getAsJsonArray("obtain"));
			Table obtainTable = parseTable(p.has("obtainTable") && p.get("obtainTable").isJsonObject()
					? p.getAsJsonObject("obtainTable") : null);
			CraftingRecipe obtainRecipe = parseRecipe(p.has("obtainRecipe") && p.get("obtainRecipe").isJsonObject()
					? p.getAsJsonObject("obtainRecipe") : null);
			List<String> usage = parseStringList(p.getAsJsonArray("usage"));
			Table usageTable = parseTable(p.has("usageTable") && p.get("usageTable").isJsonObject()
					? p.getAsJsonObject("usageTable") : null);
			CraftingRecipe usageRecipe = parseRecipe(p.has("usageRecipe") && p.get("usageRecipe").isJsonObject()
					? p.getAsJsonObject("usageRecipe") : null);
			map.put(entry.getKey(), new PageDoc(
					title,
					what,
					List.copyOf(infobox),
					List.copyOf(obtain),
					obtainTable,
					obtainRecipe,
					List.copyOf(usage),
					usageTable,
					usageRecipe
			));
		}
		return map;
	}

	private static Map<String, ItemDoc> parseItems(@Nullable JsonObject obj, Map<String, ElementMeta> knownElements) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, ItemDoc> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject item = entry.getValue().getAsJsonObject();
			String itemKey = getString(item, "itemKey", entry.getKey()).toLowerCase(Locale.ROOT);
			String name = getString(item, "name", itemKey);
			String what = getString(item, "what", "");
			List<KeyValue> infobox = parseInfobox(item.getAsJsonArray("infobox"));
			String obtain = getString(item, "obtain", "");
			Table obtainTable = parseTable(item.has("obtainTable") && item.get("obtainTable").isJsonObject()
					? item.getAsJsonObject("obtainTable") : null);
			List<String> usage = parseStringList(item.getAsJsonArray("usage"));
			Table usageTable = parseTable(item.has("usageTable") && item.get("usageTable").isJsonObject()
					? item.getAsJsonObject("usageTable") : null);
			String pagePath = getString(item, "pagePath", "");
			List<String> itemElements = resolveItemElements(itemKey, item.getAsJsonArray("elements"), knownElements);
			String image = getNullableString(item, "image");
			map.put(itemKey, new ItemDoc(
					itemKey,
					name,
					what,
					List.copyOf(infobox),
					obtain,
					obtainTable,
					List.copyOf(usage),
					usageTable,
					pagePath,
					itemElements,
					image
			));
		}
		return map;
	}

	private static Map<String, CreatureDoc> parseCreatures(@Nullable JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, CreatureDoc> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject c = entry.getValue().getAsJsonObject();
			String key = getString(c, "key", entry.getKey()).toLowerCase(Locale.ROOT);
			String name = getString(c, "name", key);
			String category = getString(c, "category", "other").toLowerCase(Locale.ROOT);
			String categoryLabel = getString(c, "categoryLabel", category);
			String badge = getString(c, "badge", categoryLabel);
			String what = getString(c, "what", "");
			List<KeyValue> infobox = parseInfobox(c.getAsJsonArray("infobox"));
			List<String> obtain = parseStringList(c.getAsJsonArray("obtain"));
			Table obtainTable = parseTable(c.has("obtainTable") && c.get("obtainTable").isJsonObject()
					? c.getAsJsonObject("obtainTable") : null);
			List<String> usage = parseStringList(c.getAsJsonArray("usage"));
			Table usageTable = parseTable(c.has("usageTable") && c.get("usageTable").isJsonObject()
					? c.getAsJsonObject("usageTable") : null);
			String pagePath = getString(c, "pagePath", "");
			String image = getNullableString(c, "image");
			List<KeyValue> imageVariants = parseInfobox(c.getAsJsonArray("imageVariants"));
			map.put(key, new CreatureDoc(
					key,
					name,
					category,
					categoryLabel,
					badge,
					what,
					List.copyOf(infobox),
					List.copyOf(obtain),
					obtainTable,
					List.copyOf(usage),
					usageTable,
					pagePath,
					image,
					List.copyOf(imageVariants)
			));
		}
		return map;
	}

	private static List<String> resolveItemElements(
			String itemKey,
			@Nullable JsonArray explicitElements,
			Map<String, ElementMeta> knownElements
	) {
		if (explicitElements != null && !explicitElements.isEmpty()) {
			LinkedHashSet<String> parsed = new LinkedHashSet<>();
			for (String raw : parseStringList(explicitElements)) {
				String normalized = raw.toLowerCase(Locale.ROOT);
				if (!normalized.isEmpty()) {
					parsed.add(normalized);
				}
			}
			return List.copyOf(parsed);
		}
		if (!itemKey.startsWith(MANA_ORB_KEY_PREFIX)) {
			return List.of();
		}
		String slug = itemKey.substring(MANA_ORB_KEY_PREFIX.length());
		if (slug.isEmpty()) {
			return List.of();
		}
		Set<String> validKeys = knownElements.isEmpty() ? DEFAULT_ELEMENT_KEYS : knownElements.keySet();
		LinkedHashSet<String> derived = new LinkedHashSet<>();
		for (String part : slug.split("_")) {
			if (validKeys.contains(part)) {
				derived.add(part);
			}
		}
		return List.copyOf(derived);
	}

	private static List<KeyValue> parseInfobox(@Nullable JsonArray arr) {
		if (arr == null) {
			return List.of();
		}
		List<KeyValue> list = new ArrayList<>(arr.size());
		for (JsonElement elem : arr) {
			if (!elem.isJsonArray()) {
				continue;
			}
			JsonArray pair = elem.getAsJsonArray();
			if (pair.size() < 2 || !pair.get(0).isJsonPrimitive() || !pair.get(1).isJsonPrimitive()) {
				continue;
			}
			String k = pair.get(0).getAsString().trim();
			String v = pair.get(1).getAsString().trim();
			if (!k.isEmpty() && !v.isEmpty()) {
				list.add(new KeyValue(k, v));
			}
		}
		return list;
	}

	private static @Nullable CraftingRecipe parseRecipe(@Nullable JsonObject obj) {
		if (obj == null) {
			return null;
		}
		RecipeSlot output = parseRecipeSlot(obj.has("output") && obj.get("output").isJsonObject()
				? obj.getAsJsonObject("output") : null);
		if (output == null) {
			return null;
		}
		JsonArray slotsArr = obj.has("slots") && obj.get("slots").isJsonArray() ? obj.getAsJsonArray("slots") : null;
		if (slotsArr == null || slotsArr.isEmpty()) {
			return null;
		}
		List<@Nullable RecipeSlot> slots = new ArrayList<>(CraftingRecipe.GRID_SIZE);
		boolean hasAnySlot = false;
		for (int i = 0; i < CraftingRecipe.GRID_SIZE; i++) {
			RecipeSlot parsed = null;
			if (i < slotsArr.size() && slotsArr.get(i).isJsonObject()) {
				parsed = parseRecipeSlot(slotsArr.get(i).getAsJsonObject());
			}
			if (parsed != null) {
				hasAnySlot = true;
			}
			slots.add(parsed);
		}
		if (!hasAnySlot) {
			return null;
		}
		boolean shapeless = obj.has("shapeless") && obj.get("shapeless").isJsonPrimitive()
				&& obj.get("shapeless").getAsBoolean();
		return new CraftingRecipe(shapeless, Collections.unmodifiableList(slots), output);
	}

	private static @Nullable RecipeSlot parseRecipeSlot(@Nullable JsonObject obj) {
		if (obj == null) {
			return null;
		}
		String name = getString(obj, "name", "").trim();
		if (name.isEmpty()) {
			return null;
		}
		String icon = getNullableString(obj, "icon");
		int count = Math.max(1, getInt(obj, "count", 1));
		return new RecipeSlot(name, icon, count);
	}

	private static @Nullable Table parseTable(@Nullable JsonObject obj) {
		if (obj == null) {
			return null;
		}
		List<String> headers = parseStringList(obj.getAsJsonArray("headers"));
		if (headers.isEmpty()) {
			return null;
		}
		JsonArray rowsArr = obj.has("rows") && obj.get("rows").isJsonArray() ? obj.getAsJsonArray("rows") : null;
		if (rowsArr == null || rowsArr.isEmpty()) {
			return null;
		}
		List<List<String>> rows = new ArrayList<>(rowsArr.size());
		for (JsonElement rowElem : rowsArr) {
			if (!rowElem.isJsonArray()) {
				continue;
			}
			JsonArray cellsArr = rowElem.getAsJsonArray();
			List<String> cells = new ArrayList<>(headers.size());
			for (int c = 0; c < headers.size(); c++) {
				String val = (c < cellsArr.size() && cellsArr.get(c).isJsonPrimitive())
						? cellsArr.get(c).getAsString().trim()
						: "";
				cells.add(val);
			}
			rows.add(List.copyOf(cells));
		}
		return rows.isEmpty() ? null : new Table(List.copyOf(headers), List.copyOf(rows));
	}

	private static Map<String, String> parseStringMap(@Nullable JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, String> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (entry.getValue().isJsonPrimitive()) {
				map.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue().getAsString().toLowerCase(Locale.ROOT));
			}
		}
		return map;
	}

	private static List<String> parseStringList(@Nullable JsonArray arr) {
		if (arr == null) {
			return List.of();
		}
		List<String> list = new ArrayList<>(arr.size());
		for (JsonElement elem : arr) {
			if (elem.isJsonPrimitive()) {
				String s = elem.getAsString();
				if (!s.isBlank()) {
					list.add(s);
				}
			}
		}
		return list;
	}

	private static String getString(JsonObject obj, String key, String fallback) {
		if (!obj.has(key) || obj.get(key).isJsonNull()) {
			return fallback;
		}
		return obj.get(key).getAsString();
	}

	private static @Nullable String getNullableString(JsonObject obj, String key) {
		if (!obj.has(key) || obj.get(key).isJsonNull()) {
			return null;
		}
		String s = obj.get(key).getAsString();
		return s.isBlank() ? null : s;
	}

	private static int getInt(JsonObject obj, String key, int fallback) {
		if (!obj.has(key) || obj.get(key).isJsonNull()) {
			return fallback;
		}
		return obj.get(key).getAsInt();
	}

	private static double getDouble(JsonObject obj, String key, double fallback) {
		if (!obj.has(key) || obj.get(key).isJsonNull()) {
			return fallback;
		}
		return obj.get(key).getAsDouble();
	}

	static int parseHexRgb(String hex, int fallback) {
		if (hex == null || hex.isBlank()) {
			return fallback;
		}
		String cleaned = hex.trim();
		if (cleaned.startsWith("#")) {
			cleaned = cleaned.substring(1);
		}
		if (cleaned.length() != 6) {
			return fallback;
		}
		try {
			return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
