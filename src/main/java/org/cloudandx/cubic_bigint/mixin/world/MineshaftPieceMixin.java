package org.cloudandx.cubic_bigint.mixin.world;

import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reimplements MineShaftPiece.isInInvalidLocation using BigInteger bounds to avoid 32-bit midpoint and loop overflow. */
@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces$MineShaftPiece")
public abstract class MineshaftPieceMixin {
	@Inject(method = "isInInvalidLocation", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$isInInvalidLocationBig(
		LevelAccessor level,
		BoundingBox chunkBB,
		CallbackInfoReturnable<Boolean> cir
	) {
		BigBoundingBox selfBox = BigBoundingBoxAccess.toBigBoundingBox(((StructurePiece) (Object) this).getBoundingBox());
		BigBoundingBox chunkBox = BigBoundingBoxAccess.toBigBoundingBox(chunkBB);
		Optional<BigBoundingBox> overlapOpt = selfBox.intersectExpandedOneWith(chunkBox);
		if (overlapOpt.isEmpty()) {
			cir.setReturnValue(true);
			return;
		}

		BigBoundingBox scan = overlapOpt.get();
		BigBlockPos mid = scan.midpoint();
		BlockPos.MutableBlockPos blockPos = new BlockPos.MutableBlockPos();
		BigVec3iAccess posAccess = BigVec3iAccess.of(blockPos);
		posAccess.cubicBigInt$setBigCoords(mid.x(), mid.y(), mid.z());
		if (level.getBiome(blockPos).is(BiomeTags.MINESHAFT_BLOCKING)) {
			cir.setReturnValue(true);
			return;
		}

		BigInteger x0 = scan.minX();
		BigInteger y0 = scan.minY();
		BigInteger z0 = scan.minZ();
		BigInteger x1 = scan.maxX();
		BigInteger y1 = scan.maxY();
		BigInteger z1 = scan.maxZ();

		for (BigInteger x = x0; x.compareTo(x1) <= 0; x = x.add(BigInteger.ONE)) {
			for (BigInteger z = z0; z.compareTo(z1) <= 0; z = z.add(BigInteger.ONE)) {
				posAccess.cubicBigInt$setBigCoords(x, y0, z);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
				posAccess.cubicBigInt$setBigCoords(x, y1, z);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
			}
		}

		for (BigInteger x = x0; x.compareTo(x1) <= 0; x = x.add(BigInteger.ONE)) {
			for (BigInteger y = y0; y.compareTo(y1) <= 0; y = y.add(BigInteger.ONE)) {
				posAccess.cubicBigInt$setBigCoords(x, y, z0);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
				posAccess.cubicBigInt$setBigCoords(x, y, z1);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
			}
		}

		for (BigInteger z = z0; z.compareTo(z1) <= 0; z = z.add(BigInteger.ONE)) {
			for (BigInteger y = y0; y.compareTo(y1) <= 0; y = y.add(BigInteger.ONE)) {
				posAccess.cubicBigInt$setBigCoords(x0, y, z);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
				posAccess.cubicBigInt$setBigCoords(x1, y, z);
				if (level.getBlockState(blockPos).liquid()) {
					cir.setReturnValue(true);
					return;
				}
			}
		}

		cir.setReturnValue(false);
	}
}
