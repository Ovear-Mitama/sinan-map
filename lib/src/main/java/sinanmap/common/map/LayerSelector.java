package sinanmap.common.map;

public final class LayerSelector {

	public static final int SURFACE = Integer.MIN_VALUE;

	public static final int CAVE_STEP = 16;

	public static final int STORAGE_STEP = 16;

	public static int storageLayer(int layer) {
		return isCave(layer) ? Math.floorDiv(layer, STORAGE_STEP) * STORAGE_STEP : SURFACE;
	}

	public static final int CAVE_LOOK_UP = 4;

	public static final int ACTIVATION_DEPTH = 3;

	public static final int CAVE_TOLERANCE = 4;

	public static final int CAVE_SCAN_DEPTH = 24;

	private LayerSelector() {
	}

	public static int caveStart(int playerBlockY) {
		return playerBlockY + CAVE_LOOK_UP;
	}

	public static int resolve(LayerMode mode, double playerY, int surfaceHeight, int caveTop) {
		return switch (mode) {
			case SURFACE -> SURFACE;
			case CAVE -> caveTop;
			case AUTO -> playerY < surfaceHeight - ACTIVATION_DEPTH ? caveTop : SURFACE;
		};
	}

	public static final int DISPLAY_DEADBAND = 1;

	public static final long DISPLAY_HOLD_NANOS = 200_000_000L;

	public static final class CaveDisplayFilter {

		private boolean pending;
		private int pendingSign;
		private long pendingSinceNanos;

		public int settle(int current, int candidate, long nowNanos) {
			int diff = candidate - current;
			if (Math.abs(diff) < DISPLAY_DEADBAND) {
				clear();
				return current;
			}
			int sign = diff > 0 ? 1 : -1;
			if (!pending || sign != pendingSign) {
				pending = true;
				pendingSign = sign;
				pendingSinceNanos = nowNanos;
				return current;
			}
			if (nowNanos - pendingSinceNanos < DISPLAY_HOLD_NANOS) {
				return current;
			}
			clear();
			return candidate;
		}

		public void reset() {
			clear();
		}

		private void clear() {
			pending = false;
			pendingSign = 0;
			pendingSinceNanos = 0L;
		}
	}

	public static int cacheLayer(int layer) {
		return isCave(layer) ? quantize(layer) : SURFACE;
	}

	public static int quantize(int layerY) {
		return Math.floorDiv(layerY, CAVE_STEP) * CAVE_STEP;
	}

	public static boolean isCave(int layer) {
		return layer != SURFACE;
	}

	public static boolean isSameKind(int first, int second) {
		return isCave(first) == isCave(second);
	}

	public static boolean isDeeper(int from, int to) {
		if (from == to) {
			return false;
		}
		return depthOf(to) < depthOf(from);
	}

	private static long depthOf(int layer) {
		return layer == SURFACE ? Long.MAX_VALUE : layer;
	}
}
