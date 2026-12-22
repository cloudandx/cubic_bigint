package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigDecimal;
import java.util.Objects;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.jspecify.annotations.NonNull;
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

/** Attaches lazy BigDecimal and sparse world coords to Vec3 and extends STREAM_CODEC for big values. */
@Mixin(Vec3.class)
public abstract class Vec3Mixin implements BigVec3Access {
	@Shadow
	@Final
	@Mutable
	public static StreamCodec<ByteBuf, Vec3> STREAM_CODEC;

	@Shadow
	@Final
	public double x;

	@Shadow
	@Final
	public double y;

	@Shadow
	@Final
	public double z;

	@Unique
	private @Nullable BigDecimal cubicBigInt$bigX;

	@Unique
	private @Nullable BigDecimal cubicBigInt$bigY;

	@Unique
	private @Nullable BigDecimal cubicBigInt$bigZ;

	@Unique
	private @Nullable SparseVec3 cubicBigInt$sparseWorldPos;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$replaceStreamCodec(CallbackInfo ci) {
		STREAM_CODEC = new StreamCodec<>() {
			@Override
			public @NonNull Vec3 decode(@NonNull ByteBuf input) {
				byte mode = input.readByte();
				if (mode == 0) {
					return new Vec3(input.readDouble(), input.readDouble(), input.readDouble());
				}
				return BigVec3Access.createVec3(BigCoordCodecs.BIG_VEC3_STREAM_CODEC.decode(input));
			}

			@Override
			public void encode(@NonNull ByteBuf output, @NonNull Vec3 value) {
				BigVec3Access access = BigVec3Access.of(value);
				if (access.cubicBigInt$hasBigCoords()) {
					output.writeByte(1);
					BigCoordCodecs.BIG_VEC3_STREAM_CODEC.encode(output, access.cubicBigInt$toBigVec3());
				} else {
					output.writeByte(0);
					output.writeDouble(value.x);
					output.writeDouble(value.y);
					output.writeDouble(value.z);
				}
			}
		};
	}

	@Override
	public boolean cubicBigInt$hasBigCoords() {
		return this.cubicBigInt$bigX != null;
	}

	@Override
	public BigDecimal cubicBigInt$getBigX() {
		if (this.cubicBigInt$bigX != null) {
			return this.cubicBigInt$bigX;
		}
		return Double.isFinite(this.x) ? BigMath.finiteDecimal(this.x) : BigDecimal.ZERO;
	}

	@Override
	public BigDecimal cubicBigInt$getBigY() {
		if (this.cubicBigInt$bigY != null) {
			return this.cubicBigInt$bigY;
		}
		return Double.isFinite(this.y) ? BigMath.finiteDecimal(this.y) : BigDecimal.ZERO;
	}

	@Override
	public BigDecimal cubicBigInt$getBigZ() {
		if (this.cubicBigInt$bigZ != null) {
			return this.cubicBigInt$bigZ;
		}
		return Double.isFinite(this.z) ? BigMath.finiteDecimal(this.z) : BigDecimal.ZERO;
	}

	@Override
	public void cubicBigInt$setBigCoords(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		this.cubicBigInt$bigX = vec.x();
		this.cubicBigInt$bigY = vec.y();
		this.cubicBigInt$bigZ = vec.z();
	}

	@Override
	public @Nullable SparseVec3 cubicBigInt$getSparseWorldPos() {
		return this.cubicBigInt$sparseWorldPos;
	}

	@Override
	public void cubicBigInt$setSparseWorldPos(@Nullable SparseVec3 sparseWorldPos) {
		this.cubicBigInt$sparseWorldPos = sparseWorldPos;
	}

	@Inject(method = "add(DDD)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$addDoublesBig(double dx, double dy, double dz, CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$hasBigCoords() && Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$toBigVec3().add(dx, dy, dz).roundDefault()));
		}
	}

	@Inject(method = "add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$addVecBig(Vec3 other, CallbackInfoReturnable<Vec3> cir) {
		BigVec3Access otherAccess = BigVec3Access.of(other);
		if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3Access.createVec3(
				this.cubicBigInt$toBigVec3().add(otherAccess.cubicBigInt$toBigVec3()).roundDefault()
			));
		}
	}

	@Inject(method = "subtract(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$subtractVecBig(Vec3 other, CallbackInfoReturnable<Vec3> cir) {
		BigVec3Access otherAccess = BigVec3Access.of(other);
		if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3Access.createVec3(
				this.cubicBigInt$toBigVec3().subtract(otherAccess.cubicBigInt$toBigVec3()).roundDefault()
			));
		}
	}

	@Inject(method = "scale", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$scaleBig(double factor, CallbackInfoReturnable<Vec3> cir) {
		if (this.cubicBigInt$hasBigCoords() && Double.isFinite(factor)) {
			cir.setReturnValue(BigVec3Access.createVec3(this.cubicBigInt$toBigVec3().scale(factor).roundDefault()));
		}
	}

	@Inject(method = "equals", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$equalsBig(Object obj, CallbackInfoReturnable<Boolean> cir) {
		if (this == obj) {
			return;
		}
		if (obj instanceof Vec3 other) {
			BigVec3Access otherAccess = BigVec3Access.of(other);
			if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
				cir.setReturnValue(this.cubicBigInt$toBigVec3().equals(otherAccess.cubicBigInt$toBigVec3()));
			}
		}
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hashBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(this.cubicBigInt$toBigVec3().hashCode());
		}
	}
}
