package sinanmap.client.map.render;

final class TileSweepOrder {

	private TileSweepOrder() {
	}

	static int[] pageColumns(int chunksPerSide) {
		int count = chunksPerSide * chunksPerSide;
		int[] order = new int[count];
		int at = 0;
		for (int x = 0; x < chunksPerSide; x++) {
			for (int z = 0; z < chunksPerSide; z++) {
				order[at++] = z * chunksPerSide + x;
			}
		}
		return order;
	}

	static int[] coarseColumns(int size, int pixelsPerChunk, int chunksPerSide) {
		int[] order = new int[size * size];
		int step = 0;
		for (int chunkX = 0; chunkX < chunksPerSide; chunkX++) {
			for (int chunkZ = 0; chunkZ < chunksPerSide; chunkZ++) {
				for (int pz = 0; pz < pixelsPerChunk; pz++) {
					int pixelZ = chunkZ * pixelsPerChunk + pz;
					for (int px = 0; px < pixelsPerChunk; px++) {
						int pixelX = chunkX * pixelsPerChunk + px;
						order[step++] = pixelZ * size + pixelX;
					}
				}
			}
		}
		return order;
	}
}
