package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * 3D vector with normalized BigDecimal components so numerically equal vectors compare equal.
 */
public record BigVec3(BigDecimal x, BigDecimal y, BigDecimal z) {
	public static final BigVec3 ZERO = new BigVec3(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

	public BigVec3 {
		x = BigMath.canonicalize(x);
		y = BigMath.canonicalize(y);
		z = BigMath.canonicalize(z);
	}

	public static BigVec3 of(BigDecimal x, BigDecimal y, BigDecimal z) {
		return new BigVec3(x, y, z);
	}

	public static BigVec3 of(double x, double y, double z) {
		return new BigVec3(
			BigMath.finiteDecimal(x),
			BigMath.finiteDecimal(y),
			BigMath.finiteDecimal(z)
		);
	}

	public static BigVec3 of(BigInteger x, BigInteger y, BigInteger z) {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
		return new BigVec3(new BigDecimal(x), new BigDecimal(y), new BigDecimal(z));
	}

	public static BigVec3 fromVanilla(Vec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return of(vec.x, vec.y, vec.z);
	}

	public static BigVec3 atLowerCornerOf(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return of(pos.x(), pos.y(), pos.z());
	}

	public static BigVec3 atCenterOf(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return new BigVec3(
			new BigDecimal(pos.x()).add(BigMath.HALF),
			new BigDecimal(pos.y()).add(BigMath.HALF),
			new BigDecimal(pos.z()).add(BigMath.HALF)
		);
	}

	public static BigVec3 atBottomCenterOf(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		return new BigVec3(
			new BigDecimal(pos.x()).add(BigMath.HALF),
			new BigDecimal(pos.y()),
			new BigDecimal(pos.z()).add(BigMath.HALF)
		);
	}

	public BigVec3 add(BigVec3 other) {
		Objects.requireNonNull(other, "other");
		return new BigVec3(x.add(other.x), y.add(other.y), z.add(other.z));
	}

	public BigVec3 add(BigDecimal dx, BigDecimal dy, BigDecimal dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		return new BigVec3(x.add(dx), y.add(dy), z.add(dz));
	}

	public BigVec3 add(double dx, double dy, double dz) {
		return add(BigMath.finiteDecimal(dx), BigMath.finiteDecimal(dy), BigMath.finiteDecimal(dz));
	}

	public BigVec3 subtract(BigVec3 other) {
		Objects.requireNonNull(other, "other");
		return new BigVec3(x.subtract(other.x), y.subtract(other.y), z.subtract(other.z));
	}

	public BigVec3 subtract(BigDecimal dx, BigDecimal dy, BigDecimal dz) {
		Objects.requireNonNull(dx, "dx");
		Objects.requireNonNull(dy, "dy");
		Objects.requireNonNull(dz, "dz");
		return new BigVec3(x.subtract(dx), y.subtract(dy), z.subtract(dz));
	}

	public BigVec3 scale(BigDecimal factor) {
		Objects.requireNonNull(factor, "factor");
		return new BigVec3(x.multiply(factor), y.multiply(factor), z.multiply(factor));
	}

	public BigVec3 scale(double factor) {
		return scale(BigMath.finiteDecimal(factor));
	}

	public BigVec3 divide(BigDecimal divisor) {
		return divide(divisor, BigMath.DEFAULT_FRACTION_SCALE);
	}

	public BigVec3 divide(BigDecimal divisor, int fractionalScale) {
		return new BigVec3(
			BigMath.divide(x, divisor, fractionalScale),
			BigMath.divide(y, divisor, fractionalScale),
			BigMath.divide(z, divisor, fractionalScale)
		);
	}

	public BigVec3 negate() {
		return new BigVec3(x.negate(), y.negate(), z.negate());
	}

	/**
	 * Caps fractional scale while keeping the integer part exact.
	 */
	public BigVec3 roundFractional(int maxFractionalScale) {
		return new BigVec3(
			BigMath.roundFractional(x, maxFractionalScale),
			BigMath.roundFractional(y, maxFractionalScale),
			BigMath.roundFractional(z, maxFractionalScale)
		);
	}

	public BigVec3 roundDefault() {
		return roundFractional(BigMath.DEFAULT_FRACTION_SCALE);
	}

	public BigVec3 lerp(BigVec3 target, BigDecimal t) {
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(t, "t");
		return new BigVec3(
			x.add(target.x.subtract(x).multiply(t)),
			y.add(target.y.subtract(y).multiply(t)),
			z.add(target.z.subtract(z).multiply(t))
		);
	}

	public BigDecimal dot(BigVec3 other) {
		Objects.requireNonNull(other, "other");
		return BigMath.canonicalize(
			x.multiply(other.x).add(y.multiply(other.y)).add(z.multiply(other.z))
		);
	}

	public BigVec3 cross(BigVec3 other) {
		Objects.requireNonNull(other, "other");
		return new BigVec3(
			y.multiply(other.z).subtract(z.multiply(other.y)),
			z.multiply(other.x).subtract(x.multiply(other.z)),
			x.multiply(other.y).subtract(y.multiply(other.x))
		);
	}

	public BigDecimal lengthSquared() {
		return BigMath.canonicalize(x.multiply(x).add(y.multiply(y)).add(z.multiply(z)));
	}

	public BigDecimal length() {
		return length(BigMath.DEFAULT_FRACTION_SCALE);
	}

	public BigDecimal length(int fractionalScale) {
		return BigMath.sqrt(lengthSquared(), fractionalScale);
	}

	public BigDecimal distanceToSquared(BigVec3 other) {
		Objects.requireNonNull(other, "other");
		BigDecimal dx = x.subtract(other.x);
		BigDecimal dy = y.subtract(other.y);
		BigDecimal dz = z.subtract(other.z);
		return BigMath.canonicalize(dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz)));
	}

	public BigDecimal distanceTo(BigVec3 other) {
		return distanceTo(other, BigMath.DEFAULT_FRACTION_SCALE);
	}

	public BigDecimal distanceTo(BigVec3 other, int fractionalScale) {
		return BigMath.sqrt(distanceToSquared(other), fractionalScale);
	}

	/**
	 * Returns a unit vector in the same direction, or ZERO if length is zero.
	 */
	public BigVec3 normalize() {
		return normalize(BigMath.DEFAULT_FRACTION_SCALE);
	}

	public BigVec3 normalize(int fractionalScale) {
		BigDecimal len = length(fractionalScale + 2);
		if (len.signum() == 0) {
			return ZERO;
		}
		return divide(len, fractionalScale);
	}

	public BigBlockPos toBlockPos() {
		return BigBlockPos.containing(this);
	}

	public CubePos toCubePos() {
		return toBlockPos().toCubePos();
	}

	public BigDecimal get(Direction.Axis axis) {
		Objects.requireNonNull(axis, "axis");
		return switch (axis) {
			case X -> x;
			case Y -> y;
			case Z -> z;
		};
	}

	public BigVec3 with(Direction.Axis axis, BigDecimal value) {
		Objects.requireNonNull(axis, "axis");
		return switch (axis) {
			case X -> new BigVec3(value, y, z);
			case Y -> new BigVec3(x, value, z);
			case Z -> new BigVec3(x, y, value);
		};
	}

	public BigVec3 relativeTo(BigVec3 origin) {
		return subtract(origin);
	}

	/**
	 * Computes this - origin in BigDecimal before narrowing to a vanilla Vec3.
	 */
	public Vec3 relativeToDouble(BigVec3 origin) {
		BigVec3 delta = subtract(origin);
		return new Vec3(delta.x.doubleValue(), delta.y.doubleValue(), delta.z.doubleValue());
	}

	/**
	 * Computes this - origin in BigDecimal before narrowing to a Vector3f.
	 */
	public Vector3f relativeToFloat(BigVec3 origin) {
		BigVec3 delta = subtract(origin);
		return new Vector3f(delta.x.floatValue(), delta.y.floatValue(), delta.z.floatValue());
	}

	@Override
	public String toString() {
		return "BigVec3[" + x.toPlainString() + ", " + y.toPlainString() + ", " + z.toPlainString() + "]";
	}
}
