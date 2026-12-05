package sinanmap.common.map;

public final class SurfaceShading {

	public static final double PER_BLOCK = 0.030;

	public static final double MIN_HEIGHT_FACTOR = 0.63;

	public static final double MAX_HEIGHT_FACTOR = 1.09;

	public static final int MAX_LIGHT = 15;

	public static final double MIN_LIGHT_FACTOR = 0.30;

	public static final double SLOPE_STRENGTH = 0.26;

	public static final double MIN_SLOPE_FACTOR = 0.52;

	public static final double MAX_SLOPE_FACTOR = 1.07;

	public static final double WATER_RELIEF = 0.45;

	public static final double MIN_TOTAL_FACTOR = 0.10;

	public static final double EMISSIVE_RELIEF_MIN = 0.88;

	public static final double EMISSIVE_RELIEF_MAX = 1.08;

	public static final double MAX_TOTAL_FACTOR = 1.19;

	private SurfaceShading() {
	}

	public static int shade(int rgb, int height, int referenceY, int light, int westHeight, int northHeight) {
		return scale(rgb, totalFactor(height, referenceY, light, westHeight, northHeight));
	}

	public static double totalFactor(int height, int referenceY, int light, int westHeight, int northHeight) {
		return totalFactor(height, referenceY, light, westHeight, northHeight, false);
	}

	public static double totalFactor(int height, int referenceY, int light,
			int westHeight, int northHeight, boolean flatSheet) {
		if (flatSheet) {
			double terrain = heightFactor(height, referenceY) * slopeFactor(height, westHeight, northHeight);
			double relief = 1.0 + (terrain - 1.0) * WATER_RELIEF;
			return Math.clamp(lightFactor(light) * relief, MIN_TOTAL_FACTOR, MAX_TOTAL_FACTOR);
		}
		double factor = heightFactor(height, referenceY) * lightFactor(light)
				* slopeFactor(height, westHeight, northHeight);
		return Math.clamp(factor, MIN_TOTAL_FACTOR, MAX_TOTAL_FACTOR);
	}

	public static final int CEILING_CAVE_BAND = 30;

	public static int shade(int rgb, double factor) {
		return scale(rgb, Math.clamp(factor, MIN_TOTAL_FACTOR, MAX_TOTAL_FACTOR));
	}

	public static double totalFactorCeiling(int height, int light, int westHeight, int northHeight) {
		double factor = heightFactorCeiling(height) * lightFactor(light)
				* slopeFactor(height, westHeight, northHeight);
		return Math.clamp(factor, MIN_TOTAL_FACTOR, MAX_TOTAL_FACTOR);
	}

	public static double reliefFactor(int height, int referenceY, int westHeight, int northHeight) {
		double factor = heightFactor(height, referenceY) * slopeFactor(height, westHeight, northHeight);
		return Math.clamp(factor, EMISSIVE_RELIEF_MIN, EMISSIVE_RELIEF_MAX);
	}

	public static void smoothLight(int[] light, int[] out, int size) {
		int[] source = light == out ? light.clone() : light;
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int total = 0;
				for (int dz = -1; dz <= 1; dz++) {
					int nz = Math.clamp(z + dz, 0, size - 1);
					for (int dx = -1; dx <= 1; dx++) {
						int nx = Math.clamp(x + dx, 0, size - 1);
						int weight = dx == 0 && dz == 0 ? 4 : (dx == 0 || dz == 0 ? 2 : 1);
						total += source[nz * size + nx] * weight;
					}
				}
				out[z * size + x] = (total + 8) / 16;
			}
		}
	}

	public static double heightFactor(int height, int referenceY) {
		return Math.clamp(1.0 + (height - referenceY) * PER_BLOCK, MIN_HEIGHT_FACTOR, MAX_HEIGHT_FACTOR);
	}

	public static final int CEILING_REFERENCE_Y = 64;

	public static final double CEILING_PER_BLOCK = 0.0065;
	public static final double CEILING_MIN_HEIGHT_FACTOR = 0.55;
	public static final double CEILING_MAX_HEIGHT_FACTOR = 1.12;

	public static double heightFactorCeiling(int height) {
		return Math.clamp(1.0 + (height - CEILING_REFERENCE_Y) * CEILING_PER_BLOCK,
				CEILING_MIN_HEIGHT_FACTOR, CEILING_MAX_HEIGHT_FACTOR);
	}

	public static double lightFactor(int light) {
		double normalized = Math.clamp(light, 0, MAX_LIGHT) / (double) MAX_LIGHT;
		return MIN_LIGHT_FACTOR + (1.0 - MIN_LIGHT_FACTOR) * normalized;
	}

	public static double slopeFactor(int height, int westHeight, int northHeight) {
		int facingEast = height - westHeight;
		int facingSouth = height - northHeight;
		return Math.clamp(1.0 + (facingEast + facingSouth) * SLOPE_STRENGTH,
				MIN_SLOPE_FACTOR, MAX_SLOPE_FACTOR);
	}

	static int scale(int rgb, double factor) {
		int r = clampChannel((int) Math.round(((rgb >> 16) & 0xFF) * factor));
		int g = clampChannel((int) Math.round(((rgb >> 8) & 0xFF) * factor));
		int b = clampChannel((int) Math.round((rgb & 0xFF) * factor));
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	private static int clampChannel(int value) {
		return Math.clamp(value, 0, 255);
	}
}
