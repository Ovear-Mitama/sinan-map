package sinanmap.client.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import net.fabricmc.loader.api.FabricLoader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.hud.ScreenAnchor;
import sinanmap.common.map.LayerMode;

public final class MinimapSettingsIO {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final int WRITE_INTERVAL_TICKS = 20;

	private static String lastWritten;

	private static int tickCounter;

	private MinimapSettingsIO() {
	}

	public static Path file() {
		return FabricLoader.getInstance().getConfigDir()
				.resolve(SinanConstants.MOD_ID)
				.resolve(SinanConstants.MOD_ID + ".json");
	}

	public static void load(MinimapSettings settings) {
		Path path = file();
		if (!Files.exists(path)) {
			return;
		}
		try {
			String text = Files.readString(path, StandardCharsets.UTF_8);
			apply(settings, JsonParser.parseString(text).getAsJsonObject());
			lastWritten = text;
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("设置文件读不出来，本局用默认值 | {}", path, e);
		}
	}

	public static void tick(MinimapSettings settings) {
		if (++tickCounter < WRITE_INTERVAL_TICKS) {
			return;
		}
		tickCounter = 0;
		flush(settings);
	}

	public static void flush(MinimapSettings settings) {
		String text = GSON.toJson(toJson(settings));
		if (text.equals(lastWritten)) {
			return;
		}
		Path path = file();
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, text, StandardCharsets.UTF_8);
			lastWritten = text;
		} catch (IOException e) {
			LOGGER.warn("设置写不出去 | {}", path, e);
		}
	}

	private static JsonObject toJson(MinimapSettings settings) {
		JsonObject json = new JsonObject();
		json.addProperty("enabled", settings.enabled());
		json.addProperty("width", settings.width());
		json.addProperty("height", settings.height());
		json.addProperty("blocksPerPixel", settings.blocksPerPixel());
		json.addProperty("autoZoom", settings.autoZoom());
		json.addProperty("rotateWithPlayer", settings.rotateWithPlayer());
		json.addProperty("layerMode", settings.layerMode().name());
		json.addProperty("anchor", settings.anchor().name());
		json.addProperty("offsetX", settings.offsetX());
		json.addProperty("offsetY", settings.offsetY());

		json.addProperty("entityRadar", settings.entityRadarEnabled());
		json.addProperty("entityRadarRadius", settings.entityRadarRadius());
		json.addProperty("entityRadarHostileOnly", settings.entityRadarHostileOnly());
		json.addProperty("entityRadarHeightIndicator", settings.entityRadarHeightIndicator());
		json.addProperty("radarIconMode", settings.radarIconMode().name());
		json.addProperty("sharePlayerPosition", settings.sharePlayerPosition());

		json.addProperty("waypointHudDistance", settings.waypointHudDistance());
		json.addProperty("waypointHudScale", settings.waypointHudScale());
		json.addProperty("hudScaleAuto", settings.hudScaleAuto());
		json.addProperty("showMapWaypoints", settings.showMapWaypoints());
		json.addProperty("showHudWaypoints", settings.showHudWaypoints());
		json.addProperty("showDeathPoints", settings.showDeathPoints());
		json.addProperty("keepOldDeathPoints", settings.keepOldDeathPoints());
		json.addProperty("waystoneIntegration", settings.waystoneIntegration());
		json.addProperty("hudWaypointOpacity", settings.hudWaypointOpacity());
		json.addProperty("mapWaypointOpacity", settings.mapWaypointOpacity());
		json.addProperty("kilometerThreshold", settings.kilometerThreshold());
		json.addProperty("nearHideDistance", settings.nearHideDistance());
		json.addProperty("nearShowFullName", settings.nearShowFullName());

		json.addProperty("chunkGrid", settings.chunkGrid());
		json.addProperty("chunkGridColor", settings.chunkGridColor());
		json.addProperty("slimeChunks", settings.slimeChunks());
		json.addProperty("compass", settings.compass());
		json.addProperty("compassColor", settings.compassColor());
		json.addProperty("compassBackgroundColor", settings.compassBackgroundColor());
		json.addProperty("compassScale", settings.compassScale());

		json.addProperty("infoAlign", settings.infoAlign().name());
		json.addProperty("clock24", settings.clock24());
		JsonArray infoLines = new JsonArray();
		for (MinimapSettings.InfoLine line : settings.infoLines()) {
			infoLines.add(line.name());
		}
		json.add("infoLines", infoLines);

		json.addProperty("prefetchThreads", settings.prefetchThreads());
		json.addProperty("caveScanThreads", settings.caveScanThreads());
		json.addProperty("appliedPerFrame", settings.appliedPerFrame());
		json.addProperty("applyBudgetMillis", settings.applyBudgetMillis());
		json.addProperty("chunksPerVisit", settings.chunksPerVisit());
		json.addProperty("fillingPages", settings.fillingPages());
		json.addProperty("fillingPagesPerFrame", settings.fillingPagesPerFrame());
		json.addProperty("mapDetailTierV2", settings.mapDetailTier());
		return json;
	}

	private static void apply(MinimapSettings settings, JsonObject json) {
		settings.setEnabled(bool(json, "enabled", settings.enabled()));
		settings.setWidth(integer(json, "width", settings.width()));
		settings.setHeight(integer(json, "height", settings.height()));
		settings.setBlocksPerPixel(decimal(json, "blocksPerPixel", settings.blocksPerPixel()));
		settings.setAutoZoom(bool(json, "autoZoom", settings.autoZoom()));
		settings.setRotateWithPlayer(bool(json, "rotateWithPlayer", settings.rotateWithPlayer()));
		settings.setLayerMode(enumOf(LayerMode.class, string(json, "layerMode"), settings.layerMode()));
		settings.setAnchor(enumOf(ScreenAnchor.class, string(json, "anchor"), settings.anchor()));
		settings.setOffsetX(integer(json, "offsetX", settings.offsetX()));
		settings.setOffsetY(integer(json, "offsetY", settings.offsetY()));

		settings.setEntityRadarEnabled(bool(json, "entityRadar", settings.entityRadarEnabled()));
		settings.setEntityRadarRadius(decimal(json, "entityRadarRadius", settings.entityRadarRadius()));
		settings.setEntityRadarHostileOnly(
				bool(json, "entityRadarHostileOnly", settings.entityRadarHostileOnly()));
		settings.setEntityRadarHeightIndicator(
				bool(json, "entityRadarHeightIndicator", settings.entityRadarHeightIndicator()));
		settings.setRadarIconMode(
				enumOf(MinimapSettings.RadarIconMode.class, string(json, "radarIconMode"),
						settings.radarIconMode()));
		settings.setSharePlayerPosition(
				bool(json, "sharePlayerPosition", settings.sharePlayerPosition()));

		settings.setWaypointHudDistance(bool(json, "waypointHudDistance", settings.waypointHudDistance()));
		settings.setWaypointHudScale(decimal(json, "waypointHudScale", settings.waypointHudScale()));
		settings.setHudScaleAuto(bool(json, "hudScaleAuto", settings.hudScaleAuto()));
		settings.setShowMapWaypoints(bool(json, "showMapWaypoints", settings.showMapWaypoints()));
		settings.setShowHudWaypoints(bool(json, "showHudWaypoints", settings.showHudWaypoints()));
		settings.setShowDeathPoints(bool(json, "showDeathPoints", settings.showDeathPoints()));
		settings.setKeepOldDeathPoints(bool(json, "keepOldDeathPoints", settings.keepOldDeathPoints()));
		settings.setWaystoneIntegration(bool(json, "waystoneIntegration", settings.waystoneIntegration()));
		settings.setHudWaypointOpacity(decimal(json, "hudWaypointOpacity", settings.hudWaypointOpacity()));
		settings.setMapWaypointOpacity(decimal(json, "mapWaypointOpacity", settings.mapWaypointOpacity()));
		settings.setKilometerThreshold(integer(json, "kilometerThreshold", settings.kilometerThreshold()));
		settings.setNearHideDistance(integer(json, "nearHideDistance", settings.nearHideDistance()));
		settings.setNearShowFullName(integer(json, "nearShowFullName", settings.nearShowFullName()));

		settings.setChunkGrid(bool(json, "chunkGrid", settings.chunkGrid()));
		settings.setChunkGridColor(integer(json, "chunkGridColor", settings.chunkGridColor()));
		settings.setSlimeChunks(bool(json, "slimeChunks", settings.slimeChunks()));
		settings.setCompass(bool(json, "compass", settings.compass()));
		settings.setCompassColor(integer(json, "compassColor", settings.compassColor()));
		settings.setCompassBackgroundColor(
				integer(json, "compassBackgroundColor", settings.compassBackgroundColor()));
		settings.setCompassScale(decimal(json, "compassScale", settings.compassScale()));

		settings.setInfoAlign(enumOf(MinimapSettings.TextAlign.class,
				string(json, "infoAlign"), settings.infoAlign()));
		settings.setClock24(bool(json, "clock24", settings.clock24()));
		applyInfoLines(settings, json);

		settings.setPrefetchThreads(integer(json, "prefetchThreads", settings.prefetchThreads()));
		settings.setCaveScanThreads(integer(json, "caveScanThreads", settings.caveScanThreads()));
		settings.setAppliedPerFrame(integer(json, "appliedPerFrame", settings.appliedPerFrame()));
		settings.setApplyBudgetMillis(integer(json, "applyBudgetMillis", settings.applyBudgetMillis()));
		settings.setChunksPerVisit(integer(json, "chunksPerVisit", settings.chunksPerVisit()));
		settings.setFillingPages(integer(json, "fillingPages", settings.fillingPages()));
		settings.setFillingPagesPerFrame(
				integer(json, "fillingPagesPerFrame", settings.fillingPagesPerFrame()));
		int detailTier = integer(json, "mapDetailTierV2", Integer.MIN_VALUE);
		if (detailTier == Integer.MIN_VALUE) {
			int legacy = integer(json, "mapDetailTier", MinimapSettings.MAX_DETAIL_TIER);
			detailTier = legacy == 4 ? MinimapSettings.MAX_DETAIL_TIER : legacy;
		}
		settings.setMapDetailTier(detailTier);
	}

	private static void applyInfoLines(MinimapSettings settings, JsonObject json) {
		if (!json.has("infoLines") || !json.get("infoLines").isJsonArray()) {
			return;
		}
		for (MinimapSettings.InfoLine line : MinimapSettings.InfoLine.values()) {
			settings.setInfoLineEnabled(line, false);
		}
		for (JsonElement element : json.getAsJsonArray("infoLines")) {
			MinimapSettings.InfoLine line =
					enumOf(MinimapSettings.InfoLine.class, element.getAsString(), null);
			if (line != null) {
				settings.setInfoLineEnabled(line, true);
			}
		}
	}

	private static boolean bool(JsonObject json, String key, boolean fallback) {
		return json.has(key) ? json.get(key).getAsBoolean() : fallback;
	}

	private static int integer(JsonObject json, String key, int fallback) {
		return json.has(key) ? json.get(key).getAsInt() : fallback;
	}

	private static double decimal(JsonObject json, String key, double fallback) {
		return json.has(key) ? json.get(key).getAsDouble() : fallback;
	}

	private static String string(JsonObject json, String key) {
		return json.has(key) ? json.get(key).getAsString() : null;
	}

	private static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
		if (name == null) {
			return fallback;
		}
		try {
			return Enum.valueOf(type, name);
		} catch (IllegalArgumentException e) {
			return fallback;
		}
	}
}
