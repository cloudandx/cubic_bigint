package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.mc.BigAABBAccess;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Attaches lazy BigAABB storage to AABB and avoids int overflow at Integer.MAX_VALUE corners. */
@Mixin(AABB.class)
public abstract class AABBMixin implements BigAABBAccess {
	@Shadow
	@Final
	@Mutable
	public double minX;

	@Shadow
	@Final
	@Mutable
	public double minY;

	@Shadow
	@Final
	@Mutable
	public double minZ;

	@Shadow
	@Final
	@Mutable
	public double maxX;

	@Shadow
	@Final
	@Mutable
	public double maxY;

	@Shadow
	@Final
	@Mutable
	public double maxZ;

	@Unique
	private @Nullable BigAABB cubicBigInt$bigBox;

	@Inject(method = "<init>(Lnet/minecraft/core/BlockPos;)V", at = @At("TAIL"))
	private void cubicBigInt$initFromBlockPos(BlockPos pos, CallbackInfo ci) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()
			|| pos.getX() == Integer.MAX_VALUE
			|| pos.getY() == Integer.MAX_VALUE
			|| pos.getZ() == Integer.MAX_VALUE) {
			BigAABB big = BigAABB.unitCube(access.cubicBigInt$toBigBlockPos());
			this.cubicBigInt$bigBox = big;
			this.minX = cubicBigInt$safeDouble(big.minX());
			this.minY = cubicBigInt$safeDouble(big.minY());
			this.minZ = cubicBigInt$safeDouble(big.minZ());
			this.maxX = cubicBigInt$safeDouble(big.maxX());
			this.maxY = cubicBigInt$safeDouble(big.maxY());
			this.maxZ = cubicBigInt$safeDouble(big.maxZ());
		}
	}

	@Inject(method = "<init>(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V", at = @At("TAIL"))
	private void cubicBigInt$initFromVec3Pair(Vec3 begin, Vec3 end, CallbackInfo ci) {
		BigVec3Access a = BigVec3Access.of(begin);
		BigVec3Access b = BigVec3Access.of(end);
		if (a.cubicBigInt$hasBigCoords() || b.cubicBigInt$hasBigCoords()) {
			this.cubicBigInt$bigBox = BigAABB.fromCorners(a.cubicBigInt$toBigVec3(), b.cubicBigInt$toBigVec3());
		}
	}

	@Override
	public boolean cubicBigInt$hasBigBox() {
		return this.cubicBigInt$bigBox != null;
	}

	@Override
	public BigAABB cubicBigInt$getBigBox() {
		if (this.cubicBigInt$bigBox != null) {
			return this.cubicBigInt$bigBox;
		}
		return BigAABB.fromVanilla((AABB) (Object) this);
	}

	@Override
	public void cubicBigInt$setBigBox(BigAABB box) {
		this.cubicBigInt$bigBox = Objects.requireNonNull(box, "box");
	}

	@Inject(method = "of", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofBoundingBoxBig(BoundingBox box, CallbackInfoReturnable<AABB> cir) {
		BigBoundingBoxAccess access = BigBoundingBoxAccess.of(box);
		if (access.cubicBigInt$hasBigBounds()
			|| box.maxX() == Integer.MAX_VALUE
			|| box.maxY() == Integer.MAX_VALUE
			|| box.maxZ() == Integer.MAX_VALUE) {
			cir.setReturnValue(BigAABBAccess.createAABB(access.cubicBigInt$toBigBoundingBox().toBigAABB()));
		}
	}

	@Inject(method = "unitCubeFromLowerCorner", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unitCubeFromLowerCornerBig(Vec3 pos, CallbackInfoReturnable<AABB> cir) {
		BigVec3Access access = BigVec3Access.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			BigVec3 p = access.cubicBigInt$toBigVec3();
			cir.setReturnValue(BigAABBAccess.createAABB(new BigAABB(
				p.x(), p.y(), p.z(),
				p.x().add(BigDecimal.ONE), p.y().add(BigDecimal.ONE), p.z().add(BigDecimal.ONE)
			)));
		}
	}

	@Inject(method = "encapsulatingFullBlocks", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$encapsulatingFullBlocksBig(
		BlockPos pos0,
		BlockPos pos1,
		CallbackInfoReturnable<AABB> cir
	) {
		BigVec3iAccess a = BigVec3iAccess.of(pos0);
		BigVec3iAccess b = BigVec3iAccess.of(pos1);
		if (a.cubicBigInt$hasBigCoords()
			|| b.cubicBigInt$hasBigCoords()
			|| pos0.getX() == Integer.MAX_VALUE || pos0.getY() == Integer.MAX_VALUE || pos0.getZ() == Integer.MAX_VALUE
			|| pos1.getX() == Integer.MAX_VALUE || pos1.getY() == Integer.MAX_VALUE || pos1.getZ() == Integer.MAX_VALUE) {
			BigBoundingBox bb = BigBoundingBox.fromCorners(a.cubicBigInt$toBigBlockPos(), b.cubicBigInt$toBigBlockPos());
			cir.setReturnValue(BigAABBAccess.createAABB(bb.toBigAABB()));
		}
	}

	@Inject(method = "setMinX", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMinXBig(double minX, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(minX)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(BigMath.finiteDecimal(minX), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())
			));
		}
	}

	@Inject(method = "setMinY", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMinYBig(double minY, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(minY)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(b.minX(), BigMath.finiteDecimal(minY), b.minZ(), b.maxX(), b.maxY(), b.maxZ())
			));
		}
	}

	@Inject(method = "setMinZ", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMinZBig(double minZ, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(minZ)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(b.minX(), b.minY(), BigMath.finiteDecimal(minZ), b.maxX(), b.maxY(), b.maxZ())
			));
		}
	}

	@Inject(method = "setMaxX", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMaxXBig(double maxX, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(maxX)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(b.minX(), b.minY(), b.minZ(), BigMath.finiteDecimal(maxX), b.maxY(), b.maxZ())
			));
		}
	}

	@Inject(method = "setMaxY", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMaxYBig(double maxY, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(maxY)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(b.minX(), b.minY(), b.minZ(), b.maxX(), BigMath.finiteDecimal(maxY), b.maxZ())
			));
		}
	}

	@Inject(method = "setMaxZ", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setMaxZBig(double maxZ, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(maxZ)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(BigAABBAccess.createAABB(
				new BigAABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), BigMath.finiteDecimal(maxZ))
			));
		}
	}

	@Inject(method = "contract", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$contractBig(double xa, double ya, double za, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(xa) && Double.isFinite(ya) && Double.isFinite(za)) {
			BigAABB b = this.cubicBigInt$bigBox;
			BigDecimal bx0 = b.minX();
			BigDecimal by0 = b.minY();
			BigDecimal bz0 = b.minZ();
			BigDecimal bx1 = b.maxX();
			BigDecimal by1 = b.maxY();
			BigDecimal bz1 = b.maxZ();
			BigDecimal dxa = BigMath.finiteDecimal(xa);
			BigDecimal dya = BigMath.finiteDecimal(ya);
			BigDecimal dza = BigMath.finiteDecimal(za);
			if (xa < 0.0) {
				bx0 = bx0.subtract(dxa);
			} else if (xa > 0.0) {
				bx1 = bx1.subtract(dxa);
			}
			if (ya < 0.0) {
				by0 = by0.subtract(dya);
			} else if (ya > 0.0) {
				by1 = by1.subtract(dya);
			}
			if (za < 0.0) {
				bz0 = bz0.subtract(dza);
			} else if (za > 0.0) {
				bz1 = bz1.subtract(dza);
			}
			cir.setReturnValue(BigAABBAccess.createAABB(new BigAABB(bx0, by0, bz0, bx1, by1, bz1)));
		}
	}

	@Inject(method = "expandTowards(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$expandTowardsVecBig(Vec3 delta, CallbackInfoReturnable<AABB> cir) {
		BigVec3Access access = BigVec3Access.of(delta);
		if (this.cubicBigInt$bigBox != null || access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$getBigBox().expandTowards(access.cubicBigInt$toBigVec3())
			));
		}
	}

	@Inject(method = "expandTowards(DDD)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$expandTowardsDoublesBig(double xa, double ya, double za, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(xa) && Double.isFinite(ya) && Double.isFinite(za)) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$bigBox.expandTowards(BigVec3.of(xa, ya, za))
			));
		}
	}

	@Inject(method = "inflate(DDD)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$inflateBig(double xAdd, double yAdd, double zAdd, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(xAdd) && Double.isFinite(yAdd) && Double.isFinite(zAdd)) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$bigBox.inflate(
					BigMath.finiteDecimal(xAdd),
					BigMath.finiteDecimal(yAdd),
					BigMath.finiteDecimal(zAdd)
				)
			));
		}
	}

	@Inject(method = "intersect", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectBig(AABB other, CallbackInfoReturnable<AABB> cir) {
		BigAABBAccess otherAccess = BigAABBAccess.of(other);
		if (this.cubicBigInt$bigBox != null || otherAccess.cubicBigInt$hasBigBox()) {
			BigAABB a = this.cubicBigInt$getBigBox();
			BigAABB b = otherAccess.cubicBigInt$getBigBox();
			cir.setReturnValue(BigAABBAccess.createAABB(new BigAABB(
				a.minX().max(b.minX()),
				a.minY().max(b.minY()),
				a.minZ().max(b.minZ()),
				a.maxX().min(b.maxX()),
				a.maxY().min(b.maxY()),
				a.maxZ().min(b.maxZ())
			)));
		}
	}

	@Inject(method = "minmax", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$minmaxBig(AABB other, CallbackInfoReturnable<AABB> cir) {
		BigAABBAccess otherAccess = BigAABBAccess.of(other);
		if (this.cubicBigInt$bigBox != null || otherAccess.cubicBigInt$hasBigBox()) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$getBigBox().minmax(otherAccess.cubicBigInt$getBigBox())
			));
		}
	}

	@Inject(method = "move(DDD)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$moveDoublesBig(double xa, double ya, double za, CallbackInfoReturnable<AABB> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(xa) && Double.isFinite(ya) && Double.isFinite(za)) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$bigBox.move(
					BigMath.finiteDecimal(xa),
					BigMath.finiteDecimal(ya),
					BigMath.finiteDecimal(za)
				)
			));
		}
	}

	@Inject(method = "move(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$moveBlockPosBig(BlockPos pos, CallbackInfoReturnable<AABB> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (this.cubicBigInt$bigBox != null || access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$getBigBox().move(access.cubicBigInt$toBigBlockPos())
			));
		}
	}

	@Inject(method = "move(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$moveVecBig(Vec3 pos, CallbackInfoReturnable<AABB> cir) {
		BigVec3Access access = BigVec3Access.of(pos);
		if (this.cubicBigInt$bigBox != null || access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigAABBAccess.createAABB(
				this.cubicBigInt$getBigBox().move(access.cubicBigInt$toBigVec3())
			));
		}
	}

	@Inject(method = "intersects(Lnet/minecraft/world/phys/AABB;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsBoxBig(AABB other, CallbackInfoReturnable<Boolean> cir) {
		BigAABBAccess otherAccess = BigAABBAccess.of(other);
		if (this.cubicBigInt$bigBox != null || otherAccess.cubicBigInt$hasBigBox()) {
			cir.setReturnValue(this.cubicBigInt$getBigBox().intersects(otherAccess.cubicBigInt$getBigBox()));
		}
	}

	@Inject(method = "intersects(DDDDDD)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsDoublesBig(
		double minX,
		double minY,
		double minZ,
		double maxX,
		double maxY,
		double maxZ,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (this.cubicBigInt$bigBox != null
			&& Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
			&& Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)) {
			BigAABB b = this.cubicBigInt$bigBox;
			cir.setReturnValue(
				b.minX().compareTo(BigMath.finiteDecimal(maxX)) < 0
					&& b.maxX().compareTo(BigMath.finiteDecimal(minX)) > 0
					&& b.minY().compareTo(BigMath.finiteDecimal(maxY)) < 0
					&& b.maxY().compareTo(BigMath.finiteDecimal(minY)) > 0
					&& b.minZ().compareTo(BigMath.finiteDecimal(maxZ)) < 0
					&& b.maxZ().compareTo(BigMath.finiteDecimal(minZ)) > 0
			);
		}
	}

	@Inject(method = "intersects(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsVecPairBig(Vec3 min, Vec3 max, CallbackInfoReturnable<Boolean> cir) {
		BigVec3Access a = BigVec3Access.of(min);
		BigVec3Access b = BigVec3Access.of(max);
		if (this.cubicBigInt$bigBox != null || a.cubicBigInt$hasBigCoords() || b.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(this.cubicBigInt$getBigBox().intersects(
				BigAABB.fromCorners(a.cubicBigInt$toBigVec3(), b.cubicBigInt$toBigVec3())
			));
		}
	}

	@Inject(method = "intersects(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsBlockPosBig(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (this.cubicBigInt$bigBox != null
			|| access.cubicBigInt$hasBigCoords()
			|| pos.getX() == Integer.MAX_VALUE
			|| pos.getY() == Integer.MAX_VALUE
			|| pos.getZ() == Integer.MAX_VALUE) {
			cir.setReturnValue(this.cubicBigInt$getBigBox().intersects(access.cubicBigInt$toBigBlockPos()));
		}
	}

	@Inject(method = "contains(Lnet/minecraft/world/phys/Vec3;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$containsVecBig(Vec3 vec, CallbackInfoReturnable<Boolean> cir) {
		BigVec3Access access = BigVec3Access.of(vec);
		if (this.cubicBigInt$bigBox != null || access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(this.cubicBigInt$getBigBox().contains(access.cubicBigInt$toBigVec3()));
		}
	}

	@Inject(method = "contains(DDD)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$containsDoublesBig(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
		if (this.cubicBigInt$bigBox != null && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) {
			cir.setReturnValue(this.cubicBigInt$bigBox.contains(
				BigMath.finiteDecimal(x),
				BigMath.finiteDecimal(y),
				BigMath.finiteDecimal(z)
			));
		}
	}

	@Inject(method = "getXsize", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getXsizeBig(CallbackInfoReturnable<Double> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(this.cubicBigInt$bigBox.getXSize().doubleValue());
		}
	}

	@Inject(method = "getYsize", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getYsizeBig(CallbackInfoReturnable<Double> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(this.cubicBigInt$bigBox.getYSize().doubleValue());
		}
	}

	@Inject(method = "getZsize", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getZsizeBig(CallbackInfoReturnable<Double> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(this.cubicBigInt$bigBox.getZSize().doubleValue());
		}
	}

	@Inject(method = "distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$distanceToSqrVecBig(Vec3 point, CallbackInfoReturnable<Double> cir) {
		BigVec3Access access = BigVec3Access.of(point);
		if (this.cubicBigInt$bigBox != null || access.cubicBigInt$hasBigCoords()) {
			BigAABB b = this.cubicBigInt$getBigBox();
			BigVec3 p = access.cubicBigInt$toBigVec3();
			BigDecimal dx = b.minX().subtract(p.x()).max(p.x().subtract(b.maxX())).max(BigDecimal.ZERO);
			BigDecimal dy = b.minY().subtract(p.y()).max(p.y().subtract(b.maxY())).max(BigDecimal.ZERO);
			BigDecimal dz = b.minZ().subtract(p.z()).max(p.z().subtract(b.maxZ())).max(BigDecimal.ZERO);
			double ddx = dx.doubleValue();
			double ddy = dy.doubleValue();
			double ddz = dz.doubleValue();
			cir.setReturnValue(ddx * ddx + ddy * ddy + ddz * ddz);
		}
	}

	@Inject(method = "distanceToSqr(Lnet/minecraft/world/phys/AABB;)D", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$distanceToSqrBoxBig(AABB other, CallbackInfoReturnable<Double> cir) {
		BigAABBAccess otherAccess = BigAABBAccess.of(other);
		if (this.cubicBigInt$bigBox != null || otherAccess.cubicBigInt$hasBigBox()) {
			BigAABB a = this.cubicBigInt$getBigBox();
			BigAABB b = otherAccess.cubicBigInt$getBigBox();
			BigDecimal dx = a.minX().subtract(b.maxX()).max(b.minX().subtract(a.maxX())).max(BigDecimal.ZERO);
			BigDecimal dy = a.minY().subtract(b.maxY()).max(b.minY().subtract(a.maxY())).max(BigDecimal.ZERO);
			BigDecimal dz = a.minZ().subtract(b.maxZ()).max(b.minZ().subtract(a.maxZ())).max(BigDecimal.ZERO);
			double ddx = dx.doubleValue();
			double ddy = dy.doubleValue();
			double ddz = dz.doubleValue();
			cir.setReturnValue(ddx * ddx + ddy * ddy + ddz * ddz);
		}
	}

	@Inject(method = "getCenter", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getCenterBig(CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$bigBox.getCenter()));
		}
	}

	@Inject(method = "getBottomCenter", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getBottomCenterBig(CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$bigBox.getBottomCenter()));
		}
	}

	@Inject(method = "getMinPosition", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getMinPositionBig(CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$bigBox.getMinPosition()));
		}
	}

	@Inject(method = "getMaxPosition", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getMaxPositionBig(CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$bigBox.getMaxPosition()));
		}
	}

	@Inject(method = "sizedAround", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$sizedAroundBig(
		Vec3 center,
		double negativeSizeX,
		double negativeSizeY,
		double negativeSizeZ,
		double positiveSizeX,
		double positiveSizeY,
		double positiveSizeZ,
		CallbackInfoReturnable<AABB> cir
	) {
		BigVec3Access access = BigVec3Access.of(center);
		if (access.cubicBigInt$hasBigCoords()
			&& Double.isFinite(negativeSizeX) && Double.isFinite(negativeSizeY) && Double.isFinite(negativeSizeZ)
			&& Double.isFinite(positiveSizeX) && Double.isFinite(positiveSizeY) && Double.isFinite(positiveSizeZ)) {
			BigVec3 c = access.cubicBigInt$toBigVec3();
			cir.setReturnValue(BigAABBAccess.createAABB(new BigAABB(
				c.x().subtract(BigMath.finiteDecimal(negativeSizeX)),
				c.y().subtract(BigMath.finiteDecimal(negativeSizeY)),
				c.z().subtract(BigMath.finiteDecimal(negativeSizeZ)),
				c.x().add(BigMath.finiteDecimal(positiveSizeX)),
				c.y().add(BigMath.finiteDecimal(positiveSizeY)),
				c.z().add(BigMath.finiteDecimal(positiveSizeZ))
			)));
		}
	}

	@Inject(method = "equals", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$equalsBig(Object obj, CallbackInfoReturnable<Boolean> cir) {
		if (this == obj) {
			return;
		}
		if (obj instanceof AABB other) {
			BigAABBAccess otherAccess = BigAABBAccess.of(other);
			if (this.cubicBigInt$bigBox != null || otherAccess.cubicBigInt$hasBigBox()) {
				cir.setReturnValue(this.cubicBigInt$getBigBox().equals(otherAccess.cubicBigInt$getBigBox()));
			}
		}
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hashCodeBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(this.cubicBigInt$bigBox.hashCode());
		}
	}

	@Inject(method = "toString", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$toStringBig(CallbackInfoReturnable<String> cir) {
		if (this.cubicBigInt$bigBox != null) {
			cir.setReturnValue(this.cubicBigInt$bigBox.toString());
		}
	}

	@Unique
	private static double cubicBigInt$safeDouble(BigDecimal value) {
		double d = value.doubleValue();
		return Double.isFinite(d) ? d : 0.0;
	}
}
