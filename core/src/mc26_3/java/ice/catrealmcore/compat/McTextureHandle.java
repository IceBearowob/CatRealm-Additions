package ice.catrealmcore.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Version-agnostic GPU 2D texture wrapper for Minecraft 26.3.
 */
public final class McTextureHandle implements AutoCloseable {
	private final GpuTexture texture;
	private final GpuTextureView textureView;
	private final GpuSampler sampler;
	private boolean closed;

	private McTextureHandle(GpuTexture texture, GpuTextureView textureView, GpuSampler sampler) {
		this.texture = texture;
		this.textureView = textureView;
		this.sampler = sampler;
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
		GpuDevice device = RenderSystem.getDevice();
		GpuTexture texture = device.createTexture(
				() -> label,
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM,
				image.getWidth(),
				image.getHeight(),
				1,
				1
		);
		GpuTextureView view = null;
		try {
			view = device.createTextureView(texture);
			device.createCommandEncoder().writeToTexture(texture, image);
			return new McTextureHandle(texture, view, sampler);
		} catch (Throwable t) {
			if (view != null) {
				try {
					view.close();
				} catch (Throwable suppressed) {
					t.addSuppressed(suppressed);
				}
			}
			try {
				texture.close();
			} catch (Throwable suppressed) {
				t.addSuppressed(suppressed);
			}
			throw t;
		}
	}

	public void update(NativeImage image) {
		if (this.closed) {
			return;
		}
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(this.texture, image);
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
		guiGraphics.blit(this.textureView, this.sampler, x0, y0, x1, y1, u0, u1, v0, v1);
	}

	public GpuTextureView textureView() {
		return this.textureView;
	}

	@Override
	public void close() {
		if (this.closed) {
			return;
		}
		this.closed = true;
		try {
			this.textureView.close();
		} finally {
			this.texture.close();
		}
	}
}
