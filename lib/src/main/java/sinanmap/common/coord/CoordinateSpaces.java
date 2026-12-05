package sinanmap.common.coord;

import sinanmap.common.SinanConstants;

public final class CoordinateSpaces {

	private static final int CHUNK_SHIFT = Integer.numberOfTrailingZeros(SinanConstants.CHUNK_SIZE);
	private static final int CHUNK_MASK = SinanConstants.CHUNK_SIZE - 1;

	private CoordinateSpaces() {
	}

	public static int blockToChunk(int block) {
		return block >> CHUNK_SHIFT;
	}

	public static int chunkToBlock(int chunk) {
		return Math.multiplyExact(chunk, SinanConstants.CHUNK_SIZE);
	}

	public static int chunkToRegion(int chunk) {
		return Math.floorDiv(chunk, SinanConstants.REGION_CHUNKS);
	}

	public static int regionToChunk(int region) {
		return Math.multiplyExact(region, SinanConstants.REGION_CHUNKS);
	}

	public static int blockToRegion(int block) {
		return Math.floorDiv(block, SinanConstants.REGION_BLOCKS);
	}

	public static int regionToBlock(int region) {
		return Math.multiplyExact(region, SinanConstants.REGION_BLOCKS);
	}

	public static int blockOffsetInChunk(int block) {
		return block & CHUNK_MASK;
	}

	public static int regionSpanBlocks() {
		return SinanConstants.REGION_BLOCKS;
	}

	public static String regionKey(int regionX, int regionZ) {
		return "r." + regionX + "." + regionZ;
	}
}
