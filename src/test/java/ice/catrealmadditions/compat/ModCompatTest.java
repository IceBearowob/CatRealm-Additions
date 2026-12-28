package ice.catrealmadditions.compat;

import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModCompatTest {
	@AfterEach
	void resetModLoaderHook() {
		ModCompat.resetModLoadedCheckerForTest();
	}

	@Test
	void nothingSkippedWhenNoConflictingModsLoaded() {
		ModCompat.setModLoadedCheckerForTest(Set.of()::contains);

		assertFalse(ModCompat.isMyCompassLoaded());
		assertFalse(ModCompat.shouldSkipSpecialSync());
		assertFalse(ModCompat.shouldSkipEmojiSync());
		assertFalse(ModCompat.shouldSkipMobHud());
		assertFalse(ModCompat.shouldSkipWhisperReply());
		assertFalse(ModCompat.shouldSkipMailLinks());
		assertNull(ModCompat.getSpecialSyncConflictModId());
		assertNull(ModCompat.getEmojiSyncConflictModId());
		assertNull(ModCompat.getMobHudConflictModId());
		assertNull(ModCompat.getWhisperReplyConflictModId());
		assertNull(ModCompat.getMailLinksConflictModId());
	}

	@Test
	void myCompassDisablesSpecialEmojiMobHudMailAndWhisperReply() {
		ModCompat.setModLoadedCheckerForTest(Set.of(ModCompat.MYCOMPASS_MOD_ID)::contains);

		assertTrue(ModCompat.isMyCompassLoaded());
		assertTrue(ModCompat.shouldSkipSpecialSync());
		assertTrue(ModCompat.shouldSkipEmojiSync());
		assertTrue(ModCompat.shouldSkipMobHud());
		assertTrue(ModCompat.shouldSkipWhisperReply());
		assertTrue(ModCompat.shouldSkipMailLinks());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getSpecialSyncConflictModId());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getEmojiSyncConflictModId());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getMobHudConflictModId());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getWhisperReplyConflictModId());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getMailLinksConflictModId());
	}

	@Test
	void officialSpecialSyncWithMyCompassReportsOfficialForSpecialAndMobHud() {
		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.MYCOMPASS_MOD_ID,
				ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID
		)::contains);

		assertTrue(ModCompat.shouldSkipSpecialSync());
		assertEquals(ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID, ModCompat.getSpecialSyncConflictModId());
		assertTrue(ModCompat.shouldSkipEmojiSync());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getEmojiSyncConflictModId());
		assertTrue(ModCompat.shouldSkipMobHud());
		assertEquals(ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID, ModCompat.getMobHudConflictModId());
		assertTrue(ModCompat.shouldSkipWhisperReply());
	}

	@Test
	void officialEmojiSyncTakesPrecedenceOverMyCompassForReporting() {
		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.MYCOMPASS_MOD_ID,
				ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID
		)::contains);

		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getSpecialSyncConflictModId());
		assertEquals(ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID, ModCompat.getEmojiSyncConflictModId());
		assertTrue(ModCompat.shouldSkipMobHud());
		assertEquals(ModCompat.MYCOMPASS_MOD_ID, ModCompat.getMobHudConflictModId());
		assertTrue(ModCompat.shouldSkipWhisperReply());
	}

	@Test
	void officialModsAloneSkipSpecialEmojiAndMobHudAppropriately() {
		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID
		)::contains);

		assertTrue(ModCompat.shouldSkipSpecialSync());
		assertEquals(ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID, ModCompat.getSpecialSyncConflictModId());
		assertFalse(ModCompat.shouldSkipEmojiSync());
		assertTrue(ModCompat.shouldSkipMobHud());
		assertEquals(ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID, ModCompat.getMobHudConflictModId());
		assertFalse(ModCompat.shouldSkipWhisperReply());
		assertFalse(ModCompat.shouldSkipMailLinks());

		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID
		)::contains);

		assertFalse(ModCompat.shouldSkipSpecialSync());
		assertTrue(ModCompat.shouldSkipEmojiSync());
		assertEquals(ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID, ModCompat.getEmojiSyncConflictModId());
		assertFalse(ModCompat.shouldSkipMobHud());
		assertFalse(ModCompat.shouldSkipWhisperReply());
		assertFalse(ModCompat.shouldSkipMailLinks());
	}

	@Test
	void gatewayItemsStillSyncForWikiAndXaeroWhenSpecialSyncOrMyCompassLoaded() {
		ModCompat.setModLoadedCheckerForTest(Set.of(
				ModCompat.MYCOMPASS_MOD_ID,
				ModCompat.XAERO_MINIMAP_MOD_ID
		)::contains);

		CatRealmConfig cfg = new CatRealmConfig();
		assertTrue(CatRealmGatewayBridge.needsItemsSync(cfg));

		cfg.wiki.enabled = false;
		assertTrue(CatRealmGatewayBridge.needsItemsSync(cfg));

		cfg.xaeroRadar.showFurniture = false;
		assertFalse(CatRealmGatewayBridge.needsItemsSync(cfg));

		ModCompat.setModLoadedCheckerForTest(Set.of(ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID)::contains);
		cfg.wiki.enabled = true;
		assertTrue(CatRealmGatewayBridge.needsItemsSync(cfg));
	}
}
