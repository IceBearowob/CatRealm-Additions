package ice.catrealmcore.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureResources;

/**
 * Version-agnostic GPU 2D texture wrapper for Minecraft 26.4+.
 */
public final class McTextureHandle implements AutoCloseable {
	private final TextureResources resources;
	private boolean closed;

	private McTextureHandle(TextureResources resources) {
		this.resources = resources;
	}

	public static McTextureHandle fromNativeImage(String label, NativeImage image, boolean nearest) {
		FilterMode filter = nearest ? FilterMode.NEAREST : FilterMode.LINEAR;
		GpuSampler sampler = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				filter,
				filter,
				false
		);
		return new McTextureHandle(TextureResources.from2dImage(() -> label, image, sampler));
	}

	public void update(NativeImage image) {
		if (this.closed) {
			return;
		}
		image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.resources.texture());
	}

	public void blit(
			GuiGraphicsExtractor guiGraphics,
			int x0,
			int y0,
			int x1,
			int y1,
			float u0,
			float u1,
			float v0,
			float v1
	) {
		guiGraphics.blit(this.resources.textureView(), this.resources.sampler(), x0, y0, x1, y1, u0, u1, v0, v1);
	}

	public GpuTextureView textureView() {
		return this.resources.textureView();
	}

	@Override
	public void close() {
		if (this.closed) {
			return;
		}
		this.closed = true;
		this.resources.close();
	}
}
