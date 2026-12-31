package ice.catrealmcore.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

/**
 * Screen and HUD accessors for Minecraft 26.1.2 (Minecraft#screen / setScreen / gui.getChat).
 */
public final class McScreenCompat {
	private McScreenCompat() {
	}

	public static @Nullable Screen getScreen(Minecraft minecraft) {
		return minecraft.screen;
	}

	public static void setScreen(Minecraft minecraft, @Nullable Screen screen) {
		minecraft.setScreen(screen);
	}

	public static @Nullable ChatComponent getChat(Minecraft minecraft) {
		return minecraft.gui != null ? minecraft.gui.getChat() : null;
	}
}
