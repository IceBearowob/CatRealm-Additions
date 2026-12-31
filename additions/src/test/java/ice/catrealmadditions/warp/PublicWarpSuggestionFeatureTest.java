package ice.catrealmadditions.warp;

import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PublicWarpSuggestionFeatureTest {
	@Test
	void parsesAndDeduplicatesPublicNames() {
		String json = """
				{
				  "publics": [
				    {"name": "Ice_CatBear"},
				    {"name": "ice_catbear"},
				    {"name": " .BedrockUser "},
				    {"name": ""},
				    {"other": "ignored"},
				    "not_an_object"
				  ]
				}
				""";
		assertEquals(List.of("Ice_CatBear", ".BedrockUser"), PublicWarpSuggestionFeature.parsePublicNames(json));
		assertEquals(List.of(), PublicWarpSuggestionFeature.parsePublicNames(""));
		assertEquals(List.of(), PublicWarpSuggestionFeature.parsePublicNames("{}"));
	}

	@Test
	void parsesOnlyToByThirdArgumentQueries() {
		PublicWarpSuggestionFeature.WarpQuery emptyPrefix =
				PublicWarpSuggestionFeature.parsePublicWarpQuery("/to by ", 7);
		assertNotNull(emptyPrefix);
		assertEquals(7, emptyPrefix.argStart());
		assertEquals("", emptyPrefix.typedPrefix());

		PublicWarpSuggestionFeature.WarpQuery partial =
				PublicWarpSuggestionFeature.parsePublicWarpQuery("/TO   BY .Jake", 14);
		assertNotNull(partial);
		assertEquals(9, partial.argStart());
		assertEquals(".Jake", partial.typedPrefix());

		assertNull(PublicWarpSuggestionFeature.parsePublicWarpQuery("/to by", 6));
		assertNull(PublicWarpSuggestionFeature.parsePublicWarpQuery("/to by Alice extra", 18));
		assertNull(PublicWarpSuggestionFeature.parsePublicWarpQuery("/tp by Alice", 12));
		assertNull(PublicWarpSuggestionFeature.parsePublicWarpQuery("/to home Alice", 14));
	}

	@Test
	void mergesServerAndOfflinePublicSuggestionsWithoutDuplicates() {
		String input = "/to by cat";
		PublicWarpSuggestionFeature.WarpQuery query =
				PublicWarpSuggestionFeature.parsePublicWarpQuery(input, input.length());
		assertNotNull(query);

		Suggestions server = Suggestions.create(input, List.of(
				new Suggestion(StringRange.between(7, 10), "CatOnline")
		));
		Suggestions merged = PublicWarpSuggestionFeature.mergeSuggestions(
				query,
				server,
				List.of("catonline", "Ice_CatBear", ".CatBedrock", "UnrelatedPlayer")
		);

		List<String> texts = merged.getList().stream().map(Suggestion::getText).toList();
		assertEquals(List.of(".CatBedrock", "CatOnline", "Ice_CatBear"), texts);
	}
}
