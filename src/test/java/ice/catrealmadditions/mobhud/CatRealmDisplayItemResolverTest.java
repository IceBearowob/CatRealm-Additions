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
