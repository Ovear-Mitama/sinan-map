package sinanmap.client.waypoint;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import org.joml.Matrix3x2fStack;

import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.waypoint.Waypoint;

public final class WaypointRenderer {

	private static final String[] DEATH_ICON_MASK = {
			".#####.",
			"#######",
			"##.#.##",
			"##.#.##",
			"#######",
			".#####.",
			".#.#.#.",
	};

	private static final int DEATH_ICON_SIZE = DEATH_ICON_MASK.length;

	private static final int ARROW_HEIGHT = 5;

	private static final float MARKER_SCALE = 0.68F;

	private static final float WORLD_MAP_SCALE = 0.75F;

	private static final int PAD_X = 2;
	private static final int PAD_Y = 1;

	private static final String ELLIPSIS = "…";

	private static final int WORLD_MAP_MAX_LABEL_PIXELS = 96;
	private static final int WORLD_MAP_MAX_TEXT_WIDTH = Math.max(1,
			Math.round(WORLD_MAP_MAX_LABEL_PIXELS / (WORLD_MAP_SCALE * MARKER_SCALE)) - PAD_X * 2);

	private static final int TEXT_COLOR_DARK = 0x0A0A0A;
	private static final int TEXT_COLOR_LIGHT = 0xFFFFFF;

	private static final int DARK_TEXT_LUMINANCE = 140;

	private static final int OUTLINE_DARK = 0x14141A;

	private static final int NO_OUTLINE = 0;

	private static final int TEXT_ALPHA = 0xF0;

	private static final float BACKGROUND_DARKEN = 0.28F;
	private static final int BACKGROUND_ALPHA = 0xFF;

	private static final int ARROW_FILL_ALPHA = 0xF0;
	private static final int ARROW_OUTLINE_ALPHA = 0xE0;

	private static final long EXPAND_NANOS = 150_000_000L;

	private static final double HIT_MARGIN = 1.0;

	private static final double HIT_HYSTERESIS = 3.0;

	public static final float MINIMAP_SCALE = 0.6F;

	public static final int MAX_WORLD_MAP_MARKERS = 200;

	private static final int MAX_CACHED_STATES = 512;

	private static final Map<UUID, State> STATES = new HashMap<>();

	private static final class State {
		private String name = "";
		private String initial = "?";
		private float progress;
		private long lastNanos;
	}

	private WaypointRenderer() {
	}

	public static void drawOnWorldMap(GuiGraphicsExtractor graphics, Font font,
			double screenX, double screenY, Waypoint waypoint, boolean expanded,
			MinimapSettings settings) {
		float progress = advance(waypoint, expanded);
		drawMarker(graphics, font, screenX, screenY, waypoint, progress, WORLD_MAP_SCALE, true,
				WORLD_MAP_MAX_TEXT_WIDTH, (float) settings.mapWaypointOpacity());
	}

	public static void drawOnMinimap(GuiGraphicsExtractor graphics, Font font,
			double screenX, double screenY, Waypoint waypoint, MinimapSettings settings) {
		drawMarker(graphics, font, screenX, screenY, waypoint, 0.0F, MINIMAP_SCALE, false, 0,
				(float) settings.mapWaypointOpacity());
	}


	private static final int HUD_BACKGROUND_ALPHA = 0x88;

	private static final int HUD_TEXT_COLOR = 0xFFFFFF;
	private static final int HUD_OUTLINE_COLOR = 0x14141A;

	private static final int HUD_POINT_GAP = 2;

	private static final long HUD_EXPAND_NANOS = 150_000_000L;

	private static final Map<UUID, HudState> HUD_STATES = new HashMap<>();

	private static final class HudState {
		private float progress;
		private long lastNanos;
		private String distanceText = "";
		private int distanceMeters = Integer.MIN_VALUE;
	}

	public static void drawOnHud(GuiGraphicsExtractor graphics, Font font,
			double screenX, double screenY, Waypoint waypoint, boolean lookedAt, double meters,
			MinimapSettings settings) {
		HudState state = hudState(waypoint);
		boolean nearName = settings.nearShowFullName() > 0 && meters <= settings.nearShowFullName();
		float progress = advanceHud(state, lookedAt || nearName);
		updateDistance(state, meters, settings.kilometerThreshold());

		boolean nearDistance = settings.nearHideDistance() > 0 && meters <= settings.nearHideDistance();
		boolean showDistance = settings.waypointHudDistance() && !nearDistance && lookedAt;
		float scale = (float) settings.effectiveHudScale();
		float opacity = (float) settings.hudWaypointOpacity();
		String name = waypoint.name();
		String initial = initial(waypoint);
		String distance = showDistance ? state.distanceText : "";
		int lineHeight = font.lineHeight;

		int collapsedWidth = (waypoint.death() ? DEATH_ICON_SIZE : font.width(initial)) + PAD_X * 2;
		int expandedWidth = Math.max(font.width(name), font.width(distance)) + PAD_X * 2;
		int boxWidth = Math.round(collapsedWidth + (expandedWidth - collapsedWidth) * progress);
		int collapsedHeight = lineHeight + PAD_Y * 2;
		int expandedHeight = (showDistance ? lineHeight * 2 : lineHeight) + PAD_Y * 2;
		int boxHeight = Math.round(collapsedHeight + (expandedHeight - collapsedHeight) * progress);

		int boxTop = -HUD_POINT_GAP - collapsedHeight;
		int boxBottom = boxTop + boxHeight;
		int boxLeft = -(boxWidth / 2);
		int contentY = boxTop + PAD_Y;
		int initialX = centeredTextX(font.width(initial));
		int nameX = centeredTextX(font.width(name));
		int distanceX = centeredTextX(font.width(distance));

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) screenX, (float) screenY);
		pose.scale(scale, scale);

		graphics.fill(boxLeft, boxTop, boxLeft + boxWidth, boxBottom,
				withAlpha(waypoint.color(), Math.round(HUD_BACKGROUND_ALPHA * opacity)));

		if (progress < 1.0F) {
			int alpha = Math.round(TEXT_ALPHA * (1.0F - progress) * opacity);
			if (waypoint.death()) {
				drawDeathIcon(graphics, centeredTextX(DEATH_ICON_SIZE), deathIconY(contentY, font),
						withAlpha(HUD_TEXT_COLOR, alpha), withAlpha(HUD_OUTLINE_COLOR, alpha));
			} else {
				drawOutlinedText(graphics, font, initial, initialX, contentY,
						alpha, HUD_TEXT_COLOR, HUD_OUTLINE_COLOR);
			}
		}
		if (progress > 0.0F) {
			int alpha = Math.round(TEXT_ALPHA * progress * opacity);
			drawOutlinedText(graphics, font, name, nameX, contentY,
					alpha, HUD_TEXT_COLOR, HUD_OUTLINE_COLOR);
			if (showDistance) {
				drawOutlinedText(graphics, font, distance, distanceX, contentY + lineHeight,
						alpha, HUD_TEXT_COLOR, HUD_OUTLINE_COLOR);
			}
		}
		pose.popMatrix();
	}

	private static float advanceHud(HudState state, boolean lookedAt) {
		long now = System.nanoTime();
		if (state.lastNanos == 0L) {
			state.lastNanos = now;
		}
		float delta = (now - state.lastNanos) / (float) HUD_EXPAND_NANOS;
		state.lastNanos = now;
		float target = lookedAt ? 1.0F : 0.0F;
		if (state.progress < target) {
			state.progress = Math.min(target, state.progress + delta);
		} else if (state.progress > target) {
			state.progress = Math.max(target, state.progress - delta);
		}
		return state.progress;
	}

	private static void updateDistance(HudState state, double meters, int threshold) {
		int rounded = (int) Math.round(meters);
		if (rounded != state.distanceMeters) {
			state.distanceMeters = rounded;
			state.distanceText = distanceText(rounded, threshold);
		}
	}

	private static String distanceText(int meters, int threshold) {
		if (meters < threshold) {
			return meters + "m";
		}
		String text = "%.1f".formatted(meters / 1000.0);
		if (text.endsWith(".0")) {
			text = text.substring(0, text.length() - 2);
		}
		return text + "km";
	}

	private static HudState hudState(Waypoint waypoint) {
		HudState state = HUD_STATES.get(waypoint.id());
		if (state == null) {
			if (HUD_STATES.size() >= MAX_CACHED_STATES) {
				HUD_STATES.clear();
			}
			state = new HudState();
			HUD_STATES.put(waypoint.id(), state);
		}
		return state;
	}

	public static boolean hit(Font font, double screenX, double screenY, Waypoint waypoint,
			double mouseX, double mouseY) {
		return hitBox(font, screenX, screenY, waypoint, mouseX, mouseY, HIT_MARGIN);
	}

	public static boolean stickyHit(Font font, double screenX, double screenY, Waypoint waypoint,
			double mouseX, double mouseY) {
		return hitBox(font, screenX, screenY, waypoint, mouseX, mouseY, HIT_MARGIN + HIT_HYSTERESIS);
	}

	private static boolean hitBox(Font font, double screenX, double screenY, Waypoint waypoint,
			double mouseX, double mouseY, double margin) {
		double half = labelWidth(font, waypoint, true, WORLD_MAP_MAX_TEXT_WIDTH)
				* MARKER_SCALE * WORLD_MAP_SCALE * HIT_WIDTH_FACTOR / 2.0 + margin;
		double top = screenY - markerHeight(font) * WORLD_MAP_SCALE - margin;
		double bottom = screenY + HIT_BOTTOM_GRAB + margin;
		return mouseX >= screenX - half && mouseX <= screenX + half
				&& mouseY >= top && mouseY <= bottom;
	}

	private static final double HIT_WIDTH_FACTOR = 0.72;

	private static final double HIT_BOTTOM_GRAB = 0.0;

	static int markerWidth(Font font, Waypoint waypoint) {
		return Math.round(labelWidth(font, waypoint, false) * MARKER_SCALE);
	}

	static int markerHeight(Font font) {
		return Math.round((ARROW_HEIGHT + labelHeight(font)) * MARKER_SCALE);
	}

	private static void drawMarker(GuiGraphicsExtractor graphics, Font font,
			double screenX, double screenY, Waypoint waypoint, float progress,
			float scale, boolean pinned, int maxTextWidth, float opacity) {
		int color = waypoint.color();
		boolean death = waypoint.death();
		String name = waypoint.name();
		String initial = initial(waypoint);
		String expandedName = truncatedName(font, name, maxTextWidth);

		int collapsedWidth = labelWidth(font, waypoint, false, 0);
		int expandedWidth = labelWidth(font, waypoint, true, maxTextWidth);
		int labelWidth = (Math.round(collapsedWidth + (expandedWidth - collapsedWidth) * progress)) | 1;
		int labelHeight = labelHeight(font);

		int labelBottom = pinned ? -ARROW_HEIGHT : labelHeight / 2;
		int labelTop = labelBottom - labelHeight;
		int boxLeft = -(labelWidth / 2);

		float darken = 1.0F - (1.0F - BACKGROUND_DARKEN) * Math.clamp(progress, 0.0F, 1.0F);
		int background = scaleColor(color, darken);
		boolean darkText = luminance(background) >= DARK_TEXT_LUMINANCE;
		int textColor = darkText ? TEXT_COLOR_DARK : TEXT_COLOR_LIGHT;
		int outlineColor = darkText ? NO_OUTLINE : OUTLINE_DARK;

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) screenX, (float) screenY);
		pose.scale(scale * MARKER_SCALE, scale * MARKER_SCALE);

		if (pinned) {
			drawArrowHead(graphics, labelBottom, color, opacity);
		}

		graphics.fill(boxLeft, labelTop, boxLeft + labelWidth, labelBottom,
				withAlpha(background, Math.round(BACKGROUND_ALPHA * opacity)));

		int contentY = labelTop + PAD_Y;
		if (progress < 1.0F) {
			int alpha = Math.round(TEXT_ALPHA * (1.0F - progress) * opacity);
			if (death) {
				drawDeathIcon(graphics, centeredTextX(DEATH_ICON_SIZE), deathIconY(contentY, font),
						withAlpha(textColor, alpha), 0);
			} else {
				drawOutlinedText(graphics, font, initial,
						centeredTextX(font.width(initial)), contentY, alpha, textColor, outlineColor);
			}
		}
		if (progress > 0.0F) {
			int alpha = Math.round(TEXT_ALPHA * progress * opacity);
			drawOutlinedText(graphics, font, expandedName,
					centeredTextX(font.width(expandedName)), contentY,
					alpha, textColor, outlineColor);
			graphics.fill(boxLeft, labelBottom - 1, boxLeft + labelWidth, labelBottom,
					withAlpha(color, Math.round(alpha * opacity)));
		}
		pose.popMatrix();
	}

	private static int centeredTextX(int contentWidth) {
		return Math.round(0.5F - (contentWidth + 1) / 2.0F);
	}

	private static void drawOutlinedText(GuiGraphicsExtractor graphics, Font font, String text,
			int x, int y, int alpha, int textColor, int outlineColor) {
		graphics.text(font, text, x, y, withAlpha(textColor, alpha), outlineColor != NO_OUTLINE);
	}

	private static void drawArrowHead(GuiGraphicsExtractor graphics, int labelBottom, int color,
			float opacity) {
		int outline = withAlpha(OUTLINE_DARK, Math.round(ARROW_OUTLINE_ALPHA * opacity));
		int fill = withAlpha(color, Math.round(ARROW_FILL_ALPHA * opacity));
		for (int r = 0; r <= ARROW_HEIGHT; r++) {
			int half = ARROW_HEIGHT - r;
			int y = labelBottom + r;
			graphics.fill(-half, y, half + 1, y + 1, outline);
			if (half > 0) {
				graphics.fill(-half + 1, y, half, y + 1, fill);
			}
		}
	}

	private static void drawDeathIcon(GuiGraphicsExtractor graphics, int x, int y,
			int color, int outlineColor) {
		if (outlineColor != 0) {
			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					if (dx != 0 || dy != 0) {
						drawDeathMask(graphics, x + dx, y + dy, outlineColor);
					}
				}
			}
		}
		drawDeathMask(graphics, x, y, color);
	}

	private static void drawDeathMask(GuiGraphicsExtractor graphics, int x, int y, int color) {
		for (int row = 0; row < DEATH_ICON_MASK.length; row++) {
			String line = DEATH_ICON_MASK[row];
			int col = 0;
			while (col < line.length()) {
				if (line.charAt(col) != '#') {
					col++;
					continue;
				}
				int start = col;
				while (col < line.length() && line.charAt(col) == '#') {
					col++;
				}
				graphics.fill(x + start, y + row, x + col, y + row + 1, color);
			}
		}
	}

	private static int deathIconY(int lineTop, Font font) {
		return lineTop + (font.lineHeight - DEATH_ICON_SIZE + 1) / 2;
	}

	private static int labelWidth(Font font, Waypoint waypoint, boolean expanded) {
		return labelWidth(font, waypoint, expanded, 0);
	}

	private static int labelWidth(Font font, Waypoint waypoint, boolean expanded, int maxTextWidth) {
		String shown = expanded || waypoint.death()
				? truncatedName(font, waypoint.name(), expanded ? maxTextWidth : 0)
				: initial(waypoint);
		int content = waypoint.death() && !expanded ? DEATH_ICON_SIZE : font.width(shown);
		return content + PAD_X * 2;
	}

	private static String truncatedName(Font font, String name, int maxTextWidth) {
		if (maxTextWidth <= 0 || font.width(name) <= maxTextWidth) {
			return name;
		}
		return font.plainSubstrByWidth(name, Math.max(1, maxTextWidth - font.width(ELLIPSIS))) + ELLIPSIS;
	}

	private static int labelHeight(Font font) {
		return font.lineHeight + PAD_Y * 2;
	}

	private static float advance(Waypoint waypoint, boolean expanded) {
		State state = state(waypoint);
		long now = System.nanoTime();
		if (state.lastNanos == 0L) {
			state.lastNanos = now;
		}
		float delta = (now - state.lastNanos) / (float) EXPAND_NANOS;
		state.lastNanos = now;
		float target = expanded ? 1.0F : 0.0F;
		if (state.progress < target) {
			state.progress = Math.min(target, state.progress + delta);
		} else if (state.progress > target) {
			state.progress = Math.max(target, state.progress - delta);
		}
		return state.progress;
	}

	private static State state(Waypoint waypoint) {
		State state = STATES.get(waypoint.id());
		if (state == null) {
			if (STATES.size() >= MAX_CACHED_STATES) {
				STATES.clear();
			}
			state = new State();
			STATES.put(waypoint.id(), state);
		}
		String collapsed = waypoint.shortName().isEmpty()
				? (waypoint.name().isEmpty() ? "?" : waypoint.name().substring(0, 1))
				: waypoint.shortName();
		if (!state.name.equals(waypoint.name()) || !state.initial.equals(collapsed)) {
			state.name = waypoint.name();
			state.initial = collapsed;
		}
		return state;
	}

	private static String initial(Waypoint waypoint) {
		return state(waypoint).initial;
	}

	private static int withAlpha(int color, int alpha) {
		return Math.clamp(alpha, 0, 255) << 24 | color & 0xFFFFFF;
	}

	private static int scaleColor(int color, float factor) {
		int red = Math.round(((color >> 16) & 0xFF) * factor);
		int green = Math.round(((color >> 8) & 0xFF) * factor);
		int blue = Math.round((color & 0xFF) * factor);
		return red << 16 | green << 8 | blue;
	}

	private static int luminance(int color) {
		int red = (color >> 16) & 0xFF;
		int green = (color >> 8) & 0xFF;
		int blue = color & 0xFF;
		return (red * 299 + green * 587 + blue * 114) / 1000;
	}
}
