package sinanmap.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

public final class SinanEditBox extends EditBox {

	private static final int LINE_HEIGHT = 8;

	private static final int PAD_X = 3;

	private final int visualX;
	private final int visualY;
	private final int visualWidth;
	private final int visualHeight;

	public SinanEditBox(Font font, int x, int y, int width, int height, Component message) {
		super(font, x + PAD_X, y + (height - LINE_HEIGHT) / 2, width - PAD_X * 2, LINE_HEIGHT, message);
		this.visualX = x;
		this.visualY = y;
		this.visualWidth = width;
		this.visualHeight = height;
		setBordered(false);
		setTextColor(SinanStyle.TEXT);
		setTextColorUneditable(SinanStyle.TEXT_INACTIVE);
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		return mouseX >= visualX && mouseX < visualX + visualWidth
				&& mouseY >= visualY && mouseY < visualY + visualHeight;
	}

	@Override
	public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (!isVisible()) {
			return;
		}
		graphics.fill(visualX, visualY, visualX + visualWidth, visualY + visualHeight,
				isFocused() ? SinanStyle.BACKGROUND_ACTIVE : SinanStyle.BACKGROUND);
		SinanStyle.outline(graphics, visualX, visualY, visualWidth, visualHeight,
				isFocused() ? SinanStyle.BORDER_FOCUS : SinanStyle.BORDER_IDLE);
		super.extractWidgetRenderState(graphics, mouseX, mouseY, partialTick);
	}
}
