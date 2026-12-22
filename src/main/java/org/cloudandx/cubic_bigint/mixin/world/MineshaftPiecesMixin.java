package org.cloudandx.cubic_bigint.mixin.world;

import java.math.BigInteger;

import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Performs the horizontal extent check in MineshaftPieces.generateAndAddPiece with BigInteger to avoid 32-bit overflow. */
@Mixin(MineshaftPieces.class)
public abstract class MineshaftPiecesMixin {
	@Unique
	private static final BigInteger MAX_EXTENT_BLOCKS = BigInteger.valueOf(80);

	@Inject(method = "generateAndAddPiece", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$guardGenerateAndAddPiece(
		StructurePiece startPiece,
		StructurePiecesBuilder builder,
		RandomSource random,
		int footX,
		int footY,
		int footZ,
		Direction direction,
		int depth,
		CallbackInfoReturnable<StructurePiece> cir
	) {
		if (depth > 8) {
			cir.setReturnValue(null);
			return;
		}
		BigBoundingBox startBox = BigBoundingBoxAccess.toBigBoundingBox(startPiece.getBoundingBox());
		BigInteger dx = BigInteger.valueOf(footX).subtract(startBox.minX()).abs();
		BigInteger dz = BigInteger.valueOf(footZ).subtract(startBox.minZ()).abs();
		if (dx.compareTo(MAX_EXTENT_BLOCKS) > 0 || dz.compareTo(MAX_EXTENT_BLOCKS) > 0) {
			cir.setReturnValue(null);
		}
	}
}
