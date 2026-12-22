package org.cloudandx.cubic_bigint.mixin.light;

import java.util.Arrays;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Stores out-of-range ChunkSkyLightSources heights in a fallback int array and clamps BitStorage writes. */
@Mixin(ChunkSkyLightSources.class)
public abstract class ChunkSkyLightSourcesMixin {
	@Shadow
	@Final
	private int minY;

	@Shadow
	@Final
	private BitStorage heightmap;

	@Unique
	private int[] cubicBigInt$unboundedSources;

	@Inject(method = "set", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safeSet(int index, int value, CallbackInfo ci) {
		int maxOffset = (1 << this.heightmap.getBits()) - 1;
		int rawOffset = value - this.minY;

		if (rawOffset < 0 || rawOffset > maxOffset) {
			cubicBigInt$ensureUnboundedArray();
			this.cubicBigInt$unboundedSources[index] = value;
			int clamped = Math.max(0, Math.min(maxOffset, rawOffset));
			this.heightmap.set(index, clamped);
			ci.cancel();
			return;
		}

		if (this.cubicBigInt$unboundedSources != null) {
			this.cubicBigInt$unboundedSources[index] = value;
		}
	}

	@Inject(method = "get", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getUnbounded(int index, CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$unboundedSources != null) {
			cir.setReturnValue(this.cubicBigInt$unboundedSources[index]);
		}
	}

	@Inject(method = "fill", at = @At("TAIL"))
	private void cubicBigInt$syncFill(int value, CallbackInfo ci) {
		if (this.cubicBigInt$unboundedSources != null) {
			Arrays.fill(this.cubicBigInt$unboundedSources, value + this.minY);
		}
	}

	@Unique
	private void cubicBigInt$ensureUnboundedArray() {
		if (this.cubicBigInt$unboundedSources == null) {
			int size = this.heightmap.getSize();
			this.cubicBigInt$unboundedSources = new int[size];
			for (int i = 0; i < size; i++) {
				this.cubicBigInt$unboundedSources[i] = this.heightmap.get(i) + this.minY;
			}
		}
	}
}
