package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.cloudandx.cubic_bigint.worldgen.CustomCubicChunkGenerator;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracks the owning dimension on RandomState and wraps created Noise samplers with OriginShiftedNoise. */
@Mixin(RandomState.class)
public abstract class RandomStateMixin {
	@Unique
	private @Nullable ResourceKey<Level> cubicBigInt$dimension;

	@Inject(method = "createForGenerator", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$pushDimensionContext(
		HolderGetter<NormalNoise> noises,
		long seed,
		ChunkGenerator generator,
		LevelHeightAccessor heightAccessor,
		CallbackInfoReturnable<RandomState> cir
	) {
		boolean pushed = false;
		if (heightAccessor instanceof Level level) {
			BigOriginManager.pushRandomStateDimension(level.dimension());
			pushed = true;
		}
		if (generator instanceof CustomCubicChunkGenerator customGen) {
			try {
				VerticalAnchor.Context anchors = VerticalAnchor.Context.from(generator, heightAccessor);
				var effective = customGen.effectiveNoiseSettings();
				RandomState state = new RandomState(
					noises,
					seed,
					effective.useLegacyRandomSource(),
					effective.noiseRouter(),
					anchors
				);
				cir.setReturnValue(state);
			} finally {
				if (pushed) {
					BigOriginManager.popRandomStateDimension();
				}
			}
		}
	}

	@Inject(method = "createForGenerator", at = @At("RETURN"))
	private static void cubicBigInt$popDimensionContext(
		HolderGetter<NormalNoise> noises,
		long seed,
		ChunkGenerator generator,
		LevelHeightAccessor heightAccessor,
		CallbackInfoReturnable<RandomState> cir
	) {
		if (heightAccessor instanceof Level) {
			BigOriginManager.popRandomStateDimension();
		}
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$captureDimension(
		HolderGetter<NormalNoise> noises,
		long seed,
		boolean useLegacyRandom,
		NoiseRouter router,
		VerticalAnchor.Context verticalAnchors,
		CallbackInfo ci
	) {
		this.cubicBigInt$dimension = BigOriginManager.currentRandomStateDimension();
	}

	@Inject(method = "getOrCreateNoise", at = @At("RETURN"), cancellable = true)
	private void cubicBigInt$wrapNoiseWithOrigin(
		ResourceKey<NormalNoise> noiseKey,
		CallbackInfoReturnable<Noise> cir
	) {
		Noise noise = cir.getReturnValue();
		if (noise == null || noise instanceof OriginShiftedNoise) {
			return;
		}
		ResourceKey<Level> dim = this.cubicBigInt$dimension != null
			? this.cubicBigInt$dimension
			: BigOriginManager.currentRandomStateDimension();
		if (dim != null) {
			cir.setReturnValue(OriginShiftedNoise.wrap(noise, dim));
		}
	}

	@Inject(method = "getSampler", at = @At("HEAD"))
	private void cubicBigInt$pushBeforeCompileSampler(
		DensityFunction function,
		CallbackInfoReturnable<DensitySampler> cir
	) {
		if (this.cubicBigInt$dimension != null) {
			BigOriginManager.pushRandomStateDimension(this.cubicBigInt$dimension);
		}
	}

	@Inject(method = "getSampler", at = @At("RETURN"))
	private void cubicBigInt$popAfterCompileSampler(
		DensityFunction function,
		CallbackInfoReturnable<DensitySampler> cir
	) {
		if (this.cubicBigInt$dimension != null) {
			BigOriginManager.popRandomStateDimension();
		}
	}
}
