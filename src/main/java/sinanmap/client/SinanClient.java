package sinanmap.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import net.minecraft.client.Minecraft;

import sinanmap.client.compat.waystones.WaystoneCompat;
import sinanmap.client.config.MinimapSettingsIO;
import sinanmap.client.map.data.ClientChunkColorProvider;
import sinanmap.client.map.MinimapHud;
import sinanmap.client.net.SinanClientNet;
import sinanmap.client.radar.EntityRadar;
import sinanmap.client.waypoint.WaypointHud;
import sinanmap.client.waypoint.WaypointManager;
import sinanmap.common.hud.MinimapSettings;

public final class SinanClient {

	private SinanClient() {
	}

	public static void register() {
		MinimapSettings settings = new MinimapSettings();
		MinimapSettingsIO.load(settings);
		ClientTickEvents.END_CLIENT_TICK.register(client -> MinimapSettingsIO.tick(settings));
		ClientChunkColorProvider colorProvider =
				new ClientChunkColorProvider(Minecraft.getInstance(), settings);
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
				colorProvider.invalidateBiomeTints(level, chunk.getPos().x(), chunk.getPos().z()));
		MinimapHud minimap = new MinimapHud(colorProvider, settings);
		new WaypointHud(minimap.settings()).register();
		minimap.register();
		EntityRadar.registerPumpHook();
		SinanKeyMappings.register(colorProvider, minimap);
		SinanClientNet.register(settings);
		WaystoneCompat.register(settings);
		ClientTickEvents.END_CLIENT_TICK.register(client -> WaystoneCompat.tick());

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			colorProvider.closeStorage();
			WaypointManager.instance().flush(client);
			WaystoneCompat.onDisconnect();
			MinimapSettingsIO.flush(settings);
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> MinimapSettingsIO.flush(settings));
	}
}
