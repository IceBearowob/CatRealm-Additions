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

	private static final List<Consumer<Boolean>> LISTENERS = new CopyOnWriteArrayList<>();
	private static boolean initialized;
	private static volatile boolean onCatRealm;
	private static volatile String currentRawAddress = "";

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
		return onCatRealm;
	}

	public static String getCurrentRawAddress() {
		return currentRawAddress;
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

		boolean nextOnCatRealm;
		if (serverData != null && !serverData.ip.isBlank()) {
			currentRawAddress = serverData.ip;
			nextOnCatRealm = isCatRealmAddress(serverData.ip);
		} else {
			currentRawAddress = "";
			nextOnCatRealm = false;
		}

		onCatRealm = nextOnCatRealm;
		if (nextOnCatRealm) {
			CatRealmCoreClient.LOGGER.info("[CRCore] Connected to CatRealm ({})", currentRawAddress);
		}
		notifyListeners(nextOnCatRealm);
	}

	private static void reset() {
		onCatRealm = false;
		currentRawAddress = "";
		notifyListeners(false);
	}

	private static void notifyListeners(boolean connected) {
		for (Consumer<Boolean> listener : LISTENERS) {
			listener.accept(connected);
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
