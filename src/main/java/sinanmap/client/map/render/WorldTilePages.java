package sinanmap.client.map.render;

import java.io.Closeable;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.storage.RegionStore;
import sinanmap.client.map.data.ClientChunkColorProvider;

public final class WorldTilePages implements Closeable {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	public static final int PAGE_CHUNKS = RegionStore.REGION_CHUNKS;

	public static final int PAGE_BLOCKS = PAGE_CHUNKS * SinanConstants.CHUNK_SIZE;

	private static final int CHUNK_SIZE = SinanConstants.CHUNK_SIZE;
	private static final int PAGE_CHUNK_COUNT = PAGE_CHUNKS * PAGE_CHUNKS;

	static final int MIN_PAGES = 32;

	public static final int MAX_PAGES = 96;

	private int capacity = MIN_PAGES;

	public void setCapacity(int pages) {
		capacity = Math.clamp(pages, MIN_PAGES, MAX_PAGES);
	}

	public int capacity() {
		return capacity;
	}

	private final Map<Long, TilePage> cold = new LinkedHashMap<>(64, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, TilePage> eldest) {
			if (size() <= capacity) {
				return false;
			}
			texturePool.deferClose(eldest.getValue().textures());
			return true;
		}
	};

	private static final int UNEXPLORED = 0;

	private int focusChunkX;

	private int focusChunkZ;

	private final ClientChunkColorProvider colors;

	private final Map<Long, TilePage> resident = new LinkedHashMap<>(64, 0.75F, true);

	private final TileProtection protection = new TileProtection();

	private final int[] dayPixels = new int[CHUNK_SIZE * CHUNK_SIZE];
	private final int[] nightPixels = new int[CHUNK_SIZE * CHUNK_SIZE];

	private ClientLevel level;

	private static WorldTilePages shared;

	private final CoarseTileCache coarseCache;

	private final CoarseTileCache.Host coarseHost = new CoarseTileCache.Host() {
		@Override
		public TilePage finerPage(int layer, int pageX, int pageZ) {
			return finePage(layer, pageX, pageZ);
		}

		@Override
		public long coarseKey(int layer, int blocksPerPixel, int pageX, int pageZ) {
			return key(layer, gradeCode(blocksPerPixel), pageX, pageZ);
		}

		@Override
		public boolean finerExpected(int layer, int pageX, int pageZ) {
			return protection.containsLeaf(keyLayer(layer), pageX, pageZ);
		}

		@Override
		public int keyedLayer(int layer) {
			return keyLayer(layer);
		}
	};

	WorldTilePages(ClientChunkColorProvider colors) {
		this.colors = colors;
		this.coarseCache = new CoarseTileCache(colors, texturePool, protection, coarseHost,
				dayPixels, nightPixels);
	}

	public static WorldTilePages shared(ClientChunkColorProvider colors) {
		if (shared == null || shared.colors != colors) {
			if (shared != null) {
				shared.close();
			}
			shared = new WorldTilePages(colors);
		}
		return shared;
	}

	private final TileTexturePool texturePool = new TileTexturePool();

	public TilePage page(int layer, int pageX, int pageZ) {
		long key = key(layer, 0, pageX, pageZ);
		TilePage found = resident.get(key);
		if (found != null) {
			refreshCaveHeight(found, layer);
			return found;
		}
		TilePage recycled = cold.remove(key);
		if (recycled != null) {
			recycled.reacquire();
			refreshCaveHeight(recycled, layer);
			resident.put(key, recycled);
			evictOverflow();
			return recycled;
		}
		TilePage adopted = adoptPreviousBandPage(layer, pageX, pageZ);
		TilePage created = adopted != null ? adopted
				: new TilePage(texturePool.obtain(PAGE_BLOCKS), keyLayer(layer), layer, pageX, pageZ);
		if (adopted != null) {
			refreshCaveHeight(created, layer);
		}
		resident.put(key, created);
		evictOverflow();
		return created;
	}

	private int previousLayer = LayerSelector.SURFACE;

	private int shownLayer = LayerSelector.SURFACE;

	private int shownBand = Short.MIN_VALUE;

	private TilePage adoptPreviousBandPage(int layer, int pageX, int pageZ) {
		if (!LayerSelector.isCave(layer) || !LayerSelector.isCave(previousLayer)
				|| keyLayer(previousLayer) == keyLayer(layer)) {
			return null;
		}
		if (Math.abs(previousLayer - layer) > LayerSelector.CAVE_STEP) {
			return null;
		}
		long previousKey = key(previousLayer, 0, pageX, pageZ);
		TilePage page = resident.remove(previousKey);
		boolean fromCold = false;
		if (page == null) {
			page = cold.remove(previousKey);
			if (page == null) {
				return null;
			}
			fromCold = true;
		}
		page.retarget(keyLayer(layer));
		if (fromCold) {
			page.reacquire();
		}
		return page;
	}

	private long lastRefreshLogNanos;

	private void refreshCaveHeight(TilePage page, int layer) {
		if (!LayerSelector.isCave(layer) || page.pixelHeight() == layer) {
			return;
		}
		int pixelHeight = page.pixelHeight();
		page.setPixelHeight(layer);
		int stale = 0;
		for (int index = 0; index < PAGE_CHUNK_COUNT; index++) {
			if (!page.filled[index]) {
				continue;
			}
			int chunkX = page.pageX * PAGE_CHUNKS + index % PAGE_CHUNKS;
			int chunkZ = page.pageZ * PAGE_CHUNKS + index / PAGE_CHUNKS;
			if (colors.caveSliceCovers(chunkX, chunkZ, pixelHeight, layer)) {
				continue;
			}
			page.undecided(index);
			page.hasTerrain[index] = false;
			page.markPendingIfRevealed(index);
			stale++;
		}
		long now = System.nanoTime();
		if (now - lastRefreshLogNanos >= 1_000_000_000L) {
			lastRefreshLogNanos = now;
			LOGGER.info("洞穴档内换高度 | {} → {} | 本页 {} 块中 {} 块需要重填（其余像素逐点相同）",
					pixelHeight, layer, PAGE_CHUNK_COUNT, stale);
		}
	}

	public TilePage find(int layer, int pageX, int pageZ) {
		TilePage page = resident.get(key(layer, 0, pageX, pageZ));
		if (page != null) {
			refreshCaveHeight(page, layer);
		}
		return page;
	}

	public void setFocusChunk(int chunkX, int chunkZ) {
		focusChunkX = chunkX;
		focusChunkZ = chunkZ;
	}

	public boolean contains(int layer, int pageX, int pageZ) {
		long key = key(layer, 0, pageX, pageZ);
		return resident.containsKey(key) || cold.containsKey(key);
	}

	private static int keyLayer(int layer) {
		if (layer == LayerSelector.SURFACE || layer == Short.MIN_VALUE) {
			return Short.MIN_VALUE;
		}
		return LayerSelector.cacheLayer(layer);
	}

	private static long key(int layer, int gradeCode, int pageX, int pageZ) {
		int layerNumber = keyLayer(layer);
		return (long) (layerNumber & 0xFFFF) << 48
				| (long) (gradeCode & 0x3) << 46
				| (long) (pageX & 0x7FFFFF) << 23
				| pageZ & 0x7FFFFFL;
	}

	private static int gradeCode(int blocksPerPixel) {
		return switch (blocksPerPixel) {
			case COARSE_TIER_4 -> 1;
			case COARSE_TIER_8 -> 2;
			default -> 0;
		};
	}

	public boolean fillSome(TilePage page, int limit) {
		long statT0 = ClientChunkColorProvider.STATS_ENABLED ? System.nanoTime() : 0L;
		int statPaintsBefore = framePaints;
		int startAsk = page.fillCursor;
		int startPaint = page.paintCursor;
		int processed = 0;
		int[] order = page.sweepOrder(focusChunkX, focusChunkZ);
		long waitGiveUp = nearFocus(page) ? WAIT_GIVE_UP_NANOS : FAR_WAIT_GIVE_UP_NANOS;
		while (page.paintCursor < PAGE_CHUNK_COUNT && processed < limit) {
			if (colors.isWarmSpent()) {
				frameBudgetOut++;
				break;
			}
			int index = order[page.paintCursor];
			if (page.filled[index]) {
				page.clearPending(index);
				page.paintCursor++;
				continue;
			}
			if (!fillOne(page, index)) {
				long now = System.nanoTime();
				if (page.waitIndex != index) {
					page.waitIndex = index;
					page.waitSinceNanos = now;
				} else if (now - page.waitSinceNanos >= waitGiveUp) {
					writeChunk(page, index, false);
					page.decided(index);
					page.paintCursor++;
					page.clearPending(index);
					page.waitIndex = -1;
					frameHoles++;
					processed++;
					continue;
				}
				break;
			}
			page.waitIndex = -1;
			page.paintCursor++;
			page.clearPending(index);
			processed++;
		}
		for (int probe = 0; probe < PAINT_PROBES && processed < limit && page.pendingCount > 0; probe++) {
			frameProbes++;
			int index = SWEEP_ORDER[page.pendingCursor];
			page.pendingCursor = (page.pendingCursor + 1) % PAGE_CHUNK_COUNT;
			if (!page.pending[index]) {
				continue;
			}
			frameMarked++;
			if (colors.isWarmSpent() || !colors.prefetchHasRoom()) {
				frameBudgetOut++;
				if (ClientChunkColorProvider.STATS_ENABLED) {
					colors.stats().recordFillSome(System.nanoTime() - statT0, framePaints - statPaintsBefore);
				}
				return false;
			}
			if (!fillOne(page, index)) {
				continue;
			}
			page.clearPending(index);
			processed++;
		}
		int asked = 0;
		for (int probe = 0; probe < PAGE_CHUNK_COUNT && asked < ASK_LIMIT
				&& page.askedCount < PAGE_CHUNK_COUNT; probe++) {
			if (colors.isWarmSpent() || !colors.prefetchHasRoom()) {
				break;
			}
			int index = order[page.fillCursor];
			page.fillCursor = (page.fillCursor + 1) % PAGE_CHUNK_COUNT;
			if (page.filled[index] || page.asked[index]) {
				continue;
			}
			page.asked[index] = true;
			page.askedCount++;
			int chunkX = page.pageX * PAGE_CHUNKS + index % PAGE_CHUNKS;
			int chunkZ = page.pageZ * PAGE_CHUNKS + index / PAGE_CHUNKS;
			asked++;
			colors.colorsForChunk(chunkX, chunkZ);
		}
		if (ClientChunkColorProvider.STATS_ENABLED) {
			colors.stats().recordFillSome(System.nanoTime() - statT0, framePaints - statPaintsBefore);
		}
		return processed > 0 || page.fillCursor != startAsk || page.paintCursor != startPaint;
	}

	private static final int PAINT_PROBES = 256;

	private static final int[] SWEEP_ORDER = TileSweepOrder.pageColumns(PAGE_CHUNKS);

	private static final int ASK_LIMIT = 256;

	private static final long WAIT_GIVE_UP_NANOS = 1_000_000_000L;

	private static final long FAR_WAIT_GIVE_UP_NANOS = 250_000_000L;

	private boolean nearFocus(TilePage page) {
		int focusPageX = Math.floorDiv(focusChunkX, PAGE_CHUNKS);
		int focusPageZ = Math.floorDiv(focusChunkZ, PAGE_CHUNKS);
		return Math.abs(page.pageX - focusPageX) <= 1 && Math.abs(page.pageZ - focusPageZ) <= 1;
	}

	public boolean awaitingData(TilePage page) {
		return started(page) && page.paintCursor < PAGE_CHUNK_COUNT;
	}

	public boolean hasRealTerrain(TilePage page) {
		return page.everTerrain;
	}

	private boolean fillOne(TilePage page, int index) {
		if (colors.isWarmSpent()) {
			return false;
		}
		frameAsks++;
		int chunkX = page.pageX * PAGE_CHUNKS + index % PAGE_CHUNKS;
		int chunkZ = page.pageZ * PAGE_CHUNKS + index / PAGE_CHUNKS;
		boolean hasData = colors.shadeChunkPair(chunkX, chunkZ, dayPixels, nightPixels);
		if (!hasData) {
			if (!colors.isKnownEmpty(chunkX, chunkZ)) {
				frameNotDecided++;
				return false;
			}
			if (page.painted[index]) {
				page.decided(index);
				return true;
			}
			frameHoles++;
		}
		writeChunk(page, index, hasData);
		page.decided(index);
		framePaints++;
		return true;
	}

	private int frameAsks;

	private int framePaints;

	private int frameProbes;

	private int frameMarked;

	private int frameBudgetOut;

	private int frameHoles;

	private int frameNotDecided;

	public void beginFrame() {
		texturePool.flushPendingClose();
		frameAsks = 0;
		framePaints = 0;
		frameProbes = 0;
		frameMarked = 0;
		frameBudgetOut = 0;
		frameHoles = 0;
		frameNotDecided = 0;
	}

	public int frameAsks() {
		return frameAsks;
	}

	public int framePaints() {
		return framePaints;
	}

	public int residentPageCount() {
		return resident.size() + cold.size() + coarseCache.residentCount() + coarseCache.coldCount();
	}

	public long estimatedTextureBytes() {
		long leafBytes = (long) PAGE_BLOCKS * PAGE_BLOCKS * 4;
		long coarseSide = PAGE_BLOCKS / COARSE_PACK;
		long coarseBytes = coarseSide * coarseSide * 4;
		return (long) (resident.size() + cold.size()) * leafBytes
				+ (long) (coarseCache.residentCount() + coarseCache.coldCount()) * coarseBytes;
	}

	public int frameProbes() {
		return frameProbes;
	}

	public int frameMarked() {
		return frameMarked;
	}

	public int frameBudgetOut() {
		return frameBudgetOut;
	}

	public int frameHoles() {
		return frameHoles;
	}

	public int frameNotDecided() {
		return frameNotDecided;
	}

	public void resetFrameCounters() {
		frameAsks = 0;
		framePaints = 0;
		frameProbes = 0;
		frameMarked = 0;
		frameBudgetOut = 0;
		frameHoles = 0;
		frameNotDecided = 0;
	}

	public boolean started(TilePage page) {
		return page.fillCursor > 0 || page.paintCursor > 0 || page.pendingCount > 0;
	}

	public int fillingCount(int layer) {
		int keyed = keyLayer(layer);
		int count = 0;
		for (TilePage page : resident.values()) {
			if (page.layer != keyed) {
				continue;
			}
			if (started(page) && hasWork(page)) {
				count++;
			}
		}
		return count;
	}

	public boolean hasWork(TilePage page) {
		return page.paintCursor < PAGE_CHUNK_COUNT || page.pendingCount > 0;
	}

	public TilePage fillChunkNow(int layer, int chunkX, int chunkZ) {
		int pageX = Math.floorDiv(chunkX, PAGE_CHUNKS);
		int pageZ = Math.floorDiv(chunkZ, PAGE_CHUNKS);
		TilePage page = page(layer, pageX, pageZ);
		int index = Math.floorMod(chunkZ, PAGE_CHUNKS) * PAGE_CHUNKS + Math.floorMod(chunkX, PAGE_CHUNKS);
		if (page.filled[index]) {
			return page;
		}
		if (!fillOne(page, index)) {
			page.markPending(index);
		}
		return page;
	}

	private static void paintChunkSolid(TilePage page, int index) {
		int baseX = index % PAGE_CHUNKS * CHUNK_SIZE;
		int baseY = index / PAGE_CHUNKS * CHUNK_SIZE;
		page.textures().day().getPixels().fillRect(baseX, baseY, CHUNK_SIZE, CHUNK_SIZE, UNEXPLORED);
		page.textures().night().getPixels().fillRect(baseX, baseY, CHUNK_SIZE, CHUNK_SIZE, 0);
	}

	public boolean markStale(int layer, int chunkX, int chunkZ) {
		return requeue(layer, chunkX, chunkZ, false);
	}

	public boolean markArrived(int layer, int chunkX, int chunkZ) {
		return requeue(layer, chunkX, chunkZ, true);
	}

	private boolean requeue(int layer, int chunkX, int chunkZ, boolean skipIfPainted) {
		coarseCache.wake(layer, chunkX, chunkZ);
		int pageX = Math.floorDiv(chunkX, PAGE_CHUNKS);
		int pageZ = Math.floorDiv(chunkZ, PAGE_CHUNKS);
		long key = key(layer, 0, pageX, pageZ);
		TilePage page = resident.get(key);
		if (page == null) {
			page = cold.get(key);
		}
		if (page == null) {
			return false;
		}
		int index = Math.floorMod(chunkZ, PAGE_CHUNKS) * PAGE_CHUNKS + Math.floorMod(chunkX, PAGE_CHUNKS);
		if (skipIfPainted && page.hasTerrain[index]) {
			return true;
		}
		page.undecided(index);
		page.markPendingIfRevealed(index);
		return true;
	}

	public boolean upload(TilePage page, boolean wantDay, boolean wantNight) {
		return upload(page, wantDay, wantNight, false);
	}

	public boolean upload(TilePage page, boolean wantDay, boolean wantNight, boolean requireComplete) {
		if (!hasUploadWork(page) || !uploadAllowed(page)) {
			return false;
		}
		if (requireComplete && !page.uploadReady(System.nanoTime())) {
			return false;
		}
		if (page.pendingUpload) {
			page.dirtyDay = true;
			page.dirtyNight = true;
			page.pendingUpload = false;
		}
		boolean uploaded = false;
		if (wantDay && page.dirtyDay) {
			page.textures().day().upload();
			page.dirtyDay = false;
			uploaded = true;
		}
		if (wantNight && page.dirtyNight) {
			page.textures().night().upload();
			page.dirtyNight = false;
			uploaded = true;
		}
		if (uploaded) {
			page.lastUploadNanos = System.nanoTime();
			page.backfilled = false;
			page.markRevealed();
		}
		return uploaded;
	}

	private static boolean hasUploadWork(TilePage page) {
		return page.pendingUpload || page.dirtyDay || page.dirtyNight;
	}

	private static boolean uploadAllowed(TilePage page) {
		long now = System.nanoTime();
		return page.revealReady()
				|| page.backfilled && now - page.lastUploadNanos >= UPLOAD_BACKFILL_INTERVAL_NANOS
				|| now - page.paintedAtNanos >= UPLOAD_SETTLE_NANOS;
	}

	private static final long UPLOAD_BACKFILL_INTERVAL_NANOS = 60_000_000L;

	private static final long UPLOAD_SETTLE_NANOS = 120_000_000L;

	public static void drawPage(GuiGraphicsExtractor graphics, Identifier texture, int x, int y, int size, int color) {
		drawPage(graphics, texture, x, y, size, size, color);
	}

	public static void drawPage(GuiGraphicsExtractor graphics, Identifier texture, int x, int y,
			int size, int textureSize, int color) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.5F, 0.5F,
				size, size, textureSize - 1, textureSize - 1, textureSize, textureSize, color);
	}

	public void ensureLevel(ClientLevel current) {
		if (current == level) {
			return;
		}
		level = current;
		reset();
	}

	public void reset() {
		for (TilePage page : resident.values()) {
			page.textures().close();
		}
		resident.clear();
		for (TilePage page : cold.values()) {
			page.textures().close();
		}
		cold.clear();
		coarseCache.releaseAll();
		previousLayer = LayerSelector.SURFACE;
		shownLayer = LayerSelector.SURFACE;
		shownBand = Short.MIN_VALUE;
	}

	@Override
	public void close() {
		reset();
		texturePool.close();
	}

	private void writeChunk(TilePage page, int index, boolean hasData) {
		int baseX = index % PAGE_CHUNKS * CHUNK_SIZE;
		int baseY = index / PAGE_CHUNKS * CHUNK_SIZE;
		page.loaded = true;
		page.pendingUpload = true;
		page.backfilled = true;
		page.paintedAtNanos = System.nanoTime();
		if (page.firstPaintNanos == 0L) {
			page.firstPaintNanos = page.paintedAtNanos;
		}
		coarseCache.markDirty(page.layer(), page.pageX, page.pageZ, index);
		page.hasTerrain[index] = hasData;
		page.painted[index] = hasData;
		if (!hasData) {
			paintChunkSolid(page, index);
			return;
		}
		page.everTerrain = true;
		paint(page.textures().day().getPixels(), page.textures().night().getPixels(),
				baseX, baseY, dayPixels, nightPixels);
	}

	private static void paint(NativeImage dayImage, NativeImage nightImage, int baseX, int baseY,
			int[] day, int[] night) {
		for (int z = 0; z < CHUNK_SIZE; z++) {
			int rowStart = z * CHUNK_SIZE;
			int y = baseY + z;
			for (int x = 0; x < CHUNK_SIZE; x++) {
				int pixel = rowStart + x;
				int targetX = baseX + x;
				dayImage.setPixel(targetX, y, day[pixel]);
				nightImage.setPixel(targetX, y, night[pixel]);
			}
		}
	}

	private void evictOverflow() {
		Iterator<Map.Entry<Long, TilePage>> iterator = resident.entrySet().iterator();
		while (resident.size() > capacity && iterator.hasNext()) {
			Map.Entry<Long, TilePage> entry = iterator.next();
			TilePage page = entry.getValue();
			if (isProtected(page)) {
				continue;
			}
			iterator.remove();
			if (page.loaded()) {
				page.releaseGpu();
				cold.put(entry.getKey(), page);
			} else {
				texturePool.deferClose(page.textures());
			}
		}
	}

	public void setProtectedRange(int layer, int minX, int minZ, int maxX, int maxZ) {
		int keyed = keyLayer(layer);
		if (keyed != shownBand) {
			previousLayer = shownLayer;
			shownBand = keyed;
		}
		shownLayer = layer;
		protection.set(keyed, minX, minZ, maxX, maxZ);
	}

	private Path worldRoot;

	public void ensureWorld(Path root) {
		if (root == null || root.equals(worldRoot)) {
			return;
		}
		worldRoot = root;
		reset();
	}

	private boolean isProtected(TilePage page) {
		return protection.containsLeaf(page.layer(), page.pageX, page.pageZ);
	}

	public void setMinimapProtectedRange(int layer, int minX, int minZ, int maxX, int maxZ) {
		protection.setMinimap(keyLayer(layer), minX, minZ, maxX, maxZ);
	}

	private static final long RETRY_NANOS = 1_000_000_000L;

	private static final int RETRY_SLICE = 512;

	private long retryAtNanos;

	public void retryUnexplored(long now) {
		if (now < retryAtNanos) {
			return;
		}
		retryAtNanos = now + RETRY_NANOS;
		boolean spent = false;
		int playerPageX = Integer.MIN_VALUE;
		int playerPageZ = Integer.MIN_VALUE;
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null && Minecraft.getInstance().player != null) {
			playerPageX = Math.floorDiv(Minecraft.getInstance().player.getBlockX() >> 4, PAGE_CHUNKS);
			playerPageZ = Math.floorDiv(Minecraft.getInstance().player.getBlockZ() >> 4, PAGE_CHUNKS);
		}
		java.util.List<TilePage> ordered = new java.util.ArrayList<>(resident.values());
		final int centerX = playerPageX;
		final int centerZ = playerPageZ;
		if (centerX != Integer.MIN_VALUE) {
			ordered.sort(java.util.Comparator.comparingInt(
					page -> Math.max(Math.abs(page.pageX - centerX), Math.abs(page.pageZ - centerZ))));
		}
		for (TilePage page : ordered) {
			for (int step = 0; step < RETRY_SLICE; step++) {
				int index = SWEEP_ORDER[page.retryCursor];
				page.retryCursor = (page.retryCursor + 1) % PAGE_CHUNK_COUNT;
				if (page.hasTerrain[index]) {
					continue;
				}
				if (!page.filled[index]) {
					continue;
				}
				if (colors.isWarmSpent()) {
					spent = true;
					break;
				}
				int chunkX = page.pageX * PAGE_CHUNKS + index % PAGE_CHUNKS;
				int chunkZ = page.pageZ * PAGE_CHUNKS + index / PAGE_CHUNKS;
				boolean hasData = colors.shadeChunkPair(chunkX, chunkZ, dayPixels, nightPixels);
				if (!hasData && !colors.isKnownEmpty(chunkX, chunkZ)) {
					continue;
				}
				if (!hasData) {
					continue;
				}
				writeChunk(page, index, true);
			}
			if (spent) {
				break;
			}
		}
	}

	public static final int COARSE_TIER_4 = 4;

	public static final int COARSE_TIER_8 = 8;

	private static int tierSize(int blocksPerPixel) {
		return PAGE_BLOCKS / blocksPerPixel;
	}

	public static final int COARSE_PACK = 2;

	public static int coarseSize(int blocksPerPixel) {
		return tierSize(blocksPerPixel) * COARSE_PACK;
	}

	public static final int MAX_COARSE_PAGES = 2304 / (COARSE_PACK * COARSE_PACK);


	public TileVariants coarse(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.coarse(layer, blocksPerPixel, pageX, pageZ);
	}

	public TileVariants findCoarse(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.findCoarse(layer, blocksPerPixel, pageX, pageZ);
	}

	public int coarseCount(int blocksPerPixel) {
		return coarseCache.coarseCount(blocksPerPixel);
	}

	public boolean coarsePending(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.coarsePending(layer, blocksPerPixel, pageX, pageZ);
	}

	public boolean coarseUnfinished(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.coarseUnfinished(layer, blocksPerPixel, pageX, pageZ);
	}

	public boolean coarseAwaitingData(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.coarseAwaitingData(layer, blocksPerPixel, pageX, pageZ);
	}

	public boolean coarseHasRealTerrain(int layer, int blocksPerPixel, int pageX, int pageZ) {
		return coarseCache.coarseHasRealTerrain(layer, blocksPerPixel, pageX, pageZ);
	}

	public boolean fillCoarse(int layer, int blocksPerPixel, int pageX, int pageZ, int budget) {
		return coarseCache.fillCoarse(layer, blocksPerPixel, pageX, pageZ, budget);
	}

	public boolean uploadCoarse(int layer, int blocksPerPixel, int pageX, int pageZ,
			boolean wantDay, boolean wantNight) {
		return coarseCache.uploadCoarse(layer, blocksPerPixel, pageX, pageZ, wantDay, wantNight);
	}

	private TilePage finePage(int layer, int pageX, int pageZ) {
		long key = key(layer, 0, pageX, pageZ);
		TilePage page = resident.get(key);
		if (page == null) {
			page = cold.get(key);
			if (page == null) {
				return null;
			}
		}
		refreshCaveHeight(page, layer);
		return page;
	}

}
