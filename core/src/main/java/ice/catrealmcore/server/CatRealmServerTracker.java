package ice.catrealmcore.server;

import ice.catrealmcore.CatRealmCoreClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Tracks whether the client is currently connected to CatRealm.
 */
public final class CatRealmServerTracker {
	public static final String BASE_DOMAIN = "catrealm.net";

	private record ConnectionState(boolean onCatRealm, String rawAddress) {
		static final ConnectionState DISCONNECTED = new ConnectionState(false, "");
	}

	private static final List<Consumer<Boolean>> LISTENERS = new CopyOnWriteArrayList<>();
	private static boolean initialized;
	private static volatile ConnectionState state = ConnectionState.DISCONNECTED;

	private CatRealmServerTracker() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> updateFromClient(client, handler));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
	}

	public static boolean isOnCatRealm() {
		return state.onCatRealm();
	}

	public static String getCurrentRawAddress() {
		return state.rawAddress();
	}

	public static void registerListener(@Nullable Consumer<Boolean> listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	public static boolean isCatRealmAddress(@Nullable String rawAddress) {
		String host = normalizeHost(rawAddress);
		return !host.isEmpty() && matchesDomain(host, BASE_DOMAIN);
	}

	private static void updateFromClient(Minecraft client, @Nullable ClientPacketListener handler) {
		ServerData serverData = client.getCurrentServer();
		if (serverData == null && handler != null) {
			serverData = handler.getServerData();
		}

		ConnectionState next;
		if (serverData != null && !serverData.ip.isBlank()) {
			next = new ConnectionState(isCatRealmAddress(serverData.ip), serverData.ip);
		} else {
			next = ConnectionState.DISCONNECTED;
		}

		state = next;
		if (next.onCatRealm()) {
			CatRealmCoreClient.LOGGER.info("[CRCore] Connected to CatRealm ({})", next.rawAddress());
		}
		notifyListeners(next.onCatRealm());
	}

	private static void reset() {
		state = ConnectionState.DISCONNECTED;
		notifyListeners(false);
	}

	private static void notifyListeners(boolean connected) {
		for (Consumer<Boolean> listener : LISTENERS) {
			try {
				listener.accept(connected);
			} catch (RuntimeException e) {
				CatRealmCoreClient.LOGGER.error("[CRCore] Server connection listener failed.", e);
			}
		}
	}

	private static String normalizeHost(@Nullable String rawAddress) {
		if (rawAddress == null || rawAddress.isBlank()) {
			return "";
		}
		String host = ServerAddress.parseString(rawAddress.trim()).getHost().toLowerCase(Locale.ROOT);
		while (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		return host;
	}

	private static boolean matchesDomain(String host, String baseDomain) {
		return host.equals(baseDomain) || host.endsWith("." + baseDomain);
	}
}
