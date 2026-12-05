package sinanmap.client.waypoint;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.waypoint.Waypoint;

public final class WaypointHud {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private final MinimapSettings settings;

	public WaypointHud(MinimapSettings settings) {
		this.settings = settings;
	}

	private static final int MAX_MARKERS = 16;

	private static final double NEAR = 0.5;

	private static final int SCREEN_MARGIN = 8;

	private static final double LOOK_CONE_DEGREES = 3.0;

	public void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR,
				Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "waypoint_markers"), this::render);
		LOGGER.info("游戏内路径点标记已注册 | 画在原版准心之下 | 相机投影 | 不设距离上限、一屏最多 {} 个 | 看向 {}° 内才展开",
				MAX_MARKERS, (int) LOOK_CONE_DEGREES);
	}

	private void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null || minecraft.options.hideGui) {
			return;
		}
		Camera camera = minecraft.gameRenderer.getMainCamera();
		if (!camera.isInitialized()) {
			return;
		}
		if (!settings.showHudWaypoints()) {
			return;
		}

		Vec3 eye = camera.position();
		double yaw = Math.toRadians(camera.yRot());
		double pitch = Math.toRadians(camera.xRot());
		double cosYaw = Math.cos(yaw);
		double sinYaw = Math.sin(yaw);
		double cosPitch = Math.cos(pitch);
		double sinPitch = Math.sin(pitch);
		double forwardX = -sinYaw * cosPitch;
		double forwardY = -sinPitch;
		double forwardZ = cosYaw * cosPitch;
		double rightX = -cosYaw;
		double rightZ = -sinYaw;
		double upX = -sinYaw * sinPitch;
		double upY = cosPitch;
		double upZ = cosYaw * sinPitch;

		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		float fov = camera.getFov();
		if (fov <= 1.0F) {
			fov = minecraft.options.fov().get();
		}
		double focal = guiHeight / 2.0 / Math.tan(Math.toRadians(fov) / 2.0);
		double lookRadius = Math.tan(Math.toRadians(LOOK_CONE_DEGREES)) * focal;

		String dimension = level.dimension().identifier().toString();
		int drawn = 0;
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).view()) {
			if (!waypoint.visible() || !waypoint.pos().dimension().equals(dimension)) {
				continue;
			}
			double dx = waypoint.pos().x() - eye.x;
			double dy = waypoint.pos().y() - eye.y;
			double dz = waypoint.pos().z() - eye.z;
			double depth = dx * forwardX + dy * forwardY + dz * forwardZ;
			double meters = Math.sqrt(dx * dx + dz * dz);
			if (depth <= NEAR) {
				continue;
			}
			double screenX = guiWidth / 2.0 + (dx * rightX + dz * rightZ) / depth * focal;
			double screenY = guiHeight / 2.0 - (dx * upX + dy * upY + dz * upZ) / depth * focal;
			if (screenX < SCREEN_MARGIN || screenX > guiWidth - SCREEN_MARGIN
					|| screenY < SCREEN_MARGIN || screenY > guiHeight - SCREEN_MARGIN) {
				continue;
			}
			double offsetX = screenX - guiWidth / 2.0;
			double offsetY = screenY - guiHeight / 2.0;
			boolean lookedAt = offsetX * offsetX + offsetY * offsetY <= lookRadius * lookRadius;
			WaypointRenderer.drawOnHud(graphics, minecraft.font, screenX, screenY, waypoint,
					lookedAt, meters, settings);
			if (++drawn >= MAX_MARKERS) {
				break;
			}
		}
	}
}
