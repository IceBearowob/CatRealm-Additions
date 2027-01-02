package ice.catrealmsync.mobhud;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmDisplayItemResolverTest {
	@Test
	void matchesLabyrinthPadsAndPropsRegardlessOfNamespaceOrPrefix() {
		assertKey("catrealm:custom/infinite_labyrinth/pad_dormant", "jade.catrealm-sync.prop.labyrinth_pad_dormant");
		assertKey("minecraft:item/custom/infinite_labyrinth/pad_climb.json", "jade.catrealm-sync.prop.labyrinth_pad_climb");
		assertKey("infinite_labyrinth/pad_extract", "jade.catrealm-sync.prop.labyrinth_pad_extract");
		assertKey("custom/infinite_labyrinth/prop/pot", "jade.catrealm-sync.prop.labyrinth_pot");
		assertKey("catrealm:infinite_labyrinth/prop/remains", "jade.catrealm-sync.prop.labyrinth_remains");
		assertKey("custom/infinite_labyrinth/prop/fountain", "jade.catrealm-sync.prop.labyrinth_fountain");
		assertKey("custom/infinite_labyrinth/prop/fountain_dry", "jade.catrealm-sync.prop.labyrinth_fountain_dry");
		assertKey("minecraft:custom/magic_system/mana_ball/s", "jade.catrealm-sync.prop.mana_ball");
		assertKey("custom/magic_system/mana_ball/l", "jade.catrealm-sync.prop.mana_ball");
		assertKey("magic_system/mana_ball", "jade.catrealm-sync.prop.mana_ball");
		assertKey("minecraft:custom/armageddon_war/crystal", "jade.catrealm-sync.prop.armageddon_crystal");
		assertTrue(CatRealmDisplayItemResolver.isManaBallModelPath("minecraft:custom/magic_system/mana_ball/s"));
		assertFalse(CatRealmDisplayItemResolver.isManaBallModelPath("custom/furniture/chair"));
	}

	@Test
	void classifiesMagicAndSpellVisualEffectsAndMagicCircleCenters() {
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/magic_fx/sigil_2"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/magic_fx/disc_l"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/magic_fx/ring_l"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/magic_fx/glow_tail"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/spell_fx/b/bb_shot54"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/spell_fx/b/bb_tail5"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/battle_fx/ash_bank"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/emergency_fx/warn"));
		assertTrue(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/boss_trial_fx/fire_zone"));
		assertFalse(CatRealmDisplayItemResolver.isVisualEffectModelPath("minecraft:custom/magic_system/mana_ball/s"));
		assertFalse(CatRealmDisplayItemResolver.isVisualEffectModelPath("custom/furniture/ring_chair"));

		assertTrue(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/sigil_2"));
		assertTrue(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/disc_l"));
		assertTrue(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/ring_l"));
		assertTrue(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/rune_l"));
		assertFalse(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/sigil_fill"));
		assertEquals(0, CatRealmDisplayItemResolver.magicCircleCenterModelPriority("minecraft:custom/magic_fx/sigil_2"));
		assertEquals(1, CatRealmDisplayItemResolver.magicCircleCenterModelPriority("minecraft:custom/magic_fx/disc_l"));
		assertEquals(2, CatRealmDisplayItemResolver.magicCircleCenterModelPriority("minecraft:custom/magic_fx/ring_l"));
		assertEquals(2, CatRealmDisplayItemResolver.magicCircleCenterModelPriority("minecraft:custom/magic_fx/rune_s"));

		assertFalse(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/magic_fx/glow_tail"));
		assertFalse(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("minecraft:custom/spell_fx/b/bb_shot54"));
		assertFalse(CatRealmDisplayItemResolver.isMagicCircleCenterModelPath("custom/furniture/ring_chair"));

		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("minecraft:custom/magic_fx/sigil_2").isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("minecraft:custom/spell_fx/b/bb_shot54").isEmpty());

		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/r70a"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/r70ahand"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/r2d"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/r2dl"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/rodarc"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_SUMMON,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/magic_fx/beast"));
		assertEquals(0, CatRealmDisplayItemResolver.spellEffectModelPartPriority("minecraft:custom/spell_fx/a/r70a"));
		assertEquals(1, CatRealmDisplayItemResolver.spellEffectModelPartPriority("minecraft:custom/spell_fx/a/r70ahand"));
		assertEquals(1, CatRealmDisplayItemResolver.spellEffectModelPartPriority("minecraft:custom/spell_fx/a/r2dl"));

		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_shot54"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_orb10"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_rift52"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/magic_fx/funnel"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/magic_fx/funnel_2"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.MAGIC_ENTITY,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/magic_fx/darkorb"));

		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/dust"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/shock0"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/r29a"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/a/rodfoot"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_tail5"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_hit0"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/bb_form109_0"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/spell_fx/b/wind40_0_0"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("minecraft:custom/magic_fx/star"));
		assertEquals(CatRealmDisplayItemResolver.SpellEffectCategory.NONE,
				CatRealmDisplayItemResolver.classifySpellEffectModelPath("custom/furniture/chair"));
	}

	@Test
	void resolvesBossTrialEntitySkeletonModelsAndPrefersClosestAvatar() {
		assertEquals("boss_trial_banner", CatRealmDisplayItemResolver.extractEntitySkeletonId(
				"minecraft:custom/entity_skeleton/avatar",
				List.of("boss_trial_banner", "default", "idle", "stage_0", "flutter")
		));
		assertEquals("boss_trial_banner", CatRealmDisplayItemResolver.extractEntitySkeletonId(
				"minecraft:custom/entity_skeleton/boss_trial_banner/banner",
				null
		));
		assertEquals("boss_trial_axeman", CatRealmDisplayItemResolver.extractEntitySkeletonId(
				"minecraft:custom/entity_skeleton/boss_trial_axeman/ax_head",
				null
		));
		assertEquals("boss_trial_crossbowman", CatRealmDisplayItemResolver.extractEntitySkeletonId(
				"minecraft:custom/entity_skeleton/boss_trial_crossbowman/body",
				null
		));
		assertNull(CatRealmDisplayItemResolver.extractEntitySkeletonId("minecraft:custom/furniture/chair", null));
		assertNull(CatRealmDisplayItemResolver.extractEntitySkeletonId("minecraft:custom/entity_skeleton/avatar", List.of()));

		assertTrue(CatRealmDisplayItemResolver.isEntitySkeletonAvatarModelPath("minecraft:custom/entity_skeleton/avatar"));
		assertFalse(CatRealmDisplayItemResolver.isEntitySkeletonAvatarModelPath("minecraft:custom/entity_skeleton/boss_trial_banner/banner"));

		assertSkeletonKey("armageddon_demon", "jade.catrealm-sync.mob.armageddon_demon");
		assertSkeletonKey("armageddon_divine", "jade.catrealm-sync.mob.armageddon_divine");
		assertSkeletonKey("boss_trial_axeman", "jade.catrealm-sync.mob.boss_trial_axeman");
		assertSkeletonKey("boss_trial_crossbowman", "jade.catrealm-sync.mob.boss_trial_crossbowman");
		assertSkeletonKey("boss_trial_banner", "jade.catrealm-sync.mob.boss_trial_banner");
		assertSkeletonKey("boss_trial_grand_banner", "jade.catrealm-sync.mob.boss_trial_grand_banner");
		assertSkeletonKey("boss_trial_spear", "jade.catrealm-sync.mob.boss_trial_spear");
		assertSkeletonKey("boss_trial_envoy_fire", "jade.catrealm-sync.mob.boss_trial_envoy_fire");
		assertSkeletonKey("boss_trial_envoy_frost", "jade.catrealm-sync.mob.boss_trial_envoy_frost");
		assertSkeletonKey("boss_trial_envoy_wind", "jade.catrealm-sync.mob.boss_trial_envoy_wind");
		assertSkeletonKey("boss_trial_core_fire", "jade.catrealm-sync.mob.boss_trial_core_fire");
		assertSkeletonKey("boss_trial_core_frost", "jade.catrealm-sync.mob.boss_trial_core_frost");
		assertSkeletonKey("boss_trial_core_wind", "jade.catrealm-sync.mob.boss_trial_core_wind");
		assertSkeletonKey("boss_trial_warlord", "jade.catrealm-sync.mob.boss_trial_warlord");
		assertSkeletonKey("boss_trial_mage", "jade.catrealm-sync.mob.boss_trial_mage");
		assertSkeletonKey("boss_trial_colossus", "jade.catrealm-sync.mob.boss_trial_colossus");
		assertSkeletonKey("emergency_bouncer", "jade.catrealm-sync.mob.emergency_bouncer");
		assertSkeletonKey("emergency_gorge", "jade.catrealm-sync.mob.emergency_gorge");
		assertSkeletonKey("emergency_strider", "jade.catrealm-sync.mob.emergency_strider");
		assertSkeletonKey("labyrinth_bonetrap", "jade.catrealm-sync.mob.labyrinth_bonetrap");
		assertSkeletonKey("labyrinth_shadowtrap", "jade.catrealm-sync.mob.labyrinth_shadowtrap");
		assertSkeletonKey("labyrinth_slagpuddle", "jade.catrealm-sync.mob.labyrinth_slagpuddle");
		assertSkeletonKey("labyrinth_starfall", "jade.catrealm-sync.mob.labyrinth_starfall");
		assertSkeletonKey("labyrinth_wardcage", "jade.catrealm-sync.mob.labyrinth_wardcage");
		assertSkeletonKey("nekodragon_cat", "jade.catrealm-sync.mob.nekodragon_cat");
		assertSkeletonKey("nekodragon_girl", "jade.catrealm-sync.mob.nekodragon_girl");
		assertSkeletonKey("nekodragon_dragon", "jade.catrealm-sync.mob.nekodragon_dragon");
		assertSkeletonKey("system_cat", "jade.catrealm-sync.mob.system_cat");

		// Server-lang backed prefixes (labyrinth_*, labyrinth_creature_*, leisure_fishing_*)
		assertServerSkeletonKey("labyrinth_bookmite", "entities.infinite_labyrinth.bookmite");
		assertServerSkeletonKey("labyrinth_creature_crystal_cat", "creatures.infinite_labyrinth.crystal_cat");
		assertServerSkeletonKey("leisure_fishing_anglerfish", "entities.leisure_fishing.anglerfish");
		assertTrue(CatRealmDisplayItemResolver.resolveKnownEntitySkeletonId("labyrinth_bookmite", key -> false).isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownEntitySkeletonId("unknown_custom_mob", key -> true).isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownEntitySkeletonId(null).isEmpty());

		Component axeman = Component.literal("斧兵");
		Component banner = Component.literal("戰旗");
		Component chosenWithAvatar = CatRealmDisplayItemResolver.selectClosestSkeletonName(
				10.0, 64.0, 10.0,
				9.6, 64.0, 9.6,
				10.4, 65.8, 10.4,
				List.of(
						new CatRealmDisplayItemResolver.SkeletonAnchor(1, 10.05, 64.9, 10.05, false, banner),
						new CatRealmDisplayItemResolver.SkeletonAnchor(2, 10.2, 64.0, 10.1, true, axeman),
						new CatRealmDisplayItemResolver.SkeletonAnchor(3, 11.1, 64.0, 10.0, true, banner)
				)
		);
		assertEquals(axeman, chosenWithAvatar);

		Component chosenFromPart = CatRealmDisplayItemResolver.selectClosestSkeletonName(
				10.0, 64.0, 10.0,
				9.6, 64.0, 9.6,
				10.4, 65.8, 10.4,
				List.of(
						new CatRealmDisplayItemResolver.SkeletonAnchor(4, 10.1, 65.0, 10.0, false, banner),
						new CatRealmDisplayItemResolver.SkeletonAnchor(5, 13.0, 64.0, 10.0, true, axeman)
				)
		);
		assertEquals(banner, chosenFromPart);

		assertNull(CatRealmDisplayItemResolver.selectClosestSkeletonName(
				10.0, 64.0, 10.0,
				9.6, 64.0, 9.6,
				10.4, 65.8, 10.4,
				List.of(new CatRealmDisplayItemResolver.SkeletonAnchor(6, 15.0, 64.0, 10.0, true, banner))
		));
	}

	@Test
	void ignoresUnrelatedOrBlankPaths() {
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath(null).isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("").isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("minecraft:paper").isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("custom/furniture/chair").isEmpty());
	}

	@Test
	void hasPathSegmentChecksExactSlashBoundaries() {
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("magic_fx", "magic_fx"));
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("magic_fx/sigil", "magic_fx"));
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("custom/magic_fx", "magic_fx"));
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("custom/magic_fx/sigil", "magic_fx"));
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("custom/not_magic_fx/magic_fx/sigil", "magic_fx"));
		assertTrue(CatRealmDisplayItemResolver.hasPathSegment("custom/spell_fx/a/r70a", "spell_fx/a"));
		assertFalse(CatRealmDisplayItemResolver.hasPathSegment("custom/not_magic_fx/sigil", "magic_fx"));
		assertFalse(CatRealmDisplayItemResolver.hasPathSegment("custom/magic_fx2/sigil", "magic_fx"));
		assertFalse(CatRealmDisplayItemResolver.hasPathSegment("", "magic_fx"));
	}

	private static void assertSkeletonKey(String skeletonId, String expectedKey) {
		Optional<Component> resolved = CatRealmDisplayItemResolver.resolveKnownEntitySkeletonId(skeletonId);
		assertTrue(resolved.isPresent(), "Expected match for " + skeletonId);
		assertTrue(resolved.get().getContents() instanceof TranslatableContents);
		assertEquals(expectedKey, ((TranslatableContents) resolved.get().getContents()).getKey());
	}

	private static void assertServerSkeletonKey(String skeletonId, String expectedKey) {
		Optional<Component> resolved = CatRealmDisplayItemResolver.resolveKnownEntitySkeletonId(skeletonId, expectedKey::equals);
		assertTrue(resolved.isPresent(), "Expected server-lang match for " + skeletonId);
		assertTrue(resolved.get().getContents() instanceof TranslatableContents);
		assertEquals(expectedKey, ((TranslatableContents) resolved.get().getContents()).getKey());
	}

	private static void assertKey(String path, String expectedKey) {
		Optional<Component> resolved = CatRealmDisplayItemResolver.resolveKnownModelPath(path);
		assertTrue(resolved.isPresent(), "Expected match for " + path);
		assertTrue(resolved.get().getContents() instanceof TranslatableContents);
		assertEquals(expectedKey, ((TranslatableContents) resolved.get().getContents()).getKey());
	}
}
