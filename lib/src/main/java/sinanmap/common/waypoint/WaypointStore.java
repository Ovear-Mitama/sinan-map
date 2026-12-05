package sinanmap.common.waypoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import sinanmap.common.coord.WorldPos;

public final class WaypointStore {

	private static final String FORMAT_LINE = "sinanmap-waypoints/1";

	private static final char SEPARATOR = '|';
	private static final char ESCAPE = '\\';

	private final List<Waypoint> waypoints = new ArrayList<>();

	private final List<Waypoint> readOnlyView = Collections.unmodifiableList(waypoints);

	private long revision;

	public List<Waypoint> all() {
		return List.copyOf(waypoints);
	}

	public List<Waypoint> view() {
		return readOnlyView;
	}

	public List<Waypoint> inDimension(String dimension) {
		List<Waypoint> result = new ArrayList<>();
		for (Waypoint waypoint : waypoints) {
			if (waypoint.pos().dimension().equals(dimension)) {
				result.add(waypoint);
			}
		}
		return result;
	}

	public int size() {
		return waypoints.size();
	}

	public boolean isEmpty() {
		return waypoints.isEmpty();
	}

	public long revision() {
		return revision;
	}

	public void add(Waypoint waypoint) {
		for (int i = 0; i < waypoints.size(); i++) {
			if (waypoints.get(i).id().equals(waypoint.id())) {
				waypoints.set(i, waypoint);
				revision++;
				return;
			}
		}
		waypoints.add(waypoint);
		revision++;
	}

	public boolean remove(UUID id) {
		for (int i = 0; i < waypoints.size(); i++) {
			if (waypoints.get(i).id().equals(id)) {
				waypoints.remove(i);
				revision++;
				return true;
			}
		}
		return false;
	}

	public void replaceAll(List<Waypoint> loaded) {
		waypoints.clear();
		waypoints.addAll(loaded);
		revision++;
	}

	public Waypoint nearest(String dimension, double x, double z, double maxDistance) {
		Waypoint best = null;
		double bestDistance = maxDistance * maxDistance;
		for (Waypoint waypoint : waypoints) {
			if (!waypoint.pos().dimension().equals(dimension)) {
				continue;
			}
			double dx = waypoint.pos().x() - x;
			double dz = waypoint.pos().z() - z;
			double distance = dx * dx + dz * dz;
			if (distance <= bestDistance) {
				bestDistance = distance;
				best = waypoint;
			}
		}
		return best;
	}

	public static String serialize(List<Waypoint> source) {
		StringBuilder builder = new StringBuilder();
		builder.append(FORMAT_LINE).append('\n');
		for (Waypoint waypoint : source) {
			builder.append(waypoint.id()).append(SEPARATOR)
					.append(escape(waypoint.name())).append(SEPARATOR)
					.append(waypoint.pos().dimension()).append(SEPARATOR)
					.append(waypoint.pos().x()).append(SEPARATOR)
					.append(waypoint.pos().y()).append(SEPARATOR)
					.append(waypoint.pos().z()).append(SEPARATOR)
					.append(escape(waypoint.group())).append(SEPARATOR)
					.append(waypoint.color()).append(SEPARATOR)
					.append(waypoint.visible() ? '1' : '0').append(SEPARATOR)
					.append(waypoint.createdAt()).append(SEPARATOR)
					.append(waypoint.death() ? '1' : '0').append(SEPARATOR)
					.append(escape(waypoint.shortName()))
					.append('\n');
		}
		return builder.toString();
	}

	public static List<Waypoint> parse(String text) {
		List<Waypoint> result = new ArrayList<>();
		if (text == null || text.isEmpty()) {
			return result;
		}
		for (String rawLine : text.split("\n")) {
			String line = rawLine.strip();
			if (line.isEmpty() || line.startsWith("#") || line.startsWith("sinanmap-waypoints/")) {
				continue;
			}
			Waypoint parsed = parseLine(line);
			if (parsed != null) {
				result.add(parsed);
			}
		}
		return result;
	}

	private static Waypoint parseLine(String line) {
		List<String> fields = split(line);
		if (fields.size() < 6) {
			return null;
		}
		try {
			UUID id = UUID.fromString(fields.get(0));
			String name = unescape(fields.get(1));
			String dimension = fields.get(2);
			double x = Double.parseDouble(fields.get(3));
			double y = Double.parseDouble(fields.get(4));
			double z = Double.parseDouble(fields.get(5));
			String group = fields.size() > 6 ? groupOf(unescape(fields.get(6))) : Waypoint.DEFAULT_GROUP;
			int color = fields.size() > 7 ? (int) Long.parseLong(fields.get(7)) : Waypoint.DEFAULT_COLOR;
			boolean visible = fields.size() <= 8 || !"0".equals(fields.get(8));
			long createdAt = fields.size() > 9 ? Long.parseLong(fields.get(9)) : 0L;
			boolean death = fields.size() > 10 && "1".equals(fields.get(10));
			String shortName = fields.size() > 11 ? unescape(fields.get(11)) : "";
			if (name.isBlank()) {
				return null;
			}
			return new Waypoint(id, name, new WorldPos(dimension, x, y, z), group, color, "",
					visible, createdAt, death, shortName);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String groupOf(String raw) {
		return switch (raw) {
			case "HOME" -> "家";
			case "VILLAGE" -> "村庄";
			case "MINING" -> "矿点";
			case "PORTAL" -> "传送门";
			case "DEATH" -> "死亡点";
			case "OTHER", "DEFAULT" -> Waypoint.DEFAULT_GROUP;
			default -> raw;
		};
	}

	private static List<String> split(String line) {
		List<String> fields = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean escaped = false;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (escaped) {
				current.append(ESCAPE).append(c);
				escaped = false;
			} else if (c == ESCAPE) {
				escaped = true;
			} else if (c == SEPARATOR) {
				fields.add(current.toString());
				current.setLength(0);
			} else {
				current.append(c);
			}
		}
		if (escaped) {
			current.append(ESCAPE);
		}
		fields.add(current.toString());
		return fields;
	}

	private static String escape(String name) {
		StringBuilder builder = new StringBuilder(name.length() + 8);
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			switch (c) {
				case SEPARATOR -> builder.append(ESCAPE).append('p');
				case ESCAPE -> builder.append(ESCAPE).append(ESCAPE);
				case '\n' -> builder.append(ESCAPE).append('n');
				case '\r' -> builder.append(ESCAPE).append('r');
				default -> builder.append(c);
			}
		}
		return builder.toString();
	}

	private static String unescape(String value) {
		StringBuilder builder = new StringBuilder(value.length());
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c != ESCAPE || i + 1 >= value.length()) {
				builder.append(c);
				continue;
			}
			char next = value.charAt(++i);
			switch (next) {
				case 'p' -> builder.append(SEPARATOR);
				case ESCAPE -> builder.append(ESCAPE);
				case 'n' -> builder.append('\n');
				case 'r' -> builder.append('\r');
				default -> builder.append(ESCAPE).append(next);
			}
		}
		return builder.toString();
	}
}
