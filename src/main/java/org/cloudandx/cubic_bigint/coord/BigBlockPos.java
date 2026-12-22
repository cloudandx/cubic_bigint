package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * BigInteger block coordinate on all three axes.
 */
public record BigBlockPos(BigInteger x, BigInteger y, BigInteger z) implements Comparable<BigBlockPos> {
	public static final BigBlockPos ZERO = new BigBlockPos(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);

	public BigBlockPos {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
	}

	public static BigBlockPos of(long x, long y, long z) {
		return new BigBlockPos(BigInteger.valueOf(x), BigInteger.valueOf(y), BigInteger.valueOf(z));
	}

	public static BigBlockPos of(BigInteger x, BigInteger y, BigInteger z) {
		return new BigBlockPos(x, y, z);
	}

	public static BigBlockPos fromVanilla(BlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return of(pos.getX(), pos.getY(), pos.getZ());
	}

	public static BigBlockPos containing(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return containing(vec.x(), vec.y(), vec.z());
	}

	public static BigBlockPos containing(BigDecimal x, BigDecimal y, BigDecimal z) {
		return new BigBlockPos(
			BigMath.floorToBigInt(x),
			BigMath.floorToBigInt(y),
			BigMath.floorToBigInt(z)
		);
	}

	public BigInteger cubeX() {
		return BigMath.floorDiv16(x);
	}

	public BigInteger cubeY() {
		return BigMath.floorDiv16(y);
	}

	public BigInteger cubeZ() {
		return BigMath.floorDiv16(z);
	}

	public CubePos toCubePos() {
		return CubePos.fromBlock(this);
	}

	public int localX() {
		return BigMath.floorMod16(x);
	}

	public int localY() {
		return BigMath.floorMod16(y);
	}

	public int localZ() {
		return BigMath.floorMod16(z);
	}

	public int localIndex() {
		return BigMath.localIndex(localX(), localY(), localZ());
	}

	public BigBlockPos offset(int dx, int dy, int dz) {
		if (dx == 0 && dy == 0 && dz == 0) {
			return this;
		}
		return offset(BigInteger.valueOf(dx), BigInteger.valueOf(dy), BigInteger.valueOf(dz));
	}

	public BigBlockPos offset(long dx, long dy, long dz) {
		if (dx == 0L && dy == 0L && dz == 0L) {
			return this;
		}
		return offset(BigInteger.valueOf(dx), BigInteger.valueOf(dy), BigInteger.valueOf(dz));
	}

	public BigBlockPos offset(BigInteger dx, BigInteger dy, BigInteger dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		if (dx.signum() == 0 && dy.signum() == 0 && dz.signum() == 0) {
			return this;
		}
		return new BigBlockPos(x.add(dx), y.add(dy), z.add(dz));
	}

	public BigBlockPos add(BigBlockPos delta) {
		Objects.requireNonNull(delta, "delta");
		return offset(delta.x, delta.y, delta.z);
	}

	public BigBlockPos subtract(BigBlockPos origin) {
		Objects.requireNonNull(origin, "origin");
		return new BigBlockPos(x.subtract(origin.x), y.subtract(origin.y), z.subtract(origin.z));
	}

	public BigBlockPos relative(Direction direction) {
		Objects.requireNonNull(direction, "direction");
		return offset(direction.getStepX(), direction.getStepY(), direction.getStepZ());
	}

	public BigBlockPos relative(Direction direction, int distance) {
		Objects.requireNonNull(direction, "direction");
		if (distance == 0) {
			return this;
		}
		return offset(
			(long) direction.getStepX() * distance,
			(long) direction.getStepY() * distance,
			(long) direction.getStepZ() * distance
		);
	}

	public BigBlockPos above() {
		return offset(0, 1, 0);
	}

	public BigBlockPos below() {
		return offset(0, -1, 0);
	}

	public BigBlockPos north() {
		return offset(0, 0, -1);
	}

	public BigBlockPos south() {
		return offset(0, 0, 1);
	}

	public BigBlockPos west() {
		return offset(-1, 0, 0);
	}

	public BigBlockPos east() {
		return offset(1, 0, 0);
	}

	public BigInteger manhattanDistance(BigBlockPos other) {
		Objects.requireNonNull(other, "other");
		return x.subtract(other.x).abs()
			.add(y.subtract(other.y).abs())
			.add(z.subtract(other.z).abs());
	}

	public BigInteger chebyshevDistance(BigBlockPos other) {
		Objects.requireNonNull(other, "other");
		BigInteger dx = x.subtract(other.x).abs();
		BigInteger dy = y.subtract(other.y).abs();
		BigInteger dz = z.subtract(other.z).abs();
		return dx.max(dy).max(dz);
	}

	public BigInteger distanceSquared(BigBlockPos other) {
		Objects.requireNonNull(other, "other");
		BigInteger dx = x.subtract(other.x);
		BigInteger dy = y.subtract(other.y);
		BigInteger dz = z.subtract(other.z);
		return dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
	}

	public BigVec3 toMinCornerVec() {
		return BigVec3.atLowerCornerOf(this);
	}

	public BigVec3 toCenterVec() {
		return BigVec3.atCenterOf(this);
	}

	public BigVec3 toBottomCenterVec() {
		return BigVec3.atBottomCenterOf(this);
	}

	/**
	 * Converts to a vanilla BlockPos, throwing ArithmeticException if any axis overflows int.
	 */
	public BlockPos toVanillaExact() {
		return new BlockPos(x.intValueExact(), y.intValueExact(), z.intValueExact());
	}

	/**
	 * Returns this position relative to origin as a vanilla BlockPos, throwing ArithmeticException on int overflow.
	 */
	public BlockPos toRelativeVanilla(BigBlockPos origin) {
		Objects.requireNonNull(origin, "origin");
		return new BlockPos(
			x.subtract(origin.x).intValueExact(),
			y.subtract(origin.y).intValueExact(),
			z.subtract(origin.z).intValueExact()
		);
	}

	@Override
	public int compareTo(BigBlockPos other) {
		int cmp = x.compareTo(other.x);
		if (cmp != 0) {
			return cmp;
		}
		cmp = y.compareTo(other.y);
		if (cmp != 0) {
			return cmp;
		}
		return z.compareTo(other.z);
	}

	@Override
	public int hashCode() {
		return BigMath.mixHash3D(x, y, z);
	}

	@Override
	public String toString() {
		return "BigBlockPos[" + x + ", " + y + ", " + z + "]";
	}
}
