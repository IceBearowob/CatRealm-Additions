package ice.catrealmcore.util;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyConfigMigratorTest {
	static final class SampleSection {
		boolean enabled = true;
		int limit = 10;
	}

	@Test
	void readsLegacySectionWithoutModifyingSourceFile(@TempDir Path tempDir) throws IOException {
		Path legacy = tempDir.resolve(LegacyConfigMigrator.LEGACY_CONFIG_FILE);
		String json = """
				{
				  "wiki": { "enabled": false, "limit": 42 }
				}
				""";
		Files.writeString(legacy, json, StandardCharsets.UTF_8);

		Optional<JsonObject> root = LegacyConfigMigrator.readLegacyRoot(tempDir);
		assertTrue(root.isPresent());
		Optional<SampleSection> section = LegacyConfigMigrator.readSection(root.get(), "wiki", SampleSection.class);
		assertTrue(section.isPresent());
		assertFalse(section.get().enabled);
		assertEquals(42, section.get().limit);
		assertTrue(Files.exists(legacy));
	}

	@Test
	void copiesLegacyFileOnlyWhenTargetAbsent(@TempDir Path tempDir) throws IOException {
		Path legacy = tempDir.resolve("old.json");
		Path target = tempDir.resolve("new.json");
		Files.writeString(legacy, "[1,2,3]", StandardCharsets.UTF_8);

		assertTrue(LegacyConfigMigrator.copyFileIfAbsent(target, legacy));
		assertEquals("[1,2,3]", Files.readString(target, StandardCharsets.UTF_8));

		Files.writeString(target, "[9]", StandardCharsets.UTF_8);
		assertFalse(LegacyConfigMigrator.copyFileIfAbsent(target, legacy));
		assertEquals("[9]", Files.readString(target, StandardCharsets.UTF_8));
	}

	@Test
	void cachesNormalizedPathAndClearsOnDemand(@TempDir Path tempDir) throws IOException {
		LegacyConfigMigrator.clearCache();
		Path legacy = tempDir.resolve(LegacyConfigMigrator.LEGACY_CONFIG_FILE);
		Files.writeString(legacy, "{ \"wiki\": { \"enabled\": false } }", StandardCharsets.UTF_8);

		Path unnormalized = tempDir.resolve("sub").resolve("..");
		LegacyConfigMigrator.preloadLegacyRoot(unnormalized);

		// Overwrite on disk; cached snapshot should still be returned for normalized path
		Files.writeString(legacy, "{ \"wiki\": { \"enabled\": true } }", StandardCharsets.UTF_8);
		Optional<JsonObject> cached = LegacyConfigMigrator.readLegacyRoot(tempDir);
		assertTrue(cached.isPresent());
		assertFalse(cached.get().getAsJsonObject("wiki").get("enabled").getAsBoolean());

		// After clearCache, deleting the file should not resurrect the old snapshot
		LegacyConfigMigrator.clearCache();
		Files.deleteIfExists(legacy);
		assertTrue(LegacyConfigMigrator.readLegacyRoot(tempDir).isEmpty());
	}
}
