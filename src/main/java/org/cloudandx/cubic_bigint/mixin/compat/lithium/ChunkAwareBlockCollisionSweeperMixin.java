package org.cloudandx.cubic_bigint.mixin.compat.lithium;

import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.caffeinemc.mods.lithium.common.block.BlockStateFlags;
import net.caffeinemc.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper;
import net.caffeinemc.mods.lithium.common.util.Pos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Unclamps Lithium block collision sweeps vertically and reads sparse sections above maxY and below minY. */
@Mixin(value = ChunkAwareBlockCollisionSweeper.class, remap = false)
public abstract class ChunkAwareBlockCollisionSweeperMixin {
	@Shadow
	@Final
	protected Level world;

	@Shadow
	@Final
	protected int minX;

	@Shadow
	@Final
	@Mutable
	protected int minY;

	@Shadow
	@Final
	protected int minZ;

	@Shadow
	@Final
	protected int maxX;

	@Shadow
	@Final
	@Mutable
	protected int maxY;

	@Shadow
	@Final
	protected int maxZ;

	@Shadow
	private int chunkX;

	@Shadow
	private int chunkYIndex;

	@Shadow
	private int chunkZ;

	@Shadow
	protected int cStartX;

	@Shadow
	protected int cStartZ;

	@Shadow
	protected int cEndX;

	@Shadow
	protected int cEndZ;

	@Shadow
	protected int cX;

	@Shadow
	protected int cY;

	@Shadow
	protected int cZ;

	@Shadow
	protected int cTotalSize;

	@Shadow
	protected int cIterated;

	@Shadow
	protected boolean sectionOversizedBlocks;

	@Shadow
	private ChunkAccess cachedChunk;

	@Shadow
	protected LevelChunkSection cachedChunkSection;

	@Shadow
	private static int expandMin(int coord) {
		throw new AssertionError();
	}

	@Shadow
	private static int expandMax(int coord) {
		throw new AssertionError();
	}

	@Shadow
	private static boolean hasChunkSectionOversizedBlocks(ChunkAccess chunk, int chunkY) {
		throw new AssertionError();
	}

	@Inject(
		method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Z)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$unclampVerticalCollisionBounds(
		Level world,
		Entity entity,
		AABB box,
		boolean checkSuffocatingBlocks,
		CallbackInfo ci
	) {
		int rawMinY = Mth.floor(box.minY - 1.0E-7);
		int rawMaxY = Mth.floor(box.maxY + 1.0E-7);
		if (rawMinY < world.getMinY() || rawMaxY > world.getMaxY()) {
			this.minY = rawMinY;
			this.maxY = rawMaxY;
		}
	}

	@Inject(method = "nextSection()Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$sweepUnboundedVerticalSections(CallbackInfoReturnable<Boolean> cir) {
		if (this.minY >= this.world.getMinY() && this.maxY <= this.world.getMaxY()) {
			return;
		}
		int maxSectionIndex = Pos.SectionYIndex.fromBlockCoord(this.world, expandMax(this.maxY));
		int minSectionIndex = Pos.SectionYIndex.fromBlockCoord(this.world, expandMin(this.minY));
		int maxChunkX = Pos.ChunkCoord.fromBlockCoord(expandMax(this.maxX));
		int maxChunkZ = Pos.ChunkCoord.fromBlockCoord(expandMax(this.maxZ));
		int minChunkX = Pos.ChunkCoord.fromBlockCoord(expandMin(this.minX));

		while (true) {
			if (this.cachedChunk != null && this.chunkYIndex < maxSectionIndex) {
				this.chunkYIndex++;
				this.cachedChunkSection = CubicChunkAccess.of(this.cachedChunk).cubicBigInt$getSectionOrNull(this.chunkYIndex);
			} else {
				if (this.chunkX < maxChunkX) {
					this.chunkX++;
				} else if (this.chunkZ < maxChunkZ) {
					this.chunkX = minChunkX;
					this.chunkZ++;
				} else {
					cir.setReturnValue(false);
					return;
				}
				this.cachedChunk = this.world.getChunk(this.chunkX, this.chunkZ, ChunkStatus.FULL, false);
				if (this.cachedChunk != null) {
					this.chunkYIndex = minSectionIndex;
					this.cachedChunkSection = CubicChunkAccess.of(this.cachedChunk).cubicBigInt$getSectionOrNull(this.chunkYIndex);
				} else {
					this.cachedChunkSection = null;
				}
			}

			if (this.cachedChunk == null || this.cachedChunkSection == null || this.cachedChunkSection.hasOnlyAir()) {
				continue;
			}

			this.sectionOversizedBlocks = hasChunkSectionOversizedBlocks(this.cachedChunk, this.chunkYIndex);
			int sizeExtension = this.sectionOversizedBlocks ? 1 : 0;

			this.cEndX = Math.min(this.maxX + sizeExtension, Pos.BlockCoord.getMaxInSectionCoord(this.chunkX));
			int cEndY = Math.min(this.maxY + sizeExtension, Pos.BlockCoord.getMaxYInSectionIndex(this.world, this.chunkYIndex));
			this.cEndZ = Math.min(this.maxZ + sizeExtension, Pos.BlockCoord.getMaxInSectionCoord(this.chunkZ));

			this.cStartX = Math.max(this.minX - sizeExtension, Pos.BlockCoord.getMinInSectionCoord(this.chunkX));
			int cStartY = Math.max(this.minY - sizeExtension, Pos.BlockCoord.getMinYInSectionIndex(this.world, this.chunkYIndex));
			this.cStartZ = Math.max(this.minZ - sizeExtension, Pos.BlockCoord.getMinInSectionCoord(this.chunkZ));

			this.cX = this.cStartX;
			this.cY = cStartY;
			this.cZ = this.cStartZ;

			int dx = this.cEndX - this.cStartX + 1;
			int dy = cEndY - cStartY + 1;
			int dz = this.cEndZ - this.cStartZ + 1;
			if (dx <= 0 || dy <= 0 || dz <= 0) {
				this.cTotalSize = 0;
				continue;
			}
			this.cTotalSize = dx * dy * dz;
			this.cIterated = 0;
			cir.setReturnValue(true);
			return;
		}
	}

	@Inject(
		method = "hasChunkSectionOversizedBlocks(Lnet/minecraft/world/level/chunk/ChunkAccess;I)Z",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$checkExtraSectionOversizedBlocks(
		ChunkAccess chunk,
		int chunkY,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (chunkY >= 0 && chunkY < chunk.getSections().length) {
			return;
		}
		if (!BlockStateFlags.ENABLED) {
			cir.setReturnValue(true);
			return;
		}
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(chunkY);
		cir.setReturnValue(
			section != null
				&& section instanceof BlockCountingSection counting
				&& counting.lithium$mayContainAny(BlockStateFlags.OVERSIZED_SHAPE)
		);
	}
}
