package org.cloudandx.cubic_bigint.coord;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.Objects;

import org.cloudandx.cubic_bigint.world.BigOriginAnchor;

/**
 * Formats large coordinates for logs and diagnostics, switching to O(1) top-bit scientific notation past DEFAULT_MAX_PLAIN_DIGITS.
 */
public final class BigCoordFormat {
	public static final int DEFAULT_MAX_PLAIN_DIGITS = 24;
	private static final int FAST_PLAIN_BIT_LIMIT = 79;
	private static final double LOG10_2 = 0.301029995663981195213738894724493;

	private BigCoordFormat() {
	}

	public static String formatInteger(BigInteger value) {
		return formatInteger(value, DEFAULT_MAX_PLAIN_DIGITS);
	}

	public static String formatInteger(BigInteger value, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		if (value.signum() == 0) {
			return "0";
		}
		BigInteger abs = value.abs();
		int bits = abs.bitLength();
		if (bits <= FAST_PLAIN_BIT_LIMIT) {
			String plain = value.toString();
			int digits = value.signum() < 0 ? plain.length() - 1 : plain.length();
			if (digits <= maxPlainDigits) {
				return plain;
			}
		}
		return formatHugeScientific(value.signum() < 0, abs, 0);
	}

	public static String formatDecimal(BigDecimal value) {
		return formatDecimal(value, DEFAULT_MAX_PLAIN_DIGITS);
	}

	public static String formatDecimal(BigDecimal value, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		if (value.signum() == 0) {
			return "0";
		}
		BigInteger unscaledAbs = value.unscaledValue().abs();
		int bits = unscaledAbs.bitLength();
		int scale = value.scale();
		int approxTotalDigits = (int) Math.floor((bits - 1) * LOG10_2) + 1;
		int approxIntDigits = approxTotalDigits - scale;
		if (approxIntDigits <= maxPlainDigits && approxTotalDigits <= maxPlainDigits + 12 && Math.abs(scale) <= 16) {
			String plain = value.stripTrailingZeros().toPlainString();
			if (plain.length() <= maxPlainDigits + 16) {
				return plain;
			}
		}
		return formatHugeScientific(value.signum() < 0, unscaledAbs, scale);
	}

	public static String formatVec3(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return "BigVec3["
			+ formatDecimal(vec.x()) + ", "
			+ formatDecimal(vec.y()) + ", "
			+ formatDecimal(vec.z()) + "]";
	}

	public static String formatOrigin(BigOriginAnchor origin) {
		Objects.requireNonNull(origin, "origin");
		return "OriginChunk["
			+ origin.sparseOriginChunkX().toCompactString(DEFAULT_MAX_PLAIN_DIGITS) + ", "
			+ origin.sparseOriginChunkY().toCompactString(DEFAULT_MAX_PLAIN_DIGITS) + ", "
			+ origin.sparseOriginChunkZ().toCompactString(DEFAULT_MAX_PLAIN_DIGITS) + "]";
	}

	public static String formatSparseInteger(SparseBigInt value) {
		Objects.requireNonNull(value, "value");
		return value.toCompactString(DEFAULT_MAX_PLAIN_DIGITS);
	}

	public static String formatSparseVec3(SparseVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return vec.toCompactString();
	}

	private static String formatHugeScientific(boolean negative, BigInteger unscaledAbs, int scale) {
		int bits = unscaledAbs.bitLength();
		int shift = Math.max(0, bits - 53);
		double top = shift > 0 ? (double) unscaledAbs.shiftRight(shift).longValue() : unscaledAbs.doubleValue();
		double log10 = Math.log10(top) + shift * LOG10_2 - scale;
		long exponent = (long) Math.floor(log10);
		double mantissa = Math.pow(10.0, log10 - exponent);
		if (mantissa >= 9.99995) {
			mantissa = 1.0;
			exponent++;
		} else if (mantissa < 1.0) {
			mantissa = 1.0;
		}
		String sign = negative ? "-" : "";
		if (exponent >= 0L) {
			long digitCount = exponent + 1L;
			return String.format(Locale.ROOT, "%s%.4fe+%d (%dd)", sign, mantissa, exponent, digitCount);
		}
		return String.format(Locale.ROOT, "%s%.4fe%d", sign, mantissa, exponent);
	}
}
