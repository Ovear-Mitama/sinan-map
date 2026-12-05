package sinanmap.client.map;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.coord.BlockPoint;
import sinanmap.common.coord.Dimensions;
import sinanmap.common.coord.Heading;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.map.CenterOutSweep;
import sinanmap.common.map.LayerMode;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.map.ZoomAnimator;
import sinanmap.common.net.TrackedPlayersS2C;
import sinanmap.common.waypoint.Waypoint;
import sinanmap.common.waypoint.WaypointStore;
import sinanmap.client.gui.SinanStyle;
import sinanmap.client.gui.SinanTextField;
import sinanmap.client.map.data.ClientChunkColorProvider;
import sinanmap.client.map.data.MapStorage;
import sinanmap.client.map.data.WorldSaveChunks;
import sinanmap.client.map.render.MarkerRenderer;
import sinanmap.client.map.render.TilePage;
import sinanmap.client.map.render.TileVariants;
import sinanmap.client.map.render.WorldTilePages;
import sinanmap.client.map.settings.MapSettingsScreen;
import sinanmap.client.radar.EntityRadar;
import sinanmap.client.radar.TrackedPlayers;
import sinanmap.client.waypoint.WaypointEditScreen;
import sinanmap.client.waypoint.WaypointListScreen;
import sinanmap.client.waypoint.WaypointManager;
import sinanmap.client.waypoint.WaypointRenderer;

public final class WorldMapScreen extends Screen {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int MAX_VISIBLE_BLOCKS = 32768;

	private static final double MAX_BLOCKS_PER_DEVICE_PIXEL = 16.0;

	private static final double MIN_ZOOM = 1.0 / 32.0;

	private static final double ZOOM_STEP = 1.18;

	private static final double HOLD_ZOOM_STEP = 1.08;

	private static final double CENTER_ANIM_DECAY = 0.86;

	private static final double CENTER_ANIM_SNAP_BLOCKS = 0.05;

	private static final double LAYER_PULSE = 1.6;

	private static final double OPENING_ZOOM = 1.9;

	private boolean opened;

	private static final double EDGE_WRAP_MARGIN = 4.0;

	private static final int WRAP_GUARD_FRAMES = 2;

	private static final long DRAG_SAMPLE_NANOS = 40_000_000L;

	private static final double INERTIA_DECAY_PER_SECOND = 0.01;

	private static final double INERTIA_MIN_PIXELS_PER_SECOND = 0.75;

	private static final int MAX_UPLOADS_PER_FRAME = 2;

	private static final int MAX_COARSE_CREATES_PER_FRAME = 2;

	private static final int MAX_LEAF_CREATES_PER_FRAME = 2;

	private static final int MAX_FILL_PASSES_PER_PAGE = 4;

	private static final double WARM_BUDGET_RATIO = 0.3;
	private static final double WARM_BUDGET_MIN_MILLIS = 2.5;
	private static final double WARM_BUDGET_MAX_MILLIS = 5.5;

	private static final int BACKGROUND = 0xFF05050A;
	private static final int TEXT_COLOR = 0xFFFFFFFF;

	private static Identifier guiSprite(String name) {
		return Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, name);
	}

	private static final Identifier ICON_SETTINGS = guiSprite("settings");
	private static final Identifier ICON_ZOOM_IN = guiSprite("zoom_in");
	private static final Identifier ICON_ZOOM_OUT = guiSprite("zoom_out");
	private static final Identifier ICON_LOCATE = guiSprite("locate");

	private static final Identifier ICON_WAYPOINT = guiSprite("waypoint");

	private static final int ICON_REGION = 17;

	private static final Identifier BAR_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "textures/gui/scale_bar.png");
	private static final int BAR_TEXTURE_WIDTH = 16;
	private static final int BAR_TEXTURE_HEIGHT = 6;
	private static final int BAR_LEFT_X = 0;
	private static final int BAR_MID_X = 8;
	private static final int BAR_MID_WIDTH = 2;
	private static final int BAR_RIGHT_X = 12;
	private static final int BAR_CAP_WIDTH = 4;
	private static final int BAR_HEIGHT = 6;

	private static final int BUTTON_SIZE = 12;
	private static final int BUTTON_GAP = 2;
	private static final int BUTTON_MARGIN = 6;

	private static final int BUTTON_SETTINGS = 0;
	private static final int BUTTON_WAYPOINTS = 1;
	private static final int BUTTON_DIMENSION = 2;
	private static final int BUTTON_LAYER = 3;
	private static final int BUTTON_LOCATE = 4;
	private static final int BUTTON_ZOOM_IN = 5;
	private static final int BUTTON_ZOOM_OUT = 6;
	private static final int BUTTON_COUNT = 7;

	private static int buttonRow(int button) {
		return switch (button) {
			case BUTTON_LOCATE -> 0;
			case BUTTON_ZOOM_OUT -> 1;
			case BUTTON_ZOOM_IN -> 2;
			default -> 0;
		};
	}

	private static boolean isTopLeft(int button) {
		return button <= BUTTON_LAYER;
	}

	private static final int ICON_COLOR = 0xFFFFFFFF;
	private static final int ICON_COLOR_HOVER = 0xFFB4B4B4;
	private static final int ICON_COLOR_PRESSED = 0xFF6E6E6E;

	private static final double BAR_TARGET_WIDTH = 72.0;
	private static final double[] BAR_STEPS = {
			1, 2, 5, 10, 20, 50, 100, 200, 500,
			1000, 2000, 5000, 10000, 20000, 50000,
	};

	private static final long HOLD_STEP_NANOS = 100_000_000L;

	private int hoveredButton = -1;
	private int pressedButton = -1;

	private long holdStartNanos;

	private int zoomKeyHold;
	private long zoomKeyStartNanos;
	private double zoomKeyBaseTarget;
	private double holdBaseTarget;

	private static final double PAN_SCREENS_PER_SECOND = 0.5;

	private static final long PAN_RAMP_NANOS = 120_000_000L;

	private static final long PAN_MAX_FRAME_NANOS = 100_000_000L;

	private static final int PAN_UP = 0;
	private static final int PAN_DOWN = 1;
	private static final int PAN_LEFT = 2;
	private static final int PAN_RIGHT = 3;
	private final boolean[] panKeys = new boolean[4];

	private long lastPanNanos;

	private long panPressNanos;


	private static final int PANEL_WIDTH = 92;
	private static final int PANEL_PADDING = 2;
	private static final int PANEL_TITLE_HEIGHT = 9;
	private static final int PANEL_ROW_HEIGHT = 11;
	private static final int PANEL_SEARCH_HEIGHT = 12;

	private static final int PANEL_MAX_ROWS = 10;


	private static final int DIMENSION_POPUP_WIDTH = PANEL_WIDTH;

	private static final int LAYER_SLIDER_WIDTH = 76;
	private static final int LAYER_SLIDER_HEIGHT = 14;
	private static final int LAYER_INPUT_GAP = 1;
	private static final int LAYER_INPUT_WIDTH = 76;
	private static final int LAYER_INPUT_HEIGHT = 14;
	private static final int LAYER_POPUP_WIDTH = LAYER_SLIDER_WIDTH;
	private static final int LAYER_POPUP_HEIGHT =
			LAYER_SLIDER_HEIGHT + LAYER_INPUT_GAP + LAYER_INPUT_HEIGHT;

	private static final int LAYER_MIN = -64;
	private static final int LAYER_MAX = 320;

	private static final int AUTO_LAYER = Integer.MIN_VALUE;

	private boolean dimensionOpen;
	private SinanTextField dimensionSearchBox;
	private String dimensionQuery = "";
	private boolean layerOpen;
	private boolean layerDragging;

	private String displayDimension;

	private int manualLayerY = AUTO_LAYER;

	private static final long PANEL_APPEAR_NANOS = 140_000_000L;

	private UUID hoveredWaypointId;

	private static final String ELLIPSIS = "…";

	private boolean panelOpen;
	private long panelOpenedNanos;
	private int panelScroll;
	private SinanTextField searchBox;
	private String panelQuery = "";

	private String panelDimension;

	private long dimensionOpenedNanos;
	private long layerOpenedNanos;

	private static float popupFade(long openedNanos) {
		float t = Math.clamp((System.nanoTime() - openedNanos) / (float) PANEL_APPEAR_NANOS, 0.0F, 1.0F);
		return t * t * (3.0F - 2.0F * t);
	}

	private List<Waypoint> panelRows = List.of();
	private long panelRevision = -1;
	private String panelBuiltQuery = "";
	private String panelBuiltDimension = "";


	private static final int JUMP_WIDTH = 76;
	private static final int JUMP_HEIGHT = 14;
	private static final int JUMP_BOTTOM_GAP = 4;

	private static final double JUMP_LIMIT = 30_000_000.0;

	private static final long JUMP_HINT_NANOS = 2_500_000_000L;

	private boolean jumpOpen;
	private SinanTextField jumpBox;
	private String jumpHint = "";
	private long jumpHintUntilNanos;

	private SinanTextField layerBox;

	private boolean centerAnimActive;
	private double centerAnimToX;
	private double centerAnimToZ;
	private double lastBarDistance = -1;

	private final ClientChunkColorProvider colorProvider;
	private final WorldTilePages tiles;
	private final MarkerRenderer markerRenderer = new MarkerRenderer();

	private final EntityRadar entityRadar = new EntityRadar();

	private final MinimapSettings settings;

	private final MinimapHud minimap;

	private LayerMode layerMode = LayerMode.AUTO;

	private final ZoomAnimator zoom = new ZoomAnimator(1.0);

	private double centerX = 64.0;
	private double centerZ = 64.0;

	private double anchorWorldX;
	private double anchorWorldZ;
	private double anchorGuiX;
	private double anchorGuiY;
	private boolean anchoring;

	private boolean autoZoom = true;
	private boolean zoomAnimating;
	private boolean centered;
	private long lastFrameNanos;

	private long lastSeenFrameSerial;

	private boolean dragging;

	private boolean overlayDragCaptured;

	private double lastCursorGuiX;
	private double lastCursorGuiY;

	private double inertiaX;
	private double inertiaZ;

	private long dragSampleNanos;
	private double dragSampleX;
	private double dragSampleZ;

	private int wrapGuardFrames;

	private static final int PAGE_MARGIN = 2;

	private int viewMinX;
	private int viewMinZ;
	private int viewMaxX = Integer.MIN_VALUE;
	private int viewMaxZ = Integer.MIN_VALUE;

	private int pageMinX;
	private int pageMinZ;
	private int pageMaxX = Integer.MIN_VALUE;
	private int pageMaxZ = Integer.MIN_VALUE;

	private long[] fillOrder;

	private int fillStartIndex;

	private int fillOrderCenterPageX = Integer.MIN_VALUE;
	private int fillOrderCenterPageZ = Integer.MIN_VALUE;

	private long[] coarseOrder;

	private int terrainTier = 1;

	private int uploadsThisFrame;

	private int leafCreatesThisFrame;

	private int lastLayer = Integer.MAX_VALUE;

	private int currentLayer = LayerSelector.SURFACE;

	private ClientLevel lastLevel;

	public WorldMapScreen(ClientChunkColorProvider colorProvider, MinimapHud minimap) {
		super(Component.translatable("screen.sinanmap.world_map"));
		this.colorProvider = colorProvider;
		this.minimap = minimap;
		this.settings = minimap.settings();
		this.tiles = WorldTilePages.shared(colorProvider);
	}

	@Override
	protected void init() {
		if (!centered) {
			centered = true;
			LocalPlayer player = Minecraft.getInstance().player;
			if (player != null) {
				viewCenterOn(player.getX(), player.getZ());
			}
			zoom.snapTo(defaultZoom());
		}
		lastFrameNanos = 0L;
		searchBox = null;
		jumpBox = null;
		layerBox = null;
		if (panelOpen) {
			ensureSearchBox();
		}
		if (jumpOpen) {
			ensureJumpBox();
		}
		if (layerOpen) {
			ensureLayerBox();
		}
	}

	public void updateSize(int width, int height) {
		this.width = width;
		this.height = height;
		init();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, width, height, BACKGROUND);

		long nowNanos = System.nanoTime();
		double deltaMillis = lastFrameNanos == 0L ? 0.0 : (nowNanos - lastFrameNanos) / 1.0e6;
		lastFrameNanos = nowNanos;

		colorProvider.refreshSky();

		tickButtonHold(nowNanos);
		tickZoomKeys(nowNanos);
		tickPanKeys(nowNanos);
		tickCenterAnimation(deltaMillis);

		updateZoom(deltaMillis);
		if (!opened) {
			opened = true;
			zoom.snapCurrent(zoom.target() / OPENING_ZOOM);
			zoom.setSlow(true);
		}
		applyInertia(deltaMillis);

		int layer = manualLayerY == AUTO_LAYER ? colorProvider.resolveLayer(layerMode) : manualLayerY;
		colorProvider.setLayer(layer);
		currentLayer = layer;
		if (layer != lastLayer) {
			if (lastLayer != Integer.MAX_VALUE && !LayerSelector.isSameKind(lastLayer, layer)) {
				LocalPlayer player = Minecraft.getInstance().player;
				LOGGER.info("地图层级切换 | {} → {} | 玩家 Y={}",
						describeLayer(lastLayer), describeLayer(layer),
						player == null ? "-" : player.getBlockY());
				startLayerTransition(lastLayer, layer);
			}
			lastLayer = layer;
		}

		ensureLevel();
	uploadsThisFrame = 0;
	leafCreatesThisFrame = 0;
	colorProvider.beginFrameIfStale(lastSeenFrameSerial);
	lastSeenFrameSerial = colorProvider.frameSerial();
	long frameStartNanos = System.nanoTime();
	tiles.beginFrame();
		fillView(deltaMillis);
		long afterFillNanos = System.nanoTime();

		colorProvider.refreshLoadedChunks(nowNanos);
		for (long packed : colorProvider.drainChangedChunks()) {
			tiles.markStale(currentLayer, (int) (packed >> 32), (int) packed);
		}
		for (long packed : colorProvider.drainArrivedChunks()) {
			tiles.markArrived(currentLayer, (int) (packed >> 32), (int) packed);
		}
		long afterRefreshNanos = System.nanoTime();

		drawTerrain(graphics);
		long afterDrawNanos = System.nanoTime();
		drawEntityRadar(graphics);
		drawTrackedPlayers(graphics);
		drawWaypoints(graphics, mouseX, mouseY);
		drawPlayerMarker(graphics);
		drawText(graphics, mouseX, mouseY);
		drawMenu(graphics, mouseX, mouseY);
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		updateCursor(graphics, mouseX, mouseY);
		recordFrameCost(frameStartNanos, afterFillNanos, afterRefreshNanos, afterDrawNanos);
		logComposition();
	}

	private void updateCursor(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		CursorType cursor = CursorTypes.ARROW;
		if (menuContains(mouseX, mouseY)) {
			cursor = menuIndexAt(mouseX, mouseY) >= 0 ? CursorTypes.POINTING_HAND : CursorTypes.ARROW;
		} else if (layerTrackContains(mouseX, mouseY) || layerDragging) {
			cursor = CursorTypes.RESIZE_EW;
		} else if (pointsAtInput(mouseX, mouseY)) {
			cursor = CursorTypes.IBEAM;
		} else if (dimensionPopupContains(mouseX, mouseY) || layerPopupContains(mouseX, mouseY)) {
			cursor = CursorTypes.POINTING_HAND;
		} else if (hoveredButton >= 0
				|| jumpHit(mouseX, mouseY)
				|| panelDimensionHit(mouseX, mouseY)
				|| panelContains(mouseX, mouseY) && panelRowAt(mouseY) >= 0) {
			cursor = CursorTypes.POINTING_HAND;
		}
		graphics.requestCursor(cursor);
	}

	private boolean menuContains(double mouseX, double mouseY) {
		if (menu.isEmpty()) {
			return false;
		}
		double localX = (mouseX - menuX) / MENU_SCALE;
		double localY = (mouseY - menuY) / MENU_SCALE;
		return localX >= 0 && localX < menuWidth() && localY >= 0 && localY < menuHeight();
	}

	private boolean pointsAtInput(double mouseX, double mouseY) {
		return searchBox != null && searchBox.isMouseOver(mouseX, mouseY)
				|| jumpBox != null && jumpBox.isMouseOver(mouseX, mouseY)
				|| dimensionSearchBox != null && dimensionSearchBox.isMouseOver(mouseX, mouseY)
				|| layerBox != null && layerBox.isMouseOver(mouseX, mouseY);
	}

	private void recordFrameCost(long frameStart, long afterFill, long afterRefresh, long afterDraw) {
		long fill = afterFill - frameStart;
		long refresh = afterRefresh - afterFill;
		long draw = afterDraw - afterRefresh;
		long total = afterDraw - frameStart;
		fillNanosSum += fill;
		fillNanosMax = Math.max(fillNanosMax, fill);
		refreshNanosSum += refresh;
		refreshNanosMax = Math.max(refreshNanosMax, refresh);
		drawNanosSum += draw;
		drawNanosMax = Math.max(drawNanosMax, draw);
		frameNanosMax = Math.max(frameNanosMax, total);
		framesThisSecond++;
		if (total >= SLOW_FRAME_MILLIS * 1_000_000L) {
			LOGGER.info("世界地图慢帧 | 本帧 {} ms（填充 {} / 作废补画 {} / 绘制 {}）| 页={} 问={} 画={} 待补={} 传={}",
					ms(total), ms(fill), ms(refresh), ms(draw),
					viewPageCount(), tiles.frameAsks(), tiles.framePaints(), pendingOfView(), uploadsThisFrame);
		}
	}

	private static final long SLOW_FRAME_MILLIS = 40L;

	private static String ms(long nanos) {
		return "%.1f".formatted(nanos / 1.0e6);
	}

	private static String us(long nanos) {
		return "%.1f".formatted(nanos / 1.0e3);
	}

	private static String sec(double seconds) {
		return seconds < 0.0 ? "-" : "%.2f".formatted(seconds);
	}

	private int viewPageCount() {
		int count = 0;
		for (int pageZ = viewMinZ; pageZ <= viewMaxZ; pageZ++) {
			for (int pageX = viewMinX; pageX <= viewMaxX; pageX++) {
				if (tiles.find(currentLayer, pageX, pageZ) != null) {
					count++;
				}
			}
		}
		return count;
	}

	private int pendingOfView() {
		int pending = 0;
		for (int pageZ = viewMinZ; pageZ <= viewMaxZ; pageZ++) {
			for (int pageX = viewMinX; pageX <= viewMaxX; pageX++) {
				TilePage page = tiles.find(currentLayer, pageX, pageZ);
				if (page != null) {
					pending += page.pendingCount();
				}
			}
		}
		return pending;
	}

	private void drawWaypoints(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		List<Waypoint> waypoints = currentDimensionWaypoints();
		if (waypoints.isEmpty() || !settings.showMapWaypoints()) {
			hoveredWaypointId = null;
			return;
		}
		Waypoint hovered = waypointForHover(mouseX, mouseY);
		double perGui = blocksPerGui();
		double anchorX = originGuiX();
		double anchorZ = originGuiZ();
		double centerX = originWorldX();
		double centerZ = originWorldZ();
		int drawn = 0;
		for (Waypoint waypoint : waypoints) {
			if (!waypoint.visible()) {
				continue;
			}
			if (waypoint.death() && !settings.showDeathPoints()) {
				continue;
			}
			double x = anchorX + (displayWaypointX(waypoint) - centerX) / perGui;
			double y = anchorZ + (displayWaypointZ(waypoint) - centerZ) / perGui;
			if (x < -WAYPOINT_MARGIN || x > width + WAYPOINT_MARGIN
					|| y < -WAYPOINT_MARGIN || y > height + WAYPOINT_MARGIN) {
				continue;
			}
			WaypointRenderer.drawOnWorldMap(graphics, font, x, y, waypoint,
					hovered != null && hovered.id().equals(waypoint.id()), settings);
			if (++drawn >= WaypointRenderer.MAX_WORLD_MAP_MARKERS) {
				break;
			}
		}
	}

	private static final int WAYPOINT_MARGIN = 48;

	private String panelDimensionId() {
		return panelDimension != null ? panelDimension : currentDimension();
	}

	private List<Waypoint> currentDimensionWaypoints() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return List.of();
		}
		return WaypointManager.instance().store(minecraft).inDimension(panelDimensionId());
	}

	private double displayWaypointX(Waypoint waypoint) {
		return waypoint.pos().x() * Dimensions.overworldScale(waypoint.pos().dimension())
				/ Dimensions.overworldScale(currentDimension());
	}

	private double displayWaypointZ(Waypoint waypoint) {
		return waypoint.pos().z() * Dimensions.overworldScale(waypoint.pos().dimension())
				/ Dimensions.overworldScale(currentDimension());
	}

	private void drawEntityRadar(GuiGraphicsExtractor graphics) {
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft.level;
		LocalPlayer player = minecraft.player;
		if (level == null || player == null) {
			return;
		}
		if (displayDimension != null && !displayDimension.equals(level.dimension().identifier().toString())) {
			return;
		}
		entityRadar.refresh(level, player, settings);
		entityRadar.drawOnWorldMap(graphics, width, height,
				originGuiX(), originGuiZ(), originWorldX(), originWorldZ(), blocksPerGui(), player.getY());
	}

	private void drawTrackedPlayers(GuiGraphicsExtractor graphics) {
		if (TrackedPlayers.isEmpty()) {
			return;
		}
		String dimension = displayDimension;
		if (dimension == null) {
			LocalPlayer player = Minecraft.getInstance().player;
			if (player == null) {
				return;
			}
			dimension = player.level().dimension().identifier().toString();
		}
		double perGui = blocksPerGui();
		double anchorX = originGuiX();
		double anchorZ = originGuiZ();
		double centerX = originWorldX();
		double centerZ = originWorldZ();
		float opacity = (float) settings.mapWaypointOpacity();
		for (TrackedPlayersS2C.Player entry : TrackedPlayers.view()) {
			if (!entry.dimension().equals(dimension)) {
				continue;
			}
			double x = anchorX + (entry.x() - centerX) / perGui;
			double y = anchorZ + (entry.z() - centerZ) / perGui;
			if (x < -16 || x > width + 16 || y < -16 || y > height + 16) {
				continue;
			}
			TrackedPlayers.draw(graphics, font, x, y, entry, opacity);
		}
	}


	private void pushBlockTransform(Matrix3x2fStack pose) {
		pose.pushMatrix();
		pose.translate((float) blockTransformBaseX(), (float) blockTransformBaseZ());
		pose.scale((float) (1.0 / blocksPerGui()));
	}

	private double blockTransformBaseX() {
		double referenceX = (double) viewMinX * WorldTilePages.PAGE_BLOCKS;
		return snapToDevicePixel(originGuiX() + (referenceX - originWorldX()) / blocksPerGui(), guiScale());
	}

	private double blockTransformBaseZ() {
		double referenceZ = (double) viewMinZ * WorldTilePages.PAGE_BLOCKS;
		return snapToDevicePixel(originGuiZ() + (referenceZ - originWorldZ()) / blocksPerGui(), guiScale());
	}

	private double worldXAt(double guiX) {
		return originWorldX() + (guiX - originGuiX()) * blocksPerGui();
	}

	private double worldZAt(double guiZ) {
		return originWorldZ() + (guiZ - originGuiZ()) * blocksPerGui();
	}

	private Waypoint waypointAt(double mouseX, double mouseY) {
		double perGui = blocksPerGui();
		double anchorX = originGuiX();
		double anchorZ = originGuiZ();
		double centerX = originWorldX();
		double centerZ = originWorldZ();
		Waypoint best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Waypoint waypoint : currentDimensionWaypoints()) {
			if (!waypoint.visible()) {
				continue;
			}
			double x = anchorX + (displayWaypointX(waypoint) - centerX) / perGui;
			double y = anchorZ + (displayWaypointZ(waypoint) - centerZ) / perGui;
			if (!WaypointRenderer.hit(font, x, y, waypoint, mouseX, mouseY)) {
				continue;
			}
			double distance = Math.hypot(mouseX - x, mouseY - y);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = waypoint;
			}
		}
		return best;
	}

	private Waypoint waypointForHover(double mouseX, double mouseY) {
		Waypoint best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Waypoint waypoint : currentDimensionWaypoints()) {
			if (!waypoint.visible()) {
				continue;
			}
			double x = waypointScreenX(waypoint);
			double y = waypointScreenY(waypoint);
			boolean inside = waypoint.id().equals(hoveredWaypointId)
					? WaypointRenderer.stickyHit(font, x, y, waypoint, mouseX, mouseY)
					: WaypointRenderer.hit(font, x, y, waypoint, mouseX, mouseY);
			if (!inside) {
				continue;
			}
			double distance = Math.hypot(mouseX - x, mouseY - y);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = waypoint;
			}
		}
		hoveredWaypointId = best == null ? null : best.id();
		return best;
	}

	private double waypointScreenX(Waypoint waypoint) {
		return originGuiX() + (displayWaypointX(waypoint) - originWorldX()) / blocksPerGui();
	}

	private double waypointScreenY(Waypoint waypoint) {
		return originGuiZ() + (displayWaypointZ(waypoint) - originWorldZ()) / blocksPerGui();
	}

	private record MenuItem(Component label, Runnable action) {
	}

	private final List<MenuItem> menu = new ArrayList<>();
	private int menuX;
	private int menuY;
	private int menuHovered = -1;

	private static final int MENU_ROW_HEIGHT = 11;

	private static final int MENU_PADDING = 3;

	private static final int MENU_V_PADDING = 1;

	private static final float MENU_SCALE = 0.75F;

	private void openMenu(double mouseX, double mouseY) {
		openMenu(mouseX, mouseY, null);
	}

	private void openMenu(double mouseX, double mouseY, Waypoint forced) {
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft.level;
		if (level == null) {
			return;
		}
		centerAnimActive = false;
		inertiaX = 0.0;
		inertiaZ = 0.0;
		flushDragVelocity();

		String dimension = level.dimension().identifier().toString();
		BlockPoint cursor = worldAtGui(mouseX, mouseY);
		int surfaceY = surfaceHeightAt(cursor.x(), cursor.z());
		boolean yUnknown = surfaceY == NO_SURFACE;
		int y = !yUnknown ? surfaceY
				: (LayerSelector.isCave(currentLayer) ? currentLayer : 64);
		WorldPos here = new WorldPos(dimension, Math.floor(cursor.x()), y, Math.floor(cursor.z()));
		Waypoint hovered = forced != null ? forced : waypointAt(mouseX, mouseY);

		menu.clear();
		if (hovered != null) {
			menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.edit"),
					() -> openEditor(hovered, null)));
			menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.teleport"),
					() -> WaypointManager.teleport(minecraft, hovered)));
			menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.delete"),
					() -> WaypointManager.instance().remove(minecraft, hovered.id())));
		} else {
			menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.create_here"),
					() -> openEditor(null, here)));
			menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.teleport_here"),
					() -> WaypointManager.teleportTo(minecraft, here, yUnknown)));
		}
		menu.add(new MenuItem(Component.translatable("screen.sinanmap.menu.manager"),
				() -> minecraft.setScreen(new WaypointListScreen(this))));

		int menuWidth = Math.round(menuWidth() * MENU_SCALE);
		menuX = (int) Math.clamp(mouseX, 0, Math.max(0, width - menuWidth));
		menuY = (int) Math.clamp(mouseY, 0, Math.max(0, height - Math.round(menuHeight() * MENU_SCALE)));
		menuHovered = -1;
		menuOpenedNanos = System.nanoTime();
	}

	private void closeMenu() {
		menu.clear();
		menuHovered = -1;
	}

	private int menuWidth() {
		int textWidth = 0;
		for (MenuItem item : menu) {
			textWidth = Math.max(textWidth, font.width(item.label()));
		}
		return textWidth + MENU_PADDING * 4;
	}

	private int menuHeight() {
		return menu.size() * MENU_ROW_HEIGHT + MENU_V_PADDING * 2;
	}

	private static final long MENU_APPEAR_NANOS = 140_000_000L;

	private long menuOpenedNanos;

	private void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (menu.isEmpty()) {
			return;
		}
		int menuWidth = menuWidth();
		int menuHeight = menuHeight();
		menuHovered = menuIndexAt(mouseX, mouseY);

		float appear = Math.clamp((System.nanoTime() - menuOpenedNanos) / (float) MENU_APPEAR_NANOS,
				0.0F, 1.0F);
		float fade = appear * appear * (3.0F - 2.0F * appear);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(menuX, menuY);
		pose.scale(MENU_SCALE, MENU_SCALE);
		graphics.fill(0, 0, menuWidth, menuHeight, alphaColor(fade, 0xF0101014));
		graphics.fill(0, 0, menuWidth, 1, alphaColor(fade, 0x60FFFFFF));
		graphics.fill(0, menuHeight - 1, menuWidth, menuHeight, alphaColor(fade, 0x60FFFFFF));
		for (int i = 0; i < menu.size(); i++) {
			int rowY = MENU_V_PADDING + i * MENU_ROW_HEIGHT;
			if (i == menuHovered) {
				graphics.fill(0, rowY, menuWidth, rowY + MENU_ROW_HEIGHT,
						alphaColor(fade, 0x40FFFFFF));
			}
			graphics.text(font, menu.get(i).label(), MENU_PADDING * 2,
					rowY + (MENU_ROW_HEIGHT - font.lineHeight + 1) / 2,
					alphaColor(fade, i == menuHovered ? 0xFFFFFFFF : 0xFFDDDDDD), false);
		}
		pose.popMatrix();
	}

	private int menuIndexAt(double mouseX, double mouseY) {
		if (menu.isEmpty()) {
			return -1;
		}
		double localX = (mouseX - menuX) / MENU_SCALE;
		double localY = (mouseY - menuY) / MENU_SCALE;
		if (localX < 0 || localX >= menuWidth()
				|| localY < MENU_V_PADDING || localY >= menuHeight() - MENU_V_PADDING) {
			return -1;
		}
		int index = (int) ((localY - MENU_V_PADDING) / MENU_ROW_HEIGHT);
		return index >= 0 && index < menu.size() ? index : -1;
	}

	private void openEditor(Waypoint editing, WorldPos createdPos) {
		Minecraft.getInstance().setScreen(new WaypointEditScreen(this, editing, createdPos));
	}

	private void updateZoom(double deltaMillis) {
		if (autoZoom) {
			zoom.setTarget(defaultZoom());
		}
		boolean animating = zoom.update(deltaMillis);
		if (zoomAnimating && !animating) {
			zoom.setSlow(false);
			settleZoom();
		}
		zoomAnimating = animating;
	}

	private static final double DEFAULT_BLOCKS_PER_GUI_PIXEL = 2.0;

	private double defaultZoom() {
		return Math.max(1.0, DEFAULT_BLOCKS_PER_GUI_PIXEL / guiScale());
	}

	private double maxVisibleZoom() {
		int device = Math.max(1, Math.max(deviceWidth(), deviceHeight()));
		double limit = Math.min(MAX_BLOCKS_PER_DEVICE_PIXEL, MAX_VISIBLE_BLOCKS / (double) device);
		return Math.max(MIN_ZOOM, limit);
	}

	private static double snapPixelsPerBlock(double requested, boolean magnify) {
		double pixelsPerBlock = 1.0 / requested;
		if (pixelsPerBlock < 1.0 || pixelsPerBlock > SNAP_LIMIT) {
			return requested;
		}
		double snapped = magnify
				? Math.ceil(pixelsPerBlock - 1.0e-9)
				: Math.floor(pixelsPerBlock + 1.0e-9);
		double snappedRequested = 1.0 / Math.max(1.0, snapped);
		double ratio = snappedRequested / requested;
		if (ratio > ZOOM_STEP || ratio < 1.0 / ZOOM_STEP) {
			return requested;
		}
		return snappedRequested;
	}

	private static final double SNAP_LIMIT = 2.0;

	@Override
	public void removed() {
		super.removed();
		panKeys[PAN_UP] = false;
		panKeys[PAN_DOWN] = false;
		panKeys[PAN_LEFT] = false;
		panKeys[PAN_RIGHT] = false;
		lastPanNanos = 0L;
		zoomKeyHold = 0;
		zoomKeyStartNanos = 0L;
		closeJump();
		colorProvider.setViewDimension(null);
		closePopups();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!menu.isEmpty()) {
			int index = menuIndexAt(event.x(), event.y());
			MenuItem item = index >= 0 ? menu.get(index) : null;
			closeMenu();
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			if (item != null) {
				item.action().run();
			}
			return true;
		}
		if (event.button() == 1) {
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			closePopups();
			int row = panelOpen && panelContains(event.x(), event.y())
					? panelRowAt(event.y()) : -1;
			if (row >= 0) {
				openMenu(event.x(), event.y(), panelRows.get(row));
			} else {
				openMenu(event.x(), event.y());
			}
			return true;
		}
		if (event.button() == 0) {
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			overlayDragCaptured = overlayContains(event.x(), event.y());
			inertiaX = 0.0;
			inertiaZ = 0.0;
			flushDragVelocity();
		}
		if (hoveredButton >= 0) {
			pressedButton = hoveredButton;
			holdStartNanos = 0L;
			activate(hoveredButton);
			return true;
		}
		if (event.button() == 0 && handlePopupClick(event)) {
			return true;
		}
		if (handleOverlayClick(event, doubleClick)) {
			return true;
		}
		Waypoint hit = waypointAt(event.x(), event.y());
		if (hit != null) {
			WaypointManager.instance().select(hit.id());
			if (doubleClick) {
				openEditor(hit, null);
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void tickButtonHold(long now) {
		if (pressedButton != BUTTON_ZOOM_IN && pressedButton != BUTTON_ZOOM_OUT) {
			holdStartNanos = 0L;
			return;
		}
		if (holdStartNanos == 0L) {
			holdStartNanos = now;
			holdBaseTarget = zoom.target();
			return;
		}
		long elapsed = now - holdStartNanos;
		if (elapsed <= 0L) {
			return;
		}
		double perStep = pressedButton == BUTTON_ZOOM_IN ? 1.0 / HOLD_ZOOM_STEP : HOLD_ZOOM_STEP;
		double steps = elapsed / (double) HOLD_STEP_NANOS;
		stepZoomTo(holdBaseTarget * Math.pow(perStep, steps), width / 2.0, height / 2.0, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (!menu.isEmpty()) {
			if (event.button() == 0) {
				closeMenu();
			}
			return true;
		}
		if (event.button() != 0) {
			return super.mouseDragged(event, dragX, dragY);
		}
		if (layerDragging) {
			setLayerFromMouse(event.x());
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			return true;
		}
		if (pressedButton >= 0) {
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			return true;
		}
		if (overlayDragCaptured) {
			lastCursorGuiX = event.x();
			lastCursorGuiY = event.y();
			return true;
		}
		dragging = true;
		double dx = event.x() - lastCursorGuiX;
		double dy = event.y() - lastCursorGuiY;
		lastCursorGuiX = event.x();
		lastCursorGuiY = event.y();

		if (wrapGuardFrames > 0) {
			wrapGuardFrames--;
			if (Math.abs(dx) > width * 0.5 || Math.abs(dy) > height * 0.5) {
				return true;
			}
		}

		double perGui = blocksPerGui();
		double moveX = -dx * perGui;
		double moveZ = -dy * perGui;
		panBy(moveX, moveZ);
		rememberDragVelocity(moveX, moveZ);
		wrapCursorIfAtEdge();
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		pressedButton = -1;
		holdStartNanos = 0L;
		overlayDragCaptured = false;
		layerDragging = false;
		if (event.button() == 0) {
			dragging = false;
			flushDragVelocity();
		}
		return super.mouseReleased(event);
	}

	private void rememberDragVelocity(double moveX, double moveZ) {
		long now = System.nanoTime();
		if (dragSampleNanos == 0L) {
			dragSampleNanos = now;
			return;
		}
		dragSampleX += moveX;
		dragSampleZ += moveZ;
		if (now - dragSampleNanos < DRAG_SAMPLE_NANOS) {
			return;
		}
		settleDragVelocity(now);
	}

	private void settleDragVelocity(long nowNanos) {
		double seconds = (nowNanos - dragSampleNanos) / 1.0e9;
		if (seconds > 1.0e-3) {
			inertiaX = dragSampleX / seconds;
			inertiaZ = dragSampleZ / seconds;
		}
		dragSampleNanos = nowNanos;
		dragSampleX = 0.0;
		dragSampleZ = 0.0;
	}

	private void flushDragVelocity() {
		if (dragSampleNanos != 0L) {
			settleDragVelocity(System.nanoTime());
		}
		dragSampleNanos = 0L;
		dragSampleX = 0.0;
		dragSampleZ = 0.0;
	}

	private void applyInertia(double deltaMillis) {
		if (dragging) {
			return;
		}
		double perGui = blocksPerGui();
		double screenSpeed = Math.hypot(inertiaX, inertiaZ) / Math.max(1.0e-6, perGui);
		if (screenSpeed < INERTIA_MIN_PIXELS_PER_SECOND) {
			inertiaX = 0.0;
			inertiaZ = 0.0;
			return;
		}
		double seconds = Math.clamp(deltaMillis, 0.0, 100.0) / 1000.0;
		panBy(inertiaX * seconds, inertiaZ * seconds);
		double decay = Math.pow(INERTIA_DECAY_PER_SECOND, seconds);
		inertiaX *= decay;
		inertiaZ *= decay;
	}

	private final int[] monitorXBuffer = new int[1];
	private final int[] monitorYBuffer = new int[1];
	private final int[] monitorWidthBuffer = new int[1];
	private final int[] monitorHeightBuffer = new int[1];
	private int monitorLeft;
	private int monitorTop;
	private int monitorWidth;
	private int monitorHeight;
	private long monitorCacheNanos;

	private static final long MONITOR_CACHE_NANOS = 500_000_000L;

	private void wrapCursorIfAtEdge() {
		Minecraft minecraft = Minecraft.getInstance();
		Window window = minecraft.getWindow();
		MouseHandler mouse = minecraft.mouseHandler;

		long now = System.nanoTime();
		if (monitorCacheNanos == 0L || now - monitorCacheNanos >= MONITOR_CACHE_NANOS) {
			monitorCacheNanos = now;
			long monitor = GLFW.glfwGetWindowMonitor(window.handle());
			if (monitor == 0L) {
				monitor = GLFW.glfwGetPrimaryMonitor();
			}
			GLFW.glfwGetMonitorWorkarea(monitor, monitorXBuffer, monitorYBuffer, monitorWidthBuffer, monitorHeightBuffer);
			monitorLeft = monitorXBuffer[0];
			monitorTop = monitorYBuffer[0];
			monitorWidth = monitorWidthBuffer[0];
			monitorHeight = monitorHeightBuffer[0];
		}

		double left = monitorLeft - window.getX();
		double top = monitorTop - window.getY();
		double right = left + monitorWidth;
		double bottom = top + monitorHeight;
		if (right - left <= 2.0 * EDGE_WRAP_MARGIN || bottom - top <= 2.0 * EDGE_WRAP_MARGIN) {
			return;
		}
		double x = mouse.xpos();
		double y = mouse.ypos();

		double wrappedX = x <= left + EDGE_WRAP_MARGIN ? right - EDGE_WRAP_MARGIN
				: x >= right - EDGE_WRAP_MARGIN ? left + EDGE_WRAP_MARGIN : x;
		double wrappedY = y <= top + EDGE_WRAP_MARGIN ? bottom - EDGE_WRAP_MARGIN
				: y >= bottom - EDGE_WRAP_MARGIN ? top + EDGE_WRAP_MARGIN : y;
		if (wrappedX == x && wrappedY == y) {
			return;
		}
		GLFW.glfwSetCursorPos(window.handle(), wrappedX, wrappedY);
		wrapGuardFrames = WRAP_GUARD_FRAMES;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (panelOpen && panelContains(mouseX, mouseY)) {
			panelScroll = (int) Math.clamp(panelScroll - vertical * PANEL_ROW_HEIGHT, 0, panelMaxScroll());
			return true;
		}
		if (!menu.isEmpty()) {
			closeMenu();
			return true;
		}
		if (vertical == 0.0) {
			return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
		}
		zoomAt(mouseX, mouseY, vertical);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!menu.isEmpty() && event.isEscape()) {
			closeMenu();
			return true;
		}
		if (event.isEscape() && (panelOpen || jumpOpen || dimensionOpen || layerOpen)) {
			closeInputs();
			return true;
		}
		SinanTextField focused = focusedField();
		if (focused != null) {
			return consumeInputKey(event, focused);
		}
		return switch (event.input()) {
			case GLFW.GLFW_KEY_UP -> pressPanKey(PAN_UP);
			case GLFW.GLFW_KEY_DOWN -> pressPanKey(PAN_DOWN);
			case GLFW.GLFW_KEY_LEFT -> pressPanKey(PAN_LEFT);
			case GLFW.GLFW_KEY_RIGHT -> pressPanKey(PAN_RIGHT);
			case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> pressZoomKey(false);
			case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> pressZoomKey(true);
			default -> super.keyPressed(event);
		};
	}

	private boolean zoomStepAtScreenCenter(double factor) {
		stepZoomAt(width / 2.0, height / 2.0, factor);
		return true;
	}

	private boolean pressZoomKey(boolean zoomIn) {
		int dir = zoomIn ? 1 : 2;
		if (zoomKeyHold == dir) {
			return true;
		}
		zoomKeyHold = dir;
		zoomKeyStartNanos = System.nanoTime();
		boolean acted = zoomStepAtScreenCenter(zoomIn ? 1.0 / ZOOM_STEP : ZOOM_STEP);
		zoomKeyBaseTarget = zoom.target();
		return acted;
	}

	private void tickZoomKeys(long now) {
		if (zoomKeyHold == 0) {
			return;
		}
		double perStep = zoomKeyHold == 1 ? 1.0 / HOLD_ZOOM_STEP : HOLD_ZOOM_STEP;
		double steps = (now - zoomKeyStartNanos) / (double) HOLD_STEP_NANOS;
		stepZoomTo(zoomKeyBaseTarget * Math.pow(perStep, steps), width / 2.0, height / 2.0, false);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		switch (event.input()) {
			case GLFW.GLFW_KEY_UP -> panKeys[PAN_UP] = false;
			case GLFW.GLFW_KEY_DOWN -> panKeys[PAN_DOWN] = false;
			case GLFW.GLFW_KEY_LEFT -> panKeys[PAN_LEFT] = false;
			case GLFW.GLFW_KEY_RIGHT -> panKeys[PAN_RIGHT] = false;
			case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT,
					GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> zoomKeyHold = 0;
			default -> {
				return super.keyReleased(event);
			}
		}
		return true;
	}

	private boolean pressPanKey(int key) {
		if (panKeys[key]) {
			return true;
		}
		boolean idle = !panKeys[PAN_UP] && !panKeys[PAN_DOWN] && !panKeys[PAN_LEFT] && !panKeys[PAN_RIGHT];
		panKeys[key] = true;
		long now = System.nanoTime();
		lastPanNanos = now;
		if (idle) {
			panPressNanos = now;
		}
		return true;
	}

	private void tickPanKeys(long now) {
		if (!Minecraft.getInstance().getWindow().isFocused()) {
			panKeys[PAN_UP] = false;
			panKeys[PAN_DOWN] = false;
			panKeys[PAN_LEFT] = false;
			panKeys[PAN_RIGHT] = false;
		}
		int dirX = (panKeys[PAN_RIGHT] ? 1 : 0) - (panKeys[PAN_LEFT] ? 1 : 0);
		int dirZ = (panKeys[PAN_DOWN] ? 1 : 0) - (panKeys[PAN_UP] ? 1 : 0);
		if (dirX == 0 && dirZ == 0) {
			lastPanNanos = 0L;
			panPressNanos = 0L;
			return;
		}
		if (lastPanNanos == 0L) {
			lastPanNanos = now;
			return;
		}
		long elapsed = now - lastPanNanos;
		if (elapsed <= 0L) {
			return;
		}
		lastPanNanos = now;
		double seconds = Math.min(elapsed, PAN_MAX_FRAME_NANOS) / 1.0e9;
		double ramp = Math.clamp((now - panPressNanos) / (double) PAN_RAMP_NANOS, 0.0, 1.0);
		double speed = PAN_SCREENS_PER_SECOND * ramp * ramp;
		double perGui = blocksPerGui();
		panBy(dirX * seconds * speed * width * perGui,
				dirZ * seconds * speed * height * perGui);
	}

	private boolean consumeInputKey(KeyEvent event, SinanTextField field) {
		if ((event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
				&& field == jumpBox) {
			commitJump();
			return true;
		}
		if ((event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
				&& field == layerBox) {
			applyLayerInput();
			blurFields();
			return true;
		}
		field.keyPressed(event);
		return true;
	}

	private SinanTextField focusedField() {
		if (searchBox != null && searchBox.isFocused()) {
			return searchBox;
		}
		if (jumpBox != null && jumpBox.isFocused()) {
			return jumpBox;
		}
		if (dimensionSearchBox != null && dimensionSearchBox.isFocused()) {
			return dimensionSearchBox;
		}
		if (layerBox != null && layerBox.isFocused()) {
			return layerBox;
		}
		return null;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		SinanTextField field = focusedField();
		if (field != null) {
			field.charTyped(event);
			return true;
		}
		return super.charTyped(event);
	}

	private void closeInputs() {
		if (dimensionOpen || layerOpen) {
			closePopups();
			return;
		}
		if (jumpOpen) {
			closeJump();
			return;
		}
		if (panelOpen) {
			closePanel();
		}
	}

	private void panBy(double dxBlocks, double dzBlocks) {
		centerAnimActive = false;
		reanchorViewCenter();
		viewCenterOn(viewCenterX() + dxBlocks, viewCenterZ() + dzBlocks);
	}

	private void reanchorViewCenter() {
		if (!anchoring) {
			return;
		}
		double perGui = blocksPerGui();
		viewCenterOn(
				originWorldX() + (width / 2.0 - originGuiX()) * perGui,
				originWorldZ() + (height / 2.0 - originGuiZ()) * perGui);
		anchoring = false;
	}

	private void zoomAt(double guiX, double guiY, double vertical) {
		stepZoomAt(guiX, guiY, vertical > 0.0 ? 1.0 / ZOOM_STEP : ZOOM_STEP);
	}

	private void stepZoomAt(double guiX, double guiY, double factor) {
		stepZoomTo(zoom.target() * factor, guiX, guiY, true);
	}

	private void stepZoomTo(double requested, double guiX, double guiY, boolean snap) {
		double current = zoom.target();
		double next = Math.clamp(snap ? snapPixelsPerBlock(requested, requested < current) : requested,
				MIN_ZOOM, maxVisibleZoom());
		boolean wasAuto = autoZoom;
		if (next == current && !wasAuto) {
			return;
		}

		autoZoom = false;
		zoom.setTarget(next);
		if (zoomAnimating) {
			zoomAnimating = false;
			zoom.setSlow(false);
		}
		centerAnimActive = false;
		inertiaX = 0.0;
		inertiaZ = 0.0;
		flushDragVelocity();

		BlockPoint anchor = worldAtGui(guiX, guiY);
		anchorWorldX = anchor.x();
		anchorWorldZ = anchor.z();
		anchorGuiX = guiX;
		anchorGuiY = guiY;
		anchoring = true;

		if (wasAuto) {
			LOGGER.info("世界地图缩放 | 自动 → 手动（每设备像素 {} 方块）", "%.3f".formatted(next));
		}
	}

	private void startLayerTransition(int fromLayer, int toLayer) {
		boolean deeper = LayerSelector.isDeeper(fromLayer, toLayer);
		double factor = deeper ? LAYER_PULSE : 1.0 / LAYER_PULSE;
		double pulsed = Math.clamp(zoom.target() * factor, MIN_ZOOM, maxVisibleZoom());
		zoom.snapCurrent(pulsed);
	}

	private void settleZoom() {
		reanchorViewCenter();
	}

	private void ensureLevel() {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == lastLevel) {
			return;
		}
		boolean switched = lastLevel != null;
		lastLevel = level;
		tiles.ensureLevel(level);
		tiles.ensureWorld(MapStorage.currentRoot(Minecraft.getInstance()));
		coarseNoData.clear();
		seenPages.clear();
		coarseNoDataClearedNanos = 0L;
		fillOrder = null;
		viewMaxX = Integer.MIN_VALUE;
		viewMaxZ = Integer.MIN_VALUE;
		if (switched) {
			lastLayer = Integer.MAX_VALUE;
		}
	}

	private void fillView(double deltaMillis) {
		long t0 = System.nanoTime();
		updateTerrainTier();
		updatePageRange();
		tiles.setProtectedRange(currentLayer, pageMinX, pageMinZ, pageMaxX, pageMaxZ);
		colorProvider.beginWarm(warmBudgetNanos(deltaMillis));
		long t1 = System.nanoTime();
		tiles.retryUnexplored(System.nanoTime());
		long t2 = System.nanoTime();


		int viewCenterPageX = Math.floorDiv((int) Math.floor(viewCenterX()), WorldTilePages.PAGE_BLOCKS);
		int viewCenterPageZ = Math.floorDiv((int) Math.floor(viewCenterZ()), WorldTilePages.PAGE_BLOCKS);
		int playerPageX = playerPageX();
		int playerPageZ = playerPageZ();
		boolean playerNearCenter = Math.abs(playerPageX - viewCenterPageX) <= 1
				&& Math.abs(playerPageZ - viewCenterPageZ) <= 1;
		int centerPageX = playerNearCenter ? playerPageX : viewCenterPageX;
		int centerPageZ = playerNearCenter ? playerPageZ : viewCenterPageZ;
		if (fillOrder == null || centerPageX != fillOrderCenterPageX || centerPageZ != fillOrderCenterPageZ) {
			rebuildFillOrders(centerPageX, centerPageZ);
		}
		if (playerNearCenter) {
			tiles.setFocusChunk(playerChunkX(), playerChunkZ());
		} else {
			tiles.setFocusChunk(centerPageX * WorldTilePages.PAGE_CHUNKS + WorldTilePages.PAGE_CHUNKS / 2,
					centerPageZ * WorldTilePages.PAGE_CHUNKS + WorldTilePages.PAGE_CHUNKS / 2);
		}
		long t3 = System.nanoTime();

		int nightAlpha = frameNightAlpha = currentNightAlpha();

		boolean wantDay = nightAlpha < 255;
		boolean wantNight = nightAlpha > 0;

		boolean coarse = coarseMode();
		if (coarse) {
			int visited = 0;
			boolean coarseFedOne = false;
			for (long cell : coarseOrder) {
				if (coarseFedOne) {
					break;
				}
				int pageX = (int) (cell >> 32);
				int pageZ = (int) cell;
				if (!tiles.coarsePending(currentLayer, terrainTier, pageX, pageZ)) {
					continue;
				}
				if (visited >= COARSE_VISIT_PER_FRAME) {
					break;
				}
				visited++;
				if (tiles.fillCoarse(currentLayer, terrainTier, pageX, pageZ, COARSE_PIXELS_PER_PAGE)) {
					coarseFedOne = true;
					if (uploadsThisFrame < MAX_UPLOADS_PER_FRAME
							&& tiles.uploadCoarse(currentLayer, terrainTier, pageX, pageZ, wantDay, wantNight)) {
						uploadsThisFrame++;
					}
				}
			}
			if (uploadsThisFrame < MAX_UPLOADS_PER_FRAME) {
				for (long cell : coarseOrder) {
					if (uploadsThisFrame >= MAX_UPLOADS_PER_FRAME) {
						break;
					}
					if (tiles.uploadCoarse(currentLayer, terrainTier, (int) (cell >> 32), (int) cell,
							wantDay, wantNight)) {
						uploadsThisFrame++;
					}
				}
			}
		}

		long pageNanos = 0;
		long fillNanos = 0;
		long uploadNanos = 0;
		int filledPages = 0;
		int inFlight = tiles.fillingCount(currentLayer);
		int maxFillingPerFrame = settings.effectiveFillingPagesPerFrame();
		int maxFillingPages = settings.effectiveFillingPages();
		int chunksPerVisit = settings.effectiveChunksPerVisit();
		int totalCells = fillOrder.length;
		for (int step = 0; step < totalCells; step++) {
			long cell = fillOrder[(fillStartIndex + step) % totalCells];
			int pageX = (int) (cell >> 32);
			int pageZ = (int) cell;
			if (coarse && terrainTier == WorldTilePages.COARSE_TIER_8) {
				continue;
			}
			if (!mayHaveData(pageX, pageZ) && tiles.find(currentLayer, pageX, pageZ) == null) {
				continue;
			}
			long p0 = System.nanoTime();
			TilePage page = tiles.find(currentLayer, pageX, pageZ);
			if (page == null) {
				if (!tiles.contains(currentLayer, pageX, pageZ)) {
					if (leafCreatesThisFrame >= MAX_LEAF_CREATES_PER_FRAME) {
						continue;
					}
					leafCreatesThisFrame++;
				}
				page = tiles.page(currentLayer, pageX, pageZ);
			}
			long p1 = System.nanoTime();
			boolean warmSpent = colorProvider.isWarmSpent();
			if (warmSpent) {
				warmSpentSkips++;
			}
			if (terrainTier != WorldTilePages.COARSE_TIER_8 && filledPages < maxFillingPerFrame
					&& !warmSpent && tiles.hasWork(page)
					&& (tiles.started(page) || inFlight < maxFillingPages)) {
				boolean any = false;
				for (int pass = 0; pass < MAX_FILL_PASSES_PER_PAGE
						&& !colorProvider.isWarmSpent() && tiles.hasWork(page); pass++) {
					int paintedBefore = tiles.framePaints();
					boolean progressed = tiles.fillSome(page, chunksPerVisit);
					any |= progressed;
					if (!progressed || tiles.framePaints() == paintedBefore) {
						break;
					}
				}
				if (any) {
					filledPages++;
				}
			}
			long p2 = System.nanoTime();
			if (uploadsThisFrame < MAX_UPLOADS_PER_FRAME
					&& tiles.upload(page, wantDay, wantNight)) {
				uploadsThisFrame++;
			}
			long p3 = System.nanoTime();
			pageNanos += p1 - p0;
			fillNanos += p2 - p1;
			uploadNanos += p3 - p2;
		}
		if (filledPages > 0 && totalCells > 0) {
			fillStartIndex = (fillStartIndex + filledPages) % totalCells;
		}
		long t4 = System.nanoTime();
		layoutNanosSum += t1 - t0;
		retryNanosSum += t2 - t1;
		orderNanosSum += t3 - t2;
		pageNanosSum += pageNanos;
		stepNanosSum += fillNanos;
		uploadNanosSum += uploadNanos;
		fillViewNanosSum += t4 - t0;
		if (ClientChunkColorProvider.STATS_ENABLED) {
			colorProvider.stats().recordFillView(t4 - t0);
			updateScreenFillStat();
		}
	}

	private long layoutNanosSum;
	private long retryNanosSum;
	private long orderNanosSum;
	private long pageNanosSum;
	private long stepNanosSum;
	private long uploadNanosSum;
	private long fillViewNanosSum;

	private int warmSpentSkips;

	private int screenFillTier;
	private long screenFillStartNanos;
	private double screenFillLeafSeconds = -1.0;
	private double screenFill2Seconds = -1.0;
	private double screenFill4Seconds = -1.0;

	private long coarseFirstStartNanos;
	private int coarseFirstPageX;
	private int coarseFirstPageZ;
	private double coarseFirst2Seconds = -1.0;
	private double coarseFirst4Seconds = -1.0;

	private void updateScreenFillStat() {
		int tier = terrainTier;
		long now = System.nanoTime();
		if (tier != screenFillTier) {
			screenFillTier = tier;
			screenFillStartNanos = 0L;
			coarseFirstStartNanos = 0L;
			if (tier > 1) {
				coarseFirstStartNanos = now;
				coarseFirstPageX = Math.floorDiv(fillOrderCenterPageX, WorldTilePages.COARSE_PACK);
				coarseFirstPageZ = Math.floorDiv(fillOrderCenterPageZ, WorldTilePages.COARSE_PACK);
			}
		}
		if (coarseFirstStartNanos != 0L
				&& tiles.coarseHasRealTerrain(currentLayer, tier, coarseFirstPageX, coarseFirstPageZ)) {
			double seconds = (now - coarseFirstStartNanos) / 1.0e9;
			if (tier == 2) {
				coarseFirst2Seconds = seconds;
			} else {
				coarseFirst4Seconds = seconds;
			}
			coarseFirstStartNanos = 0L;
		}
		if (!viewHasUnfinishedPages(tier)) {
			if (screenFillStartNanos != 0L) {
				double seconds = (now - screenFillStartNanos) / 1.0e9;
				switch (tier) {
					case 1 -> screenFillLeafSeconds = seconds;
					case 2 -> screenFill2Seconds = seconds;
					default -> screenFill4Seconds = seconds;
				}
			}
			screenFillStartNanos = 0L;
		} else if (screenFillStartNanos == 0L) {
			screenFillStartNanos = now;
		}
	}

	private boolean viewHasUnfinishedPages(int tier) {
		int pack = WorldTilePages.COARSE_PACK;
		for (int pageZ = viewMinZ; pageZ <= viewMaxZ; pageZ++) {
			for (int pageX = viewMinX; pageX <= viewMaxX; pageX++) {
				if (tier > 1) {
					if (tiles.coarseUnfinished(currentLayer, tier,
							Math.floorDiv(pageX, pack), Math.floorDiv(pageZ, pack))) {
						return true;
					}
				} else {
					TilePage page = tiles.find(currentLayer, pageX, pageZ);
					if (page != null && tiles.hasWork(page)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static final double TIER4_BLOCKS_PER_DEVICE_PIXEL = 4.0;
	private static final double TIER8_BLOCKS_PER_DEVICE_PIXEL = 12.0;

	private static final double TIER_HYSTERESIS = 0.9;

	private void updateTerrainTier() {
		double perDevicePixel = zoom.current();
		int tier;
		if (perDevicePixel >= TIER8_BLOCKS_PER_DEVICE_PIXEL) {
			tier = WorldTilePages.COARSE_TIER_8;
		} else if (perDevicePixel >= TIER4_BLOCKS_PER_DEVICE_PIXEL) {
			tier = terrainTier == WorldTilePages.COARSE_TIER_8
					&& perDevicePixel >= TIER8_BLOCKS_PER_DEVICE_PIXEL * TIER_HYSTERESIS
					? WorldTilePages.COARSE_TIER_8 : WorldTilePages.COARSE_TIER_4;
		} else {
			tier = terrainTier == WorldTilePages.COARSE_TIER_4
					&& perDevicePixel >= TIER4_BLOCKS_PER_DEVICE_PIXEL * TIER_HYSTERESIS
					? WorldTilePages.COARSE_TIER_4 : 1;
		}
		tier = Math.min(tier, settings.mapDetailTier());
		if (tier != terrainTier) {
			LOGGER.info("世界地图档位切换 | {} → {} 方块每像素 | 每设备像素 {} 方块（每 GUI 像素 {} 方块）",
					terrainTier, tier, perDevicePixel, blocksPerGui());
			terrainTier = tier;
		}
	}

	private static final int COARSE_VISIT_PER_FRAME = 8;

	private static final int COARSE_PIXELS_PER_PAGE = 4096;

	private boolean coarseMode() {
		return terrainTier > 1;
	}


	private static int loadedGuardChunks() {
		int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
		return Math.max(24, renderDistance + 4);
	}

	private final Set<Long> seenPages = new HashSet<>();

	private final LongOpenHashSet coarseNoData = new LongOpenHashSet();

	private long coarseNoDataClearedNanos;

	private static final long COARSE_NO_DATA_TTL_NANOS = 8_000_000_000L;

	private boolean mayHaveData(int pageX, int pageZ) {
		long key = (long) pageX << 32 | pageZ & 0xFFFFFFFFL;
		if (seenPages.contains(key)) {
			return true;
		}
		if (colorProvider.viewingForeignDimension()) {
			if (!foreignPageHasData(pageX, pageZ)) {
				return false;
			}
			seenPages.add(key);
			return true;
		}
		if (pageNearPlayer(pageX, pageZ)) {
			seenPages.add(key);
			return true;
		}
		return WorldSaveChunks.hasRegion(Minecraft.getInstance(),
				pageX * WorldTilePages.PAGE_CHUNKS, pageZ * WorldTilePages.PAGE_CHUNKS);
	}

	private boolean foreignPageHasData(int pageX, int pageZ) {
		int side = WorldTilePages.PAGE_CHUNKS;
		int baseX = pageX * side;
		int baseZ = pageZ * side;
		for (int gx = 0; gx < 5; gx++) {
			int cx = baseX + Math.min(side - 1, gx * side / 4);
			for (int gz = 0; gz < 5; gz++) {
				int cz = baseZ + Math.min(side - 1, gz * side / 4);
				if (colorProvider.ownStorageMayHaveData(cx, cz)) {
					return true;
				}
			}
		}
		return WorldSaveChunks.hasRegion(Minecraft.getInstance(), currentDimension(), baseX, baseZ);
	}

	private boolean pageNearPlayer(int pageX, int pageZ) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return false;
		}
		int chunkX = pageX * WorldTilePages.PAGE_CHUNKS;
		int chunkZ = pageZ * WorldTilePages.PAGE_CHUNKS;
		int guard = loadedGuardChunks();
		return Math.abs(chunkX + WorldTilePages.PAGE_CHUNKS / 2 - (player.getBlockX() >> 4)) <= guard
				&& Math.abs(chunkZ + WorldTilePages.PAGE_CHUNKS / 2 - (player.getBlockZ() >> 4)) <= guard;
	}

	private boolean coarseMayHaveData(int packX, int packZ) {
		int pack = WorldTilePages.COARSE_PACK;
		for (int dz = 0; dz < pack; dz++) {
			for (int dx = 0; dx < pack; dx++) {
				if (mayHaveData(packX * pack + dx, packZ * pack + dz)) {
					return true;
				}
			}
		}
		return false;
	}

	private boolean coarsePageNearPlayer(int packX, int packZ) {
		int pack = WorldTilePages.COARSE_PACK;
		for (int dz = 0; dz < pack; dz++) {
			for (int dx = 0; dx < pack; dx++) {
				if (pageNearPlayer(packX * pack + dx, packZ * pack + dz)) {
					return true;
				}
			}
		}
		return false;
	}

	private boolean couldStillHaveData(boolean paintedTerrain, int pageX, int pageZ) {
		return paintedTerrain || mayHaveData(pageX, pageZ);
	}

	private boolean coarseCouldStillHaveData(boolean paintedTerrain, int packX, int packZ) {
		return paintedTerrain || coarseMayHaveData(packX, packZ);
	}

	private static final long COMPOSITION_LOG_NANOS = 1_000_000_000L;
	private long lastCompositionLogNanos;

	private long fillNanosSum;
	private long fillNanosMax;
	private long refreshNanosSum;
	private long refreshNanosMax;
	private long drawNanosSum;
	private long drawNanosMax;
	private long frameNanosMax;
	private int framesThisSecond;

	private void logComposition() {
		long now = System.nanoTime();
		if (now - lastCompositionLogNanos < COMPOSITION_LOG_NANOS) {
			return;
		}
		lastCompositionLogNanos = now;
		int terrain = 0;
		int holes = 0;
		int undecided = 0;
		int pages = 0;
		int pending = 0;
		for (int pageZ = viewMinZ; pageZ <= viewMaxZ; pageZ++) {
			for (int pageX = viewMinX; pageX <= viewMaxX; pageX++) {
				TilePage page = tiles.find(currentLayer, pageX, pageZ);
				if (page == null) {
					continue;
				}
				pages++;
				int painted = page.terrainCount();
				int decided = page.decidedCount();
				terrain += painted;
				holes += decided - painted;
				undecided += WorldTilePages.PAGE_CHUNKS * WorldTilePages.PAGE_CHUNKS - decided;
				pending += page.pendingCount();
			}
		}
		int pendingInFillOrder = 0;
		if (fillOrder != null) {
			for (long cell : fillOrder) {
				TilePage page = tiles.find(currentLayer, (int) (cell >> 32), (int) cell);
				if (page != null) {
					pendingInFillOrder += page.pendingCount();
				}
			}
		}
		int frames = Math.max(framesThisSecond, 1);
		LOGGER.info("世界地图耗时 | 帧={} | 每帧 ms 总={}/{} 填充={}/{} 作废补画={}/{} 绘制={}/{}"
						+ " | 本秒填充内 ms：范围={} 重试={} 排页={} 建页={} 填={} 上传={}"
						+ " | 本秒 问={} 画={} 空洞={} 没定论={} 扫={} 命中={} 预算停={} | 待补={}（顺序内 {}）",
				frames,
				ms((fillNanosSum + refreshNanosSum + drawNanosSum) / frames), ms(frameNanosMax),
				ms(fillNanosSum / frames), ms(fillNanosMax),
				ms(refreshNanosSum / frames), ms(refreshNanosMax),
				ms(drawNanosSum / frames), ms(drawNanosMax),
				ms(layoutNanosSum), ms(retryNanosSum), ms(orderNanosSum),
				ms(pageNanosSum), ms(stepNanosSum), ms(uploadNanosSum),
				tiles.frameAsks(), tiles.framePaints(), tiles.frameHoles(), tiles.frameNotDecided(),
				tiles.frameProbes(), tiles.frameMarked(), tiles.frameBudgetOut(),
				pending, pendingInFillOrder);
		if (ClientChunkColorProvider.STATS_ENABLED) {
			ClientChunkColorProvider.MapStats stats = colorProvider.stats();
			long surfaceCount = Math.max(stats.surfaceCount, 1);
			long layeredCount = Math.max(stats.layeredCount, 1);
			long caveRealtimeCount = Math.max(stats.caveRealtimeCount, 1);
			long caveBackgroundCount = Math.max(stats.caveBackgroundCount.sum(), 1);
			long fillSomeCount = Math.max(stats.fillSomeCount, 1);
			long fillCoarseCount = Math.max(stats.fillCoarseCount, 1);
			long fillViewCount = Math.max(stats.fillViewCount, 1);
			LOGGER.info("世界地图计量 | 采样={}µs/块(最大 {}) 次数={} | 分层={}µs/次 次数={}"
							+ " | 洞穴实时={}µs/次 次数={} 洞穴后台={}µs/块 次数={}(最大 {})"
							+ " | 叶页填充={}ms/次(写 {} 块) 次数={}"
							+ " | 粗页填充={}ms/次(降采样 {}px / 回落 {}px, 回落 {}ms) 次数={}"
							+ " | 填满一屏 叶={}s 2档={}s 4档={}s | 粗页首图 2档={}s 4档={}s | fillView={}ms/帧(最大 {})",
					us(stats.surfaceNanosSum / surfaceCount), us(stats.surfaceNanosMax), stats.surfaceCount,
					us(stats.layeredNanosSum / layeredCount), stats.layeredCount,
					us(stats.caveRealtimeNanosSum / caveRealtimeCount), stats.caveRealtimeCount,
					us(stats.caveBackgroundNanos.sum() / caveBackgroundCount), stats.caveBackgroundCount.sum(),
					us(stats.caveBackgroundNanosMax.get()),
					ms(stats.fillSomeNanosSum / fillSomeCount), stats.fillSomeChunks, stats.fillSomeCount,
					ms(stats.fillCoarseNanosSum / fillCoarseCount), stats.coarseDownsamplePixels,
					stats.coarseFallbackPixels, ms(stats.coarseFallbackNanos), stats.fillCoarseCount,
					sec(screenFillLeafSeconds), sec(screenFill2Seconds), sec(screenFill4Seconds),
					sec(coarseFirst2Seconds), sec(coarseFirst4Seconds),
					ms(stats.fillViewNanosSum / fillViewCount), ms(stats.fillViewNanosMax));
			stats.reset();
		}
		fillNanosSum = 0;
		fillNanosMax = 0;
		refreshNanosSum = 0;
		refreshNanosMax = 0;
		drawNanosSum = 0;
		drawNanosMax = 0;
		frameNanosMax = 0;
		framesThisSecond = 0;
		layoutNanosSum = 0;
		retryNanosSum = 0;
		orderNanosSum = 0;
		pageNanosSum = 0;
		stepNanosSum = 0;
		uploadNanosSum = 0;
		fillViewNanosSum = 0;
		warmSpentSkips = 0;
		tiles.resetFrameCounters();
		if (pages == 0) {
			return;
		}
		int pack = WorldTilePages.COARSE_PACK;
		int packMinX = Math.floorDiv(viewMinX, pack);
		int packMinZ = Math.floorDiv(viewMinZ, pack);
		int packMaxX = Math.floorDiv(viewMaxX, pack);
		int packMaxZ = Math.floorDiv(viewMaxZ, pack);
		int coarseVisible = (packMaxX - packMinX + 1) * (packMaxZ - packMinZ + 1);
		int missingWithData = 0;
		int missingNoData = 0;
		int builtUnfinished = 0;
		if (coarseMode()) {
			for (int pz = packMinZ; pz <= packMaxZ; pz++) {
				for (int px = packMinX; px <= packMaxX; px++) {
					if (tiles.findCoarse(currentLayer, terrainTier, px, pz) == null) {
						if (coarseMayHaveData(px, pz)) {
							missingWithData++;
						} else {
							missingNoData++;
						}
					} else if (tiles.coarseUnfinished(currentLayer, terrainTier, px, pz)) {
						builtUnfinished++;
					}
				}
			}
		}
		LOGGER.info("世界地图填充 | 视野内页={} | 档={} 方块每像素 粗页模式={} 可见粗页={} 已建粗页={}"
					+ " | 粗页明细 未建有数据={} 未建无数据={} 负表={} 已建未铺完={}"
					+ " | 地形块={} 空洞={} 还没问={} | 本秒暖预算停={} | 夜色={} 层={}",
			pages, terrainTier, coarseMode(), coarseVisible, tiles.coarseCount(terrainTier),
			missingWithData, missingNoData, coarseNoData.size(), builtUnfinished,
			terrain, holes, undecided, warmSpentSkips, nightAlpha(), describeLayer(currentLayer));
	}

	private int nightAlpha() {
		return frameNightAlpha;
	}

	private int frameNightAlpha;

	private int currentNightAlpha() {
		return (int) Math.round(colorProvider.skyDarkenFraction() * 255.0);
	}

	private static long warmBudgetNanos(double deltaMillis) {
		double millis = deltaMillis * WARM_BUDGET_RATIO;
		if (deltaMillis > 33.0) {
			millis = Math.min(millis, 3.0);
		}
		millis = Math.clamp(millis, WARM_BUDGET_MIN_MILLIS, WARM_BUDGET_MAX_MILLIS);
		return (long) (millis * 1.0e6);
	}

	private void updatePageRange() {
		double perGui = blocksPerGui();
		double originX = originWorldX();
		double originZ = originWorldZ();
		double left = originX - originGuiX() * perGui;
		double top = originZ - originGuiZ() * perGui;
		double right = left + width * perGui;
		double bottom = top + height * perGui;

		int minX = (int) Math.floor(left / WorldTilePages.PAGE_BLOCKS);
		int minZ = (int) Math.floor(top / WorldTilePages.PAGE_BLOCKS);
		int maxX = (int) Math.floor(right / WorldTilePages.PAGE_BLOCKS);
		int maxZ = (int) Math.floor(bottom / WorldTilePages.PAGE_BLOCKS);
		if (minX == viewMinX && minZ == viewMinZ && maxX == viewMaxX && maxZ == viewMaxZ) {
			return;
		}
		viewMinX = minX;
		viewMinZ = minZ;
		viewMaxX = maxX;
		viewMaxZ = maxZ;
		int margin = PAGE_MARGIN;
		int columns;
		int rows;
		while (true) {
			columns = maxX - minX + 1 + 2 * margin;
			rows = maxZ - minZ + 1 + 2 * margin;
			if (columns * rows <= WorldTilePages.MAX_PAGES || margin == 0) {
				break;
			}
			margin--;
		}
		tiles.setCapacity(columns * rows);
		pageMinX = minX - margin;
		pageMinZ = minZ - margin;
		pageMaxX = maxX + margin;
		pageMaxZ = maxZ + margin;
		fillOrder = null;
	}

	private void rebuildFillOrders(int centerPageX, int centerPageZ) {
		int columns = pageMaxX - pageMinX + 1;
		int rows = pageMaxZ - pageMinZ + 1;
		int centerX = Math.clamp(centerPageX - pageMinX, 0, columns - 1);
		int centerZ = Math.clamp(centerPageZ - pageMinZ, 0, rows - 1);
		fillOrder = buildOrder(pageMinX, pageMinZ, columns, rows, centerX, centerZ,
				Math.min(columns * rows, tiles.capacity()));
		int pack = WorldTilePages.COARSE_PACK;
		int packMinX = Math.floorDiv(pageMinX, pack);
		int packMinZ = Math.floorDiv(pageMinZ, pack);
		int packColumns = Math.floorDiv(pageMaxX, pack) - packMinX + 1;
		int packRows = Math.floorDiv(pageMaxZ, pack) - packMinZ + 1;
		int packCenterX = Math.clamp(Math.floorDiv(centerPageX, pack) - packMinX, 0, packColumns - 1);
		int packCenterZ = Math.clamp(Math.floorDiv(centerPageZ, pack) - packMinZ, 0, packRows - 1);
		coarseOrder = buildOrder(packMinX, packMinZ, packColumns, packRows, packCenterX, packCenterZ,
				Math.min(packColumns * packRows, WorldTilePages.MAX_COARSE_PAGES));
		fillOrderCenterPageX = centerPageX;
		fillOrderCenterPageZ = centerPageZ;
		fillStartIndex = 0;
	}

	private long[] buildOrder(int originX, int originZ, int columns, int rows,
			int centerX, int centerZ, int limit) {
		CenterOutSweep sweep = new CenterOutSweep(columns, rows, centerX, centerZ);
		long[] order = new long[limit];
		int at = 0;
		while (sweep.hasNext() && at < limit) {
			if (sweep.inRange()) {
				order[at++] = (long) (originX + sweep.x()) << 32 | originZ + sweep.y() & 0xFFFFFFFFL;
			}
			sweep.advance();
		}
		return at == limit ? order : Arrays.copyOf(order, at);
	}

	private int playerPageX() {
		return Math.floorDiv(playerChunkX(), WorldTilePages.PAGE_CHUNKS);
	}

	private int playerPageZ() {
		return Math.floorDiv(playerChunkZ(), WorldTilePages.PAGE_CHUNKS);
	}

	private int playerChunkX() {
		return Math.floorDiv(playerBlockX(), SinanConstants.CHUNK_SIZE);
	}

	private int playerChunkZ() {
		return Math.floorDiv(playerBlockZ(), SinanConstants.CHUNK_SIZE);
	}

	private int playerBlockX() {
		LocalPlayer player = Minecraft.getInstance().player;
		return (int) Math.floor(player == null ? viewCenterX() : player.getX());
	}

	private int playerBlockZ() {
		LocalPlayer player = Minecraft.getInstance().player;
		return (int) Math.floor(player == null ? viewCenterZ() : player.getZ());
	}

	private static String describeLayer(int layer) {
		return LayerSelector.isCave(layer) ? "洞穴 Y=" + layer : "地表";
	}

	private void drawTerrain(GuiGraphicsExtractor graphics) {
		double perGui = blocksPerGui();
		int nightAlpha = nightAlpha();
		int size = WorldTilePages.PAGE_BLOCKS;
		long now = System.nanoTime();

		Matrix3x2fStack pose = graphics.pose();
		pushBlockTransform(pose);
		if (coarseMode()) {
			int created = 0;
			int pack = WorldTilePages.COARSE_PACK;
			int packMinX = Math.floorDiv(viewMinX, pack);
			int packMinZ = Math.floorDiv(viewMinZ, pack);
			int packMaxX = Math.floorDiv(viewMaxX, pack);
			int packMaxZ = Math.floorDiv(viewMaxZ, pack);
			int columns = packMaxX - packMinX + 1;
			int rows = packMaxZ - packMinZ + 1;
			int centerPageX = Math.clamp(Math.floorDiv(fillOrderCenterPageX, pack) - packMinX,
					0, columns - 1);
			int centerPageZ = Math.clamp(Math.floorDiv(fillOrderCenterPageZ, pack) - packMinZ,
					0, rows - 1);
			CenterOutSweep sweep = new CenterOutSweep(columns, rows, centerPageX, centerPageZ);
			while (sweep.hasNext()) {
				boolean inRange = sweep.inRange();
				int pageX = packMinX + sweep.x();
				int pageZ = packMinZ + sweep.y();
				sweep.advance();
				if (!inRange) {
					continue;
				}
				if (now - coarseNoDataClearedNanos >= COARSE_NO_DATA_TTL_NANOS) {
					coarseNoData.clear();
					coarseNoDataClearedNanos = now;
				}
				TileVariants textures = tiles.findCoarse(currentLayer, terrainTier, pageX, pageZ);
				if (textures == null) {
					if (created >= MAX_COARSE_CREATES_PER_FRAME) {
						continue;
					}
					long cellKey = (long) pageX << 32 | pageZ & 0xFFFFFFFFL;
					if (coarseNoData.contains(cellKey) && !coarsePageNearPlayer(pageX, pageZ)) {
						continue;
					}
					if (!coarseMayHaveData(pageX, pageZ)) {
						coarseNoData.add(cellKey);
						continue;
					}
					textures = tiles.coarse(currentLayer, terrainTier, pageX, pageZ);
					created++;
				}
				if (!tiles.coarseHasRealTerrain(currentLayer, terrainTier, pageX, pageZ)) {
					continue;
				}
				int x0 = (pageX * pack - viewMinX) * size;
				int z0 = (pageZ * pack - viewMinZ) * size;
				int pageBlocks = size * pack;
				int pageTexture = WorldTilePages.coarseSize(terrainTier);
				if (nightAlpha < 255) {
					drawPage(graphics, textures.daySharpId(), x0, z0, pageBlocks, pageTexture, 0xFFFFFFFF);
				}
				if (nightAlpha > 0) {
					drawPage(graphics, textures.nightSharpId(), x0, z0, pageBlocks, pageTexture,
							nightAlpha << 24 | 0xFFFFFF);
				}
			}
		} else {
			for (int pageZ = viewMinZ; pageZ <= viewMaxZ; pageZ++) {
				int z0 = (pageZ - viewMinZ) * size;
				for (int pageX = viewMinX; pageX <= viewMaxX; pageX++) {
					TilePage page = tiles.find(currentLayer, pageX, pageZ);
					if (page == null || !page.loaded()) {
						continue;
					}
					float fade = pageFade(page, now);
					if (fade <= 0.0F) {
						continue;
					}
					int x0 = (pageX - viewMinX) * size;
					TileVariants textures = page.textures();
					if (nightAlpha < 255) {
						drawPage(graphics, textures.daySharpId(), x0, z0, size, alphaColor(fade, 0xFFFFFFFF));
					}
					if (nightAlpha > 0) {
						drawPage(graphics, textures.nightSharpId(), x0, z0, size,
								alphaColor(fade, nightAlpha << 24 | 0xFFFFFF));
					}
				}
			}
		}
		pose.popMatrix();

		if (coarseMode()) {
			drawCoarseLoadingSpinners(graphics, blockTransformBaseX(), blockTransformBaseZ(), perGui);
		} else {
			int spinnersDrawn = 0;
			for (long cell : fillOrder) {
				if (spinnersDrawn >= MAX_SPINNERS) {
					break;
				}
				int pageX = (int) (cell >> 32);
				int pageZ = (int) cell;
				if (pageX < viewMinX || pageX > viewMaxX || pageZ < viewMinZ || pageZ > viewMaxZ) {
					continue;
				}
				TilePage page = tiles.find(currentLayer, pageX, pageZ);
				if (page == null || !tiles.awaitingData(page)
						|| !couldStillHaveData(tiles.hasRealTerrain(page), pageX, pageZ)) {
					continue;
				}
				double centerX = blockTransformBaseX() + ((pageX - viewMinX) * size + size / 2.0) / perGui;
				double centerY = blockTransformBaseZ() + ((pageZ - viewMinZ) * size + size / 2.0) / perGui;
				if (centerX < -SPINNER_SIZE || centerX > width + SPINNER_SIZE
						|| centerY < -SPINNER_SIZE || centerY > height + SPINNER_SIZE) {
					continue;
				}
				drawLoadingSpinner(graphics, centerX, centerY);
				spinnersDrawn++;
			}
		}
	}

	private void drawCoarseLoadingSpinners(GuiGraphicsExtractor graphics, double baseX, double baseZ, double perGui) {
		if (coarseOrder == null) {
			return;
		}
		int drawn = 0;
		int pack = WorldTilePages.COARSE_PACK;
		int packMinX = Math.floorDiv(viewMinX, pack);
		int packMinZ = Math.floorDiv(viewMinZ, pack);
		int packMaxX = Math.floorDiv(viewMaxX, pack);
		int packMaxZ = Math.floorDiv(viewMaxZ, pack);
		int pageBlocks = WorldTilePages.PAGE_BLOCKS * pack;
		int leafBlocks = WorldTilePages.PAGE_BLOCKS;
		for (long cell : coarseOrder) {
			if (drawn >= MAX_SPINNERS) {
				break;
			}
			int pageX = (int) (cell >> 32);
			int pageZ = (int) cell;
			if (pageX < packMinX || pageX > packMaxX || pageZ < packMinZ || pageZ > packMaxZ) {
				continue;
			}
			if (!tiles.coarseAwaitingData(currentLayer, terrainTier, pageX, pageZ)) {
				continue;
			}
			if (!coarseCouldStillHaveData(
					tiles.coarseHasRealTerrain(currentLayer, terrainTier, pageX, pageZ), pageX, pageZ)) {
				continue;
			}
			double centerX = baseX + ((pageX * pack - viewMinX) * (double) leafBlocks + pageBlocks / 2.0) / perGui;
			double centerY = baseZ + ((pageZ * pack - viewMinZ) * (double) leafBlocks + pageBlocks / 2.0) / perGui;
			if (centerX < -SPINNER_SIZE || centerX > width + SPINNER_SIZE
					|| centerY < -SPINNER_SIZE || centerY > height + SPINNER_SIZE) {
				continue;
			}
			drawLoadingSpinner(graphics, centerX, centerY);
			drawn++;
		}
	}

	private static final int MAX_SPINNERS = 1;

	private static final int SPINNER_SIZE = 12;

	private static final int SPINNER_COLOR = 0x99FFFFFF;

	private static final long SPINNER_TURN_NANOS = 1_400_000_000L;

	private static final Identifier LOADING_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "loading");

	private static void drawLoadingSpinner(GuiGraphicsExtractor graphics, double centerX, double centerY) {
		float angle = (float) (System.nanoTime() % SPINNER_TURN_NANOS / (double) SPINNER_TURN_NANOS
				* Math.PI * 2.0);
		int size = SPINNER_SIZE;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) centerX, (float) centerY);
		pose.rotate(angle);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, LOADING_TEXTURE, -size / 2, -size / 2,
				size, size, SPINNER_COLOR);
		pose.popMatrix();
	}

	private static final long PAGE_FADE_NANOS = 420_000_000L;

	private static float pageFade(TilePage page, long now) {
		long start = page.loadedAtNanos();
		if (start == 0L) {
			return 1.0F;
		}
		float t = Math.clamp((now - start) / (float) PAGE_FADE_NANOS, 0.0F, 1.0F);
		return t * t * (3.0F - 2.0F * t);
	}

	private static int alphaColor(float fade, int color) {
		int alpha = (int) (((color >>> 24) & 0xFF) * Math.clamp(fade, 0.0F, 1.0F));
		return alpha << 24 | color & 0xFFFFFF;
	}

	private static void drawPage(GuiGraphicsExtractor graphics, Identifier texture, int x, int y, int size, int color) {
		WorldTilePages.drawPage(graphics, texture, x, y, size, color);
	}

	private static void drawPage(GuiGraphicsExtractor graphics, Identifier texture, int x, int y,
			int size, int textureSize, int color) {
		WorldTilePages.drawPage(graphics, texture, x, y, size, textureSize, color);
	}

	private int cursorCacheBlockX = Integer.MIN_VALUE;
	private int cursorCacheBlockZ = Integer.MIN_VALUE;
	private int cursorCacheLayer = Integer.MIN_VALUE;
	private int cursorCacheY = NO_SURFACE;
	private String cursorCacheText = "";
	private String cursorCacheBiome = "";

	private void drawText(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		BlockPoint cursor = worldAtGui(mouseX, mouseY);
		int blockX = (int) Math.floor(cursor.x());
		int blockZ = (int) Math.floor(cursor.z());
		if (blockX != cursorCacheBlockX || blockZ != cursorCacheBlockZ || currentLayer != cursorCacheLayer) {
			cursorCacheBlockX = blockX;
			cursorCacheBlockZ = blockZ;
			cursorCacheLayer = currentLayer;
			int y = LayerSelector.isCave(currentLayer)
					? currentLayer
					: surfaceHeightAt(cursor.x(), cursor.z());
			cursorCacheY = y;
			cursorCacheText = y == NO_SURFACE
					? Component.translatable("screen.sinanmap.world_map.cursor_no_y", blockX, blockZ).getString()
					: Component.translatable("screen.sinanmap.world_map.cursor", blockX, y, blockZ).getString();
			cursorCacheBiome = biomeNameAt(cursor.x(), cursor.z(), y);
		}

		drawUi(graphics, mouseX, mouseY);
		graphics.text(font, cursorCacheText, (width - font.width(cursorCacheText)) / 2, 6, TEXT_COLOR);

		if (!cursorCacheBiome.isEmpty()) {
			graphics.text(font, cursorCacheBiome, (width - font.width(cursorCacheBiome)) / 2,
					6 + font.lineHeight + 2, TEXT_COLOR);
		}
	}

	private String biomeNameAt(double worldX, double worldZ, int surfaceY) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return "";
		}
		String dimension = currentDimension();
		if (dimension.isEmpty()) {
			return "";
		}
		int blockX = (int) Math.floor(worldX);
		int blockZ = (int) Math.floor(worldZ);
		int y = surfaceY == NO_SURFACE ? 64 : surfaceY;
		boolean playerDimension = dimension.equals(level.dimension().identifier().toString());
		if (playerDimension
				&& level.getChunkSource().getChunk(blockX >> 4, blockZ >> 4, ChunkStatus.BIOMES, false) != null) {
			return biomeDisplay(level.getBiome(new BlockPos(blockX, y, blockZ)).unwrapKey()
					.map(key -> key.identifier().toString()).orElse(null));
		}
		return biomeDisplay(WorldSaveChunks.biomeIdAt(Minecraft.getInstance(), dimension, blockX, y, blockZ));
	}

	private static String biomeDisplay(String biomeId) {
		if (biomeId == null || biomeId.isEmpty()) {
			return "";
		}
		int separator = biomeId.indexOf(':');
		String path = separator < 0 ? biomeId : biomeId.substring(0, separator) + "." + biomeId.substring(separator + 1);
		return Component.translatable("biome." + path).getString();
	}

	private static final int NO_SURFACE = Integer.MIN_VALUE;

	private int surfaceHeightAt(double worldX, double worldZ) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return NO_SURFACE;
		}
		int blockX = (int) Math.floor(worldX);
		int blockZ = (int) Math.floor(worldZ);
		String dimension = currentDimension();
		if (colorProvider.viewDimensionHasCeiling()) {
			int cached = colorProvider.cachedSurfaceHeight(
					blockX >> 4, blockZ >> 4, blockX & 15, blockZ & 15);
			return cached != ClientChunkColorProvider.NO_HEIGHT ? cached : NO_SURFACE;
		}
		boolean playerDimension = dimension.equals(level.dimension().identifier().toString());
		if (playerDimension
				&& level.getChunkSource().getChunk(blockX >> 4, blockZ >> 4, ChunkStatus.FULL, false) != null) {
			return level.getHeight(Heightmap.Types.MOTION_BLOCKING, blockX, blockZ);
		}
		int cached = colorProvider.cachedSurfaceHeight(
				blockX >> 4, blockZ >> 4, blockX & 15, blockZ & 15);
		if (cached != ClientChunkColorProvider.NO_HEIGHT) {
			return cached;
		}
		int fromSave = WorldSaveChunks.surfaceHeightAt(Minecraft.getInstance(), dimension, blockX, blockZ);
		return fromSave == WorldSaveChunks.NO_HEIGHT ? NO_SURFACE : fromSave;
	}

	private void drawPlayerMarker(GuiGraphicsExtractor graphics) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		if (colorProvider.viewingForeignDimension()) {
			return;
		}
		double perGui = blocksPerGui();
		double markerX = originGuiX() + (player.getX() - originWorldX()) / perGui;
		double markerY = originGuiZ() + (player.getZ() - originWorldZ()) / perGui;
		double markerSize = Math.clamp(height * 0.032, 7.0, 15.0);
		if (markerX < -markerSize || markerY < -markerSize
				|| markerX > width + markerSize || markerY > height + markerSize) {
			return;
		}

		double forwardX = Heading.forwardX(player.getYRot());
		double forwardZ = Heading.forwardZ(player.getYRot());
		double length = Math.hypot(forwardX, forwardZ);
		double directionX = length < 1.0e-9 ? 0.0 : forwardX / length;
		double directionZ = length < 1.0e-9 ? -1.0 : forwardZ / length;
		markerRenderer.draw(graphics, markerX, markerY, markerSize, directionX, directionZ);
	}

	private BlockPoint worldAtGui(double guiX, double guiY) {
		double perGui = blocksPerGui();
		return new BlockPoint(
				originWorldX() + (guiX - originGuiX()) * perGui,
				originWorldZ() + (guiY - originGuiZ()) * perGui);
	}

	private double originWorldX() {
		return anchoring ? anchorWorldX : viewCenterX();
	}

	private double originWorldZ() {
		return anchoring ? anchorWorldZ : viewCenterZ();
	}

	private double originGuiX() {
		return anchoring ? anchorGuiX : width / 2.0;
	}

	private double originGuiZ() {
		return anchoring ? anchorGuiY : height / 2.0;
	}

	private double viewCenterX() {
		return centerX;
	}

	private double viewCenterZ() {
		return centerZ;
	}

	private void viewCenterOn(double worldX, double worldZ) {
		this.centerX = worldX;
		this.centerZ = worldZ;
	}

	private int deviceWidth() {
		return width * guiScale();
	}

	private int deviceHeight() {
		return height * guiScale();
	}

	private double blocksPerGui() {
		return Math.max(1.0e-9, zoom.current() * guiScale());
	}

	private static int guiScale() {
		return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
	}

	private static double snapToDevicePixel(double gui, int guiScale) {
		return Math.round(gui * guiScale) / (double) guiScale;
	}

	private void drawUi(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		hoveredButton = buttonAt(mouseX, mouseY);
		for (int button = 0; button < BUTTON_COUNT; button++) {
			drawButton(graphics, button, button == hoveredButton, button == pressedButton);
		}
		drawWaypointPanel(graphics, mouseX, mouseY);
		drawDimensionPopup(graphics, mouseX, mouseY);
		drawLayerPopup(graphics, mouseX, mouseY);
		drawJumpInput(graphics, mouseX, mouseY);
		drawScaleBar(graphics);
		drawButtonTooltip(graphics, mouseX, mouseY);
	}

	private static @Nullable String buttonTipKey(int button) {
		return switch (button) {
			case BUTTON_SETTINGS -> "screen.sinanmap.world_map.tip.settings";
			case BUTTON_WAYPOINTS -> "screen.sinanmap.world_map.tip.waypoints";
			case BUTTON_DIMENSION -> "screen.sinanmap.world_map.tip.dimension";
			case BUTTON_LAYER -> "screen.sinanmap.world_map.tip.layer";
			case BUTTON_LOCATE -> "screen.sinanmap.world_map.tip.locate";
			case BUTTON_ZOOM_IN -> "screen.sinanmap.world_map.tip.zoom_in";
			default -> "screen.sinanmap.world_map.tip.zoom_out";
		};
	}

	private void drawButtonTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (hoveredButton < 0 || pressedButton == hoveredButton) {
			return;
		}
		String tipKey = buttonTipKey(hoveredButton);
		if (tipKey == null) {
			return;
		}
		Component text = Component.translatable(tipKey);
		int pad = 3;
		int boxWidth = font.width(text) + pad * 2;
		int boxHeight = font.lineHeight + pad * 2;
		int x = mouseX + 10;
		int y = mouseY + 12;
		if (x + boxWidth > width) {
			x = mouseX - 10 - boxWidth;
		}
		if (y + boxHeight > height) {
			y = mouseY - 12 - boxHeight;
		}
		x = Math.max(0, Math.min(x, Math.max(0, width - boxWidth)));
		y = Math.max(0, Math.min(y, Math.max(0, height - boxHeight)));
		graphics.fill(x, y, x + boxWidth, y + boxHeight, 0xF0101014);
		graphics.text(font, text, x + pad, y + pad, 0xFFE6E6E6, false);
	}

	private void drawPiece(GuiGraphicsExtractor graphics, Identifier texture,
			int textureWidth, int textureHeight,
			int u, int v, int x, int y, int w, int h, int color) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h,
				textureWidth, textureHeight, color);
	}

	private void drawButton(GuiGraphicsExtractor graphics, int button, boolean hovered, boolean pressed) {
		int color = pressed ? ICON_COLOR_PRESSED : (hovered ? ICON_COLOR_HOVER : ICON_COLOR);
		switch (button) {
			case BUTTON_DIMENSION -> drawPortalIcon(graphics, buttonX(button), buttonY(button), color);
			case BUTTON_LAYER -> drawLayersIcon(graphics, buttonX(button), buttonY(button), color);
			default -> drawIcon(graphics, buttonIcon(button),
					buttonX(button) + iconShiftX(button), buttonY(button), color);
		}
	}

	private static float iconShiftX(int button) {
		if (button != BUTTON_WAYPOINTS) {
			return 0.0F;
		}
		return 1.5F * BUTTON_SIZE / ICON_REGION;
	}

	private static final int ICON_BODY = BUTTON_SIZE * 16 / ICON_REGION;

	private static final int PORTAL_WIDTH = 8;
	private static final int PORTAL_HEIGHT = 10;
	private static final int PORTAL_THICKNESS = 2;

	private static final int LAYER_ICON_COUNT = 3;
	private static final int LAYER_ICON_WIDTH = 9;
	private static final int LAYER_ICON_DEPTH = 3;
	private static final int LAYER_ICON_STEP = 3;

	private void drawPortalIcon(GuiGraphicsExtractor graphics, int x, int y, int color) {
		int offsetX = x + (ICON_BODY - PORTAL_WIDTH) / 2 + 1;
		int offsetY = y + (ICON_BODY - PORTAL_HEIGHT) / 2;
		drawPortalFrame(graphics, offsetX + 1, offsetY + 1, ICON_SHADOW);
		drawPortalFrame(graphics, offsetX, offsetY, color);
	}

	private void drawPortalFrame(GuiGraphicsExtractor graphics, int x, int y, int color) {
		int t = PORTAL_THICKNESS;
		int left = x;
		int right = x + PORTAL_WIDTH;
		int top = y;
		int bottom = y + PORTAL_HEIGHT;
		graphics.fill(left, top, right, top + t, color);
		graphics.fill(left, bottom - t, right, bottom, color);
		graphics.fill(left, top + t, left + t, bottom - t, color);
		graphics.fill(right - t, top + t, right, bottom - t, color);
	}

	private void drawLayersIcon(GuiGraphicsExtractor graphics, int x, int y, int color) {
		int top = y + (ICON_BODY - plateStackHeight()) / 2;
		drawLayerStack(graphics, x + 1, top + 1, ICON_SHADOW);
		drawLayerStack(graphics, x, top, color);
	}

	private static int plateStackHeight() {
		return LAYER_ICON_DEPTH + LAYER_ICON_STEP * (LAYER_ICON_COUNT - 1);
	}

	private void drawLayerStack(GuiGraphicsExtractor graphics, int x, int y, int color) {
		for (int layer = 0; layer < LAYER_ICON_COUNT; layer++) {
			int top = y + (LAYER_ICON_COUNT - 1 - layer) * LAYER_ICON_STEP;
			drawPlate(graphics, x + LAYER_ICON_DEPTH - 1, top, color);
		}
	}

	private void drawPlate(GuiGraphicsExtractor graphics, int topLeftX, int topLeftY, int color) {
		for (int row = 0; row < LAYER_ICON_DEPTH; row++) {
			graphics.fill(topLeftX - row, topLeftY + row,
					topLeftX - row + LAYER_ICON_WIDTH, topLeftY + row + 1, color);
		}
	}

	private static final int ICON_SHADOW = 0x96000000;

	private void drawIcon(GuiGraphicsExtractor graphics, Identifier icon, float x, float y, int color) {
		float scale = BUTTON_SIZE / (float) ICON_REGION;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, icon, 0, 0, ICON_REGION, ICON_REGION, color);
		pose.popMatrix();
	}

	private void drawScaleBar(GuiGraphicsExtractor graphics) {
		double blocksPerGui = blocksPerGui();
		if (!(blocksPerGui > 0)) {
			return;
		}
		double chosen = BAR_STEPS[0];
		for (double step : BAR_STEPS) {
			if (step / blocksPerGui <= BAR_TARGET_WIDTH) {
				chosen = step;
			}
		}
		int barWidth = Math.max(BAR_CAP_WIDTH * 2 + 4, (int) Math.round(chosen / blocksPerGui));
		if (chosen != lastBarDistance) {
			lastBarDistance = chosen;
			LOGGER.info("世界地图尺子 | 每 GUI 像素 {} 方块，取 {} m，长 {} px",
					String.format("%.4f", blocksPerGui), (long) chosen, barWidth);
		}
		int x = BUTTON_MARGIN;
		int y = height - BUTTON_MARGIN - BAR_HEIGHT;

		drawPiece(graphics, BAR_TEXTURE, BAR_TEXTURE_WIDTH, BAR_TEXTURE_HEIGHT,
				BAR_LEFT_X, 0, x, y, BAR_CAP_WIDTH, BAR_HEIGHT, ICON_COLOR);
		int middle = barWidth - BAR_CAP_WIDTH * 2;
		for (int drawn = 0; drawn < middle; drawn += BAR_MID_WIDTH) {
			int piece = Math.min(BAR_MID_WIDTH, middle - drawn);
			drawPiece(graphics, BAR_TEXTURE, BAR_TEXTURE_WIDTH, BAR_TEXTURE_HEIGHT,
					BAR_MID_X, 0, x + BAR_CAP_WIDTH + drawn, y, piece, BAR_HEIGHT, ICON_COLOR);
		}
		drawPiece(graphics, BAR_TEXTURE, BAR_TEXTURE_WIDTH, BAR_TEXTURE_HEIGHT,
				BAR_RIGHT_X, 0, x + barWidth - BAR_CAP_WIDTH, y, BAR_CAP_WIDTH, BAR_HEIGHT, ICON_COLOR);

		graphics.text(font, barLabel(chosen), x + barWidth + 4, y, TEXT_COLOR, false);
	}

	private static String barLabel(double meters) {
		if (meters < 1000.0) {
			return (long) meters + " m";
		}
		double kilometers = meters / 1000.0;
		return kilometers == Math.floor(kilometers)
				? (long) kilometers + " km"
				: "%.1f km".formatted(kilometers);
	}

	private int buttonX(int button) {
		if (isTopLeft(button)) {
			return BUTTON_MARGIN;
		}
		return width - BUTTON_MARGIN - BUTTON_SIZE;
	}

	private int buttonY(int button) {
		if (isTopLeft(button)) {
			return BUTTON_MARGIN + button * (BUTTON_SIZE + BUTTON_GAP);
		}
		return height - BUTTON_MARGIN - BUTTON_SIZE - buttonRow(button) * (BUTTON_SIZE + BUTTON_GAP);
	}

	private static Identifier buttonIcon(int button) {
		return switch (button) {
			case BUTTON_SETTINGS -> ICON_SETTINGS;
			case BUTTON_WAYPOINTS -> ICON_WAYPOINT;
			case BUTTON_LOCATE -> ICON_LOCATE;
			case BUTTON_ZOOM_IN -> ICON_ZOOM_IN;
			case BUTTON_ZOOM_OUT -> ICON_ZOOM_OUT;
			default -> null;
		};
	}

	private int buttonAt(double mouseX, double mouseY) {
		for (int button = 0; button < BUTTON_COUNT; button++) {
			int x = buttonX(button);
			int y = buttonY(button);
			if (mouseX >= x && mouseX < x + BUTTON_SIZE && mouseY >= y && mouseY < y + BUTTON_SIZE) {
				return button;
			}
		}
		return -1;
	}

	private void activate(int button) {
		switch (button) {
			case BUTTON_LOCATE -> centerOnPlayer();
			case BUTTON_ZOOM_IN -> stepZoomAt(width / 2.0, height / 2.0, 1.0 / ZOOM_STEP);
			case BUTTON_ZOOM_OUT -> stepZoomAt(width / 2.0, height / 2.0, ZOOM_STEP);
			case BUTTON_WAYPOINTS -> togglePanel();
			case BUTTON_DIMENSION -> toggleDimensionPopup();
			case BUTTON_LAYER -> toggleLayerPopup();
			case BUTTON_SETTINGS -> Minecraft.getInstance().setScreen(new MapSettingsScreen(this, minimap, settings));
		}
	}

	private void centerOnPlayer() {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		animateCenterTo(player.getX(), player.getZ());
	}

	private void animateCenterTo(double worldX, double worldZ) {
		reanchorViewCenter();
		centerAnimToX = worldX;
		centerAnimToZ = worldZ;
		centerAnimActive = true;
		inertiaX = 0.0;
		inertiaZ = 0.0;
		flushDragVelocity();
	}

	private void tickCenterAnimation(double deltaMillis) {
		if (!centerAnimActive) {
			return;
		}
		double offX = centerAnimToX - viewCenterX();
		double offZ = centerAnimToZ - viewCenterZ();
		if (Math.hypot(offX, offZ) <= CENTER_ANIM_SNAP_BLOCKS) {
			centerAnimActive = false;
			viewCenterOn(centerAnimToX, centerAnimToZ);
			return;
		}
		double frames = Math.clamp(deltaMillis, 0.0, 100.0) / (1000.0 / 60.0);
		double decay = Math.pow(CENTER_ANIM_DECAY, frames);
		viewCenterOn(centerAnimToX - offX * decay, centerAnimToZ - offZ * decay);
	}


	private boolean handleOverlayClick(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();
		if (searchBox != null && searchBox.isMouseOver(mouseX, mouseY)) {
			focusField(searchBox);
			searchBox.mouseClicked(mouseX, mouseY);
			return true;
		}
		if (jumpBox != null && jumpBox.isMouseOver(mouseX, mouseY)) {
			focusField(jumpBox);
			jumpBox.mouseClicked(mouseX, mouseY);
			return true;
		}
		if (!jumpOpen && jumpHit(mouseX, mouseY)) {
			blurFields();
			openJump();
			return true;
		}
		if (panelDimensionHit(mouseX, mouseY)) {
			blurFields();
			cyclePanelDimension();
			return true;
		}
		if (panelContains(mouseX, mouseY)) {
			blurFields();
			int index = panelRowAt(mouseY);
			if (index >= 0) {
				goToWaypoint(panelRows.get(index));
			}
			return true;
		}
		blurFields();
		if (jumpOpen) {
			closeJump();
		}
		return false;
	}

	private void focusField(SinanTextField field) {
		if (searchBox != null) {
			searchBox.setFocused(searchBox == field);
		}
		if (jumpBox != null) {
			jumpBox.setFocused(jumpBox == field);
		}
		if (dimensionSearchBox != null) {
			dimensionSearchBox.setFocused(dimensionSearchBox == field);
		}
		if (layerBox != null) {
			layerBox.setFocused(layerBox == field);
		}
	}

	private void blurFields() {
		if (searchBox != null) {
			searchBox.setFocused(false);
		}
		if (jumpBox != null) {
			jumpBox.setFocused(false);
		}
		if (dimensionSearchBox != null) {
			dimensionSearchBox.setFocused(false);
		}
		if (layerBox != null) {
			applyLayerInput();
			layerBox.setFocused(false);
		}
	}

	private void togglePanel() {
		if (panelOpen) {
			closePanel();
		} else {
			openPanel();
		}
	}

	private void openPanel() {
		panelOpen = true;
		closePopups();
		panelOpenedNanos = System.nanoTime();
		panelScroll = 0;
		panelQuery = "";
		ensureSearchBox();
	}

	private void closePanel() {
		searchBox = null;
		panelOpen = false;
		panelScroll = 0;
		panelQuery = "";
		panelDimension = null;
	}

	private void ensureSearchBox() {
		if (searchBox == null) {
			searchBox = new SinanTextField(font);
			searchBox.setMaxLength(Waypoint.MAX_NAME_LENGTH);
			searchBox.setHint(Component.translatable("screen.sinanmap.world_map.waypoint_search"));
			searchBox.setResponder(text -> {
				panelQuery = text.strip().toLowerCase(Locale.ROOT);
				refreshPanelRows();
			});
		}
		searchBox.setBounds(panelX() + 1, panelSearchY(), PANEL_WIDTH - 2, PANEL_SEARCH_HEIGHT);
	}

	private int panelX() {
		return BUTTON_MARGIN + BUTTON_SIZE + BUTTON_GAP;
	}


	private int popupX() {
		return BUTTON_MARGIN + BUTTON_SIZE + BUTTON_GAP;
	}

	private int popupTop() {
		return buttonY(BUTTON_WAYPOINTS);
	}

	private String currentDimension() {
		if (displayDimension != null) {
			return displayDimension;
		}
		ClientLevel level = Minecraft.getInstance().level;
		return level == null ? "" : level.dimension().identifier().toString();
	}

	private int dimensionPopupY() {
		return buttonY(BUTTON_DIMENSION);
	}

	private int dimensionTitleY() {
		return dimensionPopupY() + PANEL_PADDING;
	}

	private int dimensionSearchY() {
		return dimensionTitleY() + PANEL_TITLE_HEIGHT + 2;
	}

	private int dimensionListTop() {
		return dimensionSearchY() + PANEL_SEARCH_HEIGHT + 3;
	}

	private int dimensionPopupHeight() {
		int rows = Math.max(1, filteredDimensions().size());
		return dimensionListTop() - dimensionPopupY() + rows * PANEL_ROW_HEIGHT + PANEL_PADDING;
	}

	private boolean dimensionPopupContains(double mouseX, double mouseY) {
		return dimensionOpen && mouseX >= popupX() && mouseX < popupX() + DIMENSION_POPUP_WIDTH
				&& mouseY >= dimensionPopupY() && mouseY < dimensionPopupY() + dimensionPopupHeight();
	}

	private List<String> availableDimensions() {
		Minecraft minecraft = Minecraft.getInstance();
		ClientPacketListener connection = minecraft.getConnection();
		String current = currentDimension();
		if (connection == null) {
			return current.isEmpty() ? List.of() : List.of(current);
		}
		Path root = MapStorage.currentRoot(minecraft);
		List<String> result = new ArrayList<>();
		for (ResourceKey<Level> key : connection.levels()) {
			String dimension = key.identifier().toString();
			if (dimension.equals(current) || hasMapData(root, dimension)
					|| WorldSaveChunks.hasRegionDirectory(minecraft, dimension)) {
				result.add(dimension);
			}
		}
		result.sort(Comparator.comparingInt(WorldMapScreen::dimensionOrder)
				.thenComparing(Comparator.naturalOrder()));
		return result;
	}

	private static boolean hasMapData(@Nullable Path root, String dimension) {
		if (root == null) {
			return false;
		}
		String key = dimension.replace(':', '_').replace('/', '_');
		return Files.isDirectory(root.resolve(key));
	}

	private static int dimensionOrder(String dimension) {
		if (Dimensions.OVERWORLD.equals(dimension)) {
			return 0;
		}
		if (Dimensions.NETHER.equals(dimension)) {
			return 1;
		}
		if (Dimensions.END.equals(dimension)) {
			return 2;
		}
		return 3;
	}

	private List<String> filteredDimensions() {
		List<String> all = availableDimensions();
		if (dimensionQuery.isEmpty()) {
			return all;
		}
		List<String> result = new ArrayList<>();
		for (String dimension : all) {
			if (dimensionLabel(dimension).getString().toLowerCase(Locale.ROOT).contains(dimensionQuery)) {
				result.add(dimension);
			}
		}
		return result;
	}

	private void ensureDimensionSearchBox() {
		if (dimensionSearchBox == null) {
			dimensionSearchBox = new SinanTextField(font);
			dimensionSearchBox.setMaxLength(24);
			dimensionSearchBox.setHint(
					Component.translatable("screen.sinanmap.world_map.dimension_search"));
			dimensionSearchBox.setResponder(text -> dimensionQuery = text.strip().toLowerCase(Locale.ROOT));
		}
		dimensionSearchBox.setBounds(popupX() + 1, dimensionSearchY(),
				DIMENSION_POPUP_WIDTH - 2, PANEL_SEARCH_HEIGHT);
	}

	private int layerPopupY() {
		return Math.max(4, Math.min(buttonY(BUTTON_LAYER), height - LAYER_POPUP_HEIGHT - 4));
	}

	private int layerTrackLeft() {
		return popupX() + 2;
	}

	private int layerTrackRight() {
		return popupX() + LAYER_SLIDER_WIDTH - 2 - SinanStyle.HANDLE_WIDTH;
	}

	private int layerInputX() {
		return popupX();
	}

	private int layerInputY() {
		return layerPopupY() + LAYER_SLIDER_HEIGHT + LAYER_INPUT_GAP;
	}

	private boolean layerPopupContains(double mouseX, double mouseY) {
		return layerOpen && mouseX >= popupX() && mouseX < popupX() + LAYER_POPUP_WIDTH
				&& mouseY >= layerPopupY() && mouseY < layerPopupY() + LAYER_POPUP_HEIGHT;
	}

	private boolean layerTrackContains(double mouseX, double mouseY) {
		return layerOpen && mouseX >= popupX() && mouseX < popupX() + LAYER_SLIDER_WIDTH
				&& mouseY >= layerPopupY() && mouseY < layerPopupY() + LAYER_SLIDER_HEIGHT;
	}

	private boolean layerInputContains(double mouseX, double mouseY) {
		return layerOpen && mouseX >= layerInputX() && mouseX < layerInputX() + LAYER_INPUT_WIDTH
				&& mouseY >= layerInputY() && mouseY < layerInputY() + LAYER_INPUT_HEIGHT;
	}

	private boolean anyPopupContains(double mouseX, double mouseY) {
		return dimensionPopupContains(mouseX, mouseY) || layerPopupContains(mouseX, mouseY);
	}

	private void toggleDimensionPopup() {
		dimensionOpen = !dimensionOpen;
		layerOpen = false;
		layerDragging = false;
		closePanel();
		if (dimensionOpen) {
			dimensionOpenedNanos = System.nanoTime();
			dimensionQuery = "";
			ensureDimensionSearchBox();
		} else {
			dimensionSearchBox = null;
		}
	}

	private void toggleLayerPopup() {
		layerOpen = !layerOpen;
		dimensionOpen = false;
		dimensionSearchBox = null;
		dimensionQuery = "";
		layerDragging = false;
		closePanel();
		if (layerOpen) {
			layerOpenedNanos = System.nanoTime();
			ensureLayerBox();
		} else {
			layerBox = null;
		}
	}

	private void ensureLayerBox() {
		if (layerBox == null) {
			layerBox = new SinanTextField(font);
			layerBox.setMaxLength(5);
			layerBox.setHint(Component.translatable("screen.sinanmap.world_map.layer_auto"));
		}
		layerBox.setFade(popupFade(layerOpenedNanos));
		layerBox.setBounds(layerInputX(), layerInputY(), LAYER_INPUT_WIDTH, LAYER_INPUT_HEIGHT);
	}

	private void applyLayerInput() {
		if (layerBox == null) {
			return;
		}
		String text = layerBox.getValue().strip();
		if (!text.isEmpty()) {
			try {
				manualLayerY = Math.clamp(Integer.parseInt(text), LAYER_MIN, LAYER_MAX);
				return;
			} catch (NumberFormatException ignored) {
			}
		}
		manualLayerY = AUTO_LAYER;
	}

	private void closePopups() {
		dimensionOpen = false;
		layerOpen = false;
		layerDragging = false;
		dimensionSearchBox = null;
		dimensionQuery = "";
		layerBox = null;
	}

	private void switchDimension(String dimension) {
		String from = currentDimension();
		if (dimension.equals(from)) {
			closePopups();
			return;
		}
		double ratio = Dimensions.overworldScale(from) / Dimensions.overworldScale(dimension);
		reanchorViewCenter();
		double x = viewCenterX() * ratio;
		double z = viewCenterZ() * ratio;

		displayDimension = dimension;
		ClientLevel level = Minecraft.getInstance().level;
		String playerDimension = level == null ? "" : level.dimension().identifier().toString();
		colorProvider.setViewDimension(dimension.equals(playerDimension) ? null : dimension);
		tiles.reset();
		seenPages.clear();
		coarseNoData.clear();
		coarseNoDataClearedNanos = 0L;
		lastLayer = Integer.MAX_VALUE;
		centerAnimActive = false;
		cursorCacheBlockX = Integer.MIN_VALUE;
		cursorCacheBlockZ = Integer.MIN_VALUE;
		cursorCacheLayer = Integer.MIN_VALUE;
		viewCenterOn(x, z);
		closePopups();
		LOGGER.info("地图显示维度切换 | {} → {} | 视图中心 {} , {}", from, dimension,
				(int) x, (int) z);
	}

	private void drawDimensionPopup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!dimensionOpen) {
			return;
		}
		float fade = popupFade(dimensionOpenedNanos);
		int x = popupX();
		graphics.text(font, Component.translatable("screen.sinanmap.world_map.dimension"),
				x + PANEL_PADDING, dimensionTitleY(), alphaColor(fade, 0xFFCCCCCC), false);
		if (dimensionSearchBox != null) {
			dimensionSearchBox.setFade(fade);
			dimensionSearchBox.render(graphics);
		}
		String current = currentDimension();
		int rowY = dimensionListTop();
		for (String dimension : filteredDimensions()) {
			boolean selected = dimension.equals(current);
			boolean hovered = mouseX >= x && mouseX < x + DIMENSION_POPUP_WIDTH
					&& mouseY >= rowY && mouseY < rowY + PANEL_ROW_HEIGHT;
			drawPopupRow(graphics, x, DIMENSION_POPUP_WIDTH, rowY, selected, hovered,
					dimensionLabel(dimension), selected ? 0xFFFFFFFF : 0xFFC8C8C8, fade);
			rowY += PANEL_ROW_HEIGHT;
		}
	}

	private void drawPopupRow(GuiGraphicsExtractor graphics, int x, int width, int rowY,
			boolean selected, boolean hovered, Component text, int color, float fade) {
		if (selected) {
			graphics.fill(x + 1, rowY, x + width - 1, rowY + PANEL_ROW_HEIGHT,
					alphaColor(fade, 0x40FFFFFF));
		} else if (hovered) {
			graphics.fill(x + 1, rowY, x + width - 1, rowY + PANEL_ROW_HEIGHT,
					alphaColor(fade, 0x20FFFFFF));
		}
		graphics.text(font, text, x + PANEL_PADDING,
				rowY + (PANEL_ROW_HEIGHT - font.lineHeight + 1) / 2, alphaColor(fade, color), false);
	}

	private void drawLayerPopup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!layerOpen) {
			return;
		}
		float fade = popupFade(layerOpenedNanos);
		int x = popupX();
		int y = layerPopupY();
		boolean hovered = layerTrackContains(mouseX, mouseY);

		SinanStyle.drawSlider(graphics, x, y, LAYER_SLIDER_WIDTH, LAYER_SLIDER_HEIGHT,
				layerSliderValue(), true, hovered || layerDragging, fade);

		Component text = Component.translatable("screen.sinanmap.world_map.tip.layer_short",
				manualLayerY == AUTO_LAYER ? Component.translatable("screen.sinanmap.world_map.layer_auto")
						: Component.literal(Integer.toString(manualLayerY)));
		graphics.centeredText(font, text, x + LAYER_SLIDER_WIDTH / 2,
				y + (LAYER_SLIDER_HEIGHT - font.lineHeight + 1) / 2, alphaColor(fade, 0xFFFFFFFF));

		ensureLayerBox();
		if (!layerBox.isFocused()) {
			layerBox.setValue(manualLayerY == AUTO_LAYER ? "" : Integer.toString(manualLayerY));
		}
		layerBox.render(graphics);
	}

	private double layerSliderValue() {
		if (manualLayerY == AUTO_LAYER) {
			return 0.0;
		}
		int clamp = Math.clamp(manualLayerY, LAYER_MIN, LAYER_MAX);
		return (clamp - LAYER_MIN) / (double) (LAYER_MAX - LAYER_MIN);
	}

	private void setLayerFromMouse(double mouseX) {
		int left = layerTrackLeft();
		int right = layerTrackRight();
		double t = Math.clamp((mouseX - left) / Math.max(1.0, right - left), 0.0, 1.0);
		if (t <= 0.0) {
			manualLayerY = AUTO_LAYER;
			return;
		}
		manualLayerY = (int) Math.round(LAYER_MIN + t * (LAYER_MAX - LAYER_MIN));
	}

	private static Component dimensionLabel(String dimension) {
		String key = Dimensions.translationKey(dimension);
		return key == null ? Component.literal(dimension) : Component.translatable(key);
	}

	private boolean handlePopupClick(MouseButtonEvent event) {
		double mouseX = event.x();
		double mouseY = event.y();
		if (dimensionOpen && dimensionSearchBox != null && dimensionSearchBox.isMouseOver(mouseX, mouseY)) {
			focusField(dimensionSearchBox);
			dimensionSearchBox.mouseClicked(mouseX, mouseY);
			return true;
		}
		if (dimensionPopupContains(mouseX, mouseY)) {
			blurFields();
			int index = (int) ((mouseY - dimensionListTop()) / PANEL_ROW_HEIGHT);
			List<String> dimensions = filteredDimensions();
			if (index >= 0 && index < dimensions.size() && mouseY >= dimensionListTop()) {
				switchDimension(dimensions.get(index));
			}
			return true;
		}
		if (layerInputContains(mouseX, mouseY)) {
			ensureLayerBox();
			layerBox.mouseClicked(mouseX, mouseY);
			focusField(layerBox);
			return true;
		}
		if (layerPopupContains(mouseX, mouseY)) {
			blurFields();
			if (layerTrackContains(mouseX, mouseY)) {
				layerDragging = true;
				setLayerFromMouse(mouseX);
			}
			return true;
		}
		if (dimensionOpen || layerOpen) {
			closePopups();
			return true;
		}
		return false;
	}

	private int panelTop() {
		return popupTop();
	}

	private int panelTitleY() {
		return panelTop() + PANEL_PADDING;
	}

	private int panelSearchY() {
		return panelTitleY() + PANEL_TITLE_HEIGHT + 2;
	}

	private int panelListTop() {
		return panelDimensionY() + PANEL_DIMENSION_HEIGHT + 3;
	}

	private int panelDimensionY() {
		return panelSearchY() + PANEL_SEARCH_HEIGHT + 2;
	}

	private static final int PANEL_DIMENSION_HEIGHT = PANEL_ROW_HEIGHT;

	private boolean panelDimensionHit(double mouseX, double mouseY) {
		return panelOpen && mouseX >= panelX() && mouseX < panelX() + PANEL_WIDTH
				&& mouseY >= panelDimensionY() && mouseY < panelDimensionY() + PANEL_DIMENSION_HEIGHT;
	}

	private int panelListBottomLimit() {
		return jumpY() - 6;
	}

	private int panelRowsVisible() {
		int available = panelListBottomLimit() - panelListTop();
		return (int) Math.clamp(available / PANEL_ROW_HEIGHT, 1, PANEL_MAX_ROWS);
	}

	private int panelBottom() {
		int wanted = panelListTop() + panelRowsVisible() * PANEL_ROW_HEIGHT + PANEL_PADDING;
		return Math.max(panelListTop() + PANEL_ROW_HEIGHT, Math.min(wanted, panelListBottomLimit()));
	}

	private boolean panelContains(double mouseX, double mouseY) {
		return panelOpen && mouseX >= panelX() && mouseX < panelX() + PANEL_WIDTH
				&& mouseY >= panelTop() && mouseY < panelBottom();
	}

	private boolean overlayContains(double mouseX, double mouseY) {
		if (searchBox != null && searchBox.isMouseOver(mouseX, mouseY)) {
			return true;
		}
		if (jumpBox != null && jumpBox.isMouseOver(mouseX, mouseY)) {
			return true;
		}
		if (dimensionSearchBox != null && dimensionSearchBox.isMouseOver(mouseX, mouseY)) {
			return true;
		}
		if (!jumpOpen && jumpHit(mouseX, mouseY)) {
			return true;
		}
		return panelContains(mouseX, mouseY) || anyPopupContains(mouseX, mouseY);
	}

	private int panelMaxScroll() {
		int content = panelRows.size() * PANEL_ROW_HEIGHT;
		return Math.max(0, content - (panelBottom() - panelListTop()));
	}

	private int panelRowAt(double mouseY) {
		if (mouseY < panelListTop() || mouseY >= panelBottom()) {
			return -1;
		}
		int index = (int) ((mouseY - panelListTop() + panelScroll) / PANEL_ROW_HEIGHT);
		return index >= 0 && index < panelRows.size() ? index : -1;
	}

	private void refreshPanelRows() {
		Minecraft minecraft = Minecraft.getInstance();
		WaypointStore store = WaypointManager.instance().store(minecraft);
		String dimension = panelDimensionId();
		if (store.revision() == panelRevision && panelQuery.equals(panelBuiltQuery)
				&& dimension.equals(panelBuiltDimension)) {
			return;
		}
		panelRevision = store.revision();
		panelBuiltQuery = panelQuery;
		panelBuiltDimension = dimension;

		List<Waypoint> matching = new ArrayList<>();
		for (Waypoint waypoint : store.inDimension(dimension)) {
			if (!panelQuery.isEmpty()
					&& !waypoint.name().toLowerCase(Locale.ROOT).contains(panelQuery)) {
				continue;
			}
			matching.add(waypoint);
		}
		LocalPlayer player = minecraft.player;
		if (player == null) {
			matching.sort((first, second) -> first.name().compareTo(second.name()));
		} else {
			matching.sort((first, second) -> Double.compare(
					Math.hypot(displayWaypointX(first) - player.getX(), displayWaypointZ(first) - player.getZ()),
					Math.hypot(displayWaypointX(second) - player.getX(), displayWaypointZ(second) - player.getZ())));
		}
		panelRows = List.copyOf(matching);
		panelScroll = (int) Math.clamp(panelScroll, 0, panelMaxScroll());
	}

	private List<String> panelDimensionOptions() {
		Minecraft minecraft = Minecraft.getInstance();
		String current = currentDimension();
		List<String> others = new ArrayList<>();
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).view()) {
			String dimension = waypoint.pos().dimension();
			if (!dimension.equals(current) && !others.contains(dimension)) {
				others.add(dimension);
			}
		}
		others.sort(Comparator.comparingInt(WorldMapScreen::dimensionOrder)
				.thenComparing(Comparator.naturalOrder()));
		List<String> result = new ArrayList<>(others.size() + 1);
		result.add(current);
		result.addAll(others);
		return result;
	}

	private void cyclePanelDimension() {
		List<String> options = panelDimensionOptions();
		if (options.size() <= 1) {
			return;
		}
		int index = options.indexOf(panelDimensionId());
		String next = options.get((index + 1) % options.size());
		panelDimension = next.equals(currentDimension()) ? null : next;
		panelScroll = 0;
		refreshPanelRows();
	}

	private void goToWaypoint(Waypoint waypoint) {
		WaypointManager.instance().select(waypoint.id());
		animateCenterTo(displayWaypointX(waypoint), displayWaypointZ(waypoint));
	}

	private void drawWaypointPanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!panelOpen) {
			return;
		}
		ensureSearchBox();
		refreshPanelRows();

		float appear = Math.clamp(
				(System.nanoTime() - panelOpenedNanos) / (float) PANEL_APPEAR_NANOS, 0.0F, 1.0F);
		float fade = appear * appear * (3.0F - 2.0F * appear);
		int x = panelX();
		int bottom = panelBottom();

		graphics.text(font, Component.translatable("screen.sinanmap.world_map.waypoints"),
				x + PANEL_PADDING, panelTitleY(), alphaColor(fade, 0xFFCCCCCC), false);

		searchBox.render(graphics);

		drawPanelDimensionChip(graphics, mouseX, mouseY, fade);

		int listTop = panelListTop();
		if (panelRows.isEmpty()) {
			graphics.text(font, Component.translatable("screen.sinanmap.waypoint.empty"),
					x + PANEL_PADDING, listTop + 2, alphaColor(fade, 0xFF9CA3AF), false);
			return;
		}

		LocalPlayer player = Minecraft.getInstance().player;
		graphics.enableScissor(x, listTop, x + PANEL_WIDTH, bottom);
		for (int i = 0; i < panelRows.size(); i++) {
			int rowY = listTop + i * PANEL_ROW_HEIGHT - panelScroll;
			if (rowY + PANEL_ROW_HEIGHT <= listTop || rowY >= bottom) {
				continue;
			}
			boolean hovered = panelContains(mouseX, mouseY)
					&& mouseY >= rowY && mouseY < rowY + PANEL_ROW_HEIGHT;
			if (hovered) {
				graphics.fill(x + 1, rowY, x + PANEL_WIDTH - 1, rowY + PANEL_ROW_HEIGHT,
						alphaColor(fade, 0x40FFFFFF));
			}
			Waypoint waypoint = panelRows.get(i);
			int textY = rowY + (PANEL_ROW_HEIGHT - font.lineHeight + 1) / 2;
			boolean other = !waypoint.pos().dimension().equals(currentDimension());
			String dimensionTag = other ? shortDimensionLabel(waypoint.pos().dimension()) : "";
			String distance = player == null ? "" : "%d m".formatted(Math.round(Math.hypot(
					displayWaypointX(waypoint) - player.getX(), displayWaypointZ(waypoint) - player.getZ())));
			int trailing = (distance.isEmpty() ? 0 : font.width(distance) + 4)
					+ (dimensionTag.isEmpty() ? 0 : font.width(dimensionTag) + 4);
			int nameRoom = PANEL_WIDTH - PANEL_PADDING * 2 - trailing;
			String name = waypoint.name();
			if (font.width(name) > nameRoom) {
				name = font.plainSubstrByWidth(name, Math.max(1, nameRoom - font.width(ELLIPSIS))) + ELLIPSIS;
			}
			int nameColor = waypoint.visible() ? waypoint.color() : 0xFF6E6E6E;
			graphics.text(font, name, x + PANEL_PADDING, textY,
					alphaColor(fade, other ? dimColor(nameColor) : nameColor), false);
			int right = x + PANEL_WIDTH - PANEL_PADDING;
			if (!distance.isEmpty()) {
				right -= font.width(distance);
				graphics.text(font, distance, right, textY,
						alphaColor(fade, other ? 0xFF7C828C : 0xFF9CA3AF), false);
				right -= 4;
			}
			if (!dimensionTag.isEmpty()) {
				right -= font.width(dimensionTag);
				graphics.text(font, dimensionTag, right, textY, alphaColor(fade, 0xFF7C828C), false);
			}
		}
		graphics.disableScissor();

		int maxScroll = panelMaxScroll();
		if (maxScroll > 0) {
			int trackHeight = bottom - listTop;
			int content = panelRows.size() * PANEL_ROW_HEIGHT;
			int thumbHeight = Math.max(8, trackHeight * trackHeight / Math.max(1, content));
			int thumbY = listTop + (trackHeight - thumbHeight) * panelScroll / maxScroll;
			graphics.fill(x + PANEL_WIDTH - 2, listTop, x + PANEL_WIDTH, bottom,
					alphaColor(fade, 0x30000000));
			graphics.fill(x + PANEL_WIDTH - 2, thumbY, x + PANEL_WIDTH, thumbY + thumbHeight,
					alphaColor(fade, 0x80FFFFFF));
		}
	}

	private void drawPanelDimensionChip(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float fade) {
		int x = panelX();
		int y = panelDimensionY();
		int bottom = y + PANEL_DIMENSION_HEIGHT;
		boolean hovered = panelDimensionHit(mouseX, mouseY);
		graphics.fill(x + 1, y, x + PANEL_WIDTH - 1, bottom,
				alphaColor(fade, hovered ? 0x30FFFFFF : 0x18FFFFFF));
		String dimension = panelDimensionId();
		boolean other = !dimension.equals(currentDimension());
		int textY = y + (PANEL_DIMENSION_HEIGHT - font.lineHeight + 1) / 2;
		graphics.text(font, Component.translatable("screen.sinanmap.world_map.waypoint_dimension",
						dimensionLabel(dimension)),
				x + PANEL_PADDING, textY, alphaColor(fade, other ? 0xFFFFC46B : 0xFFCCCCCC), false);
		if (panelDimensionOptions().size() > 1) {
			graphics.text(font, ">", x + PANEL_WIDTH - PANEL_PADDING - font.width(">"), textY,
					alphaColor(fade, hovered ? 0xFFFFFFFF : 0xFF9CA3AF), false);
		}
	}

	private String shortDimensionLabel(String dimension) {
		String label = dimensionLabel(dimension).getString();
		int room = PANEL_WIDTH / 3;
		return font.width(label) > room ? font.plainSubstrByWidth(label, room) : label;
	}

	private static int dimColor(int color) {
		return (color & 0x00FFFFFF) | 0xB0000000;
	}


	private int jumpX() {
		return BUTTON_MARGIN;
	}

	private int jumpY() {
		return height - BUTTON_MARGIN - BAR_HEIGHT - JUMP_BOTTOM_GAP - JUMP_HEIGHT;
	}

	private boolean jumpHit(double mouseX, double mouseY) {
		return mouseX >= jumpX() && mouseX < jumpX() + JUMP_WIDTH
				&& mouseY >= jumpY() && mouseY < jumpY() + JUMP_HEIGHT;
	}

	private void ensureJumpBox() {
		if (jumpBox == null) {
			jumpBox = new SinanTextField(font);
			jumpBox.setMaxLength(24);
			jumpBox.setHint(Component.translatable("screen.sinanmap.world_map.jump_hint"));
		}
		jumpBox.setBounds(jumpX(), jumpY(), JUMP_WIDTH, JUMP_HEIGHT);
	}

	private void openJump() {
		jumpOpen = true;
		ensureJumpBox();
		focusField(jumpBox);
	}

	private void closeJump() {
		jumpBox = null;
		jumpOpen = false;
	}

	private void commitJump() {
		String text = jumpBox == null ? "" : jumpBox.getValue().strip();
		double[] target = parseCoordinates(text);
		if (target == null) {
			jumpHint = Component.translatable("screen.sinanmap.world_map.jump_invalid").getString();
			jumpHintUntilNanos = System.nanoTime() + JUMP_HINT_NANOS;
			return;
		}
		jumpHint = "";
		jumpHintUntilNanos = 0L;
		animateCenterTo(target[0], target[1]);
		closeJump();
	}

	private static double[] parseCoordinates(String text) {
		if (text == null || text.isEmpty()) {
			return null;
		}
		String[] parts = text.replace(',', ' ').strip().split("\\s+");
		if (parts.length != 2) {
			return null;
		}
		try {
			double x = Double.parseDouble(parts[0]);
			double z = Double.parseDouble(parts[1]);
			if (!Double.isFinite(x) || !Double.isFinite(z)) {
				return null;
			}
			return new double[] {
					Math.clamp(x, -JUMP_LIMIT, JUMP_LIMIT),
					Math.clamp(z, -JUMP_LIMIT, JUMP_LIMIT)};
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void drawJumpInput(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int x = jumpX();
		int y = jumpY();
		int textY = y + (JUMP_HEIGHT - font.lineHeight + 1) / 2;
		if (jumpOpen) {
			ensureJumpBox();
			jumpBox.render(graphics);
		} else {
			boolean hovered = jumpHit(mouseX, mouseY);
			graphics.fill(x, y, x + JUMP_WIDTH, y + JUMP_HEIGHT,
					hovered ? SinanStyle.BACKGROUND_ACTIVE : SinanStyle.BACKGROUND);
			SinanStyle.outline(graphics, x, y, JUMP_WIDTH, JUMP_HEIGHT,
					hovered ? SinanStyle.BORDER_HOVER : SinanStyle.BORDER_IDLE);
			graphics.text(font, Component.translatable("screen.sinanmap.world_map.jump"),
					x + 3, textY, hovered ? 0xFFFFFFFF : 0xFFB4B4B4, false);
		}
		boolean hintVisible = !jumpHint.isEmpty() && System.nanoTime() < jumpHintUntilNanos;
		if (hintVisible) {
			graphics.text(font, jumpHint, x + JUMP_WIDTH + 4, textY, 0xFFFF8080, false);
		} else if (!jumpOpen) {
			graphics.text(font, Component.translatable("screen.sinanmap.world_map.jump_hint"),
					x + JUMP_WIDTH + 4, textY, 0xFF8A8A8A, false);
		}
	}
}
