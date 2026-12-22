package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.mc.BigChunkPosAccess;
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

/** Attaches lazy BigInteger X/Z coords to ChunkPos, lifts isValid checks, and moves INVALID_CHUNK_POS. */
@Mixin(ChunkPos.class)
public abstract class ChunkPosMixin implements BigChunkPosAccess {
	@Shadow
	@Final
	@Mutable
	public static long INVALID_CHUNK_POS;

	@Shadow
	@Final
	private int x;

	@Shadow
	@Final
	private int z;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$moveInvalidSentinelAwayFrom30M(CallbackInfo ci) {
		// Move vanilla's pack(1875066, 1875066) sentinel away from playable coordinates near 30,001,056.
		INVALID_CHUNK_POS = ChunkPos.pack(Integer.MIN_VALUE, Integer.MIN_VALUE);
	}

	@Unique
	private @Nullable BigInteger cubicBigInt$bigX;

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
	public BigInteger cubicBigInt$getBigZ() {
		return this.cubicBigInt$bigZ != null ? this.cubicBigInt$bigZ : BigInteger.valueOf(this.z);
	}

	@Override
	public void cubicBigInt$setBigCoords(BigInteger bx, BigInteger bz) {
		Objects.requireNonNull(bx, "x");
		Objects.requireNonNull(bz, "z");
		if (BigMath.isWithinIntRange(bx) && BigMath.isWithinIntRange(bz)) {
			this.cubicBigInt$bigX = null;
			this.cubicBigInt$bigZ = null;
		} else {
			this.cubicBigInt$bigX = bx;
			this.cubicBigInt$bigZ = bz;
		}
	}

	@Inject(method = "isValid()Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$alwaysValidInstance(CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "isValid(II)Z", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$alwaysValidCoords(int x, int z, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(true);
	}

	@Inject(method = "containing", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$containingBigBlockPos(BlockPos pos, CallbackInfoReturnable<ChunkPos> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigChunkPosAccess.createChunkPos(
				BigMath.floorDiv16(access.cubicBigInt$getBigX()),
				BigMath.floorDiv16(access.cubicBigInt$getBigZ())
			));
		}
	}

	@Inject(method = "rangeClosed(Lnet/minecraft/world/level/ChunkPos;I)Ljava/util/stream/Stream;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$rangeClosedRadiusBig(ChunkPos center, int radius, CallbackInfoReturnable<Stream<ChunkPos>> cir) {
		BigChunkPosAccess access = BigChunkPosAccess.of(center);
		BigInteger cx = access.cubicBigInt$getBigX();
		BigInteger cz = access.cubicBigInt$getBigZ();
		BigInteger r = BigInteger.valueOf(radius);
		if (!access.cubicBigInt$hasBigCoords()) {
			long x0 = (long) center.x() - radius;
			long x1 = (long) center.x() + radius;
			long z0 = (long) center.z() - radius;
			long z1 = (long) center.z() + radius;
			if (x0 >= Integer.MIN_VALUE && x1 <= Integer.MAX_VALUE && z0 >= Integer.MIN_VALUE && z1 <= Integer.MAX_VALUE) {
				return;
			}
		}
		cir.setReturnValue(ChunkPos.rangeClosed(
			BigChunkPosAccess.createChunkPos(cx.subtract(r), cz.subtract(r)),
			BigChunkPosAccess.createChunkPos(cx.add(r), cz.add(r))
		));
	}

	@Inject(method = "rangeClosed(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/ChunkPos;)Ljava/util/stream/Stream;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$rangeClosedPairBig(ChunkPos from, ChunkPos to, CallbackInfoReturnable<Stream<ChunkPos>> cir) {
		BigChunkPosAccess fromAccess = BigChunkPosAccess.of(from);
		BigChunkPosAccess toAccess = BigChunkPosAccess.of(to);
		if (!fromAccess.cubicBigInt$hasBigCoords() && !toAccess.cubicBigInt$hasBigCoords()) {
			return;
		}
		BigInteger fromX = fromAccess.cubicBigInt$getBigX();
		BigInteger fromZ = fromAccess.cubicBigInt$getBigZ();
		BigInteger toX = toAccess.cubicBigInt$getBigX();
		BigInteger toZ = toAccess.cubicBigInt$getBigZ();
		BigInteger xStep = fromX.compareTo(toX) <= 0 ? BigInteger.ONE : BigInteger.ONE.negate();
		BigInteger zStep = fromZ.compareTo(toZ) <= 0 ? BigInteger.ONE : BigInteger.ONE.negate();
		BigInteger xSize = fromX.subtract(toX).abs().add(BigInteger.ONE);
		BigInteger zSize = fromZ.subtract(toZ).abs().add(BigInteger.ONE);
		BigInteger total = xSize.multiply(zSize);
		long est = total.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) >= 0 ? Long.MAX_VALUE : total.longValue();

		cir.setReturnValue(StreamSupport.stream(new Spliterators.AbstractSpliterator<ChunkPos>(est, 64) {
			private @Nullable BigInteger curX;
			private @Nullable BigInteger curZ;

			@Override
			public boolean tryAdvance(Consumer<? super ChunkPos> action) {
				if (this.curX == null) {
					this.curX = fromX;
					this.curZ = fromZ;
				} else if (this.curX.equals(toX)) {
					if (this.curZ.equals(toZ)) {
						return false;
					}
					this.curX = fromX;
					this.curZ = this.curZ.add(zStep);
				} else {
					this.curX = this.curX.add(xStep);
				}
				action.accept(BigChunkPosAccess.createChunkPos(this.curX, this.curZ));
				return true;
			}
		}, false));
	}

	@Inject(method = "equals", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$equalsBig(Object obj, CallbackInfoReturnable<Boolean> cir) {
		if (this == obj) {
			return;
		}
		if (obj instanceof ChunkPos other) {
			BigChunkPosAccess otherAccess = (BigChunkPosAccess) (Object) other;
			if (this.cubicBigInt$hasBigCoords() || otherAccess.cubicBigInt$hasBigCoords()) {
				cir.setReturnValue(
					this.cubicBigInt$getBigX().equals(otherAccess.cubicBigInt$getBigX())
						&& this.cubicBigInt$getBigZ().equals(otherAccess.cubicBigInt$getBigZ())
				);
			}
		}
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hashBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigMath.mixHash3D(this.cubicBigInt$bigX, BigInteger.ZERO, this.cubicBigInt$bigZ));
		}
	}
}
