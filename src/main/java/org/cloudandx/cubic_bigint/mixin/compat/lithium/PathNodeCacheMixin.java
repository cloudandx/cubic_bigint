package org.cloudandx.cubic_bigint.mixin.compat.lithium;

import net.caffeinemc.mods.lithium.common.ai.pathing.PathNodeCache;
import net.caffeinemc.mods.lithium.common.world.ChunkView;
import net.caffeinemc.mods.lithium.common.world.WorldHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Resolves mob pathfinding neighbor checks from sparse vertical sections outside vanilla chunk sections. */
@Mixin(value = PathNodeCache.class, remap = false)
public abstract class PathNodeCacheMixin {
	@Inject(
		method = "getNodeTypeFromNeighbors(Lnet/minecraft/world/level/pathfinder/PathfindingContext;IIILnet/minecraft/world/level/pathfinder/PathType;)Lnet/minecraft/world/level/pathfinder/PathType;",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$safeExtraSectionNeighborPathType(
		PathfindingContext context,
		int x,
		int y,
		int z,
		PathType fallback,
		CallbackInfoReturnable<PathType> cir
	) {
		CollisionGetter level = context.level();
		if (y >= level.getMinY() && y <= level.getMaxY()) {
			return;
		}
		LevelChunkSection sameSection = null;
		if (level instanceof ChunkView chunkView && WorldHelper.areNeighborsWithinSameChunkSection(x, y, z)) {
			ChunkAccess chunk = chunkView.lithium$getLoadedChunk(
				SectionPos.blockToSectionCoord(x),
				SectionPos.blockToSectionCoord(z)
			);
			if (chunk != null) {
				sameSection = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(level.getSectionIndex(y));
			}
			if (sameSection == null || PathNodeCache.isSectionSafeAsNeighbor(sameSection)) {
				cir.setReturnValue(fallback);
				return;
			}
		}

		BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
		for (int nx = x - 1; nx <= x + 1; nx++) {
			for (int ny = y - 1; ny <= y + 1; ny++) {
				for (int nz = z - 1; nz <= z + 1; nz++) {
					if (nx == x && nz == z) {
						continue;
					}
					BlockState state = sameSection != null
						? sameSection.getBlockState(nx & 15, ny & 15, nz & 15)
						: level.getBlockState(mutable.set(nx, ny, nz));
					PathType neighborType = PathNodeCache.getNeighborPathNodeType(state);
					if (neighborType == null) {
						PathType raw = context.getPathTypeFromState(nx, ny, nz);
						if (raw == PathType.DAMAGING) {
							neighborType = PathType.DAMAGING_IN_NEIGHBOR;
						} else if (raw == PathType.FIRE || raw == PathType.LAVA) {
							neighborType = PathType.FIRE_IN_NEIGHBOR;
						} else if (raw == PathType.WATER) {
							neighborType = PathType.WATER_BORDER;
						} else if (raw == PathType.DAMAGE_CAUTIOUS) {
							neighborType = PathType.DAMAGE_CAUTIOUS;
						} else {
							neighborType = PathType.OPEN;
						}
					}
					if (neighborType != PathType.OPEN) {
						cir.setReturnValue(neighborType);
						return;
					}
				}
			}
		}
		cir.setReturnValue(fallback);
	}
}
