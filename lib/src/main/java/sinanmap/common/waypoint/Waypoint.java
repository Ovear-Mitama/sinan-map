package sinanmap.common.waypoint;

import java.util.Objects;
import java.util.UUID;

import sinanmap.common.coord.WorldPos;

public record Waypoint(
		UUID id,
		String name,
		WorldPos pos,
		String group,
		int color,
		String iconId,
		boolean visible,
		long createdAt,
		boolean death,
		String shortName) {

	public static final int MAX_NAME_LENGTH = 48;

	public static final int MAX_SHORT_NAME_LENGTH = 4;

	public static final int MAX_GROUP_LENGTH = 24;

	public static final String DEFAULT_GROUP = "默认";

	public static final String DEATH_GROUP = "死亡";

	public static final int DEFAULT_COLOR = 0xFFB1EAC2;

	public static final int DEATH_COLOR = 0xFFF9867D;

	public static final double MARKER_Y_OFFSET = 1.5;

	public Waypoint {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(iconId, "iconId");

		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("路径点名称不能为空");
		}
		if (name.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("路径点名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
		}
		if (group == null || group.isBlank()) {
			group = DEFAULT_GROUP;
		}
		if (group.length() > MAX_GROUP_LENGTH) {
			throw new IllegalArgumentException("分组名不能超过 " + MAX_GROUP_LENGTH + " 个字符");
		}
		shortName = shortName == null ? "" : shortName.strip();
		if (shortName.length() > MAX_SHORT_NAME_LENGTH) {
			shortName = shortName.substring(0, MAX_SHORT_NAME_LENGTH);
		}
	}

	public static Waypoint create(String name, WorldPos pos) {
		return create(name, pos, DEFAULT_GROUP, DEFAULT_COLOR);
	}

	public static Waypoint create(String name, WorldPos pos, String group, int color) {
		return new Waypoint(UUID.randomUUID(), name, pos, group, color, "", true,
				System.currentTimeMillis(), false, "");
	}

	public Waypoint(UUID id, String name, WorldPos pos, String group, int color, String iconId,
			boolean visible, long createdAt) {
		this(id, name, pos, group, color, iconId, visible, createdAt, false, "");
	}

	public static Waypoint createDeath(String name, WorldPos pos, String group) {
		return new Waypoint(UUID.randomUUID(), name, pos, group, DEATH_COLOR, "", true,
				System.currentTimeMillis(), true, "");
	}

	public Waypoint withName(String newName) {
		return new Waypoint(id, newName, pos, group, color, iconId, visible, createdAt, death, shortName);
	}

	public Waypoint withPos(WorldPos newPos) {
		return new Waypoint(id, name, newPos, group, color, iconId, visible, createdAt, death, shortName);
	}

	public Waypoint withGroup(String newGroup) {
		return new Waypoint(id, name, pos, newGroup, color, iconId, visible, createdAt, death, shortName);
	}

	public Waypoint withColor(int newColor) {
		return new Waypoint(id, name, pos, group, newColor, iconId, visible, createdAt, death, shortName);
	}

	public Waypoint withIcon(String newIconId) {
		return new Waypoint(id, name, pos, group, color, Objects.requireNonNull(newIconId, "iconId"),
				visible, createdAt, death, shortName);
	}

	public Waypoint withVisible(boolean newVisible) {
		return new Waypoint(id, name, pos, group, color, iconId, newVisible, createdAt, death, shortName);
	}

	public Waypoint withShortName(String newShortName) {
		return new Waypoint(id, name, pos, group, color, iconId, visible, createdAt, death, newShortName);
	}
}
