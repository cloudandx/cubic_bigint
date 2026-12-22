package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.core.Vec3i;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.PackedCoordRegistry;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes BlockPos long packing through PackedCoordRegistry and keeps BigInteger coords across offsets and snapshots. */
@Mixin(BlockPos.class)
public abstract class BlockPosMixin {
	@Shadow
	@Final
	@Mutable
	public static int MAX_HORIZONTAL_COORDINATE;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$expandMaxHorizontal(CallbackInfo ci) {
		MAX_HORIZONTAL_COORDINATE = Integer.MAX_VALUE;
	}

	@Inject(method = "asLong(III)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$packUnboundedBlock(int x, int y, int z, CallbackInfoReturnable<Long> cir) {
		cir.setReturnValue(PackedCoordRegistry.packBlock(x, y, z));
	}

	@Inject(method = "asLong()J", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$packInstanceBlock(CallbackInfoReturnable<Long> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (self.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(PackedCoordRegistry.packBlockBig(
				self.cubicBigInt$getBigX(),
				self.cubicBigInt$getBigY(),
				self.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "getX(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackX(long blockNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedBlock(blockNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackBlockX(blockNode));
		}
	}

	@Inject(method = "getY(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackY(long blockNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedBlock(blockNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackBlockY(blockNode));
		}
	}

	@Inject(method = "getZ(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackZ(long blockNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedBlock(blockNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackBlockZ(blockNode));
		}
	}

	@Inject(method = "of(J)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofLong(long blockNode, CallbackInfoReturnable<BlockPos> cir) {
		if (PackedCoordRegistry.isBigBlock(blockNode)) {
			BigBlockPos bigPos = PackedCoordRegistry.unpackBlockBig(blockNode);
			cir.setReturnValue(BigVec3iAccess.createBlockPos(bigPos));
		}
	}

	@Inject(method = "offset(JIII)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$offsetLong(long blockNode, int stepX, int stepY, int stepZ, CallbackInfoReturnable<Long> cir) {
		if (PackedCoordRegistry.isTaggedBlock(blockNode)) {
			cir.setReturnValue(PackedCoordRegistry.offsetBlock(blockNode, stepX, stepY, stepZ));
		}
	}

	@Inject(method = "containing(Lnet/minecraft/core/Position;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$containingBigPosition(Position pos, CallbackInfoReturnable<BlockPos> cir) {
		if (pos instanceof BigVec3Access bigVec && bigVec.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(bigVec.cubicBigInt$toBigVec3().toBlockPos()));
		}
	}

	@Inject(method = "offset(III)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$offsetBig(int dx, int dy, int dz, CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (!self.cubicBigInt$hasBigCoords()) {
			return;
		}
		if (dx == 0 && dy == 0 && dz == 0) {
			cir.setReturnValue((BlockPos) (Object) this);
			return;
		}
		cir.setReturnValue(BigVec3iAccess.createBlockPos(
			self.cubicBigInt$getBigX().add(BigInteger.valueOf(dx)),
			self.cubicBigInt$getBigY().add(BigInteger.valueOf(dy)),
			self.cubicBigInt$getBigZ().add(BigInteger.valueOf(dz))
		));
	}

	@Inject(method = "offset(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$offsetVecBig(Vec3i vec, CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		BigVec3iAccess other = (BigVec3iAccess) vec;
		if (!self.cubicBigInt$hasBigCoords() && !other.cubicBigInt$hasBigCoords()) {
			return;
		}
		cir.setReturnValue(BigVec3iAccess.createBlockPos(
			self.cubicBigInt$getBigX().add(other.cubicBigInt$getBigX()),
			self.cubicBigInt$getBigY().add(other.cubicBigInt$getBigY()),
			self.cubicBigInt$getBigZ().add(other.cubicBigInt$getBigZ())
		));
	}

	@Inject(method = "subtract(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$subtractVecBig(Vec3i vec, CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		BigVec3iAccess other = (BigVec3iAccess) vec;
		if (!self.cubicBigInt$hasBigCoords() && !other.cubicBigInt$hasBigCoords()) {
			return;
		}
		cir.setReturnValue(BigVec3iAccess.createBlockPos(
			self.cubicBigInt$getBigX().subtract(other.cubicBigInt$getBigX()),
			self.cubicBigInt$getBigY().subtract(other.cubicBigInt$getBigY()),
			self.cubicBigInt$getBigZ().subtract(other.cubicBigInt$getBigZ())
		));
	}

	@Inject(method = "immutable", at = @At("RETURN"), cancellable = true)
	private void cubicBigInt$preserveOnImmutable(CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		BlockPos result = cir.getReturnValue();
		if (self.cubicBigInt$hasBigCoords() && result != (Object) this) {
			((BigVec3iAccess) result).cubicBigInt$setBigCoords(
				self.cubicBigInt$getBigX(),
				self.cubicBigInt$getBigY(),
				self.cubicBigInt$getBigZ()
			);
		}
	}
}
