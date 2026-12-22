package org.cloudandx.cubic_bigint.light;

import java.math.BigInteger;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;

/**
 * Horizontal (x, z) BigInteger column coordinate for sky-occlusion tracking.
 */
public record ColumnPos(BigInteger x, BigInteger z) {
	public ColumnPos {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(z, "z");
	}

	public static ColumnPos of(long x, long z) {
		return new ColumnPos(BigInteger.valueOf(x), BigInteger.valueOf(z));
	}

	public static ColumnPos fromBlock(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return new ColumnPos(pos.x(), pos.z());
	}

	@Override
	public int hashCode() {
		return BigMath.mixHash3D(x, BigInteger.ZERO, z);
	}

	@Override
	public String toString() {
		return "ColumnPos[" + x + ", " + z + "]";
	}
}
