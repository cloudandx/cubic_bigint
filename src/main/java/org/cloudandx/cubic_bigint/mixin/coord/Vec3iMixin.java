package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.Vec3i;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Attaches lazy BigInteger X/Y/Z storage and big-coord arithmetic to Vec3i (and subclasses BlockPos and SectionPos). */
@Mixin(Vec3i.class)
public abstract class Vec3iMixin implements BigVec3iAccess {
	@Shadow
	private int x;

	@Shadow
	private int y;

	@Shadow
	private int z;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigX;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigY;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigZ;

	@Override
	public boolean cubicBigInt$hasBigCoords() {
		return this.cubicBigInt$bigX != null;
	}

	@Override
	public BigInteger cubicBigInt$getBigX() {
		return this.cubicBigInt$bigX != null ? this.cubicBigInt$bigX : BigInteger.valueOf(this.x);
	}

	@Override
	public BigInteger cubicBigInt$getBigY() {
		return this.cubicBigInt$bigY != null ? this.cubicBigInt$bigY : BigInteger.valueOf(this.y);
	}

	@Override
	public BigInteger cubicBigInt$getBigZ() {
		return this.cubicBigInt$bigZ != null ? this.cubicBigInt$bigZ : BigInteger.valueOf(this.z);
	}

	@Override
	public void cubicBigInt$setBigCoords(BigInteger bx, BigInteger by, BigInteger bz) {
		Objects.requireNonNull(bx, "x");
		Objects.requireNonNull(by, "y");
		Objects.requireNonNull(bz, "z");
		this.x = bx.intValue();
		this.y = by.intValue();
		this.z = bz.intValue();
		if (BigMath.isWithinIntRange(bx) && BigMath.isWithinIntRange(by) && BigMath.isWithinIntRange(bz)) {
			this.cubicBigInt$bigX = null;
			this.cubicBigInt$bigY = null;
			this.cubicBigInt$bigZ = null;
		} else {
			this.cubicBigInt$bigX = bx;
			this.cubicBigInt$bigY = by;
			this.cubicBigInt$bigZ = bz;
		}
	}

	@Inject(method = "setX", at = @At("TAIL"))
	private void cubicBigInt$onSetX(int x, CallbackInfoReturnable<Vec3i> cir) {
		if (this.cubicBigInt$bigX != null) {
			this.cubicBigInt$bigX = BigInteger.valueOf(x);
			cubicBigInt$compactIfInt();
		}
	}

	@Inject(method = "setY", at = @At("TAIL"))
	private void cubicBigInt$onSetY(int y, CallbackInfoReturnable<Vec3i> cir) {
		if (this.cubicBigInt$bigY != null) {
			this.cubicBigInt$bigY = BigInteger.valueOf(y);
			cubicBigInt$compactIfInt();
		}
	}

	@Inject(method = "setZ", at = @At("TAIL"))
	private void cubicBigInt$onSetZ(int z, CallbackInfoReturnable<Vec3i> cir) {
		if (this.cubicBigInt$bigZ != null) {
			this.cubicBigInt$bigZ = BigInteger.valueOf(z);
			cubicBigInt$compactIfInt();
		}
	}

	@Inject(method = "equals", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$equalsBig(Object obj, CallbackInfoReturnable<Boolean> cir) {
		if (this == obj) {
			return;
		}
		if (obj instanceof Vec3i other) {
			BigVec3iAccess otherAccess = (BigVec3iAccess) other;
			if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
				boolean eq = this.cubicBigInt$getBigX().equals(otherAccess.cubicBigInt$getBigX())
					&& this.cubicBigInt$getBigY().equals(otherAccess.cubicBigInt$getBigY())
					&& this.cubicBigInt$getBigZ().equals(otherAccess.cubicBigInt$getBigZ());
				cir.setReturnValue(eq);
			}
		}
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hashBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigMath.mixHash3D(this.cubicBigInt$bigX, this.cubicBigInt$bigY, this.cubicBigInt$bigZ));
		}
	}

	@Inject(method = "compareTo(Lnet/minecraft/core/Vec3i;)I", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$compareToBig(Vec3i other, CallbackInfoReturnable<Integer> cir) {
		BigVec3iAccess otherAccess = (BigVec3iAccess) other;
		if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
			int cmp = this.cubicBigInt$getBigY().compareTo(otherAccess.cubicBigInt$getBigY());
			if (cmp == 0) {
				cmp = this.cubicBigInt$getBigZ().compareTo(otherAccess.cubicBigInt$getBigZ());
				if (cmp == 0) {
					cmp = this.cubicBigInt$getBigX().compareTo(otherAccess.cubicBigInt$getBigX());
				}
			}
			cir.setReturnValue(cmp);
		}
	}

	@Inject(method = "offset(III)Lnet/minecraft/core/Vec3i;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$offsetBig(int dx, int dy, int dz, CallbackInfoReturnable<Vec3i> cir) {
		if (!this.cubicBigInt$hasBigCoords()) {
			return;
		}
		if (dx == 0 && dy == 0 && dz == 0) {
			cir.setReturnValue((Vec3i) (Object) this);
			return;
		}
		BigInteger nx = this.cubicBigInt$bigX.add(BigInteger.valueOf(dx));
		BigInteger ny = this.cubicBigInt$bigY.add(BigInteger.valueOf(dy));
		BigInteger nz = this.cubicBigInt$bigZ.add(BigInteger.valueOf(dz));
		Vec3i out = new Vec3i(nx.intValue(), ny.intValue(), nz.intValue());
		((BigVec3iAccess) out).cubicBigInt$setBigCoords(nx, ny, nz);
		cir.setReturnValue(out);
	}

	@Inject(method = "subtract(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/Vec3i;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$subtractBig(Vec3i other, CallbackInfoReturnable<Vec3i> cir) {
		BigVec3iAccess otherAccess = (BigVec3iAccess) other;
		if (!this.cubicBigInt$hasBigCoords() && !otherAccess.cubicBigInt$hasBigCoords()) {
			return;
		}
		BigInteger nx = this.cubicBigInt$getBigX().subtract(otherAccess.cubicBigInt$getBigX());
		BigInteger ny = this.cubicBigInt$getBigY().subtract(otherAccess.cubicBigInt$getBigY());
		BigInteger nz = this.cubicBigInt$getBigZ().subtract(otherAccess.cubicBigInt$getBigZ());
		Vec3i out = new Vec3i(nx.intValue(), ny.intValue(), nz.intValue());
		((BigVec3iAccess) out).cubicBigInt$setBigCoords(nx, ny, nz);
		cir.setReturnValue(out);
	}

	@Unique
	private void cubicBigInt$compactIfInt() {
		if (this.cubicBigInt$bigX != null
			&& BigMath.isWithinIntRange(this.cubicBigInt$bigX)
			&& BigMath.isWithinIntRange(this.cubicBigInt$bigY)
			&& BigMath.isWithinIntRange(this.cubicBigInt$bigZ)) {
			this.cubicBigInt$bigX = null;
			this.cubicBigInt$bigY = null;
			this.cubicBigInt$bigZ = null;
		}
	}
}
