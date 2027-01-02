package ice.catrealmadditions.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CatRealmCommandPolicyTest {
	@Test
	void allowsValidSlashCommandsAndNormalizesPluginNamespace() {
		assertAllowed("/menu", "/menu");
		assertAllowed("/menu more", "/menu more");
		assertAllowed("/menu mode pve", "/menu mode pve");
		assertAllowed("/player show rumizuki_0424", "/player show rumizuki_0424");
		assertAllowed("/player show .JakeMitten4510", "/player show .JakeMitten4510");
		assertAllowed("/to by nekofumi_yuyu", "/to by nekofumi_yuyu");
		assertAllowed("/to by .Steve", "/to by .Steve");
		assertAllowed("/mail pay Ice_CatBear 1000", "/mail pay Ice_CatBear 1000");
		assertAllowed("/paidstore:to", "/to");
		assertAllowed("/catrealm:shop catnip buy 10", "/shop catnip buy 10");
		assertAllowed("/customcmd arg1 arg2", "/customcmd arg1 arg2");
		assertAllowed("/fishing quit", "/fishing quit");
	}

	@Test
	void rejectsMalformedControlCharOversizedAndNonSlashCommands() {
		assertNull(CatRealmCommandPolicy.evaluate(null));
		assertNull(CatRealmCommandPolicy.evaluate(""));
		assertNull(CatRealmCommandPolicy.evaluate("/"));
		assertNull(CatRealmCommandPolicy.evaluate("/   "));
		assertNull(CatRealmCommandPolicy.evaluate("menu"));
		assertNull(CatRealmCommandPolicy.evaluate("123", true));
		assertNull(CatRealmCommandPolicy.evaluate("/to by bad\nname"));
		assertNull(CatRealmCommandPolicy.evaluate("/to by bad\u0000name"));
		assertNull(CatRealmCommandPolicy.evaluate("/123invalid"));
		assertNull(CatRealmCommandPolicy.evaluate("/:missingns"));
		assertNull(CatRealmCommandPolicy.evaluate("/ns:"));
		assertNull(CatRealmCommandPolicy.evaluate("/ns:a:b"));
		assertNull(CatRealmCommandPolicy.evaluate("/ns:123"));
		assertNull(CatRealmCommandPolicy.evaluate("/" + "a".repeat(256)));
	}

	@Test
	void preservesFullMultiWordSlashCommandAndStripsLeadingSlash() {
		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate("  /mail msg TW_starshine 10  ", true);
		assertNotNull(eval);
		assertEquals("/mail msg TW_starshine 10", eval.normalizedCommand());
		assertEquals("mail msg TW_starshine 10", eval.withoutLeadingSlash());
	}

	private static void assertAllowed(String input, String expectedNormalized) {
		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(input);
		assertNotNull(eval, () -> "Expected valid command: " + input);
		assertEquals(expectedNormalized, eval.normalizedCommand());
	}
}
