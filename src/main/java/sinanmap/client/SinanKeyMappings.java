package sinanmap.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.waypoint.Waypoint;
import sinanmap.client.map.data.ClientChunkColorProvider;
import sinanmap.client.map.MinimapHud;
import sinanmap.client.map.WorldMapScreen;
import sinanmap.client.map.settings.MapSettingsScreen;
import sinanmap.client.waypoint.WaypointEditScreen;
import sinanmap.client.waypoint.WaypointListScreen;
import sinanmap.client.waypoint.WaypointManager;

public final class SinanKeyMappings {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "controls"));

	private static final long ZOOM_HOLD_NANOS = 110_000_000L;

	private static int zoomKeyHold;

	private static long zoomHoldStartNanos;
	private static double zoomHoldBase;

	private static final KeyMapping OPEN_WORLD_MAP = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".world_map",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_M,
			CATEGORY);

	private static final KeyMapping MINIMAP_ZOOM_IN = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".minimap_zoom_in",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_EQUAL,
			CATEGORY);

	private static final KeyMapping MINIMAP_ZOOM_OUT = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".minimap_zoom_out",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_MINUS,
			CATEGORY);

	private static final KeyMapping ADD_WAYPOINT = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".add_waypoint",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_B,
			CATEGORY);

	private static final KeyMapping WAYPOINT_MANAGER = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".waypoint_manager",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_U,
			CATEGORY);

	private static final KeyMapping OPEN_SETTINGS = new KeyMapping(
			"key." + SinanConstants.MOD_ID + ".open_settings",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_RIGHT_BRACKET,
			CATEGORY);

	private SinanKeyMappings() {
	}

	public static void register(ClientChunkColorProvider colorProvider, MinimapHud minimap) {
		KeyMappingHelper.registerKeyMapping(OPEN_WORLD_MAP);
		KeyMappingHelper.registerKeyMapping(MINIMAP_ZOOM_IN);
		KeyMappingHelper.registerKeyMapping(MINIMAP_ZOOM_OUT);
		KeyMappingHelper.registerKeyMapping(ADD_WAYPOINT);
		KeyMappingHelper.registerKeyMapping(WAYPOINT_MANAGER);
		KeyMappingHelper.registerKeyMapping(OPEN_SETTINGS);
		LOGGER.info("按键已注册 | 世界地图 M、小地图放大 = 、小地图缩小 - 、新建路径点 B 、路径点管理器 U");
		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			while (OPEN_WORLD_MAP.consumeClick()) {
				if (minecraft.screen == null) {
					minecraft.setScreen(new WorldMapScreen(colorProvider, minimap));
				}
			}
			boolean zoomIn = MINIMAP_ZOOM_IN.isDown();
			boolean zoomOut = MINIMAP_ZOOM_OUT.isDown();
			if ((!zoomIn && !zoomOut) || minecraft.screen != null) {
				zoomKeyHold = 0;
			} else if (zoomKeyHold == 0) {
				double dir = zoomIn ? 1.0 / MinimapHud.ZOOM_STEP : MinimapHud.ZOOM_STEP;
				double base = minimap.zoomTarget();
				minimap.zoomBy(dir);
				zoomKeyHold = zoomIn ? 1 : 2;
				zoomHoldStartNanos = System.nanoTime();
				zoomHoldBase = base * dir;
			} else {
				long steps = (System.nanoTime() - zoomHoldStartNanos) / ZOOM_HOLD_NANOS;
				if (steps >= 1) {
					double dir = zoomKeyHold == 1 ? 1.0 / MinimapHud.ZOOM_STEP : MinimapHud.ZOOM_STEP;
					minimap.zoomTo(zoomHoldBase * Math.pow(dir, steps));
				}
			}
			while (ADD_WAYPOINT.consumeClick()) {
				if (minecraft.screen == null) {
					openWaypointEditor(minecraft, null);
				}
			}
			while (WAYPOINT_MANAGER.consumeClick()) {
				if (minecraft.screen == null) {
					minecraft.setScreen(new WaypointListScreen(null));
				}
			}
			while (OPEN_SETTINGS.consumeClick()) {
				if (minecraft.screen == null) {
					minecraft.setScreen(new MapSettingsScreen(null, minimap, minimap.settings()));
				}
			}
			trackDeath(minecraft, minimap.settings());
		});
	}

	private static void trackDeath(Minecraft minecraft, MinimapSettings settings) {
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null) {
			wasDead = false;
			return;
		}
		if (!player.isDeadOrDying()) {
			wasDead = false;
			return;
		}
		if (wasDead) {
			return;
		}
		wasDead = true;
		if (!settings.showDeathPoints()) {
			return;
		}
		WorldPos pos = new WorldPos(level.dimension().identifier().toString(),
				player.getX(), player.getY() + Waypoint.MARKER_Y_OFFSET, player.getZ());
		Waypoint recorded = WaypointManager.instance()
				.recordDeath(minecraft, pos, settings.keepOldDeathPoints());
		if (recorded != null) {
			notifyActionBar(minecraft, Component.translatable("message.sinanmap.waypoint.death_recorded",
					recorded.pos().blockX(), recorded.pos().blockY(), recorded.pos().blockZ())
					.withStyle(style -> style.withColor(0xF9867D)));
		}
	}

	private static boolean wasDead;

	private static void openWaypointEditor(Minecraft minecraft, Screen parent) {
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null) {
			notifyActionBar(minecraft, Component.translatable("message.sinanmap.waypoint.failed"));
			return;
		}
		minecraft.setScreen(new WaypointEditScreen(parent, null,
				new WorldPos(level.dimension().identifier().toString(),
						player.getX(), player.getY() + Waypoint.MARKER_Y_OFFSET, player.getZ())));
	}

	private static void notifyActionBar(Minecraft minecraft, Component message) {
		LocalPlayer player = minecraft.player;
		if (player != null) {
			WaypointManager.notify(player, message);
		}
	}
}
