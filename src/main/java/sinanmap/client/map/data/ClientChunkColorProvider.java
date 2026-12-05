package sinanmap.client.map.data;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.coord.CoordinateSpaces;
import sinanmap.common.coord.Dimensions;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.map.CenterOutSweep;
import sinanmap.common.map.ChunkColorCache;
import sinanmap.common.map.ChunkColorProvider;
import sinanmap.common.map.LayerMode;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.map.SurfaceShading;
import sinanmap.common.map.TextureAverage;
import sinanmap.common.storage.ChunkRecord;

public final class ClientChunkColorProvider implements ChunkColorProvider, WorldSaveChunks.ColumnColor {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	public static final boolean STATS_ENABLED = !"false".equalsIgnoreCase(System.getProperty("sinanmap.stats", "true"));

	public static final class MapStats {

		public long surfaceCount;
		public long surfaceNanosSum;
		public long surfaceNanosMax;

		public long layeredCount;
		public long layeredNanosSum;
		long layeredNanosMax;

		public long caveRealtimeCount;
		public long caveRealtimeNanosSum;
		long caveRealtimeNanosMax;

		public final LongAdder caveBackgroundCount = new LongAdder();
		public final LongAdder caveBackgroundNanos = new LongAdder();
		public final AtomicLong caveBackgroundNanosMax = new AtomicLong();

		public long fillCoarseCount;
		public long fillCoarseNanosSum;
		long fillCoarseNanosMax;
		public long coarseDownsamplePixels;
		public long coarseFallbackPixels;
		public long coarseFallbackNanos;

		public long fillSomeCount;
		public long fillSomeNanosSum;
		long fillSomeNanosMax;
		public long fillSomeChunks;

		public long fillViewCount;
		public long fillViewNanosSum;
		public long fillViewNanosMax;

		private MapStats() {
		}

		void recordSurfaceSample(long nanos) {
			surfaceCount++;
			surfaceNanosSum += nanos;
			if (nanos > surfaceNanosMax) {
				surfaceNanosMax = nanos;
			}
		}

		void recordLayered(long nanos) {
			layeredCount++;
			layeredNanosSum += nanos;
			if (nanos > layeredNanosMax) {
				layeredNanosMax = nanos;
			}
		}

		void recordCaveRealtime(long nanos) {
			caveRealtimeCount++;
			caveRealtimeNanosSum += nanos;
			if (nanos > caveRealtimeNanosMax) {
				caveRealtimeNanosMax = nanos;
			}
		}

		void recordCaveBackground(long nanos) {
			caveBackgroundCount.increment();
			caveBackgroundNanos.add(nanos);
			caveBackgroundNanosMax.accumulateAndGet(nanos, Math::max);
		}

		public void recordFillCoarse(long nanos, int downsamplePixels, int fallbackPixels, long fallbackNanos) {
			fillCoarseCount++;
			fillCoarseNanosSum += nanos;
			if (nanos > fillCoarseNanosMax) {
				fillCoarseNanosMax = nanos;
			}
			coarseDownsamplePixels += downsamplePixels;
			coarseFallbackPixels += fallbackPixels;
			coarseFallbackNanos += fallbackNanos;
		}

		public void recordFillSome(long nanos, int chunks) {
			fillSomeCount++;
			fillSomeNanosSum += nanos;
			if (nanos > fillSomeNanosMax) {
				fillSomeNanosMax = nanos;
			}
			fillSomeChunks += chunks;
		}

		public void recordFillView(long nanos) {
			fillViewCount++;
			fillViewNanosSum += nanos;
			if (nanos > fillViewNanosMax) {
				fillViewNanosMax = nanos;
			}
		}

		public void reset() {
			surfaceCount = 0;
			surfaceNanosSum = 0;
			surfaceNanosMax = 0;
			layeredCount = 0;
			layeredNanosSum = 0;
			layeredNanosMax = 0;
			caveRealtimeCount = 0;
			caveRealtimeNanosSum = 0;
			caveRealtimeNanosMax = 0;
			caveBackgroundCount.reset();
			caveBackgroundNanos.reset();
			caveBackgroundNanosMax.set(0);
			fillCoarseCount = 0;
			fillCoarseNanosSum = 0;
			fillCoarseNanosMax = 0;
			coarseDownsamplePixels = 0;
			coarseFallbackPixels = 0;
			coarseFallbackNanos = 0;
			fillSomeCount = 0;
			fillSomeNanosSum = 0;
			fillSomeNanosMax = 0;
			fillSomeChunks = 0;
			fillViewCount = 0;
			fillViewNanosSum = 0;
			fillViewNanosMax = 0;
		}
	}

	private final MapStats stats = new MapStats();

	public MapStats stats() {
		return stats;
	}

	static final int REFERENCE_Y = 63;

	private static final long WARM_BUILD_NANOS = 1_000_000L;

	private static final int BUILD_LIMIT = 512;

	private static final int CAVE_TOLERANCE = LayerSelector.CAVE_TOLERANCE;
	private static final int CAVE_SCAN_DEPTH = LayerSelector.CAVE_SCAN_DEPTH;

	private static final int CAVE_CEILING_SCAN = 24;

	private static final int CAVE_SOLID_SCAN = 32;

	private static final int MAX_CAVE_SLICES = 4096;

	private static final double WATER_OPACITY = 0.75;

	private static final double ICE_OPACITY = 216.0 / 255.0;

	private static final double DEPTH_DIM_PER_BLOCK = 0.018;

	private static final double MAX_DEPTH_DIM = 0.38;

	static final int NO_BLOCK_RGB = 0x08080C;

	private static final int SKY_DARKEN_BUCKET = 1;

	static final int SKY_DARKEN_DAY = 0;
	static final int SKY_DARKEN_NIGHT = 11;

	private static final long REFRESH_INTERVAL_NANOS = 2_000_000_000L;

	private static final long REFRESH_IDLE_MAX_NANOS = 30_000_000_000L;

	private static final long REFRESH_BUDGET_NANOS = 1_000_000L;

	private static final long BLOCK_CHANGE_BUDGET_NANOS = 1_000_000L;

	private static final int REFRESH_RADIUS_FALLBACK = 8;

	private final Minecraft minecraft;

	private final BlockTextureColors textureColors = new BlockTextureColors();

	private int builtThisPass;
	private long sliceDeadline;

	private long frameSerial;

	private long budgetFrameSerial = Long.MIN_VALUE;

	private long refreshFrameSerial = Long.MIN_VALUE;

	private int cachedSkyDarken = -1;
	private int rawSkyDarken;
	private int passSkyDarken;
	private int layer = LayerSelector.SURFACE;

	private final LongOpenHashSet changedChunks = new LongOpenHashSet();

	private final LongOpenHashSet arrivedChunks = new LongOpenHashSet();

	private final Set<Long> pendingBlockChanges = ConcurrentHashMap.newKeySet();

	private static volatile ClientChunkColorProvider active;

	private static final class CaveSlice {

		private final ChunkRecord record = new ChunkRecord();
		private final int[] colors = new int[ChunkRecord.COLUMNS];
		private final short[] validLow = new short[ChunkRecord.COLUMNS];
		private final short[] validHigh = new short[ChunkRecord.COLUMNS];

		private final int[] dayColors = new int[ChunkRecord.COLUMNS];
		private final int[] nightColors = new int[ChunkRecord.COLUMNS];
		private boolean pairValid;

		private int pairLayer = Integer.MIN_VALUE;

		private int coversLow = Short.MAX_VALUE;
		private int coversHigh = Short.MIN_VALUE;

		private int layer = Integer.MIN_VALUE;

		private int renderedEpoch = Integer.MIN_VALUE;

		private CaveSlice() {
			Arrays.fill(validLow, Short.MAX_VALUE);
			Arrays.fill(validHigh, Short.MIN_VALUE);
		}

		private void refreshCoverage() {
			int low = Short.MAX_VALUE;
			int high = Short.MIN_VALUE;
			for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
				low = Math.max(low, validLow[index]);
				high = Math.min(high, validHigh[index]);
			}
			coversLow = low;
			coversHigh = high;
		}
	}

	private final Long2ObjectLinkedOpenHashMap<CaveSlice> caveSlices = new Long2ObjectLinkedOpenHashMap<>(64, 0.75F);

	private int shadeEpoch;

	private static final class SurfaceSample {

		private final ChunkRecord record;

		private final boolean ceiling;

		private int skyDarken = Integer.MIN_VALUE;

		private int[] colors;

		private int[] dayColors;
		private int[] nightColors;

		private SurfaceSample(ChunkRecord record, boolean ceiling) {
			this.record = record;
			this.ceiling = ceiling;
		}

		private int[] colors(int skyDarken, int caveBandTop) {
			if (colors == null) {
				colors = new int[ChunkRecord.COLUMNS];
			}
			if (this.skyDarken != skyDarken) {
				this.skyDarken = skyDarken;
				record.toColors(REFERENCE_Y, skyDarken, colors, ceiling, caveBandTop);
			}
			return colors;
		}
	}

	private final Long2ObjectLinkedOpenHashMap<SurfaceSample> surfaceSamples = new Long2ObjectLinkedOpenHashMap<>(256, 0.75F);

	private static final int MAX_SURFACE_SAMPLES = 12288;

	private long lastRefreshNanos;

	private long refreshIntervalNanos = REFRESH_INTERVAL_NANOS;

	private boolean refreshSawChange;
	private int refreshBaseChunkX = Integer.MIN_VALUE;
	private int refreshBaseChunkZ = Integer.MIN_VALUE;

	private CenterOutSweep refreshSweep;

	private int refreshSweepSide;

	private static final long NEAR_REFRESH_INTERVAL_NANOS = 300_000_000L;

	private static final int NEAR_RADIUS = 1;

	private static final long NEAR_BUDGET_NANOS = 1_000_000L;

	private CenterOutSweep nearSweep;
	private int nearCenterChunkX = Integer.MIN_VALUE;
	private int nearCenterChunkZ = Integer.MIN_VALUE;
	private boolean nearRunning;
	private long nearNextNanos;

	private ClientLevel storageLevel;
	private MapStorage storage;

	private String viewDimension;

	private String storageDimension;

	private final WorldBiomeTints biomeTints;

	public ClientChunkColorProvider(Minecraft minecraft, MinimapSettings settings) {
		this.minecraft = minecraft;
		this.settings = settings;
		this.biomeTints = new WorldBiomeTints(minecraft);
		this.prefetcher = (ThreadPoolExecutor) Executors.newFixedThreadPool(
				settings.effectivePrefetchThreads(), task -> {
					Thread thread = new Thread(task, "sinanmap-prefetch");
					thread.setDaemon(true);
					thread.setPriority(Thread.MIN_PRIORITY);
					return thread;
				});
		this.samplePool = new SamplePool(settings.effectiveCaveScanThreads());
		active = this;
	}

	private void syncPerformanceSettings() {
		int want = settings.effectivePrefetchThreads();
		if (prefetcher.getMaximumPoolSize() != want) {
			if (want > prefetcher.getMaximumPoolSize()) {
				prefetcher.setMaximumPoolSize(want);
				prefetcher.setCorePoolSize(want);
			} else {
				prefetcher.setCorePoolSize(want);
				prefetcher.setMaximumPoolSize(want);
			}
		}
		samplePool.setThreads(settings.effectiveCaveScanThreads());
	}

	public void setViewDimension(String dimension) {
		String normalized = dimension == null || dimension.isBlank() ? null : dimension;
		if (normalized == null ? viewDimension == null : normalized.equals(viewDimension)) {
			return;
		}
		viewDimension = normalized;
		ClientLevel level = minecraft.level;
		String playerDimension = level == null ? null : level.dimension().identifier().toString();
		biomeTints.setDimension(
				normalized == null || normalized.equals(playerDimension) ? null : normalized);
		dropDimensionCaches();
	}

	private String dataDimension() {
		if (viewDimension != null) {
			return viewDimension;
		}
		ClientLevel level = minecraft.level;
		return level == null ? null : level.dimension().identifier().toString();
	}

	public boolean viewingForeignDimension() {
		return foreignView();
	}

	public boolean ownStorageMayHaveData(int chunkX, int chunkZ) {
		return storage != null
				&& !storage.isKnownAbsent(chunkX, chunkZ, LayerSelector.storageLayer(layer));
	}

	private boolean foreignView() {
		ClientLevel level = minecraft.level;
		return viewDimension != null && level != null
				&& !viewDimension.equals(level.dimension().identifier().toString());
	}

	private void dropDimensionCaches() {
		changedChunks.clear();
		pendingBlockChanges.clear();
		caveSlices.clear();
		surfaceSamples.clear();
		prefetchGeneration++;
		prefetchQueued.clear();
		prefetchMissing.clear();
		prefetchReady.clear();
		lastRefreshNanos = 0L;
		refreshBaseChunkX = Integer.MIN_VALUE;
		refreshBaseChunkZ = Integer.MIN_VALUE;
		storageDimension = null;
	}

	public void setLayer(int layerY) {
		this.layer = layerY;
	}

	public void beginFrame() {
		frameSerial++;
	}

	public long frameSerial() {
		return frameSerial;
	}

	public void beginFrameIfStale(long lastSeenSerial) {
		if (frameSerial == lastSeenSerial) {
			frameSerial++;
		}
	}

	public void beginWarm() {
		beginWarm(WARM_BUILD_NANOS);
	}

	public void beginWarm(long budgetNanos) {
		ensureStorage();
		refreshSkyDarken();
		long now = System.nanoTime();
		if (budgetFrameSerial != frameSerial) {
			budgetFrameSerial = frameSerial;
			builtThisPass = 0;
			sliceDeadline = now + budgetNanos;
		} else {
			sliceDeadline = Math.max(sliceDeadline, now + budgetNanos);
		}
	}

	public boolean isWarmSpent() {
		return sliceSpent();
	}

	private boolean sliceSpent() {
		return builtThisPass >= BUILD_LIMIT || System.nanoTime() >= sliceDeadline;
	}

	private int skyDarkenNow(ClientLevel level) {
		return level.getSkyDarken();
	}

	public void refreshSky() {
		refreshSkyDarken();
	}

	private void refreshSkyDarken() {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return;
		}
		rawSkyDarken = skyDarkenNow(level);
		int bucket = rawSkyDarken / SKY_DARKEN_BUCKET;
		if (bucket != cachedSkyDarken) {
			cachedSkyDarken = bucket;
			shadeEpoch++;
		}
		passSkyDarken = bucket * SKY_DARKEN_BUCKET;
	}

	public double skyDarkenFraction() {
		return Math.clamp(rawSkyDarken / (double) SKY_DARKEN_NIGHT, 0.0, 1.0);
	}

	@Override
	public boolean shadeChunkPair(int chunkX, int chunkZ, int[] dayOut, int[] nightOut) {
		if (colorsForChunk(chunkX, chunkZ) == null) {
			return false;
		}
		int length = Math.min(ChunkRecord.COLUMNS, Math.min(dayOut.length, nightOut.length));
		if (LayerSelector.isCave(layer)) {
			CaveSlice slice = caveSlices.getAndMoveToLast((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
			if (slice != null) {
				if (!slice.pairValid || slice.pairLayer != slice.layer) {
					slice.record.toColors(REFERENCE_Y, SKY_DARKEN_DAY, slice.dayColors,
							viewDimensionHasCeiling(), caveShading());
					slice.record.toColors(REFERENCE_Y, SKY_DARKEN_NIGHT, slice.nightColors,
							viewDimensionHasCeiling(), caveShading());
					slice.pairValid = true;
					slice.pairLayer = slice.layer;
				}
				System.arraycopy(slice.dayColors, 0, dayOut, 0, length);
				System.arraycopy(slice.nightColors, 0, nightOut, 0, length);
				return true;
			}
		}
		int storageKey = LayerSelector.storageLayer(layer);
		SurfaceSample sample = surfaceSample(chunkX, chunkZ, storageKey);
		if (sample == null) {
			return false;
		}
		if (sample.dayColors == null) {
			int band = sampleBand(storageKey);
			sample.dayColors = new int[ChunkRecord.COLUMNS];
			sample.nightColors = new int[ChunkRecord.COLUMNS];
			sample.record.toColors(REFERENCE_Y, SKY_DARKEN_DAY, sample.dayColors, sample.ceiling, band);
			sample.record.toColors(REFERENCE_Y, SKY_DARKEN_NIGHT, sample.nightColors, sample.ceiling, band);
		}
		System.arraycopy(sample.dayColors, 0, dayOut, 0, length);
		System.arraycopy(sample.nightColors, 0, nightOut, 0, length);
		return true;
	}

	@Override
	public boolean isPending(int chunkX, int chunkZ) {
		return prefetchQueued.contains(ChunkColorCache.key(chunkX, chunkZ, LayerSelector.storageLayer(layer)));
	}

	public boolean isKnownEmpty(int chunkX, int chunkZ) {
		long key = ChunkColorCache.key(chunkX, chunkZ, LayerSelector.storageLayer(layer));
		if (prefetchMissing.contains(key)) {
			return true;
		}
		if (prefetchUnready.containsKey(key)) {
			return false;
		}
		if (storage == null || !storage.isKnownAbsent(chunkX, chunkZ, LayerSelector.storageLayer(layer))) {
			return false;
		}
		String dimension = dataDimension();
		return dimension == null || !WorldSaveChunks.hasRegion(minecraft, dimension, chunkX, chunkZ);
	}

	public static final int NO_HEIGHT = Integer.MIN_VALUE;

	public int cachedSurfaceHeight(int chunkX, int chunkZ, int localX, int localZ) {
		SurfaceSample sample = surfaceSample(chunkX, chunkZ, LayerSelector.SURFACE);
		if (sample == null) {
			return NO_HEIGHT;
		}
		int index = localZ * SinanConstants.CHUNK_SIZE + localX;
		if (sample.record.isNoData(index)) {
			return NO_HEIGHT;
		}
		return sample.record.height(index) + 1;
	}

	@Override
	public int[] colorsForChunk(int chunkX, int chunkZ) {
		syncPerformanceSettings();
		long now = System.nanoTime();
		expireStalePrefetchMissing(now);
		if (now >= nextPumpNanos && (!prefetchReady.isEmpty() || samplePool.hasPending())) {
			nextPumpNanos = now + PUMP_INTERVAL_NANOS;
			pumpPrefetch();
		}
		LevelChunk chunk = loadedChunk(chunkX, chunkZ);
		int storageKey = LayerSelector.storageLayer(layer);
		ClientLevel level = minecraft.level;

		if (chunk != null && level != null && LayerSelector.isCave(layer)) {
			CaveSlice slice = caveSlice(chunkX, chunkZ);
			if (slice.layer != layer && sliceSpent()) {
				return null;
			}
			builtThisPass++;
			int[] colors = caveColorsForChunk(level, chunkX, chunkZ, layer);
			persist(chunkX, chunkZ, storageKey, slice.record);
			return colors;
		}

		SurfaceSample sample = surfaceSample(chunkX, chunkZ, storageKey);
		if (sample != null) {
			return sample.colors(passSkyDarken, sampleBand(storageKey));
		}
		if (level == null) {
			return null;
		}

		if (chunk == null) {
			boolean foreign = foreignView();
			String regionDimension = dataDimension();
			if (storage != null && storage.isKnownAbsent(chunkX, chunkZ, storageKey)
					&& (regionDimension == null
							|| !WorldSaveChunks.hasRegion(minecraft, regionDimension, chunkX, chunkZ))) {
				return null;
			}
			if (sliceSpent()) {
				return null;
			}
			if (foreign) {
				int[] own = loadOwnCache(chunkX, chunkZ, storageKey);
				if (own != null) {
					return own;
				}
				enqueuePrefetch(chunkX, chunkZ, storageKey);
				return null;
			}
			long key = ChunkColorCache.key(chunkX, chunkZ, storageKey);
			if (prefetchMissing.contains(key)) {
				return null;
			}
			if (prefetchQueued.contains(key)) {
				return null;
			}
			enqueuePrefetch(chunkX, chunkZ, storageKey);
			return null;
		}

		if (sliceSpent()) {
			return null;
		}
		builtThisPass++;

		ChunkRecord record = sampleSurface(level, chunkX, chunkZ);
		persist(chunkX, chunkZ, storageKey, record);
		return rememberSurfaceSample(chunkX, chunkZ, storageKey, record)
				.colors(passSkyDarken, sampleBand(storageKey));
	}

	private int sampleBand(int layer) {
		return LayerSelector.isCave(layer) ? caveShading() : Integer.MIN_VALUE;
	}

	private SurfaceSample surfaceSample(int chunkX, int chunkZ, int layer) {
		SurfaceSample sample = surfaceSamples.getAndMoveToLast(ChunkColorCache.key(chunkX, chunkZ, layer));
		if (sample == null && LayerSelector.isCave(layer)) {
			sample = surfaceSamples.getAndMoveToLast(
					ChunkColorCache.key(chunkX, chunkZ, LayerSelector.storageLayer(layer)));
		}
		return sample;
	}

	private SurfaceSample rememberSurfaceSample(int chunkX, int chunkZ, int layerY, ChunkRecord record) {
		SurfaceSample sample = new SurfaceSample(record, viewDimensionHasCeiling());
		surfaceSamples.putAndMoveToLast(ChunkColorCache.key(chunkX, chunkZ, layerY), sample);
		while (surfaceSamples.size() > MAX_SURFACE_SAMPLES) {
			surfaceSamples.removeFirst();
		}
		return sample;
	}

	public Set<Long> drainChangedChunks() {
		if (changedChunks.isEmpty()) {
			return Set.of();
		}
		Set<Long> drained = new HashSet<>(changedChunks);
		changedChunks.clear();
		return drained;
	}

	public Set<Long> drainArrivedChunks() {
		if (arrivedChunks.isEmpty()) {
			return Set.of();
		}
		Set<Long> drained = new HashSet<>(arrivedChunks);
		arrivedChunks.clear();
		return drained;
	}

	private void markChanged(int chunkX, int chunkZ) {
		changedChunks.add((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
		refreshSawChange = true;
	}

	private void markArrived(int chunkX, int chunkZ) {
		arrivedChunks.add((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
	}

	public static void recordBlockChange(int chunkX, int chunkZ) {
		ClientChunkColorProvider provider = active;
		if (provider != null) {
			provider.pendingBlockChanges.add((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
		}
	}

	public void refreshLoadedChunks(long nowNanos) {
		if (refreshFrameSerial == frameSerial) {
			return;
		}
		refreshFrameSerial = frameSerial;
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null || foreignView()) {
			return;
		}
		refreshSkyDarken();
		refreshBlockChanges();
		refreshNear(nowNanos);
		if (nowNanos - lastRefreshNanos < refreshIntervalNanos) {
			return;
		}

		int radius = Math.max(REFRESH_RADIUS_FALLBACK, minecraft.options.getEffectiveRenderDistance());
		int side = radius * 2 + 1;
		int baseX = CoordinateSpaces.blockToChunk(player.getBlockX()) - radius;
		int baseZ = CoordinateSpaces.blockToChunk(player.getBlockZ()) - radius;
		if (refreshSweep == null || refreshSweepSide != side) {
			refreshSweep = new CenterOutSweep(side, side, radius, radius);
			refreshSweepSide = side;
			refreshBaseChunkX = baseX;
			refreshBaseChunkZ = baseZ;
		} else if (baseX != refreshBaseChunkX || baseZ != refreshBaseChunkZ) {
			refreshBaseChunkX = baseX;
			refreshBaseChunkZ = baseZ;
			refreshSweep.reset();
		}

		long deadline = System.nanoTime() + REFRESH_BUDGET_NANOS;
		while (refreshSweep.hasNext()) {
			refreshChunkIfChanged(baseX + refreshSweep.x(), baseZ + refreshSweep.y());
			refreshSweep.advance();
			if (System.nanoTime() >= deadline) {
				return;
			}
		}
		lastRefreshNanos = nowNanos;
		refreshSweep.reset();
		if (refreshSawChange) {
			refreshSawChange = false;
			refreshIntervalNanos = REFRESH_INTERVAL_NANOS;
		} else {
			refreshIntervalNanos = Math.min(refreshIntervalNanos * 2, REFRESH_IDLE_MAX_NANOS);
		}
	}

	private void refreshBlockChanges() {
		if (pendingBlockChanges.isEmpty()) {
			return;
		}
		long deadline = System.nanoTime() + BLOCK_CHANGE_BUDGET_NANOS;
		for (Iterator<Long> iterator = pendingBlockChanges.iterator(); iterator.hasNext(); ) {
			long packed = iterator.next();
			iterator.remove();
			refreshChunkIfChanged((int) (packed >> 32), (int) (long) packed);
			if (System.nanoTime() >= deadline) {
				return;
			}
		}
	}

	private void refreshNear(long nowNanos) {
		LocalPlayer player = minecraft.player;
		if (player == null) {
			return;
		}
		int centerX = CoordinateSpaces.blockToChunk(player.getBlockX());
		int centerZ = CoordinateSpaces.blockToChunk(player.getBlockZ());
		int side = NEAR_RADIUS * 2 + 1;
		if (nearSweep == null || centerX != nearCenterChunkX || centerZ != nearCenterChunkZ) {
			nearCenterChunkX = centerX;
			nearCenterChunkZ = centerZ;
			nearSweep = new CenterOutSweep(side, side, NEAR_RADIUS, NEAR_RADIUS);
			nearRunning = true;
		}
		if (!nearRunning) {
			if (nowNanos < nearNextNanos) {
				return;
			}
			nearRunning = true;
			nearSweep.reset();
		}
		long deadline = System.nanoTime() + NEAR_BUDGET_NANOS;
		while (nearSweep.hasNext()) {
			refreshChunkIfChanged(centerX + nearSweep.x(), centerZ + nearSweep.y());
			nearSweep.advance();
			if (System.nanoTime() >= deadline) {
				return;
			}
		}
		nearRunning = false;
		nearNextNanos = nowNanos + NEAR_REFRESH_INTERVAL_NANOS;
	}

	private static final int MAX_NEW_CHUNKS_PER_SECOND = 256;

	private long lastNewChunkNanos;
	private int newChunksThisSecond;

	private void refreshChunkIfChanged(int chunkX, int chunkZ) {
		ClientLevel level = minecraft.level;
		if (level == null || loadedChunk(chunkX, chunkZ) == null) {
			return;
		}
		if (LayerSelector.isCave(layer)) {
			refreshCaveChunk(level, chunkX, chunkZ);
			return;
		}
		SurfaceSample previous = surfaceSample(chunkX, chunkZ, layer);
		if (previous == null) {
			long nowNanos = System.nanoTime();
			if (nowNanos - lastNewChunkNanos >= 1_000_000_000L) {
				lastNewChunkNanos = nowNanos;
				newChunksThisSecond = 0;
			}
			if (newChunksThisSecond >= MAX_NEW_CHUNKS_PER_SECOND) {
				return;
			}
			newChunksThisSecond++;
			ChunkRecord fresh = sampleSurface(level, chunkX, chunkZ);
			persist(chunkX, chunkZ, layer, fresh);
			rememberSurfaceSample(chunkX, chunkZ, layer, fresh);
			refreshSawChange = true;
			markArrived(chunkX, chunkZ);
			return;
		}
		ChunkRecord record = sampleSurface(level, chunkX, chunkZ);
		boolean changed = !previous.record.sameContent(record);
		rememberSurfaceSample(chunkX, chunkZ, layer, record);
		if (!changed) {
			return;
		}
		persistAgain(chunkX, chunkZ, LayerSelector.storageLayer(layer), record);
		markChanged(chunkX, chunkZ);
	}

	private void refreshCaveChunk(ClientLevel level, int chunkX, int chunkZ) {
		CaveSlice slice = caveSlices.getAndMoveToLast((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
		if (slice == null || slice.layer == Integer.MIN_VALUE) {
			return;
		}
		int[] before = slice.record.toColors(REFERENCE_Y, 0);
		Arrays.fill(slice.validLow, Short.MAX_VALUE);
		Arrays.fill(slice.validHigh, Short.MIN_VALUE);
		slice.layer = Integer.MIN_VALUE;
		caveColorsForChunk(level, chunkX, chunkZ, layer);
		if (Arrays.equals(before, slice.record.toColors(REFERENCE_Y, 0))) {
			return;
		}
		persistAgain(chunkX, chunkZ, LayerSelector.storageLayer(layer), slice.record);
		markChanged(chunkX, chunkZ);
	}

	public int resolveLayer(LayerMode mode) {
		long now = System.nanoTime();
		ClientLevel level = minecraft.level;
		if (level != layerLevel) {
			layerLevel = level;
			viewLayer = UNSET_LAYER;
			liveCaveTop = LayerSelector.SURFACE;
			pendingLayer = UNSET_LAYER;
			caveDisplayFilter.reset();
		}
		int wanted = wantedLayer(mode);
		int wantedKey = LayerSelector.cacheLayer(wanted);
		if (viewLayer == UNSET_LAYER) {
			viewLayer = wantedKey;
			liveCaveTop = wanted;
			return displayLayer();
		}
		if (atCeilingRoof() || (mode == LayerMode.AUTO && !foreignView() && viewDimensionHasCeiling()
				&& !LayerSelector.isSameKind(viewLayer, wantedKey))) {
			viewLayer = wantedKey;
			liveCaveTop = wanted;
			pendingLayer = UNSET_LAYER;
			caveDisplayFilter.reset();
			return displayLayer();
		}
		if (underwater(minecraft.player)) {
			pendingLayer = UNSET_LAYER;
			caveDisplayFilter.reset();
			return displayLayer();
		}
		if (LayerSelector.isSameKind(viewLayer, wantedKey)) {
			viewLayer = wantedKey;
			pendingLayer = UNSET_LAYER;
			if (LayerSelector.isCave(wantedKey)) {
				liveCaveTop = caveDisplayFilter.settle(liveCaveTop, wanted, now);
			}
			return displayLayer();
		}
		if (wantedKey != pendingLayer) {
			pendingLayer = wantedKey;
			pendingLayerSinceNanos = now;
			return displayLayer();
		}
		if (now - pendingLayerSinceNanos < KIND_SWITCH_DELAY_NANOS) {
			return displayLayer();
		}
		viewLayer = wantedKey;
		liveCaveTop = wanted;
		caveDisplayFilter.reset();
		pendingLayer = UNSET_LAYER;
		return displayLayer();
	}

	private int displayLayer() {
		return LayerSelector.isCave(viewLayer) ? liveCaveTop : LayerSelector.SURFACE;
	}

	private static final long KIND_SWITCH_DELAY_NANOS = 900_000_000L;

	private static final int UNSET_LAYER = Integer.MAX_VALUE;

	private int viewLayer = UNSET_LAYER;

	private int liveCaveTop = LayerSelector.SURFACE;

	private final LayerSelector.CaveDisplayFilter caveDisplayFilter = new LayerSelector.CaveDisplayFilter();

	private ClientLevel layerLevel;

	private int pendingLayer = UNSET_LAYER;
	private long pendingLayerSinceNanos;

	private int wantedLayer(LayerMode mode) {
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null) {
			return LayerSelector.SURFACE;
		}
		int caveTop = LayerSelector.caveStart(player.getBlockY());
		if (mode != LayerMode.SURFACE && viewDimensionHasCeiling() && !foreignView()) {
			if (atCeilingRoof()) {
				return caveTop;
			}
			boolean nearRoof = player.getBlockY() >= ceilingRoofY() - CEILING_SURFACE_MARGIN;
			if (mode == LayerMode.CAVE) {
				return nearRoof ? LayerSelector.SURFACE : caveTop;
			}
			return underRoof() && !nearRoof ? caveTop : LayerSelector.SURFACE;
		}
		int surfaceHeight = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
				player.getBlockX(), player.getBlockZ()) - 1;
		return LayerSelector.resolve(mode, player.getY(), surfaceHeight, caveTop);
	}

	private int ceilingRoofY() {
		return minecraft.level.getHeight(Heightmap.Types.WORLD_SURFACE,
				minecraft.player.getBlockX(), minecraft.player.getBlockZ()) - 1;
	}

	private boolean atCeilingRoof() {
		if (!viewDimensionHasCeiling() || minecraft.player == null || minecraft.level == null) {
			return false;
		}
		return minecraft.player.getBlockY() >= ceilingRoofY() - CEILING_ROOF_DEPTH;
	}

	private static final int CEILING_ROOF_DEPTH = 4;

	private static final int CEILING_SURFACE_MARGIN = 10;

	private static final int ROOF_CHECK_RADIUS = 2;

	private static final long ROOF_CACHE_NANOS = 150_000_000L;

	private boolean roofKnown;
	private boolean roofCovered;
	private int roofX = Integer.MIN_VALUE;
	private int roofY;
	private int roofZ;
	private long roofCheckedNanos;

	private boolean underRoof() {
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null) {
			return false;
		}
		long now = System.nanoTime();
		int blockX = player.getBlockX();
		int blockY = player.getBlockY();
		int blockZ = player.getBlockZ();
		if (roofKnown && blockX == roofX && blockY == roofY && blockZ == roofZ
				&& now - roofCheckedNanos < ROOF_CACHE_NANOS) {
			return roofCovered;
		}
		roofKnown = true;
		roofX = blockX;
		roofY = blockY;
		roofZ = blockZ;
		roofCheckedNanos = now;
		roofCovered = roofCovered(level, blockX, blockY, blockZ);
		return roofCovered;
	}

	private boolean roofCovered(ClientLevel level, int centerX, int playerY, int centerZ) {
		int eyeY = playerY + 1;
		int maxY = level.getMaxY() - 1;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int ring = 0; ring <= ROOF_CHECK_RADIUS; ring++) {
			for (int dx = -ring; dx <= ring; dx++) {
				for (int dz = -ring; dz <= ring; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
						continue;
					}
					int x = centerX + dx;
					int z = centerZ + dz;
					LevelChunk chunk = loadedChunk(x >> 4, z >> 4);
					if (chunk == null) {
						continue;
					}
					if (level.getBrightness(LightLayer.SKY, pos.set(x, eyeY, z)) >= 15) {
						return false;
					}
					int top = Math.min(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, maxY);
					if (!hasCeilingAbove(chunk, pos, x, eyeY, z, top)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	private static boolean hasCeilingAbove(LevelChunk chunk, BlockPos.MutableBlockPos pos,
			int x, int eyeY, int z, int top) {
		for (int y = eyeY; y <= top; y++) {
			if (blocksRoof(chunk.getBlockState(pos.set(x, y, z)))) {
				return true;
			}
		}
		return false;
	}

	private static boolean blocksRoof(BlockState state) {
		return !state.isAir() && !state.liquid() && !state.is(BlockTags.LEAVES)
				&& !isSurfaceDecoration(state);
	}

	private int caveShading() {
		return viewDimensionHasCeiling() ? ChunkRecord.BLOCK_LIGHT_BAND : Integer.MIN_VALUE;
	}

	private static boolean underwater(LocalPlayer player) {
		return player != null && player.isEyeInFluid(FluidTags.WATER);
	}

	private LevelChunk loadedChunk(int chunkX, int chunkZ) {
		ClientLevel level = minecraft.level;
		if (level == null || foreignView()) {
			return null;
		}
		return level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
	}

	private static LevelChunkSection sectionOf(LevelChunk chunk, int y) {
		if (chunk == null) {
			return null;
		}
		LevelChunkSection[] sections = chunk.getSections();
		int index = chunk.getSectionIndex(y);
		return index < 0 || index >= sections.length ? null : sections[index];
	}


	private final ThreadPoolExecutor prefetcher;

	private final SamplePool samplePool;

	private final MinimapSettings settings;

	private final LongOpenHashSet prefetchQueued = new LongOpenHashSet();

	private final LongOpenHashSet prefetchMissing = new LongOpenHashSet();

	private final Long2LongOpenHashMap prefetchUnready = new Long2LongOpenHashMap();

	private static final int MAX_UNREADY = 16384;

	private static final long UNREADY_RETRY_NANOS = 500_000_000L;

	private final ConcurrentLinkedQueue<Prefetched> prefetchReady = new ConcurrentLinkedQueue<>();

	private static final int MAX_PREFETCH_QUEUE = 768;


	private static final int MAX_CAVE_SCAN_PER_PUMP = 32;

	public boolean prefetchHasRoom() {
		return prefetchQueued.size() < MAX_PREFETCH_QUEUE * 3 / 4;
	}

	private static final long PUMP_INTERVAL_NANOS = 8_000_000L;

	private long nextPumpNanos;

	private record Prefetched(long key, int generation, int chunkX, int chunkZ, int layer,
			WorldSaveChunks.ChunkRead read, ChunkRecord own) {
	}

	private int prefetchGeneration;

	private int[] loadOwnCache(int chunkX, int chunkZ, int layer) {
		if (storage == null) {
			return null;
		}
		ChunkRecord record = storage.load(chunkX, chunkZ, layer);
		if (record == null) {
			return null;
		}
		SurfaceSample sample = rememberSurfaceSample(chunkX, chunkZ, layer, record);
		return sample.colors(passSkyDarken, sampleBand(layer));
	}

	private void persist(int chunkX, int chunkZ, int layer, ChunkRecord record) {
		if (storage == null) {
			return;
		}
		if (foreignView()) {
			logBlockedForeignWrite();
			return;
		}
		storage.save(chunkX, chunkZ, layer, record);
	}

	private void persistAgain(int chunkX, int chunkZ, int layer, ChunkRecord record) {
		if (storage == null) {
			return;
		}
		if (foreignView()) {
			logBlockedForeignWrite();
			return;
		}
		storage.resave(chunkX, chunkZ, layer, record);
	}

	private boolean foreignWriteLogged;

	private void logBlockedForeignWrite() {
		if (!foreignWriteLogged) {
			foreignWriteLogged = true;
			LOGGER.info("拦下一次跨维度地图落盘 | 数据来源 {} | 正在查看 {}",
					minecraft.level == null ? "-" : minecraft.level.dimension().identifier(),
					viewDimension);
		}
	}

	private void enqueuePrefetch(int chunkX, int chunkZ, int layer) {
		long key = ChunkColorCache.key(chunkX, chunkZ, layer);
		if (prefetchMissing.contains(key)) {
			return;
		}
		if (prefetchQueued.size() >= MAX_PREFETCH_QUEUE) {
			return;
		}
		if (prefetchUnready.containsKey(key)) {
			if (System.nanoTime() < prefetchUnready.get(key)) {
				return;
			}
			prefetchUnready.remove(key);
		}
		String dimension = dataDimension();
		Path regionDir = dimension == null ? null : WorldSaveChunks.regionDirectory(minecraft, dimension);
		Path region = regionDir == null ? null : WorldSaveChunks.regionFileIn(regionDir, chunkX, chunkZ);
		WorldSaveChunks.reportPath(region);
		if (!prefetchQueued.add(key)) {
			return;
		}
		int generation = prefetchGeneration;
		MapStorage storageAtQueue = storage;
		prefetcher.execute(() -> {
			ChunkRecord own = null;
			if (storageAtQueue != null) {
				try {
					own = storageAtQueue.load(chunkX, chunkZ, layer);
				} catch (RuntimeException e) {
					own = null;
				}
			}
			WorldSaveChunks.ChunkRead read = own != null || region == null
					? null : WorldSaveChunks.readTag(region, chunkX, chunkZ);
			prefetchReady.add(new Prefetched(key, generation, chunkX, chunkZ, layer, read, own));
		});
	}

	private static final long MISSING_TTL_NANOS = 30_000_000_000L;

	private long missingClearedAtNanos;

	private void expireStalePrefetchMissing(long nowNanos) {
		if (nowNanos - missingClearedAtNanos >= MISSING_TTL_NANOS) {
			missingClearedAtNanos = nowNanos;
			prefetchMissing.clear();
		}
	}

	private void pumpPrefetch() {
		long nowNanos = System.nanoTime();
		expireStalePrefetchMissing(nowNanos);
		long applyDeadline = nowNanos + settings.effectiveApplyBudgetNanos();
		List<Prefetched> caveBatch = new ArrayList<>();
		for (int applied = 0; applied < settings.effectiveAppliedPerFrame(); applied++) {
			if (applied > 0 && System.nanoTime() >= applyDeadline) {
				break;
			}
			Prefetched done = prefetchReady.poll();
			if (done == null) {
				break;
			}
			if (done.generation() != prefetchGeneration) {
				prefetchQueued.remove(done.key());
				continue;
			}
			if (surfaceSample(done.chunkX(), done.chunkZ(), done.layer()) != null) {
				prefetchQueued.remove(done.key());
				continue;
			}
			if (done.own() != null) {
				prefetchQueued.remove(done.key());
				rememberSurfaceSample(done.chunkX(), done.chunkZ(), done.layer(), done.own());
				markArrived(done.chunkX(), done.chunkZ());
				continue;
			}
			if (done.read() == null || done.read().tag() == null) {
				prefetchQueued.remove(done.key());
				if (done.read() != null && done.read().retryLater()) {
					if (prefetchUnready.size() >= MAX_UNREADY) {
						prefetchUnready.clear();
					}
					prefetchUnready.put(done.key(), System.nanoTime() + UNREADY_RETRY_NANOS);
					continue;
				}
				prefetchMissing.add(done.key());
				continue;
			}
			WorldSaveChunks.rememberBiomeSections(done.read().tag(), done.chunkX(), done.chunkZ(),
					minecraft.level, dataDimension());
			if (LayerSelector.isCave(done.layer())) {
				if (caveBatch.size() < MAX_CAVE_SCAN_PER_PUMP) {
					caveBatch.add(done);
				} else {
					prefetchQueued.remove(done.key());
				}
				continue;
			}
			prefetchQueued.remove(done.key());
			applyRecord(done, WorldSaveChunks.makeRecord(done.layer(), done.read().tag(),
					done.chunkX(), done.chunkZ(), this, done.read().lightMissing(),
					viewDimensionHasCeiling()));
		}
		if (!caveBatch.isEmpty()) {
			applyCaveBatch(caveBatch);
		}
		samplePool.drainCompleted(prefetchGeneration);
	}

	private void applyCaveBatch(List<Prefetched> batch) {
		int generation = prefetchGeneration;
		for (Prefetched done : batch) {
			WorldSaveChunks.CaveColumn[][] slot = new WorldSaveChunks.CaveColumn[1][];
			boolean queued = samplePool.submit(generation,
					() -> {
						long statT0 = STATS_ENABLED ? System.nanoTime() : 0L;
						try {
							slot[0] = WorldSaveChunks.scanCaveColumns(
									done.read().tag(), done.chunkX(), done.chunkZ(), done.layer(), this);
						} finally {
							if (STATS_ENABLED) {
								stats.recordCaveBackground(System.nanoTime() - statT0);
							}
						}
					},
					() -> {
						prefetchQueued.remove(done.key());
						WorldSaveChunks.CaveColumn[] columns = slot[0];
						applyRecord(done, columns == null ? null
								: WorldSaveChunks.makeCaveRecord(columns, done.chunkX(), done.chunkZ(), this));
					});
			if (!queued) {
				prefetchQueued.remove(done.key());
			}
		}
	}

	private void applyRecord(Prefetched done, ChunkRecord record) {
		if (record == null) {
			prefetchMissing.add(done.key());
			return;
		}
		persist(done.chunkX(), done.chunkZ(), done.layer(), record);
		rememberSurfaceSample(done.chunkX(), done.chunkZ(), done.layer(), record);
		markArrived(done.chunkX(), done.chunkZ());
	}

	@Override
	public int rgb(BlockState state, int worldX, int worldY, int worldZ) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(worldX, worldY, worldZ);
		return baseColorOf(biomeTints, minecraft.getBlockColors(), state, pos);
	}

	@Override
	public boolean isLayered(BlockState state) {
		return isLayeredBlock(state);
	}

	@Override
	public boolean shouldIgnore(BlockState state) {
		return isSurfaceDecoration(state);
	}

	@Override
	public boolean isWater(BlockState state) {
		return isWaterBlock(state);
	}

	@Override
	public int caveScanDepth() {
		return viewDimensionHasCeiling() ? SurfaceShading.CEILING_CAVE_BAND : LayerSelector.CAVE_SCAN_DEPTH;
	}

	@Override
	public int layered(int bedRgb, BlockState layerState, int worldX, int worldY, int worldZ, int depth) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(worldX, worldY, worldZ);
		boolean water = isWaterBlock(layerState);
		int layerRgb = baseColorOf(biomeTints, minecraft.getBlockColors(), layerState, pos);
		int tint = water ? scaleChannels(layerRgb, 1.0 - depthDim(depth)) : layerRgb;
		double opacity = water ? WATER_OPACITY : ICE_OPACITY;
		return mix(bedRgb, tint, opacity);
	}

	@Override
	public int coveredRgb(BlockState bedState, int worldX, int worldY, int worldZ) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(worldX, worldY, worldZ);
		return baseColorOf(biomeTints, minecraft.getBlockColors(), bedState, pos, false);
	}

	public void invalidateBiomeTints(ClientLevel level, int chunkX, int chunkZ) {
		biomeTints.invalidate(level, chunkX, chunkZ);
	}

	private int terrainTopBelowCeiling(LevelChunk chunk, ClientLevel level,
			int worldX, int worldZ, int topY, int minY) {
		BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
		int y = Math.min(topY, level.getMaxY() - 1);
		while (y > minY) {
			probe.set(worldX, y, worldZ);
			BlockState state = chunk != null ? chunk.getBlockState(probe) : level.getBlockState(probe);
			if (state.isAir()) {
				break;
			}
			y--;
		}
		while (y > minY) {
			LevelChunkSection section = sectionOf(chunk, y);
			if (section != null && section.hasOnlyAir()) {
				y = ((y >> 4) << 4) - 1;
				continue;
			}
			probe.set(worldX, y, worldZ);
			BlockState state = chunk != null ? chunk.getBlockState(probe) : level.getBlockState(probe);
			if (!state.isAir() && !isSurfaceDecoration(state)) {
				return y;
			}
			y--;
		}
		return minY;
	}

	public boolean viewDimensionHasCeiling() {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return false;
		}
		String dimension = dataDimension();
		if (dimension == null) {
			return false;
		}
		if (dimension.equals(level.dimension().identifier().toString())) {
			return level.dimensionType().hasCeiling();
		}
		return Dimensions.NETHER.equals(dimension);
	}

	private ChunkRecord sampleSurface(ClientLevel level, int chunkX, int chunkZ) {
		long statT0 = STATS_ENABLED ? System.nanoTime() : 0L;
		ChunkRecord record = new ChunkRecord();
		BlockColors blockColors = minecraft.getBlockColors();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos lightPos = new BlockPos.MutableBlockPos();

		int baseX = chunkX * SinanConstants.CHUNK_SIZE;
		int baseZ = chunkZ * SinanConstants.CHUNK_SIZE;

		LevelChunk chunk = loadedChunk(chunkX, chunkZ);
		int minY = level.getMinY();

		int maxSkyLight = 0;

		boolean ceiling = viewDimensionHasCeiling();

		for (int localZ = 0; localZ < SinanConstants.CHUNK_SIZE; localZ++) {
			for (int localX = 0; localX < SinanConstants.CHUNK_SIZE; localX++) {
				int worldX = baseX + localX;
				int worldZ = baseZ + localZ;

				int startY = level.getHeight(Heightmap.Types.WORLD_SURFACE, worldX, worldZ) - 1;
				if (ceiling) {
					startY = terrainTopBelowCeiling(chunk, level, worldX, worldZ, startY, minY);
				}
				int colorY = startY;
				int index = localZ * SinanConstants.CHUNK_SIZE + localX;
				pos.set(worldX, Math.max(colorY, minY), worldZ);
				BlockState state = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
				while (colorY > minY && startY - colorY < SURFACE_LOOK_DOWN
						&& (state.isAir() || isSurfaceDecoration(state))) {
					colorY--;
					pos.set(worldX, colorY, worldZ);
					state = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
				}
				if (state.isAir()) {
					record.setNoData(index);
					continue;
				}

				int shadingY = state.blocksMotion() || !state.getFluidState().isEmpty()
						? colorY
						: level.getHeight(Heightmap.Types.MOTION_BLOCKING, worldX, worldZ) - 1;

				int rgb;
				boolean layered = isLayeredBlock(state);
				boolean flatSheet = layered && isWaterBlock(state);
				if (layered) {
					long sample = layeredSample(level, chunk, blockColors, worldX, worldZ, colorY, state, pos);
					rgb = (int) sample;
					if (flatSheet) {
						shadingY = (int) (sample >> 32);
					}
				} else {
					rgb = baseColorOf(biomeTints, blockColors, state, pos);
				}

				lightPos.set(worldX, colorY + 1, worldZ);
				int skyLight = level.getBrightness(LightLayer.SKY, lightPos);
				record.setColumn(index, rgb, shadingY, skyLight,
						level.getBrightness(LightLayer.BLOCK, lightPos));
				if (skyLight > maxSkyLight) {
					maxSkyLight = skyLight;
				}
				record.setFlatSheet(index, flatSheet);
				record.setEmissive(index, state.getLightEmission() > 0);
				record.setGlowNormalized(index, state.is(Blocks.LAVA));
			}
		}
		if (maxSkyLight == 0) {
			for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
				if (record.isNoData(index)) {
					continue;
				}
				record.setColumn(index, record.rgb(index), record.height(index), 15, record.blockLight(index));
			}
		}
		if (STATS_ENABLED) {
			stats.recordSurfaceSample(System.nanoTime() - statT0);
		}
		return record;
	}

	private long layeredSample(ClientLevel level, LevelChunk chunk, BlockColors blockColors,
			int worldX, int worldZ, int surfaceY, BlockState surfaceState, BlockPos surfacePos) {
		long statT0 = STATS_ENABLED ? System.nanoTime() : 0L;
		long value = layeredSampleValue(level, chunk, blockColors, worldX, worldZ, surfaceY, surfaceState, surfacePos);
		if (STATS_ENABLED) {
			stats.recordLayered(System.nanoTime() - statT0);
		}
		return value;
	}

	private long layeredSampleValue(ClientLevel level, LevelChunk chunk, BlockColors blockColors,
			int worldX, int worldZ, int surfaceY, BlockState surfaceState, BlockPos surfacePos) {
		int layer = baseColorOf(biomeTints, blockColors, surfaceState, surfacePos);
		boolean water = isWaterBlock(surfaceState);
		double opacity = water ? WATER_OPACITY : ICE_OPACITY;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int minY = level.getMinY();
		for (int y = surfaceY - 1; y >= minY; y--) {
			pos.set(worldX, y, worldZ);
			BlockState state = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
			if (state.isAir() || isLayeredBlock(state)) {
				continue;
			}
			int bed = water && state.getLightEmission() > 0
					? baseColorOf(biomeTints, blockColors, state, pos, false)
					: baseColorOf(biomeTints, blockColors, state, pos);
			int tint = water
					? scaleChannels(layer, 1.0 - depthDim(surfaceY - y))
					: layer;
			return (long) y << 32 | mix(bed, tint, opacity) & 0xFFFFFFFFL;
		}
		return (long) surfaceY << 32 | layer & 0xFFFFFFFFL;
	}

	private static double depthDim(int depth) {
		return Math.min(MAX_DEPTH_DIM, Math.max(0, depth) * DEPTH_DIM_PER_BLOCK);
	}

	private static int scaleChannels(int rgb, double factor) {
		int r = Math.clamp((int) (((rgb >> 16) & 0xFF) * factor), 0, 255);
		int g = Math.clamp((int) (((rgb >> 8) & 0xFF) * factor), 0, 255);
		int b = Math.clamp((int) ((rgb & 0xFF) * factor), 0, 255);
		return r << 16 | g << 8 | b;
	}

	private static boolean isLayeredBlock(BlockState state) {
		return isWaterBlock(state) || state.is(Blocks.ICE);
	}

	private static boolean isWaterBlock(BlockState state) {
		return state.is(Blocks.WATER);
	}

	private static final int SURFACE_LOOK_DOWN = 48;

	private static final Map<BlockState, Boolean> SURFACE_DECORATION = new ConcurrentHashMap<>();

	public static boolean isSurfaceDecoration(BlockState state) {
		Boolean cached = SURFACE_DECORATION.get(state);
		if (cached != null) {
			return cached;
		}
		boolean result = computeSurfaceDecoration(state);
		SURFACE_DECORATION.put(state, result);
		return result;
	}

	private static boolean computeSurfaceDecoration(BlockState state) {
		if (isLayeredBlock(state) || !state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES)) {
			return false;
		}
		return state.is(BlockTags.SAPLINGS)
				|| state.is(BlockTags.RAILS)
				|| state.is(Blocks.SHORT_GRASS)
				|| state.is(Blocks.TALL_GRASS)
				|| state.is(Blocks.GLASS)
				|| state.is(Blocks.GLASS_PANE)
				|| state.is(Blocks.TORCH)
				|| state.is(Blocks.WALL_TORCH)
				|| state.is(Blocks.SOUL_TORCH)
				|| state.is(Blocks.SOUL_WALL_TORCH)
				|| state.is(Blocks.REDSTONE_TORCH)
				|| state.is(Blocks.REDSTONE_WALL_TORCH)
				|| state.getRenderShape() == RenderShape.INVISIBLE;
	}

	private int[] caveColorsForChunk(ClientLevel level, int chunkX, int chunkZ, int layerY) {
		CaveSlice slice = caveSlice(chunkX, chunkZ);
		boolean rescanned = false;
		if (slice.layer != layerY) {
			for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
				if (slice.validLow[index] <= layerY && layerY <= slice.validHigh[index]) {
					continue;
				}
				scanCaveColumn(level, chunkX, chunkZ, index, layerY, slice);
				rescanned = true;
			}
			slice.layer = layerY;
			slice.refreshCoverage();
		}
		if (rescanned || slice.renderedEpoch != shadeEpoch) {
			slice.record.toColors(REFERENCE_Y, passSkyDarken, slice.colors,
					viewDimensionHasCeiling(), caveShading());
			slice.renderedEpoch = shadeEpoch;
		}
		if (rescanned) {
			slice.pairValid = false;
		}
		return slice.colors;
	}

	private void scanCaveColumn(ClientLevel level, int chunkX, int chunkZ, int index, int layerY, CaveSlice slice) {
		long statT0 = STATS_ENABLED ? System.nanoTime() : 0L;
		scanCaveColumnValue(level, chunkX, chunkZ, index, layerY, slice);
		if (STATS_ENABLED) {
			stats.recordCaveRealtime(System.nanoTime() - statT0);
		}
	}

	private void scanCaveColumnValue(ClientLevel level, int chunkX, int chunkZ, int index, int layerY, CaveSlice slice) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos lightPos = new BlockPos.MutableBlockPos();
		int worldX = chunkX * SinanConstants.CHUNK_SIZE + index % SinanConstants.CHUNK_SIZE;
		int worldZ = chunkZ * SinanConstants.CHUNK_SIZE + index / SinanConstants.CHUNK_SIZE;
		LevelChunk chunk = loadedChunk(chunkX, chunkZ);
		int minY = level.getMinY();
		int top = layerY + CAVE_TOLERANCE;
		int bottom = Math.max(minY, layerY - CAVE_TOLERANCE);

		for (int y = top; y >= bottom; y--) {
			pos.set(worldX, y, worldZ);
			if (!(chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos)).isAir()) {
				continue;
			}
			int floor = Integer.MIN_VALUE;
			int scanDepth = viewDimensionHasCeiling() ? SurfaceShading.CEILING_CAVE_BAND : CAVE_SCAN_DEPTH;
			int floorBottom = Math.max(minY, y - scanDepth);
			for (int below = y - 1; below >= floorBottom; ) {
				int sectionBottom = Math.max(floorBottom, (below >> 4) << 4);
				LevelChunkSection section = sectionOf(chunk, below);
				if (section != null && section.hasOnlyAir()) {
					below = sectionBottom - 1;
					continue;
				}
				for (int cell = below; cell >= sectionBottom; cell--) {
					pos.set(worldX, cell, worldZ);
					BlockState belowState = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
					if (!belowState.isAir() && !isSurfaceDecoration(belowState)) {
						floor = cell;
						break;
					}
				}
				if (floor != Integer.MIN_VALUE) {
					break;
				}
				below = sectionBottom - 1;
			}
			if (floor == Integer.MIN_VALUE) {
				slice.record.setNoData(index);
				slice.record.setFlatSheet(index, false);
				slice.record.setEmissive(index, false);
				setValidity(slice, index, y - CAVE_TOLERANCE, layerY);
				return;
			}
			int ceiling = y;
			int pocketTop = y;
			boolean inSolid = true;
			int ceilingTop = y + CAVE_CEILING_SCAN;
			for (int above = y + 1; above <= ceilingTop; ) {
				int sectionTop = Math.min(ceilingTop, (above >> 4) << 4 | 15);
				LevelChunkSection section = sectionOf(chunk, above);
				if (section != null && section.hasOnlyAir()) {
					pocketTop = sectionTop;
					inSolid = false;
					above = sectionTop + 1;
					continue;
				}
				boolean stop = false;
				for (int cell = above; cell <= sectionTop; cell++) {
					pos.set(worldX, cell, worldZ);
					boolean air = (chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos)).isAir();
					if (inSolid) {
						if (air) {
							inSolid = false;
							pocketTop = cell;
						} else {
							ceiling = cell;
						}
					} else if (air) {
						pocketTop = cell;
					} else {
						stop = true;
						break;
					}
				}
				if (stop) {
					break;
				}
				above = sectionTop + 1;
			}

			pos.set(worldX, floor, worldZ);
			BlockState state = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
			lightPos.set(worldX, floor + 1, worldZ);
			int rgb;
			int displayY = floor;
			boolean layered = isLayeredBlock(state);
			boolean flatSheet = layered && isWaterBlock(state);
			if (layered) {
				long sample = layeredSample(level, chunk, minecraft.getBlockColors(), worldX, worldZ, floor, state, pos);
				rgb = (int) sample;
				if (flatSheet) {
					displayY = (int) (sample >> 32);
				}
			} else {
				rgb = baseColorOf(biomeTints, minecraft.getBlockColors(), state, pos);
			}
			slice.record.setColumn(index,
					rgb,
					displayY,
					level.getBrightness(LightLayer.SKY, lightPos),
					level.getBrightness(LightLayer.BLOCK, lightPos));
			slice.record.setFlatSheet(index, flatSheet);
			slice.record.setEmissive(index, !layered && state.getLightEmission() > 0);
			slice.record.setGlowNormalized(index, !layered && state.is(Blocks.LAVA));
			setValidity(slice, index, floor + 1 - CAVE_TOLERANCE,
					Math.max(ceiling, pocketTop) - CAVE_TOLERANCE);
			return;
		}

		int solidLow = bottom;
		for (int y = bottom - 1; y >= bottom - CAVE_SOLID_SCAN && y >= minY; y--) {
			pos.set(worldX, y, worldZ);
			if ((chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos)).isAir()) {
				break;
			}
			solidLow = y;
		}
		int solidHigh = top;
		for (int y = top + 1; y <= top + CAVE_SOLID_SCAN; y++) {
			pos.set(worldX, y, worldZ);
			if ((chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos)).isAir()) {
				break;
			}
			solidHigh = y;
		}
		slice.record.setNoData(index);
		slice.record.setFlatSheet(index, false);
		slice.record.setEmissive(index, false);
		setValidity(slice, index, solidLow + CAVE_TOLERANCE, solidHigh - CAVE_TOLERANCE);
	}

	private static void setValidity(CaveSlice slice, int index, int low, int high) {
		slice.validLow[index] = (short) Math.clamp(low, Short.MIN_VALUE, Short.MAX_VALUE);
		slice.validHigh[index] = (short) Math.clamp(high, Short.MIN_VALUE, Short.MAX_VALUE);
	}

	public boolean caveSliceCovers(int chunkX, int chunkZ, int fromLayer, int toLayer) {
		CaveSlice slice = caveSlices.getAndMoveToLast((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL);
		if (slice == null) {
			return LayerSelector.storageLayer(fromLayer) == LayerSelector.storageLayer(toLayer);
		}
		int low = Math.min(fromLayer, toLayer);
		int high = Math.max(fromLayer, toLayer);
		return low >= slice.coversLow && high <= slice.coversHigh;
	}

	private CaveSlice caveSlice(int chunkX, int chunkZ) {
		long key = (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
		CaveSlice slice = caveSlices.getAndMoveToLast(key);
		if (slice != null) {
			return slice;
		}
		slice = new CaveSlice();
		caveSlices.putAndMoveToLast(key, slice);
		evictCaveSlices();
		return slice;
	}

	private void evictCaveSlices() {
		while (caveSlices.size() > MAX_CAVE_SLICES) {
			caveSlices.removeFirst();
		}
	}

	private int baseColorOf(BlockAndTintGetter level, BlockColors blockColors, BlockState state, BlockPos pos) {
		return baseColorOf(level, blockColors, state, pos, state.getLightEmission() > 0);
	}

	private int baseColorOf(BlockAndTintGetter level, BlockColors blockColors, BlockState state, BlockPos pos,
			boolean emissive) {
		if (state.is(Blocks.LAVA)) {
			return textureColors.lavaColor(minecraft);
		}
		int base = emissive ? textureColors.colorOf(minecraft, state) : textureColors.coveredColorOf(minecraft, state);
		if (state.is(BlockTags.FLOWERS)) {
			base = TextureAverage.saturate(base, TextureAverage.FLOWER_SATURATION);
		}
		if (state.is(Blocks.WATER)) {
			return multiply(base, BiomeColors.getAverageWaterColor(level, pos) & 0xFFFFFF);
		}
		List<BlockTintSource> tintSources = blockColors.getTintSources(state);
		if (tintSources.isEmpty()) {
			return base;
		}
		int tinted = tintSources.getFirst().colorInWorld(state, level, pos);
		if (tinted == -1) {
			return base;
		}
		return multiply(base, tinted & 0xFFFFFF);
	}

	private static int multiply(int first, int second) {
		int r = ((first >> 16) & 0xFF) * ((second >> 16) & 0xFF) / 255;
		int g = ((first >> 8) & 0xFF) * ((second >> 8) & 0xFF) / 255;
		int b = (first & 0xFF) * (second & 0xFF) / 255;
		return r << 16 | g << 8 | b;
	}

	private static int mix(int base, int overlay, double t) {
		double keep = 1.0 - Math.clamp(t, 0.0, 1.0);
		int r = (int) (((base >> 16) & 0xFF) * keep + ((overlay >> 16) & 0xFF) * (1.0 - keep));
		int g = (int) (((base >> 8) & 0xFF) * keep + ((overlay >> 8) & 0xFF) * (1.0 - keep));
		int b = (int) ((base & 0xFF) * keep + (overlay & 0xFF) * (1.0 - keep));
		return Math.clamp(r, 0, 255) << 16 | Math.clamp(g, 0, 255) << 8 | Math.clamp(b, 0, 255);
	}

	public void closeStorage() {
		storageLevel = null;
		prefetchGeneration++;
		prefetchQueued.clear();
		prefetchMissing.clear();
		prefetchReady.clear();
		if (storage != null) {
			storage.close();
			storage = null;
		}
	}

	private void ensureStorage() {
		ClientLevel level = minecraft.level;
		String dimension = viewDimension != null
				? viewDimension
				: (level == null ? null : level.dimension().identifier().toString());
		if (level == storageLevel && dimension != null && dimension.equals(storageDimension)) {
			return;
		}
		storageLevel = level;
		storageDimension = dimension;
		if (storage != null) {
			storage.close();
			storage = null;
		}
		if (level == null || dimension == null) {
			return;
		}
		Path root = MapStorage.currentRoot(minecraft);
		if (root == null) {
			return;
		}
		String dimensionKey = dimension.replace(':', '_').replace('/', '_');
		storage = MapStorage.open(root, dimensionKey);
		changedChunks.clear();
		pendingBlockChanges.clear();
		caveSlices.clear();
		surfaceSamples.clear();
		prefetchGeneration++;
		prefetchQueued.clear();
		prefetchMissing.clear();
		prefetchReady.clear();
		lastRefreshNanos = 0L;
		refreshBaseChunkX = Integer.MIN_VALUE;
		refreshBaseChunkZ = Integer.MIN_VALUE;
		LOGGER.info("地图数据目录 | {}", storage.root());
	}
}
