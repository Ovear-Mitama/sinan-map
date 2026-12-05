package sinanmap.client.map.render;

import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;

import net.minecraft.client.renderer.texture.DynamicTexture;

final class SmoothedDynamicTexture extends DynamicTexture {

	private final String label;

	SmoothedDynamicTexture(String name, int width, int height, boolean clear) {
		this(name, width, height, clear, false);
	}

	SmoothedDynamicTexture(String name, int width, int height, boolean clear, boolean smooth) {
		super(name, width, height, clear);
		this.label = name;
		this.sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR,
				smooth ? FilterMode.LINEAR : FilterMode.NEAREST, false);
	}

	void releaseGpu() {
		if (texture != null) {
			texture.close();
			texture = null;
		}
		if (textureView != null) {
			textureView.close();
			textureView = null;
		}
	}

	void reacquireGpu() {
		if (texture != null) {
			return;
		}
		GpuDevice device = RenderSystem.getDevice();
		texture = device.createTexture(label,
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				TextureFormat.RGBA8, getPixels().getWidth(), getPixels().getHeight(), 1, 1);
		textureView = device.createTextureView(texture);
		upload();
	}
}
