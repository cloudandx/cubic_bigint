package org.cloudandx.cubic_bigint.mixin.compat.lithium;

import net.caffeinemc.mods.lithium.common.world.BlockHitFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Looks up blocks from sparse vertical sections during Lithium raycasts outside vanilla height bounds. */
@Mixin(value = BlockHitFactory.class, remap = false)
public abstract class BlockHitFactoryMixin {
	@Shadow
	@Final
	protected Level level;

	@Shadow
	private int chunkX;

	@Shadow
	private int chunkZ;

	@Shadow
	private ChunkAccess chunk;

	@Inject(
		method = "getBlock(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$getExtraSectionRaycastBlock(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		int y = pos.getY();
		if (y >= this.level.getMinY() && y <= this.level.getMaxY()) {
			return;
		}
		int cx = SectionPos.blockToSectionCoord(pos.getX());
		int cz = SectionPos.blockToSectionCoord(pos.getZ());
		if (this.chunkX != cx || this.chunkZ != cz) {
			this.chunk = this.level.getChunk(cx, cz);
			this.chunkX = cx;
			this.chunkZ = cz;
		}
		ChunkAccess cached = this.chunk;
		if (cached != null) {
			int sectionIndex = this.level.getSectionIndex(y);
			LevelChunkSection section = CubicChunkAccess.of(cached).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(section.getBlockState(pos.getX() & 15, y & 15, pos.getZ() & 15));
				return;
			}
		}
		cir.setReturnValue(Blocks.AIR.defaultBlockState());
	}
}
