package sinanmap.client.map.settings;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.network.chat.Component;

import sinanmap.client.gui.SinanSlider;

final class StepSlider<T> extends SinanSlider {

	private final Component label;
	private final List<T> steps;
	private final Function<T, String> valueText;
	private final Consumer<T> onChange;

	StepSlider(int x, int y, int width, int height, Component label, List<T> steps,
			T value, Function<T, String> valueText, Consumer<T> onChange) {
		super(x, y, width, height, label, normalize(value, steps));
		this.label = label;
		this.steps = steps;
		this.valueText = valueText;
		this.onChange = onChange;
		updateMessage();
	}

	private static <T> double normalize(T value, List<T> steps) {
		int index = Math.max(0, steps.indexOf(value));
		return steps.size() <= 1 ? 0.0 : index / (double) (steps.size() - 1);
	}

	private int index() {
		return Math.clamp((int) Math.round(value * (steps.size() - 1)), 0, steps.size() - 1);
	}

	@Override
	protected void updateMessage() {
		setMessage(Component.literal(label.getString() + ": " + valueText.apply(steps.get(index()))));
	}

	@Override
	protected void applyValue() {
		value = steps.size() <= 1 ? 0.0 : index() / (double) (steps.size() - 1);
		onChange.accept(steps.get(index()));
	}
}
