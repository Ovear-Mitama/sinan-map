package sinanmap.client.gui;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public final class SinanCycleButton<T> extends SinanButton {

	private final Component label;
	private final List<T> values;
	private final Function<T, String> valueText;
	private final Consumer<T> onChange;

	private T value;

	public SinanCycleButton(int x, int y, int width, int height, Component label,
			List<T> values, T value, Function<T, String> valueText, Consumer<T> onChange) {
		super(x, y, width, height, label, () -> {
		});
		this.label = label;
		this.values = values;
		this.valueText = valueText;
		this.onChange = onChange;
		this.value = value;
		refreshMessage();
	}

	@Override
	public void onPress(InputWithModifiers modifiers) {
		cycle(1);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 1 && isMouseOver(event.x(), event.y())) {
			cycle(-1);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void cycle(int step) {
		if (values.isEmpty()) {
			return;
		}
		int index = values.indexOf(value);
		if (index < 0) {
			index = 0;
		}
		T next = values.get(Math.floorMod(index + step, values.size()));
		value = next;
		refreshMessage();
		onChange.accept(next);
	}

	private void refreshMessage() {
		setMessage(Component.literal(label.getString() + ": " + valueText.apply(value)));
	}
}
