package ice.catrealmadditions.sound;

import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Classifies CatRealm plugin sounds into dedicated music/SFX volume channels
 * without mutating Minecraft's SoundSource enum or options.txt.
 */
public final class CatRealmSoundRouter {
	public static final String MUSIC_OPTION_KEY = "soundCategory.catrealm-additions.music";
	public static final String SFX_OPTION_KEY = "soundCategory.catrealm-additions.sfx";

	private static boolean initialized;
	private static volatile @Nullable SoundInstance manualMusicInstance;
	private static volatile @Nullable SoundInstance lastServerMusicInstance;
	private static volatile @Nullable SoundManager cachedMusicManager;
	private static volatile @Nullable List<Identifier> cachedAvailableMusic;

	public enum Category {
		NONE,
		MUSIC,
		SFX
	}

	private CatRealmSoundRouter() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		CatRealmServerTracker.registerListener(connected -> {
			if (!connected) {
				lastServerMusicInstance = null;
			}
		});
	}

	public static boolean isEnabled() {
		return isEnabled(CatRealmConfig.get().sound);
	}

	static boolean isEnabled(CatRealmConfig.@Nullable SoundConfig sound) {
		return sound == null || sound.enabled;
	}

	public static Category classify(@Nullable SoundInstance soundInstance) {
		if (soundInstance == null || !isEnabled()) {
			return Category.NONE;
		}
		if (soundInstance == manualMusicInstance) {
			return Category.MUSIC;
		}
		if (!CatRealmServerTracker.isOnCatRealm()) {
			return Category.NONE;
		}
		Identifier eventId = soundInstance.getIdentifier();
		Sound sound = soundInstance.getSound();
		Identifier soundId = sound != null ? sound.getLocation() : null;
		boolean stream = sound != null && sound.shouldStream();
		return classify(
				eventId != null ? eventId.getPath() : null,
				soundId != null ? soundId.getPath() : null,
				soundInstance.getSource(),
				stream
		);
	}

	static Category classify(
			@Nullable String eventPath,
			@Nullable String soundPath,
			@Nullable SoundSource source,
			boolean stream
	) {
		return classify(eventPath, soundPath, source, stream, true);
	}

	static Category classify(
			@Nullable String eventPath,
			@Nullable String soundPath,
			@Nullable SoundSource source,
			boolean stream,
			boolean enabled
	) {
		if (!enabled) {
			return Category.NONE;
		}
		if (!isPluginPath(eventPath) && !isPluginPath(soundPath)) {
			return Category.NONE;
		}
		// shortcut: treats all streamed plugins.* tracks as music; narrow if long ambient SFX use stream=true
		if (source == SoundSource.MUSIC
				|| source == SoundSource.RECORDS
				|| stream
				|| hasMusicSegment(eventPath)
				|| hasMusicSegment(soundPath)) {
			return Category.MUSIC;
		}
		return Category.SFX;
	}

	public static float calculateVolume(float soundVolume, float masterVolume, Category category) {
		if (category == Category.NONE) {
			return Math.clamp(soundVolume, 0.0F, 1.0F);
		}
		return calculateVolume(soundVolume, masterVolume, getCategoryVolume(category));
	}

	static float calculateVolume(float soundVolume, float masterVolume, float categoryVolume) {
		float base = Math.clamp(soundVolume, 0.0F, 1.0F);
		float scale = Math.clamp(Math.clamp(masterVolume, 0.0F, 1.0F) * Math.clamp(categoryVolume, 0.0F, 1.0F), 0.0F, 1.0F);
		return base * scale;
	}

	public static float getCategoryVolume(Category category) {
		CatRealmConfig.SoundConfig sound = CatRealmConfig.get().sound;
		if (sound == null) {
			return 1.0F;
		}
		return switch (category) {
			case MUSIC -> (float) clampVolume(sound.musicVolume);
			case SFX -> (float) clampVolume(sound.sfxVolume);
			case NONE -> 1.0F;
		};
	}

	public static double clampVolume(double value) {
		if (!Double.isFinite(value)) {
			return 1.0;
		}
		return Math.clamp(value, 0.0, 1.0);
	}

	public static void refreshVolumes() {
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.getSoundManager() != null) {
			client.getSoundManager().refreshCategoryVolume(SoundSource.MASTER);
		}
	}

	public static List<Identifier> listAvailableMusic(@Nullable SoundManager soundManager) {
		if (soundManager == null) {
			return List.of();
		}
		List<Identifier> cached = cachedAvailableMusic;
		if (cached != null && cachedMusicManager == soundManager) {
			return cached;
		}
		List<Identifier> result = new ArrayList<>();
		for (Identifier id : soundManager.getAvailableSounds()) {
			String eventPath = id.getPath();
			if (!isPluginPath(eventPath)) {
				continue;
			}
			if (hasMusicSegment(eventPath)) {
				result.add(id);
				continue;
			}
			WeighedSoundEvents events = soundManager.getSoundEvent(id);
			if (events != null) {
				Sound sample = events.getSound(SoundInstance.createUnseededRandom());
				if (sample != null && (sample.shouldStream() || hasMusicSegment(sample.getLocation().getPath()))) {
					result.add(id);
				}
			}
		}
		result.sort(Comparator.comparing(Identifier::getPath));
		List<Identifier> immutable = List.copyOf(result);
		cachedMusicManager = soundManager;
		cachedAvailableMusic = immutable;
		return immutable;
	}

	public static void invalidateMusicCache() {
		cachedAvailableMusic = null;
		cachedMusicManager = null;
	}

	public static void onMusicStarted(@Nullable SoundInstance soundInstance) {
		if (soundInstance != null && soundInstance != manualMusicInstance) {
			SoundInstance prevManual = manualMusicInstance;
			manualMusicInstance = null;
			if (prevManual != null) {
				Minecraft client = Minecraft.getInstance();
				if (client != null) {
					if (client.isSameThread()) {
						SoundManager sm = client.getSoundManager();
						if (sm != null) {
							sm.stop(prevManual);
						}
					} else {
						client.execute(() -> {
							SoundManager sm = client.getSoundManager();
							if (sm != null) {
								sm.stop(prevManual);
							}
						});
					}
				}
			}
			lastServerMusicInstance = soundInstance;
		}
	}

	public static void clearActiveMusicRefs() {
		manualMusicInstance = null;
		lastServerMusicInstance = null;
	}

	public static @Nullable Identifier getActiveManualMusicId(@Nullable SoundManager soundManager) {
		SoundInstance current = manualMusicInstance;
		if (current == null || soundManager == null) {
			return null;
		}
		if (!soundManager.isActive(current)) {
			if (manualMusicInstance == current) {
				manualMusicInstance = null;
			}
			return null;
		}
		return current.getIdentifier();
	}

	public static List<Identifier> findMatchingTracks(@Nullable String query, List<Identifier> available) {
		if (query == null || query.isBlank() || available.isEmpty()) {
			return List.of();
		}
		String normalized = query.trim().toLowerCase(Locale.ROOT);
		for (Identifier id : available) {
			if (id.toString().toLowerCase(Locale.ROOT).equals(normalized)
					|| id.getPath().toLowerCase(Locale.ROOT).equals(normalized)) {
				return List.of(id);
			}
		}
		List<Identifier> matches = new ArrayList<>();
		for (Identifier id : available) {
			if (id.getPath().toLowerCase(Locale.ROOT).contains(normalized)
					|| id.toString().toLowerCase(Locale.ROOT).contains(normalized)) {
				matches.add(id);
			}
		}
		return matches;
	}

	public static boolean isPluginIdentifier(@Nullable Identifier id) {
		return id != null && isPluginPath(id.getPath());
	}

	public static void playManualMusic(SoundManager soundManager, Identifier id) {
		stopManualMusic(soundManager);
		soundManager.stop(null, SoundSource.MUSIC);
		SoundInstance serverMusic = lastServerMusicInstance;
		lastServerMusicInstance = null;
		if (serverMusic != null) {
			soundManager.stop(serverMusic);
		}
		SimpleSoundInstance instance = SimpleSoundInstance.forMusic(SoundEvent.createVariableRangeEvent(id));
		manualMusicInstance = instance;
		soundManager.play(instance);
	}

	public static boolean stopManualMusic(@Nullable SoundManager soundManager) {
		SoundInstance current = manualMusicInstance;
		manualMusicInstance = null;
		if (current == null || soundManager == null) {
			return false;
		}
		boolean wasActive = soundManager.isActive(current);
		soundManager.stop(current);
		return wasActive;
	}

	public static OptionInstance<Double> createMusicOption(Runnable onChanged) {
		return createVolumeOption(
				MUSIC_OPTION_KEY,
				CatRealmConfig.get().sound.musicVolume,
				value -> {
					CatRealmConfig.get().sound.musicVolume = clampVolume(value);
					refreshVolumes();
					onChanged.run();
				}
		);
	}

	public static OptionInstance<Double> createSfxOption(Runnable onChanged) {
		return createVolumeOption(
				SFX_OPTION_KEY,
				CatRealmConfig.get().sound.sfxVolume,
				value -> {
					CatRealmConfig.get().sound.sfxVolume = clampVolume(value);
					refreshVolumes();
					onChanged.run();
				}
		);
	}

	private static OptionInstance<Double> createVolumeOption(String captionKey, double initialValue, DoubleConsumer onUpdate) {
		return new OptionInstance<>(
				captionKey,
				OptionInstance.noTooltip(),
				(caption, value) -> value == 0.0
						? Options.genericValueLabel(caption, CommonComponents.OPTION_OFF)
						: Component.translatable("options.percent_value", caption, (int) Math.round(value * 100.0)),
				OptionInstance.UnitDouble.INSTANCE,
				clampVolume(initialValue),
				onUpdate::accept
		);
	}

	private static boolean isPluginPath(@Nullable String path) {
		return path != null
				&& path.length() >= 8
				&& (path.regionMatches(true, 0, "plugins.", 0, 8)
				|| path.regionMatches(true, 0, "plugins/", 0, 8));
	}

	private static boolean hasMusicSegment(@Nullable String path) {
		if (path == null || path.isEmpty()) {
			return false;
		}
		int start = 0;
		int length = path.length();
		while (start < length) {
			int end = start;
			while (end < length) {
				char ch = path.charAt(end);
				if (ch == '.' || ch == '/') {
					break;
				}
				end++;
			}
			int segLen = end - start;
			if ((segLen == 5 && path.regionMatches(true, start, "music", 0, 5))
					|| (segLen == 3 && path.regionMatches(true, start, "bgm", 0, 3))) {
				return true;
			}
			start = end + 1;
		}
		return false;
	}
}
