package org.cloudandx.cubic_bigint.coord;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;

/**
 * BigInteger 3D coordinate of a 16x16x16 cube.
 */
public record CubePos(BigInteger x, BigInteger y, BigInteger z) implements Comparable<CubePos> {
	public static final CubePos ZERO = new CubePos(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);

	public CubePos {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
	}

	public static CubePos of(long x, long y, long z) {
		return new CubePos(BigInteger.valueOf(x), BigInteger.valueOf(y), BigInteger.valueOf(z));
	}

	public static CubePos of(BigInteger x, BigInteger y, BigInteger z) {
		return new CubePos(x, y, z);
	}

	public static CubePos fromBlock(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return fromBlock(pos.x(), pos.y(), pos.z());
	}

	public static CubePos fromBlock(BigInteger blockX, BigInteger blockY, BigInteger blockZ) {
		return new CubePos(
			BigMath.floorDiv16(blockX),
			BigMath.floorDiv16(blockY),
			BigMath.floorDiv16(blockZ)
		);
	}

	public static CubePos fromBlock(BlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return of(pos.getX() >> BigMath.CUBE_BITS, pos.getY() >> BigMath.CUBE_BITS, pos.getZ() >> BigMath.CUBE_BITS);
	}

	public static CubePos fromVanilla(SectionPos sectionPos) {
		Objects.requireNonNull(sectionPos, "sectionPos");
		return of(sectionPos.getX(), sectionPos.getY(), sectionPos.getZ());
	}

	public BigInteger minBlockX() {
		return BigMath.cubeToMinBlock(x);
	}

	public BigInteger minBlockY() {
		return BigMath.cubeToMinBlock(y);
	}

	public BigInteger minBlockZ() {
		return BigMath.cubeToMinBlock(z);
	}

	public BigInteger maxBlockX() {
		return BigMath.cubeToMaxBlock(x);
	}

	public BigInteger maxBlockY() {
		return BigMath.cubeToMaxBlock(y);
	}

	public BigInteger maxBlockZ() {
		return BigMath.cubeToMaxBlock(z);
	}

	public BigBlockPos minBlockPos() {
		return new BigBlockPos(minBlockX(), minBlockY(), minBlockZ());
	}

	public BigBlockPos maxBlockPos() {
		return new BigBlockPos(maxBlockX(), maxBlockY(), maxBlockZ());
	}

	/**
	 * Resolves a cube-local offset in [0, 15] to its world BigBlockPos.
	 */
	public BigBlockPos blockAt(int localX, int localY, int localZ) {
		BigMath.localIndex(localX, localY, localZ);
		return new BigBlockPos(
			minBlockX().add(BigInteger.valueOf(localX)),
			minBlockY().add(BigInteger.valueOf(localY)),
			minBlockZ().add(BigInteger.valueOf(localZ))
		);
	}

	public CubePos offset(int dx, int dy, int dz) {
		if (dx == 0 && dy == 0 && dz == 0) {
			return this;
		}
		return offset(BigInteger.valueOf(dx), BigInteger.valueOf(dy), BigInteger.valueOf(dz));
	}

	public CubePos offset(long dx, long dy, long dz) {
		if (dx == 0L && dy == 0L && dz == 0L) {
			return this;
		}
		return offset(BigInteger.valueOf(dx), BigInteger.valueOf(dy), BigInteger.valueOf(dz));
	}

	public CubePos offset(BigInteger dx, BigInteger dy, BigInteger dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		if (dx.signum() == 0 && dy.signum() == 0 && dz.signum() == 0) {
			return this;
		}
		return new CubePos(x.add(dx), y.add(dy), z.add(dz));
	}

	public CubePos relative(Direction direction) {
		Objects.requireNonNull(direction, "direction");
		return offset(direction.getStepX(), direction.getStepY(), direction.getStepZ());
	}

	public CubePos relative(Direction direction, int distance) {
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

	public BigInteger chebyshevDistance(CubePos other) {
		Objects.requireNonNull(other, "other");
		BigInteger dx = x.subtract(other.x).abs();
		BigInteger dy = y.subtract(other.y).abs();
		BigInteger dz = z.subtract(other.z).abs();
		return dx.max(dy).max(dz);
	}

	public BigInteger manhattanDistance(CubePos other) {
		Objects.requireNonNull(other, "other");
		return x.subtract(other.x).abs()
			.add(y.subtract(other.y).abs())
			.add(z.subtract(other.z).abs());
	}

	public BigInteger distanceSquared(CubePos other) {
		Objects.requireNonNull(other, "other");
		BigInteger dx = x.subtract(other.x);
		BigInteger dy = y.subtract(other.y);
		BigInteger dz = z.subtract(other.z);
		return dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
	}

	@Override
	public int compareTo(CubePos other) {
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
		return "CubePos[" + x + ", " + y + ", " + z + "]";
	}
}
