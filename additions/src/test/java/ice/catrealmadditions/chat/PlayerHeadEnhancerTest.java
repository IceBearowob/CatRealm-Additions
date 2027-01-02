package ice.catrealmadditions.chat;

import ice.catrealmadditions.config.CatRealmConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerHeadEnhancerTest {
	private static final ChatComponentTransformer TRANSFORMER = ChatComponentTransformer.createDefault();
	private static final UUID MOH_UUID = UUID.fromString("11111111-2222-3333-4444-555555555555");
	private static final UUID CLOUD_UUID = UUID.fromString("44444444-5555-6666-7777-888888888888");

	private static GatewayPlayerIndex.Snapshot samplePlayers() {
		return GatewayPlayerIndex.fromEntries(List.of(
				new GatewayPlayerIndex.PlayerEntry("MohDragon", MOH_UUID, null, GatewayPlayerIndex.Relation.ONLINE, true, false, false, ""),
				new GatewayPlayerIndex.PlayerEntry("cloud_7508", CLOUD_UUID, null, GatewayPlayerIndex.Relation.FRIEND, true, false, false, "")
		));
	}

	private static PlayerHeadEnhancer.FaceLookup alwaysReady(List<String> capturedQueries) {
		return query -> {
			capturedQueries.add(query);
			return new PlayerFaceCache.LookupResult(PlayerFaceCache.LookupState.READY, PlayerFaceCache.computeCacheKey(query));
		};
	}

	@Test
	void normalChannelChatWithGradientNicknameInsertsHeadRightAfterOpenAngle() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		FontDescription channelFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("plugins", "chat_icons"));
		FontDescription rankFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("plugins", "rank_icons"));

		// Matches CatRealm screenshot 1: [^] <[fire]我要彩色名字> A (split gradient siblings)
		Component msg = Component.empty()
				.append(Component.literal("^").withStyle(Style.EMPTY.withFont(channelFont)))
				.append(Component.literal(" <").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("\uE020").withStyle(Style.EMPTY.withFont(rankFont)))
				.append(Component.literal("我").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF4444))))
				.append(Component.literal("要").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF5555))))
				.append(Component.literal("彩").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF6666))))
				.append(Component.literal("色").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF7777))))
				.append(Component.literal("名").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF8888))))
				.append(Component.literal("字").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF9999))))
				.append(Component.literal("> A").withStyle(ChatFormatting.WHITE));

		List<String> queries = new ArrayList<>();
		Component output = TRANSFORMER.transform(
				msg,
				ChatLinkContext.create(cfg, msg.getString(), GatewayPlayerIndex.Snapshot.EMPTY),
				alwaysReady(queries),
				null
		);

		assertEquals(List.of("我要彩色名字"), queries);
		assertEquals("^ <" + PlayerHeadEnhancer.HEAD_GLYPH + "\uE020我要彩色名字> A", output.getString());

		LeafSpan headLeaf = findHeadLeaf(output);
		FontDescription.Resource font = assertInstanceOf(FontDescription.Resource.class, headLeaf.style().getFont());
		assertEquals(PlayerFaceCache.computeCacheKey("我要彩色名字"), PlayerFaceCache.extractCacheKey(font.id()));
		assertEquals(0xFFFFFF, headLeaf.style().getColor().getValue());
	}

	@Test
	void outgoingAndIncomingWhispersInsertHeadOnlyBeforeOtherPartyNeverBeforeSelf() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// Matches CatRealm screenshot 2: [M] <我> → <[fire]cloud_7508> 喵
		Component outgoing = Component.literal("[M] <我> → <\uE020cloud_7508> 喵");
		List<String> outQueries = new ArrayList<>();
		Component outTransformed = TRANSFORMER.transform(
				outgoing,
				ChatLinkContext.create(cfg, outgoing.getString(), samplePlayers()),
				alwaysReady(outQueries),
				null
		);

		assertEquals(List.of(CLOUD_UUID.toString()), outQueries);
		assertTrue(outTransformed.getString().startsWith("[M] <我> → <" + PlayerHeadEnhancer.HEAD_GLYPH + "\uE020cloud_7508> 喵"));
		assertFalse(outTransformed.getString().contains("<" + PlayerHeadEnhancer.HEAD_GLYPH + "我>"));

		// Incoming whisper: [M] <[fire]cloud_7508> → <我> 喵
		Component incoming = Component.literal("[M] <\uE020cloud_7508> → <我> 喵");
		List<String> inQueries = new ArrayList<>();
		Component inTransformed = TRANSFORMER.transform(
				incoming,
				ChatLinkContext.create(cfg, incoming.getString(), samplePlayers()),
				alwaysReady(inQueries),
				null
		);

		assertEquals(List.of(CLOUD_UUID.toString()), inQueries);
		assertTrue(inTransformed.getString().startsWith("[M] <" + PlayerHeadEnhancer.HEAD_GLYPH + "\uE020cloud_7508> → <我> 喵"));
	}

	@Test
	void notFound404AndPendingLeaveMessageUntouchedAndRecordPendingForBackfill() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();
		Component msg = Component.literal("<MohDragon> hello");

		// 404 / NOT_FOUND must leave message untouched and never schedule backfill
		List<String> pendingKeys = new ArrayList<>();
		Component notFoundOut = TRANSFORMER.transform(
				msg,
				ChatLinkContext.create(cfg, msg.getString(), samplePlayers()),
				q -> new PlayerFaceCache.LookupResult(PlayerFaceCache.LookupState.NOT_FOUND, PlayerFaceCache.computeCacheKey(q)),
				(target, key, offset) -> pendingKeys.add(key)
		);
		assertFalse(notFoundOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
		assertTrue(pendingKeys.isEmpty());

		// PENDING leaves message untouched immediately, records pending backfill, and backfill patches cleanly
		int[] capturedOffset = new int[]{-1};
		Component[] capturedTarget = new Component[1];
		Component pendingOut = TRANSFORMER.transform(
				msg,
				ChatLinkContext.create(cfg, msg.getString(), samplePlayers()),
				q -> new PlayerFaceCache.LookupResult(PlayerFaceCache.LookupState.PENDING, PlayerFaceCache.computeCacheKey(q)),
				(target, key, offset) -> {
					capturedTarget[0] = target;
					pendingKeys.add(key);
					capturedOffset[0] = offset;
				}
		);
		assertFalse(pendingOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
		assertEquals(1, pendingKeys.size());
		assertEquals(1, capturedOffset[0]);

		Component backfilled = PlayerHeadEnhancer.insertHeadAtOffset(capturedTarget[0], capturedOffset[0], pendingKeys.get(0));
		assertEquals("<" + PlayerHeadEnhancer.HEAD_GLYPH + "MohDragon> hello", backfilled.getString());
	}

	@Test
	void skipsWhenAlreadyHasPlayerSpriteOrDisabledOrNonHeaderProse() {
		CatRealmConfig.ChatLinksConfig cfg = new CatRealmConfig.ChatLinksConfig();

		// 1. Existing PlayerSprite (e.g. from another mod) must not be duplicated
		Component withSprite = Component.empty()
				.append(Component.literal("[M] <我> → <"))
				.append(Component.object(new PlayerSprite(ResolvableProfile.createUnresolved("cloud_7508"), true)))
				.append(Component.literal("cloud_7508> 喵"));
		List<String> spriteQueries = new ArrayList<>();
		Component spriteOut = TRANSFORMER.transform(
				withSprite,
				ChatLinkContext.create(cfg, withSprite.getString(), samplePlayers()),
				alwaysReady(spriteQueries),
				null
		);
		assertFalse(spriteOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
		assertTrue(spriteQueries.isEmpty());

		// 2. Non-header prose containing <tag> must not get a head
		Component prose = Component.literal("請輸入 <MohDragon> 來查詢");
		List<String> proseQueries = new ArrayList<>();
		Component proseOut = TRANSFORMER.transform(
				prose,
				ChatLinkContext.create(cfg, prose.getString(), samplePlayers()),
				alwaysReady(proseQueries),
				null
		);
		assertFalse(proseOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
		assertTrue(proseQueries.isEmpty());

		// 3. Config toggle off skips heads
		cfg.showPlayerHeads = false;
		Component chat = Component.literal("<MohDragon> hello");
		Component disabledOut = TRANSFORMER.transform(
				chat,
				ChatLinkContext.create(cfg, chat.getString(), samplePlayers()),
				alwaysReady(new ArrayList<>()),
				null
		);
		assertFalse(disabledOut.getString().contains(PlayerHeadEnhancer.HEAD_GLYPH));
	}

	@Test
	void faceUriValidationCacheKeyAndDiskLruEviction(@TempDir Path tempDir) throws IOException {
		URI cjkUri = PlayerFaceCache.buildFaceUri("我要彩色名字");
		assertNotNull(cjkUri);
		assertEquals("https://api.catrealm.net/discord/face/%E6%88%91%E8%A6%81%E5%BD%A9%E8%89%B2%E5%90%8D%E5%AD%97", cjkUri.toString());

		URI bedrockUri = PlayerFaceCache.buildFaceUri(".JakeMitten4510");
		assertNotNull(bedrockUri);
		assertEquals("https://api.catrealm.net/discord/face/.JakeMitten4510", bedrockUri.toString());

		URI spaceUri = PlayerFaceCache.buildFaceUri("A B");
		assertNotNull(spaceUri);
		assertEquals("https://api.catrealm.net/discord/face/A%20B", spaceUri.toString());

		assertNull(PlayerFaceCache.buildFaceUri("../etc/passwd"));
		assertNull(PlayerFaceCache.buildFaceUri("foo?bar=1"));
		assertFalse(PlayerFaceCache.isAllowedFaceUri(URI.create("http://api.catrealm.net/discord/face/Steve")));
		assertFalse(PlayerFaceCache.isAllowedFaceUri(URI.create("https://evil.example/discord/face/Steve")));
		assertFalse(PlayerFaceCache.isAllowedFaceUri(URI.create("https://api.catrealm.net/discord/player/Steve")));

		String key1 = PlayerFaceCache.computeCacheKey("MohDragon");
		String key2 = PlayerFaceCache.computeCacheKey("mohdragon");
		assertEquals(key1, key2);
		assertTrue(PlayerFaceCache.isValidCacheKey(key1));
		Identifier fontId = PlayerFaceCache.fontIdForKey(key1);
		assertEquals(key1, PlayerFaceCache.extractCacheKey(fontId));

		// Disk cache LRU trims oldest .png and paired .etag, skips .tmp, and returns deleted keys
		Path tempArtifact = tempDir.resolve("inprogress.png.tmp");
		Files.write(tempArtifact, new byte[]{9, 9});
		for (int i = 0; i < 4; i++) {
			String key = PlayerFaceCache.computeCacheKey("player_" + i);
			Path png = tempDir.resolve(key + ".png");
			Path etag = tempDir.resolve(key + ".etag");
			Files.write(png, new byte[]{1, 2, 3});
			Files.writeString(etag, "\"v" + i + "\"");
			Files.setLastModifiedTime(png, FileTime.from(Instant.ofEpochSecond(1000L + i * 10L)));
		}
		List<String> deletedKeys = PlayerFaceCache.trimDiskCacheReturningDeletedKeys(tempDir, 2, null);

		assertEquals(
				List.of(PlayerFaceCache.computeCacheKey("player_0"), PlayerFaceCache.computeCacheKey("player_1")),
				deletedKeys
		);
		assertFalse(Files.exists(tempDir.resolve(PlayerFaceCache.computeCacheKey("player_0") + ".png")));
		assertFalse(Files.exists(tempDir.resolve(PlayerFaceCache.computeCacheKey("player_0") + ".etag")));
		assertFalse(Files.exists(tempDir.resolve(PlayerFaceCache.computeCacheKey("player_1") + ".png")));
		assertTrue(Files.exists(tempDir.resolve(PlayerFaceCache.computeCacheKey("player_2") + ".png")));
		assertTrue(Files.exists(tempDir.resolve(PlayerFaceCache.computeCacheKey("player_3") + ".png")));
		assertTrue(Files.exists(tempArtifact), ".tmp files must never be evicted by LRU trim");
	}

	private static LeafSpan findHeadLeaf(Component component) {
		return collectLeaves(component, Style.EMPTY).stream()
				.filter(s -> s.text().equals(PlayerHeadEnhancer.HEAD_GLYPH))
				.findFirst()
				.orElseThrow(() -> new AssertionError("Missing player head glyph in: " + component.getString()));
	}

	private static List<LeafSpan> collectLeaves(Component component, Style parentStyle) {
		Style effective = component.getStyle().applyTo(parentStyle);
		List<LeafSpan> result = new ArrayList<>();
		String text = ChatComponentTransformer.firstPlainText(component);
		if (text != null && !text.isEmpty()) {
			result.add(new LeafSpan(text, effective));
		}
		for (Component sibling : component.getSiblings()) {
			result.addAll(collectLeaves(sibling, effective));
		}
		return result;
	}

	private record LeafSpan(String text, Style style) {
	}
}
