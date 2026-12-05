package sinanmap.client.map;

import java.util.List;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.biome.Biome;

import org.joml.Matrix3x2fStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.coord.CoordinateSpaces;
import sinanmap.common.coord.Dimensions;
import sinanmap.common.coord.Heading;
import sinanmap.common.coord.ScreenPoint;
import sinanmap.common.hud.MinimapLayout;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.hud.ScreenAnchor;
import sinanmap.common.hud.ScreenRect;
import sinanmap.common.map.CenterOutSweep;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.map.ZoomAnimator;
import sinanmap.common.net.TrackedPlayersS2C;
import sinanmap.common.waypoint.Waypoint;
import sinanmap.client.map.data.ClientChunkColorProvider;
import sinanmap.client.map.data.MapStorage;
import sinanmap.client.map.render.MarkerRenderer;
import sinanmap.client.map.render.TilePage;
import sinanmap.client.map.render.TileVariants;
import sinanmap.client.map.render.WorldTilePages;
import sinanmap.client.mixin.ToastManagerAccessor;
import sinanmap.client.radar.EntityRadar;
import sinanmap.client.radar.TrackedPlayers;
import sinanmap.client.waypoint.WaypointManager;
import sinanmap.client.waypoint.WaypointRenderer;

public final class MinimapHud {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int UNEXPLORED_BACKGROUND = 0x80000000;

	private static final int MAX_UPLOADS_PER_FRAME = 2;

	private static final double LAYER_PULSE = 1.35;

	private static final float TEXT_SCALE = 0.7F;

	public static final double ZOOM_STEP = 1.15;

	private static final double MARKER_SCREEN_RATIO = 0.12;

	private final MinimapSettings settings;
	private final ClientChunkColorProvider colorProvider;
	private final MarkerRenderer markerRenderer = new MarkerRenderer();
	private final ZoomAnimator zoom = new ZoomAnimator(1.0);

	private final EntityRadar entityRadar = new EntityRadar();

	private final WorldTilePages tiles;

	private final ZoomAnimator layerTransition = new ZoomAnimator(1.0);

	private final ZoomAnimator topRightShift = new ZoomAnimator(0.0);

	private boolean firstFrameLogged;

	private boolean appeared;

	private long lastFrameNanos;

	private int lastLayer = Integer.MAX_VALUE;

	private CenterOutSweep fillSweep;
	private int fillSweepColumns;
	private int fillSweepRows;
	private int fillSweepLayer = Integer.MAX_VALUE;

	private int viewMinChunkX = Integer.MAX_VALUE;
	private int viewMinChunkZ = Integer.MAX_VALUE;
	private int viewMaxChunkX = Integer.MIN_VALUE;
	private int viewMaxChunkZ = Integer.MIN_VALUE;
	private int viewMinPageX;
	private int viewMinPageZ;
	private int viewMaxPageX;
	private int viewMaxPageZ;

	public MinimapHud(ClientChunkColorProvider colorProvider, MinimapSettings settings) {
		this.colorProvider = colorProvider;
		this.settings = settings;
		this.tiles = WorldTilePages.shared(colorProvider);
		this.topRightShift.setSlow(true);
	}

	public void register() {
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "minimap"), this::render);
		LOGGER.info("小地图 HUD 已注册 | {}×{} 自动缩放={} 锁定正北={} 位置={}",
				settings.width(), settings.height(), settings.autoZoom(),
				!settings.rotateWithPlayer(), settings.anchor());
	}

	public MinimapSettings settings() {
		return settings;
	}

	public void renderPreview(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		render(graphics, deltaTracker, true);
	}

	public void zoomBy(double factor) {
		settings.setAutoZoom(false);
		settings.setBlocksPerPixel(zoom.target() * factor);
	}

	public void zoomTo(double value) {
		settings.setAutoZoom(false);
		settings.setBlocksPerPixel(value);
	}

	public double zoomTarget() {
		return zoom.target();
	}

	private void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		render(graphics, deltaTracker, Minecraft.getInstance().screen == null);
	}

	private void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, boolean allowWork) {
		colorProvider.beginFrame();
		if (!settings.enabled()) {
			appeared = false;
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null) {
			appeared = false;
			return;
		}

		int guiScale = Math.max(1, minecraft.getWindow().getGuiScale());
		long now = System.nanoTime();
		double deltaMillis = lastFrameNanos == 0L ? 0.0 : (now - lastFrameNanos) / 1.0e6;
		lastFrameNanos = now;

		colorProvider.refreshSky();

		zoom.setTarget(settings.autoZoom()
				? Math.max(1.0, MinimapSettings.AUTO_BLOCKS_PER_GUI_PIXEL / guiScale)
				: settings.blocksPerPixel());
		zoom.update(deltaMillis);

		float yaw = player.getYRot();
		float rotation = settings.rotateWithPlayer() ? Heading.followRotation(yaw) : 0.0F;
		double playerX = player.getX();
		double playerZ = player.getZ();
		double blocksPerDevice = zoom.current();
		double blocksPerGui = blocksPerDevice * guiScale;

		int layer = colorProvider.resolveLayer(settings.layerMode());
		if (!appeared) {
			appeared = true;
			layerTransition.snapTo(APPEAR_SCALE);
		}
		if (layer != lastLayer && lastLayer != Integer.MAX_VALUE
				&& !LayerSelector.isSameKind(lastLayer, layer)) {
			layerTransition.snapTo(LayerSelector.isDeeper(lastLayer, layer) ? 1.0 / LAYER_PULSE : LAYER_PULSE);
		}
		lastLayer = layer;
		layerTransition.setTarget(1.0);
		layerTransition.update(deltaMillis);
		colorProvider.setLayer(layer);

		int underground = LayerSelector.isCave(layer) ? 1 : 0;
		if (lastUnderground < 0) {
			lastUnderground = underground;
		} else if (underground != lastUnderground) {
			lastUnderground = underground;
			showSwitchIcon(underground == 1 ? UI_CAVE_TEXTURE : UI_SURFACE_TEXTURE, now);
		}
		int night = isNight() ? 1 : 0;
		if (lastNight < 0) {
			lastNight = night;
		} else if (night != lastNight) {
			lastNight = night;
			showSwitchIcon(night == 1 ? UI_NIGHT_TEXTURE : UI_DAY_TEXTURE, now);
		}
		int weather = weatherState();
		if (lastWeather < 0) {
			lastWeather = weather;
		} else if (weather != lastWeather) {
			lastWeather = weather;
			if (weather != WEATHER_CLEAR) {
				showWeatherIcon(weather, now);
			}
		}

		colorProvider.refreshLoadedChunks(now);
		for (long packed : colorProvider.drainChangedChunks()) {
			tiles.markStale(layer, (int) (packed >> 32), (int) packed);
		}
		for (long packed : colorProvider.drainArrivedChunks()) {
			tiles.markArrived(layer, (int) (packed >> 32), (int) packed);
		}

		boolean topRight = settings.anchor() == ScreenAnchor.TOP_RIGHT;
		topRightShift.setTarget(topRight ? topRightAvoidance(player) : 0.0);
		topRightShift.update(deltaMillis);
		int pushDown = (int) Math.round(topRightShift.current());
		ScreenRect rect = MinimapLayout.compute(settings.anchor(), settings.offsetX(),
				settings.offsetY() + pushDown,
				settings.width(), settings.height(), graphics.guiWidth(), graphics.guiHeight());

		tiles.ensureLevel(minecraft.level);
		tiles.ensureWorld(MapStorage.currentRoot(minecraft));

		updateViewRange(rect, playerX, playerZ, rotation, blocksPerGui);
		if (allowWork) {
			colorProvider.beginWarm();
			tiles.retryUnexplored(now);
			warmVisible(layer, playerX, playerZ);
		}

		drawTerrain(graphics, rect, layer, playerX, playerZ, rotation, blocksPerGui, blocksPerDevice < 1.0);
		drawWaypoints(graphics, rect, playerX, playerZ, rotation, guiScale, blocksPerDevice);
		drawTrackedPlayers(graphics, rect, playerX, playerZ, rotation, guiScale, blocksPerDevice);
		entityRadar.refresh(minecraft.level, player, settings);
		entityRadar.drawOnMinimap(graphics, rect, rotation, playerX, player.getY(), playerZ,
				layerTransition.current() / Math.max(1.0e-6, blocksPerGui));
		drawSwitchIcon(graphics, rect, now);

		ScreenPoint direction = Heading.screenDirection(rotation, yaw);
		double markerSize = Math.min(rect.width(), rect.height()) * MARKER_SCREEN_RATIO;
		markerRenderer.draw(graphics,
				rect.x() + rect.width() / 2.0, rect.y() + rect.height() / 2.0,
				markerSize, direction.x(), direction.y());

		drawCompass(graphics, rect, rotation);

		if (!firstFrameLogged) {
			firstFrameLogged = true;
			LOGGER.info("小地图已改为画共享瓦片 | {}×{} GUI × 缩放 {} | 每方块={} 设备像素 覆盖={}×{} 方块 层={}",
					settings.width(), settings.height(), guiScale,
					"%.2f".formatted(1.0 / Math.max(1.0e-9, blocksPerDevice)),
					Math.round(rect.width() * blocksPerGui), Math.round(rect.height() * blocksPerGui),
					LayerSelector.isCave(layer) ? "洞穴 Y=" + layer : "地表");
		}

		drawInfoLines(graphics, minecraft, player, rect);
	}

	private void drawInfoLines(GuiGraphicsExtractor graphics, Minecraft minecraft, LocalPlayer player,
			ScreenRect rect) {
		List<MinimapSettings.InfoLine> lines = settings.infoLines();
		if (lines.isEmpty()) {
			return;
		}
		Font font = minecraft.font;
		double lineHeight = font.lineHeight * TEXT_SCALE + 1;
		double y = rect.bottom() + 3;
		MinimapSettings.TextAlign align = settings.infoAlign();
		for (MinimapSettings.InfoLine line : lines) {
			String text = infoText(minecraft, player, line);
			if (text == null || text.isEmpty()) {
				continue;
			}
			double textWidth = font.width(text) * TEXT_SCALE;
			double x = switch (align) {
				case LEFT -> rect.x();
				case CENTER -> rect.x() + (rect.width() - textWidth) / 2.0;
				case RIGHT -> rect.right() - textWidth;
			};
			drawSmallText(graphics, font, text, x, y);
			y += lineHeight;
		}
	}

	private String infoText(Minecraft minecraft, LocalPlayer player, MinimapSettings.InfoLine line) {
		ClientLevel level = minecraft.level;
		return switch (line) {
			case COORDS -> player.getBlockX() + ", " + player.getBlockY() + ", " + player.getBlockZ();
			case TIME -> level == null ? null : clockText(level.getLevelData().getGameTime());
			case BIOME -> level == null ? null : biomeName(level, player);
			case DIMENSION -> level == null ? null : Component
					.translatable(Dimensions.translationKey(level.dimension().identifier().toString()))
					.getString();
		};
	}

	private String clockText(long dayTime) {
		long ticks = Math.floorMod(dayTime, 24000L);
		long totalMinutes = (ticks + 6000L) % 24000L * 60L / 1000L;
		int hour = (int) (totalMinutes / 60L);
		int minute = (int) (totalMinutes % 60L);
		if (settings.clock24()) {
			return "%02d:%02d".formatted(hour, minute);
		}
		String suffix = Component.translatable(hour < 12
				? "screen.sinanmap.hud_edit.am" : "screen.sinanmap.hud_edit.pm").getString();
		int hour12 = hour % 12;
		if (hour12 == 0) {
			hour12 = 12;
		}
		return "%d:%02d %s".formatted(hour12, minute, suffix);
	}

	private static String biomeName(ClientLevel level, LocalPlayer player) {
		return level.getBiome(player.blockPosition()).unwrapKey()
				.map(key -> Component.translatable(
						"biome." + key.identifier().getNamespace() + "." + key.identifier().getPath()).getString())
				.orElse("");
	}

	private static final Identifier UI_SURFACE_TEXTURE = guiIcon("surface");
	private static final Identifier UI_CAVE_TEXTURE = guiIcon("cave");
	private static final Identifier UI_DAY_TEXTURE = guiIcon("day");
	private static final Identifier UI_NIGHT_TEXTURE = guiIcon("night");

	private static final int UI_ICON_SIZE = 17;

	private static Identifier guiIcon(String name) {
		return Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, name);
	}

	private static final int SWITCH_ICON_SIZE = 10;
	private static final int SWITCH_ICON_MARGIN = 2;
	private static final long SWITCH_FADE_IN_NANOS = 180_000_000L;
	private static final long SWITCH_HOLD_NANOS = 600_000_000L;
	private static final long SWITCH_FADE_OUT_NANOS = 420_000_000L;

	private static final int NIGHT_SKY_DARKEN = 4;

	private static final Identifier WEATHER_RAIN_TEXTURE = weatherTexture("weather_rain");
	private static final Identifier WEATHER_THUNDER_TEXTURE = weatherTexture("weather_thunder");
	private static final Identifier WEATHER_SNOW_TEXTURE = weatherTexture("weather_snow");
	private static final int WEATHER_TEXTURE_SIZE = 10;
	private static final int WEATHER_CLEAR = 0;
	private static final int WEATHER_RAIN = 1;
	private static final int WEATHER_THUNDER = 2;
	private static final int WEATHER_SNOW = 3;

	private static Identifier weatherTexture(String name) {
		return Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, name);
	}

	private Identifier switchTexture;
	private int switchSourceSize = UI_ICON_SIZE;
	private long switchStartNanos;
	private int lastUnderground = -1;
	private int lastNight = -1;
	private int lastWeather = -1;

	private void showSwitchIcon(Identifier texture, long now) {
		switchTexture = texture;
		switchSourceSize = UI_ICON_SIZE;
		switchStartNanos = now;
	}

	private void showWeatherIcon(int weather, long now) {
		Identifier texture = switch (weather) {
			case WEATHER_THUNDER -> WEATHER_THUNDER_TEXTURE;
			case WEATHER_RAIN -> WEATHER_RAIN_TEXTURE;
			case WEATHER_SNOW -> WEATHER_SNOW_TEXTURE;
			default -> null;
		};
		if (texture == null) {
			return;
		}
		switchTexture = texture;
		switchSourceSize = WEATHER_TEXTURE_SIZE;
		switchStartNanos = now;
	}

	private int weatherState() {
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft.level;
		LocalPlayer player = minecraft.player;
		if (level == null || player == null) {
			return WEATHER_CLEAR;
		}
		if (level.getThunderLevel(1.0F) > RAIN_LEVEL_THRESHOLD) {
			return WEATHER_THUNDER;
		}
		if (level.getRainLevel(1.0F) > RAIN_LEVEL_THRESHOLD) {
			return isSnowingAt(level, player) ? WEATHER_SNOW : WEATHER_RAIN;
		}
		return WEATHER_CLEAR;
	}

	private static final float RAIN_LEVEL_THRESHOLD = 0.35F;

	private static boolean isSnowingAt(ClientLevel level, LocalPlayer player) {
		try {
			BlockPos pos = player.blockPosition();
			return level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel())
					== Biome.Precipitation.SNOW;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private void drawSwitchIcon(GuiGraphicsExtractor graphics, ScreenRect rect, long now) {
		if (switchTexture == null) {
			return;
		}
		long elapsed = now - switchStartNanos;
		long holdEnd = SWITCH_FADE_IN_NANOS + SWITCH_HOLD_NANOS;
		if (elapsed < 0L || elapsed >= holdEnd + SWITCH_FADE_OUT_NANOS) {
			switchTexture = null;
			return;
		}
		float alpha;
		if (elapsed < SWITCH_FADE_IN_NANOS) {
			alpha = elapsed / (float) SWITCH_FADE_IN_NANOS;
		} else if (elapsed < holdEnd) {
			alpha = 1.0F;
		} else {
			alpha = 1.0F - (elapsed - holdEnd) / (float) SWITCH_FADE_OUT_NANOS;
		}
		int color = ((int) (Math.clamp(alpha, 0.0F, 1.0F) * 255.0F) << 24) | 0xFFFFFF;
		int x = rect.x() + SWITCH_ICON_MARGIN;
		int y = rect.bottom() - SWITCH_ICON_SIZE - SWITCH_ICON_MARGIN;
		float scale = SWITCH_ICON_SIZE / (float) switchSourceSize;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, switchTexture, 0, 0,
				switchSourceSize, switchSourceSize, color);
		pose.popMatrix();
	}

	private boolean isNight() {
		ClientLevel level = Minecraft.getInstance().level;
		return level != null && level.getSkyDarken() >= NIGHT_SKY_DARKEN;
	}

	private static final double APPEAR_SCALE = 1.45;

	private static final int EFFECT_ROW_SHIFT = 27;

	private static final int EFFECT_TWO_ROW_SHIFT = 53;

	private static double topRightAvoidance(LocalPlayer player) {
		return Math.max(potionEffectsShift(player), toastShift());
	}

	private static double toastShift() {
		ToastManager toasts = Minecraft.getInstance().getToastManager();
		int slots = ((ToastManagerAccessor) toasts).sinanmap$occupiedSlots().length();
		return (double) slots * Toast.SLOT_HEIGHT;
	}

	private static int potionEffectsShift(LocalPlayer player) {
		int positive = 0;
		int other = 0;
		for (MobEffectInstance instance : player.getActiveEffects()) {
			if (!instance.showIcon()) {
				continue;
			}
			if (instance.getEffect().value().isBeneficial()) {
				positive++;
			} else {
				other++;
			}
		}
		if (positive == 0 && other == 0) {
			return 0;
		}
		return other > 0 ? EFFECT_TWO_ROW_SHIFT : EFFECT_ROW_SHIFT;
	}

	private static void drawSmallText(GuiGraphicsExtractor graphics, Font font, String text, double x, double y) {
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) x, (float) y);
		pose.scale(TEXT_SCALE, TEXT_SCALE);
		graphics.text(font, text, 0, 0, 0xFFFFFFFF);
		pose.popMatrix();
	}

	private static void drawCompassLabel(GuiGraphicsExtractor graphics, Font font, String label,
			double x, double y, float scale, int color, int backgroundColor) {
		double width = font.width(label) * scale;
		double height = font.lineHeight * scale;
		graphics.fill((int) Math.floor(x) - COMPASS_BACKGROUND_PAD,
				(int) Math.floor(y) - COMPASS_BACKGROUND_PAD,
				(int) Math.ceil(x + width) + COMPASS_BACKGROUND_PAD,
				(int) Math.ceil(y + height) + COMPASS_BACKGROUND_PAD,
				backgroundColor);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) x, (float) y);
		pose.scale(scale, scale);
		graphics.text(font, label, 0, 0, color, false);
		pose.popMatrix();
	}

	private void updateViewRange(ScreenRect rect, double playerX, double playerZ,
			float rotation, double blocksPerGui) {
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double centerX = rect.x() + rect.width() / 2.0;
		double centerY = rect.y() + rect.height() / 2.0;
		double minX = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double minZ = Double.MAX_VALUE;
		double maxZ = -Double.MAX_VALUE;
		for (int corner = 0; corner < 4; corner++) {
			double guiX = (corner & 1) == 0 ? rect.x() : rect.right();
			double guiY = (corner & 2) == 0 ? rect.y() : rect.bottom();
			double u = guiX - centerX;
			double v = guiY - centerY;
			double worldX = playerX + (u * cos + v * sin) * blocksPerGui;
			double worldZ = playerZ + (-u * sin + v * cos) * blocksPerGui;
			minX = Math.min(minX, worldX);
			maxX = Math.max(maxX, worldX);
			minZ = Math.min(minZ, worldZ);
			maxZ = Math.max(maxZ, worldZ);
		}
		viewMinChunkX = CoordinateSpaces.blockToChunk((int) Math.floor(minX));
		viewMaxChunkX = CoordinateSpaces.blockToChunk((int) Math.floor(maxX));
		viewMinChunkZ = CoordinateSpaces.blockToChunk((int) Math.floor(minZ));
		viewMaxChunkZ = CoordinateSpaces.blockToChunk((int) Math.floor(maxZ));
		viewMinPageX = Math.floorDiv(viewMinChunkX, WorldTilePages.PAGE_CHUNKS);
		viewMaxPageX = Math.floorDiv(viewMaxChunkX, WorldTilePages.PAGE_CHUNKS);
		viewMinPageZ = Math.floorDiv(viewMinChunkZ, WorldTilePages.PAGE_CHUNKS);
		viewMaxPageZ = Math.floorDiv(viewMaxChunkZ, WorldTilePages.PAGE_CHUNKS);
	}

	private void warmVisible(int layer, double playerX, double playerZ) {
		int columns = viewMaxChunkX - viewMinChunkX + 1;
		int rows = viewMaxChunkZ - viewMinChunkZ + 1;
		int centerChunkX = CoordinateSpaces.blockToChunk((int) Math.floor(playerX));
		int centerChunkZ = CoordinateSpaces.blockToChunk((int) Math.floor(playerZ));
		if (fillSweep == null || columns != fillSweepColumns || rows != fillSweepRows
				|| layer != fillSweepLayer) {
			fillSweep = new CenterOutSweep(columns, rows,
					Math.clamp(centerChunkX - viewMinChunkX, 0, Math.max(0, columns - 1)),
					Math.clamp(centerChunkZ - viewMinChunkZ, 0, Math.max(0, rows - 1)));
			fillSweepColumns = columns;
			fillSweepRows = rows;
			fillSweepLayer = layer;
		}

		tiles.setMinimapProtectedRange(layer, viewMinPageX, viewMinPageZ, viewMaxPageX, viewMaxPageZ);
		int nightAlpha = (int) Math.round(colorProvider.skyDarkenFraction() * 255.0);
		boolean wantDay = nightAlpha < 255;
		boolean wantNight = nightAlpha > 0;

		int touched = 0;
		TilePage[] pages = touchedPages;
		int uploads = 0;
		while (fillSweep.hasNext() && !colorProvider.isWarmSpent()) {
			if (!fillSweep.inRange()) {
				fillSweep.advance();
				continue;
			}
			TilePage page = tiles.fillChunkNow(layer,
					viewMinChunkX + fillSweep.x(), viewMinChunkZ + fillSweep.y());
			if (page == null) {
				break;
			}
			fillSweep.advance();
			boolean seen = false;
			for (int i = 0; i < touched; i++) {
				if (pages[i] == page) {
					seen = true;
					break;
				}
			}
			if (seen) {
				continue;
			}
			if (touched < pages.length) {
				pages[touched++] = page;
			}
			if (tiles.upload(page, wantDay, wantNight) && ++uploads >= MAX_UPLOADS_PER_FRAME) {
				break;
			}
		}
		if (!fillSweep.hasNext()) {
			fillSweep = null;
		}
	}

	private final TilePage[] touchedPages = new TilePage[8];

	private void drawTerrain(GuiGraphicsExtractor graphics, ScreenRect rect, int layer,
			double playerX, double playerZ, float rotation, double blocksPerGui, boolean sharp) {
		graphics.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), UNEXPLORED_BACKGROUND);

		int size = WorldTilePages.PAGE_BLOCKS;
		int nightAlpha = (int) Math.round(colorProvider.skyDarkenFraction() * 255.0);
		double scale = layerTransition.current() / Math.max(1.0e-6, blocksPerGui);

		Matrix3x2fStack pose = graphics.pose();
		graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
		pose.pushMatrix();
		pose.translate((float) (rect.x() + rect.width() / 2.0), (float) (rect.y() + rect.height() / 2.0));
		pose.rotate((float) Math.toRadians(rotation));
		pose.scale((float) scale, (float) scale);
		pose.translate((float) -playerX, (float) -playerZ);
		for (int pageZ = viewMinPageZ; pageZ <= viewMaxPageZ; pageZ++) {
			for (int pageX = viewMinPageX; pageX <= viewMaxPageX; pageX++) {
				TilePage page = tiles.find(layer, pageX, pageZ);
				if (page == null || !page.loaded()) {
					continue;
				}
				TileVariants textures = page.textures();
				int x0 = pageX * size;
				int z0 = pageZ * size;
				if (nightAlpha < 255) {
					WorldTilePages.drawPage(graphics, sharp ? textures.daySharpId() : textures.dayId(),
							x0, z0, size, 0xFFFFFFFF);
				}
				if (nightAlpha > 0) {
					WorldTilePages.drawPage(graphics, sharp ? textures.nightSharpId() : textures.nightId(),
							x0, z0, size, nightAlpha << 24 | 0xFFFFFF);
				}
			}
		}
		drawOverlays(graphics, rect, scale, playerX, playerZ);
		pose.popMatrix();
		graphics.disableScissor();
	}

	private static final double COMPASS_EDGE_MARGIN = 4.0;

	private static final double[][] COMPASS_DIRECTIONS = {
			{0.0, -1.0}, {1.0, 0.0}, {0.0, 1.0}, {-1.0, 0.0},
	};

	private static final String[] COMPASS_LABELS = {"N", "E", "S", "W"};

	private static final String[] COMPASS_LABELS_ZH = {"北", "东", "南", "西"};

	private static final float COMPASS_BASE_SCALE = 0.5F;

	private static final int COMPASS_BACKGROUND_PAD = 1;

	private static String[] compassLabels() {
		String language = Minecraft.getInstance().getLanguageManager().getSelected();
		return language != null && language.startsWith("zh") ? COMPASS_LABELS_ZH : COMPASS_LABELS;
	}

	private void drawCompass(GuiGraphicsExtractor graphics, ScreenRect rect, float rotation) {
		if (!settings.compass()) {
			return;
		}
		Font font = Minecraft.getInstance().font;
		String[] labels = compassLabels();
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double centerX = rect.x() + rect.width() / 2.0;
		double centerY = rect.y() + rect.height() / 2.0;
		float scale = COMPASS_BASE_SCALE * (float) settings.compassScale();
		int color = settings.compassColor();
		int background = settings.compassBackgroundColor();
		graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
		for (int i = 0; i < labels.length; i++) {
			String label = labels[i];
			double width = font.width(label) * scale;
			double height = font.lineHeight * scale;
			double margin = COMPASS_EDGE_MARGIN * scale;
			double halfExtentX = Math.max(margin, width / 2.0 + COMPASS_BACKGROUND_PAD);
			double halfExtentY = Math.max(margin, height / 2.0 + COMPASS_BACKGROUND_PAD);
			double dx = COMPASS_DIRECTIONS[i][0];
			double dz = COMPASS_DIRECTIONS[i][1];
			double dirX = dx * cos - dz * sin;
			double dirY = dx * sin + dz * cos;
			double halfWidth = Math.max(0.0, rect.width() / 2.0 - halfExtentX);
			double halfHeight = Math.max(0.0, rect.height() / 2.0 - halfExtentY);
			double t = Math.min(halfWidth / Math.max(1.0e-6, Math.abs(dirX)),
					halfHeight / Math.max(1.0e-6, Math.abs(dirY)));
			double px = centerX + dirX * t;
			double py = centerY + dirY * t;
			drawCompassLabel(graphics, font, label, px - width / 2.0, py - height / 2.0,
					scale, color, background);
		}
		graphics.disableScissor();
	}

	private void drawOverlays(GuiGraphicsExtractor graphics, ScreenRect rect, double guiPerBlock,
			double playerX, double playerZ) {
		if (!settings.chunkGrid() && !settings.slimeChunks()) {
			return;
		}
		if (guiPerBlock <= 1.0e-6) {
			return;
		}
		double chunkPixels = ChunkOverlays.CHUNK_BLOCKS * guiPerBlock;
		boolean drawGrid = settings.chunkGrid()
				&& chunkPixels >= ChunkOverlays.MIN_GRID_CHUNK_PIXELS
				&& chunkPixels <= ChunkOverlays.MAX_GRID_CHUNK_PIXELS;
		boolean drawSlime = settings.slimeChunks()
				&& chunkPixels >= ChunkOverlays.MIN_SLIME_CHUNK_PIXELS
				&& ChunkOverlays.canMarkSlimeChunks();
		if (!drawGrid && !drawSlime) {
			return;
		}

		double half = Math.hypot(rect.width(), rect.height()) / 2.0 / guiPerBlock;
		int blockMinX = (int) Math.floor(playerX - half);
		int blockMaxX = (int) Math.ceil(playerX + half);
		int blockMinZ = (int) Math.floor(playerZ - half);
		int blockMaxZ = (int) Math.ceil(playerZ + half);

		int size = ChunkOverlays.CHUNK_BLOCKS;
		int lineBlocks = ChunkOverlays.lineBlocks(1.0 / guiPerBlock);
		int inset = drawGrid ? lineBlocks : 0;
		if (drawSlime) {
			int lastChunkX = ChunkOverlays.chunkAt(blockMaxX);
			for (int chunkZ = ChunkOverlays.chunkAt(blockMinZ);
					chunkZ <= ChunkOverlays.chunkAt(blockMaxZ); chunkZ++) {
				int z = ChunkOverlays.chunkOrigin(chunkZ);
				for (int chunkX = ChunkOverlays.chunkAt(blockMinX); chunkX <= lastChunkX; chunkX++) {
					if (!ChunkOverlays.isSlimeChunk(chunkX, chunkZ)) {
						continue;
					}
					int x = ChunkOverlays.chunkOrigin(chunkX);
					graphics.fill(x + inset, z + inset, x + size, z + size,
							ChunkOverlays.SLIME_COLOR);
				}
			}
		}
		if (drawGrid) {
			int color = settings.chunkGridColor();
			int firstChunkZ = ChunkOverlays.chunkAt(blockMinZ);
			int lastChunkZ = ChunkOverlays.chunkAt(blockMaxZ) + 1;
			for (int chunkZ = firstChunkZ; chunkZ <= lastChunkZ; chunkZ++) {
				int z = ChunkOverlays.chunkOrigin(chunkZ);
				graphics.fill(blockMinX, z, blockMaxX, z + lineBlocks, color);
			}
			for (int chunkX = ChunkOverlays.chunkAt(blockMinX);
					chunkX <= ChunkOverlays.chunkAt(blockMaxX) + 1; chunkX++) {
				int x = ChunkOverlays.chunkOrigin(chunkX);
				int cursor = blockMinZ;
				for (int chunkZ = firstChunkZ; chunkZ <= lastChunkZ; chunkZ++) {
					int z = ChunkOverlays.chunkOrigin(chunkZ);
					if (z > cursor) {
						graphics.fill(x, cursor, x + lineBlocks, z, color);
					}
					cursor = z + lineBlocks;
				}
				if (cursor < blockMaxZ) {
					graphics.fill(x, cursor, x + lineBlocks, blockMaxZ, color);
				}
			}
		}
	}

	private void drawWaypoints(GuiGraphicsExtractor graphics, ScreenRect rect,
			double playerX, double playerZ, float rotation, int guiScale, double blocksPerDevice) {
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft.level;
		if (level == null || !settings.showMapWaypoints()) {
			return;
		}
		String dimension = level.dimension().identifier().toString();
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double scale = layerTransition.current() / (guiScale * blocksPerDevice);
		double centerX = rect.x() + rect.width() / 2.0;
		double centerY = rect.y() + rect.height() / 2.0;
		double minX = Math.min(rect.x() + WAYPOINT_EDGE_MARGIN, centerX);
		double maxX = Math.max(rect.right() - WAYPOINT_EDGE_MARGIN, centerX);
		double minY = Math.min(rect.y() + WAYPOINT_EDGE_MARGIN, centerY);
		double maxY = Math.max(rect.bottom() - WAYPOINT_EDGE_MARGIN, centerY);
		graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).view()) {
			if (!waypoint.visible() || !waypoint.pos().dimension().equals(dimension)) {
				continue;
			}
			double dx = waypoint.pos().x() - playerX;
			double dz = waypoint.pos().z() - playerZ;
			double x = centerX + (dx * cos - dz * sin) * scale;
			double y = centerY + (dx * sin + dz * cos) * scale;
			if (x < rect.x() || x > rect.right() || y < rect.y() || y > rect.bottom()) {
				x = Math.clamp(x, minX, maxX);
				y = Math.clamp(y, minY, maxY);
			}
			WaypointRenderer.drawOnMinimap(graphics, minecraft.font, x, y, waypoint, settings);
		}
		graphics.disableScissor();
	}

	private static final double WAYPOINT_EDGE_MARGIN = 3.0;

	private void drawTrackedPlayers(GuiGraphicsExtractor graphics, ScreenRect rect,
			double playerX, double playerZ, float rotation, int guiScale, double blocksPerDevice) {
		if (TrackedPlayers.isEmpty()) {
			return;
		}
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return;
		}
		String dimension = level.dimension().identifier().toString();
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double scale = layerTransition.current() / (guiScale * blocksPerDevice);
		double centerX = rect.x() + rect.width() / 2.0;
		double centerY = rect.y() + rect.height() / 2.0;
		float opacity = (float) settings.mapWaypointOpacity();
		graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
		for (TrackedPlayersS2C.Player entry : TrackedPlayers.view()) {
			if (!entry.dimension().equals(dimension)) {
				continue;
			}
			double dx = entry.x() - playerX;
			double dz = entry.z() - playerZ;
			double x = centerX + (dx * cos - dz * sin) * scale;
			double y = centerY + (dx * sin + dz * cos) * scale;
			if (x < rect.x() || x > rect.right() || y < rect.y() || y > rect.bottom()) {
				continue;
			}
			TrackedPlayers.draw(graphics, Minecraft.getInstance().font, x, y, entry, opacity);
		}
		graphics.disableScissor();
	}

}
