package ice.catrealmcore.compat;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/**
 * Input constants compatibility for Minecraft 26.3+.
 */
public final class McInputCompat {
	private McInputCompat() {
	}

	public static InputConstants.Type keyboardType() {
		return InputConstants.Type.KEYBOARD;
	}

	public static boolean isKeyDown(Minecraft minecraft, int keyCode) {
		return InputConstants.isKeyDown(keyCode);
	}
}
