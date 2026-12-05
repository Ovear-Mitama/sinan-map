package sinanmap.client.map.render;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;

import sinanmap.common.SinanConstants;

public final class MarkerRenderer {

	private static final Identifier TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "player");

	public void draw(GuiGraphicsExtractor graphics, double centerX, double centerY, double size, double dirX, double dirY) {
		float angle = (float) Math.atan2(dirX, -dirY);
		int side = Math.max(1, (int) Math.round(size));
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) centerX, (float) centerY);
		pose.rotate(angle);
		pose.translate((float) (-side / 2.0), (float) (-side / 2.0));
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, side, side, 0xFFFFFFFF);
		pose.popMatrix();
	}
}
