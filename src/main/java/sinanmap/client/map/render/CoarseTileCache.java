package sinanmap.client.map.render;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;

import sinanmap.common.SinanConstants;
import sinanmap.common.map.LayerSelector;
import sinanmap.client.map.data.ClientChunkColorProvider;

final class CoarseTileCache {

	interface Host {

		TilePage finerPage(int layer, int pageX, int pageZ);

		long coarseKey(int layer, int blocksPerPixel, int pageX, int pageZ);

		boolean finerExpected(int layer, int pageX, int pageZ);

		int keyedLayer(int layer);
	}

	private final ClientChunkColorProvider colors;
	private final TileTexturePool texturePool;
	private final TileProtection protection;
	private final Host host;

	private final int[] dayPixels;
	private final int[] nightPixels;

	private static final long COARSE_RETRY_NANOS = 1_500_000_000L;

	private static final long COARSE_RETRY_MAX_NANOS = 30_000_000_000L;

	private static final long MAX_DEFER_NANOS = 2_000_000_000L;

	private static final int DEFER_LOOKAHEAD = WorldTilePages.PAGE_CHUNKS * 2;

	private final Map<Long, CoarsePage> coarse = new LinkedHashMap<>(32, 0.75F, true);

	private final Map<Long, CoarsePage> coarseCold = new LinkedHashMap<>(64, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, CoarsePage> eldest) {
			if (size() <= WorldTilePages.MAX_COARSE_PAGES) {
				return false;
			}
			texturePool.deferClose(eldest.getValue().textures);
			return true;
		}
	};

	CoarseTileCache(ClientChunkColorProvider colors, TileTexturePool texturePool,
			TileProtection protection, Host host, int[] dayPixels, int[] nightPixels) {
		this.colors = colors;
		this.texturePool = texturePool;
		this.protection = protection;
		this.host = host;
		this.dayPixels = dayPixels;
		this.nightPixels = nightPixels;
	}

	private static final class CoarsePage {
		private final TileVariants textures;
		private final int layer;
		private int pixelHeight;
		private final int blocksPerPixel;
		private final int pageX;
		private final int pageZ;
		private final int size;
		private final int pixels;
		private final int pixelsPerChunk;
		private final boolean[] filled;
		private int remaining;
		private int fillCursor;
		private long retryAtNanos;

		private long retryNanos = COARSE_RETRY_NANOS;
		private int sweepPainted;

		private int sweepDeferred;

		private long deferredSinceNanos;
		private boolean stalled;
		private boolean everTerrain;

		private boolean dirtyDay;
		private boolean dirtyNight;

		private long lastUploadNanos;

		private boolean sweepDone;

		private CoarsePage(TileVariants textures, int layer, int pixelHeight, int blocksPerPixel,
				int pageX, int pageZ) {
			this.textures = textures;
			this.layer = layer;
			this.pixelHeight = pixelHeight;
			this.blocksPerPixel = blocksPerPixel;
			this.pageX = pageX;
			this.pageZ = pageZ;
			this.size = WorldTilePages.coarseSize(blocksPerPixel);
			this.pixels = size * size;
			this.pixelsPerChunk = tierPixelsPerChunk(blocksPerPixel);
			this.filled = new boolean[pixels];
			this.remaining = pixels;
		}
	}

	private static int tierPixelsPerChunk(int blocksPerPixel) {
		return SinanConstants.CHUNK_SIZE / blocksPerPixel;
	}

	private static final int[] COARSE_SWEEP_4 = buildCoarseSweep(WorldTilePages.COARSE_TIER_4);
	private static final int[] COARSE_SWEEP_8 = buildCoarseSweep(WorldTilePages.COARSE_TIER_8);

	private static int[] coarseSweepOrder(int blocksPerPixel) {
		return blocksPerPixel == WorldTilePages.COARSE_TIER_4 ? COARSE_SWEEP_4 : COARSE_SWEEP_8;
	}

	private static int[] buildCoarseSweep(int blocksPerPixel) {
		return TileSweepOrder.coarseColumns(
				WorldTilePages.coarseSize(blocksPerPixel),
				tierPixelsPerChunk(blocksPerPixel),
				WorldTilePages.PAGE_CHUNKS * WorldTilePages.COARSE_PACK);
	}

	TileVariants coarse(int layer, int blocksPerPixel, int pageX, int pageZ) {
		long key = host.coarseKey(layer, blocksPerPixel, pageX, pageZ);
		CoarsePage found = coarse.get(key);
		if (found != null) {
			refreshCoarseHeight(found, layer);
			return found.textures;
		}
		CoarsePage cached = coarseCold.remove(key);
		if (cached != null) {
			cached.textures.reacquireGpu();
			cached.dirtyDay = false;
			cached.dirtyNight = false;
			coarse.put(key, cached);
			evictCoarseOverflow();
			refreshCoarseHeight(cached, layer);
			return cached.textures;
		}
		evictCoarseOverflow();
		TileVariants created = texturePool.obtain(WorldTilePages.coarseSize(blocksPerPixel));
		created.day().upload();
		created.night().upload();
		coarse.put(key, new CoarsePage(created, host.keyedLayer(layer), layer, blocksPerPixel, pageX, pageZ));
		return created;
	}

	private void refreshCoarseHeight(CoarsePage page, int layer) {
		if (!LayerSelector.isCave(layer) || page.pixelHeight == layer) {
			return;
		}
		int previous = page.pixelHeight;
		page.pixelHeight = layer;
		if (LayerSelector.storageLayer(previous) == LayerSelector.storageLayer(layer)) {
			return;
		}
		Arrays.fill(page.filled, false);
		page.remaining = page.pixels;
		page.fillCursor = 0;
		page.sweepPainted = 0;
		page.sweepDeferred = 0;
		page.deferredSinceNanos = 0L;
		page.stalled = false;
		page.retryAtNanos = 0L;
	}

	TileVariants findCoarse(int layer, int blocksPerPixel, int pageX, int pageZ) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		if (page == null) {
			return null;
		}
		refreshCoarseHeight(page, layer);
		return page.textures;
	}

	private void evictCoarseOverflow() {
		while (coarse.size() >= WorldTilePages.MAX_COARSE_PAGES) {
			Iterator<Map.Entry<Long, CoarsePage>> iterator = coarse.entrySet().iterator();
			boolean removed = false;
			while (iterator.hasNext()) {
				Map.Entry<Long, CoarsePage> entry = iterator.next();
				CoarsePage candidate = entry.getValue();
				if (protection.overlapsCoarse(candidate.layer, candidate.pageX, candidate.pageZ)) {
					continue;
				}
				iterator.remove();
				rejectToCoarseCold(entry.getKey(), candidate);
				removed = true;
				break;
			}
			if (!removed) {
				break;
			}
		}
	}

	private void rejectToCoarseCold(long key, CoarsePage page) {
		page.textures.releaseGpu();
		page.dirtyDay = false;
		page.dirtyNight = false;
		coarseCold.put(key, page);
	}

	int coarseCount(int blocksPerPixel) {
		int count = 0;
		for (CoarsePage page : coarse.values()) {
			if (page.blocksPerPixel == blocksPerPixel) {
				count++;
			}
		}
		return count;
	}

	boolean coarsePending(int layer, int blocksPerPixel, int pageX, int pageZ) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		return page != null && page.remaining > 0 && System.nanoTime() >= page.retryAtNanos;
	}

	boolean coarseUnfinished(int layer, int blocksPerPixel, int pageX, int pageZ) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		return page == null || page.remaining > 0;
	}

	boolean coarseAwaitingData(int layer, int blocksPerPixel, int pageX, int pageZ) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		return page != null && page.fillCursor > 0 && page.remaining > 0 && !page.stalled;
	}

	boolean coarseHasRealTerrain(int layer, int blocksPerPixel, int pageX, int pageZ) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		return page != null && page.everTerrain;
	}

	boolean fillCoarse(int layer, int blocksPerPixel, int pageX, int pageZ, int budget) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		if (page == null) {
			return false;
		}
		refreshCoarseHeight(page, layer);
		if (page.remaining == 0 || budget <= 0) {
			return false;
		}
		long statT0 = ClientChunkColorProvider.STATS_ENABLED ? System.nanoTime() : 0L;
		int statDownsample = 0;
		int statFallback = 0;
		long statFallbackNanos = 0L;
		int size = page.size;
		int pixelsPerChunk = page.pixelsPerChunk;
		int columnStep = SinanConstants.CHUNK_SIZE / pixelsPerChunk;
		int[] sweep = coarseSweepOrder(blocksPerPixel);
		int startCursor = page.fillCursor;
		NativeImage dayImage = page.textures.day().getPixels();
		NativeImage nightImage = page.textures.night().getPixels();
		int cachedFinePageX = Integer.MIN_VALUE;
		int cachedFinePageZ = Integer.MIN_VALUE;
		TilePage finer = null;
		NativeImage finerDay = null;
		NativeImage finerNight = null;
		int painted = 0;
		int cachedChunkX = Integer.MIN_VALUE;
		int cachedChunkZ = Integer.MIN_VALUE;
		boolean cachedHasData = false;
		boolean cachedKnownEmpty = false;
		int spent = 0;
		int walked = 0;
		long nowDefer = System.nanoTime();
		boolean keepFinerOnly = blocksPerPixel == WorldTilePages.COARSE_TIER_4
				&& (page.deferredSinceNanos == 0L || nowDefer - page.deferredSinceNanos < MAX_DEFER_NANOS);
		while (spent < budget && walked < page.pixels) {
			if (colors.isWarmSpent()) {
				break;
			}
			int index = sweep[page.fillCursor];
			page.fillCursor = (page.fillCursor + 1) % page.pixels;
			walked++;
			if (page.fillCursor == 0) {
				page.stalled = page.sweepPainted == 0 && page.sweepDeferred == 0;
				page.sweepDone = true;
				page.sweepPainted = 0;
				if (page.sweepDeferred > 0) {
					if (page.deferredSinceNanos == 0L) {
						page.deferredSinceNanos = System.nanoTime();
					}
				} else {
					page.deferredSinceNanos = 0L;
				}
				page.sweepDeferred = 0;
				if (page.stalled) {
					page.retryNanos = Math.min(page.retryNanos * 2, COARSE_RETRY_MAX_NANOS);
					page.retryAtNanos = System.nanoTime() + page.retryNanos;
				} else {
					page.retryNanos = COARSE_RETRY_NANOS;
					page.retryAtNanos = 0L;
				}
			}
			if (page.filled[index]) {
				continue;
			}
			spent++;
			int pixelX = index % size;
			int pixelZ = index / size;
			int chunkX = pageX * (WorldTilePages.PAGE_CHUNKS * WorldTilePages.COARSE_PACK)
					+ pixelX / pixelsPerChunk;
			int chunkZ = pageZ * (WorldTilePages.PAGE_CHUNKS * WorldTilePages.COARSE_PACK)
					+ pixelZ / pixelsPerChunk;
			int finePageX = pageX * WorldTilePages.COARSE_PACK
					+ pixelX * blocksPerPixel / WorldTilePages.PAGE_BLOCKS;
			int finePageZ = pageZ * WorldTilePages.COARSE_PACK
					+ pixelZ * blocksPerPixel / WorldTilePages.PAGE_BLOCKS;
			if (finePageX != cachedFinePageX || finePageZ != cachedFinePageZ) {
				cachedFinePageX = finePageX;
				cachedFinePageZ = finePageZ;
				finer = host.finerPage(layer, finePageX, finePageZ);
				finerDay = finer == null ? null : finer.textures().day().getPixels();
				finerNight = finer == null ? null : finer.textures().night().getPixels();
				if (finerDay == null || finerNight == null) {
					finer = null;
				}
			}
			boolean deferToFiner = false;
			if (finer != null) {
				int leafPixelX = pixelX * blocksPerPixel % WorldTilePages.PAGE_BLOCKS;
				int leafPixelZ = pixelZ * blocksPerPixel % WorldTilePages.PAGE_BLOCKS;
				int leafChunkX = leafPixelX / SinanConstants.CHUNK_SIZE;
				int leafChunkZ = leafPixelZ / SinanConstants.CHUNK_SIZE;
				int leafIndex = leafChunkZ * WorldTilePages.PAGE_CHUNKS + leafChunkX;
				if (finer.filled()[leafIndex]) {
					int fineDay = averageImageBlock(finerDay, leafPixelX, leafPixelZ, blocksPerPixel);
					int fineNight = averageImageBlock(finerNight, leafPixelX, leafPixelZ, blocksPerPixel);
					if (fineDay != 0 || fineNight != 0) {
						dayImage.setPixel(pixelX, pixelZ, fineDay);
						nightImage.setPixel(pixelX, pixelZ, fineNight);
						page.filled[index] = true;
						page.remaining--;
						page.dirtyDay = true;
						page.dirtyNight = true;
						page.everTerrain = true;
						page.sweepPainted++;
						painted++;
						statDownsample++;
						continue;
					}
					if (!finer.hasTerrain(leafIndex)) {
						spent--;
						fillCoarseEmpty(page, dayImage, nightImage, pixelX, pixelZ, index);
						page.sweepPainted++;
						painted++;
						continue;
					}
				} else {
					int ahead = TilePage.positionOf(leafIndex) - finer.paintCursor;
					deferToFiner = ahead >= 0 && ahead <= DEFER_LOOKAHEAD;
				}
			} else {
				deferToFiner = host.finerExpected(layer, finePageX, finePageZ);
			}
			if (deferToFiner && keepFinerOnly) {
				spent--;
				page.sweepDeferred++;
				continue;
			}
			statFallback++;
			if (chunkX != cachedChunkX || chunkZ != cachedChunkZ) {
				cachedChunkX = chunkX;
				cachedChunkZ = chunkZ;
				long statSampleT0 = ClientChunkColorProvider.STATS_ENABLED ? System.nanoTime() : 0L;
				cachedHasData = colors.shadeChunkPair(chunkX, chunkZ, dayPixels, nightPixels);
				if (ClientChunkColorProvider.STATS_ENABLED) {
					statFallbackNanos += System.nanoTime() - statSampleT0;
				}
				cachedKnownEmpty = !cachedHasData && colors.isKnownEmpty(chunkX, chunkZ);
			}
			if (!cachedHasData) {
				if (!cachedKnownEmpty) {
					continue;
				}
				spent--;
				fillCoarseEmpty(page, dayImage, nightImage, pixelX, pixelZ, index);
				page.sweepPainted++;
				painted++;
				continue;
			}
			int baseColumnX = pixelX % pixelsPerChunk * columnStep;
			int baseColumnZ = pixelZ % pixelsPerChunk * columnStep;
			dayImage.setPixel(pixelX, pixelZ,
					averageBlock(dayPixels, baseColumnX, baseColumnZ, columnStep));
			nightImage.setPixel(pixelX, pixelZ,
					averageBlock(nightPixels, baseColumnX, baseColumnZ, columnStep));
			page.filled[index] = true;
			page.remaining--;
			page.dirtyDay = true;
			page.dirtyNight = true;
			page.everTerrain = true;
			page.sweepPainted++;
			painted++;
		}
		if (ClientChunkColorProvider.STATS_ENABLED) {
			colors.stats().recordFillCoarse(System.nanoTime() - statT0, statDownsample, statFallback,
					statFallbackNanos);
		}
		return painted > 0 || page.fillCursor != startCursor;
	}

	private static void fillCoarseEmpty(CoarsePage page, NativeImage dayImage, NativeImage nightImage,
			int pixelX, int pixelZ, int index) {
		dayImage.setPixel(pixelX, pixelZ, 0);
		nightImage.setPixel(pixelX, pixelZ, 0);
		page.filled[index] = true;
		page.remaining--;
		page.dirtyDay = true;
		page.dirtyNight = true;
	}

	private static int averageBlock(int[] colors, int baseX, int baseY, int step) {
		int a = 0;
		int r = 0;
		int g = 0;
		int b = 0;
		int count = 0;
		for (int y = 0; y < step; y++) {
			int rowBase = (baseY + y) * SinanConstants.CHUNK_SIZE + baseX;
			for (int x = 0; x < step; x++) {
				int pixel = colors[rowBase + x];
				if ((pixel >>> 24) != 0) {
					a += pixel >>> 24;
					r += (pixel >> 16) & 0xFF;
					g += (pixel >> 8) & 0xFF;
					b += pixel & 0xFF;
					count++;
				}
			}
		}
		return count == 0 ? 0 : (a / count) << 24 | (r / count) << 16 | (g / count) << 8 | b / count;
	}

	private static int averageImageBlock(NativeImage image, int baseX, int baseY, int step) {
		int a = 0;
		int r = 0;
		int g = 0;
		int b = 0;
		int count = 0;
		for (int y = 0; y < step; y++) {
			for (int x = 0; x < step; x++) {
				int pixel = image.getPixel(baseX + x, baseY + y);
				if ((pixel >>> 24) != 0) {
					a += pixel >>> 24;
					r += (pixel >> 16) & 0xFF;
					g += (pixel >> 8) & 0xFF;
					b += pixel & 0xFF;
					count++;
				}
			}
		}
		return count == 0 ? 0 : (a / count) << 24 | (r / count) << 16 | (g / count) << 8 | b / count;
	}

	private static final long COARSE_UPLOAD_INTERVAL_NANOS = 80_000_000L;

	boolean uploadCoarse(int layer, int blocksPerPixel, int pageX, int pageZ,
			boolean wantDay, boolean wantNight) {
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel, pageX, pageZ));
		if (page == null) {
			return false;
		}
		long nowNanos = System.nanoTime();
		if (page.remaining > 0) {
			if (!page.sweepDone || !page.stalled) {
				return false;
			}
			if (page.lastUploadNanos != 0L
					&& nowNanos - page.lastUploadNanos < COARSE_UPLOAD_INTERVAL_NANOS) {
				return false;
			}
		}
		boolean uploaded = false;
		if (wantDay && page.dirtyDay) {
			page.textures.day().upload();
			page.dirtyDay = false;
			uploaded = true;
		}
		if (wantNight && page.dirtyNight) {
			page.textures.night().upload();
			page.dirtyNight = false;
			uploaded = true;
		}
		if (uploaded) {
			page.lastUploadNanos = nowNanos;
			page.sweepDone = false;
		} else if (!page.dirtyDay && !page.dirtyNight) {
			page.sweepDone = false;
		}
		return uploaded;
	}

	void markDirty(int layer, int leafPageX, int leafPageZ, int chunkIndex) {
		if (coarse.isEmpty() && coarseCold.isEmpty()) {
			return;
		}
		int packX = Math.floorDiv(leafPageX, WorldTilePages.COARSE_PACK);
		int packZ = Math.floorDiv(leafPageZ, WorldTilePages.COARSE_PACK);
		int chunkX = Math.floorMod(leafPageX, WorldTilePages.COARSE_PACK) * WorldTilePages.PAGE_CHUNKS
				+ Math.floorMod(chunkIndex, WorldTilePages.PAGE_CHUNKS);
		int chunkZ = Math.floorMod(leafPageZ, WorldTilePages.COARSE_PACK) * WorldTilePages.PAGE_CHUNKS
				+ Math.floorMod(chunkIndex / WorldTilePages.PAGE_CHUNKS, WorldTilePages.PAGE_CHUNKS);
		invalidateCoarseChunk(layer, WorldTilePages.COARSE_TIER_4, packX, packZ, chunkX, chunkZ);
		invalidateCoarseChunk(layer, WorldTilePages.COARSE_TIER_8, packX, packZ, chunkX, chunkZ);
	}

	private void invalidateCoarseChunk(int layer, int blocksPerPixel, int pageX, int pageZ,
			int chunkX, int chunkZ) {
		long key = host.coarseKey(layer, blocksPerPixel, pageX, pageZ);
		CoarsePage page = coarse.get(key);
		if (page == null) {
			page = coarseCold.get(key);
		}
		if (page == null) {
			return;
		}
		int pixelsPerChunk = page.pixelsPerChunk;
		int baseX = chunkX * pixelsPerChunk;
		int baseZ = chunkZ * pixelsPerChunk;
		boolean invalidated = false;
		for (int z = 0; z < pixelsPerChunk; z++) {
			int row = (baseZ + z) * page.size + baseX;
			for (int x = 0; x < pixelsPerChunk; x++) {
				if (page.filled[row + x]) {
					page.filled[row + x] = false;
					page.remaining++;
					invalidated = true;
				}
			}
		}
		page.stalled = false;
		page.retryAtNanos = 0L;
		page.retryNanos = COARSE_RETRY_NANOS;
	}

	void wake(int layer, int chunkX, int chunkZ) {
		wakeTier(layer, WorldTilePages.COARSE_TIER_4, chunkX, chunkZ);
		wakeTier(layer, WorldTilePages.COARSE_TIER_8, chunkX, chunkZ);
	}

	private void wakeTier(int layer, int blocksPerPixel, int chunkX, int chunkZ) {
		int chunksPerPage = WorldTilePages.PAGE_CHUNKS * WorldTilePages.COARSE_PACK;
		CoarsePage page = coarse.get(host.coarseKey(layer, blocksPerPixel,
				Math.floorDiv(chunkX, chunksPerPage), Math.floorDiv(chunkZ, chunksPerPage)));
		if (page == null) {
			return;
		}
		page.stalled = false;
		page.retryAtNanos = 0L;
		page.retryNanos = COARSE_RETRY_NANOS;
	}

	int residentCount() {
		return coarse.size();
	}

	int coldCount() {
		return coarseCold.size();
	}

	void releaseAll() {
		for (CoarsePage page : coarse.values()) {
			page.textures.close();
		}
		coarse.clear();
		for (CoarsePage page : coarseCold.values()) {
			page.textures.close();
		}
		coarseCold.clear();
	}
}
