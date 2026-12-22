package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.NonNull;

/**
 * Inclusive integer bounding box with BigInteger bounds normalized so min <= max.
 */
public record BigBoundingBox(
	BigInteger minX,
	BigInteger minY,
	BigInteger minZ,
	BigInteger maxX,
	BigInteger maxY,
	BigInteger maxZ
) {
	private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

	public BigBoundingBox {
		Objects.requireNonNull(minX, "minX");
		Objects.requireNonNull(minY, "minY");
		Objects.requireNonNull(minZ, "minZ");
		Objects.requireNonNull(maxX, "maxX");
		Objects.requireNonNull(maxY, "maxY");
		Objects.requireNonNull(maxZ, "maxZ");

		if (minX.compareTo(maxX) > 0) {
			BigInteger tmp = minX;
			minX = maxX;
			maxX = tmp;
		}
		if (minY.compareTo(maxY) > 0) {
			BigInteger tmp = minY;
			minY = maxY;
			maxY = tmp;
		}
		if (minZ.compareTo(maxZ) > 0) {
			BigInteger tmp = minZ;
			minZ = maxZ;
			maxZ = tmp;
		}
	}

	public static BigBoundingBox of(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return new BigBoundingBox(pos.x(), pos.y(), pos.z(), pos.x(), pos.y(), pos.z());
	}

	public static BigBoundingBox fromVanilla(BoundingBox box) {
		Objects.requireNonNull(box, "box");
		return new BigBoundingBox(
			BigInteger.valueOf(box.minX()),
			BigInteger.valueOf(box.minY()),
			BigInteger.valueOf(box.minZ()),
			BigInteger.valueOf(box.maxX()),
			BigInteger.valueOf(box.maxY()),
			BigInteger.valueOf(box.maxZ())
		);
	}

	public static BigBoundingBox fromCorners(BigBlockPos a, BigBlockPos b) {
		Objects.requireNonNull(a, "a");
		Objects.requireNonNull(b, "b");
		return new BigBoundingBox(a.x(), a.y(), a.z(), b.x(), b.y(), b.z());
	}

	/**
	 * BigInteger equivalent of BoundingBox.orientBox.
	 */
	public static BigBoundingBox orientBox(
		BigInteger footX,
		BigInteger footY,
		BigInteger footZ,
		int offX,
		int offY,
		int offZ,
		int width,
		int height,
		int depth,
		Direction direction
	) {
		BigInteger ox = BigInteger.valueOf(offX);
		BigInteger oy = BigInteger.valueOf(offY);
		BigInteger oz = BigInteger.valueOf(offZ);
		BigInteger w = BigInteger.valueOf(width);
		BigInteger h = BigInteger.valueOf(height);
		BigInteger d = BigInteger.valueOf(depth);
		BigInteger minY = footY.add(oy);
		BigInteger maxY = footY.add(h).subtract(BigInteger.ONE).add(oy);

		return switch (direction) {
			case NORTH -> new BigBoundingBox(
				footX.add(ox),
				minY,
				footZ.subtract(d).add(BigInteger.ONE).add(oz),
				footX.add(w).subtract(BigInteger.ONE).add(ox),
				maxY,
				footZ.add(oz)
			);
			case WEST -> new BigBoundingBox(
				footX.subtract(d).add(BigInteger.ONE).add(oz),
				minY,
				footZ.add(ox),
				footX.add(oz),
				maxY,
				footZ.add(w).subtract(BigInteger.ONE).add(ox)
			);
			case EAST -> new BigBoundingBox(
				footX.add(oz),
				minY,
				footZ.add(ox),
				footX.add(d).subtract(BigInteger.ONE).add(oz),
				maxY,
				footZ.add(w).subtract(BigInteger.ONE).add(ox)
			);
			default -> new BigBoundingBox(
				footX.add(ox),
				minY,
				footZ.add(oz),
				footX.add(w).subtract(BigInteger.ONE).add(ox),
				maxY,
				footZ.add(d).subtract(BigInteger.ONE).add(oz)
			);
		};
	}

	/**
	 * Returns (a + b) / 2 truncated toward zero without 32-bit overflow.
	 */
	public static BigInteger midpointTowardZero(BigInteger a, BigInteger b) {
		return a.add(b).divide(BigInteger.TWO);
	}

	public boolean fitsInIntRange() {
		return BigMath.isWithinIntRange(minX)
			&& BigMath.isWithinIntRange(minY)
			&& BigMath.isWithinIntRange(minZ)
			&& BigMath.isWithinIntRange(maxX)
			&& BigMath.isWithinIntRange(maxY)
			&& BigMath.isWithinIntRange(maxZ);
	}

	public boolean intersects(BigBoundingBox other) {
		return maxX.compareTo(other.minX) >= 0 && minX.compareTo(other.maxX) <= 0
			&& maxZ.compareTo(other.minZ) >= 0 && minZ.compareTo(other.maxZ) <= 0
			&& maxY.compareTo(other.minY) >= 0 && minY.compareTo(other.maxY) <= 0;
	}

	public boolean intersectsXZ(BigInteger minX, BigInteger minZ, BigInteger maxX, BigInteger maxZ) {
		return this.maxX.compareTo(minX) >= 0 && this.minX.compareTo(maxX) <= 0
			&& this.maxZ.compareTo(minZ) >= 0 && this.minZ.compareTo(maxZ) <= 0;
	}

	public boolean isInside(BigInteger x, BigInteger y, BigInteger z) {
		return x.compareTo(minX) >= 0 && x.compareTo(maxX) <= 0
			&& y.compareTo(minY) >= 0 && y.compareTo(maxY) <= 0
			&& z.compareTo(minZ) >= 0 && z.compareTo(maxZ) <= 0;
	}

	public boolean isInside(BigBlockPos pos) {
		return isInside(pos.x(), pos.y(), pos.z());
	}

	public BigBoundingBox encapsulate(BigBoundingBox other) {
		return new BigBoundingBox(
			minX.min(other.minX), minY.min(other.minY), minZ.min(other.minZ),
			maxX.max(other.maxX), maxY.max(other.maxY), maxZ.max(other.maxZ)
		);
	}

	public BigBoundingBox encapsulate(BigInteger x, BigInteger y, BigInteger z) {
		return new BigBoundingBox(
			minX.min(x), minY.min(y), minZ.min(z),
			maxX.max(x), maxY.max(y), maxZ.max(z)
		);
	}

	public BigBoundingBox moved(BigInteger dx, BigInteger dy, BigInteger dz) {
		return new BigBoundingBox(
			minX.add(dx), minY.add(dy), minZ.add(dz),
			maxX.add(dx), maxY.add(dy), maxZ.add(dz)
		);
	}

	public BigBoundingBox inflatedBy(BigInteger dx, BigInteger dy, BigInteger dz) {
		return new BigBoundingBox(
			minX.subtract(dx), minY.subtract(dy), minZ.subtract(dz),
			maxX.add(dx), maxY.add(dy), maxZ.add(dz)
		);
	}

	/**
	 * Intersects this box inflated by 1 block on each side with chunkBox.
	 */
	public Optional<BigBoundingBox> intersectExpandedOneWith(BigBoundingBox chunkBox) {
		BigInteger x0 = minX.subtract(BigInteger.ONE).max(chunkBox.minX);
		BigInteger y0 = minY.subtract(BigInteger.ONE).max(chunkBox.minY);
		BigInteger z0 = minZ.subtract(BigInteger.ONE).max(chunkBox.minZ);
		BigInteger x1 = maxX.add(BigInteger.ONE).min(chunkBox.maxX);
		BigInteger y1 = maxY.add(BigInteger.ONE).min(chunkBox.maxY);
		BigInteger z1 = maxZ.add(BigInteger.ONE).min(chunkBox.maxZ);
		if (x0.compareTo(x1) > 0 || y0.compareTo(y1) > 0 || z0.compareTo(z1) > 0) {
			return Optional.empty();
		}
		return Optional.of(new BigBoundingBox(x0, y0, z0, x1, y1, z1));
	}

	public BigInteger xSpan() {
		return maxX.subtract(minX).add(BigInteger.ONE);
	}

	public BigInteger ySpan() {
		return maxY.subtract(minY).add(BigInteger.ONE);
	}

	public BigInteger zSpan() {
		return maxZ.subtract(minZ).add(BigInteger.ONE);
	}

	public int clampedXSpan() {
		return clampPositiveToInt(xSpan());
	}

	public int clampedYSpan() {
		return clampPositiveToInt(ySpan());
	}

	public int clampedZSpan() {
		return clampPositiveToInt(zSpan());
	}

	public BigBlockPos getCenter() {
		BigInteger cx = minX.add(xSpan().divide(BigInteger.TWO));
		BigInteger cy = minY.add(ySpan().divide(BigInteger.TWO));
		BigInteger cz = minZ.add(zSpan().divide(BigInteger.TWO));
		return new BigBlockPos(cx, cy, cz);
	}

	public BigBlockPos midpoint() {
		return new BigBlockPos(
			midpointTowardZero(minX, maxX),
			midpointTowardZero(minY, maxY),
			midpointTowardZero(minZ, maxZ)
		);
	}

	/**
	 * Converts this inclusive block box into a half-open BigAABB over [min, max + 1].
	 */
	public BigAABB toBigAABB() {
		return new BigAABB(
			new BigDecimal(minX),
			new BigDecimal(minY),
			new BigDecimal(minZ),
			new BigDecimal(maxX.add(BigInteger.ONE)),
			new BigDecimal(maxY.add(BigInteger.ONE)),
			new BigDecimal(maxZ.add(BigInteger.ONE))
		);
	}

	private static int clampPositiveToInt(BigInteger span) {
		if (span.compareTo(INT_MAX) >= 0) {
			return Integer.MAX_VALUE;
		}
		return span.intValue();
	}

	@Override
	public @NonNull String toString() {
		return "BigBoundingBox[" + minX + ", " + minY + ", " + minZ + " -> " + maxX + ", " + maxY + ", " + maxZ + "]";
	}
}
