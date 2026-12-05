package sinanmap.client.map.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.map.TextureAverage;

final class BlockTextureColors {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int FALLBACK = TextureAverage.FALLBACK;

	private static final Identifier WATER_SPRITE = Identifier.withDefaultNamespace("block/water_still");
	private static final Identifier LAVA_SPRITE = Identifier.withDefaultNamespace("block/lava_still");
	private static final Identifier FIRE_SPRITE = Identifier.withDefaultNamespace("block/fire_0");
	private static final Identifier SOUL_FIRE_SPRITE = Identifier.withDefaultNamespace("block/soul_fire_0");

	private final Map<Identifier, Integer> bySprite = new ConcurrentHashMap<>();

	private final Map<Identifier, Integer> byEmissiveSprite = new ConcurrentHashMap<>();

	private final Map<BlockState, Integer> byState = new ConcurrentHashMap<>();

	private final Map<BlockState, Integer> byCoveredState = new ConcurrentHashMap<>();

	int colorOf(Minecraft minecraft, BlockState state) {
		Integer cached = byState.get(state);
		if (cached != null) {
			return cached;
		}
		int color = resolve(minecraft, state, state.getLightEmission() > 0);
		byState.put(state, color);
		return color;
	}

	int coveredColorOf(Minecraft minecraft, BlockState state) {
		if (state.getLightEmission() <= 0) {
			return colorOf(minecraft, state);
		}
		Integer cached = byCoveredState.get(state);
		if (cached != null) {
			return cached;
		}
		int color = resolve(minecraft, state, false);
		byCoveredState.put(state, color);
		return color;
	}

	private int resolve(Minecraft minecraft, BlockState state, boolean emissive) {
		Identifier sprite = namedSprite(state);
		if (sprite == null) {
			sprite = topSprite(minecraft, state);
		}
		return sprite == null ? FALLBACK
				: averageColor(minecraft.getResourceManager(), sprite, emissive);
	}

	private static Identifier namedSprite(BlockState state) {
		if (state.is(Blocks.WATER)) {
			return WATER_SPRITE;
		}
		if (state.is(Blocks.LAVA)) {
			return LAVA_SPRITE;
		}
		if (state.is(Blocks.FIRE)) {
			return FIRE_SPRITE;
		}
		if (state.is(Blocks.SOUL_FIRE)) {
			return SOUL_FIRE_SPRITE;
		}
		return null;
	}

	private static Identifier topSprite(Minecraft minecraft, BlockState state) {
		BlockStateModel model;
		try {
			model = minecraft.getModelManager().getBlockStateModelSet().get(state);
		} catch (RuntimeException e) {
			return null;
		}
		if (model == null) {
			return null;
		}
		List<BlockStateModelPart> parts = new ArrayList<>(2);
		model.collectParts(RandomSource.create(0L), parts);
		for (BlockStateModelPart part : parts) {
			for (BakedQuad quad : part.getQuads(Direction.UP)) {
				TextureAtlasSprite sprite = quad.materialInfo().sprite();
				if (sprite != null) {
					return sprite.contents().name();
				}
			}
		}
		for (BlockStateModelPart part : parts) {
			if (part.particleMaterial() != null && part.particleMaterial().sprite() != null) {
				return part.particleMaterial().sprite().contents().name();
			}
		}
		return null;
	}

	int lavaColor(Minecraft minecraft) {
		int average = averageColor(minecraft.getResourceManager(), LAVA_SPRITE, true);
		if (average == FALLBACK) {
			return colorOf(minecraft, Blocks.LAVA.defaultBlockState());
		}
		int red = (average >> 16) & 0xFF;
		int green = (average >> 8) & 0xFF;
		int blue = average & 0xFF;
		int value = Math.max(red, Math.max(green, blue));
		if (value <= 0) {
			return average;
		}
		double factor = 255.0 / value;
		return Math.clamp((int) Math.round(red * factor), 0, 255) << 16
				| Math.clamp((int) Math.round(green * factor), 0, 255) << 8
				| Math.clamp((int) Math.round(blue * factor), 0, 255);
	}

	private int averageColor(ResourceManager resources, Identifier spriteId, boolean emissive) {
		Map<Identifier, Integer> cache = emissive ? byEmissiveSprite : bySprite;
		Integer cached = cache.get(spriteId);
		if (cached != null) {
			return cached;
		}
		int color = readAverage(resources, spriteId, emissive);
		cache.put(spriteId, color);
		return color;
	}

	private int readAverage(ResourceManager resources, Identifier spriteId, boolean emissive) {
		Identifier file = spriteId.withPrefix("textures/").withSuffix(".png");
		Optional<Resource> resource = resources.getResource(file);
		if (resource.isEmpty()) {
			LOGGER.debug("找不到方块贴图 {}，该方块在地图上用兜底色", file);
			return FALLBACK;
		}
		try (InputStream stream = resource.get().open(); NativeImage image = NativeImage.read(stream)) {
			int[] pixels = toArray(image);
			return emissive ? TextureAverage.averageBrightest(pixels) : TextureAverage.average(pixels);
		} catch (IOException | RuntimeException e) {
			LOGGER.debug("读取方块贴图 {} 失败，该方块在地图上用兜底色", file, e);
			return FALLBACK;
		}
	}

	private static int[] toArray(NativeImage image) {
		int[] pixels = new int[image.getWidth() * image.getHeight()];
		int index = 0;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				pixels[index++] = image.getPixel(x, y);
			}
		}
		return pixels;
	}
}
