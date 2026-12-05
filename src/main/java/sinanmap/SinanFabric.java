package sinanmap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.client.SinanClient;
import sinanmap.common.SinanConstants;
import sinanmap.common.SinanCore;
import sinanmap.common.net.HelloC2S;
import sinanmap.common.net.TrackedPlayersS2C;
import sinanmap.common.net.WorldInfoS2C;
import sinanmap.server.SinanServer;

public final class SinanFabric implements ModInitializer, ClientModInitializer {

	public static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(HelloC2S.TYPE, HelloC2S.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(WorldInfoS2C.TYPE, WorldInfoS2C.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TrackedPlayersS2C.TYPE, TrackedPlayersS2C.STREAM_CODEC);

		ServerPlayNetworking.registerGlobalReceiver(HelloC2S.TYPE,
				(payload, context) -> SinanServer.onHello(context.player(), payload));
		ServerPlayConnectionEvents.DISCONNECT.register(
				(handler, server) -> SinanServer.onDisconnect(handler.getPlayer()));
		ServerTickEvents.END_SERVER_TICK.register(SinanServer::tick);
	}

	@Override
	public void onInitializeClient() {
		LOGGER.info(SinanCore.banner("Fabric"));
		SinanClient.register();
	}
}
