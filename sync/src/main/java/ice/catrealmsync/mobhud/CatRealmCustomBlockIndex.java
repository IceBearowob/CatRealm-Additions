package ice.catrealmsync.mobhud;

import cat.realm.gateway.api.CustomBlock;
import ice.catrealmsync.CatRealmSyncClient;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Indexes CatRealm custom blocks by their client-side {@link BlockState} for O(1) HUD lookups.
 */
public final class CatRealmCustomBlockIndex {
	private static boolean initialized;
	private static volatile Map<BlockState, CustomBlock> byState = Map.of();

	private CatRealmCustomBlockIndex() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		SyncGatewayBridge.setBlocksHandlers(CatRealmCustomBlockIndex::onBlocksLoaded, CatRealmCustomBlockIndex::clear);
	}

	public static Optional<CustomBlock> find(BlockState state) {
		Map<BlockState, CustomBlock> map = byState;
		if (map.isEmpty()) {
			return Optional.empty();
		}
		CatRealmSyncConfig.MobHudConfig cfg = CatRealmSyncConfig.get().mobHud;
		if (ModCompat.shouldSkipMobHud() || SyncGatewayBridge.isBlocksSkipped()
				|| !cfg.enabled || !cfg.customBlocks || !SyncGatewayBridge.isGatewayReady()) {
			return Optional.empty();
		}
		return Optional.ofNullable(map.get(state));
	}

	public static int getBlockCount() {
		return byState.size();
	}

	public static void clear() {
		byState = Map.of();
	}

	private static void onBlocksLoaded(List<CustomBlock> blocks) {
		Map<BlockState, CustomBlock> next = new HashMap<>(blocks.size());
		for (CustomBlock block : blocks) {
			next.putIfAbsent(block.state(), block);
		}
		byState = Map.copyOf(next);
		CatRealmSyncClient.LOGGER.info("[CRAdd] Indexed {} CatRealm custom block states.", byState.size());
	}
}
