package ice.catrealmadditions.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmConfigTest {
	@Test
	void defaultsAreEnabledAndWithinBounds() {
		CatRealmConfig cfg = new CatRealmConfig();
		cfg.sanitize();
		assertTrue(cfg.chatLinks.enabled);
		assertTrue(cfg.chatLinks.commandLinks);
		assertFalse(cfg.chatLinks.skipCommandConfirm);
		assertTrue(cfg.chatLinks.webLinks);
		assertTrue(cfg.chatLinks.playerLinks);
		assertTrue(cfg.chatLinks.showPlayerUuid);
		assertTrue(cfg.chatLinks.showPlayerHeads);
		assertTrue(cfg.chatLinks.mailLinks);
		assertTrue(cfg.chatLinks.whisperReply);
		assertTrue(cfg.chatLog.enabled);
		assertTrue(cfg.publicWarp.enabled);
		assertTrue(cfg.sound.enabled);
		assertEquals(1.0, cfg.sound.musicVolume);
		assertEquals(1.0, cfg.sound.sfxVolume);
		assertTrue(cfg.gui.mailComposeSplitClick);
	}

	@Test
	void clampsSoundVolumesAndToleratesLegacyUnknownFields() {
		String legacyJson = """
				{
				  "specialSync": { "enabled": false },
				  "wiki": { "enabled": false },
				  "chatLinks": { "enabled": true, "skipCommandConfirm": true },
				  "chatLog": { "enabled": false },
				  "publicWarp": { "enabled": false },
				  "sound": { "enabled": false, "musicVolume": 2.5, "sfxVolume": -0.3 },
				  "gui": { "mailComposeSplitClick": false }
				}
				""";
		CatRealmConfig cfg = CatRealmConfig.fromJson(legacyJson);
		assertTrue(cfg.chatLinks.skipCommandConfirm);
		assertFalse(cfg.chatLog.enabled);
		assertFalse(cfg.publicWarp.enabled);
		assertFalse(cfg.sound.enabled);
		assertEquals(1.0, cfg.sound.musicVolume);
		assertEquals(0.0, cfg.sound.sfxVolume);
		assertFalse(cfg.gui.mailComposeSplitClick);
	}

	@Test
	void missingNewSectionsFallBackToDefaults() {
		String olderAdditionsJson = """
				{
				  "chatLinks": { "enabled": true },
				  "sound": { "musicVolume": 0.5, "sfxVolume": 0.5 },
				  "gui": { "mailComposeSplitClick": true }
				}
				""";
		CatRealmConfig cfg = CatRealmConfig.fromJson(olderAdditionsJson);
		assertTrue(cfg.chatLog.enabled);
		assertTrue(cfg.publicWarp.enabled);
		assertTrue(cfg.sound.enabled);
	}

	@Test
	void copyIsolatesDraftMutations() {
		CatRealmConfig original = new CatRealmConfig();
		CatRealmConfig draft = original.copy();
		assertNotSame(original.chatLinks, draft.chatLinks);
		assertNotSame(original.chatLog, draft.chatLog);
		assertNotSame(original.publicWarp, draft.publicWarp);
		assertNotSame(original.sound, draft.sound);
		assertNotSame(original.gui, draft.gui);
		draft.chatLinks.enabled = false;
		draft.chatLog.enabled = false;
		draft.publicWarp.enabled = false;
		draft.sound.enabled = false;
		assertTrue(original.chatLinks.enabled);
		assertTrue(original.chatLog.enabled);
		assertTrue(original.publicWarp.enabled);
		assertTrue(original.sound.enabled);
	}
}
