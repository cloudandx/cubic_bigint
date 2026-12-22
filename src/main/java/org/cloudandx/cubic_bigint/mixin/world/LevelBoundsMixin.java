package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes vanilla world-bound checks on Level and serves sparse vertical sections in getBlockState. */
@Mixin(value = Level.class, priority = 1100)
public abstract class LevelBoundsMixin {
	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getExtraSectionBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		Level self = (Level) (Object) this;
		int y = pos.getY();
		if (y >= self.getMinY() && y <= self.getMaxY()) {
			return;
		}
		int chunkX = SectionPos.blockToSectionCoord(pos.getX());
		int chunkZ = SectionPos.blockToSectionCoord(pos.getZ());
		LevelChunk chunk = self.getChunk(chunkX, chunkZ);
		if (chunk == null) {
			cir.setReturnValue(Blocks.AIR.defaultBlockState());
			return;
		}
		int sectionIndex = self.getSectionIndex(y);
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
		if (section != null && !section.hasOnlyAir()) {
			cir.setReturnValue(section.getBlockState(pos.getX() & 15, y & 15, pos.getZ() & 15));
		} else {
			cir.setReturnValue(Blocks.AIR.defaultBlockState());
		}
	}
	@Inject(method = "isInWorldBounds", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$allowAllWorldBounds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isInValidBounds", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$allowAllValidBounds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isInSpawnableBounds", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$allowAllSpawnableBounds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isInWorldBoundsHorizontal", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$allowAllHorizontalBounds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isInValidBoundsHorizontal", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$allowAllValidHorizontalBounds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(
		method = "getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$unboundedGetHeight(
		Heightmap.Types type,
		int x,
		int z,
		CallbackInfoReturnable<Integer> cir
	) {
		Level self = (Level) (Object) this;
		int chunkX = SectionPos.blockToSectionCoord(x);
		int chunkZ = SectionPos.blockToSectionCoord(z);
		if (self.hasChunk(chunkX, chunkZ)) {
			cir.setReturnValue(self.getChunk(chunkX, chunkZ).getHeight(type, x & 15, z & 15) + 1);
		} else {
			cir.setReturnValue(self.getMinY());
		}
	}
}
