package org.cloudandx.cubic_bigint.mixin.chunk;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Stores out-of-range Heightmap heights in a fallback int array and clamps BitStorage writes. */
@Mixin(Heightmap.class)
public abstract class HeightmapMixin {
	@Shadow
	@Final
	private BitStorage data;

	@Shadow
	@Final
	private ChunkAccess chunk;

	@Shadow
	private static int getIndex(int x, int z) {
		throw new AssertionError();
	}

	@Unique
	private int[] cubicBigInt$unboundedHeights;

	@Inject(method = "setHeight", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safeSetHeight(int x, int z, int height, CallbackInfo ci) {
		int minY = this.chunk.getMinY();
		int maxOffset = (1 << this.data.getBits()) - 1;
		int rawOffset = height - minY;
		int idx = getIndex(x, z);

		if (rawOffset < 0 || rawOffset > maxOffset) {
			cubicBigInt$ensureUnboundedArray(minY);
			this.cubicBigInt$unboundedHeights[idx] = height;
			int clamped = Math.max(0, Math.min(maxOffset, rawOffset));
			this.data.set(idx, clamped);
			ci.cancel();
			return;
		}

		if (this.cubicBigInt$unboundedHeights != null) {
			this.cubicBigInt$unboundedHeights[idx] = height;
		}
	}

	@Inject(method = "getFirstAvailable(I)I", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getUnboundedFirstAvailable(int index, CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$unboundedHeights != null) {
			cir.setReturnValue(this.cubicBigInt$unboundedHeights[index]);
		}
	}

	@Inject(method = "setRawData", at = @At("TAIL"))
	private void cubicBigInt$resetOverrideOnRawLoad(ChunkAccess chunk, Heightmap.Types type, long[] rawData, CallbackInfo ci) {
		this.cubicBigInt$unboundedHeights = null;
	}

	@Unique
	private void cubicBigInt$ensureUnboundedArray(int minY) {
		if (this.cubicBigInt$unboundedHeights == null) {
			int size = this.data.getSize();
			this.cubicBigInt$unboundedHeights = new int[size];
			for (int i = 0; i < size; i++) {
				this.cubicBigInt$unboundedHeights[i] = this.data.get(i) + minY;
			}
		}
	}
}
