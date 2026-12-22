package org.cloudandx.cubic_bigint.coord;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.Objects;

/**
 * Real coordinate stored as floor + frac with a SparseBigInt floor and BigDecimal frac in [0, 1).
 */
public final class SparseBigDecimal implements Comparable<SparseBigDecimal> {
	public static final SparseBigDecimal ZERO = new SparseBigDecimal(SparseBigInt.ZERO, BigDecimal.ZERO);
	public static final SparseBigDecimal ONE = new SparseBigDecimal(SparseBigInt.ONE, BigDecimal.ZERO);
	public static final SparseBigDecimal HALF = new SparseBigDecimal(SparseBigInt.ZERO, BigMath.HALF);

	private static final int MAX_FRACTION_SCALE = 34;
	private static final MathContext DIVIDE_MC = new MathContext(34, BigMath.DEFAULT_ROUNDING);

	private final SparseBigInt floor;
	private final BigDecimal frac;

	private SparseBigDecimal(SparseBigInt floor, BigDecimal frac) {
		this.floor = floor;
		this.frac = frac;
	}

	public static SparseBigDecimal of(SparseBigInt integer) {
		Objects.requireNonNull(integer, "integer");
		if (integer.isZero()) {
			return ZERO;
		}
		if (integer.equals(SparseBigInt.ONE)) {
			return ONE;
		}
		return new SparseBigDecimal(integer, BigDecimal.ZERO);
	}

	public static SparseBigDecimal of(SparseBigInt floor, BigDecimal fraction) {
		Objects.requireNonNull(floor, "floor");
		Objects.requireNonNull(fraction, "fraction");
		if (fraction.signum() == 0) {
			return of(floor);
		}
		BigDecimal clean = BigMath.canonicalize(fraction);
		if (clean.signum() >= 0 && clean.compareTo(BigDecimal.ONE) < 0) {
			return normalizeCarry(floor, capFracScale(clean));
		}
		BigInteger carryInt = BigMath.floorToBigInt(clean);
		BigDecimal remFrac = BigMath.canonicalize(clean.subtract(new BigDecimal(carryInt)));
		return normalizeCarry(floor.add(SparseBigInt.of(carryInt)), capFracScale(remFrac));
	}

	public static SparseBigDecimal of(BigInteger value) {
		return of(SparseBigInt.of(value));
	}

	public static SparseBigDecimal of(long value) {
		return of(SparseBigInt.of(value));
	}

	public static SparseBigDecimal of(double value) {
		return of(BigMath.finiteDecimal(value));
	}

	public static SparseBigDecimal of(BigDecimal value) {
		Objects.requireNonNull(value, "value");
		BigDecimal canonical = BigMath.canonicalize(value);
		if (canonical.signum() == 0) {
			return ZERO;
		}
		if (canonical.scale() <= 0) {
			BigInteger exactInt = canonical.toBigIntegerExact();
			return of(SparseBigInt.of(exactInt));
		}
		BigInteger floorInt = BigMath.floorToBigInt(canonical);
		BigDecimal frac = BigMath.canonicalize(canonical.subtract(new BigDecimal(floorInt)));
		return normalizeCarry(SparseBigInt.of(floorInt), capFracScale(frac));
	}

	public SparseBigInt floor() {
		return this.floor;
	}

	public BigDecimal frac() {
		return this.frac;
	}

	public boolean isInteger() {
		return this.frac.signum() == 0;
	}

	public boolean isZero() {
		return this.floor.isZero() && this.frac.signum() == 0;
	}

	public int signum() {
		int floorSign = this.floor.signum();
		if (floorSign != 0) {
			return floorSign;
		}
		return this.frac.signum();
	}

	public boolean fitsInBigDecimal() {
		return this.floor.fitsInBigInteger();
	}

	public BigDecimal toBigDecimal() {
		BigInteger floorBig = this.floor.toBigInteger();
		if (this.frac.signum() == 0) {
			return new BigDecimal(floorBig);
		}
		return BigMath.canonicalize(new BigDecimal(floorBig).add(this.frac));
	}

	public double doubleValue() {
		double d = this.floor.doubleValue();
		if (!Double.isFinite(d)) {
			return d;
		}
		return d + this.frac.doubleValue();
	}

	/**
	 * Subtracts originBlock in sparse arithmetic before narrowing to double, keeping sub-block precision.
	 */
	public double relativeToDouble(SparseBigInt originBlock) {
		SparseBigInt intDelta = this.floor.subtract(originBlock);
		double d = intDelta.doubleValue();
		if (!Double.isFinite(d)) {
			return 0.0;
		}
		double sum = d + this.frac.doubleValue();
		return Double.isFinite(sum) ? sum : 0.0;
	}

	public SparseBigDecimal negate() {
		if (isZero()) {
			return ZERO;
		}
		if (this.frac.signum() == 0) {
			return of(this.floor.negate());
		}
		// -(floor + frac) = (-floor - 1) + (1 - frac), where 0 < 1 - frac < 1.
		return new SparseBigDecimal(
			this.floor.negate().subtract(SparseBigInt.ONE),
			BigMath.canonicalize(BigDecimal.ONE.subtract(this.frac))
		);
	}

	public SparseBigDecimal abs() {
		return signum() < 0 ? negate() : this;
	}

	public SparseBigDecimal add(SparseBigDecimal other) {
		Objects.requireNonNull(other, "other");
		if (this.isZero()) {
			return other;
		}
		if (other.isZero()) {
			return this;
		}
		SparseBigInt sumFloor = this.floor.add(other.floor);
		if (this.frac.signum() == 0 && other.frac.signum() == 0) {
			return of(sumFloor);
		}
		BigDecimal sumFrac = BigMath.canonicalize(this.frac.add(other.frac));
		if (sumFrac.compareTo(BigDecimal.ONE) >= 0) {
			return normalizeCarry(
				sumFloor.add(SparseBigInt.ONE),
				capFracScale(BigMath.canonicalize(sumFrac.subtract(BigDecimal.ONE)))
			);
		}
		return normalizeCarry(sumFloor, capFracScale(sumFrac));
	}

	public SparseBigDecimal add(BigDecimal delta) {
		return add(of(delta));
	}

	public SparseBigDecimal subtract(SparseBigDecimal other) {
		Objects.requireNonNull(other, "other");
		if (other.isZero()) {
			return this;
		}
		if (this.equals(other)) {
			return ZERO;
		}
		return this.add(other.negate());
	}

	public SparseBigDecimal multiply(SparseBigDecimal other) {
		Objects.requireNonNull(other, "other");
		if (this.isZero() || other.isZero()) {
			return ZERO;
		}
		if (this.isInteger() && other.isInteger()) {
			return of(this.floor.multiply(other.floor));
		}
		if (this.fitsInBigDecimal() && other.fitsInBigDecimal()
			&& (this.floor.bitLength() + other.floor.bitLength()) <= SparseBigInt.MAX_DENSE_SEGMENT_BITS) {
			BigDecimal a = this.toBigDecimal();
			BigDecimal b = other.toBigDecimal();
			int estScale = Math.max(0, a.scale()) + Math.max(0, b.scale());
			BigDecimal prod = estScale > MAX_FRACTION_SCALE ? a.multiply(b, DIVIDE_MC) : a.multiply(b);
			return of(prod);
		}
		// Exact path for sparse integer * dyadic rational (denominator 2^k).
		SparseBigDecimal dyadic = tryMultiplyByDyadic(this, other);
		if (dyadic != null) {
			return dyadic;
		}
		dyadic = tryMultiplyByDyadic(other, this);
		if (dyadic != null) {
			return dyadic;
		}
		throw new IllegalArgumentException(
			"Non-dyadic fractional multiplication at extreme sparse magnitude exceeds dense precision limit"
		);
	}

	public SparseBigDecimal divide(SparseBigDecimal divisor) {
		Objects.requireNonNull(divisor, "divisor");
		if (divisor.isZero()) {
			throw new IllegalArgumentException("Division by zero");
		}
		if (this.isZero()) {
			return ZERO;
		}
		// Exact shift path for power-of-two divisors.
		if (divisor.isInteger()) {
			boolean negDiv = divisor.signum() < 0;
			long pow2 = divisor.floor.abs().exactPowerOfTwoShift();
			if (pow2 >= 0L) {
				SparseBigDecimal divided = divideByPowerOfTwo(this, pow2);
				return negDiv ? divided.negate() : divided;
			}
		}
		if (this.fitsInBigDecimal() && divisor.fitsInBigDecimal()) {
			return of(this.toBigDecimal().divide(divisor.toBigDecimal(), DIVIDE_MC));
		}
		throw new IllegalArgumentException(
			"Non-power-of-2 division at extreme sparse magnitude exceeds dense precision limit"
		);
	}

	public SparseBigDecimal pow(SparseBigDecimal exponent) {
		Objects.requireNonNull(exponent, "exponent");
		if (exponent.isZero()) {
			return ONE;
		}
		if (this.isZero()) {
			if (exponent.signum() < 0) {
				throw new IllegalArgumentException("Zero cannot be raised to a negative power");
			}
			return ZERO;
		}

		if (exponent.isInteger()) {
			if (!exponent.floor.fitsInLong()) {
				throw new IllegalArgumentException("Exponent exceeds supported 64-bit range");
			}
			long expLong = exponent.floor.longValueExact();
			if (this.isInteger()) {
				if (expLong >= 0L) {
					return of(this.floor.pow(expLong));
				}
				// Negative integer exponent on integer base.
				if (this.equals(ONE)) {
					return ONE;
				}
				if (this.floor.equals(SparseBigInt.NEG_ONE)) {
					return (expLong & 1L) == 0L ? ONE : of(SparseBigInt.NEG_ONE);
				}
				if (expLong < -10_000L) {
					return ZERO;
				}
				BigDecimal powered = this.toBigDecimal().pow((int) (-expLong), DIVIDE_MC);
				return of(BigDecimal.ONE.divide(powered, DIVIDE_MC));
			}

			// Reciprocal power of two: (2^-k)^(-N) = 2^(k*N).
			if (expLong < 0L) {
				long negShift = tryExactNegativePowerOfTwo(this.abs());
				if (negShift > 0L) {
					long totalShift = Math.multiplyExact(negShift, Math.abs(expLong));
					SparseBigInt mag = SparseBigInt.powerOfTwo(totalShift);
					boolean negResult = this.signum() < 0 && (expLong & 1L) != 0L;
					return of(negResult ? mag.negate() : mag);
				}
			}

			if (this.fitsInBigDecimal() && Math.abs(expLong) <= 10_000L) {
				int absExp = (int) Math.abs(expLong);
				BigDecimal baseDec = this.toBigDecimal();
				BigDecimal powered = (long) Math.max(0, baseDec.scale()) * absExp <= 64L
					? baseDec.pow(absExp)
					: baseDec.pow(absExp, DIVIDE_MC);
				BigDecimal result = expLong < 0L ? BigDecimal.ONE.divide(powered, DIVIDE_MC) : powered;
				return of(result);
			}
			throw new IllegalArgumentException("Fractional base exponentiation exceeds dense limit");
		}

		// Double fallback for non-integer exponents.
		if (this.signum() < 0) {
			throw new IllegalArgumentException("Negative base with fractional exponent");
		}
		double dBase = this.doubleValue();
		double dExp = exponent.doubleValue();
		double approx = Math.pow(dBase, dExp);
		if (!Double.isFinite(approx)) {
			throw new IllegalArgumentException("Power overflow for fractional exponent");
		}
		return of(approx);
	}

	public String toCompactString(int maxPlainDigits) {
		if (isZero()) {
			return "0";
		}
		if (this.frac.signum() == 0) {
			return this.floor.toCompactString(maxPlainDigits);
		}
		if (this.floor.abs().bitLength() <= 79L) {
			BigDecimal exact = toBigDecimal();
			String plain = exact.stripTrailingZeros().toPlainString();
			if (plain.length() <= maxPlainDigits + 16) {
				return plain;
			}
		}
		return this.floor.toCompactString(maxPlainDigits);
	}

	public String toCompactString() {
		return toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS);
	}

	public void writeTo(DataOutput out) throws IOException {
		this.floor.writeTo(out);
		if (this.frac.signum() == 0) {
			out.writeBoolean(false);
		} else {
			out.writeBoolean(true);
			out.writeInt(this.frac.scale());
			byte[] unscaled = this.frac.unscaledValue().toByteArray();
			out.writeInt(unscaled.length);
			out.write(unscaled);
		}
	}

	public static SparseBigDecimal readFrom(DataInput in) throws IOException {
		SparseBigInt floor = SparseBigInt.readFrom(in);
		boolean hasFrac = in.readBoolean();
		if (!hasFrac) {
			return of(floor);
		}
		int scale = in.readInt();
		int len = in.readInt();
		if (len <= 0 || len > 1024) {
			throw new IOException("Invalid SparseBigDecimal fraction length: " + len);
		}
		byte[] unscaled = new byte[len];
		in.readFully(unscaled);
		BigDecimal frac = BigMath.canonicalize(new BigDecimal(new BigInteger(unscaled), scale));
		return of(floor, frac);
	}

	public byte[] toCanonicalBytes() {
		ByteArrayOutputStream baos = new ByteArrayOutputStream(40);
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			writeTo(dos);
		} catch (IOException ex) {
			throw new IllegalStateException("Unexpected ByteArrayOutputStream error", ex);
		}
		return baos.toByteArray();
	}

	public static SparseBigDecimal fromCanonicalBytes(byte[] bytes) throws IOException {
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
			return readFrom(dis);
		}
	}

	@Override
	public int compareTo(SparseBigDecimal other) {
		Objects.requireNonNull(other, "other");
		int cmp = this.floor.compareTo(other.floor);
		if (cmp != 0) {
			return cmp;
		}
		return this.frac.compareTo(other.frac);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof SparseBigDecimal other)) {
			return false;
		}
		return this.floor.equals(other.floor) && this.frac.compareTo(other.frac) == 0;
	}

	@Override
	public int hashCode() {
		return Objects.hash(this.floor, this.frac);
	}

	@Override
	public String toString() {
		return toCompactString();
	}

	private static SparseBigDecimal normalizeCarry(SparseBigInt floor, BigDecimal frac) {
		if (frac.signum() == 0) {
			return of(floor);
		}
		if (frac.compareTo(BigDecimal.ONE) >= 0) {
			return of(floor.add(SparseBigInt.ONE));
		}
		return new SparseBigDecimal(floor, frac);
	}

	private static BigDecimal capFracScale(BigDecimal frac) {
		if (frac.signum() == 0) {
			return BigDecimal.ZERO;
		}
		if (frac.scale() > MAX_FRACTION_SCALE) {
			return BigMath.canonicalize(frac.setScale(MAX_FRACTION_SCALE, BigMath.DEFAULT_ROUNDING));
		}
		return frac;
	}

	private static SparseBigDecimal tryMultiplyByDyadic(SparseBigDecimal sparseIntCandidate, SparseBigDecimal factor) {
		if (!sparseIntCandidate.isInteger() || !factor.fitsInBigDecimal()) {
			return null;
		}
		BigDecimal dec = factor.toBigDecimal();
		int scale = Math.max(0, dec.scale());
		if (scale > 20) {
			return null;
		}
		BigInteger denom = BigInteger.TEN.pow(scale);
		BigInteger numer = dec.unscaledValue();
		BigInteger gcd = numer.abs().gcd(denom);
		BigInteger reducedDenom = denom.divide(gcd);
		if (reducedDenom.bitCount() != 1) {
			return null;
		}
		int shiftRight = reducedDenom.getLowestSetBit();
		BigInteger reducedNumer = numer.divide(gcd);
		SparseBigInt scaled = sparseIntCandidate.floor.multiply(SparseBigInt.of(reducedNumer));
		return divideByPowerOfTwo(of(scaled), shiftRight);
	}

	private static SparseBigDecimal divideByPowerOfTwo(SparseBigDecimal value, long shift) {
		if (shift == 0L) {
			return value;
		}
		if (shift > 62L) {
			SparseBigInt shiftedFloor = value.floor.shiftRight(shift);
			return of(shiftedFloor);
		}
		int s = (int) shift;
		SparseBigInt newFloor = value.floor.shiftRight(s);
		long remMask = (1L << s) - 1L;
		long remInt = value.floor.longValue() & remMask;
		BigDecimal remDec = BigDecimal.valueOf(remInt).add(value.frac);
		BigDecimal divisor = BigDecimal.valueOf(1L << s);
		BigDecimal newFrac = remDec.divide(divisor, DIVIDE_MC);
		return of(newFloor, newFrac);
	}

	private static long tryExactNegativePowerOfTwo(SparseBigDecimal positive) {
		if (!positive.fitsInBigDecimal()) {
			return -1L;
		}
		BigDecimal dec = positive.toBigDecimal();
		if (dec.signum() <= 0 || dec.compareTo(BigDecimal.ONE) >= 0) {
			return -1L;
		}
		int scale = dec.scale();
		if (scale <= 0 || scale > 20) {
			return -1L;
		}
		BigInteger denom = BigInteger.TEN.pow(scale);
		BigInteger numer = dec.unscaledValue();
		if (!denom.mod(numer).equals(BigInteger.ZERO)) {
			return -1L;
		}
		BigInteger ratio = denom.divide(numer);
		return ratio.bitCount() == 1 ? ratio.getLowestSetBit() : -1L;
	}
}
