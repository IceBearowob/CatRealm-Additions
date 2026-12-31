package ice.catrealmadditions.warp;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Tracks the active CatRealm environment (production vs. test server) on top of
 * {@link CatRealmServerTracker} using both server address heuristics and Tab list patch headers.
 */
public final class CatRealmEnvironmentTracker {
	public static final String PRODUCTION_PUBLICS_API_URL = "https://api.catrealm.net/publics";
	public static final String TEST_PUBLICS_API_URL = "https://test-api.catrealm.net/publics";

	private static final String TEST_BASE_DOMAIN = "test." + CatRealmServerTracker.BASE_DOMAIN;
	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern TEST_PATCH_PATTERN = Pattern.compile("補丁[\\s\\u3000]*試驗");

	public record State(boolean onCatRealm, boolean testServer) {
		public static final State DISCONNECTED = new State(false, false);

		public @Nullable String publicsApiUrl() {
			return onCatRealm ? CatRealmEnvironmentTracker.publicsApiUrl(testServer) : null;
		}

		public String environmentDisplayName() {
			if (!onCatRealm) {
				return "無";
			}
			return testServer ? "測試服（試驗）" : "正式服";
		}
	}

	private static final List<Consumer<State>> LISTENERS = new CopyOnWriteArrayList<>();
	private static boolean initialized;
	private static volatile State currentState = State.DISCONNECTED;

	private CatRealmEnvironmentTracker() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		CatRealmServerTracker.registerListener(CatRealmEnvironmentTracker::onConnectionChanged);
		if (CatRealmServerTracker.isOnCatRealm()) {
			onConnectionChanged(true);
		}
	}

	public static State getCurrentState() {
		return currentState;
	}

	public static boolean isOnCatRealm() {
		return currentState.onCatRealm() && CatRealmServerTracker.isOnCatRealm();
	}

	public static boolean isTestServer() {
		return currentState.testServer();
	}

	public static @Nullable String getPublicsApiUrl() {
		return currentState.publicsApiUrl();
	}

	public static String publicsApiUrl(boolean testServer) {
		return testServer ? TEST_PUBLICS_API_URL : PRODUCTION_PUBLICS_API_URL;
	}

	public static void registerListener(@Nullable Consumer<State> listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	/**
	 * Updates the test-server flag when the Tab list header or footer reports a CatRealm patch line.
	 */
	public static void onTabListUpdated(@Nullable Component header, @Nullable Component footer) {
		if (!CatRealmServerTracker.isOnCatRealm()) {
			return;
		}

		Boolean detectedTest = detectTestServerFromTab(header, footer);
		if (detectedTest == null) {
			return;
		}

		State previous = currentState;
		State next = new State(true, detectedTest);
		if (next.equals(previous)) {
			return;
		}

		currentState = next;
		CatRealmAdditionsClient.LOGGER.info(
				"[CRAdd] Updated CatRealm environment from Tab list: {} ({})",
				next.environmentDisplayName(),
				CatRealmServerTracker.getCurrentRawAddress()
		);
		notifyListeners(next);
	}

	/**
	 * Returns whether the given raw address targets CatRealm's dedicated test host
	 * (e.g. {@code test.catrealm.net} or {@code *.test.catrealm.net}).
	 */
	public static boolean isTestCatRealmAddress(@Nullable String rawAddress) {
		String host = normalizeHost(rawAddress);
		return !host.isEmpty() && matchesDomain(host, TEST_BASE_DOMAIN);
	}

	/**
	 * Inspects Tab list header/footer components for a CatRealm patch line.
	 * Returns {@code true} for test servers ("試驗"), {@code false} for production, or {@code null} if inconclusive.
	 */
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

	/**
	 * Inspects plain or legacy-formatted Tab list text for a CatRealm patch line.
	 * Returns {@code true} for test servers ("試驗"), {@code false} for production, or {@code null} if inconclusive.
	 */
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

	private static void onConnectionChanged(boolean connected) {
		State next;
		if (connected) {
			String rawAddress = CatRealmServerTracker.getCurrentRawAddress();
			boolean testServer = isTestCatRealmAddress(rawAddress);
			next = new State(true, testServer);
			CatRealmAdditionsClient.LOGGER.info(
					"[CRAdd] CatRealm environment: {} ({})",
					next.environmentDisplayName(),
					rawAddress
			);
		} else {
			next = State.DISCONNECTED;
		}
		currentState = next;
		notifyListeners(next);
	}

	private static void notifyListeners(State state) {
		for (Consumer<State> listener : LISTENERS) {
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
