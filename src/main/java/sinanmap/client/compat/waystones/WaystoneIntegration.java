package sinanmap.client.compat.waystones;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.api.WaystoneKinds;
import net.blay09.mods.waystones.api.WaystoneVisibility;
import net.blay09.mods.waystones.api.WaystonesAPI;
import net.blay09.mods.waystones.api.event.WaystoneRemoveReceivedEvent;
import net.blay09.mods.waystones.api.event.WaystoneUpdatedEvent;
import net.blay09.mods.waystones.api.event.WaystonesListReceivedEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.client.waypoint.WaypointManager;
import sinanmap.common.SinanConstants;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.waypoint.Waypoint;

final class WaystoneIntegration {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final String GROUP = "传送石碑";

	private static final int COLOR = 0xFF9AD0F5;

	private static final TagKey<Block> TELEPORT_TARGETS = blockTag("is_teleport_target");

	private static final Map<Identifier, List<Waystone>> BY_KIND = new LinkedHashMap<>();

	private static MinimapSettings settings;

	private static Boolean lastEnabled;

	private static boolean listArrived;

	private WaystoneIntegration() {
	}

	static void register(MinimapSettings settings) {
		WaystoneIntegration.settings = settings;
		WaystonesListReceivedEvent.EVENT.register(WaystoneIntegration::onListReceived);
		WaystoneUpdatedEvent.EVENT.register(event -> onUpdated(event.waystone()));
		WaystoneRemoveReceivedEvent.EVENT.register(event -> onRemoved(event.waystoneId()));
	}

	static void tick() {
		if (lastEnabled != null && lastEnabled == settings.waystoneIntegration()) {
			return;
		}
		sync(Minecraft.getInstance());
	}

	static void clearCache() {
		BY_KIND.clear();
		lastEnabled = null;
		listArrived = false;
	}

	private static void onListReceived(WaystonesListReceivedEvent event) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			BY_KIND.put(event.waystoneType(), List.copyOf(event.waystones()));
			listArrived = true;
			sync(minecraft);
		});
	}

	private static void onUpdated(Waystone waystone) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			for (Map.Entry<Identifier, List<Waystone>> entry : BY_KIND.entrySet()) {
				List<Waystone> updated = new ArrayList<>(entry.getValue());
				for (int i = 0; i < updated.size(); i++) {
					if (updated.get(i).getWaystoneUid().equals(waystone.getWaystoneUid())) {
						updated.set(i, waystone);
						entry.setValue(List.copyOf(updated));
						break;
					}
				}
			}
			sync(minecraft);
		});
	}

	private static void onRemoved(UUID waystoneId) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			boolean dropped = false;
			for (Map.Entry<Identifier, List<Waystone>> entry : BY_KIND.entrySet()) {
				List<Waystone> updated = new ArrayList<>(entry.getValue());
				if (updated.removeIf(waystone -> waystone.getWaystoneUid().equals(waystoneId))) {
					entry.setValue(List.copyOf(updated));
					dropped = true;
				}
			}
			LOGGER.info("传送石碑移除通知 | {} | {}", waystoneId, dropped ? "已在清单里" : "清单里没有");
			sync(minecraft);
		});
	}

	private static void sync(Minecraft minecraft) {
		if (!listArrived || minecraft.player == null) {
			lastEnabled = null;
			return;
		}
		boolean enabled = settings.waystoneIntegration();
		lastEnabled = enabled;
		List<Waypoint> desired = enabled ? collectDesired(minecraft) : List.of();
		boolean changed = WaypointManager.instance().syncExternalGroup(minecraft, GROUP, desired);
		if (changed) {
			LOGGER.info("传送石碑已同步 | {} 条（{}）", desired.size(), GROUP);
		}
	}

	private static List<Waypoint> collectDesired(Minecraft minecraft) {
		Map<UUID, Waypoint> existing = new HashMap<>();
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).all()) {
			if (waypoint.group().equals(GROUP)) {
				existing.put(waypoint.id(), waypoint);
			}
		}

		List<Waypoint> result = new ArrayList<>();
		for (List<Waystone> list : BY_KIND.values()) {
			for (Waystone waystone : list) {
				Waypoint previous = existing.get(waystone.getWaystoneUid());
				if (!isUsable(minecraft, waystone)) {
					if (previous != null) {
						result.add(previous);
					}
					continue;
				}
				result.add(toWaypoint(minecraft, waystone, previous));
			}
		}
		return result;
	}

	private static boolean isUsable(Minecraft minecraft, Waystone waystone) {
		if (!waystone.isValid() || waystone.isTransient()) {
			return false;
		}
		if (!stillStanding(minecraft, waystone)) {
			return false;
		}
		if (WaystoneKinds.isSharestone(waystone.getWaystoneKind())) {
			return true;
		}
		WaystoneVisibility visibility = waystone.getVisibility();
		if (visibility == WaystoneVisibility.GLOBAL) {
			return true;
		}
		return visibility == WaystoneVisibility.ACTIVATION && minecraft.player != null
				&& WaystonesAPI.isWaystoneActivated(minecraft.player, waystone);
	}

	private static boolean stillStanding(Minecraft minecraft, Waystone waystone) {
		ClientLevel level = minecraft.level;
		if (level == null || !level.dimension().equals(waystone.getDimension())) {
			return true;
		}
		BlockPos pos = waystone.getPos();
		boolean loaded = level.getChunkSource()
				.getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false) != null;
		if (!loaded || level.isOutsideBuildHeight(pos)) {
			return true;
		}
		return isTeleportTarget(level.getBlockState(pos));
	}

	private static double markerY(Minecraft minecraft, Waystone waystone) {
		BlockPos pos = waystone.getPos();
		ClientLevel level = minecraft.level;
		int baseY = pos.getY();
		if (level != null && level.dimension().equals(waystone.getDimension())) {
			BlockPos below = pos.below();
			boolean loaded = level.getChunkSource()
					.getChunk(below.getX() >> 4, below.getZ() >> 4, ChunkStatus.FULL, false) != null;
			if (loaded && isTeleportTarget(level.getBlockState(below))) {
				baseY = below.getY();
			}
		}
		return baseY + Waypoint.MARKER_Y_OFFSET;
	}

	private static boolean isTeleportTarget(BlockState state) {
		return state.is(TELEPORT_TARGETS);
	}

	private static Waypoint toWaypoint(Minecraft minecraft, Waystone waystone, Waypoint existing) {
		BlockPos pos = waystone.getPos();
		String dimension = waystone.getDimension().identifier().toString();
		long createdAt = existing == null ? System.currentTimeMillis() : existing.createdAt();
		return new Waypoint(waystone.getWaystoneUid(), safeName(waystone),
				new WorldPos(dimension, pos.getX() + 0.5, markerY(minecraft, waystone), pos.getZ() + 0.5),
				GROUP, COLOR, "", true, createdAt, false, "");
	}

	private static String safeName(Waystone waystone) {
		String name = waystone.getEffectiveName().getString().strip();
		if (name.isEmpty()) {
			name = "传送石碑";
		}
		return name.length() > Waypoint.MAX_NAME_LENGTH
				? name.substring(0, Waypoint.MAX_NAME_LENGTH)
				: name;
	}

	private static TagKey<Block> blockTag(String path) {
		return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("waystones", path));
	}
}
