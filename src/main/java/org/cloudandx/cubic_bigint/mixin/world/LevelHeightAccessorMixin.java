package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelHeightAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes build-height restrictions from LevelHeightAccessor inside/outside height checks. */
@Mixin(LevelHeightAccessor.class)
public interface LevelHeightAccessorMixin {
	@Inject(method = "isOutsideBuildHeight(I)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$neverOutsideBuildHeightY(int blockY, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}

	@Inject(method = "isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$neverOutsideBuildHeightPos(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}

	@Inject(method = "isInsideBuildHeight(I)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$alwaysInsideBuildHeightY(int blockY, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isInsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$alwaysInsideBuildHeightPos(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}
}
