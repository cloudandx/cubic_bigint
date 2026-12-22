package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes the 30M brightness clamp and vertical Y-range check in LevelReader. */
@Mixin(LevelReader.class)
public interface LevelReaderMixin {
	@Inject(
		method = "getMaxLocalRawBrightness(Lnet/minecraft/core/BlockPos;I)I",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$unboundedMaxLocalRawBrightness(
		BlockPos pos,
		int skyDarkening,
		CallbackInfoReturnable<Integer> cir
	) {
		cir.setReturnValue(((LevelReader) this).getRawBrightness(pos, skyDarkening));
	}

	@Inject(
		method = "hasChunksAt(IIIIII)Z",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$unboundedVerticalHasChunksAt(
		int x0,
		int y0,
		int z0,
		int x1,
		int y1,
		int z1,
		CallbackInfoReturnable<Boolean> cir
	) {
		cir.setReturnValue(((LevelReader) this).hasChunksAt(x0, z0, x1, z1));
	}
}
