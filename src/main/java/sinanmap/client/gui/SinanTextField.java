package sinanmap.client.gui;

import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

public final class SinanTextField {

	private static final int PAD_X = 3;

	private static final int BACKGROUND = SinanStyle.BACKGROUND;
	private static final int BACKGROUND_FOCUSED = SinanStyle.BACKGROUND_ACTIVE;
	private static final int BORDER_FOCUSED = SinanStyle.BORDER_FOCUS;
	private static final int TEXT_COLOR = SinanStyle.TEXT;
	private static final int HINT_COLOR = SinanStyle.TEXT_HINT;
	private static final int CURSOR_COLOR = 0xFFFFFFFF;

	private static final long BLINK_MILLIS = 300L;

	private final Font font;

	private int x;
	private int y;
	private int width;
	private int height;

	private String text = "";
	private String hint = "";
	private int cursor;
	private int maxLength = Integer.MAX_VALUE;
	private int scroll;
	private boolean focused;
	private boolean frame = true;
	private float fade = 1.0F;
	private Consumer<String> responder;

	public SinanTextField(Font font) {
		this.font = font;
	}


	public void setBounds(int x, int y, int width, int height) {
		this.x = x;
		this.y = y;
		this.width = width;
		this.height = height;
		ensureCursorVisible();
	}

	public void setHint(Component hint) {
		this.hint = hint == null ? "" : hint.getString();
	}

	public void setMaxLength(int maxLength) {
		this.maxLength = Math.max(1, maxLength);
		if (text.length() > this.maxLength) {
			text = text.substring(0, this.maxLength);
			clampCursor();
		}
	}

	public void setResponder(Consumer<String> responder) {
		this.responder = responder;
	}

	public String getValue() {
		return text;
	}

	public void setValue(String value) {
		this.text = value == null ? "" : value;
		if (text.length() > maxLength) {
			text = text.substring(0, maxLength);
		}
		this.cursor = text.length();
		clampCursor();
		ensureCursorVisible();
	}

	public boolean isFocused() {
		return focused;
	}

	public void setFocused(boolean focused) {
		this.focused = focused;
	}

	public void setFrame(boolean frame) {
		this.frame = frame;
	}

	public void setFade(float fade) {
		this.fade = Math.clamp(fade, 0.0F, 1.0F);
	}

	public boolean isMouseOver(double mouseX, double mouseY) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}


	public void mouseClicked(double mouseX, double mouseY) {
		focused = true;
		cursor = indexAt(mouseX);
		ensureCursorVisible();
	}

	private int indexAt(double mouseX) {
		int relative = (int) Math.round(mouseX) - (x + PAD_X) + scroll;
		if (relative <= 0) {
			return 0;
		}
		int acc = 0;
		for (int i = 0; i < text.length(); i++) {
			int charWidth = font.width(text.substring(i, i + 1));
			if (relative < acc + (charWidth + 1) / 2) {
				return i;
			}
			acc += charWidth;
		}
		return text.length();
	}


	public boolean keyPressed(KeyEvent event) {
		if (event.isPaste()) {
			insert(clipboard());
			return true;
		}
		if (event.isSelectAll()) {
			cursor = text.length();
			ensureCursorVisible();
			return true;
		}
		if (event.isCopy() || event.isCut()) {
			Minecraft.getInstance().keyboardHandler.setClipboard(text);
			if (event.isCut()) {
				setText("");
			}
			return true;
		}
		switch (event.input()) {
			case GLFW.GLFW_KEY_LEFT -> {
				cursor = Math.max(0, cursor - 1);
				ensureCursorVisible();
				return true;
			}
			case GLFW.GLFW_KEY_RIGHT -> {
				cursor = Math.min(text.length(), cursor + 1);
				ensureCursorVisible();
				return true;
			}
			case GLFW.GLFW_KEY_HOME -> {
				cursor = 0;
				ensureCursorVisible();
				return true;
			}
			case GLFW.GLFW_KEY_END -> {
				cursor = text.length();
				ensureCursorVisible();
				return true;
			}
			case GLFW.GLFW_KEY_BACKSPACE -> {
				if (cursor > 0) {
					text = text.substring(0, cursor - 1) + text.substring(cursor);
					cursor--;
					changed();
				}
				return true;
			}
			case GLFW.GLFW_KEY_DELETE -> {
				if (cursor < text.length()) {
					text = text.substring(0, cursor) + text.substring(cursor + 1);
					changed();
				}
				return true;
			}
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
				return false;
			}
			default -> {
				return false;
			}
		}
	}

	public boolean charTyped(CharacterEvent event) {
		if (!event.isAllowedChatCharacter()) {
			return false;
		}
		insert(event.codepointAsString());
		return true;
	}

	private void insert(String addition) {
		if (addition == null || addition.isEmpty()) {
			return;
		}
		StringBuilder clean = new StringBuilder(addition.length());
		for (int i = 0; i < addition.length(); i++) {
			char c = addition.charAt(i);
			if (c >= ' ' && c != 0x7F) {
				clean.append(c);
			}
		}
		if (clean.isEmpty()) {
			return;
		}
		int room = maxLength - text.length();
		if (room <= 0) {
			return;
		}
		String insert = clean.length() > room ? clean.substring(0, room) : clean.toString();
		text = text.substring(0, cursor) + insert + text.substring(cursor);
		cursor += insert.length();
		changed();
	}

	private void setText(String value) {
		text = value.length() > maxLength ? value.substring(0, maxLength) : value;
		clampCursor();
		changed();
	}

	private void changed() {
		clampCursor();
		ensureCursorVisible();
		if (responder != null) {
			responder.accept(text);
		}
	}

	private void clampCursor() {
		cursor = Math.clamp(cursor, 0, text.length());
	}

	private static String clipboard() {
		String value = Minecraft.getInstance().keyboardHandler.getClipboard();
		return value == null ? "" : value;
	}

	private void ensureCursorVisible() {
		int inner = Math.max(1, width - PAD_X * 2);
		int cursorX = font.width(text.substring(0, cursor));
		if (cursorX - scroll > inner) {
			scroll = cursorX - inner;
		} else if (cursorX - scroll < 0) {
			scroll = cursorX;
		}
		int overflow = Math.max(0, font.width(text) - inner);
		scroll = Math.clamp(scroll, 0, overflow);
	}


	public void render(GuiGraphicsExtractor graphics) {
		graphics.fill(x, y, x + width, y + height,
				SinanStyle.fade(focused ? BACKGROUND_FOCUSED : BACKGROUND, fade));
		if (focused) {
			SinanStyle.outline(graphics, x, y, width, height, SinanStyle.fade(BORDER_FOCUSED, fade));
		} else if (frame) {
			SinanStyle.outline(graphics, x, y, width, height, SinanStyle.fade(SinanStyle.BORDER_IDLE, fade));
		}

		int innerX = x + PAD_X;
		int innerRight = x + width - PAD_X;
		int textY = y + (height - font.lineHeight + 1) / 2;

		graphics.enableScissor(innerX, y, innerRight, y + height);
		if (text.isEmpty() && !hint.isEmpty()) {
			graphics.text(font, hint, innerX, textY, SinanStyle.fade(HINT_COLOR, fade), false);
		} else {
			graphics.text(font, text, innerX - scroll, textY, SinanStyle.fade(TEXT_COLOR, fade), false);
		}
		if (focused && cursorVisible()) {
			int cursorX = innerX - scroll + font.width(text.substring(0, cursor));
			graphics.fill(cursorX, textY - 1, cursorX + 1, textY + font.lineHeight,
					SinanStyle.fade(CURSOR_COLOR, fade));
		}
		graphics.disableScissor();
	}

	private static boolean cursorVisible() {
		return System.currentTimeMillis() / BLINK_MILLIS % 2L == 0L;
	}
}
