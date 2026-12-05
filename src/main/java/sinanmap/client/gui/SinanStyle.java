package sinanmap.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class SinanStyle {

	public static final int BACKGROUND = 0x90101014;

	public static final int BACKGROUND_ACTIVE = 0xC02A2A32;

	public static final int BORDER_IDLE = 0x50000000;

	public static final int BORDER_BUTTON_IDLE = 0x66FFFFFF;

	public static final int BORDER_HOVER = 0x90FFFFFF;

	public static final int BORDER_FOCUS = 0xFFB4B4B4;

	public static final int KNOB = 0xFFB4B4B4;
	public static final int KNOB_ACTIVE = 0xFFFFFFFF;

	public static final int HANDLE_WIDTH = 3;

	public static final int TEXT = 0xFFE6E6E6;
	public static final int TEXT_HINT = 0xFF8A8A8A;
	public static final int TEXT_INACTIVE = 0xFF8A8A8A;

	private SinanStyle() {
	}

	public static void outline(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color) {
		graphics.fill(x, y, x + w, y + 1, color);
		graphics.fill(x, y + h - 1, x + w, y + h, color);
		graphics.fill(x, y + 1, x + 1, y + h - 1, color);
		graphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	public static void drawSlider(GuiGraphicsExtractor graphics, int x, int y, int w, int h,
			double value, boolean active, boolean hovered) {
		drawSlider(graphics, x, y, w, h, value, active, hovered, 1.0F);
	}

	public static void drawSlider(GuiGraphicsExtractor graphics, int x, int y, int w, int h,
			double value, boolean active, boolean hovered, float fade) {
		graphics.fill(x, y, x + w, y + h,
				fade(active && hovered ? BACKGROUND_ACTIVE : BACKGROUND, fade));

		int knobWidth = Math.min(HANDLE_WIDTH, Math.max(2, w - 6));
		int travelLeft = x + 2;
		int travelRight = x + w - 2 - knobWidth;
		int knobX = travelLeft + (int) Math.round(Math.max(0, travelRight - travelLeft) * value);
		int knobColor = !active ? TEXT_INACTIVE : (hovered ? KNOB_ACTIVE : KNOB);
		graphics.fill(knobX, y + 2, knobX + knobWidth, y + h - 2, fade(knobColor, fade));

		outline(graphics, x, y, w, h, fade(hovered ? BORDER_HOVER : BORDER_IDLE, fade));
	}

	public static int fade(int color, float amount) {
		int alpha = Math.round(((color >>> 24) & 0xFF) * Math.clamp(amount, 0.0F, 1.0F));
		return alpha << 24 | color & 0xFFFFFF;
	}
}
