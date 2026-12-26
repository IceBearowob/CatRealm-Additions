package ice.catrealmadditions.gateway;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomItem;
import cat.realm.gateway.api.Emoji;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.config.CatRealmConfig;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Bridges CatrealmGateway lifecycle and on-demand sections (items, emojis) into CatRealm Additions.
 */
public final class CatRealmGatewayBridge {
	public enum SyncState {
		IDLE("未同步"),
		LOADING("同步中"),
		LOADED("已同步"),
		UNSUPPORTED("伺服器未提供"),
		FAILED("同步失敗");

		private final String displayName;

		SyncState(String displayName) {
			this.displayName = displayName;
		}

		public String displayName() {
			return displayName;
		}
	}

	private static boolean initialized;
	private static volatile boolean gatewayReady;
	private static volatile SyncState itemsState = SyncState.IDLE;
	private static volatile SyncState emojisState = SyncState.IDLE;
	private static volatile @Nullable String lastItemsError;
	private static volatile @Nullable String lastEmojisError;

	private static @Nullable Consumer<List<CustomItem>> itemsLoadedHandler;
	private static @Nullable Runnable itemsClearedHandler;
	private static @Nullable Consumer<List<Emoji>> emojisLoadedHandler;
	private static @Nullable Runnable emojisClearedHandler;

	private CatRealmGatewayBridge() {
	}

	public static void setItemsHandlers(Consumer<List<CustomItem>> onLoaded, Runnable onCleared) {
		itemsLoadedHandler = onLoaded;
		itemsClearedHandler = onCleared;
	}

	public static void setEmojisHandlers(Consumer<List<Emoji>> onLoaded, Runnable onCleared) {
		emojisLoadedHandler = onLoaded;
		emojisClearedHandler = onCleared;
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.onReady(() -> {
			gatewayReady = true;
			CatRealmAdditionsClient.LOGGER.info("[CRAdd] CatrealmGateway ready; requesting items and emojis.");
			requestConfiguredSections();
		});

		gateway.onClosed(() -> {
			gatewayReady = false;
			itemsState = SyncState.IDLE;
			emojisState = SyncState.IDLE;
			lastItemsError = null;
			lastEmojisError = null;
			if (itemsClearedHandler != null) {
				itemsClearedHandler.run();
			}
			if (emojisClearedHandler != null) {
				emojisClearedHandler.run();
			}
			CatRealmAdditionsClient.LOGGER.info("[CRAdd] CatrealmGateway closed; cleared synced data.");
		});

		gateway.items().onLoaded(() -> {
			List<CustomItem> items = gateway.items().all();
			itemsState = SyncState.LOADED;
			lastItemsError = null;
			if (itemsLoadedHandler != null) {
				itemsLoadedHandler.accept(items);
			}
		});

		gateway.emojis().onLoaded(() -> {
			List<Emoji> emojis = gateway.emojis().all();
			emojisState = SyncState.LOADED;
			lastEmojisError = null;
			if (emojisLoadedHandler != null) {
				emojisLoadedHandler.accept(emojis);
			}
		});
	}

	public static boolean isGatewayReady() {
		return gatewayReady && CatrealmGateway.get().isReady();
	}

	public static SyncState getItemsState() {
		return itemsState;
	}

	public static SyncState getEmojisState() {
		return emojisState;
	}

	public static @Nullable String getLastItemsError() {
		return lastItemsError;
	}

	public static @Nullable String getLastEmojisError() {
		return lastEmojisError;
	}

	public static void requestConfiguredSections() {
		CatRealmConfig config = CatRealmConfig.get();
		if (config.specialSync.enabled) {
			requestItems();
		}
		if (config.emojiSync.enabled) {
			requestEmojis();
		}
	}

	public static CompletableFuture<Void> requestItems() {
		CatrealmGateway gateway = CatrealmGateway.get();
		if (!gateway.isReady()) {
			return CompletableFuture.failedFuture(new IllegalStateException("CatrealmGateway is not ready"));
		}
		itemsState = SyncState.LOADING;
		lastItemsError = null;
		return gateway.items().request().whenComplete((ignored, error) -> {
			if (error != null) {
				Throwable cause = unwrap(error);
				if (cause instanceof UnsupportedOperationException) {
					itemsState = SyncState.UNSUPPORTED;
				} else if (gatewayReady) {
					itemsState = SyncState.FAILED;
				} else {
					itemsState = SyncState.IDLE;
				}
				lastItemsError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to request CatRealm items: {}", lastItemsError);
			} else if (itemsState == SyncState.LOADING) {
				itemsState = SyncState.LOADED;
			}
		});
	}

	public static CompletableFuture<Void> requestEmojis() {
		CatrealmGateway gateway = CatrealmGateway.get();
		if (!gateway.isReady()) {
			return CompletableFuture.failedFuture(new IllegalStateException("CatrealmGateway is not ready"));
		}
		emojisState = SyncState.LOADING;
		lastEmojisError = null;
		return gateway.emojis().request().whenComplete((ignored, error) -> {
			if (error != null) {
				Throwable cause = unwrap(error);
				if (cause instanceof UnsupportedOperationException) {
					emojisState = SyncState.UNSUPPORTED;
				} else if (gatewayReady) {
					emojisState = SyncState.FAILED;
				} else {
					emojisState = SyncState.IDLE;
				}
				lastEmojisError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
				CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to request CatRealm emojis: {}", lastEmojisError);
			} else if (emojisState == SyncState.LOADING) {
				emojisState = SyncState.LOADED;
			}
		});
	}

	private static Throwable unwrap(Throwable error) {
		Throwable current = error;
		while (current.getCause() != null && current.getClass().getName().endsWith("CompletionException")) {
			current = current.getCause();
		}
		return current;
	}
}
