package sinanmap.client.compat.waystones;

import net.fabricmc.loader.api.FabricLoader;

import sinanmap.common.hud.MinimapSettings;

public final class WaystoneCompat {

	private static final String MOD_ID = "waystones";

	private WaystoneCompat() {
	}

	public static void register(MinimapSettings settings) {
		if (isPresent()) {
			WaystoneIntegration.register(settings);
		}
	}

	public static void tick() {
		if (isPresent()) {
			WaystoneIntegration.tick();
		}
	}

	public static void onDisconnect() {
		if (isPresent()) {
			WaystoneIntegration.clearCache();
		}
	}

	private static boolean isPresent() {
		return FabricLoader.getInstance().isModLoaded(MOD_ID);
	}
}
