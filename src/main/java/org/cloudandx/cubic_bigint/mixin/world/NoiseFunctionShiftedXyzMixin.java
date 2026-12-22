package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applies OriginShiftedNoise offsets before scaling in NoiseFunction.ShiftedXyzSampler. */
@Mixin(NoiseFunction.ShiftedXyzSampler.class)
public abstract class NoiseFunctionShiftedXyzMixin {
	@Shadow
	@Final
	private DensitySampler shiftX;

	@Shadow
	@Final
	private DensitySampler shiftY;

	@Shadow
	@Final
	private DensitySampler shiftZ;

	@Shadow
	@Final
	private Noise noise;

	@Shadow
	@Final
	private double xzScale;

	@Shadow
	@Final
	private double yScale;

	@Inject(method = "sampleVolume", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$sampleVolumeWithOrigin(
		SamplerContext context,
		DensityBuffer outputBuffer,
		DensityVolume volume,
		CallbackInfo ci
	) {
		if (!(this.noise instanceof OriginShiftedNoise shifted)) {
			return;
		}
		BigOriginAnchor origin = shifted.currentOrigin();
		if (origin.isZero()) {
			return;
		}
		Noise delegate = shifted.delegate();
		double ox = origin.noiseOffsetX();
		double oy = origin.noiseOffsetY();
		double oz = origin.noiseOffsetZ();

		this.shiftX.sampleVolume(context, outputBuffer, volume);
		try (ScopedDensityBuffer shiftYBuffer = context.acquireBuffer(volume)) {
			this.shiftY.sampleVolume(context, shiftYBuffer, volume);
			try (ScopedDensityBuffer shiftZBuffer = context.acquireBuffer(volume)) {
				this.shiftZ.sampleVolume(context, shiftZBuffer, volume);
				int index = 0;
				for (int x = 0; x < volume.sizeX(); x++) {
					double baseNoiseX = (volume.blockX(x) + ox) * this.xzScale;
					for (int z = 0; z < volume.sizeZ(); z++) {
						double baseNoiseZ = (volume.blockZ(z) + oz) * this.xzScale;
						for (int y = 0; y < volume.sizeY(); y++) {
							double noiseX = baseNoiseX + outputBuffer.get(index);
							double noiseY = (volume.blockY(y) + oy) * this.yScale + shiftYBuffer.get(index);
							double noiseZ = baseNoiseZ + shiftZBuffer.get(index);
							outputBuffer.set(index, delegate.get(noiseX, noiseY, noiseZ));
							index++;
						}
					}
				}
			}
		}
		ci.cancel();
	}

	@Inject(method = "sampleValue", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$sampleValueWithOrigin(
		SamplerContext context,
		int blockX,
		int blockY,
		int blockZ,
		CallbackInfoReturnable<Float> cir
	) {
		if (!(this.noise instanceof OriginShiftedNoise shifted)) {
			return;
		}
		BigOriginAnchor origin = shifted.currentOrigin();
		if (origin.isZero()) {
			return;
		}
		double x = (blockX + origin.noiseOffsetX()) * this.xzScale + this.shiftX.sampleValue(context, blockX, blockY, blockZ);
		double y = (blockY + origin.noiseOffsetY()) * this.yScale + this.shiftY.sampleValue(context, blockX, blockY, blockZ);
		double z = (blockZ + origin.noiseOffsetZ()) * this.xzScale + this.shiftZ.sampleValue(context, blockX, blockY, blockZ);
		cir.setReturnValue(shifted.delegate().get(x, y, z));
	}
}
