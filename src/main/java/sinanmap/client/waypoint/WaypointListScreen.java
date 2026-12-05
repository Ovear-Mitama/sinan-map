package sinanmap.client.waypoint;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import sinanmap.client.gui.SinanButton;
import sinanmap.client.gui.SinanEditBox;
import sinanmap.client.gui.SinanStyle;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.waypoint.Waypoint;
import sinanmap.common.waypoint.WaypointStore;
import sinanmap.client.map.WorldMapScreen;

public final class WaypointListScreen extends Screen {

	private static final int ROW_HEIGHT = 14;
	private static final int LIST_WIDTH = 300;
	private static final int LIST_TOP = 68;

	private static final int DIMENSION_WIDTH = 104;
	private static final int DIMENSION_GAP = 8;

	private static final int BUTTON_WIDTH_MAX = 62;
	private static final int BUTTON_WIDTH_MIN = 44;
	private static final int BUTTON_GAP = 4;

	private static final int ROW_PAD = 2;

	private static final int MAP_OVERLAY = 0xA8101014;

	private static final int MENU_ROW_HEIGHT = 11;
	private static final int MENU_PADDING = 3;
	private static final int MENU_V_PADDING = 1;
	private static final long MENU_APPEAR_NANOS = 120_000_000L;

	private final Screen parent;

	private int scroll;

	private record DimensionEntry(@Nullable String dimension, String label, String suffix) {
	}

	private final List<DimensionEntry> dimensionEntries = new ArrayList<>();
	private int dimensionIndex;

	private record Row(@Nullable String groupKey, @Nullable String label, @Nullable Waypoint waypoint) {

		static Row group(String key, String label) {
			return new Row(key, label, null);
		}

		static Row waypoint(Waypoint waypoint) {
			return new Row(null, null, waypoint);
		}
	}

	private List<Row> rows = List.of();

	private final Set<String> collapsedGroups = new HashSet<>();

	private EditBox searchBox;
	private int dimensionLeft;
	private int dimensionWidth = DIMENSION_WIDTH;
	private int listLeft;
	private int listRight;
	private int listBottom;

	private UUID renamingId;
	private String renameText = "";
	private int renameCursor;
	private int renamingRow = -1;

	private static final int NAME_EDIT_WIDTH = 120;

	private static final int RENAME_PAD_X = 3;
	private static final int RENAME_BACKGROUND = 0xC02A2A32;
	private static final int RENAME_HIGHLIGHT = 0x60FFFFFF;
	private static final int RENAME_TEXT_COLOR = 0xFFE6E6E6;

	private record MenuItem(String label, Runnable action) {
	}

	private final List<MenuItem> menu = new ArrayList<>();
	private int menuX;
	private int menuY;
	private long menuOpenedNanos;

	private String promptTitle = "";
	private Consumer<String> promptAction;
	private EditBox promptBox;
	private SinanButton promptConfirm;

	public WaypointListScreen(Screen parent) {
		super(Component.translatable("screen.sinanmap.waypoint.manager"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		listBottom = Math.max(LIST_TOP + 24, height - 36);
		rebuildDimensionEntries();

		dimensionWidth = Math.max(48, Math.min(DIMENSION_WIDTH, (width - 16) / 3));
		int listWidth = Math.max(80, Math.min(LIST_WIDTH, width - dimensionWidth - DIMENSION_GAP - 16));
		int blockWidth = dimensionWidth + DIMENSION_GAP + listWidth;
		dimensionLeft = Math.max(4, (width - blockWidth) / 2);
		listLeft = dimensionLeft + dimensionWidth + DIMENSION_GAP;
		listRight = listLeft + listWidth;

		searchBox = new SinanEditBox(font, listLeft, 40, listWidth, 20,
				Component.translatable("screen.sinanmap.waypoint.search"));
		searchBox.setMaxLength(Waypoint.MAX_NAME_LENGTH);
		searchBox.setHint(Component.translatable("screen.sinanmap.waypoint.search"));
		searchBox.setResponder(text -> rebuildRows());
		addRenderableWidget(searchBox);

		String[] labels = {
				"screen.sinanmap.waypoint.new_edit",
				"screen.sinanmap.waypoint.toggle",
				"screen.sinanmap.waypoint.teleport",
				"screen.sinanmap.waypoint.delete",
				"screen.sinanmap.waypoint.back",
		};
		Runnable[] actions = {
				() -> openEditor(selectedWaypoint()),
				() -> toggleVisible(selectedWaypoint()),
				() -> teleport(selectedWaypoint()),
				() -> delete(selectedWaypoint()),
				this::onClose,
		};
		int buttonWidth = Math.clamp((width - 16 - BUTTON_GAP * (labels.length - 1)) / labels.length,
				BUTTON_WIDTH_MIN, BUTTON_WIDTH_MAX);
		int x = (width - (buttonWidth * labels.length + BUTTON_GAP * (labels.length - 1))) / 2;
		int y = height - 28;
		for (int i = 0; i < labels.length; i++) {
			Runnable action = actions[i];
			addRenderableWidget(new SinanButton(x, y, buttonWidth, 20,
					Component.translatable(labels[i]), action));
			x += buttonWidth + BUTTON_GAP;
		}

		rebuildRows();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (parent instanceof WorldMapScreen map) {
			map.extractRenderState(graphics, -1, -1, partialTick);
		}
		graphics.fill(0, 0, width, height, MAP_OVERLAY);
		graphics.centeredText(font, title, width / 2, 14, 0xFFFFFFFF);

		drawDimensionList(graphics, mouseX, mouseY);

		if (rows.isEmpty()) {
			graphics.centeredText(font, Component.translatable("screen.sinanmap.waypoint.empty"),
					(listLeft + listRight) / 2, (LIST_TOP + listBottom) / 2, 0xFF9CA3AF);
		}

		Waypoint selected = selectedWaypoint();
		LocalPlayer player = Minecraft.getInstance().player;
		int hoveredRow = rowAt(mouseX, mouseY);
		graphics.enableScissor(0, LIST_TOP, width, listBottom);
		for (int i = 0; i < rows.size(); i++) {
			int rowY = rowY(i);
			if (rowY + ROW_HEIGHT < LIST_TOP || rowY > listBottom) {
				continue;
			}
			Row row = rows.get(i);
			int textY = rowTextY(rowY);
			boolean hovered = i == hoveredRow;
			if (row.waypoint() == null) {
				String label = row.label();
				int underlineY = underlineY(rowY);
				graphics.text(font, label, listLeft, textY, hovered ? 0xFFFFFFFF : 0xFFB4B4B4, false);
				graphics.fill(rowLeft(), underlineY, rowRight(), underlineY + 1, 0x60FFFFFF);
				boolean collapsed = collapsedGroups.contains(row.groupKey());
				String mark = collapsed ? "+" : "-";
				graphics.text(font, mark, listRight - font.width(mark), textY,
						hovered ? 0xFFFFFFFF : 0xFF9CA3AF, false);
				continue;
			}
			Waypoint waypoint = row.waypoint();
			boolean isSelected = selected != null && waypoint.id().equals(selected.id());
			boolean renaming = waypoint.id().equals(renamingId);
			String name = waypoint.name();
			String coords = "%d %d %d".formatted(
					waypoint.pos().blockX(), waypoint.pos().blockY(), waypoint.pos().blockZ());
			String distance = "";
			if (player != null) {
				double meters = Math.hypot(waypoint.pos().x() - player.getX(),
						waypoint.pos().z() - player.getZ());
				distance = "%d m".formatted(Math.round(meters));
			}
			int distanceX = listRight - (distance.isEmpty() ? 0 : font.width(distance));
			int coordsX = distanceX - 8 - font.width(coords);
			if (isSelected) {
				graphics.fill(rowLeft(), rowY, rowRight(), rowY + ROW_HEIGHT, 0x40FFFFFF);
			} else if (hovered && !renaming) {
				graphics.fill(rowLeft(), rowY, rowRight(), rowY + ROW_HEIGHT, 0x20FFFFFF);
			}
			if (!renaming) {
				int nameColor = waypoint.visible() ? waypoint.color() : 0xFF6E6E6E;
				graphics.text(font, name, listLeft, textY, nameColor, false);
			}
			graphics.text(font, coords, coordsX, textY, 0xFF8A8A8A, false);
			if (!distance.isEmpty()) {
				graphics.text(font, distance, distanceX, textY, 0xFF9CA3AF, false);
			}
		}
		graphics.disableScissor();

		drawMenu(graphics, mouseX, mouseY);
		drawPrompt(graphics);
		if (renamingId != null) {
			drawRenameBox(graphics);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		updateCursor(graphics, mouseX, mouseY);
	}

	private void updateCursor(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		CursorType cursor = CursorTypes.ARROW;
		if (pointsAtInput(mouseX, mouseY)) {
			cursor = CursorTypes.IBEAM;
		} else if (pointsAtWidget(mouseX, mouseY)
				|| menuIndexAt(mouseX, mouseY) >= 0
				|| rowAt(mouseX, mouseY) >= 0
				|| dimensionIndexAt(mouseX, mouseY) >= 0) {
			cursor = CursorTypes.POINTING_HAND;
		}
		graphics.requestCursor(cursor);
	}

	private boolean pointsAtInput(double mouseX, double mouseY) {
		if (renamingId != null && insideRenameBox(mouseX, mouseY)) {
			return true;
		}
		for (GuiEventListener child : children()) {
			if (child instanceof EditBox box && box.isMouseOver(mouseX, mouseY)) {
				return true;
			}
		}
		return false;
	}

	private boolean pointsAtWidget(double mouseX, double mouseY) {
		for (GuiEventListener child : children()) {
			if (child instanceof AbstractWidget widget && widget.isMouseOver(mouseX, mouseY)) {
				return true;
			}
		}
		return false;
	}

	private void drawDimensionList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		for (int i = 0; i < dimensionEntries.size(); i++) {
			int rowY = dimensionRowY(i);
			boolean hovered = mouseX >= dimensionLeft && mouseX <= dimensionLeft + dimensionWidth
					&& mouseY >= rowY && mouseY <= rowY + ROW_HEIGHT;
			if (i == dimensionIndex) {
				graphics.fill(dimensionLeft - ROW_PAD, rowY, dimensionLeft + dimensionWidth + ROW_PAD,
						rowY + ROW_HEIGHT, 0x40FFFFFF);
			} else if (hovered) {
				graphics.fill(dimensionLeft - ROW_PAD, rowY, dimensionLeft + dimensionWidth + ROW_PAD,
						rowY + ROW_HEIGHT, 0x20FFFFFF);
			}
			graphics.text(font, dimensionEntries.get(i).label(), dimensionLeft, rowY + 3,
					i == dimensionIndex ? 0xFFFFFFFF : 0xFFB4B4B4, false);
			String suffix = dimensionEntries.get(i).suffix();
			if (!suffix.isEmpty()) {
				graphics.text(font, suffix,
						dimensionLeft + dimensionWidth - font.width(suffix), rowY + 3, 0xFF9CA3AF, false);
			}
		}
	}

	private int dimensionRowY(int index) {
		return LIST_TOP + index * rowPitch();
	}

	private void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (menu.isEmpty()) {
			return;
		}
		int menuWidth = menuWidth();
		int menuHeight = menu.size() * MENU_ROW_HEIGHT + MENU_V_PADDING * 2;
		int hovered = menuIndexAt(mouseX, mouseY);

		float appear = Math.clamp((System.nanoTime() - menuOpenedNanos) / (float) MENU_APPEAR_NANOS,
				0.0F, 1.0F);
		float fade = appear * appear * (3.0F - 2.0F * appear);

		graphics.fill(menuX, menuY, menuX + menuWidth, menuY + menuHeight, alpha(fade, 0xF0101014));
		graphics.fill(menuX, menuY, menuX + menuWidth, menuY + 1, alpha(fade, 0x60FFFFFF));
		graphics.fill(menuX, menuY + menuHeight - 1, menuX + menuWidth, menuY + menuHeight,
				alpha(fade, 0x60FFFFFF));
		for (int i = 0; i < menu.size(); i++) {
			int rowY = menuY + MENU_V_PADDING + i * MENU_ROW_HEIGHT;
			if (i == hovered) {
				graphics.fill(menuX + 1, rowY, menuX + menuWidth - 1, rowY + MENU_ROW_HEIGHT,
						alpha(fade, 0x40FFFFFF));
			}
			graphics.text(font, menu.get(i).label(), menuX + MENU_PADDING * 2,
					rowY + (MENU_ROW_HEIGHT - font.lineHeight + 1) / 2,
					alpha(fade, i == hovered ? 0xFFFFFFFF : 0xFFDDDDDD), false);
		}
	}

	private int menuWidth() {
		int textWidth = 0;
		for (MenuItem item : menu) {
			textWidth = Math.max(textWidth, font.width(item.label()));
		}
		return textWidth + MENU_PADDING * 4;
	}

	private int menuIndexAt(double mouseX, double mouseY) {
		if (menu.isEmpty()) {
			return -1;
		}
		int menuWidth = menuWidth();
		int menuHeight = menu.size() * MENU_ROW_HEIGHT + MENU_V_PADDING * 2;
		if (mouseX < menuX || mouseX >= menuX + menuWidth
				|| mouseY < menuY + MENU_V_PADDING || mouseY >= menuY + menuHeight - MENU_V_PADDING) {
			return -1;
		}
		int index = (int) ((mouseY - menuY - MENU_V_PADDING) / MENU_ROW_HEIGHT);
		return index >= 0 && index < menu.size() ? index : -1;
	}

	private void openMenu(List<MenuItem> items, double mouseX, double mouseY) {
		menu.clear();
		menu.addAll(items);
		int menuWidth = menuWidth();
		int menuHeight = menu.size() * MENU_ROW_HEIGHT + MENU_V_PADDING * 2;
		menuX = (int) Math.clamp(mouseX, 0, Math.max(0, width - menuWidth));
		menuY = (int) Math.clamp(mouseY, 0, Math.max(0, height - menuHeight));
		menuOpenedNanos = System.nanoTime();
	}

	private void closeMenu() {
		menu.clear();
	}

	private static int alpha(float fade, int color) {
		int a = (int) (((color >>> 24) & 0xFF) * Math.clamp(fade, 0.0F, 1.0F));
		return a << 24 | color & 0xFFFFFF;
	}

	private void openPrompt(String titleKey, String initial, Consumer<String> action) {
		if (promptAction != null) {
			return;
		}
		promptTitle = Component.translatable(titleKey).getString();
		promptAction = action;
		int boxWidth = 200;
		int centerX = width / 2;
		int boxY = height / 2 - 10;
		promptBox = new SinanEditBox(font, centerX - boxWidth / 2, boxY, boxWidth, 20,
				Component.literal(promptTitle));
		promptBox.setMaxLength(Waypoint.MAX_GROUP_LENGTH);
		promptBox.setValue(initial == null ? "" : initial);
		addRenderableWidget(promptBox);
		promptConfirm = new SinanButton(centerX - boxWidth / 2, boxY + 24, (boxWidth - 4) / 2, 20,
				Component.translatable("screen.sinanmap.waypoint.confirm"), this::confirmPrompt);
		addRenderableWidget(promptConfirm);
		addRenderableWidget(new SinanButton(centerX + 4, boxY + 24, (boxWidth - 4) / 2, 20,
				Component.translatable("screen.sinanmap.waypoint.cancel"), this::closePrompt));
		setFocused(promptBox);
	}

	private void drawPrompt(GuiGraphicsExtractor graphics) {
		if (promptAction == null) {
			return;
		}
		graphics.fill(0, 0, width, height, 0xC0000000);
		int boxWidth = 200;
		int centerX = width / 2;
		int boxY = height / 2 - 10;
		graphics.fill(centerX - boxWidth / 2 - 8, boxY - 20, centerX + boxWidth / 2 + 8, boxY + 52,
				0xF0101014);
		graphics.text(font, promptTitle, centerX - font.width(promptTitle) / 2, boxY - 14, 0xFFFFFFFF, false);
	}

	private void confirmPrompt() {
		if (promptAction == null) {
			return;
		}
		Consumer<String> action = promptAction;
		String value = promptBox.getValue().strip();
		closePrompt();
		if (!value.isEmpty()) {
			action.accept(value);
		}
	}

	private void closePrompt() {
		if (promptBox != null) {
			removeWidget(promptBox);
			promptBox = null;
		}
		if (promptConfirm != null) {
			removeWidget(promptConfirm);
			promptConfirm = null;
		}
		promptAction = null;
		setFocused(searchBox);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(parent);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (promptAction != null) {
			return super.mouseClicked(event, doubleClick);
		}
		if (renamingId != null) {
			if (insideRenameBox(event.x(), event.y())) {
				return true;
			}
			finishRename(true);
		}
		if (!menu.isEmpty()) {
			int index = menuIndexAt(event.x(), event.y());
			Runnable action = index < 0 ? null : menu.get(index).action();
			closeMenu();
			if (action != null) {
				action.run();
			}
			return true;
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (clickDimension(event.x(), event.y())) {
			return true;
		}
		int index = rowAt(event.x(), event.y());
		if (index < 0) {
			if (event.button() == 1 && event.x() >= listLeft - 3 && event.x() <= listRight + 3
					&& event.y() >= LIST_TOP && event.y() <= listBottom) {
				openMenu(emptyMenu(), event.x(), event.y());
				return true;
			}
			return false;
		}
		Row row = rows.get(index);
		if (event.button() == 1) {
			if (row.waypoint() != null) {
				WaypointManager.instance().select(row.waypoint().id());
				openMenu(waypointMenu(row.waypoint()), event.x(), event.y());
				return true;
			}
			openMenu(groupMenu(row.groupKey()), event.x(), event.y());
			return true;
		}
		if (row.waypoint() == null) {
			toggleGroup(row.groupKey());
			return true;
		}
		WaypointManager.instance().select(row.waypoint().id());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (renamingId != null) {
			switch (event.key()) {
				case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
					finishRename(true);
					return true;
				}
				case GLFW.GLFW_KEY_ESCAPE -> {
					finishRename(false);
					return true;
				}
				case GLFW.GLFW_KEY_BACKSPACE -> {
					if (renameCursor > 0) {
						renameText = renameText.substring(0, renameCursor - 1)
								+ renameText.substring(renameCursor);
						renameCursor--;
					}
					return true;
				}
				case GLFW.GLFW_KEY_DELETE -> {
					if (renameCursor < renameText.length()) {
						renameText = renameText.substring(0, renameCursor)
								+ renameText.substring(renameCursor + 1);
					}
					return true;
				}
				case GLFW.GLFW_KEY_LEFT -> {
					renameCursor = Math.max(0, renameCursor - 1);
					return true;
				}
				case GLFW.GLFW_KEY_RIGHT -> {
					renameCursor = Math.min(renameText.length(), renameCursor + 1);
					return true;
				}
				case GLFW.GLFW_KEY_HOME -> {
					renameCursor = 0;
					return true;
				}
				case GLFW.GLFW_KEY_END -> {
					renameCursor = renameText.length();
					return true;
				}
				default -> {
				}
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (renamingId != null) {
			if (event.isAllowedChatCharacter() && renameText.length() < Waypoint.MAX_NAME_LENGTH) {
				renameText = renameText.substring(0, renameCursor) + event.codepointAsString()
						+ renameText.substring(renameCursor);
				renameCursor++;
			}
			return true;
		}
		return super.charTyped(event);
	}

	private List<MenuItem> waypointMenu(Waypoint waypoint) {
		return List.of(
				new MenuItem("重命名", () -> startRename(waypoint)),
				new MenuItem(Component.translatable("screen.sinanmap.menu.edit").getString(),
						() -> openEditor(waypoint)),
				new MenuItem(Component.translatable("screen.sinanmap.waypoint.teleport").getString(),
						() -> teleport(waypoint)),
				new MenuItem(Component.translatable("screen.sinanmap.waypoint.toggle").getString(),
						() -> toggleVisible(waypoint)),
				new MenuItem(Component.translatable("screen.sinanmap.waypoint.delete").getString(),
						() -> delete(waypoint)),
				new MenuItem(Component.translatable("screen.sinanmap.menu.set_group").getString(),
						() -> openPrompt("screen.sinanmap.waypoint.group_move", waypoint.group(),
								name -> moveToGroup(waypoint, name))));
	}

	private void moveToGroup(Waypoint waypoint, String group) {
		if (group.isBlank() || group.equals(waypoint.group())) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		WaypointManager.instance().update(minecraft, waypoint.withGroup(group));
		rebuildDimensionEntries();
		rebuildRows();
	}

	private void startRename(Waypoint waypoint) {
		int rowIndex = rowIndexOf(waypoint.id());
		if (rowIndex < 0) {
			return;
		}
		cancelRename();
		renamingId = waypoint.id();
		renamingRow = rowIndex;
		renameText = waypoint.name();
		renameCursor = renameText.length();
	}

	private void finishRename(boolean commit) {
		if (renamingId == null) {
			return;
		}
		UUID id = renamingId;
		String name = renameText.strip();
		cancelRename();
		if (!commit || name.isEmpty()) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).all()) {
			if (waypoint.id().equals(id)) {
				if (!name.equals(waypoint.name())) {
					WaypointManager.instance().update(minecraft, waypoint.withName(name));
				}
				break;
			}
		}
		rebuildRows();
	}

	private void cancelRename() {
		renamingId = null;
		renamingRow = -1;
		renameText = "";
		renameCursor = 0;
	}

	private boolean insideRenameBox(double mouseX, double mouseY) {
		int y = rowY(renamingRow);
		return mouseX >= listLeft && mouseX < listLeft + NAME_EDIT_WIDTH
				&& mouseY >= y && mouseY < y + ROW_HEIGHT;
	}

	private void drawRenameBox(GuiGraphicsExtractor graphics) {
		int x = listLeft;
		int y = rowY(renamingRow);
		graphics.fill(x, y, x + NAME_EDIT_WIDTH, y + ROW_HEIGHT, RENAME_BACKGROUND);
		graphics.fill(x, y + ROW_HEIGHT - 1, x + NAME_EDIT_WIDTH, y + ROW_HEIGHT, RENAME_HIGHLIGHT);

		int textY = rowTextY(y);
		int inner = Math.max(1, NAME_EDIT_WIDTH - RENAME_PAD_X * 2);
		int cursorPixels = font.width(renameText.substring(0, Math.min(renameCursor, renameText.length())));
		int maxScroll = Math.max(0, font.width(renameText) - inner);
		int scroll = Math.clamp(cursorPixels - inner, 0, maxScroll);

		graphics.enableScissor(x + RENAME_PAD_X, y, x + NAME_EDIT_WIDTH - RENAME_PAD_X, y + ROW_HEIGHT);
		graphics.text(font, renameText, x + RENAME_PAD_X - scroll, textY, RENAME_TEXT_COLOR, false);
		if (System.currentTimeMillis() / 300L % 2L == 0L) {
			int caretX = x + RENAME_PAD_X - scroll + cursorPixels;
			graphics.fill(caretX, textY - 1, caretX + 1, textY + font.lineHeight, 0xFFFFFFFF);
		}
		graphics.disableScissor();
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (renamingId != null) {
			return true;
		}
		scroll = (int) Math.clamp(scroll - scrollY * rowPitch(), 0, maxScroll());
		return true;
	}

	private static int rowPitch() {
		return ROW_HEIGHT;
	}

	private int rowTextY(int rowY) {
		return rowY + (ROW_HEIGHT - font.lineHeight + 1) / 2;
	}

	private int underlineY(int rowY) {
		return rowY + ROW_HEIGHT - 1;
	}

	private int rowY(int index) {
		return LIST_TOP + index * rowPitch() - scroll;
	}

	private int rowLeft() {
		return listLeft - ROW_PAD;
	}

	private int rowRight() {
		return listRight + ROW_PAD;
	}

	private int rowAt(double mouseX, double mouseY) {
		if (mouseX < listLeft - 3 || mouseX > listRight + 3
				|| mouseY < LIST_TOP || mouseY > listBottom) {
			return -1;
		}
		int index = (int) ((mouseY - LIST_TOP + scroll) / rowPitch());
		return index >= 0 && index < rows.size() ? index : -1;
	}

	private int maxScroll() {
		int content = rows.size() * rowPitch();
		return Math.max(0, content - (listBottom - LIST_TOP));
	}

	private int dimensionIndexAt(double mouseX, double mouseY) {
		if (mouseX < dimensionLeft - 3 || mouseX > dimensionLeft + dimensionWidth + 3) {
			return -1;
		}
		for (int i = 0; i < dimensionEntries.size(); i++) {
			int rowY = dimensionRowY(i);
			if (mouseY >= rowY && mouseY <= rowY + ROW_HEIGHT) {
				return i;
			}
		}
		return -1;
	}

	private boolean clickDimension(double mouseX, double mouseY) {
		int index = dimensionIndexAt(mouseX, mouseY);
		if (index < 0) {
			return false;
		}
		dimensionIndex = index;
		rebuildRows();
		return true;
	}

	private List<MenuItem> groupMenu(String group) {
		return List.of(
				new MenuItem(Component.translatable("screen.sinanmap.menu.new_here").getString(),
						() -> openEditorForGroup(group)),
				new MenuItem(Component.translatable("screen.sinanmap.menu.rename_group").getString(),
						() -> openPrompt("screen.sinanmap.menu.rename_group", group,
								name -> renameGroup(group, name))),
				new MenuItem(Component.translatable("screen.sinanmap.menu.new_group").getString(),
						this::promptNewGroup),
				new MenuItem(Component.translatable("screen.sinanmap.waypoint.delete_group").getString(),
						() -> deleteGroup(group)));
	}

	private List<MenuItem> emptyMenu() {
		return List.of(
				new MenuItem(Component.translatable("screen.sinanmap.waypoint.new").getString(),
						() -> openEditor(null)),
				new MenuItem(Component.translatable("screen.sinanmap.menu.new_group").getString(),
						this::promptNewGroup));
	}

	private void promptNewGroup() {
		openPrompt("screen.sinanmap.menu.new_group", "",
				name -> openEditorForGroup(name));
	}

	private void renameGroup(String oldGroup, String newGroup) {
		int changed = WaypointManager.instance().renameGroup(Minecraft.getInstance(),
				currentDimension(), oldGroup, newGroup);
		rebuildDimensionEntries();
		rebuildRows();
		WaypointManager.notify(Minecraft.getInstance().player,
				Component.translatable("message.sinanmap.waypoint.group_renamed", oldGroup, newGroup, changed));
	}

	private void deleteGroup(String group) {
		if (Waypoint.DEFAULT_GROUP.equals(group)) {
			return;
		}
		WaypointManager.instance().renameGroup(Minecraft.getInstance(),
				currentDimension(), group, Waypoint.DEFAULT_GROUP);
		rebuildRows();
	}

	private void openEditorForGroup(String group) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null) {
			return;
		}
		minecraft.setScreen(new WaypointEditScreen(this, null,
				new WorldPos(minecraft.level.dimension().identifier().toString(),
						player.getX(), player.getY(), player.getZ()), group));
	}

	private void toggleVisible(@Nullable Waypoint waypoint) {
		if (waypoint != null) {
			WaypointManager.instance().toggleVisible(Minecraft.getInstance(), waypoint);
			rebuildRows();
		}
	}

	private void delete(@Nullable Waypoint waypoint) {
		if (waypoint != null) {
			WaypointManager.instance().remove(Minecraft.getInstance(), waypoint.id());
			rebuildRows();
		}
	}

	private void rebuildDimensionEntries() {
		String previous = dimensionEntries.isEmpty() ? null : dimensionEntries.get(dimensionIndex).dimension();
		dimensionEntries.clear();
		String current = currentDimension();
		dimensionEntries.add(new DimensionEntry(null, dimensionDisplayName(current),
				Component.translatable("screen.sinanmap.waypoint.dimension_auto_suffix").getString()));
		Minecraft minecraft = Minecraft.getInstance();
		List<String> found = new ArrayList<>();
		for (Waypoint waypoint : WaypointManager.instance().store(minecraft).all()) {
			String dimension = waypoint.pos().dimension();
			if (!found.contains(dimension)) {
				found.add(dimension);
			}
		}
		found.sort(String::compareTo);
		for (String dimension : found) {
			dimensionEntries.add(new DimensionEntry(dimension, dimensionDisplayName(dimension), ""));
		}
		dimensionIndex = 0;
		for (int i = 0; i < dimensionEntries.size(); i++) {
			if (Objects.equals(dimensionEntries.get(i).dimension(), previous)) {
				dimensionIndex = i;
				break;
			}
		}
	}

	private static String dimensionDisplayName(String id) {
		int colon = id.indexOf(':');
		return colon < 0 || !"minecraft".equals(id.substring(0, colon)) ? id : id.substring(colon + 1);
	}

	private String currentDimension() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.level == null ? "" : minecraft.level.dimension().identifier().toString();
	}

	private void rebuildRows() {
		Minecraft minecraft = Minecraft.getInstance();
		WaypointStore store = WaypointManager.instance().store(minecraft);
		String currentDimension = currentDimension();
		String option = dimensionEntries.isEmpty() ? null : dimensionEntries.get(dimensionIndex).dimension();
		String query = searchBox == null ? "" : searchBox.getValue().strip().toLowerCase(Locale.ROOT);
		String wanted = option == null ? currentDimension : option;

		List<Waypoint> matching = new ArrayList<>();
		for (Waypoint waypoint : store.all()) {
			if (!waypoint.pos().dimension().equals(wanted)) {
				continue;
			}
			if (!query.isEmpty() && !waypoint.name().toLowerCase(Locale.ROOT).contains(query)) {
				continue;
			}
			matching.add(waypoint);
		}
		sortByDistance(matching);

		List<Row> built = new ArrayList<>();
		if (!query.isEmpty()) {
			for (Waypoint waypoint : matching) {
				built.add(Row.waypoint(waypoint));
			}
		} else {
			for (String group : WaypointManager.instance().groupsIn(minecraft, wanted)) {
				List<Waypoint> members = new ArrayList<>();
				for (Waypoint waypoint : matching) {
					if (waypoint.group().equals(group)) {
						members.add(waypoint);
					}
				}
				if (members.isEmpty()) {
					continue;
				}
				built.add(Row.group(group, group + "  ·  " + members.size()));
				if (collapsedGroups.contains(group)) {
					continue;
				}
				for (Waypoint waypoint : members) {
					built.add(Row.waypoint(waypoint));
				}
			}
		}
		rows = List.copyOf(built);
		scroll = (int) Math.clamp(scroll, 0, maxScroll());
		if (renamingId != null && rowIndexOf(renamingId) < 0) {
			cancelRename();
		}
	}

	private int rowIndexOf(UUID id) {
		for (int i = 0; i < rows.size(); i++) {
			Waypoint waypoint = rows.get(i).waypoint();
			if (waypoint != null && waypoint.id().equals(id)) {
				return i;
			}
		}
		return -1;
	}

	private void toggleGroup(String group) {
		if (!collapsedGroups.remove(group)) {
			collapsedGroups.add(group);
		}
		rebuildRows();
	}

	private void sortByDistance(List<Waypoint> waypoints) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			waypoints.sort((first, second) -> first.name().compareTo(second.name()));
			return;
		}
		waypoints.sort((first, second) -> Double.compare(
				Math.hypot(first.pos().x() - player.getX(), first.pos().z() - player.getZ()),
				Math.hypot(second.pos().x() - player.getX(), second.pos().z() - player.getZ())));
	}

	@Nullable
	private Waypoint selectedWaypoint() {
		WaypointManager manager = WaypointManager.instance();
		UUID selected = manager.selected();
		if (selected != null) {
			for (Row row : rows) {
				if (row.waypoint() != null && row.waypoint().id().equals(selected)) {
					return row.waypoint();
				}
			}
		}
		for (Row row : rows) {
			if (row.waypoint() != null) {
				return row.waypoint();
			}
		}
		return null;
	}

	private void openEditor(@Nullable Waypoint editing) {
		Minecraft minecraft = Minecraft.getInstance();
		if (editing != null) {
			minecraft.setScreen(new WaypointEditScreen(this, editing, null));
			return;
		}
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null) {
			return;
		}
		minecraft.setScreen(new WaypointEditScreen(this, null,
				new WorldPos(minecraft.level.dimension().identifier().toString(),
						player.getX(), player.getY(), player.getZ())));
	}

	private void teleport(@Nullable Waypoint waypoint) {
		if (waypoint == null) {
			return;
		}
		WaypointManager.teleport(Minecraft.getInstance(), waypoint);
		onClose();
	}

}
