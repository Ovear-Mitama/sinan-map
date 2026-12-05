package sinanmap.common.hud;

public final class MinimapLayout {

	public static final int DEFAULT_MARGIN = 4;

	private MinimapLayout() {
	}

	public static ScreenRect compute(ScreenAnchor anchor, int offsetX, int offsetY,
			int width, int height, int screenWidth, int screenHeight) {
		return compute(anchor, offsetX, offsetY, width, height, screenWidth, screenHeight, DEFAULT_MARGIN);
	}

	public static ScreenRect compute(ScreenAnchor anchor, int offsetX, int offsetY,
			int width, int height, int screenWidth, int screenHeight, int margin) {
		if (screenWidth <= 0 || screenHeight <= 0) {
			return new ScreenRect(0, 0, 1, 1);
		}

		int w = Math.clamp(width, 1, screenWidth);
		int h = Math.clamp(height, 1, screenHeight);

		int x = anchor.isRight()
				? screenWidth - margin - offsetX - w
				: margin + offsetX;
		int y = anchor.isBottom()
				? screenHeight - margin - offsetY - h
				: margin + offsetY;

		return new ScreenRect(
				Math.clamp(x, 0, Math.max(0, screenWidth - w)),
				Math.clamp(y, 0, Math.max(0, screenHeight - h)),
				w,
				h);
	}
}
