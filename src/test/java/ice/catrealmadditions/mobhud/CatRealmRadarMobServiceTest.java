package ice.catrealmadditions.mobhud;

import cat.realm.gateway.api.MobLook;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatRealmRadarMobServiceTest {
	@Test
	void selectRepresentativesDeduplicatesMultiHitboxMobByMobUuidDeterministically() {
		UUID dragonUuid = UUID.randomUUID();
		UUID slimeUuid = UUID.randomUUID();
		Component dragon = Component.literal("貓龍");
		Component slime = Component.literal("史萊姆");

		Map<Integer, Component> selected = CatRealmRadarMobService.selectRepresentatives(List.of(
				new CatRealmRadarMobService.ConfirmedCandidate(42, dragonUuid, null, dragon),
				new CatRealmRadarMobService.ConfirmedCandidate(17, dragonUuid, null, dragon),
				new CatRealmRadarMobService.ConfirmedCandidate(99, dragonUuid, null, dragon),
				new CatRealmRadarMobService.ConfirmedCandidate(50, slimeUuid, null, slime)
		));

		assertEquals(Map.of(17, dragon, 50, slime), selected);
	}

	@Test
	void selectRepresentativesDeduplicatesHitboxesSharingSameVehicle() {
		Component boss = Component.literal("首領");

		Map<Integer, Component> selected = CatRealmRadarMobService.selectRepresentatives(List.of(
				new CatRealmRadarMobService.ConfirmedCandidate(30, UUID.randomUUID(), 500, boss),
				new CatRealmRadarMobService.ConfirmedCandidate(20, UUID.randomUUID(), 500, boss),
				new CatRealmRadarMobService.ConfirmedCandidate(25, UUID.randomUUID(), 501, boss)
		));

		assertEquals(Map.of(20, boss, 25, boss), selected);
	}

	@Test
	void selectFurnitureRepresentativesDeduplicatesSameBlockAndName() {
		Component feeder = Component.literal("貓耳碗架");
		Component cushion = Component.literal("坐墊");

		Map<Integer, Component> selected = CatRealmRadarMobService.selectFurnitureRepresentatives(List.of(
				new CatRealmRadarMobService.FurnitureCandidate(15, 10, 64, -5, feeder),
				new CatRealmRadarMobService.FurnitureCandidate(8, 10, 64, -5, feeder),
				new CatRealmRadarMobService.FurnitureCandidate(12, 10, 64, -5, cushion),
				new CatRealmRadarMobService.FurnitureCandidate(20, 11, 64, -5, feeder)
		));

		assertEquals(Map.of(8, feeder, 12, cushion, 20, feeder), selected);
	}

	@Test
	void detectsDeathStateTokensAndZeroHealthMobLooks() {
		assertTrue(CatRealmRadarMobService.isDeathStateToken("death"));
		assertTrue(CatRealmRadarMobService.isDeathStateToken("DEATH"));
		assertTrue(CatRealmRadarMobService.isDeathStateToken("dead"));
		assertTrue(CatRealmRadarMobService.isDeathStateToken("death_loop"));
		assertTrue(CatRealmRadarMobService.isDeathStateToken("boss_death"));
		assertFalse(CatRealmRadarMobService.isDeathStateToken("default"));
		assertFalse(CatRealmRadarMobService.isDeathStateToken("labyrinth_bookmite"));
		assertFalse(CatRealmRadarMobService.isDeathStateToken("idle"));
		assertFalse(CatRealmRadarMobService.isDeathStateToken(""));
		assertFalse(CatRealmRadarMobService.isDeathStateToken(null));

		UUID id = UUID.randomUUID();
		assertTrue(CatRealmRadarMobService.isDeadMobLook(new MobLook(id, Component.literal("書蟲"), 0.0F, 40.0F)));
		assertFalse(CatRealmRadarMobService.isDeadMobLook(new MobLook(id, Component.literal("書蟲"), 1.0F, 40.0F)));
		assertFalse(CatRealmRadarMobService.isDeadMobLook(new MobLook(id, Component.literal("NPC"), 0.0F, 0.0F)));

		assertEquals(Component.literal("貓龍"), CatRealmRadarMobService.resolveRadarMobName(
				new MobLook(id, Component.literal("貓龍"), 40.0F, 40.0F), null));
		assertEquals(Component.literal("自訂名"), CatRealmRadarMobService.resolveRadarMobName(
				new MobLook(id, null, 40.0F, 40.0F), Component.literal("自訂名")));
		assertEquals(null, CatRealmRadarMobService.resolveRadarMobName(
				new MobLook(id, null, 40.0F, 40.0F), null));
		assertEquals(null, CatRealmRadarMobService.resolveRadarMobName(
				new MobLook(id, Component.literal("   "), 40.0F, 40.0F), Component.literal("")));
	}

	@Test
	void radarMobLookCacheHonorsCustomNegativeTtlAndNeedsQuery() {
		AtomicLong clock = new AtomicLong(1_000L);
		MobLookCache cache = new MobLookCache(
				uuid -> CompletableFuture.completedFuture(Optional.empty()),
				clock::get,
				60_000L,
				60_000L,
				1024
		);

		UUID furnitureId = UUID.randomUUID();
		assertTrue(cache.needsQuery(furnitureId));

		cache.getOrRequest(furnitureId, 10_000L);
		assertFalse(cache.needsQuery(furnitureId));

		clock.addAndGet(59_999L);
		assertFalse(cache.needsQuery(furnitureId));

		clock.addAndGet(1L);
		assertTrue(cache.needsQuery(furnitureId));
	}

	@Test
	void radarMobLookCacheNeedsQueryReturnsTrueWhenRefreshDue() {
		AtomicLong clock = new AtomicLong(5_000L);
		UUID mobId = UUID.randomUUID();
		MobLook mob = new MobLook(mobId, Component.literal("貓龍"), 40.0F, 40.0F);
		MobLookCache cache = new MobLookCache(
				uuid -> CompletableFuture.completedFuture(Optional.of(mob)),
				clock::get,
				60_000L,
				60_000L,
				1024
		);

		cache.getOrRequest(mobId, 10_000L);
		assertFalse(cache.needsQuery(mobId));

		clock.addAndGet(9_999L);
		assertFalse(cache.needsQuery(mobId));

		clock.addAndGet(1L);
		assertTrue(cache.needsQuery(mobId));
	}
}
