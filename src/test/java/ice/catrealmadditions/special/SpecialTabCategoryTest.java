package ice.catrealmadditions.special;

import net.minecraft.world.item.CreativeModeTabs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SpecialTabCategoryTest {
	@Test
	void mapsAllOfficialGroups() {
		assertEquals(SpecialTabCategory.SEASON_WEAPONS, SpecialTabCategory.fromGroup("season_weapons"));
		assertEquals(SpecialTabCategory.DECORATIONS, SpecialTabCategory.fromGroup("decorations"));
		assertEquals(SpecialTabCategory.RELICS, SpecialTabCategory.fromGroup("relics"));
		assertEquals(SpecialTabCategory.PLUSHES, SpecialTabCategory.fromGroup("PLUSHES"));
		assertEquals(SpecialTabCategory.MODE_ITEMS, SpecialTabCategory.fromGroup(" mode_items "));
		assertEquals(SpecialTabCategory.MECHANISMS, SpecialTabCategory.fromGroup("mechanisms"));
		assertEquals(SpecialTabCategory.FURNITURE, SpecialTabCategory.fromGroup("furniture"));
		assertEquals(SpecialTabCategory.MAGIC, SpecialTabCategory.fromGroup("magic"));
		assertEquals(SpecialTabCategory.SEAFOOD, SpecialTabCategory.fromGroup("seafood"));
	}

	@Test
	void fallsBackToOtherForNullOrUnknownGroup() {
		assertEquals(SpecialTabCategory.OTHER, SpecialTabCategory.fromGroup(null));
		assertEquals(SpecialTabCategory.OTHER, SpecialTabCategory.fromGroup(""));
		assertEquals(SpecialTabCategory.OTHER, SpecialTabCategory.fromGroup("   "));
		assertEquals(SpecialTabCategory.OTHER, SpecialTabCategory.fromGroup("future_new_group"));
	}

	@Test
	void mapsOfficialVanillaTabs() {
		assertEquals(CreativeModeTabs.BUILDING_BLOCKS, SpecialTabCategory.resolveVanillaTab("building_blocks"));
		assertEquals(CreativeModeTabs.COMBAT, SpecialTabCategory.resolveVanillaTab("combat"));
		assertEquals(CreativeModeTabs.OP_BLOCKS, SpecialTabCategory.resolveVanillaTab("op_blocks"));
		assertNull(SpecialTabCategory.resolveVanillaTab(null));
		assertNull(SpecialTabCategory.resolveVanillaTab("unknown_tab"));
	}
}
