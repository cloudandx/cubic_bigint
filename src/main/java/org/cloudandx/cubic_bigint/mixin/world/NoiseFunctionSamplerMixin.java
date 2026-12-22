package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applies OriginShiftedNoise offsets before scaling in NoiseFunction.Sampler.sampleValue. */
@Mixin(NoiseFunction.Sampler.class)
public abstract class NoiseFunctionSamplerMixin {
	@Shadow
	@Final
	private Noise noise;

	@Shadow
	@Final
	private double xzScale;

	@Shadow
	@Final
	private double yScale;

	@Inject(method = "sampleValue", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$sampleWithOriginOffset(
		SamplerContext context,
		int blockX,
		int blockY,
		int blockZ,
		CallbackInfoReturnable<Float> cir
	) {
		if (this.noise instanceof OriginShiftedNoise shifted) {
			BigOriginAnchor origin = shifted.currentOrigin();
			if (!origin.isZero()) {
				double ox = origin.noiseOffsetX();
				double oy = origin.noiseOffsetY();
				double oz = origin.noiseOffsetZ();
				if (Double.isFinite(ox) && Double.isFinite(oy) && Double.isFinite(oz)) {
					double sx = (blockX + ox) * this.xzScale;
					double sy = (blockY + oy) * this.yScale;
					double sz = (blockZ + oz) * this.xzScale;
					if (Double.isFinite(sx) && Double.isFinite(sy) && Double.isFinite(sz)) {
						float val = shifted.delegate().get(sx, sy, sz);
						if (Float.isFinite(val)) {
							cir.setReturnValue(val);
							return;
						}
					}
				}
				FarLandsMode mode = BigOriginManager.currentFarLandsMode();
				double safeX = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockX(), blockX, this.xzScale, mode, false);
				double safeY = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockY(), blockY, this.yScale, mode, true);
				double safeZ = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockZ(), blockZ, this.xzScale, mode, false);
				float fallback = shifted.delegate().get(safeX, safeY, safeZ);
				cir.setReturnValue(Float.isFinite(fallback) ? fallback : 0.0F);
			}
		}
	}
}
