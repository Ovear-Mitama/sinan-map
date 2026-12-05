package sinanmap.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.net.HelloC2S;
import sinanmap.common.net.SinanNet;
import sinanmap.common.net.TrackedPlayersS2C;
import sinanmap.common.net.WorldInfoS2C;

public final class SinanServer {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final String WORLD_ID_FILE = "world_id.txt";

	private static final int SYNC_INTERVAL_TICKS = 20;

	private static final int MAX_TRACKED_PLAYERS = 64;

	private record ClientState(int protocol, boolean sharePosition) {
	}

	private static final Map<UUID, ClientState> CLIENTS = new HashMap<>();

	private static MinecraftServer cachedServer;
	private static String cachedWorldId;

	private static int tickCounter;

	private SinanServer() {
	}

	public static void onHello(ServerPlayer player, HelloC2S payload) {
		CLIENTS.put(player.getUUID(), new ClientState(payload.protocol(), payload.sharePosition()));
		if (payload.protocol() != SinanNet.PROTOCOL_VERSION) {
			LOGGER.info("司南客户端协议不匹配，已降级为纯本地模式 | 玩家={} 客户端={} 服务端={}",
					player.getGameProfile().name(), payload.protocol(), SinanNet.PROTOCOL_VERSION);
			return;
		}
		sendWorldInfo(player);
	}

	public static void onDisconnect(ServerPlayer player) {
		CLIENTS.remove(player.getUUID());
	}

	public static void tick(MinecraftServer server) {
		if (++tickCounter < SYNC_INTERVAL_TICKS) {
			return;
		}
		tickCounter = 0;
		if (CLIENTS.isEmpty()) {
			return;
		}
		for (ServerPlayer receiver : server.getPlayerList().getPlayers()) {
			if (!isSinanClient(receiver)) {
				continue;
			}
			ServerPlayNetworking.send(receiver, new TrackedPlayersS2C(collectTracked(server, receiver)));
		}
	}

	private static List<TrackedPlayersS2C.Player> collectTracked(MinecraftServer server, ServerPlayer receiver) {
		List<ServerPlayer> candidates = new ArrayList<>();
		for (ServerPlayer other : server.getPlayerList().getPlayers()) {
			if (other == receiver) {
				continue;
			}
			ClientState state = CLIENTS.get(other.getUUID());
			if (state == null || state.protocol() != SinanNet.PROTOCOL_VERSION || !state.sharePosition()) {
				continue;
			}
			if (!other.level().dimension().equals(receiver.level().dimension())) {
				continue;
			}
			candidates.add(other);
		}
		candidates.sort(Comparator.comparingDouble(player -> player.distanceToSqr(receiver)));
		List<TrackedPlayersS2C.Player> result = new ArrayList<>();
		for (ServerPlayer player : candidates) {
			if (result.size() >= MAX_TRACKED_PLAYERS) {
				break;
			}
			result.add(new TrackedPlayersS2C.Player(player.getUUID(), player.getGameProfile().name(),
					player.level().dimension().identifier().toString(),
					player.getX(), player.getY(), player.getZ()));
		}
		return result;
	}

	private static boolean isSinanClient(ServerPlayer player) {
		ClientState state = CLIENTS.get(player.getUUID());
		if (state == null || state.protocol() != SinanNet.PROTOCOL_VERSION) {
			return false;
		}
		return ServerPlayNetworking.canSend(player, WorldInfoS2C.TYPE);
	}

	private static void sendWorldInfo(ServerPlayer player) {
		if (ServerPlayNetworking.canSend(player, WorldInfoS2C.TYPE)) {
			ServerPlayNetworking.send(player,
					new WorldInfoS2C(SinanNet.PROTOCOL_VERSION, worldId(player.level().getServer())));
		}
	}

	private static String worldId(MinecraftServer server) {
		if (server == cachedServer && cachedWorldId != null) {
			return cachedWorldId;
		}
		cachedServer = server;
		Path file = dataDir(server).resolve(WORLD_ID_FILE);
		String id = readString(file);
		if (id == null || id.isBlank()) {
			id = UUID.randomUUID().toString();
			writeString(file, id);
			LOGGER.info("已为这个世界生成标识 | {} | {}", id, file);
		}
		cachedWorldId = id.strip();
		return cachedWorldId;
	}

	private static Path dataDir(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve(SinanConstants.MOD_ID);
	}

	private static String readString(Path file) {
		try {
			return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
		} catch (IOException e) {
			LOGGER.warn("读不出来 | {}", file, e);
			return null;
		}
	}

	private static void writeString(Path file, String text) {
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, text, StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.warn("写不出去 | {}", file, e);
		}
	}
}
