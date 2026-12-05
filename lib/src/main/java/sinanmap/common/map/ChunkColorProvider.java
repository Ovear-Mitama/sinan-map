package sinanmap.common.map;

public interface ChunkColorProvider {

	int[] colorsForChunk(int chunkX, int chunkZ);

	default boolean shadeChunkPair(int chunkX, int chunkZ, int[] dayOut, int[] nightOut) {
		int[] colors = colorsForChunk(chunkX, chunkZ);
		if (colors == null) {
			return false;
		}
		int length = Math.min(colors.length, Math.min(dayOut.length, nightOut.length));
		System.arraycopy(colors, 0, dayOut, 0, length);
		System.arraycopy(colors, 0, nightOut, 0, length);
		return true;
	}

	default boolean isPending(int chunkX, int chunkZ) {
		return false;
	}
}
