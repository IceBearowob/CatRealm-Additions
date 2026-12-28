package ice.catrealmadditions.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Centralizes conflict detection against official CatRealm mods and MyCompass so mixins,
 * Jade plugins, Gateway syncing, chat links, commands, and the config screen stay consistent.
 */
public final class ModCompat {
	public static final String OFFICIAL_SPECIAL_SYNC_MOD_ID = "special_sync";
	public static final String OFFICIAL_EMOJI_SYNC_MOD_ID = "emoji_sync";
	public static final String MYCOMPASS_MOD_ID = "mycompass";
	public static final String JADE_MOD_ID = "jade";
	public static final String XAERO_MINIMAP_MOD_ID = "xaerominimap";

	private static volatile Predicate<String> modLoadedChecker = ModCompat::defaultIsModLoaded;

	private ModCompat() {
	}

	private static boolean defaultIsModLoaded(String modId) {
		try {
			return FabricLoader.getInstance().isModLoaded(modId);
		} catch (RuntimeException e) {
			return false;
		}
	}

	public static void setModLoadedCheckerForTest(Predicate<String> checker) {
		modLoadedChecker = checker;
	}

	public static void resetModLoadedCheckerForTest() {
		modLoadedChecker = ModCompat::defaultIsModLoaded;
	}

	public static boolean isModLoaded(String modId) {
		return modLoadedChecker.test(modId);
	}

	public static boolean isMyCompassLoaded() {
		return isModLoaded(MYCOMPASS_MOD_ID);
	}

	public static boolean isXaeroMinimapLoaded() {
		return isModLoaded(XAERO_MINIMAP_MOD_ID);
	}

	public static boolean isOfficialSpecialSyncLoaded() {
		return isModLoaded(OFFICIAL_SPECIAL_SYNC_MOD_ID);
	}

	public static boolean isOfficialEmojiSyncLoaded() {
		return isModLoaded(OFFICIAL_EMOJI_SYNC_MOD_ID);
	}

	/**
	 * Returns the conflicting mod ID causing built-in SpecialSync to be skipped, or {@code null}.
	 * Official {@code special_sync} takes precedence in reporting over {@code mycompass}.
	 */
	public static @Nullable String getSpecialSyncConflictModId() {
		if (isOfficialSpecialSyncLoaded()) {
			return OFFICIAL_SPECIAL_SYNC_MOD_ID;
		}
		if (isMyCompassLoaded()) {
			return MYCOMPASS_MOD_ID;
		}
		return null;
	}

	public static boolean shouldSkipSpecialSync() {
		return getSpecialSyncConflictModId() != null;
	}

	/**
	 * Returns the conflicting mod ID causing built-in EmojiSync to be skipped, or {@code null}.
	 * Official {@code emoji_sync} takes precedence in reporting over {@code mycompass}.
	 */
	public static @Nullable String getEmojiSyncConflictModId() {
		if (isOfficialEmojiSyncLoaded()) {
			return OFFICIAL_EMOJI_SYNC_MOD_ID;
		}
		if (isMyCompassLoaded()) {
			return MYCOMPASS_MOD_ID;
		}
		return null;
	}

	public static boolean shouldSkipEmojiSync() {
		return getEmojiSyncConflictModId() != null;
	}

	/**
	 * Both official {@code special_sync} (26.12.6+) and {@code mycompass} provide Jade custom
	 * mob and block display on CatRealm. Official {@code special_sync} takes precedence in reporting.
	 */
	public static @Nullable String getMobHudConflictModId() {
		if (isOfficialSpecialSyncLoaded()) {
			return OFFICIAL_SPECIAL_SYNC_MOD_ID;
		}
		if (isMyCompassLoaded()) {
			return MYCOMPASS_MOD_ID;
		}
		return null;
	}

	public static boolean shouldSkipMobHud() {
		return getMobHudConflictModId() != null;
	}

	/**
	 * MyCompass provides click-to-whisper on all chat and whisper lines ({@code ChatClicks}),
	 * overlapping with CatRealm Additions' whisper quick-reply button.
	 */
	public static @Nullable String getWhisperReplyConflictModId() {
		if (isMyCompassLoaded()) {
			return MYCOMPASS_MOD_ID;
		}
		return null;
	}

	public static boolean shouldSkipWhisperReply() {
		return getWhisperReplyConflictModId() != null;
	}

	/**
	 * MyCompass handles mail notification clicks; skip built-in {@code /mail} link rewriting when loaded.
	 */
	public static @Nullable String getMailLinksConflictModId() {
		if (isMyCompassLoaded()) {
			return MYCOMPASS_MOD_ID;
		}
		return null;
	}

	public static boolean shouldSkipMailLinks() {
		return getMailLinksConflictModId() != null;
	}
}
