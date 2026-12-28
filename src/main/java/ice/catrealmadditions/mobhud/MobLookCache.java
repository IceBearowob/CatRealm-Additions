package ice.catrealmadditions.mobhud;

import cat.realm.gateway.api.MobLook;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;

/**
 * Throttled cache and state machine for {@code CatrealmGateway#lookMob(UUID)} lookups.
 * Keeps confirmed custom mob data across refreshes to prevent HUD flicker and caches negative lookups.
 */
public final class MobLookCache {
	public static final long DEFAULT_REFRESH_INTERVAL_MS = 500L;
	public static final long NEGATIVE_CACHE_TTL_MS = 5_000L;
	public static final long FAILURE_BACKOFF_MS = 1_500L;
	public static final long ENTRY_EXPIRE_MS = 30_000L;
	public static final int MAX_ENTRIES = 256;

	@FunctionalInterface
	public interface LookupBackend {
		CompletableFuture<Optional<MobLook>> lookMob(UUID uuid);
	}

	public record Snapshot(
			boolean unsupported,
			int customMobCount,
			int totalEntryCount,
			int pendingCount
	) {
	}

	private enum State {
		PENDING,
		CUSTOM_MOB,
		NOT_MOB,
		FAILED
	}

	private static final class Entry {
		State state;
		@Nullable MobLook mobLook;
		boolean requestInFlight;
		long nextQueryAtMs;
		long lastAccessedAtMs;

		Entry(State state, long nowMs) {
			this.state = state;
			this.lastAccessedAtMs = nowMs;
		}
	}

	private static final long EVICT_SWEEP_INTERVAL_MS = 5_000L;

	private final LookupBackend backend;
	private final LongSupplier clockMs;
	private final long negativeCacheTtlMs;
	private final long entryExpireMs;
	private final int maxEntries;
	private final LinkedHashMap<UUID, Entry> entries = new LinkedHashMap<>(64, 0.75f, true);
	private boolean unsupported;
	private long generation;
	private long lastEvictAtMs;

	public MobLookCache(LookupBackend backend) {
		this(backend, System::currentTimeMillis);
	}

	public MobLookCache(LookupBackend backend, LongSupplier clockMs) {
		this(backend, clockMs, NEGATIVE_CACHE_TTL_MS, ENTRY_EXPIRE_MS, MAX_ENTRIES);
	}

	public MobLookCache(
			LookupBackend backend,
			LongSupplier clockMs,
			long negativeCacheTtlMs,
			long entryExpireMs,
			int maxEntries
	) {
		this.backend = backend;
		this.clockMs = clockMs;
		this.negativeCacheTtlMs = negativeCacheTtlMs;
		this.entryExpireMs = entryExpireMs;
		this.maxEntries = maxEntries;
	}

	/**
	 * Returns the cached custom mob result if confirmed, without issuing a new lookup.
	 */
	public synchronized Optional<MobLook> getCached(UUID uuid) {
		long now = this.clockMs.getAsLong();
		Entry entry = this.entries.get(uuid);
		if (entry == null) {
			return Optional.empty();
		}
		if (isExpired(entry, now)) {
			this.entries.remove(uuid);
			return Optional.empty();
		}
		entry.lastAccessedAtMs = now;
		return entry.state == State.CUSTOM_MOB && entry.mobLook != null
				? Optional.of(entry.mobLook)
				: Optional.empty();
	}

	/**
	 * Returns whether {@code uuid} currently requires a new or refreshed backend lookup.
	 */
	public synchronized boolean needsQuery(UUID uuid) {
		if (this.unsupported) {
			return false;
		}
		long now = this.clockMs.getAsLong();
		Entry entry = this.entries.get(uuid);
		if (entry != null && isExpired(entry, now)) {
			this.entries.remove(uuid);
			entry = null;
		}
		return shouldQuery(entry, now);
	}

	/**
	 * Returns any currently cached custom mob data and triggers an asynchronous lookup/refresh if due.
	 */
	public synchronized Optional<MobLook> getOrRequest(UUID uuid, long refreshIntervalMs) {
		long now = this.clockMs.getAsLong();
		if (now - this.lastEvictAtMs >= EVICT_SWEEP_INTERVAL_MS) {
			evictExpired(now);
		}

		Entry entry = this.entries.get(uuid);
		if (entry != null && isExpired(entry, now)) {
			this.entries.remove(uuid);
			entry = null;
		}
		if (entry != null) {
			entry.lastAccessedAtMs = now;
		}

		Optional<MobLook> current = entry != null && entry.state == State.CUSTOM_MOB && entry.mobLook != null
				? Optional.of(entry.mobLook)
				: Optional.empty();

		if (this.unsupported) {
			return current;
		}

		if (shouldQuery(entry, now)) {
			dispatchLookup(uuid, entry, now, Math.max(DEFAULT_REFRESH_INTERVAL_MS, refreshIntervalMs));
		}

		return current;
	}

	public synchronized boolean isUnsupported() {
		return this.unsupported;
	}

	public synchronized void clear() {
		this.generation++;
		this.entries.clear();
		this.unsupported = false;
		this.lastEvictAtMs = 0L;
	}

	public synchronized Snapshot getSnapshot() {
		long now = this.clockMs.getAsLong();
		evictExpired(now);
		int customCount = 0;
		int pendingCount = 0;
		for (Entry entry : this.entries.values()) {
			if (entry.state == State.CUSTOM_MOB && entry.mobLook != null) {
				customCount++;
			}
			if (entry.requestInFlight) {
				pendingCount++;
			}
		}
		return new Snapshot(this.unsupported, customCount, this.entries.size(), pendingCount);
	}

	/**
	 * Resolves the display name of a {@link MobLook}, falling back when {@code mob.name()} is {@code null}.
	 */
	public static Component resolveName(MobLook mob, Component fallback) {
		Component customName = mob.name();
		return customName != null ? customName : fallback;
	}

	private boolean shouldQuery(@Nullable Entry entry, long now) {
		if (entry == null) {
			return true;
		}
		if (entry.requestInFlight) {
			return false;
		}
		return now >= entry.nextQueryAtMs;
	}

	private void dispatchLookup(UUID uuid, @Nullable Entry existing, long now, long refreshIntervalMs) {
		Entry target = existing;
		if (target == null) {
			target = new Entry(State.PENDING, now);
			this.entries.put(uuid, target);
			enforceCapacity();
		}
		target.requestInFlight = true;
		target.lastAccessedAtMs = now;

		final long requestGeneration = this.generation;
		CompletableFuture<Optional<MobLook>> future;
		try {
			future = this.backend.lookMob(uuid);
		} catch (Throwable error) {
			handleCompletion(uuid, requestGeneration, null, error, refreshIntervalMs);
			return;
		}
		if (future == null) {
			handleCompletion(uuid, requestGeneration, Optional.empty(), null, refreshIntervalMs);
			return;
		}
		future.whenComplete((result, error) ->
				handleCompletion(uuid, requestGeneration, result, error, refreshIntervalMs));
	}

	private synchronized void handleCompletion(
			UUID uuid,
			long requestGeneration,
			@Nullable Optional<MobLook> result,
			@Nullable Throwable error,
			long refreshIntervalMs
	) {
		if (this.generation != requestGeneration) {
			return;
		}

		long now = this.clockMs.getAsLong();
		Entry entry = this.entries.get(uuid);
		if (entry == null) {
			return;
		}
		entry.requestInFlight = false;
		entry.lastAccessedAtMs = now;

		if (error != null) {
			Throwable cause = unwrap(error);
			if (cause instanceof UnsupportedOperationException) {
				this.unsupported = true;
				this.entries.remove(uuid);
			} else if (cause instanceof IllegalStateException) {
				this.entries.remove(uuid);
			} else if (entry.state == State.CUSTOM_MOB && entry.mobLook != null) {
				entry.nextQueryAtMs = now + FAILURE_BACKOFF_MS;
			} else {
				entry.state = State.FAILED;
				entry.mobLook = null;
				entry.nextQueryAtMs = now + FAILURE_BACKOFF_MS;
			}
			return;
		}

		if (result != null && result.isPresent()) {
			entry.state = State.CUSTOM_MOB;
			entry.mobLook = result.get();
			entry.nextQueryAtMs = now + refreshIntervalMs;
		} else {
			entry.state = State.NOT_MOB;
			entry.mobLook = null;
			entry.nextQueryAtMs = now + this.negativeCacheTtlMs;
		}
	}

	private boolean isExpired(Entry entry, long now) {
		return !entry.requestInFlight && (now - entry.lastAccessedAtMs) >= this.entryExpireMs;
	}

	private void evictExpired(long now) {
		this.lastEvictAtMs = now;
		Iterator<Map.Entry<UUID, Entry>> iterator = this.entries.entrySet().iterator();
		while (iterator.hasNext()) {
			Entry entry = iterator.next().getValue();
			if (isExpired(entry, now)) {
				iterator.remove();
			}
		}
	}

	private void enforceCapacity() {
		Iterator<Map.Entry<UUID, Entry>> iterator = this.entries.entrySet().iterator();
		while (this.entries.size() > this.maxEntries && iterator.hasNext()) {
			iterator.next();
			iterator.remove();
		}
	}

	private static Throwable unwrap(Throwable error) {
		Throwable current = error;
		while (current instanceof CompletionException && current.getCause() != null) {
			current = current.getCause();
		}
		return current;
	}
}
