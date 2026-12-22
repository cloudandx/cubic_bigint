package org.cloudandx.cubic_bigint.mc;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.CubePos;

/** Duck interface for accessing BigInteger coordinates on Vec3i, BlockPos, and SectionPos. */
public interface BigVec3iAccess {
	boolean cubicBigInt$hasBigCoords();

	BigInteger cubicBigInt$getBigX();

	BigInteger cubicBigInt$getBigY();

	BigInteger cubicBigInt$getBigZ();

	void cubicBigInt$setBigCoords(BigInteger x, BigInteger y, BigInteger z);

	default BigBlockPos cubicBigInt$toBigBlockPos() {
		return new BigBlockPos(cubicBigInt$getBigX(), cubicBigInt$getBigY(), cubicBigInt$getBigZ());
	}

	default CubePos cubicBigInt$toCubePos() {
		return new CubePos(cubicBigInt$getBigX(), cubicBigInt$getBigY(), cubicBigInt$getBigZ());
	}

	static BigVec3iAccess of(Vec3i vec) {
		Objects.requireNonNull(vec, "vec");
		return (BigVec3iAccess) vec;
	}

	static BlockPos createBlockPos(BigInteger x, BigInteger y, BigInteger z) {
		BlockPos pos = new BlockPos(x.intValue(), y.intValue(), z.intValue());
		((BigVec3iAccess) pos).cubicBigInt$setBigCoords(x, y, z);
		return pos;
	}

	static BlockPos createBlockPos(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return createBlockPos(pos.x(), pos.y(), pos.z());
	}

	static SectionPos createSectionPos(BigInteger x, BigInteger y, BigInteger z) {
		SectionPos pos = SectionPos.of(x.intValue(), y.intValue(), z.intValue());
		((BigVec3iAccess) pos).cubicBigInt$setBigCoords(x, y, z);
		return pos;
	}

	static SectionPos createSectionPos(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		return createSectionPos(pos.x(), pos.y(), pos.z());
	}
}
