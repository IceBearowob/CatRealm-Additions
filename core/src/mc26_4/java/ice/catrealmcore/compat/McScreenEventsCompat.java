package ice.catrealmcore.compat;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.util.function.BiConsumer;

/**
 * Screen extract event compatibility for Minecraft 26.4+.
 */
public final class McScreenEventsCompat {
	private McScreenEventsCompat() {
	}

	public static void onBeforeExtract(Screen screen, BiConsumer<Screen, GuiGraphicsExtractor> listener) {
		ScreenEvents.beforeExtract(screen).register(listener::accept);
	}

	public static void onAfterExtract(Screen screen, BiConsumer<Screen, GuiGraphicsExtractor> listener) {
		ScreenEvents.afterExtract(screen).register(listener::accept);
	}
}
