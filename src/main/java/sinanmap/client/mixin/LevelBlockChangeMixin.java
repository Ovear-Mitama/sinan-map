package sinanmap.client.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import sinanmap.client.map.data.ClientChunkColorProvider;

@Mixin(Level.class)
public class LevelBlockChangeMixin {

	@Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
			at = @At("RETURN"))
	private void sinanmap$recordBlockChange(BlockPos pos, BlockState state, int flags, int recursionLeft,
			CallbackInfoReturnable<Boolean> info) {
		if (info.getReturnValueZ()) {
			ClientChunkColorProvider.recordBlockChange(pos.getX() >> 4, pos.getZ() >> 4);
		}
	}
}
