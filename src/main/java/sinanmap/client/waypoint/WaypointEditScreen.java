package sinanmap.client.waypoint;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import sinanmap.client.gui.ColorPicker;
import sinanmap.client.gui.SinanButton;
import sinanmap.client.gui.SinanEditBox;
import sinanmap.client.gui.SinanStyle;
import sinanmap.common.coord.WorldPos;
import sinanmap.common.waypoint.Waypoint;

public final class WaypointEditScreen extends Screen {


	private static final int FIELD_WIDTH = 200;

	private static final int LABEL_WIDTH = 48;

	private static final int CONTENT_WIDTH = LABEL_WIDTH + FIELD_WIDTH;

	private static final int ROW_HEIGHT = 20;

	private static final int ROW_GAP = 8;

	private static final int MIN_ROW_GAP = 3;

	private static final int ROW_TEXT_OFFSET = (ROW_HEIGHT - 8) / 2;

	private static final int TITLE_TOP = 6;

	private static final int HEADER_HEIGHT = 24;

	private static final int GROUP_ROW_HEIGHT = 13;

	private static final int GROUP_ROWS = 5;

	private static final int MIN_GROUP_ROWS = 2;

	private static final int COORD_BOX_WIDTH = 62;

	private static final int COORD_GAP = (FIELD_WIDTH - COORD_BOX_WIDTH * 3) / 2;

	private static final int COLOR_GAP = 6;

	private static final int COLOR_BOX_WIDTH = 76;

	private static final int BOTTOM_PAD = 6;

	private static final int PREVIEW_SIZE = ROW_HEIGHT;

	private final Screen parent;

	private final Waypoint editing;

	private final WorldPos createdPos;

	private EditBox nameBox;
	private EditBox shortBox;
	private EditBox boxX;
	private EditBox boxY;
	private EditBox boxZ;

	private EditBox colorBox;

	private boolean syncingColorText;

	private SinanButton saveButton;

	private String group;
	private boolean typingGroup;
	private String groupInput = "";

	private int color;

	private final ColorPicker colorPicker = new ColorPicker();

	private final List<int[]> groupRows = new ArrayList<>();
	private final List<String> groupNames = new ArrayList<>();
	private int groupInputTop;

	private int previewLeft;
	private int previewTop;


	private int rowGap = ROW_GAP;
	private int groupRowCount = GROUP_ROWS;

	private double groupScroll;
	private double groupScrollTarget;
	private long groupScrollNanos;

	private static final double GROUP_SCROLL_TIME_CONSTANT = 0.055;

	private int nameTop;
	private int shortTop;
	private int groupTop;
	private int coordTop;
	private int colorTop;
	private int buttonTop;
	private int formHeight;

	public WaypointEditScreen(Screen parent, Waypoint editing, WorldPos createdPos) {
		this(parent, editing, createdPos, null);
	}

	WaypointEditScreen(Screen parent, Waypoint editing, WorldPos createdPos, @Nullable String group) {
		super(Component.translatable(editing == null
				? "screen.sinanmap.waypoint.title_new"
				: "screen.sinanmap.waypoint.title_edit"));
		this.parent = parent;
		this.editing = editing;
		this.createdPos = createdPos;
		this.group = editing != null ? editing.group()
				: (group == null || group.isBlank() ? Waypoint.DEFAULT_GROUP : group);
		this.color = editing != null ? editing.color() : Waypoint.DEFAULT_COLOR;
		colorPicker.setColor(color);
	}

	@Override
	protected void init() {
		layout();
		int top = formTop();
		int inputLeft = inputLeft();

		nameBox = new SinanEditBox(font, inputLeft, top + nameTop, FIELD_WIDTH, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.waypoint.name"));
		nameBox.setMaxLength(Waypoint.MAX_NAME_LENGTH);
		nameBox.setValue(editing != null ? editing.name() : "");
		addRenderableWidget(nameBox);

		shortBox = new SinanEditBox(font, inputLeft, top + shortTop, FIELD_WIDTH, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.waypoint.short_name"));
		shortBox.setMaxLength(Waypoint.MAX_SHORT_NAME_LENGTH);
		shortBox.setHint(Component.translatable("screen.sinanmap.waypoint.short_name_hint"));
		shortBox.setValue(editing != null ? editing.shortName() : "");
		addRenderableWidget(shortBox);

		WorldPos pos = editing != null ? editing.pos() : createdPos;
		int coordY = top + coordTop;
		boxX = coordinateBox(inputLeft, coordY, COORD_BOX_WIDTH, pos == null ? 0 : pos.blockX());
		boxY = coordinateBox(inputLeft + COORD_BOX_WIDTH + COORD_GAP, coordY,
				COORD_BOX_WIDTH, pos == null ? 64 : pos.blockY());
		boxZ = coordinateBox(inputLeft + (COORD_BOX_WIDTH + COORD_GAP) * 2, coordY,
				COORD_BOX_WIDTH, pos == null ? 0 : pos.blockZ());

		colorBox = new SinanEditBox(font, inputLeft + PREVIEW_SIZE + COLOR_GAP,
				top + colorTop, COLOR_BOX_WIDTH, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.waypoint.color"));
		colorBox.setMaxLength(7);
		colorBox.setHint(Component.literal("#RRGGBB"));
		colorBox.setResponder(this::onColorTextChanged);
		setColorText(hex(color));
		addRenderableWidget(colorBox);

		int buttonWidth = 68;
		int gap = 4;
		int count = editing == null ? 2 : 3;
		buttonWidth = Math.clamp((width - 16 - gap * (count - 1)) / count, 50, buttonWidth);
		int x = width / 2 - (buttonWidth * count + gap * (count - 1)) / 2;
		int buttonY = top + buttonTop;
		addRenderableWidget(new SinanButton(x, buttonY, buttonWidth, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.waypoint.cancel"), this::onClose));
		x += buttonWidth + gap;
		if (editing != null) {
			addRenderableWidget(new SinanButton(x, buttonY, buttonWidth, ROW_HEIGHT,
					Component.translatable("screen.sinanmap.waypoint.delete"), this::delete));
			x += buttonWidth + gap;
		}
		saveButton = new SinanButton(x, buttonY, buttonWidth, ROW_HEIGHT,
				Component.translatable("screen.sinanmap.waypoint.save"), this::save);
		addRenderableWidget(saveButton);

		setInitialFocus(nameBox);
	}

	private void layout() {
		rowGap = ROW_GAP;
		groupRowCount = GROUP_ROWS;
		while (true) {
			computeTops();
			if (formHeight <= height - 4
					|| (rowGap <= MIN_ROW_GAP && groupRowCount <= MIN_GROUP_ROWS)) {
				break;
			}
			if (rowGap > MIN_ROW_GAP) {
				rowGap--;
			} else {
				groupRowCount--;
			}
		}
	}

	private void computeTops() {
		nameTop = HEADER_HEIGHT;
		shortTop = nameTop + ROW_HEIGHT + rowGap;
		groupTop = shortTop + ROW_HEIGHT + rowGap;
		coordTop = groupTop + (groupRowCount + 1) * GROUP_ROW_HEIGHT + rowGap;
		colorTop = coordTop + ROW_HEIGHT + rowGap;
		buttonTop = colorTop + ROW_HEIGHT + rowGap;
		formHeight = buttonTop + ROW_HEIGHT + BOTTOM_PAD;
	}

	private int formTop() {
		return Math.max(4, (height - formHeight) / 2);
	}

	private int contentLeft() {
		return Math.max(4, (width - CONTENT_WIDTH) / 2);
	}

	private int inputLeft() {
		return contentLeft() + LABEL_WIDTH;
	}

	private static int rowTextY(int rowTop) {
		return rowTop + ROW_TEXT_OFFSET;
	}

	private EditBox coordinateBox(int x, int y, int boxWidth, int value) {
		EditBox box = new SinanEditBox(font, x, y, boxWidth, ROW_HEIGHT, Component.literal(""));
		box.setMaxLength(9);
		box.setHint(Component.literal(String.valueOf(value)));
		addRenderableWidget(box);
		return box;
	}

	private static int coordinate(EditBox box, int fallback) {
		String text = box.getValue().strip();
		if (text.isEmpty() || text.equals("-")) {
			return fallback;
		}
		try {
			return Integer.parseInt(text);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, width, height, 0xC0000000);

		layout();
		int top = formTop();
		graphics.centeredText(font, title, width / 2, top + TITLE_TOP, 0xFFFFFFFF);

		saveButton.active = !nameBox.getValue().isBlank();

		rowLabel(graphics, "screen.sinanmap.waypoint.name", top + nameTop);
		rowLabel(graphics, "screen.sinanmap.waypoint.short_name", top + shortTop);
		drawGroupTitle(graphics, top);
		drawGroupList(graphics, mouseX, mouseY, top);
		rowLabel(graphics, "screen.sinanmap.waypoint.coord", top + coordTop);
		drawColorRow(graphics, top, mouseX, mouseY);
		layoutColorPanel(top);

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		colorPicker.render(graphics);
		updateCursor(graphics, mouseX, mouseY);
	}

	private void updateCursor(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int dragKind = colorPicker.dragKind();
		if (dragKind != ColorPicker.DRAG_NONE) {
			graphics.requestCursor(dragKind == ColorPicker.DRAG_SV
					? CursorTypes.CROSSHAIR : CursorTypes.RESIZE_EW);
			return;
		}
		if (colorPicker.contains(mouseX, mouseY)) {
			int hover = colorPicker.hoverKind(mouseX, mouseY);
			CursorType onPanel = hover == ColorPicker.DRAG_SV ? CursorTypes.CROSSHAIR
					: hover == ColorPicker.DRAG_HUE ? CursorTypes.RESIZE_EW : CursorTypes.ARROW;
			graphics.requestCursor(onPanel);
			return;
		}
		CursorType cursor = CursorTypes.ARROW;
		if (pointsAtInput(mouseX, mouseY)) {
			cursor = CursorTypes.IBEAM;
		} else if (pointsAtWidget(mouseX, mouseY)
				|| groupIndexAt(mouseX, mouseY) >= 0
				|| inside(mouseX, mouseY, inputLeft(), groupInputTop, FIELD_WIDTH, GROUP_ROW_HEIGHT)
				|| inside(mouseX, mouseY, previewLeft - 1, previewTop - 1, PREVIEW_SIZE + 2, PREVIEW_SIZE + 2)) {
			cursor = CursorTypes.POINTING_HAND;
		}
		graphics.requestCursor(cursor);
	}

	private boolean pointsAtInput(double mouseX, double mouseY) {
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

	private void drawColorRow(GuiGraphicsExtractor graphics, int top, int mouseX, int mouseY) {
		rowLabel(graphics, "screen.sinanmap.waypoint.color", top + colorTop);
		previewLeft = inputLeft();
		previewTop = top + colorTop;
		boolean hovered = inside(mouseX, mouseY, previewLeft, previewTop, PREVIEW_SIZE, PREVIEW_SIZE);
		SinanStyle.outline(graphics, previewLeft, previewTop, PREVIEW_SIZE, PREVIEW_SIZE,
				hovered || colorPicker.isOpen() ? SinanStyle.BORDER_HOVER : SinanStyle.BORDER_IDLE);
		graphics.fill(previewLeft + 1, previewTop + 1,
				previewLeft + PREVIEW_SIZE - 1, previewTop + PREVIEW_SIZE - 1, color);
	}

	private void layoutColorPanel(int top) {
		int panelWidth = colorPicker.width();
		int panelHeight = colorPicker.height();
		int colorRowTop = top + colorTop;
		int below = colorRowTop + ROW_HEIGHT + 4;
		int panelTopWanted = below + panelHeight <= height - 4
				? below
				: colorRowTop - 4 - panelHeight;
		int panelTop = (int) Math.clamp(panelTopWanted, 4, Math.max(4, height - panelHeight - 4));
		int panelLeft = Math.clamp(previewLeft, 4, Math.max(4, width - panelWidth - 4));
		colorPicker.setPosition(panelLeft, panelTop);
	}

	private static String hex(int argb) {
		return "#%06X".formatted(argb & 0xFFFFFF);
	}

	private void onColorTextChanged(String text) {
		if (syncingColorText) {
			return;
		}
		String digits = text.strip();
		if (digits.startsWith("#")) {
			digits = digits.substring(1);
		}
		if (digits.length() != 6) {
			return;
		}
		int parsed;
		try {
			parsed = Integer.parseInt(digits, 16);
		} catch (NumberFormatException e) {
			return;
		}
		color = 0xFF000000 | parsed;
		colorPicker.setColor(color);
	}

	private void syncColorFromPicker() {
		color = colorPicker.color();
		setColorText(hex(color));
	}

	private void setColorText(String text) {
		syncingColorText = true;
		try {
			colorBox.setValue(text);
		} finally {
			syncingColorText = false;
		}
	}

	private boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}

	private int groupListLeft() {
		return inputLeft();
	}

	private static final int GROUP_TEXT_INSET = 4;

	private boolean insideGroupColumn(double mouseX, double mouseY, int y) {
		return inside(mouseX, mouseY, groupListLeft(), y, FIELD_WIDTH, GROUP_ROW_HEIGHT);
	}

	private void drawGroupTitle(GuiGraphicsExtractor graphics, int top) {
		graphics.text(font, Component.translatable("screen.sinanmap.waypoint.group"),
				contentLeft(), groupRowTextY(top + groupTop), 0xFFA0A0A0, false);
	}

	private int groupIndexAt(double mouseX, double mouseY) {
		for (int i = 0; i < groupRows.size(); i++) {
			int[] row = groupRows.get(i);
			if (insideGroupColumn(mouseX, mouseY, row[0])) {
				return i;
			}
		}
		return -1;
	}

	private void drawGroupList(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int top) {
		String dimension = currentDimension();
		groupRows.clear();
		groupNames.clear();
		List<String> groups = WaypointManager.instance().groupsIn(Minecraft.getInstance(), dimension);
		if (!groups.contains(group)) {
			groups.add(group);
		}
		int left = groupListLeft();
		int listTop = top + groupTop;
		int viewport = groupRowCount * GROUP_ROW_HEIGHT;
		int content = groups.size() * GROUP_ROW_HEIGHT;
		groupScrollTarget = Math.clamp(groupScrollTarget, 0.0, Math.max(0, content - viewport));
		tickGroupScroll();

		int y = listTop - (int) Math.round(groupScroll);
		graphics.enableScissor(left, listTop, left + FIELD_WIDTH, listTop + viewport);
		for (String name : groups) {
			boolean selected = !typingGroup && name.equals(group);
			boolean hovered = insideGroupColumn(mouseX, mouseY, y);
			if (selected) {
				graphics.fill(left, y, left + FIELD_WIDTH, y + GROUP_ROW_HEIGHT, 0x40FFFFFF);
			} else if (hovered) {
				graphics.fill(left, y, left + FIELD_WIDTH, y + GROUP_ROW_HEIGHT, 0x20FFFFFF);
			}
			graphics.text(font, name, left + GROUP_TEXT_INSET, groupRowTextY(y),
					selected ? 0xFFFFFFFF : 0xFFC8C8C8, false);
			if (y >= listTop && y + GROUP_ROW_HEIGHT <= listTop + viewport) {
				groupRows.add(new int[] {y, y + GROUP_ROW_HEIGHT});
				groupNames.add(name);
			}
			y += GROUP_ROW_HEIGHT;
		}
		graphics.disableScissor();
		drawGroupScrollbar(graphics, left, listTop, viewport, content);
		drawGroupInput(graphics, mouseX, mouseY, left,
				content <= viewport ? y : listTop + viewport);
	}

	private void drawGroupScrollbar(GuiGraphicsExtractor graphics, int left, int listTop,
			int viewport, int content) {
		int maxScroll = content - viewport;
		if (maxScroll <= 0) {
			return;
		}
		int barHeight = Math.max(8, Math.round(viewport * viewport / (float) content));
		int barY = listTop + Math.round((viewport - barHeight) * (float) (groupScroll / maxScroll));
		int right = left + FIELD_WIDTH;
		graphics.fill(right - 3, listTop, right - 2, listTop + viewport, 0x20FFFFFF);
		graphics.fill(right - 3, barY, right - 2, barY + barHeight, 0x80FFFFFF);
	}

	private void tickGroupScroll() {
		if (Math.abs(groupScrollTarget - groupScroll) < 0.5) {
			groupScroll = groupScrollTarget;
			groupScrollNanos = 0L;
			return;
		}
		long now = System.nanoTime();
		double dt = groupScrollNanos == 0L ? 1.0 / 60.0 : (now - groupScrollNanos) / 1.0e9;
		groupScrollNanos = now;
		double factor = 1.0 - Math.exp(-Math.clamp(dt, 0.0, 0.1) / GROUP_SCROLL_TIME_CONSTANT);
		groupScroll += (groupScrollTarget - groupScroll) * factor;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (inside(mouseX, mouseY, groupListLeft(), groupTopOfList(), FIELD_WIDTH,
				groupRowCount * GROUP_ROW_HEIGHT)) {
			groupScrollTarget -= vertical * GROUP_ROW_HEIGHT * 2.0;
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	private int groupTopOfList() {
		return formTop() + groupTop;
	}

	private void drawGroupInput(GuiGraphicsExtractor graphics, double mouseX, double mouseY, int left, int y) {
		groupInputTop = y;
		boolean hovered = insideGroupColumn(mouseX, mouseY, y);
		graphics.fill(left, y, left + FIELD_WIDTH, y + GROUP_ROW_HEIGHT,
				typingGroup ? 0x40FFFFFF : hovered ? 0x28FFFFFF : 0x18FFFFFF);
		if (typingGroup || !groupInput.isEmpty()) {
			graphics.text(font, groupInput, left + GROUP_TEXT_INSET, groupRowTextY(y), 0xFFFFFFFF, false);
		} else {
			graphics.text(font, Component.translatable("screen.sinanmap.waypoint.group_new_hint").getString(),
					left + GROUP_TEXT_INSET, groupRowTextY(y), 0xFF8A8A8A, false);
		}
		if (typingGroup) {
			int caretX = left + GROUP_TEXT_INSET + font.width(groupInput);
			if (System.nanoTime() / 500_000_000L % 2L == 0L) {
				graphics.fill(caretX, groupRowTextY(y), caretX + 1,
						groupRowTextY(y) + font.lineHeight, 0xFFFFFFFF);
			}
		}
	}

	private int groupRowTextY(int rowY) {
		return rowY + (GROUP_ROW_HEIGHT - font.lineHeight) / 2;
	}

	private void rowLabel(GuiGraphicsExtractor graphics, String key, int rowTop) {
		graphics.text(font, Component.translatable(key), contentLeft(), rowTextY(rowTop), 0xFFA0A0A0, false);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();

		if (colorPicker.isOpen()) {
			if (colorPicker.mouseClicked(mouseX, mouseY)) {
				syncColorFromPicker();
				return true;
			}
			colorPicker.close();
			return true;
		}
		if (inside(mouseX, mouseY, previewLeft - 1, previewTop - 1, PREVIEW_SIZE + 2, PREVIEW_SIZE + 2)) {
			colorPicker.setColor(color);
			colorPicker.open();
			return true;
		}
		int groupRow = groupIndexAt(mouseX, mouseY);
		if (groupRow >= 0) {
			stopTypingGroup();
			group = groupNames.get(groupRow);
			return true;
		}
		if (insideGroupColumn(mouseX, mouseY, groupInputTop)) {
			startTypingGroup();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (colorPicker.dragKind() != ColorPicker.DRAG_NONE) {
			colorPicker.mouseDragged(event.x(), event.y());
			syncColorFromPicker();
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		colorPicker.mouseReleased();
		return super.mouseReleased(event);
	}

	private void startTypingGroup() {
		if (!typingGroup) {
			typingGroup = true;
			groupInput = "";
			setFocused(null);
		}
	}

	private void stopTypingGroup() {
		if (typingGroup) {
			typingGroup = false;
			groupInput = "";
			setFocused(nameBox);
		}
	}

	private void commitGroupInput() {
		String typed = groupInput.strip();
		stopTypingGroup();
		if (!typed.isEmpty()) {
			group = typed;
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (typingGroup) {
			if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
				commitGroupInput();
				return true;
			}
			if (event.key() == GLFW.GLFW_KEY_BACKSPACE) {
				if (!groupInput.isEmpty()) {
					groupInput = groupInput.substring(0, groupInput.length() - 1);
				}
				return true;
			}
			if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
				stopTypingGroup();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (typingGroup) {
			if (event.isAllowedChatCharacter() && groupInput.length() < Waypoint.MAX_GROUP_LENGTH) {
				groupInput += event.codepointAsString();
			}
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(parent);
	}

	private String currentDimension() {
		Minecraft minecraft = Minecraft.getInstance();
		if (editing != null) {
			return editing.pos().dimension();
		}
		if (createdPos != null) {
			return createdPos.dimension();
		}
		return minecraft.level == null ? "" : minecraft.level.dimension().identifier().toString();
	}

	private void save() {
		Minecraft minecraft = Minecraft.getInstance();
		WaypointManager manager = WaypointManager.instance();
		String name = nameBox.getValue().strip();
		if (name.isEmpty()) {
			return;
		}
		if (typingGroup) {
			commitGroupInput();
		}
		String shortName = shortBox.getValue().strip();
		WorldPos base = editing != null ? editing.pos() : createdPos;
		if (base == null) {
			return;
		}
		WorldPos pos = new WorldPos(base.dimension(),
				coordinate(boxX, base.blockX()),
				coordinate(boxY, base.blockY()),
				coordinate(boxZ, base.blockZ()));
		if (editing != null) {
			manager.update(minecraft, editing.withName(name).withShortName(shortName)
					.withGroup(group).withPos(pos).withColor(color));
		} else {
			manager.create(minecraft, name, pos, group, color, shortName);
		}
		onClose();
	}

	private void delete() {
		if (editing != null) {
			WaypointManager.instance().remove(Minecraft.getInstance(), editing.id());
		}
		onClose();
	}
}
