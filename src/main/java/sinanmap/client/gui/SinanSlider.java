package sinanmap.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

public abstract class SinanSlider extends AbstractSliderButton {

	private float fade = 1.0F;

	protected SinanSlider(int x, int y, int width, int height, Component message, double value) {
		super(x, y, width, height, message, value);
	}

	public void setFade(float fade) {
		this.fade = Math.clamp(fade, 0.0F, 1.0F);
	}

	@Override
	public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		boolean active = isActive();
		boolean hover = active && isHoveredOrFocused();

		SinanStyle.drawSlider(graphics, x, y, w, h, value, active, hover, fade);
		if (isFocused()) {
			SinanStyle.outline(graphics, x, y, w, h, SinanStyle.fade(SinanStyle.BORDER_FOCUS, fade));
		}

		Font font = Minecraft.getInstance().font;
		int textColor = active ? SinanStyle.TEXT : SinanStyle.TEXT_INACTIVE;
		graphics.centeredText(font, getMessage(), x + w / 2, y + (h - font.lineHeight + 1) / 2,
				SinanStyle.fade(textColor, fade));
	}
}
