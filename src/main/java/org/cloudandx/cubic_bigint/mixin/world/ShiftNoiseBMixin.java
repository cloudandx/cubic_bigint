package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.generator.ShiftNoiseFunction;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.mc.CubicOriginAwareVolumeNoise;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applies transposed (originZ, originX, 0) origin offsets in ShiftNoiseFunction.ShiftB. */
@Mixin(ShiftNoiseFunction.ShiftB.class)
public abstract class ShiftNoiseBMixin {
	@Shadow
	@Final
	private Holder<NormalNoise> offsetNoise;

	@Inject(method = "compileSampler", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$compileTransposedOriginSampler(
		DensityFunction.CompileContext context,
		CallbackInfoReturnable<DensitySampler> cir
	) {
		Noise rawNoise = context.createNoiseSampler(this.offsetNoise);
		if (!(rawNoise instanceof OriginShiftedNoise shifted)) {
			return;
		}
		Noise delegate = shifted.delegate();
		cir.setReturnValue(new DensitySampler() {
			@Override
			public void sampleVolume(SamplerContext samplerContext, DensityBuffer outputBuffer, DensityVolume volume) {
				BigOriginAnchor origin = shifted.currentOrigin();
				if (origin.isZero()
					|| (CubicOriginAwareVolumeNoise.class.isAssignableFrom(PerlinNoise.class)
						&& (delegate instanceof NoiseStack || delegate instanceof PerlinNoise))) {
					DensityVolume transposedVolume = new DensityVolume(
						volume.sizeZ(), volume.sizeX(), 1,
						volume.minBlockZ(), volume.minBlockX(), 0,
						volume.stepBlockZ(), volume.stepBlockX(), 1
					);
					try (ScopedDensityBuffer transposedBuffer = samplerContext.acquireBuffer(transposedVolume)) {
						transposedBuffer.fill(0.0F);
						BigOriginAnchor transposedOrigin = origin.isZero()
							? null
							: BigOriginAnchor.ofSparseChunkOrigin(
								origin.sparseOriginChunkZ(),
								origin.sparseOriginChunkX(),
								SparseBigInt.ZERO
							);
						BigOriginAnchor previous = BigOriginManager.setVolumeNoiseOrigin(transposedOrigin);
						try {
							delegate.addToVolume(transposedBuffer, transposedVolume, 0.25, 0.25, 4.0F);
						} finally {
							BigOriginManager.restoreVolumeNoiseOrigin(previous);
						}
						for (int x = 0; x < volume.sizeX(); x++) {
							for (int z = 0; z < volume.sizeZ(); z++) {
								float value = transposedBuffer.get(transposedVolume.indexUnchecked(z, x, 0));
								outputBuffer.setRange(volume.indexUnchecked(x, 0, z), volume.sizeY(), value);
							}
						}
					}
					return;
				}
				double ox = origin.noiseOffsetX();
				double oz = origin.noiseOffsetZ();
				for (int x = 0; x < volume.sizeX(); x++) {
					double scaledX = (volume.blockX(x) + ox) * 0.25;
					for (int z = 0; z < volume.sizeZ(); z++) {
						double scaledZ = (volume.blockZ(z) + oz) * 0.25;
						float value = delegate.get(scaledZ, scaledX, 0.0) * 4.0F;
						outputBuffer.setRange(volume.indexUnchecked(x, 0, z), volume.sizeY(), value);
					}
				}
			}

			@Override
			public float sampleValue(SamplerContext samplerContext, int blockX, int blockY, int blockZ) {
				BigOriginAnchor origin = shifted.currentOrigin();
				if (origin.isZero()) {
					return delegate.get(blockZ * 0.25, blockX * 0.25, 0.0) * 4.0F;
				}
				return delegate.get(
					(blockZ + origin.noiseOffsetZ()) * 0.25,
					(blockX + origin.noiseOffsetX()) * 0.25,
					0.0
				) * 4.0F;
			}
		});
	}
}
