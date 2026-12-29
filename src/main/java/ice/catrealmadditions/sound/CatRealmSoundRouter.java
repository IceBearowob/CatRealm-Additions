package ice.catrealmadditions.sound;

import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.server.CatRealmServerTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Classifies CatRealm plugin sounds into dedicated music/SFX volume channels
 * without mutating Minecraft's SoundSource enum or options.txt.
 */
public final class CatRealmSoundRouter {
	public static final String MUSIC_OPTION_KEY = "soundCategory.catrealm-additions.music";
	public static final String SFX_OPTION_KEY = "soundCategory.catrealm-additions.sfx";

	public enum Category {
		NONE,
		MUSIC,
		SFX
	}

	private CatRealmSoundRouter() {
	}

	public static Category classify(@Nullable SoundInstance soundInstance) {
		if (soundInstance == null || !CatRealmServerTracker.isOnCatRealm()) {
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
		String normalizedEvent = normalizePath(eventPath);
		String normalizedSound = normalizePath(soundPath);
		if (!isPluginPath(normalizedEvent) && !isPluginPath(normalizedSound)) {
			return Category.NONE;
		}
		// shortcut: treats all streamed plugins.* tracks as music; narrow if long ambient SFX use stream=true
		if (source == SoundSource.MUSIC
				|| source == SoundSource.RECORDS
				|| stream
				|| hasMusicSegment(normalizedEvent)
				|| hasMusicSegment(normalizedSound)) {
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

	private static @Nullable String normalizePath(@Nullable String path) {
		if (path == null || path.isEmpty()) {
			return null;
		}
		return path.toLowerCase(Locale.ROOT);
	}

	private static boolean isPluginPath(@Nullable String path) {
		return path != null && (path.startsWith("plugins.") || path.startsWith("plugins/"));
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
			if ((segLen == 5 && path.regionMatches(start, "music", 0, 5))
					|| (segLen == 3 && path.regionMatches(start, "bgm", 0, 3))) {
				return true;
			}
			start = end + 1;
		}
		return false;
	}
}
