package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets PathNavigationRegion read blocks and fluids outside vanilla [minY, maxY] bounds. */
@Mixin(value = PathNavigationRegion.class, priority = 1100)
public abstract class PathNavigationRegionMixin {
	@Shadow
	private ChunkAccess getChunk(BlockPos pos) {
		throw new AssertionError();
	}

	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		PathNavigationRegion self = (PathNavigationRegion) (Object) this;
		int y = pos.getY();
		if (y < self.getMinY() || y > self.getMaxY()) {
			cir.setReturnValue(this.getChunk(pos).getBlockState(pos));
		}
	}

	@Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedFluidState(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
		PathNavigationRegion self = (PathNavigationRegion) (Object) this;
		int y = pos.getY();
		if (y < self.getMinY() || y > self.getMaxY()) {
			cir.setReturnValue(this.getChunk(pos).getFluidState(pos));
		}
	}
}
