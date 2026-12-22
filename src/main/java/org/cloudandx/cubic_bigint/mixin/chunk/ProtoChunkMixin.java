package org.cloudandx.cubic_bigint.mixin.chunk;

import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes out-of-range block, fluid, and post-processing calls on ProtoChunk to extra vertical sections. */
@Mixin(ProtoChunk.class)
public abstract class ProtoChunkMixin {
	@Redirect(
		method = "setBlockState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/level/chunk/ProtoChunk;isOutsideBuildHeight(I)Z"
		)
	)
	private boolean cubicBigInt$allowUnboundedSetBlockState(ProtoChunk instance, int y) {
		return false;
	}

	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getExtraBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		int sectionIndex = self.getSectionIndex(pos.getY());
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			LevelChunkSection section = CubicChunkAccess.of(self).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
			} else {
				cir.setReturnValue(Blocks.AIR.defaultBlockState());
			}
		}
	}

	@Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getExtraFluidState(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		int sectionIndex = self.getSectionIndex(pos.getY());
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			LevelChunkSection section = CubicChunkAccess.of(self).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(section.getFluidState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
			} else {
				cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
			}
		}
	}

	@Inject(method = "markPosForPostProcessing", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safePostProcessPos(BlockPos blockPos, CallbackInfo ci) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		int sectionIndex = self.getSectionIndex(blockPos.getY());
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			CubicChunkAccess.of(self).cubicBigInt$getOrCreateExtraPostProcessing(sectionIndex)
				.add(ProtoChunk.packOffsetCoordinates(blockPos));
			ci.cancel();
		}
	}

	@Inject(method = "addPackedPostProcess", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safeAddPackedPostProcess(ShortList packedOffsets, int sectionIndex, CallbackInfo ci) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			CubicChunkAccess.of(self).cubicBigInt$getOrCreateExtraPostProcessing(sectionIndex).addAll(packedOffsets);
			ci.cancel();
		}
	}
}
