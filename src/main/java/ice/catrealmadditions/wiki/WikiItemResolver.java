package ice.catrealmadditions.wiki;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomItem;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves hovered {@link ItemStack}s to CatRealm Wiki entries using Gateway custom item indices
 * and model path rules. Returns empty for items that have no documented Wiki entry.
 */
public final class WikiItemResolver {
	private record CustomModelKey(Item item, CustomModelData customModelData) {
	}

	private static boolean initialized;
	private static volatile Map<Identifier, String> byItemModel = Map.of();
	private static volatile Map<CustomModelKey, String> byCustomModelData = Map.of();
	private static volatile Map<String, String> byNormalizedName = Map.of();
	private static volatile Map<String, ItemStack> displayStackByKey = Map.of();

	private WikiItemResolver() {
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
		byItemModel = Map.of();
		byCustomModelData = Map.of();
		byNormalizedName = Map.of();
		displayStackByKey = Map.of();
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
		ItemStack stack = displayStackByKey.get(itemKey.trim().toLowerCase(Locale.ROOT));
		return stack != null && !stack.isEmpty() ? stack : ItemStack.EMPTY;
	}

	public static Optional<WikiData.ResolvedEntry> resolve(@Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return Optional.empty();
		}
		WikiData.WikiIndex index = WikiDataManager.get().getIndex();
		if (index.isEmpty()) {
			return Optional.empty();
		}

		// 1. ITEM_MODEL exact Gateway match, then path-based rule / model alias
		Identifier itemModel = stack.get(DataComponents.ITEM_MODEL);
		if (itemModel != null) {
			WikiData.ResolvedEntry match = resolveKeyOrModelPath(byItemModel.get(itemModel), itemModel.getPath(), index);
			if (match != null) {
				return Optional.of(match);
			}
		}

		// 2. CUSTOM_MODEL_DATA Gateway match, then string model path entries
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (cmd != null) {
			WikiData.ResolvedEntry direct = index.resolveByKey(byCustomModelData.get(new CustomModelKey(stack.getItem(), cmd)));
			if (direct != null) {
				return Optional.of(direct);
			}
			for (String str : cmd.strings()) {
				WikiData.ResolvedEntry fromPath = resolveByModelPath(str, index);
				if (fromPath != null) {
					return Optional.of(fromPath);
				}
			}
		}

		// 3. Explicit display name fallback (strips dynamic star suffixes like "星界羅盤 ★★★★★")
		if (CatRealmDisplayItemResolver.hasExplicitName(stack)) {
			String normalizedName = normalizeDisplayName(stack.getHoverName().getString());
			if (!normalizedName.isEmpty()) {
				WikiData.ResolvedEntry gatewayByName = index.resolveByKey(byNormalizedName.get(normalizedName));
				if (gatewayByName != null) {
					return Optional.of(gatewayByName);
				}
				// O(1) fallback across all Wiki weapons and items (works offline or before Gateway items sync)
				WikiData.ResolvedEntry wikiByName = index.resolveByNormalizedName(normalizedName);
				if (wikiByName != null) {
					return Optional.of(wikiByName);
				}
			}
		}

		return Optional.empty();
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
		String aliasKey = index.modelAliases().get(normalized);
		if (aliasKey != null) {
			return index.resolveByKey(aliasKey);
		}
		for (Map.Entry<String, String> entry : index.modelAliases().entrySet()) {
			String alias = entry.getKey();
			if (normalized.length() > alias.length()
					&& normalized.charAt(normalized.length() - alias.length() - 1) == '/'
					&& normalized.endsWith(alias)) {
				return index.resolveByKey(entry.getValue());
			}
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
		byItemModel = Map.copyOf(nextModels);
		byCustomModelData = Map.copyOf(nextCmd);
		byNormalizedName = Map.copyOf(nextNames);
		displayStackByKey = Map.copyOf(nextStacks);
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
		if (CatRealmDisplayItemResolver.hasExplicitName(stack)) {
			String name = normalizeDisplayName(stack.getHoverName().getString());
			if (!name.isEmpty()) {
				names.putIfAbsent(name, itemKey);
			}
		}
	}
}
