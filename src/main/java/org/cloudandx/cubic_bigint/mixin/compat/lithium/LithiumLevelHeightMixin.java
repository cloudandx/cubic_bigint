package org.cloudandx.cubic_bigint.mixin.compat.lithium;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps Level.isOutsideBuildHeight false when Lithium's inline_height mixin overrides it. */
@Mixin(value = Level.class, priority = 1100)
public abstract class LithiumLevelHeightMixin {
	@Inject(method = "isOutsideBuildHeight(I)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedLithiumOutsideHeightY(int blockY, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}

	@Inject(method = "isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedLithiumOutsideHeightPos(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}
}
