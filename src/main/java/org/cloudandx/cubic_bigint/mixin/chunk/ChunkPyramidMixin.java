package org.cloudandx.cubic_bigint.mixin.chunk;

import net.minecraft.world.level.chunk.status.ChunkPyramid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raises MAX_CHUNK_COORDINATE_VALUE past vanilla's 2^21 chunk limit. */
@Mixin(ChunkPyramid.class)
public abstract class ChunkPyramidMixin {
	@Shadow
	@Final
	@Mutable
	public static int MAX_CHUNK_COORDINATE_VALUE;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$expandMaxChunkCoord(CallbackInfo ci) {
		MAX_CHUNK_COORDINATE_VALUE = Integer.MAX_VALUE - 1024;
	}
}
