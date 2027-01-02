package ice.catrealmwiki.wiki;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikiIntegrationTest {
	@Test
	void bundledWikiIndexParsesMagicWeaponsAndCatRealmItems() throws Exception {
		try (InputStream in = WikiIntegrationTest.class.getResourceAsStream("/assets/catrealm-wiki/wiki-items.json")) {
			assertNotNull(in, "Bundled wiki-items.json must exist in resources");
			WikiData.WikiIndex index = WikiData.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));

			assertFalse(index.isEmpty());
			assertEquals(45, index.magicWeapons().size());
			assertTrue(index.items().size() >= 800);
			assertEquals(224, index.creatures().size());
			for (WikiData.CreatureDoc creature : index.creatures().values()) {
				assertNotNull(creature.image(), "Creature should expose a Wiki portrait image: " + creature.key());
				assertNotNull(WikiData.resolveWikiUri(index.baseUrl(), creature.image()),
						"Creature image URI must be allowed HTTPS Wiki URL: " + creature.image());
				assertFalse(creature.what().contains("…") || creature.what().contains("..."),
						"Unexpected ellipsis in creature what: " + creature.name());
				for (String line : creature.obtain()) {
					assertFalse(line.contains("…") || line.contains("..."),
							"Unexpected ellipsis in creature obtain: " + creature.name());
				}
				for (String line : creature.usage()) {
					assertFalse(line.contains("…") || line.contains("..."),
							"Unexpected ellipsis in creature usage: " + creature.name());
				}
			}

			// All synthetic wiki.* items (not in Gateway items) must expose a valid Wiki fallback texture
			int syntheticCount = 0;
			for (WikiData.ItemDoc item : index.items().values()) {
				if (item.itemKey().startsWith("wiki.")) {
					syntheticCount++;
					assertNotNull(item.image(), "Synthetic wiki item should expose fallback image: " + item.itemKey());
					assertNotNull(WikiData.resolveWikiUri(index.baseUrl(), item.image()),
							"Synthetic wiki item image URI must be allowed HTTPS Wiki URL: " + item.image());
				}
			}
			assertEquals(9, syntheticCount);

			// Boss Trial creature check: Tri-Aspect Mage (三相術士) with mechanics table
			WikiData.ResolvedEntry triMage = index.resolveCreatureByKey("boss_trial.tri_mage");
			assertNotNull(triMage);
			assertTrue(triMage.isCreature());
			assertFalse(triMage.isMagicWeapon());
			assertEquals("三相術士", triMage.title());
			assertFalse(triMage.itemInfobox().isEmpty());
			assertFalse(triMage.itemUsageLines().isEmpty());
			assertNotNull(triMage.itemUsageTable());
			assertEquals(
					URI.create("https://icebearowob.github.io/CatRealm-Wiki/creatures/boss-trial-bosses/tri-mage.html"),
					triMage.buildPageUri()
			);

			// Labyrinth hostile creature inherits shared page obtain/usage rules
			WikiData.ResolvedEntry mimic = index.resolveByKey("labyrinth.hostile.mimic");
			assertNotNull(mimic);
			assertTrue(mimic.isCreature());
			assertEquals("寶箱怪", mimic.title());
			assertTrue(mimic.itemObtainLines().stream().anyMatch(l -> l.contains("19.2")));
			assertFalse(mimic.itemUsageLines().isEmpty());

			// Leisure Fishing creature check: Dunkleosteus (鄧氏魚)
			WikiData.ResolvedEntry dunk = index.resolveCreatureByKey("fishing.dunkleosteus");
			assertNotNull(dunk);
			assertEquals("鄧氏魚", dunk.title());
			assertTrue(dunk.itemInfobox().stream().anyMatch(kv -> kv.key().equals("特殊特性") && kv.value().contains("4×")));

			// Companion creatures check: 6 elemental Nekodragons with 3 switchable forms (龍態/龍女/小貓龍)
			for (String el : java.util.List.of("fire", "ice", "storm", "thunder", "earth", "void")) {
				WikiData.ResolvedEntry dragon = index.resolveCreatureByKey("creature.nekodragon." + el);
				assertNotNull(dragon, "Missing elemental nekodragon: " + el);
				assertNotNull(dragon.itemObtainTable());
				assertNotNull(dragon.itemUsageTable());
				assertEquals("/images/creatures/nekodragon_dragon_" + el + ".png", dragon.image());
				assertEquals(3, dragon.imageVariants().size());
				assertEquals("龍態", dragon.imageVariants().get(0).key());
				assertEquals("龍女", dragon.imageVariants().get(1).key());
				assertEquals("小貓龍", dragon.imageVariants().get(2).key());
				for (WikiData.KeyValue variant : dragon.imageVariants()) {
					assertNotNull(WikiData.resolveWikiUri(index.baseUrl(), variant.value()));
				}
			}
			WikiData.ResolvedEntry crystalCat = index.resolveCreatureByKey("labyrinth.friendly.crystal_cat");
			assertNotNull(crystalCat);
			assertEquals(2, crystalCat.imageVariants().size());
			assertEquals("一般", crystalCat.imageVariants().get(0).key());
			assertEquals("異色", crystalCat.imageVariants().get(1).key());

			WikiData.ResolvedEntry manaBall = index.resolveCreatureByKey("creature.mana_ball");
			assertNotNull(manaBall);
			assertEquals(3, manaBall.imageVariants().size());
			WikiData.ResolvedEntry voidDragon = index.resolveCreatureByKey("creature.nekodragon.void");
			assertNotNull(voidDragon);
			assertEquals("虛空貓龍", voidDragon.title());
			assertTrue(voidDragon.itemWhat().contains("5%"));

			// Catalog builder & filter check (Create-style index screen)
			var catalog = CatRealmWikiIndexScreen.buildCatalogEntries(index);
			assertEquals(
					index.creatures().size() + index.magicWeapons().size() + index.items().size(),
					catalog.size()
			);
			var bossTrialOnly = CatRealmWikiIndexScreen.filterEntries(
					catalog, CatRealmWikiIndexScreen.Tab.CREATURES, "boss_trial", ""
			);
			assertEquals(3, bossTrialOnly.size());
			var fishingSearch = CatRealmWikiIndexScreen.filterEntries(
					catalog, CatRealmWikiIndexScreen.Tab.CREATURES, "fishing", "深海 鄧氏魚"
			);
			assertEquals(1, fishingSearch.size());
			assertEquals("fishing.dunkleosteus", fishingSearch.getFirst().key());
			var allSearch = CatRealmWikiIndexScreen.filterEntries(
					catalog, CatRealmWikiIndexScreen.Tab.ALL, "", "星界羅盤"
			);
			assertTrue(allSearch.stream().anyMatch(e -> e.key().equals("magic_system.weapon.astral_compass")));

			// Option 1 category grouping & weapon element/rarity filters
			var creatureCats = CatRealmWikiIndexScreen.buildCategories(catalog, CatRealmWikiIndexScreen.Tab.CREATURES, index);
			assertEquals(7, creatureCats.size());
			var weaponCats = CatRealmWikiIndexScreen.buildCategories(catalog, CatRealmWikiIndexScreen.Tab.WEAPONS, index);
			assertEquals(6, weaponCats.size());
			var itemCats = CatRealmWikiIndexScreen.buildCategories(catalog, CatRealmWikiIndexScreen.Tab.ITEMS, index);
			assertTrue(itemCats.size() >= 10 && itemCats.size() <= 20, "Small item groups should merge cleanly: " + itemCats.size());
			assertEquals(CatRealmWikiIndexScreen.OTHER_SMALL_ITEMS_KEY, itemCats.getLast().key());
			assertTrue(CatRealmWikiIndexScreen.buildCategories(catalog, CatRealmWikiIndexScreen.Tab.ALL, index).isEmpty());

			var fireMythicWeapons = CatRealmWikiIndexScreen.filterEntries(
					catalog, CatRealmWikiIndexScreen.Tab.WEAPONS, "fire", "mythic", ""
			);
			assertFalse(fireMythicWeapons.isEmpty());
			assertTrue(fireMythicWeapons.stream().allMatch(e -> e.elements().contains("fire") && "mythic".equals(e.rarity())));

			var mergedSmallItems = CatRealmWikiIndexScreen.filterEntries(
					catalog, CatRealmWikiIndexScreen.Tab.ITEMS, CatRealmWikiIndexScreen.OTHER_SMALL_ITEMS_KEY, "", ""
			);
			assertEquals(itemCats.getLast().count(), mergedSmallItems.size());
			assertTrue(mergedSmallItems.stream().anyMatch(e -> e.key().equals("magic_system.mana_bottle")));
			int baselineMp4Skills = 0;
			for (WikiData.MagicWeapon w : index.magicWeapons().values()) {
				for (WikiData.MagicSkill sk : w.skills()) {
					assertTrue(sk.hasBaselineMp4(), "Bundled skill should advertise h264-baseline MP4: " + sk.key());
					assertNotNull(sk.previewMeta(), "Bundled skill should have previewMeta: " + sk.key());
					assertEquals(960, sk.previewMeta().width());
					assertEquals(540, sk.previewMeta().height());
					assertTrue(sk.previewMeta().bytes() > 0);
					baselineMp4Skills++;
				}
			}
			assertEquals(100, baselineMp4Skills);
			// No mid-sentence ellipsis truncation in generated Wiki summaries
			for (WikiData.PageDoc page : index.pages().values()) {
				assertFalse(page.what().contains("…") || page.what().contains("..."), "Unexpected ellipsis in page what: " + page.title());
				for (String line : page.obtain()) {
					assertFalse(line.contains("…") || line.contains("..."), "Unexpected ellipsis in obtain: " + page.title());
				}
				for (String line : page.usage()) {
					assertFalse(line.contains("…") || line.contains("..."), "Unexpected ellipsis in usage: " + page.title());
				}
			}

			// Magic weapon check: Astral Compass (星界羅盤)
			WikiData.ResolvedEntry compass = index.resolveByKey("magic_system.weapon.astral_compass");
			assertNotNull(compass);
			assertTrue(compass.isMagicWeapon());
			assertEquals("星界羅盤", compass.title());
			assertNotNull(compass.weapon());
			assertEquals(2, compass.weapon().skills().size());
			assertEquals("星屑", compass.weapon().skills().get(0).name());
			assertEquals("/media/magic/stardust.mp4", compass.weapon().skills().get(0).previewMp4());
			assertTrue(compass.weapon().skills().get(0).hasBaselineMp4());
			assertEquals(
					URI.create("https://icebearowob.github.io/CatRealm-Wiki/items/magic-weapons.html"),
					compass.buildPageUri()
			);
			assertTrue(compass.hasItemOverview());
			assertFalse(compass.itemWhat().isBlank());
			assertFalse(compass.itemInfobox().isEmpty());
			assertTrue(compass.itemObtainLines().stream().anyMatch(l -> l.contains("0.5%")));
			assertNotNull(compass.itemObtainTable());
			assertFalse(compass.itemUsageLines().isEmpty());
			assertNotNull(compass.itemUsageTable());

			// CatRealm item check: Command Proxy (指令代理器)
			WikiData.ResolvedEntry proxy = index.resolveByKey("command_proxy");
			assertNotNull(proxy);
			assertFalse(proxy.isMagicWeapon());
			assertEquals("指令代理器", proxy.title());
			assertEquals(WikiData.MIN_SCHEMA_VERSION, index.schemaVersion());
			assertFalse(proxy.itemWhat().isBlank());
			assertFalse(proxy.itemObtainLines().isEmpty());
			assertFalse(proxy.itemUsageLines().isEmpty());
			assertEquals(
					URI.create("https://icebearowob.github.io/CatRealm-Wiki/items/command-proxy.html"),
					proxy.buildPageUri()
			);

			// Bat Plush (蝙蝠玩偶): concise item-level obtain + usage without raffle probability table dump
			WikiData.ResolvedEntry batPlush = index.resolveByKey("plush.bat");
			assertNotNull(batPlush);
			assertEquals("蝙蝠玩偶", batPlush.title());
			assertEquals(1, batPlush.itemObtainLines().size());
			assertTrue(batPlush.itemObtainLines().getFirst().contains("鑽石抽獎"));
			assertNull(batPlush.itemObtainTable());
			assertFalse(batPlush.itemUsageLines().isEmpty());
			assertFalse(batPlush.itemInfobox().isEmpty());

			// Catnip (貓薄荷): structured usage table preserved for in-game table rendering
			WikiData.ResolvedEntry catnip = index.resolveByKey("catnip");
			assertNotNull(catnip);
			assertNotNull(catnip.itemUsageTable());
			assertEquals(4, catnip.itemUsageTable().headers().size());
			assertEquals(4, catnip.itemUsageTable().rows().size());

			// Power Enable Alarm (電源恢復警報器): filtered single-row usage table
			WikiData.ResolvedEntry powerAlarm = index.resolveByKey("power_enable_alarm");
			assertNotNull(powerAlarm);
			assertNotNull(powerAlarm.itemUsageTable());
			assertEquals(1, powerAlarm.itemUsageTable().rows().size());
			assertEquals("電源恢復警報器", powerAlarm.itemUsageTable().rows().getFirst().getFirst());

			// Enchant Stone (超頻附魔石 / 礦石熔煉附魔石): effect, infobox, full details, and drop odds
			WikiData.ResolvedEntry overclockStone = index.resolveByKey("enchant_breakthrough.stone.overclocking");
			assertNotNull(overclockStone);
			assertTrue(overclockStone.itemWhat().contains("超頻"));
			assertTrue(overclockStone.itemInfobox().stream().anyMatch(kv -> kv.key().equals("可突破物品")));
			assertTrue(overclockStone.itemObtainLines().getFirst().contains("0.20%"));
			assertTrue(overclockStone.itemUsageLines().stream().anyMatch(l -> l.contains("20%／40%")));

			WikiData.ResolvedEntry oreRefiningStone = index.resolveByKey("enchant_breakthrough.stone.ore_refining");
			assertNotNull(oreRefiningStone);
			assertTrue(oreRefiningStone.itemObtainLines().getFirst().contains("1.36%"));

			WikiData.ResolvedEntry infiniteDurabilityStone = index.resolveByKey("enchant_breakthrough.stone.infinite_durability");
			assertNotNull(infiniteDurabilityStone);
			String infiniteObtain = infiniteDurabilityStone.itemObtainLines().getFirst();
			assertTrue(infiniteObtain.contains("天魔滅世"));
			assertFalse(infiniteObtain.contains("1.36%"));

			// Refining Plates (道具精煉板 / 劍精煉板): drop odds + target tools
			WikiData.ResolvedEntry toolPlate = index.resolveByKey("enchant_breakthrough.plate.tool");
			assertNotNull(toolPlate);
			assertTrue(toolPlate.itemObtainLines().getFirst().contains("13.60%"));
			assertTrue(toolPlate.itemUsageLines().getFirst().contains("魔法武器"));

			WikiData.ResolvedEntry swordPlate = index.resolveByKey("enchant_breakthrough.plate.sword");
			assertNotNull(swordPlate);
			assertTrue(swordPlate.itemObtainLines().getFirst().contains("3.40%"));

			// Mimicry Cards (凋零怪能力卡 / 烈焰使者能力卡 / 能力卡包): drop % included and obtain vs usage not swapped
			WikiData.ResolvedEntry witherCard = index.resolveByKey("mimicry_card.wither");
			assertNotNull(witherCard);
			assertTrue(witherCard.itemObtainLines().getFirst().contains("1%"));
			assertTrue(witherCard.itemObtainLines().getFirst().contains("0.33%"));

			WikiData.ResolvedEntry blazeCard = index.resolveByKey("mimicry_card.blaze");
			assertNotNull(blazeCard);
			assertTrue(blazeCard.itemObtainLines().getFirst().contains("能力卡包"));
			assertTrue(blazeCard.itemObtainLines().getFirst().contains("10.6%"));
			assertTrue(blazeCard.itemUsageLines().getFirst().contains("火球"));

			WikiData.ResolvedEntry cardPack = index.resolveByKey("mimicry_card_draw");
			assertNotNull(cardPack);
			assertTrue(cardPack.itemUsageLines().stream().anyMatch(l -> l.contains("95%") && l.contains("0.33%")));

			// Labyrinth Relics / Mana Orbs / Incubator / Boss Trial Chest / Surprise Box: preserve % odds
			WikiData.ResolvedEntry relic = index.resolveByKey("infinite_labyrinth.relic.library.inkwell");
			assertNotNull(relic);
			assertTrue(relic.itemObtainLines().getFirst().contains("15%") && relic.itemObtainLines().getFirst().contains("100%"));

			WikiData.ResolvedEntry earthOrb = index.resolveByKey("magic_system.orb.earth");
			assertNotNull(earthOrb);
			assertTrue(earthOrb.itemObtainLines().stream().anyMatch(l -> l.contains("0.5%") && l.contains("2%")));
			assertEquals(java.util.List.of("earth"), earthOrb.elements());

			WikiData.ResolvedEntry dualOrb = index.resolveByKey("magic_system.orb.fire_ice");
			assertNotNull(dualOrb);
			assertEquals(java.util.List.of("fire", "ice"), dualOrb.elements());

			WikiData.ResolvedEntry omniOrb = index.resolveByKey("magic_system.orb.fire_ice_storm_thunder_earth_void");
			assertNotNull(omniOrb);
			assertEquals(java.util.List.of("fire", "ice", "storm", "thunder", "earth", "void"), omniOrb.elements());

			int orbCount = 0;
			for (WikiData.ItemDoc item : index.items().values()) {
				if (item.itemKey().startsWith("magic_system.orb.")) {
					orbCount++;
					assertFalse(item.elements().isEmpty(), "Mana orb must expose elements: " + item.itemKey());
					for (String el : item.elements()) {
						assertTrue(index.elements().containsKey(el), "Unknown orb element " + el + " on " + item.itemKey());
					}
				} else {
					assertTrue(item.elements().isEmpty(), "Non-orb item should not invent elements: " + item.itemKey());
				}
			}
			assertEquals(63, orbCount);

			assertEquals(java.util.List.of("void"), compass.elements());
			assertTrue(proxy.elements().isEmpty());

			WikiData.ResolvedEntry incubator = index.resolveByKey("nekodragon_incubator");
			assertNotNull(incubator);
			assertTrue(incubator.itemUsageLines().stream().anyMatch(l -> l.contains("95%") && l.contains("5%")));

			WikiData.ResolvedEntry bossChest = index.resolveByKey("boss_trial.chest");
			assertNotNull(bossChest);
			assertNotNull(bossChest.itemUsageTable());

			WikiData.ResolvedEntry surpriseBox = index.resolveByKey("surprise_box");
			assertNotNull(surpriseBox);
			assertNotNull(surpriseBox.itemUsageTable());

			// Nekodragon Feed (貓龍成長餐): obtain preserved even when page mentions simulator
			WikiData.ResolvedEntry feed = index.resolveByKey("nekodragon_feed");
			assertNotNull(feed);
			assertFalse(feed.itemObtainLines().isEmpty());
			assertTrue(feed.itemObtainLines().getFirst().contains("鑽石抽獎"));

			// Option A: undocumented key must not resolve
			assertNull(index.resolveByKey("undocumented_fake_item"));

			// Model path resolution: magic weapon & non-Gateway alias
			WikiData.ResolvedEntry byWeaponModel = WikiItemResolver.resolveByModelPath(
					"catrealm:item/custom/magic_system/weapon/astral_compass",
					index
			);
			assertNotNull(byWeaponModel);
			assertEquals("magic_system.weapon.astral_compass", byWeaponModel.itemKey());

			WikiData.ResolvedEntry byWhistleModel = WikiItemResolver.resolveByModelPath(
					"catrealm:nekodragon/whistle_fire",
					index
			);
			assertNotNull(byWhistleModel);
			assertEquals("龍哨子", byWhistleModel.title());
			assertNotNull(byWhistleModel.itemObtainRecipe());
			assertTrue(byWhistleModel.itemObtainRecipe().shapeless());
			assertEquals("龍蛋殼", byWhistleModel.itemObtainRecipe().slots().getFirst().name());

			// Crafting recipes: shaped 3x3 (網子) & shapeless usage/obtain (魔力塊 / 魔力瓶 / 選單書)
			WikiData.ResolvedEntry net = index.resolveByNormalizedName(WikiItemResolver.normalizeDisplayName("網子"));
			assertNotNull(net);
			WikiData.CraftingRecipe netRecipe = net.itemObtainRecipe();
			assertNotNull(netRecipe);
			assertFalse(netRecipe.shapeless());
			assertEquals(WikiData.CraftingRecipe.GRID_SIZE, netRecipe.slots().size());
			assertNull(netRecipe.slots().get(0));
			assertEquals("線", netRecipe.slots().get(1).name());
			assertEquals("鐵錠", netRecipe.slots().get(2).name());
			assertEquals("網子", netRecipe.output().displayLabel());
			assertEquals("線 × 2 · 鐵錠 × 1 · 木棒 × 2", CatRealmWikiScreen.summarizeRecipeIngredients(netRecipe));

			WikiData.ResolvedEntry manaBottle = index.resolveByKey("magic_system.mana_bottle");
			assertNotNull(manaBottle);
			WikiData.CraftingRecipe bottleRecipe = manaBottle.itemObtainRecipe();
			assertNotNull(bottleRecipe);
			assertTrue(bottleRecipe.shapeless());
			assertEquals(9, bottleRecipe.output().count());
			assertEquals("魔力瓶 × 9", bottleRecipe.output().displayLabel());

			WikiData.ResolvedEntry manaBlock = index.resolveByNormalizedName(WikiItemResolver.normalizeDisplayName("魔力塊"));
			assertNotNull(manaBlock);
			assertNotNull(manaBlock.itemUsageRecipe());
			assertEquals(9, manaBlock.itemUsageRecipe().output().count());

			WikiData.ResolvedEntry menuBook = index.resolveByKey("primary_menu.menu_book");
			assertNotNull(menuBook);
			assertNotNull(menuBook.itemObtainRecipe());
			assertTrue(menuBook.itemObtainRecipe().shapeless());
		}
	}

	@Test
	void uriValidationRestrictsToWikiHttpsHost() {
		assertTrue(WikiData.isAllowedWikiUri(URI.create("https://icebearowob.github.io/CatRealm-Wiki/items/magic-weapons.html")));
		assertFalse(WikiData.isAllowedWikiUri(URI.create("http://icebearowob.github.io/CatRealm-Wiki/items/magic-weapons.html")));
		assertFalse(WikiData.isAllowedWikiUri(URI.create("https://evil.example.com/CatRealm-Wiki/items/magic-weapons.html")));
		assertNull(WikiData.resolveWikiUri("https://evil.example.com", "/items/command-proxy.html"));
	}

	@Test
	void itemResolverHelpersNormalizeNamesAndModelPaths() {
		assertEquals("星界羅盤", WikiItemResolver.normalizeDisplayName("星界羅盤 ★★★★★"));
		assertEquals("火焰魔力水晶", WikiItemResolver.normalizeDisplayName("火焰魔力水晶 ★★★ "));
		assertEquals("指令代理器", WikiItemResolver.normalizeDisplayName("指令代理器"));
		assertEquals(
				"magic_system.weapon.omni_codex",
				WikiItemResolver.deriveItemKeyFromModelPath(
						WikiItemResolver.normalizeModelPath("catrealm:item/custom/magic_system/weapon/omni_codex.json")
				)
		);
		assertEquals(
				"magic_system.orb.fire_ice",
				WikiItemResolver.deriveItemKeyFromModelPath(
						WikiItemResolver.normalizeModelPath("magic_system/orb/fire_ice")
				)
		);

		WikiData.WikiIndex index = WikiData.parse("""
				{
				  "schemaVersion": 7,
				  "magicWeapons": {
				    "magic_system.weapon.astral_compass": {
				      "key": "astral_compass",
				      "itemKey": "magic_system.weapon.astral_compass",
				      "name": "星界羅盤",
				      "pagePath": "/items/magic-weapons.html",
				      "skills": []
				    }
				  },
				  "items": {
				    "catrealm.command_proxy": {
				      "itemKey": "catrealm.command_proxy",
				      "name": "指令代理器",
				      "pagePath": "/items/command-proxy.html"
				    }
				  }
				}
				""");
		assertEquals("magic_system.weapon.astral_compass",
				index.resolveByNormalizedName(WikiItemResolver.normalizeDisplayName("星界羅盤 ★★★★★")).itemKey());
		assertEquals("catrealm.command_proxy",
				index.resolveByNormalizedName(WikiItemResolver.normalizeDisplayName("指令代理器")).itemKey());
	}

	@Test
	void ponderProgressClampsAndFormatsProgressBar() {
		assertEquals(0.0, WikiPonderController.computeHoldProgress(0, 600));
		assertEquals(0.5, WikiPonderController.computeHoldProgress(300, 600), 1e-6);
		assertEquals(1.0, WikiPonderController.computeHoldProgress(900, 600));

		String empty = WikiPonderController.buildProgressBarComponent(0.0, 10).getString();
		String half = WikiPonderController.buildProgressBarComponent(0.5, 10).getString();
		String full = WikiPonderController.buildProgressBarComponent(1.0, 10).getString();
		assertEquals("[░░░░░░░░░░]", empty);
		assertEquals("[█████░░░░░]", half);
		assertEquals("[██████████]", full);
	}

	@Test
	void cjkWrapperAvoidsEarlySpaceBreaksAndOrphanPunctuation() {
		// Simulate 10px per CJK char, 6px per ASCII char
		java.util.function.ToIntFunction<String> width = s -> {
			int w = 0;
			for (int i = 0; i < s.length(); i++) {
				w += s.charAt(i) < 128 ? 6 : 10;
			}
			return w;
		};

		// Previously Font.split broke right after "放出 5" because the following CJK clause had no spaces
		java.util.List<String> skillLines = CatRealmWikiScreen.wrapLines(
				"放出 5 顆星屑先四散，再同時轉向，一起砸向準星對著的怪。",
				120,
				width
		);
		assertTrue(skillLines.size() >= 2);
		assertTrue(skillLines.getFirst().contains("顆星屑"), "Should not break prematurely right after '放出 5': " + skillLines);
		for (String line : skillLines) {
			assertFalse(line.startsWith("，") || line.startsWith("。"), "Line must not start with closing punctuation: " + line);
		}
	}

	@Test
	void wikiOpenAnimationMathClampsAndEasesSmoothly() {
		assertEquals(0.0, CatRealmWikiScreen.computeOpenAnimProgress(-10, 220), 1e-6);
		assertEquals(0.5, CatRealmWikiScreen.computeOpenAnimProgress(110, 220), 1e-6);
		assertEquals(1.0, CatRealmWikiScreen.computeOpenAnimProgress(400, 220), 1e-6);
		assertEquals(1.0, CatRealmWikiScreen.computeOpenAnimProgress(0, 0), 1e-6);

		assertEquals(0.0, CatRealmWikiScreen.easeOutCubic(0.0), 1e-6);
		assertEquals(0.875, CatRealmWikiScreen.easeOutCubic(0.5), 1e-6);
		assertEquals(1.0, CatRealmWikiScreen.easeOutCubic(1.0), 1e-6);

		assertEquals(0x000A0C10, CatRealmWikiScreen.scaleAlpha(0xA80A0C10, 0.0));
		assertEquals(0xA80A0C10, CatRealmWikiScreen.scaleAlpha(0xA80A0C10, 1.0));
		assertEquals(0xFFF5B041, CatRealmWikiScreen.lerpColor(0xFFF5B041, 0xFF3A4354, 0.0));
		assertEquals(0xFF3A4354, CatRealmWikiScreen.lerpColor(0xFFF5B041, 0xFF3A4354, 1.0));
		assertEquals("0.8s / 2.4s", CatRealmWikiScreen.formatPlaybackTime(0.8, 2.4));
		assertEquals("2.4s / 2.4s", CatRealmWikiScreen.formatPlaybackTime(5.0, 2.4));
	}

	@Test
	void parsesBaselineMp4MetadataAndToleratesLegacySchema() {
		String json = """
				{
				  "schemaVersion": 7,
				  "dataVersion": "26.12.61",
				  "baseUrl": "https://icebearowob.github.io/CatRealm-Wiki",
				  "magicWeapons": {
				    "magic_system.weapon.ember_wand": {
				      "key": "ember_wand",
				      "itemKey": "magic_system.weapon.ember_wand",
				      "name": "餘燼短杖",
				      "skills": [
				        {
				          "key": "ember_bolt",
				          "name": "餘燼彈",
				          "stage": 1,
				          "cooldown": 0.8,
				          "description": "火球",
				          "previewGif": "/media/magic/gif/ember_bolt.gif",
				          "previewMp4": "/media/magic/ember_bolt.mp4",
				          "mp4Codec": "h264-baseline",
				          "previewMeta": { "width": 960, "height": 540, "fps": 24, "bytes": 257297 }
				        },
				        {
				          "key": "legacy_skill",
				          "name": "舊版招式",
				          "stage": 2,
				          "cooldown": 2.0,
				          "description": "無 mp4Codec 欄位",
				          "previewGif": "/media/magic/gif/legacy.gif",
				          "previewMp4": "/media/magic/legacy.mp4"
				        }
				      ]
				    }
				  }
				}
				""";

		WikiData.WikiIndex index = WikiData.parse(json);
		WikiData.ResolvedEntry entry = index.resolveByKey("magic_system.weapon.ember_wand");
		assertNotNull(entry);
		assertNotNull(entry.weapon());
		assertEquals(2, entry.weapon().skills().size());

		WikiData.MagicSkill modern = entry.weapon().skills().get(0);
		assertTrue(modern.hasBaselineMp4());
		assertEquals("h264-baseline", modern.mp4Codec());
		assertNotNull(modern.previewMeta());
		assertEquals(960, modern.previewMeta().width());
		assertEquals(540, modern.previewMeta().height());
		assertEquals(24.0, modern.previewMeta().fps(), 1e-6);
		assertEquals(257297, modern.previewMeta().bytes());

		WikiData.MagicSkill legacy = entry.weapon().skills().get(1);
		assertFalse(legacy.hasBaselineMp4());
		assertNull(legacy.mp4Codec());
		assertNull(legacy.previewMeta());
	}

	@Test
	void sanitizesAndReadsCachedWikiIndexEtag(@TempDir Path tempDir) throws Exception {
		assertEquals("\"67f1a2b3-72c00\"", WikiDataManager.sanitizeEtag("  \"67f1a2b3-72c00\"  "));
		assertEquals("W/\"abc-123\"", WikiDataManager.sanitizeEtag("W/\"abc-123\""));
		assertNull(WikiDataManager.sanitizeEtag(null));
		assertNull(WikiDataManager.sanitizeEtag("   "));
		assertNull(WikiDataManager.sanitizeEtag("\"bad\r\nX-Injected: 1\""));
		assertNull(WikiDataManager.sanitizeEtag("a".repeat(300)));

		Path missing = tempDir.resolve("missing.etag");
		assertNull(WikiDataManager.readEtagFile(missing));

		Path valid = tempDir.resolve("wiki-items.etag");
		Files.writeString(valid, "\"67f1a2b3-72c00\"\n", StandardCharsets.UTF_8);
		assertEquals("\"67f1a2b3-72c00\"", WikiDataManager.readEtagFile(valid));

		Path invalid = tempDir.resolve("bad.etag");
		Files.writeString(invalid, "bad\nline", StandardCharsets.UTF_8);
		assertNull(WikiDataManager.readEtagFile(invalid));
	}

	@Test
	void writesAtomicallyWithoutTmpLeakAndTrimsImageCacheByMtime(@TempDir Path tempDir) throws Exception {
		Path target = tempDir.resolve("nested/sample.png");
		assertTrue(WikiDataManager.writeDiskAtomic(target, new byte[]{1, 2, 3}));
		assertEquals(3L, Files.size(target));
		assertFalse(Files.exists(target.resolveSibling("sample.png.tmp")));
		assertTrue(WikiDataManager.writeDiskAtomic(target, new byte[]{4, 5, 6, 7}));
		assertEquals(4L, Files.size(target));

		Path imgDir = tempDir.resolve("images");
		Files.createDirectories(imgDir);
		Path oldest = imgDir.resolve("a.png");
		Path middle = imgDir.resolve("b.png");
		Path kept = imgDir.resolve("c.png");
		Path newest = imgDir.resolve("d.png");
		Path tmp = imgDir.resolve("e.png.tmp");
		Files.write(oldest, new byte[]{1});
		Files.write(middle, new byte[]{2});
		Files.write(kept, new byte[]{3});
		Files.write(newest, new byte[]{4});
		Files.write(tmp, new byte[]{5});
		Files.setLastModifiedTime(oldest, java.nio.file.attribute.FileTime.fromMillis(1_000L));
		Files.setLastModifiedTime(kept, java.nio.file.attribute.FileTime.fromMillis(2_000L));
		Files.setLastModifiedTime(middle, java.nio.file.attribute.FileTime.fromMillis(3_000L));
		Files.setLastModifiedTime(newest, java.nio.file.attribute.FileTime.fromMillis(4_000L));

		int removed = WikiDataManager.trimImageDiskCache(imgDir, 2, kept);
		assertEquals(2, removed);
		assertFalse(Files.exists(oldest));
		assertFalse(Files.exists(middle));
		assertTrue(Files.exists(kept));
		assertTrue(Files.exists(newest));
		assertTrue(Files.exists(tmp));
	}

	@Test
	void resolvesFilledCaptureBottlesAndSupportedSpawnEggsToCreatures() throws Exception {
		try (InputStream in = WikiIntegrationTest.class.getResourceAsStream("/assets/catrealm-wiki/wiki-items.json")) {
			assertNotNull(in);
			WikiData.WikiIndex index = WikiData.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));

			// Empty capture bottle must NOT redirect to a creature
			assertNull(WikiItemResolver.resolveCreatureTargetByModelPath("minecraft:custom/infinite_labyrinth/bottle", index));
			assertNull(WikiItemResolver.resolveCreatureTargetByUniqueKey(
					"infinite_labyrinth.bottle", "", false, "infinite_labyrinth/bottle", index
			));
			assertNotNull(index.resolveByKey("infinite_labyrinth.bottle"));

			// Filled capture bottles: normal & shiny across all 24 labyrinth_friendly creatures
			int friendlyCount = 0;
			for (WikiData.CreatureDoc creature : index.creatures().values()) {
				if (!"labyrinth_friendly".equals(creature.category())) {
					continue;
				}
				friendlyCount++;
				String slug = creature.key().substring("labyrinth.friendly.".length());

				WikiItemResolver.ResolvedTarget normal = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/infinite_labyrinth/bottle/" + slug, index
				);
				assertNotNull(normal, "Normal capture bottle should resolve: " + slug);
				assertEquals(creature.key(), normal.entry().itemKey());
				assertNull(normal.preferredVariant());
				assertEquals(0, CatRealmWikiScreen.resolveInitialVariantIndex(normal.entry(), normal.preferredVariant()));

				WikiItemResolver.ResolvedTarget shiny = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/infinite_labyrinth/bottle/" + slug + "_shiny", index
				);
				assertNotNull(shiny, "Shiny capture bottle should resolve: " + slug);
				assertEquals(creature.key(), shiny.entry().itemKey());
				assertEquals(WikiItemResolver.SHINY_VARIANT_LABEL, shiny.preferredVariant());
				assertEquals(1, CatRealmWikiScreen.resolveInitialVariantIndex(shiny.entry(), shiny.preferredVariant()));
			}
			assertEquals(24, friendlyCount);

			// Filled capture bottle via PublicBukkitValues (e.g. Rare bottle + Creature + Shiny)
			WikiItemResolver.ResolvedTarget echoBatShiny = WikiItemResolver.resolveCreatureTargetByUniqueKey(
					"infinite_labyrinth.bottle.rare", "echo_bat", true, "infinite_labyrinth/bottle", index
			);
			assertNotNull(echoBatShiny);
			assertEquals("labyrinth.friendly.echo_bat", echoBatShiny.entry().itemKey());
			assertEquals(WikiItemResolver.SHINY_VARIANT_LABEL, echoBatShiny.preferredVariant());
			assertEquals(1, CatRealmWikiScreen.resolveInitialVariantIndex(echoBatShiny.entry(), echoBatShiny.preferredVariant()));

			// Non-bottle item with a stray Creature tag must not falsely redirect
			assertNull(WikiItemResolver.resolveCreatureTargetByUniqueKey(
					"plush.cat", "echo_bat", true, "plush/cat", index
			));

			// Nekodragon spawn eggs (all 6 elements via model path & UniqueKey)
			for (String el : java.util.List.of("fire", "ice", "storm", "thunder", "earth", "void")) {
				WikiItemResolver.ResolvedTarget byModel = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/nekodragon/spawn_egg_" + el, index
				);
				assertNotNull(byModel, "Nekodragon spawn egg model should resolve: " + el);
				assertEquals("creature.nekodragon." + el, byModel.entry().itemKey());
				assertNull(byModel.preferredVariant());

				WikiItemResolver.ResolvedTarget byKey = WikiItemResolver.resolveCreatureTargetByUniqueKey(
						"nekodragon_spawn_egg_" + el, null, false, "", index
				);
				assertNotNull(byKey, "Nekodragon spawn egg UniqueKey should resolve: " + el);
				assertEquals("creature.nekodragon." + el, byKey.entry().itemKey());
			}

			// Emergency Task boss spawn eggs
			for (String slug : java.util.List.of("bouncer", "gorge", "strider")) {
				WikiItemResolver.ResolvedTarget byModel = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/emergency_task/spawn_egg_" + slug, index
				);
				assertNotNull(byModel, "Emergency spawn egg model should resolve: " + slug);
				assertEquals("emergency_task." + slug, byModel.entry().itemKey());

				WikiItemResolver.ResolvedTarget byKey = WikiItemResolver.resolveCreatureTargetByUniqueKey(
						"emergency_task_spawn_egg_" + slug, null, false, "", index
				);
				assertNotNull(byKey, "Emergency spawn egg UniqueKey should resolve: " + slug);
				assertEquals("emergency_task." + slug, byKey.entry().itemKey());
			}

			// Boss Trial spawn eggs: bosses and minions map to their owning boss page
			for (String slug : java.util.List.of("warlord", "banner_warlord", "axeman", "crossbowman", "banner", "grand_banner", "spear")) {
				WikiItemResolver.ResolvedTarget byModel = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/boss_trial/spawn_egg_" + slug, index
				);
				assertNotNull(byModel, "Warlord group egg should resolve: " + slug);
				assertEquals("boss_trial.banner_warlord", byModel.entry().itemKey());

				WikiItemResolver.ResolvedTarget byKey = WikiItemResolver.resolveCreatureTargetByUniqueKey(
						"boss_trial_spawn_egg_" + slug, null, false, "", index
				);
				assertNotNull(byKey);
				assertEquals("boss_trial.banner_warlord", byKey.entry().itemKey());
			}
			for (String slug : java.util.List.of("mage", "tri_mage", "envoy_fire", "envoy_frost", "envoy_wind")) {
				WikiItemResolver.ResolvedTarget byModel = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/boss_trial/spawn_egg_" + slug, index
				);
				assertNotNull(byModel, "Tri-Mage group egg should resolve: " + slug);
				assertEquals("boss_trial.tri_mage", byModel.entry().itemKey());
			}
			for (String slug : java.util.List.of("colossus", "crystal_colossus")) {
				WikiItemResolver.ResolvedTarget byModel = WikiItemResolver.resolveCreatureTargetByModelPath(
						"minecraft:custom/boss_trial/spawn_egg_" + slug, index
				);
				assertNotNull(byModel, "Colossus egg should resolve: " + slug);
				assertEquals("boss_trial.crystal_colossus", byModel.entry().itemKey());
			}

			// Ocean creatures & unsupported eggs must not redirect
			assertNull(WikiItemResolver.resolveCreatureTargetByModelPath("minecraft:custom/leisure_fishing/spawn_egg_clam", index));
			assertNull(WikiItemResolver.resolveCreatureTargetByUniqueKey("leisure_fishing_spawn_egg_clam", null, false, "", index));
			assertNull(WikiItemResolver.resolveCreatureTargetByModelPath("minecraft:custom/boss_trial/spawn_egg_core_fire", index));
		}
	}

	@Test
	void wikiDataParseToleratesNullAndMalformedFields() {
		String malformed = """
				{
				  "schemaVersion": "not-an-int",
				  "dataVersion": null,
				  "baseUrl": 123,
				  "elements": "bad-type",
				  "magicWeapons": {
				    "magic_system.weapon.test": {
				      "key": "test",
				      "itemKey": "magic_system.weapon.test",
				      "name": "測試法杖",
				      "elements": "not-an-array",
				      "skills": [
				        {
				          "key": "bolt",
				          "name": "測試彈",
				          "stage": "bad",
				          "cooldown": "NaN",
				          "costs": { "fire": "oops", "ice": 10 },
				          "previewMeta": { "width": "bad", "height": 540, "fps": "inf" }
				        }
				      ]
				    }
				  },
				  "items": {
				    "test.item": {
				      "itemKey": "test.item",
				      "name": "測試物品",
				      "infobox": null,
				      "usage": "not-an-array",
				      "obtainTable": "not-an-object"
				    }
				  },
				  "pages": null,
				  "creatures": [],
				  "modelAliases": {
				    "nekodragon/whistle_fire": "test.item",
				    "bad_alias": { "nested": true }
				  }
				}
				""";
		WikiData.WikiIndex index = WikiData.parse(malformed);
		assertEquals(1, index.schemaVersion());
		assertNotNull(index.resolveByKey("magic_system.weapon.test"));
		assertEquals(1, index.resolveByKey("magic_system.weapon.test").weapon().skills().size());
		assertEquals(10, index.resolveByKey("magic_system.weapon.test").weapon().skills().getFirst().costs().get("ice"));
		assertFalse(index.resolveByKey("magic_system.weapon.test").weapon().skills().getFirst().costs().containsKey("fire"));
		assertNotNull(index.resolveByKey("test.item"));
		assertEquals(WikiData.WikiIndex.EMPTY, WikiData.parse("[]"));
	}

	@Test
	void resolveByModelPathMatchesNestedSuffixAliases() {
		WikiData.WikiIndex index = WikiData.parse("""
				{
				  "schemaVersion": 9,
				  "items": {
				    "wiki.nekodragon_whistle": {
				      "itemKey": "wiki.nekodragon_whistle",
				      "name": "龍哨子"
				    }
				  },
				  "modelAliases": {
				    "nekodragon/whistle_fire": "wiki.nekodragon_whistle"
				  }
				}
				""");
		assertNotNull(WikiItemResolver.resolveByModelPath("nekodragon/whistle_fire", index));
		assertNotNull(WikiItemResolver.resolveByModelPath("catrealm:item/custom/nekodragon/whistle_fire", index));
		assertNotNull(WikiItemResolver.resolveByModelPath("catrealm:extra/nested/nekodragon/whistle_fire.json", index));
		assertNull(WikiItemResolver.resolveByModelPath("my_nekodragon/whistle_fire", index));
	}

	@Test
	void computeColumnWidthsNeverOverflowsNarrowViewport() {
		int[][] desiredCases = {
				{100, 100, 100, 100},
				{200, 180, 36, 36, 36},
				{200, 36, 36, 36},
				{60, 60, 60, 60}
		};
		int[] totalWidths = {100, 120, 150, 200};
		for (int i = 0; i < desiredCases.length; i++) {
			int[] widths = WikiDocRenderer.computeColumnWidths(desiredCases[i], totalWidths[i]);
			assertEquals(desiredCases[i].length, widths.length);
			int sum = 0;
			for (int w : widths) {
				assertTrue(w >= 1, "Column width must be positive");
				sum += w;
			}
			assertTrue(sum <= totalWidths[i], "Sum " + sum + " overflowed totalW " + totalWidths[i]);
		}
	}
}
