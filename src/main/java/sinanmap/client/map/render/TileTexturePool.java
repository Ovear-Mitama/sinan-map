package sinanmap.client.map.render;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import sinanmap.common.SinanConstants;

final class TileTexturePool {

	private final List<TileVariants> pendingClose = new ArrayList<>();

	private int serial;

	TileVariants obtain(int size) {
		int id = serial++;
		SmoothedDynamicTexture day = new SmoothedDynamicTexture(
				"sinanmap_world_tile_" + id + "_day", size, size, true, true);
		SmoothedDynamicTexture night = new SmoothedDynamicTexture(
				"sinanmap_world_tile_" + id + "_night", size, size, true, true);
		GpuSampler sharp = RenderSystem.getSamplerCache().getSampler(
				AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
				FilterMode.LINEAR, FilterMode.NEAREST, false);
		ResampledTexture daySharp = new ResampledTexture("sinanmap_world_tile_" + id + "_day_sharp", day, sharp);
		ResampledTexture nightSharp = new ResampledTexture("sinanmap_world_tile_" + id + "_night_sharp", night, sharp);
		return new TileVariants(day, register(day, "day_" + id), night, register(night, "night_" + id),
				daySharp, register(daySharp, "day_sharp_" + id),
				nightSharp, register(nightSharp, "night_sharp_" + id));
	}

	void deferClose(TileVariants textures) {
		pendingClose.add(textures);
	}

	void flushPendingClose() {
		if (pendingClose.isEmpty()) {
			return;
		}
		for (TileVariants textures : pendingClose) {
			textures.close();
		}
		pendingClose.clear();
	}

	void close() {
		flushPendingClose();
	}

	private static Identifier register(DynamicTexture texture, String suffix) {
		Identifier id = Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "dynamic/world_tile_" + suffix);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		return id;
	}
}
