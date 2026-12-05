package sinanmap.client.map.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Function;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.map.LayerMode;
import sinanmap.client.config.MinimapSettingsIO;
import sinanmap.client.gui.ColorPicker;
import sinanmap.client.gui.SinanButton;
import sinanmap.client.gui.SinanCycleButton;
import sinanmap.client.gui.SinanSlider;
import sinanmap.client.gui.SinanStyle;
import sinanmap.client.gui.SinanTextField;
import sinanmap.client.map.MinimapHud;
import sinanmap.client.map.WorldMapScreen;

public final class MapSettingsScreen extends Screen {

	private static final int ROW_HEIGHT = 18;
	private static final int ROW_PITCH = 22;
	private static final int COLUMN_GAP = 10;

	private static final int WIDGET_GAP = 2;

	private static final int COLOR_LABEL_GAP = 6;

	private static final int PAGE_HOME = 0;
	private static final int PAGE_MINIMAP = 1;
	private static final int PAGE_INFO = 2;
	private static final int PAGE_RADAR = 3;
	private static final int PAGE_WAYPOINT = 4;
	private static final int PAGE_WORLD = 5;
	private static final int PAGE_PERFORMANCE = 6;
	private static final int PAGE_OVERLAY = 7;

	private static final int PAGE_INFO_ORDER = 8;

	private static final int PAGE_COUNT = 7;

	private static final int PANEL_MAX = 310;

	private static final int HEADER_HEIGHT = 12;

	private static final float TITLE_SCALE = 0.8F;

	private static final int HEADER_GAP = 6;

	private static final int TITLE_Y = 40;

	private static final double SCROLL_TIME_CONSTANT = 0.055;

	private static final int VISIBLE_ROWS = 5;

	private static final int BOTTOM_BUTTON_HEIGHT = 18;

	private static final long PAGE_FADE_NANOS = 140_000_000L;

	private static final int TOOLTIP_MAX_WIDTH = 170;
	private static final int TOOLTIP_BACKGROUND = 0xB0101014;

	private static final int LABEL_BACKGROUND = 0xD0101014;

	private static final int COLOR_CONFIRM = 0xFFB7F3C8;
	private static final int COLOR_CANCEL = 0xFFFC887E;

	private static final int ORDER_LIST_WIDTH = 240;

	private static final List<Integer> KM_STEPS = MinimapSettings.KM_THRESHOLD_STEPS;

	private static final List<Double> ZOOM_STEPS =
			List.of(-1.0, 0.125, 0.25, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0);

	private final Screen parent;
	private final MinimapSettings settings;
	private final MinimapHud minimap;

	private record Entry(List<AbstractWidget> widgets, List<Integer> baseXs, String tipKey, int baseY) {
	}

	private static final class Row {

		final List<AbstractWidget> widgets = new ArrayList<>();
		final List<Integer> widths = new ArrayList<>();
		String tipKey;
		int height;

		Row(int height) {
			this.height = height;
		}
	}

	private final List<Entry> entries = new ArrayList<>();
	private final List<Row> pending = new ArrayList<>();

	private final List<AbstractWidget> fixedWidgets = new ArrayList<>();

	private int page;

	private int panelX;
	private int panelWidth;
	private int leftX;
	private int rightX;
	private int columnWidth;
	private int listTop;
	private int listBottom;
	private int contentHeight;

	private double scroll;
	private int scrollTarget;
	private long lastScrollNanos;

	private long pageFadeStartNanos;

	private final int[] cursor = new int[2];

	private static final List<Integer> PREFETCH_THREAD_STEPS = List.of(
			MinimapSettings.AUTO, 1, 2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64);

	private static final List<Integer> CAVE_THREAD_STEPS =
			List.of(MinimapSettings.AUTO, 1, 2, 3, 4, 5, 6, 7, 8);

	private static final List<Integer> APPLIED_STEPS =
			List.of(MinimapSettings.AUTO, 32, 64, 128, 256, 512);
	private static final List<Integer> BUDGET_STEPS =
			List.of(MinimapSettings.AUTO, 1, 2, 3, 4, 6, 8, 16);
	private static final List<Integer> CHUNKS_STEPS =
			List.of(MinimapSettings.AUTO, 8, 16, 32, 64, 128, 256);
	private static final List<Integer> FILLING_PAGES_STEPS =
			List.of(MinimapSettings.AUTO, 2, 4, 8, 16, 32);
	private static final List<Integer> PAGES_PER_FRAME_STEPS =
			List.of(MinimapSettings.AUTO, 1, 2, 4, 6, 8);

	private static final List<Double> HUD_SCALE_STEPS =
			List.of(-1.0, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0);

	private SinanSlider radarRadiusSlider;
	private SinanCycleButton<Boolean> radarHostileToggle;
	private SinanCycleButton<MinimapSettings.RadarIconMode> radarIconModeToggle;

	private ColorSwatch gridColorSwatch;

	private final ColorPicker gridColorPicker = new ColorPicker();

	private SinanTextField gridColorBox;

	private ColorSwatch compassColorSwatch;
	private final ColorPicker compassColorPicker = new ColorPicker();
	private SinanTextField compassColorBox;

	private ColorSwatch compassBackgroundColorSwatch;
	private final ColorPicker compassBackgroundColorPicker = new ColorPicker();
	private SinanTextField compassBackgroundColorBox;

	private SinanSlider compassScaleSlider;

	private boolean confirmingReset;

	private final List<SinanButton> confirmButtons = new ArrayList<>();

	private long resetConfirmNanos;

	private SinanTextField searchBox;
	private String searchQuery = "";

	private static final int SEARCH_WIDTH = 120;
	private static final int SEARCH_HEIGHT = HEADER_HEIGHT;

	private record SearchEntry(int page, String labelKey) {
	}

	private static final List<SearchEntry> SEARCH_INDEX = List.of(
			new SearchEntry(PAGE_MINIMAP, "screen.sinanmap.minimap_settings.enabled"),
			new SearchEntry(PAGE_MINIMAP, "screen.sinanmap.minimap_settings.zoom"),
			new SearchEntry(PAGE_MINIMAP, "screen.sinanmap.minimap_settings.lock_north"),
			new SearchEntry(PAGE_MINIMAP, "screen.sinanmap.minimap_settings.layer"),
			new SearchEntry(PAGE_MINIMAP, "screen.sinanmap.map_settings.edit_hud"),
			new SearchEntry(PAGE_INFO, "screen.sinanmap.map_settings.info.align"),
			new SearchEntry(PAGE_INFO, "screen.sinanmap.map_settings.info.clock24"),
			new SearchEntry(PAGE_INFO, "screen.sinanmap.map_settings.info.order"),
			new SearchEntry(PAGE_INFO_ORDER, "screen.sinanmap.map_settings.info.coords"),
			new SearchEntry(PAGE_INFO_ORDER, "screen.sinanmap.map_settings.info.time"),
			new SearchEntry(PAGE_INFO_ORDER, "screen.sinanmap.map_settings.info.biome"),
			new SearchEntry(PAGE_INFO_ORDER, "screen.sinanmap.map_settings.info.dimension"),
			new SearchEntry(PAGE_RADAR, "screen.sinanmap.minimap_settings.entity_radar"),
			new SearchEntry(PAGE_RADAR, "screen.sinanmap.minimap_settings.radar_radius"),
			new SearchEntry(PAGE_RADAR, "screen.sinanmap.minimap_settings.radar_hostile_only"),
			new SearchEntry(PAGE_RADAR, "screen.sinanmap.minimap_settings.radar_height_indicator"),
			new SearchEntry(PAGE_RADAR, "screen.sinanmap.minimap_settings.share_position"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.show_map"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.show_hud"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.show_death"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.keep_old_death"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.waystone"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.scale"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.distance"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.km_threshold"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.near_hide_distance"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.near_show_name"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.hud_opacity"),
			new SearchEntry(PAGE_WAYPOINT, "screen.sinanmap.map_settings.waypoint.map_opacity"),
			new SearchEntry(PAGE_WORLD, "screen.sinanmap.map_settings.detail_tier"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.chunk_grid"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.grid_color"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.slime_chunks"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.cardinal"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.compass_color"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.compass_background_color"),
			new SearchEntry(PAGE_OVERLAY, "screen.sinanmap.map_settings.overlay.compass_size"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.prefetch_threads"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.cave_threads"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.applied_per_frame"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.apply_budget"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.chunks_per_visit"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.filling_pages"),
			new SearchEntry(PAGE_PERFORMANCE, "screen.sinanmap.map_settings.perf.pages_per_frame"));

	public MapSettingsScreen(@Nullable Screen parent, MinimapHud minimap, MinimapSettings settings) {
		super(Component.translatable("screen.sinanmap.map_settings"));
		this.parent = parent;
		this.minimap = minimap;
		this.settings = settings;
	}

	@Override
	protected void init() {
		layout();
		ensureSearchBox();
		rebuild();
		if (parent instanceof WorldMapScreen map) {
			map.updateSize(width, height);
		}
	}

	private void ensureSearchBox() {
		if (searchBox == null) {
			searchBox = new SinanTextField(font);
			searchBox.setMaxLength(32);
			searchBox.setFrame(false);
			searchBox.setHint(Component.translatable("screen.sinanmap.map_settings.search"));
			searchBox.setResponder(text -> {
				searchQuery = text;
				rebuild();
			});
		}
		int sx = panelX + panelWidth - SEARCH_WIDTH;
		int sy = TITLE_Y;
		searchBox.setBounds(sx, sy, SEARCH_WIDTH, SEARCH_HEIGHT);
	}

	private void layout() {
		columnWidth = (Math.max(160, Math.min(PANEL_MAX, width - 40)) - COLUMN_GAP) / 2;
		panelWidth = columnWidth * 2 + COLUMN_GAP;
		panelX = (width - panelWidth) / 2;
		leftX = panelX;
		rightX = panelX + columnWidth + COLUMN_GAP;
		listTop = TITLE_Y + HEADER_HEIGHT + HEADER_GAP;
		listBottom = listTop + VISIBLE_ROWS * ROW_PITCH;
	}

	private int bottomBarY() {
		return listTop + VISIBLE_ROWS * ROW_PITCH;
	}

	private void rebuild() {
		clearWidgets();
		entries.clear();
		pending.clear();
		fixedWidgets.clear();
		confirmButtons.clear();
		scroll = 0;
		scrollTarget = 0;
		lastScrollNanos = 0L;
		radarRadiusSlider = null;
		radarHostileToggle = null;
		radarIconModeToggle = null;
		gridColorPicker.close();
		compassColorPicker.close();
		compassBackgroundColorPicker.close();
		gridColorSwatch = null;
		gridColorBox = null;
		compassColorSwatch = null;
		compassColorBox = null;
		compassBackgroundColorSwatch = null;
		compassBackgroundColorBox = null;
		compassScaleSlider = null;

		if (confirmingReset) {
			buildResetConfirm();
			contentHeight = listTop;
			return;
		}

		if (!searchQuery.isBlank()) {
			buildSearchResults();
			placeRows();
			applyTransforms();
			addBottomBar();
			contentHeight = Math.max(cursor[0], cursor[1]);
			return;
		}

		switch (page) {
			case PAGE_HOME -> buildHome();
			case PAGE_MINIMAP -> buildMinimapPage();
			case PAGE_INFO -> buildInfoPage();
			case PAGE_INFO_ORDER -> buildInfoOrderPage();
			case PAGE_RADAR -> buildRadarPage();
			case PAGE_WAYPOINT -> buildWaypointPage();
			case PAGE_PERFORMANCE -> buildPerformancePage();
			case PAGE_OVERLAY -> buildOverlayPage();
			default -> buildWorldPage();
		}
		placeRows();
		applyTransforms();
		refreshControlStates();
		addBottomBar();
		contentHeight = Math.max(cursor[0], cursor[1]);
	}

	private void buildSearchResults() {
		String query = searchQuery.strip().toLowerCase(Locale.ROOT);
		for (SearchEntry entry : SEARCH_INDEX) {
			String label = Component.translatable(entry.labelKey()).getString();
			if (!label.toLowerCase(Locale.ROOT).contains(query)) {
				continue;
			}
			Component pageName = pageName(entry.page());
			Component text = Component.translatable("screen.sinanmap.map_settings.search.result",
					pageName, Component.translatable(entry.labelKey()));
			add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT, text, () -> {
						searchQuery = "";
						if (searchBox != null) {
							searchBox.setValue("");
						}
						showPage(entry.page());
					}), null);
		}
	}

	private void addBottomBar() {
		int y = bottomBarY();
		if (page == PAGE_HOME || !searchQuery.isBlank()) {
			fixedWidgets.add(addRenderableWidget(new SinanButton((width - columnWidth) / 2, y,
					columnWidth, BOTTOM_BUTTON_HEIGHT,
					Component.translatable("screen.sinanmap.minimap_settings.done").withColor(COLOR_CONFIRM),
					this::finishAndClose)));
			return;
		}
		fixedWidgets.add(addRenderableWidget(new SinanButton(leftX, y,
				columnWidth, BOTTOM_BUTTON_HEIGHT,
				Component.translatable("screen.sinanmap.map_settings.back").withColor(COLOR_CONFIRM),
				() -> showPage(parentPage(page)))));
		fixedWidgets.add(addRenderableWidget(new SinanButton(rightX, y,
				columnWidth, BOTTOM_BUTTON_HEIGHT,
				Component.translatable("screen.sinanmap.minimap_settings.done").withColor(COLOR_CONFIRM),
				this::finishAndClose)));
	}

	private void buildResetConfirm() {
		int y = height / 2 + 20;
		confirmButtons.add(addConfirmButton(new SinanButton(leftX, y,
				columnWidth, BOTTOM_BUTTON_HEIGHT,
				Component.translatable("screen.sinanmap.map_settings.back").withColor(COLOR_CONFIRM),
				() -> {
					confirmingReset = false;
					rebuild();
				})));
		confirmButtons.add(addConfirmButton(new SinanButton(rightX, y,
				columnWidth, BOTTOM_BUTTON_HEIGHT,
				Component.translatable("screen.sinanmap.map_settings.reset.confirm").withColor(COLOR_CANCEL),
				() -> {
					settings.resetToDefaults();
					confirmingReset = false;
					page = PAGE_HOME;
					rebuild();
				})));
	}

	private SinanButton addConfirmButton(SinanButton button) {
		fixedWidgets.add(addRenderableWidget(button));
		return button;
	}

	private static final long RESET_CONFIRM_NANOS = 160_000_000L;

	private float resetConfirmFade() {
		if (resetConfirmNanos == 0L) {
			return 1.0F;
		}
		long elapsed = System.nanoTime() - resetConfirmNanos;
		if (elapsed >= RESET_CONFIRM_NANOS) {
			return 1.0F;
		}
		float t = elapsed / (float) RESET_CONFIRM_NANOS;
		return t * t * (3.0F - 2.0F * t);
	}

	private void showPage(int target) {
		pageFadeStartNanos = target == page ? 0L : System.nanoTime();
		page = target;
		rebuild();
	}

	private float pageFade() {
		if (pageFadeStartNanos == 0L) {
			return 1.0F;
		}
		long elapsed = System.nanoTime() - pageFadeStartNanos;
		if (elapsed >= PAGE_FADE_NANOS) {
			pageFadeStartNanos = 0L;
			resetWidgetFades();
			return 1.0F;
		}
		float t = elapsed / (float) PAGE_FADE_NANOS;
		return t * t * (3.0F - 2.0F * t);
	}

	private void resetWidgetFades() {
		for (Entry entry : entries) {
			for (AbstractWidget widget : entry.widgets()) {
				setWidgetFade(widget, 1.0F);
			}
		}
		for (AbstractWidget widget : fixedWidgets) {
			setWidgetFade(widget, 1.0F);
		}
		if (searchBox != null) {
			searchBox.setFade(1.0F);
		}
		refreshControlStates();
	}

	private static void setWidgetFade(AbstractWidget widget, float fade) {
		if (widget instanceof SinanButton button) {
			button.setFade(fade);
		} else if (widget instanceof SinanSlider slider) {
			slider.setFade(fade);
		}
	}

	private void buildHome() {
		for (int index = 1; index <= PAGE_COUNT; index++) {
			if (index == PAGE_OVERLAY) {
				continue;
			}
			int target = index;
			add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT, pageName(index), () -> showPage(target)), null);
		}
		add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.map_settings.reset"),
						() -> {
							confirmingReset = true;
							resetConfirmNanos = System.nanoTime();
							rebuild();
						}),
				null);
	}

	private static Component pageName(int page) {
		return Component.translatable("screen.sinanmap.map_settings.page." + switch (page) {
			case PAGE_MINIMAP -> "minimap";
			case PAGE_INFO -> "info";
			case PAGE_INFO_ORDER -> "info_order";
			case PAGE_RADAR -> "radar";
			case PAGE_WAYPOINT -> "waypoint";
			case PAGE_PERFORMANCE -> "performance";
			case PAGE_OVERLAY -> "overlay";
			default -> "world_map";
		});
	}

	private static int parentPage(int page) {
		if (page == PAGE_INFO_ORDER) {
			return PAGE_INFO;
		}
		return page == PAGE_OVERLAY ? PAGE_MINIMAP : PAGE_HOME;
	}

	private void buildMinimapPage() {
		add(toggle("screen.sinanmap.minimap_settings.enabled",
						settings::enabled, settings::setEnabled), null);
		add(stepSlider(ZOOM_STEPS, zoomValue(),
						Component.translatable("screen.sinanmap.minimap_settings.zoom"),
						MapSettingsScreen::zoomName, this::applyZoom),
				"screen.sinanmap.map_settings.tip.auto_zoom");
		add(toggle("screen.sinanmap.minimap_settings.lock_north",
						() -> !settings.rotateWithPlayer(),
						locked -> settings.setRotateWithPlayer(!locked)),
				"screen.sinanmap.map_settings.tip.lock_north");
		add(new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.minimap_settings.layer"),
						List.of(LayerMode.values()), settings.layerMode(),
						MapSettingsScreen::layerName, settings::setLayerMode),
				"screen.sinanmap.map_settings.tip.layer");
		add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.map_settings.edit_hud"),
						() -> Minecraft.getInstance().setScreen(new HudEditScreen(this, minimap, settings))),
				null);
		add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT,
						pageName(PAGE_OVERLAY),
						() -> showPage(PAGE_OVERLAY)),
				"screen.sinanmap.map_settings.tip.overlay_entry");
	}

	private double zoomValue() {
		return settings.autoZoom() ? -1.0 : settings.blocksPerPixel();
	}

	private void applyZoom(double value) {
		if (value < 0) {
			settings.setAutoZoom(true);
			return;
		}
		settings.setAutoZoom(false);
		settings.setBlocksPerPixel(value);
	}

	private static String zoomName(double value) {
		return value < 0
				? Component.translatable("screen.sinanmap.world_map.layer_auto").getString()
				: twoDecimals(value);
	}

	private void buildInfoPage() {
		add(new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.map_settings.info.align"),
						List.of(MinimapSettings.TextAlign.values()), settings.infoAlign(),
						MapSettingsScreen::alignName, settings::setInfoAlign),
				"screen.sinanmap.map_settings.tip.info_align");
		add(toggle("screen.sinanmap.map_settings.info.clock24",
				settings::clock24, settings::setClock24), "screen.sinanmap.map_settings.tip.clock");
		add(new SinanButton(0, 0, columnWidth, ROW_HEIGHT,
					Component.translatable("screen.sinanmap.map_settings.info.order"),
					() -> showPage(PAGE_INFO_ORDER)),
			"screen.sinanmap.map_settings.tip.info_order");
}

	private void buildInfoOrderPage() {
		List<MinimapSettings.InfoLine> order = new ArrayList<>(settings.infoLines());
		for (MinimapSettings.InfoLine line : MinimapSettings.InfoLine.values()) {
			if (!order.contains(line)) {
				order.add(line);
			}
		}
		int enabledCount = settings.infoLines().size();
		for (MinimapSettings.InfoLine line : order) {
			int position = settings.infoLines().indexOf(line);
			SinanButton up = new SinanButton(0, 0, 18, ROW_HEIGHT, Component.literal("↑"), () -> {
						settings.moveInfoLine(line, -1);
						rebuild();
					});
			SinanButton down = new SinanButton(0, 0, 18, ROW_HEIGHT, Component.literal("↓"), () -> {
						settings.moveInfoLine(line, 1);
						rebuild();
					});
			up.active = position > 0;
			down.active = position >= 0 && position < enabledCount - 1;
			addRow(new int[] {0, 18, 18}, null,
					new SinanCycleButton<>(0, 0, 0, ROW_HEIGHT, Component.translatable(infoKey(line)),
							List.of(Boolean.TRUE, Boolean.FALSE), settings.hasInfoLine(line),
							MapSettingsScreen::onOffName,
							value -> {
								settings.setInfoLineEnabled(line, value);
								rebuild();
							}),
					up, down);
		}
	}

	private static String infoKey(MinimapSettings.InfoLine line) {
		return "screen.sinanmap.map_settings.info." + line.name().toLowerCase(Locale.ROOT);
	}

	private static String alignName(MinimapSettings.TextAlign align) {
		return Component.translatable("screen.sinanmap.map_settings.info.align."
				+ align.name().toLowerCase(Locale.ROOT)).getString();
	}

	private void buildRadarPage() {
		add(new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.minimap_settings.entity_radar"),
						List.of(Boolean.TRUE, Boolean.FALSE), settings.entityRadarEnabled(),
						MapSettingsScreen::onOffName,
						value -> {
							settings.setEntityRadarEnabled(value);
							refreshControlStates();
						}),
				"screen.sinanmap.map_settings.tip.radar");
		radarRadiusSlider = slider(MinimapSettings.MIN_RADAR_RADIUS, MinimapSettings.MAX_RADAR_RADIUS,
				settings.entityRadarRadius(), MapSettingsScreen::plainInt,
				value -> settings.setEntityRadarRadius(value),
				"screen.sinanmap.minimap_settings.radar_radius");
		add(radarRadiusSlider, null);
		radarHostileToggle = new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.minimap_settings.radar_hostile_only"),
				List.of(Boolean.TRUE, Boolean.FALSE), settings.entityRadarHostileOnly(),
				MapSettingsScreen::onOffName, settings::setEntityRadarHostileOnly);
		add(radarHostileToggle, "screen.sinanmap.map_settings.tip.hostile_only");
		radarIconModeToggle = new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.minimap_settings.radar_icon_mode"),
				List.of(MinimapSettings.RadarIconMode.ALL, MinimapSettings.RadarIconMode.DIAMOND,
						MinimapSettings.RadarIconMode.PLAYERS),
				settings.radarIconMode(),
				MapSettingsScreen::radarIconModeName,
				value -> {
					settings.setRadarIconMode(value);
					refreshControlStates();
				});
		add(radarIconModeToggle, "screen.sinanmap.map_settings.tip.radar_icon_mode");
		add(toggle("screen.sinanmap.minimap_settings.radar_height_indicator",
				settings::entityRadarHeightIndicator, settings::setEntityRadarHeightIndicator),
				"screen.sinanmap.map_settings.tip.height_indicator");
		add(toggle("screen.sinanmap.minimap_settings.share_position",
				settings::sharePlayerPosition, settings::setSharePlayerPosition),
				"screen.sinanmap.map_settings.tip.share_position");
	}

	private void buildWaypointPage() {
		add(toggle("screen.sinanmap.map_settings.waypoint.show_map",
				settings::showMapWaypoints, settings::setShowMapWaypoints),
				"screen.sinanmap.map_settings.tip.waypoint_map");
		add(toggle("screen.sinanmap.map_settings.waypoint.show_hud",
				settings::showHudWaypoints, settings::setShowHudWaypoints), null);
		add(toggle("screen.sinanmap.map_settings.waypoint.show_death",
				settings::showDeathPoints, settings::setShowDeathPoints), null);
		add(toggle("screen.sinanmap.map_settings.waypoint.keep_old_death",
				settings::keepOldDeathPoints, settings::setKeepOldDeathPoints),
				"screen.sinanmap.map_settings.tip.keep_death");
		add(toggle("screen.sinanmap.map_settings.waypoint.waystone",
				settings::waystoneIntegration, settings::setWaystoneIntegration),
				"screen.sinanmap.map_settings.tip.waystone");

		add(new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.map_settings.waypoint.scale"),
						HUD_SCALE_STEPS, hudScaleValue(),
						MapSettingsScreen::hudScaleName, this::applyHudScale),
				"screen.sinanmap.map_settings.tip.hud_scale");
		add(toggle("screen.sinanmap.map_settings.waypoint.distance",
				settings::waypointHudDistance, settings::setWaypointHudDistance),
				"screen.sinanmap.map_settings.tip.hud_distance");
		add(stepSlider(KM_STEPS, settings.kilometerThreshold(),
						Component.translatable("screen.sinanmap.map_settings.waypoint.km_threshold"),
						meters -> meters + " m", settings::setKilometerThreshold),
				"screen.sinanmap.map_settings.tip.km");
		add(stepSlider(MinimapSettings.NEAR_DISTANCE_STEPS, settings.nearHideDistance(),
						Component.translatable("screen.sinanmap.map_settings.waypoint.near_hide_distance"),
						MapSettingsScreen::metersOrOff, settings::setNearHideDistance),
				"screen.sinanmap.map_settings.tip.near_hide_distance");
		add(stepSlider(MinimapSettings.NEAR_DISTANCE_STEPS, settings.nearShowFullName(),
						Component.translatable("screen.sinanmap.map_settings.waypoint.near_show_name"),
						MapSettingsScreen::metersOrOff, settings::setNearShowFullName),
				"screen.sinanmap.map_settings.tip.near_show_name");
		add(slider(MinimapSettings.MIN_OPACITY, MinimapSettings.MAX_OPACITY,
				settings.hudWaypointOpacity(), MapSettingsScreen::twoDecimals,
				settings::setHudWaypointOpacity,
				"screen.sinanmap.map_settings.waypoint.hud_opacity"), null);
		add(slider(MinimapSettings.MIN_OPACITY, MinimapSettings.MAX_OPACITY,
				settings.mapWaypointOpacity(), MapSettingsScreen::twoDecimals,
				settings::setMapWaypointOpacity,
				"screen.sinanmap.map_settings.waypoint.map_opacity"), null);
	}

	private static String metersOrOff(int meters) {
		return meters <= 0
				? Component.translatable("options.off").getString()
				: meters + " m";
	}

	private void buildOverlayPage() {
		add(toggle("screen.sinanmap.map_settings.overlay.chunk_grid",
				settings::chunkGrid, value -> {
					settings.setChunkGrid(value);
					refreshControlStates();
				}),
				"screen.sinanmap.map_settings.tip.chunk_grid");
		Component gridColorLabel = Component.translatable("screen.sinanmap.map_settings.overlay.grid_color");
		int swatchWidth = font.width(gridColorLabel) + COLOR_LABEL_GAP + ROW_HEIGHT;
		gridColorSwatch = new ColorSwatch(gridColorLabel, this::gridColorRgb,
				gridColorPicker::isOpen, this::openGridColorPicker);
		addRow(new int[] {swatchWidth}, "screen.sinanmap.map_settings.tip.grid_color", gridColorSwatch);
		gridColorBox = new SinanTextField(font);
		gridColorBox.setMaxLength(7);
		gridColorBox.setHint(Component.literal("#RRGGBB"));
		gridColorBox.setResponder(this::onGridColorTextChanged);
		gridColorBox.setValue(gridColorHex());
		add(toggle("screen.sinanmap.map_settings.overlay.slime_chunks",
				settings::slimeChunks, settings::setSlimeChunks),
				"screen.sinanmap.map_settings.tip.slime_chunks");
		add(toggle("screen.sinanmap.map_settings.overlay.cardinal",
				settings::compass, value -> {
					settings.setCompass(value);
					refreshControlStates();
				}),
				"screen.sinanmap.map_settings.tip.cardinal");
		Component compassColorLabel = Component.translatable("screen.sinanmap.map_settings.overlay.compass_color");
		int compassSwatchWidth = font.width(compassColorLabel) + COLOR_LABEL_GAP + ROW_HEIGHT;
		compassColorSwatch = new ColorSwatch(compassColorLabel, this::compassColorRgb,
				compassColorPicker::isOpen, this::openCompassColorPicker);
		addRow(new int[] {compassSwatchWidth}, "screen.sinanmap.map_settings.tip.compass_color", compassColorSwatch);
		compassColorBox = new SinanTextField(font);
		compassColorBox.setMaxLength(7);
		compassColorBox.setHint(Component.literal("#RRGGBB"));
		compassColorBox.setResponder(this::onCompassColorTextChanged);
		compassColorBox.setValue(compassColorHex());
		Component compassBgLabel =
				Component.translatable("screen.sinanmap.map_settings.overlay.compass_background_color");
		int compassBgSwatchWidth = font.width(compassBgLabel) + COLOR_LABEL_GAP + ROW_HEIGHT;
		compassBackgroundColorSwatch = new ColorSwatch(compassBgLabel, this::compassBackgroundColorRgb,
				compassBackgroundColorPicker::isOpen, this::openCompassBackgroundColorPicker);
		addRow(new int[] {compassBgSwatchWidth},
				"screen.sinanmap.map_settings.tip.compass_background_color", compassBackgroundColorSwatch);
		compassBackgroundColorBox = new SinanTextField(font);
		compassBackgroundColorBox.setMaxLength(7);
		compassBackgroundColorBox.setHint(Component.literal("#RRGGBB"));
		compassBackgroundColorBox.setResponder(this::onCompassBackgroundColorTextChanged);
		compassBackgroundColorBox.setValue(compassBackgroundColorHex());
		compassScaleSlider = stepSlider(MinimapSettings.COMPASS_SCALE_STEPS, settings.compassScale(),
				Component.translatable("screen.sinanmap.map_settings.overlay.compass_size"),
				MapSettingsScreen::twoDecimals, settings::setCompassScale);
		add(compassScaleSlider, "screen.sinanmap.map_settings.tip.compass_size");
	}

	private int gridColorRgb() {
		return settings.chunkGridColor() & 0xFFFFFF;
	}

	private String gridColorHex() {
		return "#%06X".formatted(gridColorRgb());
	}

	private int compassColorRgb() {
		return settings.compassColor() & 0xFFFFFF;
	}

	private String compassColorHex() {
		return "#%06X".formatted(compassColorRgb());
	}

	private int compassBackgroundColorRgb() {
		return settings.compassBackgroundColor() & 0xFFFFFF;
	}

	private String compassBackgroundColorHex() {
		return "#%06X".formatted(compassBackgroundColorRgb());
	}

	private int compassBackgroundColorAlpha() {
		int alpha = settings.compassBackgroundColor() & 0xFF000000;
		return alpha == 0 ? MinimapSettings.DEFAULT_COMPASS_BACKGROUND_COLOR & 0xFF000000 : alpha;
	}

	private void openGridColorPicker() {
		compassColorPicker.close();
		compassBackgroundColorPicker.close();
		gridColorPicker.setColor(settings.chunkGridColor());
		gridColorPicker.open();
	}

	private void openCompassColorPicker() {
		gridColorPicker.close();
		compassBackgroundColorPicker.close();
		compassColorPicker.setColor(settings.compassColor());
		compassColorPicker.open();
	}

	private void openCompassBackgroundColorPicker() {
		gridColorPicker.close();
		compassColorPicker.close();
		compassBackgroundColorPicker.setColor(settings.compassBackgroundColor());
		compassBackgroundColorPicker.open();
	}

	private void applyGridColorFromPicker() {
		if (gridColorBox == null) {
			return;
		}
		int alpha = settings.chunkGridColor() & 0xFF000000;
		if (alpha == 0) {
			alpha = MinimapSettings.DEFAULT_GRID_COLOR & 0xFF000000;
		}
		settings.setChunkGridColor(alpha | (gridColorPicker.color() & 0xFFFFFF));
		gridColorBox.setValue(gridColorHex());
	}

	private void applyCompassColorFromPicker() {
		if (compassColorBox == null) {
			return;
		}
		settings.setCompassColor(0xFF000000 | (compassColorPicker.color() & 0xFFFFFF));
		compassColorBox.setValue(compassColorHex());
	}

	private void applyCompassBackgroundColorFromPicker() {
		if (compassBackgroundColorBox == null) {
			return;
		}
		settings.setCompassBackgroundColor(
				compassBackgroundColorAlpha() | (compassBackgroundColorPicker.color() & 0xFFFFFF));
		compassBackgroundColorBox.setValue(compassBackgroundColorHex());
	}

	private void onGridColorTextChanged(String text) {
		if (!settings.chunkGrid()) {
			return;
		}
		int parsed = parseHexColor(text);
		if (parsed < 0) {
			return;
		}
		int alpha = settings.chunkGridColor() & 0xFF000000;
		if (alpha == 0) {
			alpha = MinimapSettings.DEFAULT_GRID_COLOR & 0xFF000000;
		}
		settings.setChunkGridColor(alpha | parsed);
		gridColorPicker.setColor(settings.chunkGridColor());
	}

	private void onCompassColorTextChanged(String text) {
		if (!settings.compass()) {
			return;
		}
		int parsed = parseHexColor(text);
		if (parsed < 0) {
			return;
		}
		settings.setCompassColor(0xFF000000 | parsed);
		compassColorPicker.setColor(settings.compassColor());
	}

	private void onCompassBackgroundColorTextChanged(String text) {
		if (!settings.compass()) {
			return;
		}
		int parsed = parseHexColor(text);
		if (parsed < 0) {
			return;
		}
		settings.setCompassBackgroundColor(compassBackgroundColorAlpha() | parsed);
		compassBackgroundColorPicker.setColor(settings.compassBackgroundColor());
	}

	private static int parseHexColor(String text) {
		String digits = text.strip();
		if (digits.startsWith("#")) {
			digits = digits.substring(1);
		}
		if (digits.length() != 6) {
			return -1;
		}
		try {
			return Integer.parseInt(digits, 16);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private void layoutColorPopup(ColorSwatch swatch, SinanTextField box, ColorPicker picker) {
		if (swatch == null || box == null) {
			return;
		}
		if (!swatch.visible) {
			picker.close();
			return;
		}
		int boxX = swatch.getX() + swatch.getWidth() + WIDGET_GAP;
		int boxWidth = Math.max(16, columnWidth - swatch.getWidth() - WIDGET_GAP);
		box.setBounds(boxX, swatch.getY(), boxWidth, ROW_HEIGHT);

		int panelWidth = picker.width();
		int panelHeight = picker.height();
		int rowTop = swatch.getY();
		int below = rowTop + ROW_HEIGHT + 4;
		int panelTopWanted = below + panelHeight <= height - 4 ? below : rowTop - 4 - panelHeight;
		int panelTop = (int) Math.clamp(panelTopWanted, 4, Math.max(4, height - panelHeight - 4));
		int panelLeft = (int) Math.clamp(swatch.getX(), 4, Math.max(4, width - panelWidth - 4));
		picker.setPosition(panelLeft, panelTop);
	}

	private void renderColorPopup(GuiGraphicsExtractor graphics, ColorSwatch swatch,
			SinanTextField box, ColorPicker picker) {
		if (swatch == null || box == null || !swatch.visible) {
			return;
		}
		box.render(graphics);
		picker.render(graphics);
	}

	private final class ColorSwatch extends SinanButton {

		private final Component label;
		private final java.util.function.IntSupplier rgb;
		private final java.util.function.BooleanSupplier pickerOpen;

		ColorSwatch(Component label, java.util.function.IntSupplier rgb,
				java.util.function.BooleanSupplier pickerOpen, Runnable action) {
			super(0, 0, 0, ROW_HEIGHT, Component.empty(), action);
			this.label = label;
			this.rgb = rgb;
			this.pickerOpen = pickerOpen;
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			int textY = y + (h - font.lineHeight + 1) / 2;
			int textWidth = font.width(label);
			graphics.fill(x - 2, textY - 1, x + textWidth + 2, textY + font.lineHeight + 1,
					LABEL_BACKGROUND);
			graphics.text(font, label, x, textY,
					isActive() ? 0xFFFFFFFF : SinanStyle.TEXT_INACTIVE, false);
			int squareX = x + w - ROW_HEIGHT;
			boolean hover = isActive() && isHoveredOrFocused();
			SinanStyle.outline(graphics, squareX, y, ROW_HEIGHT, h,
					hover || pickerOpen.getAsBoolean() ? SinanStyle.BORDER_HOVER : SinanStyle.BORDER_IDLE);
			graphics.fill(squareX + 1, y + 1, squareX + ROW_HEIGHT - 1, y + h - 1,
					isActive() ? 0xFF000000 | rgb.getAsInt() : SinanStyle.BACKGROUND);
		}

		@Override
		public boolean isMouseOver(double mouseX, double mouseY) {
			int squareX = getX() + getWidth() - ROW_HEIGHT;
			return mouseX >= squareX && mouseX < squareX + ROW_HEIGHT
					&& mouseY >= getY() && mouseY < getY() + getHeight();
		}
	}

	private void buildWorldPage() {
		add(new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT,
						Component.translatable("screen.sinanmap.map_settings.detail_tier"),
						List.of(MinimapSettings.MAX_DETAIL_TIER, 1, 4), settings.mapDetailTier(),
						MapSettingsScreen::detailName, settings::setMapDetailTier),
				"screen.sinanmap.map_settings.tip.detail_tier");
	}

	private void buildPerformancePage() {
		add(stepSlider(PREFETCH_THREAD_STEPS, settings.prefetchThreads(),
						Component.translatable("screen.sinanmap.map_settings.perf.prefetch_threads"),
						value -> numberOrAuto(value, MinimapSettings.autoPrefetchThreads()).getString(),
						settings::setPrefetchThreads),
				"screen.sinanmap.map_settings.tip.prefetch_threads");
		add(stepSlider(CAVE_THREAD_STEPS, settings.caveScanThreads(),
						Component.translatable("screen.sinanmap.map_settings.perf.cave_threads"),
						value -> numberOrAuto(value, MinimapSettings.DEFAULT_CAVE_SCAN_THREADS).getString(),
						settings::setCaveScanThreads),
				"screen.sinanmap.map_settings.tip.cave_threads");
		add(stepSlider(APPLIED_STEPS, settings.appliedPerFrame(),
						Component.translatable("screen.sinanmap.map_settings.perf.applied_per_frame"),
						value -> numberOrAuto(value, MinimapSettings.DEFAULT_APPLIED_PER_FRAME).getString(),
						settings::setAppliedPerFrame),
				"screen.sinanmap.map_settings.tip.applied_per_frame");
		add(stepSlider(BUDGET_STEPS, settings.applyBudgetMillis(),
						Component.translatable("screen.sinanmap.map_settings.perf.apply_budget"),
						value -> unitOrAuto(value, MinimapSettings.DEFAULT_APPLY_BUDGET_MILLIS, " ms").getString(),
						settings::setApplyBudgetMillis),
				"screen.sinanmap.map_settings.tip.apply_budget");
		add(stepSlider(CHUNKS_STEPS, settings.chunksPerVisit(),
						Component.translatable("screen.sinanmap.map_settings.perf.chunks_per_visit"),
						value -> numberOrAuto(value, MinimapSettings.DEFAULT_CHUNKS_PER_VISIT).getString(),
						settings::setChunksPerVisit),
				"screen.sinanmap.map_settings.tip.chunks_per_visit");
		add(stepSlider(FILLING_PAGES_STEPS, settings.fillingPages(),
						Component.translatable("screen.sinanmap.map_settings.perf.filling_pages"),
						value -> numberOrAuto(value, MinimapSettings.DEFAULT_FILLING_PAGES).getString(),
						settings::setFillingPages),
				"screen.sinanmap.map_settings.tip.filling_pages");
		add(stepSlider(PAGES_PER_FRAME_STEPS, settings.fillingPagesPerFrame(),
						Component.translatable("screen.sinanmap.map_settings.perf.pages_per_frame"),
						value -> numberOrAuto(value, MinimapSettings.DEFAULT_FILLING_PAGES_PER_FRAME).getString(),
						settings::setFillingPagesPerFrame),
				"screen.sinanmap.map_settings.tip.pages_per_frame");
	}

	private <T> SinanSlider stepSlider(List<T> steps, T value, Component label,
			Function<T, String> valueText, Consumer<T> onChange) {
		return new StepSlider<>(0, 0, columnWidth, ROW_HEIGHT, label, steps, value, valueText, onChange);
	}

	private AbstractWidget toggle(String labelKey,
			java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set) {
		return new SinanCycleButton<>(0, 0, columnWidth, ROW_HEIGHT, Component.translatable(labelKey),
				List.of(Boolean.TRUE, Boolean.FALSE), get.getAsBoolean(),
				MapSettingsScreen::onOffName, set::accept);
	}

	private static String onOffName(boolean value) {
		return Component.translatable(value ? "options.on" : "options.off").getString();
	}

	private static String radarIconModeName(MinimapSettings.RadarIconMode mode) {
		return Component.translatable("screen.sinanmap.minimap_settings.radar_icon_mode."
				+ mode.name().toLowerCase()).getString();
	}

	private void add(AbstractWidget widget, @Nullable String tipKey) {
		addRow(new int[] {0}, tipKey, widget);
	}

	private void addRow(int[] widths, @Nullable String tipKey, AbstractWidget... widgets) {
		Row row = new Row(ROW_PITCH);
		row.tipKey = tipKey;
		for (int index = 0; index < widgets.length; index++) {
			row.widgets.add(widgets[index]);
			row.widths.add(index < widths.length ? widths[index] : 0);
		}
		pending.add(row);
	}

	private void placeRows() {
		boolean centeredList = page == PAGE_INFO_ORDER;
		int split = pending.size();
		if (!centeredList) {
			int total = 0;
			for (Row row : pending) {
				total += row.height;
			}
			int half = total / 2;
			int accumulated = 0;
			for (int index = 0; index < pending.size(); index++) {
				accumulated += pending.get(index).height;
				if (accumulated >= half) {
					split = index + 1;
					break;
				}
			}
			if (pending.size() > 1 && split >= pending.size()) {
				split = pending.size() - 1;
			}
		}

		cursor[0] = listTop;
		cursor[1] = listTop;
		for (int index = 0; index < pending.size(); index++) {
			Row row = pending.get(index);
			int column = index < split ? 0 : 1;
			int x = column == 0 ? leftX : rightX;
			int available = columnWidth;
			if (centeredList) {
				column = 0;
				available = Math.min(ORDER_LIST_WIDTH, panelWidth);
				x = (width - available) / 2;
			}
			List<Integer> baseXs = new ArrayList<>();
			if (!row.widgets.isEmpty()) {
				int fixed = 0;
				for (int width : row.widths) {
					if (width > 0) {
						fixed += width;
					}
				}
				int gaps = WIDGET_GAP * (row.widgets.size() - 1);
				int fill = Math.max(16, available - fixed - gaps);
				for (int slot = 0; slot < row.widgets.size(); slot++) {
					int width = row.widths.get(slot) > 0 ? row.widths.get(slot) : fill;
					AbstractWidget widget = row.widgets.get(slot);
					widget.setX(x);
					widget.setWidth(width);
					widget.setY(cursor[column]);
					addRenderableWidget(widget);
					baseXs.add(x);
					x += width + WIDGET_GAP;
				}
			}
			entries.add(new Entry(List.copyOf(row.widgets), List.copyOf(baseXs), row.tipKey, cursor[column]));
			cursor[column] += row.height;
		}
	}

	private void applyTransforms() {
		int offset = (int) Math.round(scroll);
		float fade = pageFade();
		for (Entry entry : entries) {
			int y = entry.baseY() - offset;
			boolean inView = y >= listTop && y + ROW_HEIGHT <= listBottom;
			for (int index = 0; index < entry.widgets().size(); index++) {
				AbstractWidget widget = entry.widgets().get(index);
				widget.setX(entry.baseXs().get(index));
				widget.setY(y);
				widget.visible = inView;
				styleWidget(widget, fade);
			}
		}
		for (AbstractWidget widget : fixedWidgets) {
			if (widget instanceof SinanButton button) {
				button.setTransparentBackground(true);
			}
		}
		if (fade < 1.0F) {
			if (gridColorBox != null) {
				gridColorBox.setFade(fade * (settings.chunkGrid() ? 1.0F : 0.4F));
			}
			if (compassColorBox != null) {
				compassColorBox.setFade(fade * (settings.compass() ? 1.0F : 0.4F));
			}
			if (compassBackgroundColorBox != null) {
				compassBackgroundColorBox.setFade(fade * (settings.compass() ? 1.0F : 0.4F));
			}
		}
	}

	private void styleWidget(AbstractWidget widget, float fade) {
		if (widget instanceof SinanButton button) {
			button.setTransparentBackground(true);
		}
		if (fade < 1.0F && !confirmButtons.contains(widget)) {
			setWidgetFade(widget, fade);
		}
	}

	private void tickScroll() {
		if (Math.abs(scrollTarget - scroll) < 0.5) {
			if (scroll != scrollTarget) {
				scroll = scrollTarget;
			}
			lastScrollNanos = 0L;
			return;
		}
		long now = System.nanoTime();
		double dt = lastScrollNanos == 0L ? 1.0 / 60.0 : (now - lastScrollNanos) / 1.0e9;
		lastScrollNanos = now;
		double factor = 1.0 - Math.exp(-Math.clamp(dt, 0.0, 0.1) / SCROLL_TIME_CONSTANT);
		scroll += (scrollTarget - scroll) * factor;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		Minecraft.getInstance().gui.extractDeferredSubtitles();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (parent instanceof WorldMapScreen map) {
			map.extractRenderState(graphics, -1, -1, partialTick);
		}

		drawHeader(graphics);
		scrollTarget = clampScroll(scrollTarget);
		tickScroll();
		applyTransforms();
		layoutColorPopup(gridColorSwatch, gridColorBox, gridColorPicker);
		layoutColorPopup(compassColorSwatch, compassColorBox, compassColorPicker);
		layoutColorPopup(compassBackgroundColorSwatch, compassBackgroundColorBox, compassBackgroundColorPicker);
		if (confirmingReset) {
			float fade = resetConfirmFade();
			for (SinanButton button : confirmButtons) {
				button.setFade(fade);
			}
			drawResetConfirmBox(graphics, fade);
			super.extractRenderState(graphics, mouseX, mouseY, partialTick);
			return;
		}
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		renderColorPopup(graphics, gridColorSwatch, gridColorBox, gridColorPicker);
		renderColorPopup(graphics, compassColorSwatch, compassColorBox, compassColorPicker);
		renderColorPopup(graphics, compassBackgroundColorSwatch, compassBackgroundColorBox,
				compassBackgroundColorPicker);

		int maxScroll = Math.max(0, contentHeight - (listBottom - listTop));
		if (maxScroll > 0) {
			int trackHeight = listBottom - listTop;
			int barHeight = Math.max(14, Math.round(trackHeight * trackHeight / (float) contentHeight));
			int barY = listTop + Math.round((trackHeight - barHeight) * (float) (scroll / maxScroll));
			int barLeft = panelX + panelWidth + 3;
			graphics.fill(barLeft, listTop, barLeft + 2, listBottom, 0x20FFFFFF);
			graphics.fill(barLeft, barY, barLeft + 2, barY + barHeight, 0x80FFFFFF);
		}
		drawTooltip(graphics, mouseX, mouseY);
		updateCursor(graphics, mouseX, mouseY);
	}

	private void updateCursor(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (handlePickerCursor(graphics, gridColorPicker, mouseX, mouseY)
				|| handlePickerCursor(graphics, compassColorPicker, mouseX, mouseY)
				|| handlePickerCursor(graphics, compassBackgroundColorPicker, mouseX, mouseY)) {
			return;
		}
		CursorType cursor = CursorTypes.ARROW;
		if ((searchBox != null && searchBox.isMouseOver(mouseX, mouseY))
				|| (gridColorBox != null && gridColorBox.isMouseOver(mouseX, mouseY))
				|| (compassColorBox != null && compassColorBox.isMouseOver(mouseX, mouseY))
				|| (compassBackgroundColorBox != null
						&& compassBackgroundColorBox.isMouseOver(mouseX, mouseY))) {
			cursor = CursorTypes.IBEAM;
		} else {
			AbstractWidget widget = activeWidgetAt(mouseX, mouseY);
			if (widget != null) {
				cursor = widget instanceof SinanSlider ? CursorTypes.RESIZE_EW : CursorTypes.POINTING_HAND;
			}
		}
		graphics.requestCursor(cursor);
	}

	private static boolean handlePickerCursor(GuiGraphicsExtractor graphics, ColorPicker picker,
			int mouseX, int mouseY) {
		int dragKind = picker.dragKind();
		if (dragKind != ColorPicker.DRAG_NONE) {
			graphics.requestCursor(dragKind == ColorPicker.DRAG_SV
					? CursorTypes.CROSSHAIR : CursorTypes.RESIZE_EW);
			return true;
		}
		if (picker.contains(mouseX, mouseY)) {
			int hover = picker.hoverKind(mouseX, mouseY);
			graphics.requestCursor(hover == ColorPicker.DRAG_SV ? CursorTypes.CROSSHAIR
					: hover == ColorPicker.DRAG_HUE ? CursorTypes.RESIZE_EW : CursorTypes.ARROW);
			return true;
		}
		return false;
	}

	@Nullable
	private AbstractWidget activeWidgetAt(int mouseX, int mouseY) {
		for (AbstractWidget widget : fixedWidgets) {
			if (widget.active && widget.isMouseOver(mouseX, mouseY)) {
				return widget;
			}
		}
		for (Entry entry : entries) {
			for (AbstractWidget widget : entry.widgets()) {
				if (widget.active && widget.isMouseOver(mouseX, mouseY)) {
					return widget;
				}
			}
		}
		return null;
	}

	private void drawResetConfirmBox(GuiGraphicsExtractor graphics, float fade) {
		int boxWidth = Math.min(260, width - 40);
		int boxHeight = font.lineHeight * 2 + 34;
		int x = (width - boxWidth) / 2;
		int y = height / 2 - boxHeight / 2 - 10;
		graphics.fill(x, y, x + boxWidth, y + boxHeight, SinanStyle.fade(0xE8101014, fade));
		graphics.fill(x, y, x + boxWidth, y + 1, SinanStyle.fade(0x60FFFFFF, fade));
		graphics.fill(x, y + boxHeight - 1, x + boxWidth, y + boxHeight, SinanStyle.fade(0x60FFFFFF, fade));
		graphics.centeredText(font, Component.translatable("screen.sinanmap.map_settings.reset.title"),
				width / 2, y + 9, SinanStyle.fade(0xFFFFFFFF, fade));
		graphics.centeredText(font, Component.translatable("screen.sinanmap.map_settings.reset.message"),
				width / 2, y + 9 + font.lineHeight + 2, SinanStyle.fade(0xFFB4B4B4, fade));
	}

	private void drawHeader(GuiGraphicsExtractor graphics) {
		Component header = page == PAGE_HOME ? title : pageName(page);
		graphics.fill(panelX, TITLE_Y, panelX + panelWidth, TITLE_Y + HEADER_HEIGHT, SinanStyle.BACKGROUND);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(panelX + 5, TITLE_Y + (HEADER_HEIGHT - font.lineHeight * TITLE_SCALE) / 2.0F);
		pose.scale(TITLE_SCALE, TITLE_SCALE);
		graphics.text(font, header, 0, 0, 0xFFFFFFFF, true);
		pose.popMatrix();

		ensureSearchBox();
		searchBox.setFade(1.0F);
		searchBox.render(graphics);
	}

	private int clampScroll(int value) {
		int max = Math.max(0, contentHeight - (listBottom - listTop));
		return (int) Math.clamp(value, 0, max);
	}

	private void drawTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		for (Entry entry : entries) {
			if (entry.tipKey() == null || entry.widgets().isEmpty()) {
				continue;
			}
			AbstractWidget first = entry.widgets().get(0);
			if (!first.isMouseOver(mouseX, mouseY)
					|| first.getY() + first.getHeight() < listTop
					|| first.getY() > listBottom) {
				continue;
			}
			List<String> lines = wrapText(font,
					Component.translatable(entry.tipKey()).getString(), TOOLTIP_MAX_WIDTH);
			int pad = 3;
			int boxWidth = 0;
			for (String line : lines) {
				boxWidth = Math.max(boxWidth, font.width(line));
			}
			boxWidth += pad * 2;
			int boxHeight = lines.size() * font.lineHeight + pad * 2;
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
			graphics.fill(x, y, x + boxWidth, y + boxHeight, TOOLTIP_BACKGROUND);
			for (int index = 0; index < lines.size(); index++) {
				graphics.text(font, lines.get(index), x + pad, y + pad + index * font.lineHeight,
						0xFFE6E6E6, false);
			}
			return;
		}
	}

	private static List<String> wrapText(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		int lastSpace = -1;
		for (int index = 0; index < text.length(); index++) {
			char c = text.charAt(index);
			if (font.width(line.toString() + c) > maxWidth && line.length() > 0) {
				if (lastSpace > 0) {
					String rest = line.substring(lastSpace + 1);
					lines.add(line.substring(0, lastSpace));
					line.setLength(0);
					line.append(rest);
				} else {
					lines.add(line.toString());
					line.setLength(0);
				}
				lastSpace = -1;
			}
			if (c == ' ') {
				lastSpace = line.length();
			}
			line.append(c);
		}
		if (line.length() > 0) {
			lines.add(line.toString());
		}
		return lines.isEmpty() ? List.of("") : lines;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (gridColorPicker.isOpen()) {
			if (gridColorPicker.mouseClicked(event.x(), event.y())) {
				applyGridColorFromPicker();
				return true;
			}
			gridColorPicker.close();
			return true;
		}
		if (compassColorPicker.isOpen()) {
			if (compassColorPicker.mouseClicked(event.x(), event.y())) {
				applyCompassColorFromPicker();
				return true;
			}
			compassColorPicker.close();
			return true;
		}
		if (compassBackgroundColorPicker.isOpen()) {
			if (compassBackgroundColorPicker.mouseClicked(event.x(), event.y())) {
				applyCompassBackgroundColorFromPicker();
				return true;
			}
			compassBackgroundColorPicker.close();
			return true;
		}
		if (searchBox != null && searchBox.isMouseOver(event.x(), event.y())) {
			unfocusColorBoxes();
			searchBox.mouseClicked(event.x(), event.y());
			return true;
		}
		if (gridColorBox != null && settings.chunkGrid() && gridColorBox.isMouseOver(event.x(), event.y())) {
			unfocusColorBoxes();
			if (searchBox != null) {
				searchBox.setFocused(false);
			}
			gridColorBox.mouseClicked(event.x(), event.y());
			return true;
		}
		if (compassColorBox != null && settings.compass() && compassColorBox.isMouseOver(event.x(), event.y())) {
			unfocusColorBoxes();
			if (searchBox != null) {
				searchBox.setFocused(false);
			}
			compassColorBox.mouseClicked(event.x(), event.y());
			return true;
		}
		if (compassBackgroundColorBox != null && settings.compass()
				&& compassBackgroundColorBox.isMouseOver(event.x(), event.y())) {
			unfocusColorBoxes();
			if (searchBox != null) {
				searchBox.setFocused(false);
			}
			compassBackgroundColorBox.mouseClicked(event.x(), event.y());
			return true;
		}
		if (searchBox != null && searchBox.isFocused()) {
			searchBox.setFocused(false);
		}
		unfocusColorBoxes();
		return super.mouseClicked(event, doubleClick);
	}

	private void unfocusColorBoxes() {
		if (gridColorBox != null) {
			gridColorBox.setFocused(false);
		}
		if (compassColorBox != null) {
			compassColorBox.setFocused(false);
		}
		if (compassBackgroundColorBox != null) {
			compassBackgroundColorBox.setFocused(false);
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (gridColorPicker.dragKind() != ColorPicker.DRAG_NONE) {
			gridColorPicker.mouseDragged(event.x(), event.y());
			applyGridColorFromPicker();
			return true;
		}
		if (compassColorPicker.dragKind() != ColorPicker.DRAG_NONE) {
			compassColorPicker.mouseDragged(event.x(), event.y());
			applyCompassColorFromPicker();
			return true;
		}
		if (compassBackgroundColorPicker.dragKind() != ColorPicker.DRAG_NONE) {
			compassBackgroundColorPicker.mouseDragged(event.x(), event.y());
			applyCompassBackgroundColorFromPicker();
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		gridColorPicker.mouseReleased();
		compassColorPicker.mouseReleased();
		compassBackgroundColorPicker.mouseReleased();
		return super.mouseReleased(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (gridColorBox != null && gridColorBox.isFocused()) {
			gridColorBox.charTyped(event);
			return true;
		}
		if (compassColorBox != null && compassColorBox.isFocused()) {
			compassColorBox.charTyped(event);
			return true;
		}
		if (compassBackgroundColorBox != null && compassBackgroundColorBox.isFocused()) {
			compassBackgroundColorBox.charTyped(event);
			return true;
		}
		if (searchBox != null && searchBox.isFocused()) {
			searchBox.charTyped(event);
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (parent instanceof WorldMapScreen map && !insidePanel(mouseX)
				&& map.mouseScrolled(mouseX, mouseY, horizontal, vertical)) {
			return true;
		}
		int maxScroll = Math.max(0, contentHeight - (listBottom - listTop));
		if (maxScroll <= 0 || vertical == 0.0) {
			return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
		}
		scrollTarget = (int) Math.clamp(scrollTarget - vertical * ROW_PITCH * 2.0, 0, maxScroll);
		return true;
	}

	private boolean insidePanel(double mouseX) {
		return mouseX >= panelX - 4 && mouseX < panelX + panelWidth + 4;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (gridColorBox != null && gridColorBox.isFocused()) {
			if (event.isEscape()) {
				gridColorBox.setFocused(false);
				return true;
			}
			gridColorBox.keyPressed(event);
			return true;
		}
		if (compassColorBox != null && compassColorBox.isFocused()) {
			if (event.isEscape()) {
				compassColorBox.setFocused(false);
				return true;
			}
			compassColorBox.keyPressed(event);
			return true;
		}
		if (compassBackgroundColorBox != null && compassBackgroundColorBox.isFocused()) {
			if (event.isEscape()) {
				compassBackgroundColorBox.setFocused(false);
				return true;
			}
			compassBackgroundColorBox.keyPressed(event);
			return true;
		}
		if (searchBox != null && searchBox.isFocused()) {
			if (event.isEscape()) {
				searchBox.setFocused(false);
				return true;
			}
			searchBox.keyPressed(event);
			return true;
		}
		switch (event.key()) {
			case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT,
					GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT,
					GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> {
				if (parent instanceof WorldMapScreen map && map.keyPressed(event)) {
					return true;
				}
			}
			default -> {
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		switch (event.key()) {
			case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT,
					GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT,
					GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> {
				if (parent instanceof WorldMapScreen map) {
					map.keyReleased(event);
					return true;
				}
			}
			default -> {
			}
		}
		return super.keyReleased(event);
	}

	private SinanSlider slider(double min, double max, double value,
			DoubleFunction<String> formatter, DoubleConsumer onChange, String labelKey) {
		return new SettingSlider(0, 0, columnWidth, ROW_HEIGHT,
				Component.translatable(labelKey), min, max, value, formatter, onChange);
	}

	private void refreshControlStates() {
		if (radarRadiusSlider != null) {
			radarRadiusSlider.active = settings.entityRadarEnabled();
		}
		if (radarHostileToggle != null) {
			radarHostileToggle.active = settings.entityRadarEnabled();
		}
		if (radarIconModeToggle != null) {
			radarIconModeToggle.active = settings.entityRadarEnabled();
		}
		if (gridColorSwatch != null) {
			gridColorSwatch.active = settings.chunkGrid();
		}
		if (gridColorBox != null) {
			gridColorBox.setFade(settings.chunkGrid() ? 1.0F : 0.4F);
			gridColorBox.setFocused(false);
		}
		if (!settings.chunkGrid()) {
			gridColorPicker.close();
		}
		if (compassColorSwatch != null) {
			compassColorSwatch.active = settings.compass();
		}
		if (compassColorBox != null) {
			compassColorBox.setFade(settings.compass() ? 1.0F : 0.4F);
			compassColorBox.setFocused(false);
		}
		if (compassBackgroundColorSwatch != null) {
			compassBackgroundColorSwatch.active = settings.compass();
		}
		if (compassBackgroundColorBox != null) {
			compassBackgroundColorBox.setFade(settings.compass() ? 1.0F : 0.4F);
			compassBackgroundColorBox.setFocused(false);
		}
		if (compassScaleSlider != null) {
			compassScaleSlider.active = settings.compass();
		}
		if (!settings.compass()) {
			compassColorPicker.close();
			compassBackgroundColorPicker.close();
		}
	}

	private static String plainInt(double value) {
		return Integer.toString((int) Math.round(value));
	}

	private static String twoDecimals(double value) {
		return "%.2f".formatted(value);
	}

	private static Component autoLabel(String valueText) {
		return Component.translatable("screen.sinanmap.map_settings.value_auto", valueText);
	}

	private static Component numberOrAuto(int value, int autoValue) {
		return value == MinimapSettings.AUTO
				? autoLabel(Integer.toString(autoValue))
				: Component.literal(Integer.toString(value));
	}

	private static Component unitOrAuto(int value, int autoValue, String unit) {
		return value == MinimapSettings.AUTO
				? autoLabel(autoValue + unit)
				: Component.literal(value + unit);
	}

	private static String layerName(LayerMode mode) {
		return Component.translatable("screen.sinanmap.minimap_settings.layer."
				+ mode.name().toLowerCase(Locale.ROOT)).getString();
	}

	private static String detailName(int tier) {
		String text = tier + " 方块/像素";
		return tier >= MinimapSettings.MAX_DETAIL_TIER ? autoLabel(text).getString() : text;
	}

	private static String hudScaleName(double value) {
		if (value < 0) {
			return autoLabel(twoDecimals(MinimapSettings.DEFAULT_HUD_SCALE)).getString();
		}
		return twoDecimals(value);
	}

	private double hudScaleValue() {
		return settings.hudScaleAuto() ? -1.0 : settings.waypointHudScale();
	}

	private void applyHudScale(double value) {
		if (value < 0) {
			settings.setHudScaleAuto(true);
			return;
		}
		settings.setHudScaleAuto(false);
		settings.setWaypointHudScale(value);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		if (confirmingReset) {
			confirmingReset = false;
			rebuild();
			return;
		}
		if (!searchQuery.isBlank()) {
			searchQuery = "";
			if (searchBox != null) {
				searchBox.setValue("");
				searchBox.setFocused(false);
			}
			rebuild();
			return;
		}
		if (page != PAGE_HOME) {
			showPage(parentPage(page));
			return;
		}
		Minecraft.getInstance().setScreen(parent);
	}

	private void finishAndClose() {
		confirmingReset = false;
		searchQuery = "";
		MinimapSettingsIO.flush(settings);
		Minecraft.getInstance().setScreen(parent);
	}
}
