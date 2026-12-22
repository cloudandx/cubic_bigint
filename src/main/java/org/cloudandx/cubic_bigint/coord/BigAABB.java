package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.NonNull;

/**
 * Axis-aligned bounding box with BigDecimal bounds ordered so min <= max on each axis.
 */
public record BigAABB(
	BigDecimal minX,
	BigDecimal minY,
	BigDecimal minZ,
	BigDecimal maxX,
	BigDecimal maxY,
	BigDecimal maxZ
) {
	public BigAABB {
		BigDecimal cx0 = BigMath.canonicalize(minX);
		BigDecimal cy0 = BigMath.canonicalize(minY);
		BigDecimal cz0 = BigMath.canonicalize(minZ);
		BigDecimal cx1 = BigMath.canonicalize(maxX);
		BigDecimal cy1 = BigMath.canonicalize(maxY);
		BigDecimal cz1 = BigMath.canonicalize(maxZ);

		if (cx0.compareTo(cx1) <= 0) {
			minX = cx0;
			maxX = cx1;
		} else {
			minX = cx1;
			maxX = cx0;
		}
		if (cy0.compareTo(cy1) <= 0) {
			minY = cy0;
			maxY = cy1;
		} else {
			minY = cy1;
			maxY = cy0;
		}
		if (cz0.compareTo(cz1) <= 0) {
			minZ = cz0;
			maxZ = cz1;
		} else {
			minZ = cz1;
			maxZ = cz0;
		}
	}

	public static BigAABB unitCube(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		BigDecimal x0 = new BigDecimal(pos.x());
		BigDecimal y0 = new BigDecimal(pos.y());
		BigDecimal z0 = new BigDecimal(pos.z());
		return new BigAABB(x0, y0, z0, x0.add(BigDecimal.ONE), y0.add(BigDecimal.ONE), z0.add(BigDecimal.ONE));
	}

	public static BigAABB fromCorners(BigVec3 a, BigVec3 b) {
		Objects.requireNonNull(a, "a");
		Objects.requireNonNull(b, "b");
		return new BigAABB(a.x(), a.y(), a.z(), b.x(), b.y(), b.z());
	}

	public static BigAABB ofSize(BigVec3 center, BigDecimal sizeX, BigDecimal sizeY, BigDecimal sizeZ) {
		Objects.requireNonNull(center, "center");
		BigDecimal hx = BigMath.canonicalize(sizeX).multiply(BigMath.HALF);
		BigDecimal hy = BigMath.canonicalize(sizeY).multiply(BigMath.HALF);
		BigDecimal hz = BigMath.canonicalize(sizeZ).multiply(BigMath.HALF);
		return new BigAABB(
			center.x().subtract(hx),
			center.y().subtract(hy),
			center.z().subtract(hz),
			center.x().add(hx),
			center.y().add(hy),
			center.z().add(hz)
		);
	}

	public static BigAABB fromVanilla(AABB box) {
		Objects.requireNonNull(box, "box");
		return new BigAABB(
			BigMath.finiteDecimal(box.minX),
			BigMath.finiteDecimal(box.minY),
			BigMath.finiteDecimal(box.minZ),
			BigMath.finiteDecimal(box.maxX),
			BigMath.finiteDecimal(box.maxY),
			BigMath.finiteDecimal(box.maxZ)
		);
	}

	/**
	 * Converts a local vanilla AABB shifted by origin into world space.
	 */
	public static BigAABB fromVanillaAtOrigin(AABB localBox, BigVec3 origin) {
		Objects.requireNonNull(origin, "origin");
		return fromVanilla(localBox).move(origin);
	}

	public BigAABB move(BigVec3 offset) {
		Objects.requireNonNull(offset, "offset");
		return move(offset.x(), offset.y(), offset.z());
	}

	public BigAABB move(BigBlockPos offset) {
		Objects.requireNonNull(offset, "offset");
		return move(new BigDecimal(offset.x()), new BigDecimal(offset.y()), new BigDecimal(offset.z()));
	}

	public BigAABB move(BigDecimal dx, BigDecimal dy, BigDecimal dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		return new BigAABB(
			minX.add(dx), minY.add(dy), minZ.add(dz),
			maxX.add(dx), maxY.add(dy), maxZ.add(dz)
		);
	}

	public BigAABB inflate(BigDecimal amount) {
		return inflate(amount, amount, amount);
	}

	public BigAABB inflate(BigDecimal dx, BigDecimal dy, BigDecimal dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		return new BigAABB(
			minX.subtract(dx), minY.subtract(dy), minZ.subtract(dz),
			maxX.add(dx), maxY.add(dy), maxZ.add(dz)
		);
	}

	public BigAABB deflate(BigDecimal amount) {
		return inflate(amount.negate());
	}

	public BigAABB deflate(BigDecimal dx, BigDecimal dy, BigDecimal dz) {
		return inflate(dx.negate(), dy.negate(), dz.negate());
	}

	/**
	 * Extends the box in the direction of delta, matching vanilla swept-collision expansion.
	 */
	public BigAABB expandTowards(BigVec3 delta) {
		Objects.requireNonNull(delta, "delta");
		BigDecimal x0 = delta.x().signum() < 0 ? minX.add(delta.x()) : minX;
		BigDecimal x1 = delta.x().signum() > 0 ? maxX.add(delta.x()) : maxX;
		BigDecimal y0 = delta.y().signum() < 0 ? minY.add(delta.y()) : minY;
		BigDecimal y1 = delta.y().signum() > 0 ? maxY.add(delta.y()) : maxY;
		BigDecimal z0 = delta.z().signum() < 0 ? minZ.add(delta.z()) : minZ;
		BigDecimal z1 = delta.z().signum() > 0 ? maxZ.add(delta.z()) : maxZ;
		return new BigAABB(x0, y0, z0, x1, y1, z1);
	}

	/**
	 * Returns the smallest box enclosing both boxes.
	 */
	public BigAABB minmax(BigAABB other) {
		Objects.requireNonNull(other, "other");
		return new BigAABB(
			minX.min(other.minX), minY.min(other.minY), minZ.min(other.minZ),
			maxX.max(other.maxX), maxY.max(other.maxY), maxZ.max(other.maxZ)
		);
	}

	/**
	 * Returns the overlapping region, or empty if the boxes do not overlap.
	 */
	public Optional<BigAABB> intersect(BigAABB other) {
		Objects.requireNonNull(other, "other");
		if (!intersects(other)) {
			return Optional.empty();
		}
		return Optional.of(new BigAABB(
			minX.max(other.minX), minY.max(other.minY), minZ.max(other.minZ),
			maxX.min(other.maxX), maxY.min(other.maxY), maxZ.min(other.maxZ)
		));
	}

	/**
	 * Open-interval intersection test on all three axes, matching vanilla AABB.intersects.
	 */
	public boolean intersects(BigAABB other) {
		Objects.requireNonNull(other, "other");
		return minX.compareTo(other.maxX) < 0 && maxX.compareTo(other.minX) > 0
			&& minY.compareTo(other.maxY) < 0 && maxY.compareTo(other.minY) > 0
			&& minZ.compareTo(other.maxZ) < 0 && maxZ.compareTo(other.minZ) > 0;
	}

	public boolean intersects(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		BigDecimal bx0 = new BigDecimal(pos.x());
		BigDecimal by0 = new BigDecimal(pos.y());
		BigDecimal bz0 = new BigDecimal(pos.z());
		return minX.compareTo(bx0.add(BigDecimal.ONE)) < 0 && maxX.compareTo(bx0) > 0
			&& minY.compareTo(by0.add(BigDecimal.ONE)) < 0 && maxY.compareTo(by0) > 0
			&& minZ.compareTo(bz0.add(BigDecimal.ONE)) < 0 && maxZ.compareTo(bz0) > 0;
	}

	/**
	 * Returns true if point lies in [min, max) on all three axes.
	 */
	public boolean contains(BigVec3 point) {
		Objects.requireNonNull(point, "point");
		return contains(point.x(), point.y(), point.z());
	}

	public boolean contains(BigDecimal x, BigDecimal y, BigDecimal z) {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
		return x.compareTo(minX) >= 0 && x.compareTo(maxX) < 0
			&& y.compareTo(minY) >= 0 && y.compareTo(maxY) < 0
			&& z.compareTo(minZ) >= 0 && z.compareTo(maxZ) < 0;
	}

	public BigDecimal getXSize() {
		return BigMath.canonicalize(maxX.subtract(minX));
	}

	public BigDecimal getYSize() {
		return BigMath.canonicalize(maxY.subtract(minY));
	}

	public BigDecimal getZSize() {
		return BigMath.canonicalize(maxZ.subtract(minZ));
	}

	public BigVec3 getMinPosition() {
		return new BigVec3(minX, minY, minZ);
	}

	public BigVec3 getMaxPosition() {
		return new BigVec3(maxX, maxY, maxZ);
	}

	public BigVec3 getCenter() {
		return new BigVec3(
			minX.add(maxX).multiply(BigMath.HALF),
			minY.add(maxY).multiply(BigMath.HALF),
			minZ.add(maxZ).multiply(BigMath.HALF)
		);
	}

	public BigVec3 getBottomCenter() {
		return new BigVec3(
			minX.add(maxX).multiply(BigMath.HALF),
			minY,
			minZ.add(maxZ).multiply(BigMath.HALF)
		);
	}

	public BigBlockPos minBlockPos() {
		return BigBlockPos.containing(minX, minY, minZ);
	}

	/**
	 * Returns the max overlapped block under [min, max) semantics, or floor(min) when min == max.
	 */
	public BigBlockPos maxCoveredBlockPos() {
		return new BigBlockPos(
			maxCoveredBlockAxis(minX, maxX),
			maxCoveredBlockAxis(minY, maxY),
			maxCoveredBlockAxis(minZ, maxZ)
		);
	}

	private static BigInteger maxCoveredBlockAxis(BigDecimal min, BigDecimal max) {
		if (min.compareTo(max) == 0) {
			return BigMath.floorToBigInt(min);
		}
		return BigMath.ceilToBigInt(max).subtract(BigInteger.ONE);
	}

	/**
	 * Converts this box to a vanilla AABB relative to origin.
	 */
	public AABB toRelativeVanilla(BigVec3 origin) {
		Objects.requireNonNull(origin, "origin");
		return new AABB(
			minX.subtract(origin.x()).doubleValue(),
			minY.subtract(origin.y()).doubleValue(),
			minZ.subtract(origin.z()).doubleValue(),
			maxX.subtract(origin.x()).doubleValue(),
			maxY.subtract(origin.y()).doubleValue(),
			maxZ.subtract(origin.z()).doubleValue()
		);
	}

	@Override
	public @NonNull String toString() {
		return "BigAABB[" + minX.toPlainString() + ", " + minY.toPlainString() + ", " + minZ.toPlainString()
			+ " -> " + maxX.toPlainString() + ", " + maxY.toPlainString() + ", " + maxZ.toPlainString() + "]";
	}
}
