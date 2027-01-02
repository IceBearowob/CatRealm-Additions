package ice.catrealmsync.config;

import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.util.LegacyConfigMigrator;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmSyncConfigTest {
	@AfterEach
	void resetCompat() {
		ModCompat.resetModLoadedCheckerForTest();
	}

	@Test
	void defaultsAndSanitizeBounds() {
		CatRealmSyncConfig cfg = CatRealmSyncConfig.fromJson("""
				{
				  "emojiSync": { "splitSendIntervalMs": -5, "maxRecentEmojis": 999 },
				  "mobHud": { "refreshIntervalMs": 100 }
				}
				""");
		assertTrue(cfg.specialSync.enabled);
		assertEquals(0, cfg.emojiSync.splitSendIntervalMs);
		assertEquals(128, cfg.emojiSync.maxRecentEmojis);
		assertEquals(500, cfg.mobHud.refreshIntervalMs);
		assertTrue(cfg.xaeroRadar.enabled);
		assertTrue(cfg.xaeroRadar.showFurniture);
	}

	@Test
	void copyIsolatesDraftMutations() {
		CatRealmSyncConfig original = new CatRealmSyncConfig();
		CatRealmSyncConfig draft = original.copy();
		assertNotSame(original.specialSync, draft.specialSync);
		assertNotSame(original.emojiSync, draft.emojiSync);
		assertNotSame(original.mobHud, draft.mobHud);
		assertNotSame(original.xaeroRadar, draft.xaeroRadar);
		draft.xaeroRadar.showFurniture = false;
		assertTrue(original.xaeroRadar.showFurniture);
	}

	@Test
	void migratesSectionsFromLegacyAdditionsConfig(@TempDir Path tempDir) throws IOException {
		Files.writeString(tempDir.resolve(LegacyConfigMigrator.LEGACY_CONFIG_FILE), """
				{
				  "specialSync": { "enabled": false, "addCatRealmTabs": false, "addToVanillaTabs": true },
				  "emojiSync": { "maxRecentEmojis": 16 },
				  "mobHud": { "customBlocks": false, "refreshIntervalMs": 1200 },
				  "xaeroRadar": { "showFurniture": false }
				}
				""", StandardCharsets.UTF_8);

		CatRealmSyncConfig migrated = CatRealmSyncConfig.readOrMigrateFromPath(tempDir.resolve("catrealm-sync.json"));
		assertFalse(migrated.specialSync.enabled);
		assertFalse(migrated.specialSync.addCatRealmTabs);
		assertEquals(16, migrated.emojiSync.maxRecentEmojis);
		assertFalse(migrated.mobHud.customBlocks);
		assertEquals(1200, migrated.mobHud.refreshIntervalMs);
		assertFalse(migrated.xaeroRadar.showFurniture);
	}

	@Test
	void gatewayItemsStillSyncForXaeroFurnitureWhenSpecialSyncOrMyCompassLoaded() {
		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.MYCOMPASS_MOD_ID,
				ModCompat.XAERO_MINIMAP_MOD_ID
		)::contains);

		CatRealmSyncConfig cfg = new CatRealmSyncConfig();
		assertTrue(SyncGatewayBridge.needsItemsSync(cfg));

		cfg.xaeroRadar.showFurniture = false;
		assertFalse(SyncGatewayBridge.needsItemsSync(cfg));
	}

	@Test
	void mobHudOnlyItemsAndBlocksRequireJadeMod() {
		ModCompat.setModLoadedCheckerForTest(Set.<String>of()::contains);
		CatRealmSyncConfig cfg = new CatRealmSyncConfig();
		cfg.specialSync.enabled = false;
		assertFalse(SyncGatewayBridge.needsItemsSync(cfg));
		assertFalse(SyncGatewayBridge.needsBlocksSync(cfg));

		ModCompat.setModLoadedCheckerForTest(Set.of(ModCompat.JADE_MOD_ID)::contains);
		assertTrue(SyncGatewayBridge.needsItemsSync(cfg));
		assertTrue(SyncGatewayBridge.needsBlocksSync(cfg));

		ModCompat.setModLoadedCheckerForTest(Set.of(ModCompat.JADE_MOD_ID, ModCompat.MYCOMPASS_MOD_ID)::contains);
		assertFalse(SyncGatewayBridge.needsItemsSync(cfg));
		assertFalse(SyncGatewayBridge.needsBlocksSync(cfg));
	}
}
