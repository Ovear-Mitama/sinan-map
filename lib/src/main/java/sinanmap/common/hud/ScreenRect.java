package sinanmap.common.hud;

public record ScreenRect(int x, int y, int width, int height) {

	public int right() {
		return x + width;
	}

	public int bottom() {
		return y + height;
	}

	public boolean contains(int px, int py) {
		return px >= x && px < right() && py >= y && py < bottom();
	}
}
