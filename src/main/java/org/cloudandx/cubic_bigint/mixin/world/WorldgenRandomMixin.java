package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.world.level.levelgen.WorldgenRandom;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Seeds WorldgenRandom decoration and feature RNG using real SparseBigInt coordinates under rebased origins. */
@Mixin(WorldgenRandom.class)
public abstract class WorldgenRandomMixin {
	@Inject(method = "setDecorationSeed", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$seedDecorationWithRealCoords(
		long seed,
		int blockX,
		int blockZ,
		CallbackInfoReturnable<Long> cir
	) {
		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		if (origin.isZero()) {
			return;
		}
		WorldgenRandom self = (WorldgenRandom) (Object) this;
		self.setSeed(seed);
		long xScale = self.nextLong() | 1L;
		long zScale = self.nextLong() | 1L;
		long realX = cubicBigInt$mixSparseCoord(origin.sparseOriginBlockX().add(blockX));
		long realZ = cubicBigInt$mixSparseCoord(origin.sparseOriginBlockZ().add(blockZ));
		long result = (realX * xScale + realZ * zScale) ^ seed;
		self.setSeed(result);
		cir.setReturnValue(result);
	}

	@Inject(method = "setLargeFeatureSeed", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$seedLargeFeatureWithRealCoords(
		long seed,
		int chunkX,
		int chunkZ,
		CallbackInfo ci
	) {
		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		if (origin.isZero()) {
			return;
		}
		WorldgenRandom self = (WorldgenRandom) (Object) this;
		self.setSeed(seed);
		long xScale = self.nextLong();
		long zScale = self.nextLong();
		long realX = cubicBigInt$mixSparseCoord(origin.toWorldSparseChunkX(chunkX));
		long realZ = cubicBigInt$mixSparseCoord(origin.toWorldSparseChunkZ(chunkZ));
		long result = (realX * xScale) ^ (realZ * zScale) ^ seed;
		self.setSeed(result);
		ci.cancel();
	}

	@Inject(method = "setLargeFeatureWithSalt", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$seedLargeFeatureWithSaltRealCoords(
		long seed,
		int x,
		int z,
		int blend,
		CallbackInfo ci
	) {
		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		if (origin.isZero()) {
			return;
		}
		WorldgenRandom self = (WorldgenRandom) (Object) this;
		long realX = cubicBigInt$mixSparseCoord(origin.toWorldSparseChunkX(x));
		long realZ = cubicBigInt$mixSparseCoord(origin.toWorldSparseChunkZ(z));
		long result = realX * 341873128712L + realZ * 132897987541L + seed + blend;
		self.setSeed(result);
		ci.cancel();
	}

	@Unique
	private static long cubicBigInt$mixSparseCoord(SparseBigInt coord) {
		long lo = coord.longValue();
		if (coord.bitLength() < 64L) {
			return lo;
		}
		SparseBigInt hi = coord.shiftRight(64L);
		long hiMix = (hi.longValue() ^ ((long) hi.hashCode() << 32) ^ hi.bitLength()) * 0x9E3779B97F4A7C15L;
		hiMix ^= hiMix >>> 30;
		hiMix *= 0xBF58476D1CE4E5B9L;
		hiMix ^= hiMix >>> 27;
		return lo ^ hiMix;
	}
}
