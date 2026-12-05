package sinanmap.client.map;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import sinanmap.common.SinanConstants;

public final class ChunkOverlays {

	public static final int CHUNK_BLOCKS = SinanConstants.CHUNK_SIZE;

	public static final int MIN_GRID_CHUNK_PIXELS = 6;

	public static final int MAX_GRID_CHUNK_PIXELS = 32;

	public static final int MIN_SLIME_CHUNK_PIXELS = 3;

	public static final int SLIME_COLOR = 0x5533FF55;

	private static final long NO_SEED = Long.MIN_VALUE;

	private static final Map<Long, Boolean> CACHE = new HashMap<>();

	private static long cacheSeed = NO_SEED;

	private ChunkOverlays() {
	}

	public static boolean canMarkSlimeChunks() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || minecraft.level.dimension() != Level.OVERWORLD) {
			return false;
		}
		return seed() != NO_SEED;
	}

	public static boolean isSlimeChunk(int chunkX, int chunkZ) {
		long currentSeed = seed();
		if (currentSeed == NO_SEED) {
			return false;
		}
		if (currentSeed != cacheSeed) {
			cacheSeed = currentSeed;
			CACHE.clear();
		}
		long key = ((long) chunkX << 32) | chunkZ & 0xFFFFFFFFL;
		Boolean cached = CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		if (CACHE.size() >= 16384) {
			CACHE.clear();
		}
		Random random = new Random(currentSeed
				+ (long) (chunkX * chunkX * 0x4c1906)
				+ (long) (chunkX * 0x5ac0db)
				+ (long) (chunkZ * chunkZ) * 0x4307a7L
				+ (long) (chunkZ * 0x5f24f) ^ 0x3ad8025fL);
		boolean result = random.nextInt(10) == 0;
		CACHE.put(key, result);
		return result;
	}

	public static int chunkOrigin(int chunk) {
		return chunk * CHUNK_BLOCKS;
	}

	public static int chunkAt(double worldCoordinate) {
		return Math.floorDiv((int) Math.floor(worldCoordinate), CHUNK_BLOCKS);
	}

	public static int lineBlocks(double blocksPerGui) {
		return Math.max(1, (int) Math.round(blocksPerGui));
	}

	private static long seed() {
		MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
		return server == null ? NO_SEED : server.overworld().getSeed();
	}
}
