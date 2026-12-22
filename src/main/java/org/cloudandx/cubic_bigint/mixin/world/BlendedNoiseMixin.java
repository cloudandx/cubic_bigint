package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.BinaryFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.ClampFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.LerpFunction;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wraps BlendedNoise FBM samplers with OriginShiftedNoise for origin-rebased terrain generation. */
@Mixin(BlendedNoise.class)
public abstract class BlendedNoiseMixin {
	@Shadow
	@Final
	private double xzFactor;

	@Shadow
	@Final
	private double yFactor;

	@Shadow
	public abstract BlendedNoise.FbmSet createFbmSet(RandomSource random);

	@Shadow
	private double xzMultiplier() {
		throw new AssertionError();
	}

	@Shadow
	private double yMultiplier() {
		throw new AssertionError();
	}

	@Inject(
		method = "compileSampler(Lnet/minecraft/util/RandomSource;)Lnet/minecraft/world/level/levelgen/densityfunction/DensitySampler;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$wrapBlendedFbmNoise(
		RandomSource random,
		CallbackInfoReturnable<DensitySampler> cir
	) {
		ResourceKey<Level> dimension = BigOriginManager.currentRandomStateDimension();
		if (dimension == null) {
			return;
		}
		BlendedNoise.FbmSet fbms = this.createFbmSet(random);
		double xzMultiplier = this.xzMultiplier();
		double yMultiplier = this.yMultiplier();
		DensitySampler minLimitNoise = new NoiseFunction.Sampler(
			OriginShiftedNoise.wrap(fbms.minLimitNoise(), dimension),
			xzMultiplier,
			yMultiplier
		);
		DensitySampler maxLimitNoise = new NoiseFunction.Sampler(
			OriginShiftedNoise.wrap(fbms.maxLimitNoise(), dimension),
			xzMultiplier,
			yMultiplier
		);
		DensitySampler mainNoise = new NoiseFunction.Sampler(
			OriginShiftedNoise.wrap(fbms.mainNoise(), dimension),
			xzMultiplier / this.xzFactor,
			yMultiplier / this.yFactor
		);
		DensitySampler choice = new ClampFunction.Sampler(
			new BinaryFunction.ConstAddSampler(mainNoise, 0.5F),
			0.0F,
			1.0F
		);
		cir.setReturnValue(new LerpFunction.Sampler(choice, minLimitNoise, maxLimitNoise));
	}
}
