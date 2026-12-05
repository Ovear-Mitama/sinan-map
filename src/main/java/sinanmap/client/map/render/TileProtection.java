package sinanmap.client.map.render;

final class TileProtection {

	private int layer = Integer.MAX_VALUE;
	private int minX = Integer.MAX_VALUE;
	private int minZ = Integer.MAX_VALUE;
	private int maxX = Integer.MIN_VALUE;
	private int maxZ = Integer.MIN_VALUE;

	private int minimapLayer = Integer.MAX_VALUE;
	private int minimapMinX = Integer.MAX_VALUE;
	private int minimapMinZ = Integer.MAX_VALUE;
	private int minimapMaxX = Integer.MIN_VALUE;
	private int minimapMaxZ = Integer.MIN_VALUE;

	void set(int layer, int minX, int minZ, int maxX, int maxZ) {
		if (layer == this.layer && minX == this.minX && minZ == this.minZ
				&& maxX == this.maxX && maxZ == this.maxZ) {
			return;
		}
		this.layer = layer;
		this.minX = minX;
		this.minZ = minZ;
		this.maxX = maxX;
		this.maxZ = maxZ;
	}

	void setMinimap(int layer, int minX, int minZ, int maxX, int maxZ) {
		this.minimapLayer = layer;
		this.minimapMinX = minX;
		this.minimapMinZ = minZ;
		this.minimapMaxX = maxX;
		this.minimapMaxZ = maxZ;
	}

	boolean containsLeaf(int layer, int pageX, int pageZ) {
		if (layer == this.layer
				&& pageX >= minX && pageX <= maxX
				&& pageZ >= minZ && pageZ <= maxZ) {
			return true;
		}
		return layer == minimapLayer
				&& pageX >= minimapMinX && pageX <= minimapMaxX
				&& pageZ >= minimapMinZ && pageZ <= minimapMaxZ;
	}

	boolean overlapsCoarse(int layer, int coarsePageX, int coarsePageZ) {
		int lowX = coarsePageX * WorldTilePages.COARSE_PACK;
		int lowZ = coarsePageZ * WorldTilePages.COARSE_PACK;
		int highX = lowX + WorldTilePages.COARSE_PACK - 1;
		int highZ = lowZ + WorldTilePages.COARSE_PACK - 1;
		if (layer == this.layer
				&& lowX <= maxX && highX >= minX
				&& lowZ <= maxZ && highZ >= minZ) {
			return true;
		}
		return layer == minimapLayer
				&& lowX <= minimapMaxX && highX >= minimapMinX
				&& lowZ <= minimapMaxZ && highZ >= minimapMinZ;
	}
}
