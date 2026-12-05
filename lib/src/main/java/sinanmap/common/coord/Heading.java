package sinanmap.common.coord;

public final class Heading {

	private Heading() {
	}

	public static double forwardX(float playerYawDegrees) {
		return -Math.sin(Math.toRadians(playerYawDegrees));
	}

	public static double forwardZ(float playerYawDegrees) {
		return Math.cos(Math.toRadians(playerYawDegrees));
	}

	public static float followRotation(float playerYawDegrees) {
		if (!Float.isFinite(playerYawDegrees)) {
			throw new IllegalArgumentException("yaw 必须是有限值");
		}
		return 180.0F - playerYawDegrees;
	}

	public static ScreenPoint screenDirection(float rotation, float playerYawDegrees) {
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double forwardX = forwardX(playerYawDegrees);
		double forwardZ = forwardZ(playerYawDegrees);
		return new ScreenPoint(forwardX * cos - forwardZ * sin, forwardX * sin + forwardZ * cos);
	}
}
