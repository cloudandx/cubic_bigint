package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigInteger;
import java.util.Iterator;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.cloudandx.cubic_bigint.mc.BigChunkPosAccess;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Attaches lazy BigInteger bounds to BoundingBox and delegates box math when values exceed 32-bit int range. */
@Mixin(BoundingBox.class)
public abstract class BoundingBoxMixin implements BigBoundingBoxAccess {
	@Shadow
	private int minX;

	@Shadow
	private int minY;

	@Shadow
	private int minZ;

	@Shadow
	private int maxX;

	@Shadow
	private int maxY;

	@Shadow
	private int maxZ;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMinX;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMinY;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMinZ;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMaxX;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMaxY;

	@Unique
	private @Nullable BigInteger cubicBigInt$bigMaxZ;

	@Inject(method = "<init>(Lnet/minecraft/core/BlockPos;)V", at = @At("TAIL"))
	private void cubicBigInt$initFromBlockPos(BlockPos content, CallbackInfo ci) {
		BigVec3iAccess access = BigVec3iAccess.of(content);
		if (access.cubicBigInt$hasBigCoords()) {
			BigInteger bx = access.cubicBigInt$getBigX();
			BigInteger by = access.cubicBigInt$getBigY();
			BigInteger bz = access.cubicBigInt$getBigZ();
			this.cubicBigInt$setBigBounds(bx, by, bz, bx, by, bz);
		}
	}

	@Override
	public boolean cubicBigInt$hasBigBounds() {
		return this.cubicBigInt$bigMinX != null;
	}

	@Override
	public BigInteger cubicBigInt$getBigMinX() {
		return this.cubicBigInt$bigMinX != null ? this.cubicBigInt$bigMinX : BigInteger.valueOf(this.minX);
	}

	@Override
	public BigInteger cubicBigInt$getBigMinY() {
		return this.cubicBigInt$bigMinY != null ? this.cubicBigInt$bigMinY : BigInteger.valueOf(this.minY);
	}

	@Override
	public BigInteger cubicBigInt$getBigMinZ() {
		return this.cubicBigInt$bigMinZ != null ? this.cubicBigInt$bigMinZ : BigInteger.valueOf(this.minZ);
	}

	@Override
	public BigInteger cubicBigInt$getBigMaxX() {
		return this.cubicBigInt$bigMaxX != null ? this.cubicBigInt$bigMaxX : BigInteger.valueOf(this.maxX);
	}

	@Override
	public BigInteger cubicBigInt$getBigMaxY() {
		return this.cubicBigInt$bigMaxY != null ? this.cubicBigInt$bigMaxY : BigInteger.valueOf(this.maxY);
	}

	@Override
	public BigInteger cubicBigInt$getBigMaxZ() {
		return this.cubicBigInt$bigMaxZ != null ? this.cubicBigInt$bigMaxZ : BigInteger.valueOf(this.maxZ);
	}

	@Override
	public void cubicBigInt$setBigBounds(
		BigInteger minX,
		BigInteger minY,
		BigInteger minZ,
		BigInteger maxX,
		BigInteger maxY,
		BigInteger maxZ
	) {
		BigBoundingBox normalized = new BigBoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
		this.minX = normalized.minX().intValue();
		this.minY = normalized.minY().intValue();
		this.minZ = normalized.minZ().intValue();
		this.maxX = normalized.maxX().intValue();
		this.maxY = normalized.maxY().intValue();
		this.maxZ = normalized.maxZ().intValue();

		if (normalized.fitsInIntRange()) {
			this.cubicBigInt$bigMinX = null;
			this.cubicBigInt$bigMinY = null;
			this.cubicBigInt$bigMinZ = null;
			this.cubicBigInt$bigMaxX = null;
			this.cubicBigInt$bigMaxY = null;
			this.cubicBigInt$bigMaxZ = null;
		} else {
			this.cubicBigInt$bigMinX = normalized.minX();
			this.cubicBigInt$bigMinY = normalized.minY();
			this.cubicBigInt$bigMinZ = normalized.minZ();
			this.cubicBigInt$bigMaxX = normalized.maxX();
			this.cubicBigInt$bigMaxY = normalized.maxY();
			this.cubicBigInt$bigMaxZ = normalized.maxZ();
		}
	}

	@Inject(method = "fromCorners", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$fromCornersBig(Vec3i pos0, Vec3i pos1, CallbackInfoReturnable<BoundingBox> cir) {
		BigVec3iAccess a = BigVec3iAccess.of(pos0);
		BigVec3iAccess b = BigVec3iAccess.of(pos1);
		if (a.cubicBigInt$hasBigCoords() || b.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(
				a.cubicBigInt$getBigX(),
				a.cubicBigInt$getBigY(),
				a.cubicBigInt$getBigZ(),
				b.cubicBigInt$getBigX(),
				b.cubicBigInt$getBigY(),
				b.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "orientBox", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$orientBoxBig(
		int footX,
		int footY,
		int footZ,
		int offX,
		int offY,
		int offZ,
		int width,
		int height,
		int depth,
		Direction direction,
		CallbackInfoReturnable<BoundingBox> cir
	) {
		long ly0 = (long) footY + offY;
		long ly1 = (long) footY + height - 1L + offY;
		long lx0;
		long lx1;
		long lz0;
		long lz1;
		switch (direction) {
			case NORTH -> {
				lx0 = (long) footX + offX;
				lx1 = (long) footX + width - 1L + offX;
				lz0 = (long) footZ - depth + 1L + offZ;
				lz1 = (long) footZ + offZ;
			}
			case WEST -> {
				lx0 = (long) footX - depth + 1L + offZ;
				lx1 = (long) footX + offZ;
				lz0 = (long) footZ + offX;
				lz1 = (long) footZ + width - 1L + offX;
			}
			case EAST -> {
				lx0 = (long) footX + offZ;
				lx1 = (long) footX + depth - 1L + offZ;
				lz0 = (long) footZ + offX;
				lz1 = (long) footZ + width - 1L + offX;
			}
			default -> {
				lx0 = (long) footX + offX;
				lx1 = (long) footX + width - 1L + offX;
				lz0 = (long) footZ + offZ;
				lz1 = (long) footZ + depth - 1L + offZ;
			}
		}
		if (!cubicBigInt$fitsInt(lx0) || !cubicBigInt$fitsInt(lx1)
			|| !cubicBigInt$fitsInt(ly0) || !cubicBigInt$fitsInt(ly1)
			|| !cubicBigInt$fitsInt(lz0) || !cubicBigInt$fitsInt(lz1)) {
			BigBoundingBox big = BigBoundingBox.orientBox(
				BigInteger.valueOf(footX),
				BigInteger.valueOf(footY),
				BigInteger.valueOf(footZ),
				offX,
				offY,
				offZ,
				width,
				height,
				depth,
				direction
			);
			cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(big));
		}
	}

	@Inject(method = "intersectingChunks", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectingChunksBig(CallbackInfoReturnable<Stream<ChunkPos>> cir) {
		if (!this.cubicBigInt$hasBigBounds()) {
			return;
		}
		ChunkPos minChunk = BigChunkPosAccess.createChunkPos(
			BigMath.floorDiv16(this.cubicBigInt$getBigMinX()),
			BigMath.floorDiv16(this.cubicBigInt$getBigMinZ())
		);
		ChunkPos maxChunk = BigChunkPosAccess.createChunkPos(
			BigMath.floorDiv16(this.cubicBigInt$getBigMaxX()),
			BigMath.floorDiv16(this.cubicBigInt$getBigMaxZ())
		);
		cir.setReturnValue(ChunkPos.rangeClosed(minChunk, maxChunk));
	}

	@Inject(method = "intersects(Lnet/minecraft/world/level/levelgen/structure/BoundingBox;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsBoxBig(BoundingBox other, CallbackInfoReturnable<Boolean> cir) {
		BigBoundingBoxAccess otherAccess = BigBoundingBoxAccess.of(other);
		if (this.cubicBigInt$hasBigBounds() || otherAccess.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().intersects(otherAccess.cubicBigInt$toBigBoundingBox()));
		}
	}

	@Inject(method = "intersects(IIIIII)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsInts6Big(
		int minX,
		int minY,
		int minZ,
		int maxX,
		int maxY,
		int maxZ,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (this.cubicBigInt$hasBigBounds()) {
			BigBoundingBox other = new BigBoundingBox(
				BigInteger.valueOf(minX),
				BigInteger.valueOf(minY),
				BigInteger.valueOf(minZ),
				BigInteger.valueOf(maxX),
				BigInteger.valueOf(maxY),
				BigInteger.valueOf(maxZ)
			);
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().intersects(other));
		}
	}

	@Inject(method = "intersects(IIII)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$intersectsInts4Big(
		int minX,
		int minZ,
		int maxX,
		int maxZ,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().intersectsXZ(
				BigInteger.valueOf(minX),
				BigInteger.valueOf(minZ),
				BigInteger.valueOf(maxX),
				BigInteger.valueOf(maxZ)
			));
		}
	}

	@Inject(method = "encapsulatingBoxes", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$encapsulatingBoxesBig(
		Iterable<BoundingBox> iterable,
		CallbackInfoReturnable<Optional<BoundingBox>> cir
	) {
		Iterator<BoundingBox> it = iterable.iterator();
		if (!it.hasNext()) {
			cir.setReturnValue(Optional.empty());
			return;
		}
		BoundingBox first = it.next();
		BigBoundingBoxAccess firstAccess = BigBoundingBoxAccess.of(first);
		BoundingBox result = firstAccess.cubicBigInt$hasBigBounds()
			? BigBoundingBoxAccess.createBoundingBox(firstAccess.cubicBigInt$toBigBoundingBox())
			: new BoundingBox(first.minX(), first.minY(), first.minZ(), first.maxX(), first.maxY(), first.maxZ());
		it.forEachRemaining(result::encapsulate);
		cir.setReturnValue(Optional.of(result));
	}

	@Inject(
		method = "encapsulate(Lnet/minecraft/world/level/levelgen/structure/BoundingBox;)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$encapsulateBoxBig(BoundingBox other, CallbackInfoReturnable<BoundingBox> cir) {
		BigBoundingBoxAccess otherAccess = BigBoundingBoxAccess.of(other);
		if (this.cubicBigInt$hasBigBounds() || otherAccess.cubicBigInt$hasBigBounds()) {
			BigBoundingBox merged = this.cubicBigInt$toBigBoundingBox().encapsulate(otherAccess.cubicBigInt$toBigBoundingBox());
			this.cubicBigInt$setBigBounds(
				merged.minX(), merged.minY(), merged.minZ(),
				merged.maxX(), merged.maxY(), merged.maxZ()
			);
			cir.setReturnValue((BoundingBox) (Object) this);
		}
	}

	@Inject(method = "encapsulating", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$encapsulatingBig(
		BoundingBox a,
		BoundingBox b,
		CallbackInfoReturnable<BoundingBox> cir
	) {
		BigBoundingBoxAccess accessA = BigBoundingBoxAccess.of(a);
		BigBoundingBoxAccess accessB = BigBoundingBoxAccess.of(b);
		if (accessA.cubicBigInt$hasBigBounds() || accessB.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(
				accessA.cubicBigInt$toBigBoundingBox().encapsulate(accessB.cubicBigInt$toBigBoundingBox())
			));
		}
	}

	@Inject(
		method = "encapsulate(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$encapsulatePosBig(BlockPos pos, CallbackInfoReturnable<BoundingBox> cir) {
		BigVec3iAccess posAccess = BigVec3iAccess.of(pos);
		if (this.cubicBigInt$hasBigBounds() || posAccess.cubicBigInt$hasBigCoords()) {
			BigBoundingBox merged = this.cubicBigInt$toBigBoundingBox().encapsulate(
				posAccess.cubicBigInt$getBigX(),
				posAccess.cubicBigInt$getBigY(),
				posAccess.cubicBigInt$getBigZ()
			);
			this.cubicBigInt$setBigBounds(
				merged.minX(), merged.minY(), merged.minZ(),
				merged.maxX(), merged.maxY(), merged.maxZ()
			);
			cir.setReturnValue((BoundingBox) (Object) this);
		}
	}

	@Inject(method = "move(III)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$moveIntsBig(int dx, int dy, int dz, CallbackInfoReturnable<BoundingBox> cir) {
		if (!this.cubicBigInt$hasBigBounds()) {
			long nx0 = (long) this.minX + dx;
			long ny0 = (long) this.minY + dy;
			long nz0 = (long) this.minZ + dz;
			long nx1 = (long) this.maxX + dx;
			long ny1 = (long) this.maxY + dy;
			long nz1 = (long) this.maxZ + dz;
			if (cubicBigInt$fitsInt(nx0) && cubicBigInt$fitsInt(ny0) && cubicBigInt$fitsInt(nz0)
				&& cubicBigInt$fitsInt(nx1) && cubicBigInt$fitsInt(ny1) && cubicBigInt$fitsInt(nz1)) {
				return;
			}
		}
		BigBoundingBox moved = this.cubicBigInt$toBigBoundingBox().moved(
			BigInteger.valueOf(dx),
			BigInteger.valueOf(dy),
			BigInteger.valueOf(dz)
		);
		this.cubicBigInt$setBigBounds(
			moved.minX(), moved.minY(), moved.minZ(),
			moved.maxX(), moved.maxY(), moved.maxZ()
		);
		cir.setReturnValue((BoundingBox) (Object) this);
	}

	@Inject(method = "move(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$moveVecBig(Vec3i amount, CallbackInfoReturnable<BoundingBox> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(amount);
		if (this.cubicBigInt$hasBigBounds() || access.cubicBigInt$hasBigCoords()) {
			BigBoundingBox moved = this.cubicBigInt$toBigBoundingBox().moved(
				access.cubicBigInt$getBigX(),
				access.cubicBigInt$getBigY(),
				access.cubicBigInt$getBigZ()
			);
			this.cubicBigInt$setBigBounds(
				moved.minX(), moved.minY(), moved.minZ(),
				moved.maxX(), moved.maxY(), moved.maxZ()
			);
			cir.setReturnValue((BoundingBox) (Object) this);
		}
	}

	@Inject(method = "moved", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$movedBig(int dx, int dy, int dz, CallbackInfoReturnable<BoundingBox> cir) {
		if (!this.cubicBigInt$hasBigBounds()) {
			long nx0 = (long) this.minX + dx;
			long ny0 = (long) this.minY + dy;
			long nz0 = (long) this.minZ + dz;
			long nx1 = (long) this.maxX + dx;
			long ny1 = (long) this.maxY + dy;
			long nz1 = (long) this.maxZ + dz;
			if (cubicBigInt$fitsInt(nx0) && cubicBigInt$fitsInt(ny0) && cubicBigInt$fitsInt(nz0)
				&& cubicBigInt$fitsInt(nx1) && cubicBigInt$fitsInt(ny1) && cubicBigInt$fitsInt(nz1)) {
				return;
			}
		}
		cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(
			this.cubicBigInt$toBigBoundingBox().moved(
				BigInteger.valueOf(dx),
				BigInteger.valueOf(dy),
				BigInteger.valueOf(dz)
			)
		));
	}

	@Inject(method = "inflatedBy(III)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$inflatedByBig(
		int inflateX,
		int inflateY,
		int inflateZ,
		CallbackInfoReturnable<BoundingBox> cir
	) {
		if (!this.cubicBigInt$hasBigBounds()) {
			long nx0 = (long) this.minX - inflateX;
			long ny0 = (long) this.minY - inflateY;
			long nz0 = (long) this.minZ - inflateZ;
			long nx1 = (long) this.maxX + inflateX;
			long ny1 = (long) this.maxY + inflateY;
			long nz1 = (long) this.maxZ + inflateZ;
			if (cubicBigInt$fitsInt(nx0) && cubicBigInt$fitsInt(ny0) && cubicBigInt$fitsInt(nz0)
				&& cubicBigInt$fitsInt(nx1) && cubicBigInt$fitsInt(ny1) && cubicBigInt$fitsInt(nz1)) {
				return;
			}
		}
		cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(
			this.cubicBigInt$toBigBoundingBox().inflatedBy(
				BigInteger.valueOf(inflateX),
				BigInteger.valueOf(inflateY),
				BigInteger.valueOf(inflateZ)
			)
		));
	}

	@Inject(method = "isInside(Lnet/minecraft/core/Vec3i;)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$isInsideVecBig(Vec3i pos, CallbackInfoReturnable<Boolean> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (this.cubicBigInt$hasBigBounds() || access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().isInside(
				access.cubicBigInt$getBigX(),
				access.cubicBigInt$getBigY(),
				access.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "isInside(III)Z", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$isInsideIntsBig(int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().isInside(
				BigInteger.valueOf(x),
				BigInteger.valueOf(y),
				BigInteger.valueOf(z)
			));
		}
	}

	@Inject(method = "getLength", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getLengthBig(CallbackInfoReturnable<Vec3i> cir) {
		if (!this.cubicBigInt$hasBigBounds()) {
			long lx = (long) this.maxX - this.minX;
			long ly = (long) this.maxY - this.minY;
			long lz = (long) this.maxZ - this.minZ;
			if (cubicBigInt$fitsInt(lx) && cubicBigInt$fitsInt(ly) && cubicBigInt$fitsInt(lz)) {
				return;
			}
		}
		BigInteger lx = this.cubicBigInt$getBigMaxX().subtract(this.cubicBigInt$getBigMinX());
		BigInteger ly = this.cubicBigInt$getBigMaxY().subtract(this.cubicBigInt$getBigMinY());
		BigInteger lz = this.cubicBigInt$getBigMaxZ().subtract(this.cubicBigInt$getBigMinZ());
		Vec3i vec = new Vec3i(lx.intValue(), ly.intValue(), lz.intValue());
		BigVec3iAccess.of(vec).cubicBigInt$setBigCoords(lx, ly, lz);
		cir.setReturnValue(vec);
	}

	@Inject(method = "getXSpan", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getXSpanBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().clampedXSpan());
			return;
		}
		long span = (long) this.maxX - (long) this.minX + 1L;
		if (span > Integer.MAX_VALUE) {
			cir.setReturnValue(Integer.MAX_VALUE);
		}
	}

	@Inject(method = "getYSpan", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getYSpanBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().clampedYSpan());
			return;
		}
		long span = (long) this.maxY - (long) this.minY + 1L;
		if (span > Integer.MAX_VALUE) {
			cir.setReturnValue(Integer.MAX_VALUE);
		}
	}

	@Inject(method = "getZSpan", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getZSpanBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().clampedZSpan());
			return;
		}
		long span = (long) this.maxZ - (long) this.minZ + 1L;
		if (span > Integer.MAX_VALUE) {
			cir.setReturnValue(Integer.MAX_VALUE);
		}
	}

	@Inject(method = "getCenter", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getCenterBig(CallbackInfoReturnable<BlockPos> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(this.cubicBigInt$toBigBoundingBox().getCenter()));
			return;
		}
		long cx = (long) this.minX + (((long) this.maxX - (long) this.minX + 1L) / 2L);
		long cy = (long) this.minY + (((long) this.maxY - (long) this.minY + 1L) / 2L);
		long cz = (long) this.minZ + (((long) this.maxZ - (long) this.minZ + 1L) / 2L);
		if (cubicBigInt$fitsInt(cx) && cubicBigInt$fitsInt(cy) && cubicBigInt$fitsInt(cz)) {
			cir.setReturnValue(new BlockPos((int) cx, (int) cy, (int) cz));
		} else {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(
				BigInteger.valueOf(cx),
				BigInteger.valueOf(cy),
				BigInteger.valueOf(cz)
			));
		}
	}

	@Inject(method = "forAllCorners", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$forAllCornersBig(Consumer<BlockPos> consumer, CallbackInfo ci) {
		if (!this.cubicBigInt$hasBigBounds()) {
			return;
		}
		BigInteger x0 = this.cubicBigInt$getBigMinX();
		BigInteger y0 = this.cubicBigInt$getBigMinY();
		BigInteger z0 = this.cubicBigInt$getBigMinZ();
		BigInteger x1 = this.cubicBigInt$getBigMaxX();
		BigInteger y1 = this.cubicBigInt$getBigMaxY();
		BigInteger z1 = this.cubicBigInt$getBigMaxZ();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		access.cubicBigInt$setBigCoords(x1, y1, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y1, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x1, y0, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y0, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x1, y1, z0);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y1, z0);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x1, y0, z0);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y0, z0);
		consumer.accept(pos);
		ci.cancel();
	}

	@Inject(method = "forAllTopCorners", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$forAllTopCornersBig(Consumer<BlockPos> consumer, CallbackInfo ci) {
		if (!this.cubicBigInt$hasBigBounds()) {
			return;
		}
		BigInteger x0 = this.cubicBigInt$getBigMinX();
		BigInteger y1 = this.cubicBigInt$getBigMaxY();
		BigInteger z0 = this.cubicBigInt$getBigMinZ();
		BigInteger x1 = this.cubicBigInt$getBigMaxX();
		BigInteger z1 = this.cubicBigInt$getBigMaxZ();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		access.cubicBigInt$setBigCoords(x1, y1, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y1, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x1, y1, z0);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y1, z0);
		consumer.accept(pos);
		ci.cancel();
	}

	@Inject(method = "forAllBottomCorners", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$forAllBottomCornersBig(Consumer<BlockPos> consumer, CallbackInfo ci) {
		if (!this.cubicBigInt$hasBigBounds()) {
			return;
		}
		BigInteger x0 = this.cubicBigInt$getBigMinX();
		BigInteger y0 = this.cubicBigInt$getBigMinY();
		BigInteger z0 = this.cubicBigInt$getBigMinZ();
		BigInteger x1 = this.cubicBigInt$getBigMaxX();
		BigInteger z1 = this.cubicBigInt$getBigMaxZ();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		access.cubicBigInt$setBigCoords(x1, y0, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y0, z1);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x1, y0, z0);
		consumer.accept(pos);
		access.cubicBigInt$setBigCoords(x0, y0, z0);
		consumer.accept(pos);
		ci.cancel();
	}

	@Inject(method = "equals", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$equalsBig(Object obj, CallbackInfoReturnable<Boolean> cir) {
		if (this == obj) {
			return;
		}
		if (obj instanceof BoundingBox other) {
			BigBoundingBoxAccess otherAccess = BigBoundingBoxAccess.of(other);
			if (this.cubicBigInt$hasBigBounds() || otherAccess.cubicBigInt$hasBigBounds()) {
				cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().equals(otherAccess.cubicBigInt$toBigBoundingBox()));
			}
		}
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hashCodeBig(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(Objects.hash(
				this.cubicBigInt$bigMinX,
				this.cubicBigInt$bigMinY,
				this.cubicBigInt$bigMinZ,
				this.cubicBigInt$bigMaxX,
				this.cubicBigInt$bigMaxY,
				this.cubicBigInt$bigMaxZ
			));
		}
	}

	@Inject(method = "toString", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$toStringBig(CallbackInfoReturnable<String> cir) {
		if (this.cubicBigInt$hasBigBounds()) {
			cir.setReturnValue(this.cubicBigInt$toBigBoundingBox().toString());
		}
	}

	@Unique
	private static boolean cubicBigInt$fitsInt(long value) {
		return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
	}
}
