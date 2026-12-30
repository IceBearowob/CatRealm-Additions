package ice.catrealmwiki.config;

import ice.catrealmcore.util.LegacyConfigMigrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmWikiConfigTest {
	@Test
	void defaultsAreExpected() {
		CatRealmWikiConfig cfg = new CatRealmWikiConfig();
		assertTrue(cfg.enabled);
		assertTrue(cfg.playSkillPreview);
		assertFalse(cfg.skipPonderAnimation);
	}

	@Test
	void migratesWikiSectionFromLegacyAdditionsConfig(@TempDir Path tempDir) throws IOException {
		Files.writeString(tempDir.resolve(LegacyConfigMigrator.LEGACY_CONFIG_FILE), """
				{
				  "wiki": {
				    "enabled": false,
				    "playSkillPreview": false,
				    "skipPonderAnimation": true
				  }
				}
				""", StandardCharsets.UTF_8);

		CatRealmWikiConfig migrated = CatRealmWikiConfig.readOrMigrateFromPath(tempDir.resolve("catrealm-wiki.json"));
		assertFalse(migrated.enabled);
		assertFalse(migrated.playSkillPreview);
		assertTrue(migrated.skipPonderAnimation);
	}
}
