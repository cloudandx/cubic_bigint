package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cancels MineShaftCorridor.addChildren near 32-bit int limits to prevent loop wraparound. */
@Mixin(MineshaftPieces.MineShaftCorridor.class)
public abstract class MineShaftCorridorMixin {
	@Inject(method = "addChildren", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$guardCorridorBranchLoops(
		StructurePiece startPiece,
		StructurePiecesBuilder builder,
		RandomSource random,
		CallbackInfo ci
	) {
		BoundingBox bb = ((StructurePiece) (Object) this).getBoundingBox();
		if (BigBoundingBoxAccess.of(bb).cubicBigInt$hasBigBounds()
			|| bb.minX() <= Integer.MIN_VALUE + 8
			|| bb.maxX() >= Integer.MAX_VALUE - 8
			|| bb.minZ() <= Integer.MIN_VALUE + 8
			|| bb.maxZ() >= Integer.MAX_VALUE - 8) {
			ci.cancel();
		}
	}
}
