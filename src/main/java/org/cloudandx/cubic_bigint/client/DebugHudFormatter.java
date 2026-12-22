package org.cloudandx.cubic_bigint.client;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;

/** Formats coordinates, cube indices, and light info for the F3 debug HUD. */
public final class DebugHudFormatter {
	public static final int DEFAULT_MAX_PLAIN_DIGITS = 18;
	private static final MathContext COMPACT_SCIENTIFIC = new MathContext(5, RoundingMode.HALF_EVEN);

	private DebugHudFormatter() {
	}

	/**
	 * Formats value with up to fractionalDigits decimals when integer digits fit in maxPlainDigits,
	 * otherwise uses compact scientific notation with the integer digit count.
	 */
	public static String formatDecimal(BigDecimal value, int fractionalDigits, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		if (fractionalDigits < 0 || maxPlainDigits < 1) {
			throw new IllegalArgumentException("Invalid formatting limits");
		}
		BigDecimal canonical = BigMath.canonicalize(value);
		if (canonical.signum() == 0) {
			return "0";
		}

		int integerDigits = canonical.precision() - canonical.scale();
		if (integerDigits <= maxPlainDigits) {
			BigDecimal rounded = canonical.scale() > fractionalDigits
				? canonical.setScale(fractionalDigits, RoundingMode.HALF_EVEN)
				: canonical;
			return BigMath.canonicalize(rounded).toPlainString();
		}

		BigDecimal scientific = canonical.round(COMPACT_SCIENTIFIC);
		return scientific.toString() + " (" + integerDigits + "d)";
	}

	public static String formatInteger(BigInteger value, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		return formatDecimal(new BigDecimal(value), 0, maxPlainDigits);
	}

	public static String formatBigXYZ(BigVec3 pos) {
		Objects.requireNonNull(pos, "pos");
		return formatDecimal(pos.x(), 3, DEFAULT_MAX_PLAIN_DIGITS)
			+ " / "
			+ formatDecimal(pos.y(), 5, DEFAULT_MAX_PLAIN_DIGITS)
			+ " / "
			+ formatDecimal(pos.z(), 3, DEFAULT_MAX_PLAIN_DIGITS);
	}

	public static String formatCubeLine(BigBlockPos blockPos) {
		Objects.requireNonNull(blockPos, "blockPos");
		CubePos cube = blockPos.toCubePos();
		return formatInteger(cube.x(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " "
			+ formatInteger(cube.y(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " "
			+ formatInteger(cube.z(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " [local " + blockPos.localX() + " " + blockPos.localY() + " " + blockPos.localZ() + "]";
	}

	public static String formatLightLine(int combined, int sky, int block, Optional<BigInteger> occluderY) {
		return formatLightLine(combined, sky, block, occluderY, false);
	}

	public static String formatLightLine(
		int combined,
		int sky,
		int block,
		Optional<BigInteger> occluderY,
		boolean skyOccludedAbove
	) {
		Objects.requireNonNull(occluderY, "occluderY");
		String fallback = skyOccludedAbove ? "occluded" : "open";
		String skyCap = occluderY.map(y -> formatInteger(y, DEFAULT_MAX_PLAIN_DIGITS)).orElse(fallback);
		return combined + " (" + sky + " sky, " + block + " block, top=" + skyCap + ")";
	}

	public static String formatSparseInteger(SparseBigInt value, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		if (value.abs().bitLength() <= 79L) {
			return formatInteger(value.toBigInteger(), maxPlainDigits);
		}
		return value.toCompactString(maxPlainDigits);
	}

	public static String formatSparseDecimal(SparseBigDecimal value, int fractionalDigits, int maxPlainDigits) {
		Objects.requireNonNull(value, "value");
		if (value.floor().abs().bitLength() <= 79L) {
			return formatDecimal(value.toBigDecimal(), fractionalDigits, maxPlainDigits);
		}
		return value.toCompactString(maxPlainDigits);
	}

	public static String formatSparseXYZ(SparseVec3 pos) {
		Objects.requireNonNull(pos, "pos");
		return formatSparseDecimal(pos.x(), 3, DEFAULT_MAX_PLAIN_DIGITS)
			+ " / "
			+ formatSparseDecimal(pos.y(), 5, DEFAULT_MAX_PLAIN_DIGITS)
			+ " / "
			+ formatSparseDecimal(pos.z(), 3, DEFAULT_MAX_PLAIN_DIGITS);
	}

	public static String formatSparseCubeLine(SparseVec3 pos) {
		Objects.requireNonNull(pos, "pos");
		int lx = (int) (pos.floorX().longValue() & 15L);
		int ly = (int) (pos.floorY().longValue() & 15L);
		int lz = (int) (pos.floorZ().longValue() & 15L);
		return formatSparseInteger(pos.cubeX(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " "
			+ formatSparseInteger(pos.cubeY(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " "
			+ formatSparseInteger(pos.cubeZ(), DEFAULT_MAX_PLAIN_DIGITS)
			+ " [local " + lx + " " + ly + " " + lz + "]";
	}

	public static String formatSparseLightLine(
		int combined,
		int sky,
		int block,
		Optional<SparseBigInt> occluderY,
		boolean skyOccludedAbove
	) {
		Objects.requireNonNull(occluderY, "occluderY");
		String fallback = skyOccludedAbove ? "occluded" : "open";
		String skyCap = occluderY.map(y -> formatSparseInteger(y, DEFAULT_MAX_PLAIN_DIGITS)).orElse(fallback);
		return combined + " (" + sky + " sky, " + block + " block, top=" + skyCap + ")";
	}
}
