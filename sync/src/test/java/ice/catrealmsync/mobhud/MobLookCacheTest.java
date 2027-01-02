package ice.catrealmsync.mobhud;

import cat.realm.gateway.api.MobLook;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobLookCacheTest {
	@Test
	void cachesCustomMobAndRefreshesAfterIntervalWithoutFlicker() {
		AtomicLong clock = new AtomicLong(1_000L);
		AtomicInteger calls = new AtomicInteger();
		AtomicReference<CompletableFuture<Optional<MobLook>>> pending = new AtomicReference<>();

		MobLookCache cache = new MobLookCache(uuid -> {
			calls.incrementAndGet();
			CompletableFuture<Optional<MobLook>> future = new CompletableFuture<>();
			pending.set(future);
			return future;
		}, clock::get);

		UUID id = UUID.randomUUID();
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(1, calls.get());
		assertEquals(1, cache.getSnapshot().pendingCount());

		// Repeated call while in flight must not dispatch another lookup
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(1, calls.get());

		MobLook initial = new MobLook(id, Component.literal("晶簇巨像"), 800.0F, 1000.0F);
		pending.get().complete(Optional.of(initial));

		assertEquals(Optional.of(initial), cache.getCached(id));
		assertEquals(Optional.of(initial), cache.getOrRequest(id, 500L));
		assertEquals(1, calls.get());

		// Inside refresh window: still no new query
		clock.addAndGet(499L);
		assertEquals(Optional.of(initial), cache.getOrRequest(id, 500L));
		assertEquals(1, calls.get());

		// At refresh window: dispatches refresh while still returning previous value (no flicker)
		clock.addAndGet(1L);
		assertEquals(Optional.of(initial), cache.getOrRequest(id, 500L));
		assertEquals(2, calls.get());

		MobLook damaged = new MobLook(id, Component.literal("晶簇巨像"), 650.0F, 1000.0F);
		pending.get().complete(Optional.of(damaged));
		assertEquals(Optional.of(damaged), cache.getCached(id));
	}

	@Test
	void negativeCacheSuppressesRepeatedLookupsUntilTtlExpires() {
		AtomicLong clock = new AtomicLong(10_000L);
		AtomicInteger calls = new AtomicInteger();

		MobLookCache cache = new MobLookCache(uuid -> {
			calls.incrementAndGet();
			return CompletableFuture.completedFuture(Optional.empty());
		}, clock::get);

		UUID id = UUID.randomUUID();
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(1, calls.get());

		clock.addAndGet(MobLookCache.NEGATIVE_CACHE_TTL_MS - 1);
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(1, calls.get());

		clock.addAndGet(1L);
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(2, calls.get());
	}

	@Test
	void failureBacksOffAndPreservesExistingMobData() {
		AtomicLong clock = new AtomicLong(20_000L);
		AtomicInteger calls = new AtomicInteger();
		UUID id = UUID.randomUUID();
		MobLook mob = new MobLook(id, Component.literal("三相術士"), 500.0F, 500.0F);

		MobLookCache cache = new MobLookCache(uuid -> {
			int attempt = calls.incrementAndGet();
			if (attempt == 1) {
				return CompletableFuture.completedFuture(Optional.of(mob));
			}
			return CompletableFuture.failedFuture(new TimeoutException("timeout"));
		}, clock::get);

		cache.getOrRequest(id, 500L);
		assertEquals(Optional.of(mob), cache.getCached(id));

		// Trigger refresh that times out; existing mob data stays cached
		clock.addAndGet(500L);
		assertEquals(Optional.of(mob), cache.getOrRequest(id, 500L));
		assertEquals(2, calls.get());
		assertEquals(Optional.of(mob), cache.getCached(id));

		// During backoff window no retry is issued
		clock.addAndGet(MobLookCache.FAILURE_BACKOFF_MS - 1);
		assertEquals(Optional.of(mob), cache.getOrRequest(id, 500L));
		assertEquals(2, calls.get());

		// After backoff window retry is allowed
		clock.addAndGet(1L);
		assertEquals(Optional.of(mob), cache.getOrRequest(id, 500L));
		assertEquals(3, calls.get());
	}

	@Test
	void unsupportedOperationStopsFurtherLookupsUntilClear() {
		AtomicLong clock = new AtomicLong(30_000L);
		AtomicInteger calls = new AtomicInteger();

		MobLookCache cache = new MobLookCache(uuid -> {
			calls.incrementAndGet();
			return CompletableFuture.failedFuture(new UnsupportedOperationException("no lookMob"));
		}, clock::get);

		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		cache.getOrRequest(first, 500L);
		assertTrue(cache.isUnsupported());
		assertEquals(1, calls.get());

		cache.getOrRequest(second, 500L);
		assertEquals(1, calls.get());

		cache.clear();
		assertFalse(cache.isUnsupported());
		cache.getOrRequest(second, 500L);
		assertEquals(2, calls.get());
	}

	@Test
	void clearDiscardsInFlightCompletionFromPreviousSession() {
		AtomicLong clock = new AtomicLong(40_000L);
		CompletableFuture<Optional<MobLook>> inFlight = new CompletableFuture<>();
		MobLookCache cache = new MobLookCache(uuid -> inFlight, clock::get);

		UUID id = UUID.randomUUID();
		cache.getOrRequest(id, 500L);
		cache.clear();

		inFlight.complete(Optional.of(new MobLook(id, Component.literal("舊連線生物"), 10.0F, 10.0F)));
		assertTrue(cache.getCached(id).isEmpty());
		assertEquals(0, cache.getSnapshot().totalEntryCount());
	}

	@Test
	void resolveNameFallsBackWhenMobNameIsNull() {
		UUID id = UUID.randomUUID();
		Component fallback = Component.literal("Interaction");
		Component named = Component.literal("戰旗統領");

		assertEquals(named, MobLookCache.resolveName(new MobLook(id, named, 10.0F, 20.0F), fallback));
		assertEquals(fallback, MobLookCache.resolveName(new MobLook(id, null, 10.0F, 20.0F), fallback));
	}

	@Test
	void evictsExpiredAndOverCapacityEntries() {
		AtomicLong clock = new AtomicLong(50_000L);
		MobLookCache cache = new MobLookCache(uuid -> CompletableFuture.completedFuture(
				Optional.of(new MobLook(uuid, Component.literal("Mob"), 20.0F, 20.0F))
		), clock::get);

		UUID first = UUID.randomUUID();
		cache.getOrRequest(first, 500L);
		for (int i = 0; i < MobLookCache.MAX_ENTRIES + 10; i++) {
			cache.getOrRequest(UUID.randomUUID(), 500L);
		}
		assertTrue(cache.getSnapshot().totalEntryCount() <= MobLookCache.MAX_ENTRIES);
		assertTrue(cache.getCached(first).isEmpty());

		clock.addAndGet(MobLookCache.ENTRY_EXPIRE_MS);
		assertEquals(0, cache.getSnapshot().totalEntryCount());
	}

	@Test
	void repeatedGetCachedReadsDoNotPreventExpiry() {
		AtomicLong clock = new AtomicLong(1_000L);
		UUID id = UUID.randomUUID();
		MobLook mob = new MobLook(id, Component.literal("石像鬼"), 100.0F, 100.0F);
		MobLookCache cache = new MobLookCache(
				uuid -> CompletableFuture.completedFuture(Optional.of(mob)),
				clock::get
		);

		cache.getOrRequest(id, 500L);
		assertEquals(Optional.of(mob), cache.getCached(id));

		// Read repeatedly before expiry without refreshing
		clock.addAndGet(MobLookCache.ENTRY_EXPIRE_MS / 2);
		assertEquals(Optional.of(mob), cache.getCached(id));

		clock.set(1_000L + MobLookCache.ENTRY_EXPIRE_MS - 1);
		assertEquals(Optional.of(mob), cache.getCached(id));

		// Exactly at ENTRY_EXPIRE_MS since last update, entry must expire despite prior reads
		clock.set(1_000L + MobLookCache.ENTRY_EXPIRE_MS);
		assertTrue(cache.getCached(id).isEmpty());
	}

	@Test
	void backendInvokedWithoutHoldingCacheLockAndHandlesSyncExceptions() {
		AtomicLong clock = new AtomicLong(5_000L);
		AtomicReference<MobLookCache> cacheRef = new AtomicReference<>();
		AtomicBoolean heldLockDuringBackend = new AtomicBoolean(true);
		AtomicInteger calls = new AtomicInteger();

		MobLookCache cache = new MobLookCache(uuid -> {
			calls.incrementAndGet();
			heldLockDuringBackend.set(Thread.holdsLock(cacheRef.get()));
			throw new RuntimeException("sync failure");
		}, clock::get);
		cacheRef.set(cache);

		UUID id = UUID.randomUUID();
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertFalse(heldLockDuringBackend.get(), "backend.lookMob must not run while holding MobLookCache monitor");
		assertEquals(0, cache.getSnapshot().pendingCount(), "sync exception must clear requestInFlight");

		// Backoff applies after synchronous failure
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(1, calls.get());

		clock.addAndGet(MobLookCache.FAILURE_BACKOFF_MS);
		assertTrue(cache.getOrRequest(id, 500L).isEmpty());
		assertEquals(2, calls.get());
	}

	@Test
	void onMobConfirmedRunsAfterCacheUpdateAndOutsideLockOnlyForConfirmedMobs() {
		AtomicLong clock = new AtomicLong(10_000L);
		AtomicReference<MobLookCache> cacheRef = new AtomicReference<>();
		AtomicReference<CompletableFuture<Optional<MobLook>>> pending = new AtomicReference<>();
		AtomicInteger confirmedCallbacks = new AtomicInteger();
		AtomicBoolean sawConfirmedMobInCallback = new AtomicBoolean(false);
		AtomicBoolean heldLockInCallback = new AtomicBoolean(true);
		UUID mobId = UUID.randomUUID();

		MobLookCache cache = new MobLookCache(
				uuid -> {
					CompletableFuture<Optional<MobLook>> future = new CompletableFuture<>();
					pending.set(future);
					return future;
				},
				clock::get,
				MobLookCache.NEGATIVE_CACHE_TTL_MS,
				MobLookCache.ENTRY_EXPIRE_MS,
				MobLookCache.MAX_ENTRIES,
				() -> {
					confirmedCallbacks.incrementAndGet();
					heldLockInCallback.set(Thread.holdsLock(cacheRef.get()));
					sawConfirmedMobInCallback.set(cacheRef.get().getCached(mobId).isPresent());
				}
		);
		cacheRef.set(cache);

		// Positive completion triggers callback AFTER state is updated
		cache.getOrRequest(mobId, 500L);
		MobLook mob = new MobLook(mobId, Component.literal("貓龍"), 200.0F, 200.0F);
		pending.get().complete(Optional.of(mob));
		assertEquals(1, confirmedCallbacks.get());
		assertTrue(sawConfirmedMobInCallback.get(), "getCached must already see confirmed mob inside onMobConfirmed");
		assertFalse(heldLockInCallback.get(), "onMobConfirmed must run outside MobLookCache monitor");

		// Negative completion must not trigger callback
		cache.getOrRequest(UUID.randomUUID(), 500L);
		pending.get().complete(Optional.empty());
		assertEquals(1, confirmedCallbacks.get());

		// Stale generation completion after clear must not trigger callback
		UUID staleId = UUID.randomUUID();
		cache.getOrRequest(staleId, 500L);
		CompletableFuture<Optional<MobLook>> staleFuture = pending.get();
		cache.clear();
		staleFuture.complete(Optional.of(new MobLook(staleId, Component.literal("舊生物"), 10.0F, 10.0F)));
		assertEquals(1, confirmedCallbacks.get());
	}
}
