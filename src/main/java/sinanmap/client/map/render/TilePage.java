package sinanmap.client.map.render;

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

	int waitIndex = -1;

	long waitSinceNanos;

	int revealedAt;

	final boolean[] pending = new boolean[CHUNK_COUNT];

	int pendingCount;

	int pendingCursor;

	void decided(int index) {
		filled[index] = true;
	}

	void undecided(int index) {
		filled[index] = false;
	}

	static int positionOf(int index) {
		return index % WorldTilePages.PAGE_CHUNKS * WorldTilePages.PAGE_CHUNKS
				+ index / WorldTilePages.PAGE_CHUNKS;
	}

	void markPendingIfRevealed(int index) {
		if (positionOf(index) < paintCursor) {
			markPending(index);
		}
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
