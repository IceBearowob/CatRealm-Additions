package ice.catrealmsync.emoji;

import ice.catrealmcore.util.LegacyConfigMigrator;

import cat.realm.gateway.api.Emoji;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import ice.catrealmsync.CatRealmSyncClient;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages synced CatRealm Discord emojis and stickers, search filtering, and recently-used history.
 */
public final class EmojiSyncManager {
	public enum CategoryTab {
		RECENT,
		EMOJI,
		STICKER
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type RECENT_LIST_TYPE = new TypeToken<List<Long>>() {
	}.getType();
	private static final String RECENT_FILE_NAME = "catrealm-sync-recent-emojis.json";

	private static final Comparator<Emoji> EMOJI_ORDER = (a, b) -> {
		int cmp = String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());
		return cmp != 0 ? cmp : Long.compare(a.id(), b.id());
	};

	private static boolean initialized;
	private static volatile Snapshot currentSnapshot = Snapshot.EMPTY;
	private static final Deque<Long> recentIds = new ArrayDeque<>();

	private EmojiSyncManager() {
	}

	public record Snapshot(
			List<Emoji> all,
			List<Emoji> emojis,
			List<Emoji> stickers,
			Map<Long, Emoji> byId
	) {
		public static final Snapshot EMPTY = new Snapshot(List.of(), List.of(), List.of(), Map.of());

		public int totalCount() {
			return all.size();
		}

		public int emojiCount() {
			return emojis.size();
		}

		public int stickerCount() {
			return stickers.size();
		}
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		loadRecentIds();
		SyncGatewayBridge.setEmojisHandlers(EmojiSyncManager::onEmojisLoaded, EmojiSyncManager::onDisconnected);
	}

	public static Snapshot getSnapshot() {
		return currentSnapshot;
	}

	public static boolean shouldShowChatButton() {
		if (!initialized || !CatRealmSyncConfig.get().emojiSync.enabled) {
			return false;
		}
		return CatRealmServerTracker.isOnCatRealm()
				|| SyncGatewayBridge.isGatewayReady()
				|| currentSnapshot.totalCount() > 0;
	}

	public static Snapshot buildSnapshot(@Nullable Collection<Emoji> rawEmojis) {
		if (rawEmojis == null || rawEmojis.isEmpty()) {
			return Snapshot.EMPTY;
		}

		List<Emoji> validAll = new ArrayList<>(rawEmojis.size());
		List<Emoji> emojis = new ArrayList<>();
		List<Emoji> stickers = new ArrayList<>();
		Map<Long, Emoji> byId = new HashMap<>(rawEmojis.size());

		for (Emoji emoji : rawEmojis) {
			if (!EmojiChatHelper.isAllowedDiscordUri(emoji.message())
					|| !EmojiChatHelper.isAllowedDiscordUri(emoji.image())) {
				continue;
			}
			validAll.add(emoji);
			byId.putIfAbsent(emoji.id(), emoji);
			if (emoji.sticker()) {
				stickers.add(emoji);
			} else {
				emojis.add(emoji);
			}
		}

		validAll.sort(EMOJI_ORDER);
		emojis.sort(EMOJI_ORDER);
		stickers.sort(EMOJI_ORDER);

		return new Snapshot(
				List.copyOf(validAll),
				List.copyOf(emojis),
				List.copyOf(stickers),
				Map.copyOf(byId)
		);
	}

	public static List<Emoji> query(CategoryTab tab, @Nullable String searchQuery) {
		Snapshot snapshot = currentSnapshot;
		boolean hasSearch = searchQuery != null && !searchQuery.isBlank();

		List<Emoji> source = switch (tab) {
			case RECENT -> hasSearch ? snapshot.all() : getRecentEmojis(snapshot);
			case EMOJI -> snapshot.emojis();
			case STICKER -> snapshot.stickers();
		};

		if (!hasSearch) {
			return source;
		}

		List<Emoji> filtered = new ArrayList<>();
		for (Emoji emoji : source) {
			if (EmojiChatHelper.matchesQuery(emoji, searchQuery)) {
				filtered.add(emoji);
			}
		}
		return filtered;
	}

	public static boolean hasRecentEmojis() {
		return !getRecentEmojis(currentSnapshot).isEmpty();
	}

	public static synchronized void recordUsage(long emojiId) {
		int maxRecent = CatRealmSyncConfig.get().emojiSync.maxRecentEmojis;
		if (maxRecent <= 0) {
			return;
		}
		recentIds.remove(emojiId);
		recentIds.addFirst(emojiId);
		while (recentIds.size() > maxRecent) {
			recentIds.removeLast();
		}
		saveRecentIds();
	}

	public static synchronized void trimRecentToConfig() {
		int maxRecent = CatRealmSyncConfig.get().emojiSync.maxRecentEmojis;
		boolean changed = false;
		if (maxRecent <= 0) {
			if (!recentIds.isEmpty()) {
				recentIds.clear();
				changed = true;
			}
		} else {
			while (recentIds.size() > maxRecent) {
				recentIds.removeLast();
				changed = true;
			}
		}
		if (changed) {
			saveRecentIds();
		}
	}

	private static synchronized List<Emoji> getRecentEmojis(Snapshot snapshot) {
		if (recentIds.isEmpty() || snapshot.byId().isEmpty()) {
			return List.of();
		}
		List<Emoji> result = new ArrayList<>(recentIds.size());
		for (Long id : recentIds) {
			Emoji emoji = snapshot.byId().get(id);
			if (emoji != null) {
				result.add(emoji);
			}
		}
		return result;
	}

	private static void onEmojisLoaded(List<Emoji> emojis) {
		Snapshot next = buildSnapshot(emojis);
		currentSnapshot = next;
		int rawCount = emojis.size();
		int dropped = rawCount - next.totalCount();
		if (dropped > 0) {
			CatRealmSyncClient.LOGGER.warn(
					"[CRAdd] EmojiSync loaded {} emojis and {} stickers (skipped {} invalid entries).",
					next.emojiCount(),
					next.stickerCount(),
					dropped
			);
		} else {
			CatRealmSyncClient.LOGGER.info(
					"[CRAdd] EmojiSync loaded {} emojis and {} stickers.",
					next.emojiCount(),
					next.stickerCount()
			);
		}
	}

	private static void onDisconnected() {
		currentSnapshot = Snapshot.EMPTY;
		EmojiImageCache.get().clearGpuCache();
	}

	private static Path getRecentFilePath() {
		Path configDir = FabricLoader.getInstance().getConfigDir(); Path target = configDir.resolve(RECENT_FILE_NAME); LegacyConfigMigrator.copyFileIfAbsent(target, configDir.resolve("catrealm-additions-recent-emojis.json")); return target;
	}

	private static synchronized void loadRecentIds() {
		Path path = getRecentFilePath();
		recentIds.clear();
		if (!Files.exists(path)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			List<Long> parsed = GSON.fromJson(reader, RECENT_LIST_TYPE);
			if (parsed != null) {
				int max = CatRealmSyncConfig.get().emojiSync.maxRecentEmojis;
				for (Long id : parsed) {
					if (id != null && recentIds.size() < max && !recentIds.contains(id)) {
						recentIds.addLast(id);
					}
				}
			}
		} catch (IOException | JsonParseException e) {
			CatRealmSyncClient.LOGGER.warn("[CRAdd] Failed to read recent emojis from {}", path, e);
		}
	}

	private static void saveRecentIds() {
		Path path = getRecentFilePath();
		List<Long> snapshot = List.copyOf(recentIds);
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(snapshot, RECENT_LIST_TYPE, writer);
			}
		} catch (IOException e) {
			CatRealmSyncClient.LOGGER.warn("[CRAdd] Failed to save recent emojis to {}", path, e);
		}
	}
}
