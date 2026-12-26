package ice.catrealmadditions.server;

import ice.catrealmadditions.CatRealmAdditionsClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Tracks whether the client is currently connected to CatRealm and its environment.
 */
public final class CatRealmServerTracker {
	public static final String BASE_DOMAIN = "catrealm.net";
	private static final String TEST_DOMAIN = "test." + BASE_DOMAIN;

	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern TEST_PATCH_PATTERN = Pattern.compile("補丁[\\s\\u3000]*試驗");

	private static final List<Consumer<CatRealmServerState>> LISTENERS = new CopyOnWriteArrayList<>();
	private static volatile CatRealmServerState currentState = CatRealmServerState.NONE;
	private static volatile String currentRawAddress = "";

	private CatRealmServerTracker() {
	}

	public static void init() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> updateFromClient(client, handler));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
	}

	public static CatRealmServerState getCurrentState() {
		return currentState;
	}

	public static boolean isOnCatRealm() {
		return currentState.onCatRealm();
	}

	public static boolean isTestServer() {
		return currentState.testServer();
	}

	public static String getCurrentRawAddress() {
		return currentRawAddress;
	}

	public static void registerListener(@Nullable Consumer<CatRealmServerState> listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	public static void onTabListUpdated(@Nullable Component header, @Nullable Component footer) {
		CatRealmServerState state = currentState;
		if (!state.onCatRealm()) {
			return;
		}

		Boolean detectedTest = detectTestServerFromTab(header, footer);
		if (detectedTest == null || detectedTest == state.testServer()) {
			return;
		}

		CatRealmServerState nextState = new CatRealmServerState(true, detectedTest);
		currentState = nextState;
		CatRealmAdditionsClient.LOGGER.info(
				"[CRAdd] Updated CatRealm environment from Tab list: {} ({})",
				nextState.environmentDisplayName(),
				currentRawAddress
		);
		notifyListeners(nextState);
	}

	public static @Nullable Boolean detectTestServerFromTab(@Nullable Component header, @Nullable Component footer) {
		StringBuilder sb = new StringBuilder();
		if (header != null) {
			sb.append(header.getString());
		}
		if (footer != null) {
			if (!sb.isEmpty()) {
				sb.append('\n');
			}
			sb.append(footer.getString());
		}
		return detectTestServerFromTabText(sb.toString());
	}

	public static @Nullable Boolean detectTestServerFromTabText(@Nullable String rawText) {
		if (rawText == null || rawText.isBlank()) {
			return null;
		}
		String stripped = LEGACY_FORMATTING_PATTERN.matcher(rawText).replaceAll("");
		if (!stripped.contains("補丁")) {
			return null;
		}
		return TEST_PATCH_PATTERN.matcher(stripped).find();
	}

	public static boolean isCatRealmAddress(@Nullable String rawAddress) {
		String host = normalizeHost(rawAddress);
		return !host.isEmpty() && matchesDomain(host, BASE_DOMAIN);
	}

	public static boolean isTestAddress(@Nullable String rawAddress) {
		String host = normalizeHost(rawAddress);
		return !host.isEmpty() && matchesDomain(host, TEST_DOMAIN);
	}

	private static void updateFromClient(Minecraft client, @Nullable ClientPacketListener handler) {
		ServerData serverData = client.getCurrentServer();
		if (serverData == null && handler != null) {
			serverData = handler.getServerData();
		}

		CatRealmServerState nextState;
		if (serverData != null && !serverData.ip.isBlank()) {
			currentRawAddress = serverData.ip;
			boolean onCatRealm = isCatRealmAddress(serverData.ip);
			boolean testServer = onCatRealm && isTestAddress(serverData.ip);
			nextState = onCatRealm ? new CatRealmServerState(true, testServer) : CatRealmServerState.NONE;
		} else {
			currentRawAddress = "";
			nextState = CatRealmServerState.NONE;
		}

		currentState = nextState;
		if (nextState.onCatRealm()) {
			CatRealmAdditionsClient.LOGGER.info(
					"[CRAdd] Connected to CatRealm: {} ({})",
					nextState.environmentDisplayName(),
					currentRawAddress
			);
		}
		notifyListeners(nextState);
	}

	private static void reset() {
		currentState = CatRealmServerState.NONE;
		currentRawAddress = "";
		notifyListeners(CatRealmServerState.NONE);
	}

	private static void notifyListeners(CatRealmServerState state) {
		for (Consumer<CatRealmServerState> listener : LISTENERS) {
			listener.accept(state);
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
