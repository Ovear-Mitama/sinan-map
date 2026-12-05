package sinanmap.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

public final class ColorPicker {

	private static final int SV_WIDTH = 122;
	private static final int SV_HEIGHT = 66;

	private static final int HUE_HEIGHT = 12;
	private static final int SV_GAP = 4;

	private static final int PANEL_PAD = 6;
	private static final int PANEL_BORDER_WIDTH = 2;

	private static final int PANEL_BORDER = 0x90000000;

	private static final int MARKER_ARM = 2;

	private static final int MARKER_BODY = 0xFFFFFFFF;

	private static final int MARKER_OUTLINE = 0x80101014;

	public static final int DRAG_NONE = 0;
	public static final int DRAG_SV = 1;
	public static final int DRAG_HUE = 2;

	private boolean open;
	private int drag = DRAG_NONE;

	private float hue;
	private float saturation = 1.0F;
	private float brightness = 1.0F;
	private int color = 0xFFFFFFFF;

	private int left;
	private int top;

	public int width() {
		return PANEL_PAD * 2 + SV_WIDTH;
	}

	public int height() {
		return PANEL_PAD * 2 + SV_HEIGHT + SV_GAP + HUE_HEIGHT;
	}

	public void setPosition(int left, int top) {
		this.left = left;
		this.top = top;
	}

	public boolean isOpen() {
		return open;
	}

	public void open() {
		open = true;
	}

	public void close() {
		open = false;
		drag = DRAG_NONE;
	}

	public int dragKind() {
		return drag;
	}

	public int color() {
		return color;
	}

	public void setColor(int argb) {
		this.color = 0xFF000000 | argb & 0xFFFFFF;
		int red = color >> 16 & 0xFF;
		int green = color >> 8 & 0xFF;
		int blue = color & 0xFF;
		int max = Math.max(red, Math.max(green, blue));
		int min = Math.min(red, Math.min(green, blue));
		int range = max - min;
		brightness = max / 255.0F;
		saturation = max == 0 ? 0.0F : range / (float) max;
		if (range == 0) {
			hue = 0.0F;
			return;
		}
		float r = (max - red) / (float) range;
		float g = (max - green) / (float) range;
		float b = (max - blue) / (float) range;
		if (red == max) {
			hue = b - g;
		} else if (green == max) {
			hue = 2.0F + r - b;
		} else {
			hue = 4.0F + g - r;
		}
		hue /= 6.0F;
		if (hue < 0.0F) {
			hue += 1.0F;
		}
	}

	public boolean contains(double mouseX, double mouseY) {
		return open && inside(mouseX, mouseY, left - PANEL_BORDER_WIDTH, top - PANEL_BORDER_WIDTH,
				width() + PANEL_BORDER_WIDTH * 2, height() + PANEL_BORDER_WIDTH * 2);
	}

	public int hoverKind(double mouseX, double mouseY) {
		if (!open) {
			return DRAG_NONE;
		}
		if (inside(mouseX, mouseY, svLeft(), svTop(), SV_WIDTH, SV_HEIGHT)) {
			return DRAG_SV;
		}
		return inside(mouseX, mouseY, svLeft(), hueTop(), SV_WIDTH, HUE_HEIGHT) ? DRAG_HUE : DRAG_NONE;
	}

	public boolean mouseClicked(double mouseX, double mouseY) {
		if (!open) {
			return false;
		}
		if (inside(mouseX, mouseY, svLeft(), svTop(), SV_WIDTH, SV_HEIGHT)) {
			drag = DRAG_SV;
			pickFromSv(mouseX, mouseY);
			return true;
		}
		if (inside(mouseX, mouseY, svLeft(), hueTop(), SV_WIDTH, HUE_HEIGHT)) {
			drag = DRAG_HUE;
			pickFromHue(mouseX);
			return true;
		}
		return false;
	}

	public void mouseDragged(double mouseX, double mouseY) {
		if (drag == DRAG_SV) {
			pickFromSv(mouseX, mouseY);
		} else if (drag == DRAG_HUE) {
			pickFromHue(mouseX);
		}
	}

	public void mouseReleased() {
		drag = DRAG_NONE;
	}

	public void render(GuiGraphicsExtractor graphics) {
		if (!open) {
			return;
		}
		graphics.fill(left - PANEL_BORDER_WIDTH, top - PANEL_BORDER_WIDTH,
				left + width() + PANEL_BORDER_WIDTH, top + height() + PANEL_BORDER_WIDTH,
				0xF0101014);
		graphics.fill(left - PANEL_BORDER_WIDTH, top + height() + PANEL_BORDER_WIDTH - 1,
				left + width() + PANEL_BORDER_WIDTH, top + height() + PANEL_BORDER_WIDTH,
				0x60FFFFFF);

		int svLeft = svLeft();
		int svTop = svTop();
		drawSvSquare(graphics, svLeft, svTop);
		drawHueBar(graphics, svLeft, hueTop());
		marker(graphics, svLeft + Math.round(saturation * (SV_WIDTH - 1)),
				svTop + Math.round((1.0F - brightness) * (SV_HEIGHT - 1)));
		hueMarker(graphics, svLeft + Math.round(hue * (SV_WIDTH - 1)), hueTop());
	}

	private int svLeft() {
		return left + PANEL_PAD;
	}

	private int svTop() {
		return top + PANEL_PAD;
	}

	private int hueTop() {
		return svTop() + SV_HEIGHT + SV_GAP;
	}

	private void drawSvSquare(GuiGraphicsExtractor graphics, int left, int top) {
		float hue = effectiveHue();
		for (int x = 0; x < SV_WIDTH; x++) {
			float sat = x / (float) (SV_WIDTH - 1);
			graphics.fillGradient(left + x, top, left + x + 1, top + SV_HEIGHT,
					hsvAt(hue, sat, 1.0F), hsvAt(hue, sat, 0.0F));
		}
		frame(graphics, left, top, SV_WIDTH, SV_HEIGHT);
	}

	private float effectiveHue() {
		return hue >= 1.0F ? 0.0F : hue;
	}

	private void drawHueBar(GuiGraphicsExtractor graphics, int left, int top) {
		for (int x = 0; x < SV_WIDTH; x++) {
			graphics.fill(left + x, top, left + x + 1, top + HUE_HEIGHT,
					hueColor(x / (float) (SV_WIDTH - 1)));
		}
		frame(graphics, left, top, SV_WIDTH, HUE_HEIGHT);
	}

	private static int hueColor(float hue) {
		return hsvAt(hue >= 1.0F ? 0.0F : hue, 1.0F, 1.0F);
	}

	private static void frame(GuiGraphicsExtractor graphics, int left, int top, int width, int height) {
		graphics.fill(left - 1, top - 1, left + width + 1, top, PANEL_BORDER);
		graphics.fill(left - 1, top + height, left + width + 1, top + height + 1, PANEL_BORDER);
		graphics.fill(left - 1, top, left, top + height, PANEL_BORDER);
		graphics.fill(left + width, top, left + width + 1, top + height, PANEL_BORDER);
	}

	private static void marker(GuiGraphicsExtractor graphics, int x, int y) {
		int arm = MARKER_ARM;
		int radius = arm + 1;
		int size = radius * 2 + 1;
		boolean[] body = new boolean[size * size];
		boolean[] outline = new boolean[size * size];
		for (int dx = -arm; dx <= arm; dx++) {
			body[markerIndex(dx, 0, radius)] = true;
		}
		for (int dy = -arm; dy <= arm; dy++) {
			body[markerIndex(0, dy, radius)] = true;
		}
		for (int dx = -arm; dx <= arm; dx++) {
			for (int dy = -arm; dy <= arm; dy++) {
				if (!body[markerIndex(dx, dy, radius)]) {
					continue;
				}
				markOutline(outline, body, dx + 1, dy, radius);
				markOutline(outline, body, dx - 1, dy, radius);
				markOutline(outline, body, dx, dy + 1, radius);
				markOutline(outline, body, dx, dy - 1, radius);
			}
		}
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				int index = markerIndex(dx, dy, radius);
				if (body[index]) {
					graphics.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, MARKER_BODY);
				} else if (outline[index]) {
					graphics.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, MARKER_OUTLINE);
				}
			}
		}
	}

	private static int markerIndex(int dx, int dy, int radius) {
		int size = radius * 2 + 1;
		return (dx + radius) * size + (dy + radius);
	}

	private static void markOutline(boolean[] outline, boolean[] body, int dx, int dy, int radius) {
		int index = markerIndex(dx, dy, radius);
		if (!body[index]) {
			outline[index] = true;
		}
	}

	private static void hueMarker(GuiGraphicsExtractor graphics, int x, int top) {
		graphics.fill(x - 1, top, x + 2, top + HUE_HEIGHT, PANEL_BORDER);
		graphics.fill(x, top, x + 1, top + HUE_HEIGHT, 0xFFFFFFFF);
	}

	private void pickFromSv(double mouseX, double mouseY) {
		saturation = (float) Math.clamp((mouseX - svLeft()) / (SV_WIDTH - 1.0), 0.0, 1.0);
		brightness = (float) Math.clamp(1.0 - (mouseY - svTop()) / (SV_HEIGHT - 1.0), 0.0, 1.0);
		applyColor();
	}

	private void pickFromHue(double mouseX) {
		hue = (float) Math.clamp((mouseX - svLeft()) / (SV_WIDTH - 1.0), 0.0, 1.0);
		applyColor();
	}

	private void applyColor() {
		color = hsvAt(hue >= 1.0F ? 0.0F : hue, saturation, brightness);
	}

	private static int hsvAt(float hue, float saturation, float brightness) {
		return Mth.hsvToArgb(hue, saturation, brightness, 255);
	}

	private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}
}
