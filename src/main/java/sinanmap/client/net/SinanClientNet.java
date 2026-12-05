package sinanmap.client.net;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.Minecraft;

import sinanmap.client.map.data.ServerWorldIndex;
import sinanmap.client.radar.TrackedPlayers;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.net.HelloC2S;
import sinanmap.common.net.SinanNet;
import sinanmap.common.net.TrackedPlayersS2C;
import sinanmap.common.net.WorldInfoS2C;

public final class SinanClientNet {

	private static MinimapSettings settings;

	private static Boolean lastShared;

	private SinanClientNet() {
	}

	public static void register(MinimapSettings settings) {
		SinanClientNet.settings = settings;

		ClientPlayNetworking.registerGlobalReceiver(WorldInfoS2C.TYPE, (payload, context) ->
				context.client().execute(() -> ServerWorldIndex.setWorldId(payload.worldId())));
		ClientPlayNetworking.registerGlobalReceiver(TrackedPlayersS2C.TYPE, (payload, context) ->
				context.client().execute(() -> TrackedPlayers.replace(payload.players())));

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			lastShared = null;
			sendHello();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			lastShared = null;
			ServerWorldIndex.setWorldId(null);
			TrackedPlayers.clear();
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> syncHello());
	}

	private static void syncHello() {
		if (Minecraft.getInstance().getConnection() == null || lastShared == null) {
			return;
		}
		if (lastShared == settings.sharePlayerPosition()) {
			return;
		}
		sendHello();
	}

	private static void sendHello() {
		if (!ClientPlayNetworking.canSend(HelloC2S.TYPE)) {
			return;
		}
		boolean share = settings.sharePlayerPosition();
		lastShared = share;
		ClientPlayNetworking.send(new HelloC2S(SinanNet.PROTOCOL_VERSION, share));
	}
}
