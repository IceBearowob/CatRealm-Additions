package ice.catrealmadditions.sound;

import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmSoundRouterTest {
	@Test
	void classifiesCatRealmMusicByPathSourceOrStream() {
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.armageddon_war.music.two_gods", null, SoundSource.HOSTILE, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.armageddon_war.bgm.boss", null, SoundSource.AMBIENT, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.armageddon_war.two_gods", "plugins/armageddon_war/music/two_gods", SoundSource.PLAYERS, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.infinite_labyrinth.theme", null, SoundSource.MUSIC, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.infinite_labyrinth.theme", null, SoundSource.RECORDS, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("plugins.infinite_labyrinth.boss_theme", null, SoundSource.HOSTILE, true)
		);
		// Case-insensitive fast-path without toLowerCase allocations
		assertEquals(
				CatRealmSoundRouter.Category.MUSIC,
				CatRealmSoundRouter.classify("PLUGINS.ARMAGEDDON_WAR.MUSIC.BOSS", null, SoundSource.HOSTILE, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.SFX,
				CatRealmSoundRouter.classify("custom.event", "Plugins/Magic_System/Hit", SoundSource.PLAYERS, false)
		);
	}

	@Test
	void classifiesOtherPluginSoundsAsSfx() {
		assertEquals(
				CatRealmSoundRouter.Category.SFX,
				CatRealmSoundRouter.classify("plugins.magic_system.cast.fireball", null, SoundSource.HOSTILE, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.SFX,
				CatRealmSoundRouter.classify("plugins.magic_system.musician_bell", null, SoundSource.PLAYERS, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.SFX,
				CatRealmSoundRouter.classify("custom.event", "plugins/magic_system/hit", SoundSource.NEUTRAL, false)
		);
	}

	@Test
	void leavesVanillaAndNonPluginSoundsUntouched() {
		assertEquals(
				CatRealmSoundRouter.Category.NONE,
				CatRealmSoundRouter.classify("music.game", "music/game/calm1", SoundSource.MUSIC, true)
		);
		assertEquals(
				CatRealmSoundRouter.Category.NONE,
				CatRealmSoundRouter.classify("entity.zombie.ambient", "mob/zombie/say1", SoundSource.HOSTILE, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.NONE,
				CatRealmSoundRouter.classify(null, null, SoundSource.MASTER, false)
		);
	}

	@Test
	void disablesClassificationWhenSoundRoutingTurnedOff() {
		assertTrue(CatRealmSoundRouter.isEnabled(null));
		CatRealmConfig.SoundConfig cfg = new CatRealmConfig.SoundConfig();
		assertTrue(CatRealmSoundRouter.isEnabled(cfg));
		cfg.enabled = false;
		assertFalse(CatRealmSoundRouter.isEnabled(cfg));

		assertEquals(
				CatRealmSoundRouter.Category.NONE,
				CatRealmSoundRouter.classify("plugins.armageddon_war.music.two_gods", null, SoundSource.MUSIC, true, false)
		);
		assertEquals(
				CatRealmSoundRouter.Category.NONE,
				CatRealmSoundRouter.classify("plugins.magic_system.cast.fireball", null, SoundSource.HOSTILE, false, false)
		);
	}

	@Test
	void calculatesAndClampsRoutedVolume() {
		assertEquals(0.4F, CatRealmSoundRouter.calculateVolume(1.0F, 0.8F, 0.5F), 1e-6F);
		assertEquals(0.25F, CatRealmSoundRouter.calculateVolume(5.0F, 0.5F, 0.5F), 1e-6F);
		assertEquals(0.0F, CatRealmSoundRouter.calculateVolume(1.0F, 0.0F, 1.0F), 1e-6F);
		assertEquals(0.0F, CatRealmSoundRouter.calculateVolume(1.0F, 1.0F, 0.0F), 1e-6F);
		assertEquals(1.0, CatRealmSoundRouter.clampVolume(Double.NaN));
		assertEquals(1.0, CatRealmSoundRouter.clampVolume(Double.POSITIVE_INFINITY));
		assertEquals(0.0, CatRealmSoundRouter.clampVolume(-0.2));
		assertEquals(1.0, CatRealmSoundRouter.clampVolume(1.5));
	}

	@Test
	void findsMatchingCatRealmMusicTracks() {
		Identifier twoGods = Identifier.withDefaultNamespace("plugins.armageddon_war.music.two_gods");
		Identifier warBoss = Identifier.withDefaultNamespace("plugins.armageddon_war.music.boss");
		Identifier labBoss = Identifier.withDefaultNamespace("plugins.infinite_labyrinth.music.boss");
		List<Identifier> tracks = List.of(twoGods, warBoss, labBoss);

		assertEquals(List.of(twoGods), CatRealmSoundRouter.findMatchingTracks("minecraft:plugins.armageddon_war.music.two_gods", tracks));
		assertEquals(List.of(twoGods), CatRealmSoundRouter.findMatchingTracks("plugins.armageddon_war.music.two_gods", tracks));
		assertEquals(List.of(twoGods), CatRealmSoundRouter.findMatchingTracks("two_gods", tracks));
		assertEquals(List.of(warBoss, labBoss), CatRealmSoundRouter.findMatchingTracks("boss", tracks));
		assertEquals(List.of(), CatRealmSoundRouter.findMatchingTracks("nonexistent", tracks));
		assertEquals(List.of(), CatRealmSoundRouter.listAvailableMusic(null));
		CatRealmSoundRouter.invalidateMusicCache();
		CatRealmSoundRouter.clearActiveMusicRefs();
		assertNull(CatRealmSoundRouter.getActiveManualMusicId(null));
		assertFalse(CatRealmSoundRouter.stopManualMusic(null));
	}
}
