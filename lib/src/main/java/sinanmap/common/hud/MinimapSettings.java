package sinanmap.common.hud;

import java.util.ArrayList;
import java.util.List;

import sinanmap.common.map.LayerMode;

public final class MinimapSettings {

	public static final int MIN_SIDE = 32;

	public static final int MAX_SIDE = 640;

	public static final double MIN_BLOCKS_PER_PIXEL = 0.125;

	public static final double MAX_BLOCKS_PER_PIXEL = 16.0;

	public static final double MIN_RADAR_RADIUS = 16.0;

	public static final double MAX_RADAR_RADIUS = 128.0;

	public static final double MIN_HUD_SCALE = 0.3;

	public static final double MAX_HUD_SCALE = 1.0;

	public static final double DEFAULT_HUD_SCALE = 0.5;

	public static final double MIN_OPACITY = 0.1;

	public static final double MAX_OPACITY = 1.0;

	public static final int DEFAULT_KM_THRESHOLD = 10000;

	public static final List<Integer> KM_THRESHOLD_STEPS =
			List.of(100, 1000, 10000, 100000, 1000000);

	public static final int MIN_KM_THRESHOLD = 100;

	public static final int MAX_KM_THRESHOLD = 1000000;


	public static final List<Integer> NEAR_DISTANCE_STEPS = List.of(0, 5, 10, 15, 25, 50, 100);

	public static final int DEFAULT_NEAR_DISTANCE = 25;


	public static final List<Integer> GRID_COLOR_STEPS = List.of(
			0x40FFFFFF, 0x40000000, 0x40FF5555, 0x40FFAA33,
			0x40FFFF55, 0x4055FF55, 0x4055FFFF, 0x40AA55FF);

	public static final int DEFAULT_GRID_COLOR = 0x40FFFFFF;


	public static final int DEFAULT_COMPASS_COLOR = 0xFFFFFFFF;

	public static final int DEFAULT_COMPASS_BACKGROUND_COLOR = 0xD0101014;

	public static final List<Double> COMPASS_SCALE_STEPS = List.of(0.6, 0.8, 1.0, 1.2, 1.5, 2.0);

	public static final double MIN_COMPASS_SCALE = 0.6;

	public static final double MAX_COMPASS_SCALE = 2.0;

	public static final double DEFAULT_COMPASS_SCALE = 0.8;


	public static final int AUTO = -1;

	public static final int DEFAULT_PREFETCH_THREADS = 6;
	public static final int MIN_PREFETCH_THREADS = 1;
	public static final int MAX_PREFETCH_THREADS = 64;

	public static final int AUTO_PREFETCH_THREADS_CAP = 32;

	public static int autoPrefetchThreads() {
		return Math.clamp(Runtime.getRuntime().availableProcessors() - 2,
				DEFAULT_PREFETCH_THREADS, AUTO_PREFETCH_THREADS_CAP);
	}

	public static final int DEFAULT_CAVE_SCAN_THREADS = 3;
	public static final int MIN_CAVE_SCAN_THREADS = 1;
	public static final int MAX_CAVE_SCAN_THREADS = 8;

	public static final int DEFAULT_APPLIED_PER_FRAME = 256;
	public static final int MIN_APPLIED_PER_FRAME = 32;
	public static final int MAX_APPLIED_PER_FRAME = 512;

	public static final int DEFAULT_APPLY_BUDGET_MILLIS = 3;
	public static final int MIN_APPLY_BUDGET_MILLIS = 1;
	public static final int MAX_APPLY_BUDGET_MILLIS = 16;

	public static final int DEFAULT_CHUNKS_PER_VISIT = 32;
	public static final int MIN_CHUNKS_PER_VISIT = 8;
	public static final int MAX_CHUNKS_PER_VISIT = 256;

	public static final int DEFAULT_FILLING_PAGES = 10;
	public static final int MIN_FILLING_PAGES = 1;
	public static final int MAX_FILLING_PAGES = 32;

	public static final int DEFAULT_FILLING_PAGES_PER_FRAME = 4;
	public static final int MIN_FILLING_PAGES_PER_FRAME = 1;
	public static final int MAX_FILLING_PAGES_PER_FRAME = 8;

	public static final int MIN_DETAIL_TIER = 1;

	public static final int MAX_DETAIL_TIER = 8;

	public enum InfoLine {

		COORDS,

		TIME,

		BIOME,

		DIMENSION,
	}

	public enum TextAlign {
		LEFT,
		CENTER,
		RIGHT,
	}

	public enum RadarIconMode {
		ALL,
		DIAMOND,
		PLAYERS,
	}

	public static final double AUTO_BLOCKS_PER_GUI_PIXEL = 2.5;

	private boolean enabled = true;
	private int width = 96;
	private int height = 64;

	private double blocksPerPixel = 1.0;
	private boolean autoZoom = true;
	private boolean rotateWithPlayer;
	private LayerMode layerMode = LayerMode.AUTO;
	private ScreenAnchor anchor = ScreenAnchor.TOP_RIGHT;
	private int offsetX = 0;
	private int offsetY = 0;
	private boolean entityRadar = true;
	private double entityRadarRadius = 64.0;
	private boolean entityRadarHostileOnly;

	private boolean entityRadarHeightIndicator = true;

	private RadarIconMode radarIconMode = RadarIconMode.ALL;

	private boolean sharePlayerPosition = true;

	private boolean waypointHudDistance = true;

	private double waypointHudScale = DEFAULT_HUD_SCALE;

	private boolean hudScaleAuto = true;

	private boolean showMapWaypoints = true;

	private boolean showHudWaypoints = true;

	private boolean showDeathPoints = true;

	private boolean keepOldDeathPoints = true;

	private boolean waystoneIntegration = true;

	private double hudWaypointOpacity = MAX_OPACITY;

	private double mapWaypointOpacity = MAX_OPACITY;

	private int kilometerThreshold = DEFAULT_KM_THRESHOLD;

	private int nearHideDistance = DEFAULT_NEAR_DISTANCE;

	private int nearShowFullName = DEFAULT_NEAR_DISTANCE;

	private boolean chunkGrid;

	private int chunkGridColor = DEFAULT_GRID_COLOR;

	private boolean slimeChunks;

	private boolean compass = true;

	private int compassColor = DEFAULT_COMPASS_COLOR;

	private int compassBackgroundColor = DEFAULT_COMPASS_BACKGROUND_COLOR;

	private double compassScale = DEFAULT_COMPASS_SCALE;

	private final List<InfoLine> infoLines = new ArrayList<>(List.of(InfoLine.COORDS));

	private TextAlign infoAlign = TextAlign.LEFT;

	private boolean clock24 = true;

	private int prefetchThreads = AUTO;
	private int caveScanThreads = AUTO;
	private int appliedPerFrame = AUTO;
	private int applyBudgetMillis = AUTO;
	private int chunksPerVisit = AUTO;
	private int fillingPages = AUTO;
	private int fillingPagesPerFrame = AUTO;

	private int mapDetailTier = MAX_DETAIL_TIER;

	public boolean enabled() {
		return enabled;
	}

	public void setEnabled(boolean value) {
		this.enabled = value;
	}

	public int width() {
		return width;
	}

	public void setWidth(int value) {
		this.width = Math.clamp(value, MIN_SIDE, MAX_SIDE);
	}

	public int height() {
		return height;
	}

	public void setHeight(int value) {
		this.height = Math.clamp(value, MIN_SIDE, MAX_SIDE);
	}

	public double blocksPerPixel() {
		return blocksPerPixel;
	}

	public void setBlocksPerPixel(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("缩放必须是有限值");
		}
		this.blocksPerPixel = Math.clamp(value, MIN_BLOCKS_PER_PIXEL, MAX_BLOCKS_PER_PIXEL);
	}

	public boolean autoZoom() {
		return autoZoom;
	}

	public void setAutoZoom(boolean value) {
		this.autoZoom = value;
	}

	public boolean rotateWithPlayer() {
		return rotateWithPlayer;
	}

	public void setRotateWithPlayer(boolean value) {
		this.rotateWithPlayer = value;
	}

	public LayerMode layerMode() {
		return layerMode;
	}

	public void setLayerMode(LayerMode value) {
		if (value == null) {
			throw new IllegalArgumentException("层模式不能为空");
		}
		this.layerMode = value;
	}

	public ScreenAnchor anchor() {
		return anchor;
	}

	public void setAnchor(ScreenAnchor value) {
		if (value == null) {
			throw new IllegalArgumentException("锚点不能为空");
		}
		this.anchor = value;
	}

	public int offsetX() {
		return offsetX;
	}

	public void setOffsetX(int value) {
		this.offsetX = value;
	}

	public int offsetY() {
		return offsetY;
	}

	public void setOffsetY(int value) {
		this.offsetY = value;
	}

	public boolean entityRadarEnabled() {
		return entityRadar;
	}

	public void setEntityRadarEnabled(boolean value) {
		this.entityRadar = value;
	}

	public double entityRadarRadius() {
		return entityRadarRadius;
	}

	public void setEntityRadarRadius(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("雷达半径必须是有限值");
		}
		this.entityRadarRadius = Math.clamp(value, MIN_RADAR_RADIUS, MAX_RADAR_RADIUS);
	}

	public boolean entityRadarHostileOnly() {
		return entityRadarHostileOnly;
	}

	public void setEntityRadarHostileOnly(boolean value) {
		this.entityRadarHostileOnly = value;
	}

	public boolean entityRadarHeightIndicator() {
		return entityRadarHeightIndicator;
	}

	public void setEntityRadarHeightIndicator(boolean value) {
		this.entityRadarHeightIndicator = value;
	}

	public RadarIconMode radarIconMode() {
		return radarIconMode;
	}

	public void setRadarIconMode(RadarIconMode value) {
		if (value == null) {
			throw new IllegalArgumentException("雷达图标模式不能为空");
		}
		this.radarIconMode = value;
	}

	public boolean sharePlayerPosition() {
		return sharePlayerPosition;
	}

	public void setSharePlayerPosition(boolean value) {
		this.sharePlayerPosition = value;
	}

	public boolean waypointHudDistance() {
		return waypointHudDistance;
	}

	public void setWaypointHudDistance(boolean value) {
		this.waypointHudDistance = value;
	}

	public double waypointHudScale() {
		return waypointHudScale;
	}

	public void setWaypointHudScale(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("缩放必须是有限值");
		}
		this.waypointHudScale = Math.clamp(value, MIN_HUD_SCALE, MAX_HUD_SCALE);
	}

	public boolean hudScaleAuto() {
		return hudScaleAuto;
	}

	public void setHudScaleAuto(boolean value) {
		this.hudScaleAuto = value;
	}

	public double effectiveHudScale() {
		return hudScaleAuto ? DEFAULT_HUD_SCALE : waypointHudScale;
	}

	public boolean showMapWaypoints() {
		return showMapWaypoints;
	}

	public void setShowMapWaypoints(boolean value) {
		this.showMapWaypoints = value;
	}

	public boolean showHudWaypoints() {
		return showHudWaypoints;
	}

	public void setShowHudWaypoints(boolean value) {
		this.showHudWaypoints = value;
	}

	public boolean showDeathPoints() {
		return showDeathPoints;
	}

	public void setShowDeathPoints(boolean value) {
		this.showDeathPoints = value;
	}

	public boolean keepOldDeathPoints() {
		return keepOldDeathPoints;
	}

	public void setKeepOldDeathPoints(boolean value) {
		this.keepOldDeathPoints = value;
	}

	public boolean waystoneIntegration() {
		return waystoneIntegration;
	}

	public void setWaystoneIntegration(boolean value) {
		this.waystoneIntegration = value;
	}

	public double hudWaypointOpacity() {
		return hudWaypointOpacity;
	}

	public void setHudWaypointOpacity(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("不透明度必须是有限值");
		}
		this.hudWaypointOpacity = Math.clamp(value, MIN_OPACITY, MAX_OPACITY);
	}

	public double mapWaypointOpacity() {
		return mapWaypointOpacity;
	}

	public void setMapWaypointOpacity(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("不透明度必须是有限值");
		}
		this.mapWaypointOpacity = Math.clamp(value, MIN_OPACITY, MAX_OPACITY);
	}

	public int kilometerThreshold() {
		return kilometerThreshold;
	}

	public void setKilometerThreshold(int value) {
		this.kilometerThreshold = Math.clamp(value, MIN_KM_THRESHOLD, MAX_KM_THRESHOLD);
	}

	public int nearHideDistance() {
		return nearHideDistance;
	}

	public void setNearHideDistance(int value) {
		this.nearHideDistance = Math.max(0, value);
	}

	public int nearShowFullName() {
		return nearShowFullName;
	}

	public void setNearShowFullName(int value) {
		this.nearShowFullName = Math.max(0, value);
	}

	public boolean chunkGrid() {
		return chunkGrid;
	}

	public void setChunkGrid(boolean value) {
		this.chunkGrid = value;
	}

	public int chunkGridColor() {
		return chunkGridColor;
	}

	public void setChunkGridColor(int value) {
		this.chunkGridColor = value;
	}

	public boolean slimeChunks() {
		return slimeChunks;
	}

	public void setSlimeChunks(boolean value) {
		this.slimeChunks = value;
	}

	public boolean compass() {
		return compass;
	}

	public void setCompass(boolean value) {
		this.compass = value;
	}

	public int compassColor() {
		return compassColor;
	}

	public void setCompassColor(int value) {
		this.compassColor = value;
	}

	public int compassBackgroundColor() {
		return compassBackgroundColor;
	}

	public void setCompassBackgroundColor(int value) {
		this.compassBackgroundColor = value;
	}

	public double compassScale() {
		return compassScale;
	}

	public void setCompassScale(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("缩放必须是有限值");
		}
		this.compassScale = Math.clamp(value, MIN_COMPASS_SCALE, MAX_COMPASS_SCALE);
	}

	public List<InfoLine> infoLines() {
		return List.copyOf(infoLines);
	}

	public boolean hasInfoLine(InfoLine line) {
		return infoLines.contains(line);
	}

	public void setInfoLineEnabled(InfoLine line, boolean enabled) {
		if (enabled == infoLines.contains(line)) {
			return;
		}
		if (enabled) {
			infoLines.add(line);
		} else {
			infoLines.remove(line);
		}
	}

	public void moveInfoLine(InfoLine line, int delta) {
		int index = infoLines.indexOf(line);
		int target = index + delta;
		if (index < 0 || target < 0 || target >= infoLines.size()) {
			return;
		}
		infoLines.set(index, infoLines.get(target));
		infoLines.set(target, line);
	}

	public TextAlign infoAlign() {
		return infoAlign;
	}

	public void setInfoAlign(TextAlign value) {
		this.infoAlign = value;
	}

	public boolean clock24() {
		return clock24;
	}

	public void setClock24(boolean value) {
		this.clock24 = value;
	}


	public int prefetchThreads() {
		return prefetchThreads;
	}

	public void setPrefetchThreads(int value) {
		this.prefetchThreads = clampOrAuto(value, MIN_PREFETCH_THREADS, MAX_PREFETCH_THREADS);
	}

	public int effectivePrefetchThreads() {
		return prefetchThreads == AUTO ? autoPrefetchThreads() : prefetchThreads;
	}

	public int caveScanThreads() {
		return caveScanThreads;
	}

	public void setCaveScanThreads(int value) {
		this.caveScanThreads = clampOrAuto(value, MIN_CAVE_SCAN_THREADS, MAX_CAVE_SCAN_THREADS);
	}

	public int effectiveCaveScanThreads() {
		return caveScanThreads == AUTO ? DEFAULT_CAVE_SCAN_THREADS : caveScanThreads;
	}

	public int appliedPerFrame() {
		return appliedPerFrame;
	}

	public void setAppliedPerFrame(int value) {
		this.appliedPerFrame = clampOrAuto(value, MIN_APPLIED_PER_FRAME, MAX_APPLIED_PER_FRAME);
	}

	public int effectiveAppliedPerFrame() {
		return appliedPerFrame == AUTO ? DEFAULT_APPLIED_PER_FRAME : appliedPerFrame;
	}

	public int applyBudgetMillis() {
		return applyBudgetMillis;
	}

	public void setApplyBudgetMillis(int value) {
		this.applyBudgetMillis = clampOrAuto(value, MIN_APPLY_BUDGET_MILLIS, MAX_APPLY_BUDGET_MILLIS);
	}

	public long effectiveApplyBudgetNanos() {
		int millis = applyBudgetMillis == AUTO ? DEFAULT_APPLY_BUDGET_MILLIS : applyBudgetMillis;
		return millis * 1_000_000L;
	}

	public int chunksPerVisit() {
		return chunksPerVisit;
	}

	public void setChunksPerVisit(int value) {
		this.chunksPerVisit = clampOrAuto(value, MIN_CHUNKS_PER_VISIT, MAX_CHUNKS_PER_VISIT);
	}

	public int effectiveChunksPerVisit() {
		return chunksPerVisit == AUTO ? DEFAULT_CHUNKS_PER_VISIT : chunksPerVisit;
	}

	public int fillingPages() {
		return fillingPages;
	}

	public void setFillingPages(int value) {
		this.fillingPages = clampOrAuto(value, MIN_FILLING_PAGES, MAX_FILLING_PAGES);
	}

	public int effectiveFillingPages() {
		return fillingPages == AUTO ? DEFAULT_FILLING_PAGES : fillingPages;
	}

	public int fillingPagesPerFrame() {
		return fillingPagesPerFrame;
	}

	public void setFillingPagesPerFrame(int value) {
		this.fillingPagesPerFrame = clampOrAuto(value,
				MIN_FILLING_PAGES_PER_FRAME, MAX_FILLING_PAGES_PER_FRAME);
	}

	public int effectiveFillingPagesPerFrame() {
		return fillingPagesPerFrame == AUTO ? DEFAULT_FILLING_PAGES_PER_FRAME : fillingPagesPerFrame;
	}

	private static int clampOrAuto(int value, int min, int max) {
		return value == AUTO ? AUTO : Math.clamp(value, min, max);
	}

	public int mapDetailTier() {
		return mapDetailTier;
	}

	public void setMapDetailTier(int value) {
		this.mapDetailTier = Math.clamp(value, MIN_DETAIL_TIER, MAX_DETAIL_TIER);
	}

	public MinimapSettings copy() {
		MinimapSettings copy = new MinimapSettings();
		copy.copyFrom(this);
		return copy;
	}

	public void resetToDefaults() {
		copyFrom(new MinimapSettings());
	}

	private void copyFrom(MinimapSettings other) {
		this.enabled = other.enabled;
		this.width = other.width;
		this.height = other.height;
		this.blocksPerPixel = other.blocksPerPixel;
		this.autoZoom = other.autoZoom;
		this.rotateWithPlayer = other.rotateWithPlayer;
		this.layerMode = other.layerMode;
		this.anchor = other.anchor;
		this.offsetX = other.offsetX;
		this.offsetY = other.offsetY;
		this.entityRadar = other.entityRadar;
		this.entityRadarRadius = other.entityRadarRadius;
		this.entityRadarHostileOnly = other.entityRadarHostileOnly;
		this.entityRadarHeightIndicator = other.entityRadarHeightIndicator;
		this.radarIconMode = other.radarIconMode;
		this.sharePlayerPosition = other.sharePlayerPosition;
		this.waypointHudDistance = other.waypointHudDistance;
		this.waypointHudScale = other.waypointHudScale;
		this.hudScaleAuto = other.hudScaleAuto;
		this.showMapWaypoints = other.showMapWaypoints;
		this.showHudWaypoints = other.showHudWaypoints;
		this.showDeathPoints = other.showDeathPoints;
		this.keepOldDeathPoints = other.keepOldDeathPoints;
		this.waystoneIntegration = other.waystoneIntegration;
		this.hudWaypointOpacity = other.hudWaypointOpacity;
		this.mapWaypointOpacity = other.mapWaypointOpacity;
		this.kilometerThreshold = other.kilometerThreshold;
		this.nearHideDistance = other.nearHideDistance;
		this.nearShowFullName = other.nearShowFullName;
		this.chunkGrid = other.chunkGrid;
		this.chunkGridColor = other.chunkGridColor;
		this.slimeChunks = other.slimeChunks;
		this.compass = other.compass;
		this.compassColor = other.compassColor;
		this.compassBackgroundColor = other.compassBackgroundColor;
		this.compassScale = other.compassScale;
		this.infoLines.clear();
		this.infoLines.addAll(other.infoLines);
		this.infoAlign = other.infoAlign;
		this.clock24 = other.clock24;
		this.prefetchThreads = other.prefetchThreads;
		this.caveScanThreads = other.caveScanThreads;
		this.appliedPerFrame = other.appliedPerFrame;
		this.applyBudgetMillis = other.applyBudgetMillis;
		this.chunksPerVisit = other.chunksPerVisit;
		this.fillingPages = other.fillingPages;
		this.fillingPagesPerFrame = other.fillingPagesPerFrame;
		this.mapDetailTier = other.mapDetailTier;
	}
}
