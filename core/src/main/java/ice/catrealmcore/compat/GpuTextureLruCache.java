package ice.catrealmcore.compat;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Render-thread access-order LRU cache for {@link AutoCloseable} GPU texture handles.
 * Automatically closes evicted, replaced, removed, and cleared entries safely.
 */
public final class GpuTextureLruCache<K, V extends AutoCloseable> {
	private final LinkedHashMap<K, V> map;

	public GpuTextureLruCache(int maxEntries) {
		int limit = Math.max(1, maxEntries);
		this.map = new LinkedHashMap<>(Math.min(limit, 64), 0.75F, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
				if (size() > limit) {
					closeQuietly(eldest.getValue());
					return true;
				}
				return false;
			}
		};
	}

	public @Nullable V get(K key) {
		return this.map.get(key);
	}

	public boolean containsKey(K key) {
		return this.map.containsKey(key);
	}

	public boolean isEmpty() {
		return this.map.isEmpty();
	}

	public int size() {
		return this.map.size();
	}

	public void put(K key, V value) {
		V previous = this.map.put(key, value);
		if (previous != null && previous != value) {
			closeQuietly(previous);
		}
	}

	public boolean remove(K key) {
		V removed = this.map.remove(key);
		if (removed != null) {
			closeQuietly(removed);
			return true;
		}
		return false;
	}

	public void clear() {
		if (this.map.isEmpty()) {
			return;
		}
		for (V value : this.map.values()) {
			closeQuietly(value);
		}
		this.map.clear();
	}

	private static void closeQuietly(@Nullable AutoCloseable resource) {
		if (resource == null) {
			return;
		}
		try {
			resource.close();
		} catch (Exception ignored) {
		}
	}
}
