package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes the default 30M WorldBorder limit while keeping custom borders active. */
@Mixin(WorldBorder.class)
public abstract class WorldBorderMixin {
	@Unique
	private static final double UNBOUNDED_EXTENT = 1.0E300;

	@Shadow
	private double centerX;

	@Shadow
	private double centerZ;

	@Shadow
	private int absoluteMaxSize;

	@Shadow
	public abstract double getSize();

	@Shadow
	public abstract long getLerpTime();

	@Shadow
	public abstract double getMinX(float deltaPartialTick);

	@Shadow
	public abstract double getMaxX(float deltaPartialTick);

	@Shadow
	public abstract double getMinZ(float deltaPartialTick);

	@Shadow
	public abstract double getMaxZ(float deltaPartialTick);

	@Unique
	private boolean cubicBigInt$isUnbounded() {
		return this.getLerpTime() <= 0L && Math.abs(this.getSize() - WorldBorder.MAX_SIZE) < 1.0;
	}

	@Unique
	private boolean cubicBigInt$exceedsVanillaIntBounds() {
		if (cubicBigInt$isUnbounded()) {
			return false;
		}
		double half = this.getSize() * 0.5;
		double limit = this.absoluteMaxSize;
		return Math.abs(this.centerX) + half > limit || Math.abs(this.centerZ) + half > limit;
	}

	@Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$emptyCollisionWhenUnbounded(CallbackInfoReturnable<VoxelShape> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(Shapes.empty());
			return;
		}
		if (cubicBigInt$exceedsVanillaIntBounds()) {
			double minX = Math.floor(this.getMinX(0.0F));
			double minZ = Math.floor(this.getMinZ(0.0F));
			double maxX = Math.ceil(this.getMaxX(0.0F));
			double maxZ = Math.ceil(this.getMaxZ(0.0F));
			if (!Double.isFinite(minX) || !Double.isFinite(maxX) || !Double.isFinite(minZ) || !Double.isFinite(maxZ)
				|| minX >= maxX || minZ >= maxZ) {
				cir.setReturnValue(Shapes.empty());
				return;
			}
			cir.setReturnValue(
				Shapes.join(
					Shapes.INFINITY,
					Shapes.box(minX, Double.NEGATIVE_INFINITY, minZ, maxX, Double.POSITIVE_INFINITY, maxZ),
					BooleanOp.ONLY_FIRST
				)
			);
		}
	}

	@Inject(method = "getDistanceToBorder(DD)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$infiniteDistance2D(double x, double z, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(Double.POSITIVE_INFINITY);
		}
	}

	@Inject(method = "getDistanceToBorder(Lnet/minecraft/world/entity/Entity;)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$infiniteDistanceEntity(Entity entity, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(Double.POSITIVE_INFINITY);
		}
	}

	@Inject(method = "getMinX(F)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedMinX(float partialTick, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(-UNBOUNDED_EXTENT);
		} else if (cubicBigInt$exceedsVanillaIntBounds()) {
			cir.setReturnValue(this.centerX - this.getSize() * 0.5);
		}
	}

	@Inject(method = "getMinZ(F)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedMinZ(float partialTick, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(-UNBOUNDED_EXTENT);
		} else if (cubicBigInt$exceedsVanillaIntBounds()) {
			cir.setReturnValue(this.centerZ - this.getSize() * 0.5);
		}
	}

	@Inject(method = "getMaxX(F)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedMaxX(float partialTick, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(UNBOUNDED_EXTENT);
		} else if (cubicBigInt$exceedsVanillaIntBounds()) {
			cir.setReturnValue(this.centerX + this.getSize() * 0.5);
		}
	}

	@Inject(method = "getMaxZ(F)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedMaxZ(float partialTick, CallbackInfoReturnable<Double> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(UNBOUNDED_EXTENT);
		} else if (cubicBigInt$exceedsVanillaIntBounds()) {
			cir.setReturnValue(this.centerZ + this.getSize() * 0.5);
		}
	}

	@Inject(method = "isWithinBounds(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$withinBlockPos(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "isWithinBounds(Lnet/minecraft/world/phys/Vec3;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$withinVec3(Vec3 pos, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "isWithinBounds(Lnet/minecraft/world/level/ChunkPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$withinChunkPos(ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "isWithinBounds(Lnet/minecraft/world/phys/AABB;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$withinAABB(AABB box, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "isWithinBounds(DD)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$within2D(double x, double z, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "isWithinBounds(DDD)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$within3D(double x, double z, double margin, CallbackInfoReturnable<Boolean> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "clampToBounds(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$clampBlockPos(BlockPos pos, CallbackInfoReturnable<BlockPos> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(pos);
		}
	}

	@Inject(method = "clampToBounds(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$clampVec3(Vec3 pos, CallbackInfoReturnable<BlockPos> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(BlockPos.containing(pos));
		}
	}

	@Inject(method = "clampToBounds(DDD)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$clampCoords(double x, double y, double z, CallbackInfoReturnable<BlockPos> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(BlockPos.containing(x, y, z));
		}
	}

	@Inject(method = "getAbsoluteMaxSize", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedAbsoluteMaxSize(CallbackInfoReturnable<Integer> cir) {
		if (cubicBigInt$isUnbounded()) {
			cir.setReturnValue(Integer.MAX_VALUE);
		}
	}

	@ModifyVariable(method = "setAbsoluteMaxSize", at = @At("HEAD"), argsOnly = true)
	private int cubicBigInt$expandDefaultAbsoluteMaxSize(int absoluteMaxSize) {
		return absoluteMaxSize >= 29999984 ? Integer.MAX_VALUE : absoluteMaxSize;
	}
}
