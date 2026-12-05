package sinanmap.common.coord;

public record WorldPos(String dimension, double x, double y, double z) {

	public WorldPos {
		if (dimension == null || dimension.isBlank()) {
			throw new IllegalArgumentException("维度 ID 不能为空");
		}
	}

	public static WorldPos of(String dimension, int x, int y, int z) {
		return new WorldPos(dimension, x, y, z);
	}

	public int blockX() {
		return (int) Math.floor(x);
	}

	public int blockY() {
		return (int) Math.floor(y);
	}

	public int blockZ() {
		return (int) Math.floor(z);
	}

	public int chunkX() {
		return CoordinateSpaces.blockToChunk(blockX());
	}

	public int chunkZ() {
		return CoordinateSpaces.blockToChunk(blockZ());
	}

	public String describe() {
		return "X=%d Y=%d Z=%d".formatted(blockX(), blockY(), blockZ());
	}
}
