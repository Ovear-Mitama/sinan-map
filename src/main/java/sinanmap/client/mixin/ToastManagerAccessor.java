package sinanmap.client.mixin;

import java.util.BitSet;

import net.minecraft.client.gui.components.toasts.ToastManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ToastManager.class)
public interface ToastManagerAccessor {

	@Accessor("occupiedSlots")
	BitSet sinanmap$occupiedSlots();
}
