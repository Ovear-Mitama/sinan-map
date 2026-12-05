package sinanmap.client.map.render;

import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;

import net.minecraft.client.renderer.texture.DynamicTexture;

final class ResampledTexture extends DynamicTexture {

	private final DynamicTexture source;
	private final GpuSampler sampler;

	ResampledTexture(String name, DynamicTexture source, GpuSampler sampler) {
		super(name, 1, 1, false);
		this.source = source;
		this.sampler = sampler;
	}

	@Override
	public GpuTextureView getTextureView() {
		return source.getTextureView();
	}

	@Override
	public GpuSampler getSampler() {
		return sampler;
	}
}
