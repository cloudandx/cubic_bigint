package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies vertical world-origin shifts to Y-axis clamped density gradients and lifts Overworld
 * top/bottom slide clamps inside Far Lands regions when enabled.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.densityfunction.generator.GradientFunction$ClampedSampler")
public abstract class GradientFunctionClampedSamplerMixin {
	@Shadow
	@Final
	private Direction.Axis axis;

	@Shadow
	@Final
	private int fromCoordinate;

	@Shadow
	@Final
	private int minCoordinate;

	@Shadow
	@Final
	private int maxCoordinate;

	@Shadow
	@Final
	private float fromValue;

	@Shadow
	@Final
	private float coordinateFactor;

	@Inject(method = "compute(I)F", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$applyOriginAndFarLandsSlide(int coordinate, CallbackInfoReturnable<Float> cir) {
		if (this.axis != Direction.Axis.Y) {
			return;
		}
		boolean liftTop = BigOriginManager.shouldLiftModernTopSlide();
		if (liftTop
			&& this.fromValue == 1.0F
			&& this.coordinateFactor < 0.0F
			&& this.minCoordinate >= 200
			&& this.maxCoordinate >= 256
			&& this.maxCoordinate <= 320) {
			cir.setReturnValue(1.0F);
			return;
		}
		boolean liftBottom = BigOriginManager.shouldLiftModernBottomSlide();
		if (liftBottom
			&& this.fromValue == 0.0F
			&& this.coordinateFactor > 0.0F
			&& this.minCoordinate >= -64
			&& this.minCoordinate <= -40
			&& this.maxCoordinate <= 0) {
			cir.setReturnValue(1.0F);
			return;
		}

		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		if (origin.sparseOriginChunkY().isZero()) {
			return;
		}

		SparseBigInt worldY = origin.sparseOriginBlockY().add(coordinate);
		int clamped;
		if (worldY.compareTo(SparseBigInt.of(this.maxCoordinate)) >= 0) {
			clamped = this.maxCoordinate;
		} else if (worldY.compareTo(SparseBigInt.of(this.minCoordinate)) <= 0) {
			clamped = this.minCoordinate;
		} else {
			clamped = (int) worldY.longValue();
		}
		cir.setReturnValue(this.fromValue + (float) (clamped - this.fromCoordinate) * this.coordinateFactor);
	}
}
