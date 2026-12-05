package sinanmap.client.map.data;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import org.jetbrains.annotations.Nullable;

final class WorldBiomeTints implements BlockAndTintGetter {

	private static final int NO_TINT = 0xFFFFFF;

	private final Minecraft minecraft;

	private final Map<ColorResolver, BlockTintCache> caches = new HashMap<>(4);

	private final BlockPos.MutableBlockPos samplePos = new BlockPos.MutableBlockPos();

	@Nullable
	private ClientLevel level;

	@Nullable
	private String dimension;

	WorldBiomeTints(Minecraft minecraft) {
		this.minecraft = minecraft;
	}

	void setDimension(@Nullable String dimension) {
		if (dimension == null ? this.dimension == null : dimension.equals(this.dimension)) {
			return;
		}
		this.dimension = dimension;
		this.caches.clear();
	}

	@Override
	public int getBlockTint(BlockPos pos, ColorResolver resolver) {
		ClientLevel level = this.minecraft.level;
		if (level == null) {
			return NO_TINT;
		}
		bind(level);
		if (this.dimension != null) {
			return this.caches.computeIfAbsent(resolver,
					r -> new BlockTintCache(sample -> computeTint(level, r, sample)))
					.getColor(pos);
		}
		int radius = this.minecraft.options.biomeBlendRadius().get();
		if (allSamplesLoaded(level, pos, radius)) {
			return level.getBlockTint(pos, resolver);
		}
		return this.caches.computeIfAbsent(resolver,
				r -> new BlockTintCache(sample -> computeTint(level, r, sample)))
				.getColor(pos);
	}

	void invalidate(ClientLevel level, int chunkX, int chunkZ) {
		if (this.level != level) {
			return;
		}
		for (BlockTintCache cache : this.caches.values()) {
			cache.invalidateForChunk(chunkX, chunkZ);
		}
	}

	private void bind(ClientLevel level) {
		if (this.level == level) {
			return;
		}
		this.level = level;
		this.caches.clear();
	}

	private int computeTint(ClientLevel level, ColorResolver resolver, BlockPos pos) {
		int radius = this.minecraft.options.biomeBlendRadius().get();
		if (radius == 0) {
			return resolver.getColor(biomeAt(level, pos).value(), pos.getX(), pos.getZ());
		}
		int count = (radius * 2 + 1) * (radius * 2 + 1);
		int red = 0;
		int green = 0;
		int blue = 0;
		for (int dz = -radius; dz <= radius; dz++) {
			for (int dx = -radius; dx <= radius; dx++) {
				this.samplePos.set(pos.getX() + dx, pos.getY(), pos.getZ() + dz);
				int color = resolver.getColor(biomeAt(level, this.samplePos).value(),
						this.samplePos.getX(), this.samplePos.getZ());
				red += ARGB.red(color);
				green += ARGB.green(color);
				blue += ARGB.blue(color);
			}
		}
		return ARGB.color(red / count, green / count, blue / count);
	}

	private Holder<Biome> biomeAt(ClientLevel level, BlockPos pos) {
		if (this.dimension != null) {
			Holder<Biome> saved = WorldSaveChunks.biomeAt(this.minecraft, level, this.dimension,
					pos.getX(), pos.getY(), pos.getZ());
			return saved != null ? saved : plains(level);
		}
		if (this.minecraft.level != level) {
			return level.getBiome(pos);
		}
		String playerDimension = level.dimension().identifier().toString();
		Holder<Biome> saved = WorldSaveChunks.biomeAt(this.minecraft, level, playerDimension,
				pos.getX(), pos.getY(), pos.getZ());
		return saved != null ? saved : level.getBiome(pos);
	}

	private static Holder<Biome> plains(ClientLevel level) {
		return level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
	}

	private static boolean allSamplesLoaded(ClientLevel level, BlockPos pos, int radius) {
		int margin = radius + QUART_MARGIN;
		int minChunkX = (pos.getX() - margin) >> 4;
		int maxChunkX = (pos.getX() + margin) >> 4;
		int minChunkZ = (pos.getZ() - margin) >> 4;
		int maxChunkZ = (pos.getZ() + margin) >> 4;
		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				if (level.getChunk(chunkX, chunkZ, ChunkStatus.BIOMES, false) == null) {
					return false;
				}
			}
		}
		return true;
	}

	private static final int QUART_MARGIN = 4;

	@Nullable
	private ClientLevel bound() {
		ClientLevel level = this.level;
		if (level == null) {
			level = this.minecraft.level;
			this.level = level;
		}
		return level;
	}


	@Override
	public CardinalLighting cardinalLighting() {
		ClientLevel level = bound();
		return level == null ? CardinalLighting.DEFAULT : level.cardinalLighting();
	}

	@Override
	public LevelLightEngine getLightEngine() {
		ClientLevel level = bound();
		return level == null ? LevelLightEngine.EMPTY : level.getLightEngine();
	}

	@Override
	@Nullable
	public BlockEntity getBlockEntity(BlockPos pos) {
		ClientLevel level = bound();
		return level == null ? null : level.getBlockEntity(pos);
	}

	@Override
	public BlockState getBlockState(BlockPos pos) {
		ClientLevel level = bound();
		return level == null ? Blocks.AIR.defaultBlockState() : level.getBlockState(pos);
	}

	@Override
	public FluidState getFluidState(BlockPos pos) {
		ClientLevel level = bound();
		return level == null ? Fluids.EMPTY.defaultFluidState() : level.getFluidState(pos);
	}

	@Override
	public int getHeight() {
		ClientLevel level = bound();
		return level == null ? 0 : level.getHeight();
	}

	@Override
	public int getMinY() {
		ClientLevel level = bound();
		return level == null ? 0 : level.getMinY();
	}
}
