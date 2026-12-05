package sinanmap.client.waypoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.waypoint.Waypoint;
import sinanmap.common.waypoint.WaypointStore;
import sinanmap.client.map.data.MapStorage;
import sinanmap.client.map.data.WorldSaveChunks;

public final class WaypointManager {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final String FILE_NAME = "waypoints.txt";

	private static final WaypointManager INSTANCE = new WaypointManager();

	public static WaypointManager instance() {
		return INSTANCE;
	}

	private final WaypointStore store = new WaypointStore();

	private Path loadedRoot;

	private Object loadedServer;

	private boolean dirty;

	private static Path root(Minecraft minecraft) {
		return MapStorage.currentRoot(minecraft);
	}

	public WaypointStore store(Minecraft minecraft) {
		Path current = root(minecraft);
		Object server = minecraft.getSingleplayerServer();
		if (current == null) {
			if (loadedRoot != null || loadedServer != null) {
				loadedRoot = null;
				loadedServer = null;
				store.replaceAll(List.of());
			}
			return store;
		}
		if (current.equals(loadedRoot) && server == loadedServer) {
			return store;
		}
		loadedRoot = current;
		loadedServer = server;
		store.replaceAll(read(current));
		dirty = false;
		LOGGER.info("路径点已载入 | {} 条 | {}", store.size(), current.resolve(FILE_NAME));
		return store;
	}

	Waypoint create(Minecraft minecraft, String name, WorldPos pos, String group, int color,
			String shortName) {
		Waypoint waypoint = Waypoint.create(name, pos, group, color).withShortName(shortName);
		store(minecraft).add(waypoint);
		selected = waypoint.id();
		dirty = true;
		save(minecraft);
		return waypoint;
	}

	public Waypoint recordDeath(Minecraft minecraft, WorldPos pos, boolean keepOld) {
		if (pos == null) {
			return null;
		}
		WaypointStore current = store(minecraft);
		String last = Component.translatable("waypoint.sinanmap.death_last").getString();
		String previous = Component.translatable("waypoint.sinanmap.death_previous").getString();

		Waypoint sameSpot = null;
		List<Waypoint> renames = new ArrayList<>();
		List<Waypoint> removals = new ArrayList<>();
		for (Waypoint waypoint : current.all()) {
			if (!waypoint.death()) {
				continue;
			}
			if (waypoint.pos().dimension().equals(pos.dimension())
					&& waypoint.pos().blockX() == pos.blockX()
					&& waypoint.pos().blockZ() == pos.blockZ()) {
				sameSpot = waypoint;
			} else if (keepOld) {
				renames.add(waypoint.withName(previous).withGroup(Waypoint.DEATH_GROUP));
			} else {
				removals.add(waypoint);
			}
		}
		for (Waypoint renamed : renames) {
			current.add(renamed);
		}
		for (Waypoint removed : removals) {
			current.remove(removed.id());
		}

		Waypoint death = sameSpot != null
				? sameSpot.withName(last).withPos(pos).withGroup(Waypoint.DEATH_GROUP)
				: Waypoint.createDeath(last, pos, Waypoint.DEATH_GROUP);
		current.add(death);
		dirty = true;
		select(death.id());
		save(minecraft);
		return death;
	}

	List<String> groupsIn(Minecraft minecraft, String dimension) {
		List<String> groups = new ArrayList<>();
		groups.add(Waypoint.DEFAULT_GROUP);
		for (Waypoint waypoint : store(minecraft).all()) {
			if (waypoint.pos().dimension().equals(dimension) && !groups.contains(waypoint.group())) {
				groups.add(waypoint.group());
			}
		}
		groups.subList(1, groups.size()).sort(String::compareTo);
		return groups;
	}

	int renameGroup(Minecraft minecraft, String dimension, String oldGroup, String newGroup) {
		String target = newGroup == null || newGroup.isBlank() ? Waypoint.DEFAULT_GROUP : newGroup.strip();
		if (target.equals(oldGroup)) {
			return 0;
		}
		int changed = 0;
		List<Waypoint> updated = new ArrayList<>();
		for (Waypoint waypoint : store(minecraft).all()) {
			if (!waypoint.pos().dimension().equals(dimension) || !waypoint.group().equals(oldGroup)) {
				continue;
			}
			updated.add(waypoint.withGroup(target));
		}
		for (Waypoint waypoint : updated) {
			store(minecraft).add(waypoint);
			changed++;
		}
		if (changed > 0) {
			dirty = true;
			save(minecraft);
		}
		return changed;
	}

	void update(Minecraft minecraft, Waypoint waypoint) {
		store(minecraft).add(waypoint);
		dirty = true;
		save(minecraft);
	}

	public boolean remove(Minecraft minecraft, UUID id) {
		if (!store(minecraft).remove(id)) {
			return false;
		}
		if (id.equals(selected)) {
			selected = null;
		}
		dirty = true;
		save(minecraft);
		return true;
	}

	public boolean syncExternalGroup(Minecraft minecraft, String group, List<Waypoint> desired) {
		WaypointStore target = store(minecraft);
		Map<UUID, Waypoint> existing = new HashMap<>();
		for (Waypoint waypoint : target.all()) {
			existing.put(waypoint.id(), waypoint);
		}

		Set<UUID> keep = new HashSet<>();
		boolean changed = false;
		for (Waypoint waypoint : desired) {
			keep.add(waypoint.id());
			if (!waypoint.equals(existing.get(waypoint.id()))) {
				target.add(waypoint);
				changed = true;
			}
		}
		List<UUID> stale = new ArrayList<>();
		for (Waypoint known : existing.values()) {
			if (known.group().equals(group) && !keep.contains(known.id())) {
				stale.add(known.id());
			}
		}
		for (UUID id : stale) {
			if (target.remove(id)) {
				changed = true;
				if (id.equals(selected)) {
					selected = null;
				}
			}
		}
		if (changed) {
			dirty = true;
			save(minecraft);
		}
		return changed;
	}

	Waypoint toggleVisible(Minecraft minecraft, Waypoint waypoint) {
		Waypoint updated = waypoint.withVisible(!waypoint.visible());
		update(minecraft, updated);
		return updated;
	}

	private UUID selected;

	UUID selected() {
		return selected;
	}

	public void select(UUID id) {
		if (!Objects.equals(selected, id)) {
			selected = id;
		}
	}

	public boolean isSelected(Waypoint waypoint) {
		return waypoint.id().equals(selected);
	}

	void save(Minecraft minecraft) {
		if (!dirty) {
			return;
		}
		Path base = loadedRoot;
		if (base == null) {
			return;
		}
		Path file = base.resolve(FILE_NAME);
		try {
			Files.createDirectories(base);
			Path temp = base.resolve(FILE_NAME + ".tmp");
			Files.writeString(temp, WaypointStore.serialize(store.all()), StandardCharsets.UTF_8);
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			dirty = false;
		} catch (IOException e) {
			LOGGER.warn("路径点无法写入 {}", file, e);
		}
	}

	public void flush(Minecraft minecraft) {
		save(minecraft);
	}

	public static void teleport(Minecraft minecraft, Waypoint waypoint) {
		if (waypoint != null) {
			teleportTo(minecraft, waypoint.pos());
		}
	}

	public static void teleportTo(Minecraft minecraft, WorldPos pos) {
		teleportTo(minecraft, pos, false);
	}

	public static void teleportTo(Minecraft minecraft, WorldPos pos, boolean yUnknown) {
		LocalPlayer player = minecraft.player;
		if (pos == null || player == null || minecraft.level == null) {
			return;
		}
		boolean sameDimension = pos.dimension().equals(minecraft.level.dimension().identifier().toString());
		Integer y;
		if (sameDimension) {
			y = yUnknown ? null : teleportY(minecraft, pos);
		} else {
			y = pos.blockY();
		}
		String coordinates = "%d %s %d".formatted(
				pos.blockX(), y == null ? "~" : y.toString(), pos.blockZ());
		player.connection.sendCommand(sameDimension
				? "tp @s " + coordinates
				: "execute in " + pos.dimension() + " run tp @s " + coordinates);
	}

	private static final int TELEPORT_NEAR = 2;

	private static final int TELEPORT_NETHER_DEPTH = 64;

	private static Integer teleportY(Minecraft minecraft, WorldPos pos) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return pos.blockY();
		}
		int x = pos.blockX();
		int z = pos.blockZ();
		int y = pos.blockY();
		boolean loaded = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false) != null;
		if (standable(minecraft, x, y, z)) {
			return y;
		}
		for (int offset = 1; offset <= TELEPORT_NEAR; offset++) {
			if (standable(minecraft, x, y + offset, z)) {
				return y + offset;
			}
			if (standable(minecraft, x, y - offset, z)) {
				return y - offset;
			}
		}
		if (loaded && level.dimensionType().hasCeiling()) {
			for (int offset = 1; offset <= TELEPORT_NETHER_DEPTH; offset++) {
				if (standable(minecraft, x, y - offset, z)) {
					return y - offset;
				}
			}
			return y;
		}
		if (loaded) {
			return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
		}
		int fromSave = WorldSaveChunks.surfaceHeightAt(minecraft, x, z);
		return fromSave == WorldSaveChunks.NO_HEIGHT ? y : fromSave;
	}

	private static boolean standable(Minecraft minecraft, int x, int y, int z) {
		return Boolean.TRUE.equals(WorldSaveChunks.standableAt(minecraft, x, y, z));
	}

	public static void notify(LocalPlayer player, Component message) {
		if (player != null) {
			player.sendOverlayMessage(message);
		}
	}

	private static List<Waypoint> read(Path base) {
		Path file = base.resolve(FILE_NAME);
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		try {
			return WaypointStore.parse(Files.readString(file, StandardCharsets.UTF_8));
		} catch (IOException e) {
			LOGGER.warn("路径点读不出 {}", file, e);
			return List.of();
		}
	}

	String suggestName(WaypointStore current, String group) {
		int count = 1;
		for (Waypoint waypoint : current.all()) {
			if (waypoint.group().equals(group)) {
				count++;
			}
		}
		return group + " " + count;
	}
}
