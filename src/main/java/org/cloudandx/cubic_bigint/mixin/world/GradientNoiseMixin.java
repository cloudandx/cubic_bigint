package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.SharedConstants;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies authentic 1.18.2+ (64-bit Mth.lfloor), Beta 1.8-1.12.2, Beta 1.7.3 (unwrapped),
 * or exact mod-256 coordinate wrapping to vanilla GradientNoise based on the active FarLandsMode.
 */
@Mixin(GradientNoise.class)
public abstract class GradientNoiseMixin {
	@Inject(method = "wrap(D)D", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$wrapForFarLandsMode(double x, CallbackInfoReturnable<Double> cir) {
		if (SharedConstants.DEBUG_ENABLE_FARLANDS) {
			cir.setReturnValue(x);
			return;
		}
		cir.setReturnValue(BigOriginManager.wrapGradientCoordinate(x, BigOriginManager.currentFarLandsMode()));
	}
}
