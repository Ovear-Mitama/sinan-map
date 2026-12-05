package sinanmap.client.radar;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import org.jetbrains.annotations.Nullable;

import sinanmap.common.net.TrackedPlayersS2C;

public final class TrackedPlayers {

	public static final int ICON_SIZE = 8;

	private static final int FALLBACK_COLOR = 0xFF3B3B46;

	private static final List<TrackedPlayersS2C.Player> ENTRIES = new ArrayList<>();

	private TrackedPlayers() {
	}

	public static void replace(List<TrackedPlayersS2C.Player> players) {
		ENTRIES.clear();
		ENTRIES.addAll(players);
	}

	public static void clear() {
		ENTRIES.clear();
	}

	public static List<TrackedPlayersS2C.Player> view() {
		return ENTRIES;
	}

	public static boolean isEmpty() {
		return ENTRIES.isEmpty();
	}

	public static void draw(GuiGraphicsExtractor graphics, Font font,
			double screenX, double screenY, TrackedPlayersS2C.Player entry, float opacity) {
		int size = ICON_SIZE;
		int left = (int) Math.round(screenX) - size / 2;
		int top = (int) Math.round(screenY) - size / 2;
		Identifier skin = skinTexture(entry.id());
		if (skin != null) {
			graphics.blit(RenderPipelines.GUI_TEXTURED, skin, left, top, 8.0F, 8.0F,
					size, size, 8, 8, 64, 64, withAlpha(0xFFFFFFFF, opacity));
		} else {
			graphics.fill(left, top, left + size, top + size,
					withAlpha(FALLBACK_COLOR, opacity));
		}
		graphics.centeredText(font, Component.literal(entry.name()),
				(int) Math.round(screenX), top + size + 2, withAlpha(0xFFFFFFFF, opacity));
	}

	@Nullable
	private static Identifier skinTexture(UUID id) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return null;
		}
		PlayerInfo info = connection.getPlayerInfo(id);
		return info == null ? null : info.getSkin().body().texturePath();
	}

	private static int withAlpha(int color, float opacity) {
		int alpha = Math.round(((color >>> 24) & 0xFF) * Math.clamp(opacity, 0.0F, 1.0F));
		return alpha << 24 | color & 0xFFFFFF;
	}
}
