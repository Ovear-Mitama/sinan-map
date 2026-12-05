package sinanmap.client.map.render;

import sinanmap.common.map.CenterOutSweep;

public final class TilePage {

	final TileVariants textures;

	int layer;

	int pixelHeight;

	final int pageX;
	final int pageZ;

	static final int CHUNK_COUNT = WorldTilePages.PAGE_CHUNKS * WorldTilePages.PAGE_CHUNKS;

	static final int SUB_SIDE = 4;

	final boolean[] filled = new boolean[CHUNK_COUNT];

	boolean pendingUpload;

	boolean backfilled;

	long lastUploadNanos;

	final boolean[] hasTerrain = new boolean[CHUNK_COUNT];

	final boolean[] painted = new boolean[CHUNK_COUNT];

	boolean everTerrain;

	int fillCursor;

	int paintCursor;

	int[] sweepOrder;

	int waitIndex = -1;

	long waitSinceNanos;

	int revealedAt;

	final boolean[] pending = new boolean[CHUNK_COUNT];

	int pendingCount;

	int pendingCursor;

	final boolean[] asked = new boolean[CHUNK_COUNT];

	int askedCount;

	void decided(int index) {
		filled[index] = true;
	}

	void undecided(int index) {
		filled[index] = false;
		if (asked[index]) {
			asked[index] = false;
			askedCount--;
		}
	}

	void markPendingIfRevealed(int index) {
		if (filled[index]) {
			markPending(index);
		}
	}

	int paintDistanceOf(int index) {
		if (sweepOrder == null) {
			return -1;
		}
		for (int i = paintCursor; i < CHUNK_COUNT; i++) {
			if (sweepOrder[i] == index) {
				return i - paintCursor;
			}
		}
		return -1;
	}

	int[] sweepOrder(int focusChunkX, int focusChunkZ) {
		if (sweepOrder == null) {
			int side = WorldTilePages.PAGE_CHUNKS;
			int localX = Math.clamp(focusChunkX - pageX * side, 0, side - 1);
			int localZ = Math.clamp(focusChunkZ - pageZ * side, 0, side - 1);
			CenterOutSweep sweep = new CenterOutSweep(side, side, localX, localZ);
			int[] order = new int[CHUNK_COUNT];
			int at = 0;
			while (sweep.hasNext() && at < order.length) {
				if (sweep.inRange()) {
					order[at++] = sweep.y() * side + sweep.x();
				}
				sweep.advance();
			}
			sweepOrder = order;
		}
		return sweepOrder;
	}

	boolean revealReady() {
		return paintCursor - revealedAt >= WorldTilePages.PAGE_CHUNKS * SUB_SIDE
				|| paintCursor == CHUNK_COUNT && revealedAt != CHUNK_COUNT;
	}

	void markRevealed() {
		revealedAt = paintCursor;
	}

	void markPending(int index) {
		if (!pending[index]) {
			pending[index] = true;
			pendingCount++;
		}
	}

	void clearPending(int index) {
		if (pending[index]) {
			pending[index] = false;
			pendingCount--;
		}
	}

	public int terrainCount() {
		int count = 0;
		for (boolean painted : hasTerrain) {
			if (painted) {
				count++;
			}
		}
		return count;
	}

	public int decidedCount() {
		int count = 0;
		for (boolean decided : filled) {
			if (decided) {
				count++;
			}
		}
		return count;
	}

	public int pendingCount() {
		return pendingCount;
	}

	int retryCursor;

	boolean loaded;

	long loadedAtNanos;

	boolean dirtyDay = true;
	boolean dirtyNight = true;

	long paintedAtNanos;

	long firstPaintNanos;

	boolean uploadReady(long now) {
		return paintCursor >= CHUNK_COUNT || firstPaintNanos != 0L
				&& now - firstPaintNanos >= 4_000_000_000L;
	}

	TilePage(TileVariants textures, int layer, int pixelHeight, int pageX, int pageZ) {
		this.textures = textures;
		this.layer = layer;
		this.pixelHeight = pixelHeight;
		this.pageX = pageX;
		this.pageZ = pageZ;
	}

	public TileVariants textures() {
		return textures;
	}

	boolean[] filled() {
		return filled;
	}

	boolean hasTerrain(int index) {
		return hasTerrain[index];
	}

	int layer() {
		return layer;
	}

	int pixelHeight() {
		return pixelHeight;
	}

	void setPixelHeight(int newPixelHeight) {
		this.pixelHeight = newPixelHeight;
	}

	void retarget(int newLayer) {
		this.layer = newLayer;
	}

	public boolean loaded() {
		return loaded;
	}

	public long loadedAtNanos() {
		return loadedAtNanos;
	}

	void reacquire() {
		textures.reacquireGpu();
		dirtyDay = false;
		dirtyNight = false;
		pendingUpload = false;
		backfilled = false;
		markRevealed();
	}

	void releaseGpu() {
		textures.releaseGpu();
	}
}
