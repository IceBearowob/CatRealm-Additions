package ice.catrealmcore.compat;

import com.mojang.blaze3d.platform.NativeImage;

/**
 * Shared render-thread helpers for creating {@link McTextureHandle} instances from decoded ARGB pixels.
 */
public final class McTextureUtils {
	private McTextureUtils() {
	}

	public static McTextureHandle fromArgbPixels(
			String label,
			int width,
			int height,
			int[] argbPixels,
			boolean nearest
	) {
		try (NativeImage nativeImage = new NativeImage(width, height, false)) {
			for (int y = 0; y < height; y++) {
				int rowOffset = y * width;
				for (int x = 0; x < width; x++) {
					nativeImage.setPixel(x, y, argbPixels[rowOffset + x]);
				}
			}
			return McTextureHandle.fromNativeImage(label, nativeImage, nearest);
		}
	}
}
