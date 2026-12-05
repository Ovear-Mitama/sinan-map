package sinanmap.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

public class SinanButton extends AbstractButton {

	private final Runnable action;

	private float fade = 1.0F;

	private boolean transparentBackground;

	private static final int FROSTED_BACKGROUND = 0x70101014;

	public SinanButton(int x, int y, int width, int height, Component message, Runnable action) {
		super(x, y, width, height, message);
		this.action = action;
	}

	public void setFade(float fade) {
		this.fade = Math.clamp(fade, 0.0F, 1.0F);
	}

	public void setTransparentBackground(boolean transparentBackground) {
		this.transparentBackground = transparentBackground;
	}

	@Override
	public void onPress(InputWithModifiers modifiers) {
		action.run();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		boolean active = isActive();
		boolean hover = active && isHoveredOrFocused();

		int background = hover ? SinanStyle.BACKGROUND_ACTIVE
				: (transparentBackground ? FROSTED_BACKGROUND : SinanStyle.BACKGROUND);
		graphics.fill(x, y, x + w, y + h, SinanStyle.fade(background, fade));
		if (isFocused()) {
			SinanStyle.outline(graphics, x, y, w, h, SinanStyle.fade(SinanStyle.BORDER_FOCUS, fade));
		} else if (hover) {
			SinanStyle.outline(graphics, x, y, w, h, SinanStyle.fade(SinanStyle.BORDER_HOVER, fade));
		} else {
			SinanStyle.outline(graphics, x, y, w, h,
					SinanStyle.fade(SinanStyle.BORDER_BUTTON_IDLE, fade));
		}

		Font font = Minecraft.getInstance().font;
		int color = active ? textColor(getMessage()) : SinanStyle.TEXT_INACTIVE;
		graphics.centeredText(font, getMessage(), x + w / 2, y + (h - font.lineHeight + 1) / 2,
				SinanStyle.fade(color, fade));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}

	private static int textColor(Component message) {
		TextColor color = message.getStyle().getColor();
		return color == null ? 0xFFFFFFFF : (0xFF000000 | color.getValue());
	}
}
