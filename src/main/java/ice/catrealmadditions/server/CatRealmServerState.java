package ice.catrealmadditions.server;

/**
 * Snapshot of the currently tracked CatRealm server and environment (production vs. test).
 */
public record CatRealmServerState(boolean onCatRealm, boolean testServer) {
	public static final CatRealmServerState NONE = new CatRealmServerState(false, false);

	public String environmentDisplayName() {
		if (!onCatRealm) {
			return "無";
		}
		return testServer ? "測試服（試驗）" : "正式服";
	}
}
