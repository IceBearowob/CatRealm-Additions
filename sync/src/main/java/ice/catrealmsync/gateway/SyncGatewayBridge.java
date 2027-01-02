package ice.catrealmsync.gateway;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomBlock;
import cat.realm.gateway.api.CustomItem;
import cat.realm.gateway.api.Emoji;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmsync.CatRealmSyncClient;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.emoji.EmojiChatDispatcher;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import ice.catrealmsync.mobhud.CatRealmRadarMobService;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Bridges CatrealmGateway lifecycle and on-demand sections (items, emojis, blocks) into CatRealm Sync.
 */
public final class SyncGatewayBridge {
	public enum SyncState {
		IDLE("未同步"),
		LOADING("同步中"),
		LOADED("已同步"),
		UNSUPPORTED("伺服器未提供"),
		SKIPPED("已略過（由其他模組接管）"),
		FAILED("同步失敗");

		private final String displayName;

		SyncState(String displayName) {
			this.displayName = displayName;
		}

		public String displayName() {
			return displayName;
		}
	}

	private static final class SectionSlot {
		private final String label;
		private final AtomicLong generation = new AtomicLong();
		private volatile boolean skipped;
		private volatile SyncState state = SyncState.IDLE;
		private volatile @Nullable String lastError;

		private SectionSlot(String label) {
			this.label = label;
		}

		private void configureSkipped(boolean skip) {
			this.skipped = skip;
			if (skip) {
				this.state = SyncState.SKIPPED;
			}
		}

		private void onClosed(@Nullable Runnable clearedHandler) {
			this.generation.incrementAndGet();
			if (!this.skipped) {
				this.state = SyncState.IDLE;
				this.lastError = null;
				if (clearedHandler != null) {
					clearedHandler.run();
				}
			}
		}

		private void onLoaded() {
			this.state = SyncState.LOADED;
			this.lastError = null;
		}

		private CompletableFuture<Void> request(Supplier<CompletableFuture<Void>> call) {
			if (this.skipped) {
				return CompletableFuture.completedFuture(null);
			}
			if (!CatrealmGateway.get().isReady()) {
				return CompletableFuture.failedFuture(new IllegalStateException("CatrealmGateway is not ready"));
			}
			long reqGen = this.generation.incrementAndGet();
			this.state = SyncState.LOADING;
			this.lastError = null;
			return call.get().whenComplete((ignored, error) -> {
				if (this.generation.get() != reqGen) {
					return;
				}
				if (error != null) {
					Throwable cause = unwrap(error);
					if (cause instanceof UnsupportedOperationException) {
						this.state = SyncState.UNSUPPORTED;
					} else if (gatewayReady) {
						this.state = SyncState.FAILED;
					} else {
						this.state = SyncState.IDLE;
					}
					this.lastError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
					CatRealmSyncClient.LOGGER.warn("[CRSync] Failed to request CatRealm {}: {}", this.label, this.lastError);
				} else if (this.state == SyncState.LOADING) {
					this.state = SyncState.LOADED;
				}
			});
		}
	}

	private static boolean initialized;
	private static volatile boolean gatewayReady;
	private static volatile boolean specialSyncSkipped;
	private static final SectionSlot ITEMS = new SectionSlot("items");
	private static final SectionSlot EMOJIS = new SectionSlot("emojis");
	private static final SectionSlot BLOCKS = new SectionSlot("blocks");

	private static @Nullable Consumer<List<CustomItem>> itemsLoadedHandler;
	private static @Nullable Runnable itemsClearedHandler;
	private static @Nullable Consumer<List<Emoji>> emojisLoadedHandler;
	private static @Nullable Runnable emojisClearedHandler;
	private static @Nullable Consumer<List<CustomBlock>> blocksLoadedHandler;
	private static @Nullable Runnable blocksClearedHandler;

	private SyncGatewayBridge() {
	}

	public static void setItemsHandlers(Consumer<List<CustomItem>> onLoaded, Runnable onCleared) {
		itemsLoadedHandler = onLoaded;
		itemsClearedHandler = onCleared;
	}

	public static void setEmojisHandlers(Consumer<List<Emoji>> onLoaded, Runnable onCleared) {
		emojisLoadedHandler = onLoaded;
		emojisClearedHandler = onCleared;
	}

	public static void setBlocksHandlers(Consumer<List<CustomBlock>> onLoaded, Runnable onCleared) {
		blocksLoadedHandler = onLoaded;
		blocksClearedHandler = onCleared;
	}

	public static void init(boolean skipItems, boolean skipEmojis, boolean skipBlocks) {
		if (initialized) {
			return;
		}
		initialized = true;
		// Keep Gateway items requestable even when Creative Tabs are skipped: MobHud and Xaero radar still index items,
		// and CatrealmGateway deduplicates section requests across mods within a 30s window.
		specialSyncSkipped = skipItems;
		EMOJIS.configureSkipped(skipEmojis);
		BLOCKS.configureSkipped(skipBlocks);

		CatrealmGateway gateway = CatrealmGateway.get();
		gateway.onReady(() -> {
			gatewayReady = true;
			if (ModCompat.isXaeroMinimapLoaded()) {
				CatRealmRadarMobService.refreshActiveState();
			}
			CatRealmSyncClient.LOGGER.info("[CRSync] CatrealmGateway ready; requesting configured sections.");
			requestConfiguredSections();
		});

		gateway.onClosed(() -> {
			gatewayReady = false;
			ITEMS.onClosed(itemsClearedHandler);
			EMOJIS.onClosed(emojisClearedHandler);
			BLOCKS.onClosed(blocksClearedHandler);
			EmojiChatDispatcher.clear();
			CatRealmMobLookService.clear();
			if (ModCompat.isXaeroMinimapLoaded()) {
				CatRealmRadarMobService.clear();
			}
			CatRealmSyncClient.LOGGER.info("[CRSync] CatrealmGateway closed; cleared synced data.");
		});

		gateway.items().onLoaded(() -> {
			List<CustomItem> items = gateway.items().all();
			ITEMS.onLoaded();
			if (itemsLoadedHandler != null) {
				itemsLoadedHandler.accept(items);
			}
		});

		if (!EMOJIS.skipped) {
			gateway.emojis().onLoaded(() -> {
				List<Emoji> emojis = gateway.emojis().all();
				EMOJIS.onLoaded();
				if (emojisLoadedHandler != null) {
					emojisLoadedHandler.accept(emojis);
				}
			});
		}

		if (!BLOCKS.skipped) {
			gateway.blocks().onLoaded(() -> {
				List<CustomBlock> blocks = gateway.blocks().all();
				BLOCKS.onLoaded();
				if (blocksLoadedHandler != null) {
					blocksLoadedHandler.accept(blocks);
				}
			});
		}
	}

	public static boolean isGatewayReady() {
		return gatewayReady && CatrealmGateway.get().isReady();
	}

	public static boolean isItemsSkipped() {
		return specialSyncSkipped || ModCompat.shouldSkipSpecialSync();
	}

	public static boolean needsItemsSync(CatRealmSyncConfig config) {
		return (!isItemsSkipped() && config.specialSync.enabled)
				|| (ModCompat.isModLoaded(ModCompat.JADE_MOD_ID) && !ModCompat.shouldSkipMobHud() && config.mobHud.enabled)
				|| (ModCompat.isXaeroMinimapLoaded() && config.xaeroRadar.enabled && config.xaeroRadar.showFurniture);
	}

	public static boolean needsBlocksSync(CatRealmSyncConfig config) {
		return !BLOCKS.skipped
				&& ModCompat.isModLoaded(ModCompat.JADE_MOD_ID)
				&& !ModCompat.shouldSkipMobHud()
				&& config.mobHud.enabled
				&& config.mobHud.customBlocks;
	}

	public static boolean hasAnyConfiguredSection(CatRealmSyncConfig config) {
		return needsItemsSync(config)
				|| (!EMOJIS.skipped && config.emojiSync.enabled)
				|| needsBlocksSync(config);
	}

	public static boolean isEmojisSkipped() {
		return EMOJIS.skipped;
	}

	public static boolean isBlocksSkipped() {
		return BLOCKS.skipped;
	}

	public static SyncState getItemsState() {
		return ITEMS.state;
	}

	public static SyncState getEmojisState() {
		return EMOJIS.state;
	}

	public static SyncState getBlocksState() {
		return BLOCKS.state;
	}

	public static @Nullable String getLastItemsError() {
		return ITEMS.lastError;
	}

	public static @Nullable String getLastEmojisError() {
		return EMOJIS.lastError;
	}

	public static @Nullable String getLastBlocksError() {
		return BLOCKS.lastError;
	}

	public static boolean requestConfiguredSections() {
		return requestConfiguredSections(CatRealmSyncConfig.get());
	}

	public static boolean requestConfiguredSections(CatRealmSyncConfig config) {
		boolean requested = false;
		if (needsItemsSync(config)) {
			requestItems();
			requested = true;
		}
		if (!EMOJIS.skipped && config.emojiSync.enabled) {
			requestEmojis();
			requested = true;
		}
		if (needsBlocksSync(config)) {
			requestBlocks();
			requested = true;
		}
		return requested;
	}

	public static CompletableFuture<Void> requestItems() {
		return ITEMS.request(() -> CatrealmGateway.get().items().request());
	}

	public static CompletableFuture<Void> requestEmojis() {
		return EMOJIS.request(() -> CatrealmGateway.get().emojis().request());
	}

	public static CompletableFuture<Void> requestBlocks() {
		return BLOCKS.request(() -> CatrealmGateway.get().blocks().request());
	}

	private static Throwable unwrap(Throwable error) {
		Throwable current = error;
		while (current instanceof CompletionException && current.getCause() != null) {
			current = current.getCause();
		}
		return current;
	}
}
