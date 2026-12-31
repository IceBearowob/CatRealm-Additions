package ice.catrealmadditions.warp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmEnvironmentTrackerTest {
	@Test
	void detectsCatRealmTestHostAddressesOnly() {
		assertTrue(CatRealmEnvironmentTracker.isTestCatRealmAddress("test.catrealm.net"));
		assertTrue(CatRealmEnvironmentTracker.isTestCatRealmAddress("cloudflare.test.catrealm.net:25565"));
		assertTrue(CatRealmEnvironmentTracker.isTestCatRealmAddress("TEST.CATREALM.NET."));

		assertFalse(CatRealmEnvironmentTracker.isTestCatRealmAddress("catrealm.net"));
		assertFalse(CatRealmEnvironmentTracker.isTestCatRealmAddress("play.catrealm.net"));
		assertFalse(CatRealmEnvironmentTracker.isTestCatRealmAddress("test.catbud.net"));
		assertFalse(CatRealmEnvironmentTracker.isTestCatRealmAddress(""));
		assertFalse(CatRealmEnvironmentTracker.isTestCatRealmAddress(null));
	}

	@Test
	void detectsEnvironmentFromTabPatchText() {
		assertEquals(Boolean.TRUE, CatRealmEnvironmentTracker.detectTestServerFromTabText("§a貓域 補丁 試驗 26.4"));
		assertEquals(Boolean.TRUE, CatRealmEnvironmentTracker.detectTestServerFromTabText("補丁　試驗"));
		assertEquals(Boolean.FALSE, CatRealmEnvironmentTracker.detectTestServerFromTabText("§e貓域 補丁 正式 v12"));
		assertNull(CatRealmEnvironmentTracker.detectTestServerFromTabText("歡迎來到貓域"));
		assertNull(CatRealmEnvironmentTracker.detectTestServerFromTabText(""));
		assertNull(CatRealmEnvironmentTracker.detectTestServerFromTabText(null));
	}

	@Test
	void buildsCatRealmPublicsApiUrls() {
		assertEquals("https://api.catrealm.net/publics", CatRealmEnvironmentTracker.publicsApiUrl(false));
		assertEquals("https://test-api.catrealm.net/publics", CatRealmEnvironmentTracker.publicsApiUrl(true));
	}
}
