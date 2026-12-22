package org.cloudandx.cubic_bigint.mixin.compat.lithium;

import net.caffeinemc.mods.lithium.common.entity.LithiumEntityCollisions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Checks sparse vertical sections for supporting blocks in Lithium entity collisions outside vanilla height bounds. */
@Mixin(value = LithiumEntityCollisions.class, remap = false)
public abstract class LithiumEntityCollisionsMixin {
	@Inject(
		method = "getCollisionShapeBelowEntityFallback(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$supportingCollisionInExtraSection(
		Level world,
		Entity entity,
		AABB entityBoundingBox,
		Vec3 movement,
		CallbackInfoReturnable<VoxelShape> cir
	) {
		int y = Mth.floor(entityBoundingBox.minY);
		if (y >= world.getMinY() && y <= world.getMaxY()) {
			return;
		}
		int x = Mth.floor(entityBoundingBox.minX + (entityBoundingBox.maxX - entityBoundingBox.minX) / 2.0);
		int z = Mth.floor(entityBoundingBox.minZ + (entityBoundingBox.maxZ - entityBoundingBox.minZ) / 2.0);
		ChunkAccess chunk = world.getChunk(
			SectionPos.blockToSectionCoord(x),
			SectionPos.blockToSectionCoord(z),
			ChunkStatus.FULL,
			false
		);
		if (chunk == null) {
			cir.setReturnValue(null);
			return;
		}
		int sectionIndex = world.getSectionIndex(y);
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
		if (section == null || section.hasOnlyAir()) {
			cir.setReturnValue(null);
			return;
		}
		CollisionContext context = entity == null ? CollisionContext.empty() : CollisionContext.of(entity);
		VoxelShape shape = section.getBlockState(x & 15, y & 15, z & 15)
			.getCollisionShape(world, new BlockPos(x, y, z), context);
		cir.setReturnValue(LithiumEntityCollisions.getOffsetShapeIfVanillaWouldIteratePos(
			entityBoundingBox, shape, x, y, z, movement
		));
	}
}
