package ice.catrealmadditions.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmConfigTest {
	@Test
	void defaultsEnableVanillaTabPlacementAndCoreFeatures() {
		CatRealmConfig config = new CatRealmConfig();
		assertTrue(config.specialSync.enabled);
		assertTrue(config.specialSync.addCatRealmTabs);
		assertTrue(config.specialSync.addToVanillaTabs);
		assertTrue(config.emojiSync.enabled);
		assertTrue(config.emojiSync.animateGifOnHover);
		assertTrue(config.emojiSync.keepChannelPrefix);
		assertTrue(config.emojiSync.closeChatAfterSend);
		assertEquals(1050, config.emojiSync.splitSendIntervalMs);
		assertEquals(24, config.emojiSync.maxRecentEmojis);
		assertTrue(config.chatLinks.enabled);
		assertTrue(config.chatLinks.commandLinks);
		assertFalse(config.chatLinks.skipCommandConfirm);
		assertTrue(config.chatLinks.webLinks);
		assertTrue(config.chatLinks.playerLinks);
		assertTrue(config.chatLinks.showPlayerUuid);
		assertTrue(config.chatLinks.showPlayerHeads);
		assertTrue(config.chatLinks.mailLinks);
		assertTrue(config.chatLinks.whisperReply);
		assertTrue(config.mobHud.enabled);
		assertTrue(config.mobHud.customBlocks);
		assertEquals(500, config.mobHud.refreshIntervalMs);
		assertTrue(config.xaeroRadar.enabled);
		assertTrue(config.xaeroRadar.showFurniture);
		assertTrue(config.xaeroRadar.showManaBalls);
		assertTrue(config.xaeroRadar.showMagicCircles);
		assertTrue(config.xaeroRadar.showMagicEntities);
		assertTrue(config.xaeroRadar.showMagicSummons);
		assertTrue(config.wiki.enabled);
		assertTrue(config.wiki.playSkillPreview);
		assertFalse(config.wiki.skipPonderAnimation);
		assertEquals(1.0, config.sound.musicVolume);
		assertEquals(1.0, config.sound.sfxVolume);
		assertTrue(config.gui.mailComposeSplitClick);
	}

	@Test
	void sanitizeClampsOutOfRangeValuesAndRecoversNullSections() {
		CatRealmConfig config = new CatRealmConfig();
		config.specialSync = null;
		config.chatLinks = null;
		config.mobHud = null;
		config.xaeroRadar = null;
		config.wiki = null;
		config.sound = null;
		config.gui = null;
		config.emojiSync.splitSendIntervalMs = 99999;
		config.emojiSync.maxRecentEmojis = -5;
		config.sanitize();

		assertTrue(config.specialSync.enabled);
		assertTrue(config.specialSync.addToVanillaTabs);
		assertTrue(config.chatLinks.enabled);
		assertFalse(config.chatLinks.skipCommandConfirm);
		assertTrue(config.chatLinks.webLinks);
		assertTrue(config.chatLinks.showPlayerHeads);
		assertTrue(config.chatLinks.mailLinks);
		assertTrue(config.chatLinks.whisperReply);
		assertTrue(config.mobHud.enabled);
		assertTrue(config.mobHud.customBlocks);
		assertEquals(500, config.mobHud.refreshIntervalMs);
		assertTrue(config.xaeroRadar.enabled);
		assertTrue(config.xaeroRadar.showFurniture);
		assertTrue(config.xaeroRadar.showManaBalls);
		assertTrue(config.xaeroRadar.showMagicCircles);
		assertTrue(config.xaeroRadar.showMagicEntities);
		assertTrue(config.xaeroRadar.showMagicSummons);
		assertTrue(config.wiki.enabled);
		assertTrue(config.wiki.playSkillPreview);
		assertFalse(config.wiki.skipPonderAnimation);
		assertEquals(1.0, config.sound.musicVolume);
		assertEquals(1.0, config.sound.sfxVolume);
		assertTrue(config.gui.mailComposeSplitClick);
		assertEquals(10000, config.emojiSync.splitSendIntervalMs);
		assertEquals(0, config.emojiSync.maxRecentEmojis);

		config.emojiSync.splitSendIntervalMs = -100;
		config.emojiSync.maxRecentEmojis = 500;
		config.mobHud.refreshIntervalMs = 100;
		config.sanitize();
		assertEquals(0, config.emojiSync.splitSendIntervalMs);
		assertEquals(128, config.emojiSync.maxRecentEmojis);
		assertEquals(500, config.mobHud.refreshIntervalMs);

		config.mobHud.refreshIntervalMs = 99999;
		config.sound.musicVolume = -0.5;
		config.sound.sfxVolume = 2.5;
		config.sanitize();
		assertEquals(5000, config.mobHud.refreshIntervalMs);
		assertEquals(0.0, config.sound.musicVolume);
		assertEquals(1.0, config.sound.sfxVolume);

		config.sound.musicVolume = Double.NaN;
		config.sound.sfxVolume = Double.NEGATIVE_INFINITY;
		config.sanitize();
		assertEquals(1.0, config.sound.musicVolume);
		assertEquals(1.0, config.sound.sfxVolume);
	}

	@Test
	void fromJsonIgnoresRemovedLegacyCacheFields() {
		String legacyJson = """
				{
				  "specialSync": {
				    "enabled": true,
				    "addCatRealmTabs": true,
				    "addToVanillaTabs": false
				  },
				  "emojiSync": {
				    "enabled": true,
				    "animateGifOnHover": false,
				    "keepChannelPrefix": true,
				    "closeChatAfterSend": false,
				    "splitSendIntervalMs": 1500,
				    "maxGpuTextures": 512,
				    "maxDiskCacheEntries": 4000,
				    "maxRecentEmojis": 40
				  }
				}
				""";

		CatRealmConfig parsed = CatRealmConfig.fromJson(legacyJson);
		assertFalse(parsed.specialSync.addToVanillaTabs);
		assertFalse(parsed.emojiSync.animateGifOnHover);
		assertFalse(parsed.emojiSync.closeChatAfterSend);
		assertEquals(1500, parsed.emojiSync.splitSendIntervalMs);
		assertEquals(40, parsed.emojiSync.maxRecentEmojis);

		String serialized = parsed.toJson();
		assertFalse(serialized.contains("maxGpuTextures"));
		assertFalse(serialized.contains("maxDiskCacheEntries"));
	}

	@Test
	void copyProducesIsolatedDraft() {
		CatRealmConfig original = new CatRealmConfig();
		CatRealmConfig draft = original.copy();
		draft.specialSync.enabled = false;
		draft.emojiSync.maxRecentEmojis = 8;
		draft.chatLinks.commandLinks = false;
		draft.chatLinks.skipCommandConfirm = true;
		draft.chatLinks.webLinks = false;
		draft.chatLinks.showPlayerHeads = false;
		draft.chatLinks.whisperReply = false;
		draft.mobHud.enabled = false;
		draft.mobHud.customBlocks = false;
		draft.mobHud.refreshIntervalMs = 1200;
		draft.xaeroRadar.enabled = false;
		draft.xaeroRadar.showFurniture = false;
		draft.xaeroRadar.showManaBalls = false;
		draft.xaeroRadar.showMagicCircles = false;
		draft.xaeroRadar.showMagicEntities = false;
		draft.xaeroRadar.showMagicSummons = false;
		draft.wiki.enabled = false;
		draft.wiki.playSkillPreview = false;
		draft.wiki.skipPonderAnimation = true;
		draft.sound.musicVolume = 0.25;
		draft.sound.sfxVolume = 0.6;
		draft.gui.mailComposeSplitClick = false;

		assertTrue(original.specialSync.enabled);
		assertEquals(24, original.emojiSync.maxRecentEmojis);
		assertTrue(original.chatLinks.commandLinks);
		assertFalse(original.chatLinks.skipCommandConfirm);
		assertTrue(original.chatLinks.webLinks);
		assertTrue(original.chatLinks.showPlayerHeads);
		assertTrue(original.chatLinks.whisperReply);
		assertTrue(original.mobHud.enabled);
		assertTrue(original.mobHud.customBlocks);
		assertEquals(500, original.mobHud.refreshIntervalMs);
		assertTrue(original.xaeroRadar.enabled);
		assertTrue(original.xaeroRadar.showFurniture);
		assertTrue(original.xaeroRadar.showManaBalls);
		assertTrue(original.xaeroRadar.showMagicCircles);
		assertTrue(original.xaeroRadar.showMagicEntities);
		assertTrue(original.xaeroRadar.showMagicSummons);
		assertTrue(original.wiki.enabled);
		assertTrue(original.wiki.playSkillPreview);
		assertFalse(original.wiki.skipPonderAnimation);
		assertEquals(1.0, original.sound.musicVolume);
		assertEquals(1.0, original.sound.sfxVolume);
		assertTrue(original.gui.mailComposeSplitClick);
	}
}
