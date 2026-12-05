package sinanmap.client.map.settings;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import sinanmap.common.hud.MinimapLayout;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.hud.ScreenAnchor;
import sinanmap.common.hud.ScreenRect;
import sinanmap.client.gui.SinanButton;
import sinanmap.client.map.MinimapHud;

public final class HudEditScreen extends Screen {

	private static final int HANDLE_HIT = 9;
	private static final int HANDLE_SIZE = 5;

	private static final CursorType RESIZE_NWSE =
			CursorType.createStandardCursor(0x00036007, "resize_nwse", CursorTypes.RESIZE_ALL);
	private static final CursorType RESIZE_NESW =
			CursorType.createStandardCursor(0x00036008, "resize_nesw", CursorTypes.RESIZE_ALL);

	private static final int NW = 0;
	private static final int N = 1;
	private static final int NE = 2;
	private static final int E = 3;
	private static final int SE = 4;
	private static final int S = 5;
	private static final int SW = 6;
	private static final int W = 7;
	private static final int HANDLE_COUNT = 8;

	private final Screen parent;
	private final MinimapHud minimap;
	private final MinimapSettings settings;

	private int draggingHandle = -1;
	private boolean draggingBody;
	private int grabX;
	private int grabY;
	private ScreenRect dragStart = new ScreenRect(0, 0, 1, 1);

	public HudEditScreen(@Nullable Screen parent, MinimapHud minimap, MinimapSettings settings) {
		super(Component.translatable("screen.sinanmap.hud_edit"));
		this.parent = parent;
		this.minimap = minimap;
		this.settings = settings;
	}

	@Override
	protected void init() {
		draggingHandle = -1;
		draggingBody = false;
		addRenderableWidget(new SinanButton(this.width / 2 - 45, this.height - 24, 90, 20,
				Component.translatable("screen.sinanmap.minimap_settings.done")
						.withColor(COLOR_CONFIRM),
				this::onClose));
	}

	private ScreenRect minimapRect() {
		return MinimapLayout.compute(settings.anchor(), settings.offsetX(), settings.offsetY(),
				settings.width(), settings.height(), width, height);
	}

	private int handleX(int handle, ScreenRect rect) {
		return switch (handle) {
			case NW, W, SW -> rect.x();
			case N, S -> rect.x() + rect.width() / 2;
			default -> rect.x() + rect.width();
		};
	}

	private int handleY(int handle, ScreenRect rect) {
		return switch (handle) {
			case NW, N, NE -> rect.y();
			case W, E -> rect.y() + rect.height() / 2;
			default -> rect.y() + rect.height();
		};
	}

	private int handleAt(double mouseX, double mouseY, ScreenRect rect) {
		for (int handle = 0; handle < HANDLE_COUNT; handle++) {
			int hx = handleX(handle, rect) - HANDLE_HIT / 2;
			int hy = handleY(handle, rect) - HANDLE_HIT / 2;
			if (inside(mouseX, mouseY, hx, hy, HANDLE_HIT, HANDLE_HIT)) {
				return handle;
			}
		}
		return -1;
	}

	private static CursorType cursorFor(int handle) {
		return switch (handle) {
			case NW, SE -> RESIZE_NWSE;
			case NE, SW -> RESIZE_NESW;
			case W, E -> CursorTypes.RESIZE_EW;
			default -> CursorTypes.RESIZE_NS;
		};
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		minimap.renderPreview(graphics, DeltaTracker.ZERO);

		ScreenRect rect = minimapRect();
		graphics.fill(rect.x() - 1, rect.y() - 1, rect.x() + rect.width() + 1, rect.y(), FRAME_COLOR);
		graphics.fill(rect.x() - 1, rect.y() + rect.height(), rect.x() + rect.width() + 1,
				rect.y() + rect.height() + 1, FRAME_COLOR);
		graphics.fill(rect.x() - 1, rect.y(), rect.x(), rect.y() + rect.height(), FRAME_COLOR);
		graphics.fill(rect.x() + rect.width(), rect.y(), rect.x() + rect.width() + 1,
				rect.y() + rect.height(), FRAME_COLOR);

		int hoveredHandle = handleAt(mouseX, mouseY, rect);
		for (int handle = 0; handle < HANDLE_COUNT; handle++) {
			int hx = handleX(handle, rect);
			int hy = handleY(handle, rect);
			boolean active = handle == hoveredHandle || handle == draggingHandle;
			int half = HANDLE_SIZE / 2;
			graphics.fill(hx - half - 1, hy - half - 1, hx + half + 1, hy + half + 1, 0xC0000000);
			graphics.fill(hx - half, hy - half, hx + half, hy + half,
					active ? 0xFFFFFFFF : 0xE0E0E0E0);
		}

		drawHint(graphics);
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		if (draggingHandle >= 0) {
			graphics.requestCursor(cursorFor(draggingHandle));
		} else if (hoveredHandle >= 0) {
			graphics.requestCursor(cursorFor(hoveredHandle));
		}
	}

	private void drawHint(GuiGraphicsExtractor graphics) {
		Component hint = Component.translatable("screen.sinanmap.hud_edit.hint");
		Component size = Component.translatable("screen.sinanmap.hud_edit.size",
				settings.width(), settings.height());
		int lineHeight = font.lineHeight;
		int boxWidth = Math.max(font.width(hint), font.width(size)) + 12;
		int x = width / 2 - boxWidth / 2;
		graphics.fill(x, 6, x + boxWidth, 6 + lineHeight * 2 + 10, 0xC0101014);
		graphics.centeredText(font, hint, width / 2, 11, 0xFFFFFFFF);
		graphics.centeredText(font, size, width / 2, 13 + lineHeight, 0xFFB4B4B4);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() != 0) {
			return super.mouseClicked(event, doubleClick);
		}
		ScreenRect rect = minimapRect();
		dragStart = rect;
		int handle = handleAt(event.x(), event.y(), rect);
		if (handle >= 0) {
			draggingHandle = handle;
			return true;
		}
		if (inside(event.x(), event.y(), rect.x(), rect.y(), rect.width(), rect.height())) {
			draggingBody = true;
			grabX = (int) event.x() - rect.x();
			grabY = (int) event.y() - rect.y();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (event.button() != 0) {
			return super.mouseDragged(event, dragX, dragY);
		}
		if (draggingHandle >= 0) {
			resizeFromHandle(draggingHandle, event.x(), event.y());
			return true;
		}
		if (draggingBody) {
			moveTo(event.x() - grabX, event.y() - grabY);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	private void resizeFromHandle(int handle, double mouseX, double mouseY) {
		double x = dragStart.x();
		double y = dragStart.y();
		double w = dragStart.width();
		double h = dragStart.height();
		switch (handle) {
			case NW -> {
				double scale = Math.max(0.1, (dragStart.x() + w - mouseX) / w);
				double nw = Math.max(1.0, w * scale);
				double nh = Math.max(1.0, h * scale);
				applyRect(x + (w - nw), y + (h - nh), nw, nh);
			}
			case NE -> {
				double scale = Math.max(0.1, (mouseX - dragStart.x()) / w);
				double nw = Math.max(1.0, w * scale);
				double nh = Math.max(1.0, h * scale);
				applyRect(x, y + (h - nh), nw, nh);
			}
			case SW -> {
				double scale = Math.max(0.1, (dragStart.x() + w - mouseX) / w);
				double nw = Math.max(1.0, w * scale);
				double nh = Math.max(1.0, h * scale);
				applyRect(x + (w - nw), y, nw, nh);
			}
			case SE -> {
				double scale = Math.max(0.1, (mouseX - dragStart.x()) / w);
				double nw = Math.max(1.0, w * scale);
				double nh = Math.max(1.0, h * scale);
				applyRect(x, y, nw, nh);
			}
			case N -> applyRect(x, Math.min(mouseY, y + h - 1), w, y + h - mouseY);
			case S -> applyRect(x, y, w, Math.max(1.0, mouseY - y));
			case W -> applyRect(Math.min(mouseX, x + w - 1), y, x + w - mouseX, h);
			default -> applyRect(x, y, Math.max(1.0, mouseX - x), h);
		}
	}

	private void applyRect(double x, double y, double w, double h) {
		settings.setWidth((int) Math.round(w));
		settings.setHeight((int) Math.round(h));
		moveTo(x, y);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		draggingHandle = -1;
		draggingBody = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (vertical == 0.0) {
			return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
		}
		int step = vertical > 0 ? 4 : -4;
		settings.setWidth(settings.width() + step);
		settings.setHeight(settings.height() + step);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		ScreenRect rect = minimapRect();
		int dx = 0;
		int dy = 0;
		switch (event.key()) {
			case GLFW.GLFW_KEY_LEFT -> dx = -1;
			case GLFW.GLFW_KEY_RIGHT -> dx = 1;
			case GLFW.GLFW_KEY_UP -> dy = -1;
			case GLFW.GLFW_KEY_DOWN -> dy = 1;
			default -> {
				return super.keyPressed(event);
			}
		}
		moveTo(rect.x() + dx, rect.y() + dy);
		return true;
	}

	private void moveTo(double realX, double realY) {
		int w = settings.width();
		int h = settings.height();
		int margin = MinimapLayout.DEFAULT_MARGIN;
		boolean right = realX + w / 2.0 > width / 2.0;
		boolean bottom = realY + h / 2.0 > height / 2.0;
		settings.setAnchor(ScreenAnchor.values()[(bottom ? 2 : 0) + (right ? 1 : 0)]);
		settings.setOffsetX(right
				? (int) Math.round(width - margin - w - realX)
				: (int) Math.round(realX - margin));
		settings.setOffsetY(bottom
				? (int) Math.round(height - margin - h - realY)
				: (int) Math.round(realY - margin));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(parent);
	}

	private static final int FRAME_COLOR = 0xC0FFFFFF;

	private static final int COLOR_CONFIRM = 0xFFB7F3C8;

	private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}
}
