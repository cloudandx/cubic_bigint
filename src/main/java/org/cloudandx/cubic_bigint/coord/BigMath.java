package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Cube geometry constants and BigInteger/BigDecimal math helpers.
 */
public final class BigMath {
	public static final int CUBE_BITS = 4;
	public static final int CUBE_SIZE = 1 << CUBE_BITS;
	public static final int CUBE_MASK = CUBE_SIZE - 1;
	public static final int CUBE_VOLUME = CUBE_SIZE * CUBE_SIZE * CUBE_SIZE;

	public static final BigInteger BIG_CUBE_SIZE = BigInteger.valueOf(CUBE_SIZE);
	public static final BigInteger BIG_CUBE_MASK = BigInteger.valueOf(CUBE_MASK);
	public static final BigDecimal HALF = new BigDecimal("0.5");

	/**
	 * Default fractional digit cap for rounded decimal operations; integer magnitude stays unbounded.
	 */
	public static final int DEFAULT_FRACTION_SCALE = 12;
	public static final RoundingMode DEFAULT_ROUNDING = RoundingMode.HALF_EVEN;

	private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);
	private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

	private BigMath() {
	}

	public static BigInteger floorDiv16(BigInteger blockCoord) {
		Objects.requireNonNull(blockCoord, "blockCoord");
		return blockCoord.shiftRight(CUBE_BITS);
	}

	public static int floorMod16(BigInteger blockCoord) {
		Objects.requireNonNull(blockCoord, "blockCoord");
		return blockCoord.intValue() & CUBE_MASK;
	}

	public static BigInteger cubeToMinBlock(BigInteger cubeCoord) {
		Objects.requireNonNull(cubeCoord, "cubeCoord");
		return cubeCoord.shiftLeft(CUBE_BITS);
	}

	public static BigInteger cubeToMaxBlock(BigInteger cubeCoord) {
		Objects.requireNonNull(cubeCoord, "cubeCoord");
		return cubeCoord.shiftLeft(CUBE_BITS).add(BIG_CUBE_MASK);
	}

	/**
	 * Packs local [0, 15] coordinates into a YZX index in [0, 4095].
	 */
	public static int localIndex(int localX, int localY, int localZ) {
		if (((localX | localY | localZ) & ~CUBE_MASK) != 0) {
			throw new IllegalArgumentException(
				"Local cube coordinates out of range [0, 15]: (" + localX + ", " + localY + ", " + localZ + ")"
			);
		}
		return (localY << 8) | (localZ << 4) | localX;
	}

	public static int localX(int index) {
		validateLocalIndex(index);
		return index & CUBE_MASK;
	}

	public static int localY(int index) {
		validateLocalIndex(index);
		return (index >>> 8) & CUBE_MASK;
	}

	public static int localZ(int index) {
		validateLocalIndex(index);
		return (index >>> 4) & CUBE_MASK;
	}

	private static void validateLocalIndex(int index) {
		if ((index & ~(CUBE_VOLUME - 1)) != 0) {
			throw new IllegalArgumentException("Local cube index out of range [0, 4095]: " + index);
		}
	}

	public static BigInteger floorToBigInt(BigDecimal value) {
		Objects.requireNonNull(value, "value");
		return value.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
	}

	public static BigInteger ceilToBigInt(BigDecimal value) {
		Objects.requireNonNull(value, "value");
		return value.setScale(0, RoundingMode.CEILING).toBigIntegerExact();
	}

	/**
	 * Normalizes a BigDecimal so equal values share scale and hashCode, keeping integers at scale 0.
	 */
	public static BigDecimal canonicalize(BigDecimal value) {
		Objects.requireNonNull(value, "value");
		if (value.signum() == 0) {
			return BigDecimal.ZERO;
		}
		BigDecimal stripped = value.stripTrailingZeros();
		if (stripped.scale() < 0 && stripped.scale() >= -100_000) {
			return stripped.setScale(0, RoundingMode.UNNECESSARY);
		}
		return stripped;
	}

	/**
	 * Caps fractional scale without truncating the integer part.
	 */
	public static BigDecimal roundFractional(BigDecimal value, int maxFractionalScale) {
		Objects.requireNonNull(value, "value");
		if (maxFractionalScale < 0) {
			throw new IllegalArgumentException("maxFractionalScale must be >= 0: " + maxFractionalScale);
		}
		if (value.signum() == 0) {
			return BigDecimal.ZERO;
		}
		BigDecimal rounded = value.scale() > maxFractionalScale
			? value.setScale(maxFractionalScale, DEFAULT_ROUNDING)
			: value;
		return canonicalize(rounded);
	}

	public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
		return divide(dividend, divisor, DEFAULT_FRACTION_SCALE);
	}

	/**
	 * Divides two decimals, rounding to fractionalScale while preserving full integer precision.
	 */
	public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor, int fractionalScale) {
		Objects.requireNonNull(dividend, "dividend");
		Objects.requireNonNull(divisor, "divisor");
		if (fractionalScale < 0) {
			throw new IllegalArgumentException("fractionalScale must be >= 0: " + fractionalScale);
		}
		if (divisor.signum() == 0) {
			throw new ArithmeticException("Division by zero");
		}
		return canonicalize(dividend.divide(divisor, fractionalScale, DEFAULT_ROUNDING));
	}

	public static BigDecimal sqrt(BigDecimal value) {
		return sqrt(value, DEFAULT_FRACTION_SCALE);
	}

	/**
	 * Computes the square root rounded to fractionalScale digits while preserving full integer precision.
	 */
	public static BigDecimal sqrt(BigDecimal value, int fractionalScale) {
		Objects.requireNonNull(value, "value");
		if (fractionalScale < 0) {
			throw new IllegalArgumentException("fractionalScale must be >= 0: " + fractionalScale);
		}
		int sign = value.signum();
		if (sign < 0) {
			throw new ArithmeticException("Square root of negative value: " + value);
		}
		if (sign == 0) {
			return BigDecimal.ZERO;
		}
		int magnitudeDigits = value.precision() - value.scale();
		int rootIntDigits = magnitudeDigits > 0 ? (magnitudeDigits + 1) / 2 : 0;
		int significantDigits = Math.max(1, rootIntDigits + fractionalScale + 2);
		BigDecimal raw = value.sqrt(new MathContext(significantDigits, DEFAULT_ROUNDING));
		return canonicalize(raw.setScale(fractionalScale, DEFAULT_ROUNDING));
	}

	/**
	 * Converts a finite double to a normalized BigDecimal, throwing on NaN or Infinity.
	 */
	public static BigDecimal finiteDecimal(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("Non-finite coordinate value: " + value);
		}
		if (value == 0.0) {
			return BigDecimal.ZERO;
		}
		return canonicalize(BigDecimal.valueOf(value));
	}

	public static boolean isWithinIntRange(BigInteger value) {
		Objects.requireNonNull(value, "value");
		return value.compareTo(INT_MIN) >= 0 && value.compareTo(INT_MAX) <= 0;
	}

	/**
	 * Mixes three BigInteger hashes to reduce grid hash clustering.
	 */
	public static int mixHash3D(BigInteger x, BigInteger y, BigInteger z) {
		long h = mix64(x.hashCode());
		h = mix64(h ^ (y.hashCode() * 0x9E3779B97F4A7C15L));
		h = mix64(h ^ (z.hashCode() * 0xBF58476D1CE4E5B9L));
		return (int) (h ^ (h >>> 32));
	}

	private static long mix64(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
