package org.cloudandx.cubic_bigint.mixin.world;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;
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

/** Prevents 32-bit overflow in StructurePiece bounding boxes, chunk proximity checks, world positions, and fill loops. */
@Mixin(StructurePiece.class)
public abstract class StructurePieceMixin {
	@Unique
	private static final BigInteger CHUNK_MAX_OFFSET = BigInteger.valueOf(15);

	@Shadow
	protected BoundingBox boundingBox;

	@Shadow
	public abstract @Nullable Direction getOrientation();

	@Shadow
	protected abstract void placeBlock(WorldGenLevel level, BlockState blockState, int x, int y, int z, BoundingBox chunkBB);

	@Shadow
	protected abstract BlockState getBlock(net.minecraft.world.level.BlockGetter level, int x, int y, int z, BoundingBox chunkBB);

	@Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$makeBoundingBoxBig(
		int x,
		int y,
		int z,
		Direction direction,
		int width,
		int height,
		int depth,
		CallbackInfoReturnable<BoundingBox> cir
	) {
		long maxX = direction.getAxis() == Direction.Axis.Z ? (long) x + width - 1L : (long) x + depth - 1L;
		long maxY = (long) y + height - 1L;
		long maxZ = direction.getAxis() == Direction.Axis.Z ? (long) z + depth - 1L : (long) z + width - 1L;
		if (!cubicBigInt$fitsInt(maxX) || !cubicBigInt$fitsInt(maxY) || !cubicBigInt$fitsInt(maxZ)) {
			cir.setReturnValue(BigBoundingBoxAccess.createBoundingBox(
				BigInteger.valueOf(x),
				BigInteger.valueOf(y),
				BigInteger.valueOf(z),
				BigInteger.valueOf(maxX),
				BigInteger.valueOf(maxY),
				BigInteger.valueOf(maxZ)
			));
		}
	}

	@Inject(method = "isCloseToChunk", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$isCloseToChunkBig(ChunkPos pos, int distance, CallbackInfoReturnable<Boolean> cir) {
		BigChunkPosAccess chunkAccess = BigChunkPosAccess.of(pos);
		BigBoundingBoxAccess bbAccess = BigBoundingBoxAccess.of(this.boundingBox);
		BigInteger cx = chunkAccess.cubicBigInt$getBigX().shiftLeft(4);
		BigInteger cz = chunkAccess.cubicBigInt$getBigZ().shiftLeft(4);
		BigInteger dist = BigInteger.valueOf(distance);
		BigBoundingBox box = bbAccess.cubicBigInt$toBigBoundingBox();
		cir.setReturnValue(box.intersectsXZ(
			cx.subtract(dist),
			cz.subtract(dist),
			cx.add(CHUNK_MAX_OFFSET).add(dist),
			cz.add(CHUNK_MAX_OFFSET).add(dist)
		));
	}

	@Inject(method = "getWorldPos", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getWorldPosBig(int x, int y, int z, CallbackInfoReturnable<BlockPos.MutableBlockPos> cir) {
		Direction orientation = this.getOrientation();
		if (orientation == null) {
			return;
		}
		BigBoundingBoxAccess bbAccess = BigBoundingBoxAccess.of(this.boundingBox);
		if (!bbAccess.cubicBigInt$hasBigBounds()) {
			long wx = switch (orientation) {
				case NORTH, SOUTH -> (long) this.boundingBox.minX() + x;
				case WEST -> (long) this.boundingBox.maxX() - z;
				case EAST -> (long) this.boundingBox.minX() + z;
				default -> x;
			};
			long wy = (long) this.boundingBox.minY() + y;
			long wz = switch (orientation) {
				case NORTH -> (long) this.boundingBox.maxZ() - z;
				case SOUTH -> (long) this.boundingBox.minZ() + z;
				case WEST, EAST -> (long) this.boundingBox.minZ() + x;
				default -> z;
			};
			if (cubicBigInt$fitsInt(wx) && cubicBigInt$fitsInt(wy) && cubicBigInt$fitsInt(wz)) {
				return;
			}
		}

		BigInteger bx = BigInteger.valueOf(x);
		BigInteger by = BigInteger.valueOf(y);
		BigInteger bz = BigInteger.valueOf(z);
		BigInteger wx = switch (orientation) {
			case NORTH, SOUTH -> bbAccess.cubicBigInt$getBigMinX().add(bx);
			case WEST -> bbAccess.cubicBigInt$getBigMaxX().subtract(bz);
			case EAST -> bbAccess.cubicBigInt$getBigMinX().add(bz);
			default -> bx;
		};
		BigInteger wy = bbAccess.cubicBigInt$getBigMinY().add(by);
		BigInteger wz = switch (orientation) {
			case NORTH -> bbAccess.cubicBigInt$getBigMaxZ().subtract(bz);
			case SOUTH -> bbAccess.cubicBigInt$getBigMinZ().add(bz);
			case WEST, EAST -> bbAccess.cubicBigInt$getBigMinZ().add(bx);
			default -> bz;
		};
		BlockPos.MutableBlockPos out = new BlockPos.MutableBlockPos();
		BigVec3iAccess.of(out).cubicBigInt$setBigCoords(wx, wy, wz);
		cir.setReturnValue(out);
	}

	@Inject(method = "generateAirBox", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$guardGenerateAirBoxLoop(
		WorldGenLevel level,
		BoundingBox chunkBB,
		int x0,
		int y0,
		int z0,
		int x1,
		int y1,
		int z1,
		CallbackInfo ci
	) {
		if (x1 != Integer.MAX_VALUE && y1 != Integer.MAX_VALUE && z1 != Integer.MAX_VALUE) {
			return;
		}
		BlockState air = Blocks.AIR.defaultBlockState();
		for (long y = y0; y <= y1; y++) {
			for (long x = x0; x <= x1; x++) {
				for (long z = z0; z <= z1; z++) {
					this.placeBlock(level, air, (int) x, (int) y, (int) z, chunkBB);
				}
			}
		}
		ci.cancel();
	}

	@Inject(
		method = "generateBox(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;IIIIIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Z)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$guardGenerateBoxLoop(
		WorldGenLevel level,
		BoundingBox chunkBB,
		int x0,
		int y0,
		int z0,
		int x1,
		int y1,
		int z1,
		BlockState edgeBlock,
		BlockState fillBlock,
		boolean skipAir,
		CallbackInfo ci
	) {
		if (x1 != Integer.MAX_VALUE && y1 != Integer.MAX_VALUE && z1 != Integer.MAX_VALUE) {
			return;
		}
		for (long y = y0; y <= y1; y++) {
			for (long x = x0; x <= x1; x++) {
				for (long z = z0; z <= z1; z++) {
					int ix = (int) x;
					int iy = (int) y;
					int iz = (int) z;
					if (!skipAir || !this.getBlock(level, ix, iy, iz, chunkBB).isAir()) {
						if (y != y0 && y != y1 && x != x0 && x != x1 && z != z0 && z != z1) {
							this.placeBlock(level, fillBlock, ix, iy, iz, chunkBB);
						} else {
							this.placeBlock(level, edgeBlock, ix, iy, iz, chunkBB);
						}
					}
				}
			}
		}
		ci.cancel();
	}

	@Inject(
		method = "generateBox(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;IIIIIIZLnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/structure/StructurePiece$BlockSelector;)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$guardGenerateSelectorBoxLoop(
		WorldGenLevel level,
		BoundingBox chunkBB,
		int x0,
		int y0,
		int z0,
		int x1,
		int y1,
		int z1,
		boolean skipAir,
		RandomSource random,
		StructurePiece.BlockSelector selector,
		CallbackInfo ci
	) {
		if (x1 != Integer.MAX_VALUE && y1 != Integer.MAX_VALUE && z1 != Integer.MAX_VALUE) {
			return;
		}
		for (long y = y0; y <= y1; y++) {
			for (long x = x0; x <= x1; x++) {
				for (long z = z0; z <= z1; z++) {
					int ix = (int) x;
					int iy = (int) y;
					int iz = (int) z;
					if (!skipAir || !this.getBlock(level, ix, iy, iz, chunkBB).isAir()) {
						selector.next(random, ix, iy, iz, y == y0 || y == y1 || x == x0 || x == x1 || z == z0 || z == z1);
						this.placeBlock(level, selector.getNext(), ix, iy, iz, chunkBB);
					}
				}
			}
		}
		ci.cancel();
	}

	@Unique
	private static boolean cubicBigInt$fitsInt(long value) {
		return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
	}
}
