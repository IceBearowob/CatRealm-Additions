package ice.catrealmadditions.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmCommandPolicyTest {
	@Test
	void allowsSafeGuiAndInfoCommands() {
		assertSafe("/menu", "/menu");
		assertSafe("/menu more", "/menu more");
		assertSafe("/menu mode pve", "/menu mode pve");
		assertSafe("/player show rumizuki_0424", "/player show rumizuki_0424");
		assertSafe("/player show .JakeMitten4510", "/player show .JakeMitten4510");
		assertSafe("/guide plush 2", "/guide plush 2");
		assertSafe("/shop", "/shop");
		assertSafe("/shop catnip price", "/shop catnip price");
		assertSafe("/raffle coin prizes", "/raffle coin prizes");
		assertSafe("/sign sheet normal", "/sign sheet normal");
		assertSafe("/mail", "/mail");
		assertSafe("/mail page 2", "/mail page 2");
		assertSafe("/paidstore:to", "/to");
		assertSafe("/config", "/config");
		assertSafe("/buff", "/buff");
	}

	@Test
	void classifiesTeleportSpendingAndMutationCommandsAsCaution() {
		assertCaution("/to by nekofumi_yuyu", "/to by nekofumi_yuyu");
		assertCaution("/to by .Steve", "/to by .Steve");
		assertCaution("/go Alex", "/go Alex");
		assertCaution("/beacon go home", "/beacon go home");
		assertCaution("/land go normal,-10,18", "/land go normal,-10,18");
		assertCaution("/mail pay Ice_CatBear", "/mail pay Ice_CatBear");
		assertCaution("/mail pay Ice_CatBear 1000", "/mail pay Ice_CatBear 1000");
		assertCaution("/shop catnip buy 10", "/shop catnip buy 10");
		assertCaution("/land remove normal,0,0", "/land remove normal,0,0");
		assertCaution("/mail clear", "/mail clear");
		assertCaution("/raffle coin buy", "/raffle coin buy");
		assertCaution("/auction sword bid 5000", "/auction sword bid 5000");
		assertCaution("/friend remove Steve", "/friend remove Steve");
		assertCaution("/pass buy", "/pass buy");
		assertCaution("/rank buy 5", "/rank buy 5");
	}

	@Test
	void rejectsUnknownMalformedAndNonSlashCommands() {
		assertNull(CatRealmCommandPolicy.evaluate("/unknowncmd"));
		assertNull(CatRealmCommandPolicy.evaluate("/to by bad\nname"));
		assertNull(CatRealmCommandPolicy.evaluate("menu"));
		assertNull(CatRealmCommandPolicy.evaluate("123", true));
		assertNull(CatRealmCommandPolicy.evaluate("/", true));
	}

	@Test
	void backtickCodeSpanPreservesFullMultiWordSlashCommand() {
		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate("/mail msg TW_starshine 10", true);
		assertNotNull(eval);
		assertEquals("/mail msg TW_starshine 10", eval.normalizedCommand());
		assertTrue(eval.isCaution());
	}

	private static void assertSafe(String input, String expectedNormalized) {
		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(input);
		assertNotNull(eval, () -> "Expected allowed safe command: " + input);
		assertEquals(expectedNormalized, eval.normalizedCommand());
		assertFalse(eval.isCaution());
	}

	private static void assertCaution(String input, String expectedNormalized) {
		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(input);
		assertNotNull(eval, () -> "Expected allowed caution command: " + input);
		assertEquals(expectedNormalized, eval.normalizedCommand());
		assertTrue(eval.isCaution());
	}
}
