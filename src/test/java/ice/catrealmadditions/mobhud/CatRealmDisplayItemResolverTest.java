package ice.catrealmadditions.mobhud;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmDisplayItemResolverTest {
	@Test
	void matchesLabyrinthPadsAndPropsRegardlessOfNamespaceOrPrefix() {
		assertKey("catrealm:custom/infinite_labyrinth/pad_dormant", "jade.catrealm-additions.prop.labyrinth_pad_dormant");
		assertKey("minecraft:item/custom/infinite_labyrinth/pad_climb.json", "jade.catrealm-additions.prop.labyrinth_pad_climb");
		assertKey("infinite_labyrinth/pad_extract", "jade.catrealm-additions.prop.labyrinth_pad_extract");
		assertKey("custom/infinite_labyrinth/prop/pot", "jade.catrealm-additions.prop.labyrinth_pot");
		assertKey("catrealm:infinite_labyrinth/prop/remains", "jade.catrealm-additions.prop.labyrinth_remains");
		assertKey("custom/infinite_labyrinth/prop/fountain", "jade.catrealm-additions.prop.labyrinth_fountain");
		assertKey("custom/infinite_labyrinth/prop/fountain_dry", "jade.catrealm-additions.prop.labyrinth_fountain_dry");
		assertKey("minecraft:custom/magic_system/mana_ball/s", "jade.catrealm-additions.prop.mana_ball");
		assertKey("custom/magic_system/mana_ball/l", "jade.catrealm-additions.prop.mana_ball");
		assertKey("magic_system/mana_ball", "jade.catrealm-additions.prop.mana_ball");
		assertKey("minecraft:custom/armageddon_war/crystal", "jade.catrealm-additions.prop.armageddon_crystal");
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
	void ignoresUnrelatedOrBlankPaths() {
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath(null).isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("").isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("minecraft:paper").isEmpty());
		assertTrue(CatRealmDisplayItemResolver.resolveKnownModelPath("custom/furniture/chair").isEmpty());
	}

	private static void assertKey(String path, String expectedKey) {
		Optional<Component> resolved = CatRealmDisplayItemResolver.resolveKnownModelPath(path);
		assertTrue(resolved.isPresent(), "Expected match for " + path);
		assertTrue(resolved.get().getContents() instanceof TranslatableContents);
		assertEquals(expectedKey, ((TranslatableContents) resolved.get().getContents()).getKey());
	}
}
