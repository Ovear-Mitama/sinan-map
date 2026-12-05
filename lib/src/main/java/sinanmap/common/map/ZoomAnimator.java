package sinanmap.common.map;

public final class ZoomAnimator {

	private static final double TIME_CONSTANT_MILLIS = 45.0;

	private static final double SLOW_TIME_CONSTANT_MILLIS = 190.0;

	private static final double SNAP_TOLERANCE = 0.0015;

	public static final double MAX_STEP_MILLIS = 40.0;

	private double current;
	private double target;
	private double timeConstantMillis = TIME_CONSTANT_MILLIS;

	public ZoomAnimator(double initial) {
		this.current = initial;
		this.target = initial;
	}

	public void setSlow(boolean slow) {
		this.timeConstantMillis = slow ? SLOW_TIME_CONSTANT_MILLIS : TIME_CONSTANT_MILLIS;
	}

	public double current() {
		return current;
	}

	public double target() {
		return target;
	}

	public void setTarget(double value) {
		this.target = value;
	}

	public void snapTo(double value) {
		this.current = value;
		this.target = value;
	}

	public void snapCurrent(double value) {
		this.current = value;
	}

	public boolean update(double deltaMillis) {
		double difference = target - current;
		double tolerance = Math.max(1.0e-6, Math.abs(target) * SNAP_TOLERANCE);
		if (Math.abs(difference) <= tolerance) {
			current = target;
			return false;
		}
		double factor = 1.0 - Math.exp(-Math.clamp(deltaMillis, 0.0, MAX_STEP_MILLIS) / timeConstantMillis);
		current += difference * factor;
		return true;
	}

	public boolean isAnimating() {
		return current != target;
	}
}
