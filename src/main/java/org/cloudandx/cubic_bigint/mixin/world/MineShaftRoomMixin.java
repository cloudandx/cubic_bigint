package org.cloudandx.cubic_bigint.mixin.world;

import java.math.BigInteger;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftStructure;
import org.cloudandx.cubic_bigint.mc.BigBoundingBoxAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fixes 32-bit overflow in MineShaftRoom's initial BoundingBox when placed near Integer.MAX_VALUE. */
@Mixin(MineshaftPieces.MineShaftRoom.class)
public abstract class MineShaftRoomMixin {
	@Inject(
		method = "<init>(ILnet/minecraft/util/RandomSource;IILnet/minecraft/world/level/levelgen/structure/structures/MineshaftStructure$Type;)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$repairRoomBoundsNearIntMax(
		int genDepth,
		RandomSource random,
		int west,
		int north,
		MineshaftStructure.Type type,
		CallbackInfo ci
	) {
		if ((long) west + 12L <= Integer.MAX_VALUE && (long) north + 12L <= Integer.MAX_VALUE) {
			return;
		}
		BoundingBox bb = ((StructurePiece) (Object) this).getBoundingBox();
		BigInteger minX = BigInteger.valueOf(west);
		BigInteger minY = BigInteger.valueOf(bb.minY());
		BigInteger minZ = BigInteger.valueOf(north);
		// If west + width overflowed int, BoundingBox swapped minX/maxX; recover positive room width mod 2^32.
		long wrappedMaxX = (long) west + 12L > Integer.MAX_VALUE ? Integer.toUnsignedLong(bb.minX() - west) : (long) bb.maxX() - west;
		long wrappedMaxZ = (long) north + 12L > Integer.MAX_VALUE ? Integer.toUnsignedLong(bb.minZ() - north) : (long) bb.maxZ() - north;
		long widthX = wrappedMaxX >= 7L && wrappedMaxX <= 12L ? wrappedMaxX : 7L;
		long widthZ = wrappedMaxZ >= 7L && wrappedMaxZ <= 12L ? wrappedMaxZ : 7L;
		BigBoundingBoxAccess.of(bb).cubicBigInt$setBigBounds(
			minX,
			minY,
			minZ,
			minX.add(BigInteger.valueOf(widthX)),
			BigInteger.valueOf(bb.maxY()),
			minZ.add(BigInteger.valueOf(widthZ))
		);
	}
}
