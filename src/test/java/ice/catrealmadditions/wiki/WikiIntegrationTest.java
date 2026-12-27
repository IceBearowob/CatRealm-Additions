package ice.catrealmadditions.wiki;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikiIntegrationTest {
	@Test
	void bundledWikiIndexParsesMagicWeaponsAndCatRealmItems() throws Exception {
		try (InputStream in = WikiIntegrationTest.class.getResourceAsStream("/assets/catrealm-additions/wiki-items.json")) {
			assertNotNull(in, "Bundled wiki-items.json must exist in resources");
			WikiData.WikiIndex index = WikiData.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));

			assertFalse(index.isEmpty());
			assertEquals(45, index.magicWeapons().size());
			assertTrue(index.items().size() >= 800);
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
			assertEquals("/media/magic/gif/stardust.gif", compass.weapon().skills().get(0).previewGif());
			assertEquals(
					URI.create("https://icebearowob.github.io/CatRealm-Wiki/items/magic-weapons.html"),
					compass.buildPageUri()
			);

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

			// Enchant Stone (超頻附魔石): per-enchant effect, infobox, and full details from special-enchants.md
			WikiData.ResolvedEntry overclockStone = index.resolveByKey("enchant_breakthrough.stone.overclocking");
			assertNotNull(overclockStone);
			assertTrue(overclockStone.itemWhat().contains("超頻"));
			assertTrue(overclockStone.itemInfobox().stream().anyMatch(kv -> kv.key().equals("可突破物品")));
			assertTrue(overclockStone.itemUsageLines().stream().anyMatch(l -> l.contains("20%／40%")));

			// Refining Plate (道具精煉板): usage explicitly lists target tools
			WikiData.ResolvedEntry toolPlate = index.resolveByKey("enchant_breakthrough.plate.tool");
			assertNotNull(toolPlate);
			assertTrue(toolPlate.itemUsageLines().getFirst().contains("魔法武器"));

			// Mimicry Card (烈焰使者能力卡): obtain vs usage not swapped
			WikiData.ResolvedEntry blazeCard = index.resolveByKey("mimicry_card.blaze");
			assertNotNull(blazeCard);
			assertTrue(blazeCard.itemObtainLines().getFirst().contains("能力卡包"));
			assertTrue(blazeCard.itemUsageLines().getFirst().contains("火球"));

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
}
