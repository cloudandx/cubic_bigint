package org.cloudandx.cubic_bigint.coord;

import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.VarInt;

/**
 * Run-compressed two's-complement integer representing both BigInteger values and sparse magnitudes up to 2^(2^60).
 * Values normalize uniquely to a sign bit plus disjoint bit segments of constant runs (>= 128 bits) and dense BigInteger windows.
 */
public final class SparseBigInt implements Comparable<SparseBigInt> {
	public static final long MAX_BIT_SHIFT = 1L << 60;
	public static final int MAX_DENSE_SEGMENT_BITS = 262_144;
	public static final int MAX_BIGINT_CONVERSION_BITS = 262_144;
	public static final int MAX_SEGMENTS = 1024;

	static final int RUN_THRESHOLD = 128;

	private static final int KIND_ZERO_RUN = 0;
	private static final int KIND_ONE_RUN = 1;
	private static final int KIND_DENSE = 2;

	private static final int WIRE_ZERO = 0;
	private static final int WIRE_BIGINT = 1;
	private static final int WIRE_SPARSE = 2;
	private static final int MAX_WIRE_BYTES = 131_072;

	private static final BigDecimal LOG10_2 = new BigDecimal("0.3010299956639811952137388947244930267682");

	public static final SparseBigInt ZERO = new SparseBigInt(0, new Segment[0]);
	public static final SparseBigInt ONE = new SparseBigInt(0, new Segment[]{
		new Segment(KIND_DENSE, 0L, 1L, BigInteger.ONE)
	});
	public static final SparseBigInt NEG_ONE = new SparseBigInt(1, new Segment[0]);
	public static final SparseBigInt TWO = new SparseBigInt(0, new Segment[]{
		new Segment(KIND_DENSE, 0L, 2L, BigInteger.TWO)
	});
	public static final SparseBigInt TEN = of(10L);

	private record Segment(int kind, long startBit, long endBit, BigInteger bits) {
		long length() {
			return this.endBit - this.startBit;
		}
	}

	private record SignedTerm(long shift, BigInteger coeff) {
	}

	private final int signBit;
	private final Segment[] segments;
	private int cachedHash;
	private volatile BigInteger cachedBigInt;

	private SparseBigInt(int signBit, Segment[] segments) {
		this.signBit = signBit;
		this.segments = segments;
	}

	public static SparseBigInt of(long value) {
		if (value == 0L) {
			return ZERO;
		}
		if (value == 1L) {
			return ONE;
		}
		if (value == -1L) {
			return NEG_ONE;
		}
		if (value == 2L) {
			return TWO;
		}
		return of(BigInteger.valueOf(value));
	}

	public static SparseBigInt of(BigInteger value) {
		Objects.requireNonNull(value, "value");
		int sign = value.signum();
		if (sign == 0) {
			return ZERO;
		}
		if (value.equals(BigInteger.ONE)) {
			return ONE;
		}
		if (value.equals(BigInteger.ONE.negate())) {
			return NEG_ONE;
		}
		int bitLen = value.bitLength();
		int signBit = sign < 0 ? 1 : 0;
		BigInteger unsignedBits = signBit == 0
			? value
			: value.add(BigInteger.ONE.shiftLeft(bitLen));
		List<Segment> raw = new ArrayList<>(2);
		raw.add(new Segment(KIND_DENSE, 0L, bitLen, unsignedBits));
		SparseBigInt result = normalize(signBit, raw);
		result.cachedBigInt = value;
		return result;
	}

	public static SparseBigInt powerOfTwo(long exponent) {
		if (exponent < 0L || exponent > MAX_BIT_SHIFT) {
			throw new IllegalArgumentException("Power-of-two exponent out of supported range [0, " + MAX_BIT_SHIFT + "]: " + exponent);
		}
		return ONE.shiftLeft(exponent);
	}

	public int signum() {
		if (this.signBit == 1) {
			return -1;
		}
		return this.segments.length == 0 ? 0 : 1;
	}

	public boolean isZero() {
		return this.signBit == 0 && this.segments.length == 0;
	}

	/**
	 * Two's-complement bit length excluding the sign bit, matching BigInteger.bitLength() widened to long.
	 */
	public long bitLength() {
		return this.segments.length == 0 ? 0L : this.segments[this.segments.length - 1].endBit();
	}

	public int segmentCount() {
		return this.segments.length;
	}

	public boolean fitsInInt() {
		return bitLength() <= 31L;
	}

	public boolean fitsInLong() {
		return bitLength() <= 63L;
	}

	public boolean fitsInBigInteger() {
		return bitLength() <= MAX_BIGINT_CONVERSION_BITS;
	}

	public int intValue() {
		return (int) longValue();
	}

	public int intValueExact() {
		if (!fitsInInt()) {
			throw new ArithmeticException("SparseBigInt out of int range (bitLength=" + bitLength() + ")");
		}
		return (int) longValue();
	}

	public long longValue() {
		long acc = 0L;
		for (Segment seg : this.segments) {
			if (seg.startBit() >= 64L) {
				break;
			}
			int lo = (int) seg.startBit();
			int hi = (int) Math.min(64L, seg.endBit());
			int width = hi - lo;
			if (seg.kind() == KIND_ONE_RUN) {
				long mask = width == 64 ? -1L : ((1L << width) - 1L) << lo;
				acc |= mask;
			} else if (seg.kind() == KIND_DENSE) {
				long slice = seg.bits().longValue();
				long mask = width == 64 ? -1L : ((1L << width) - 1L);
				acc |= (slice & mask) << lo;
			}
		}
		long highBit = bitLength();
		if (this.signBit == 1 && highBit < 64L) {
			int shift = (int) highBit;
			acc |= (-1L << shift);
		}
		return acc;
	}

	public long longValueExact() {
		if (!fitsInLong()) {
			throw new ArithmeticException("SparseBigInt out of long range (bitLength=" + bitLength() + ")");
		}
		return longValue();
	}

	public int floorMod16() {
		return intValue() & 15;
	}

	public int andMask(int mask) {
		return intValue() & mask;
	}

	/**
	 * Sign-magnitude binary floating-point value {@code mantissa * 2^exp2} with {@code 1 <= |mantissa| < 2}
	 * (or {@code (0.0, 0L)} for zero) and a 64-bit binary exponent so coordinates beyond {@code Double.MAX_VALUE}
	 * retain full 53-bit significand precision without overflowing to infinity.
	 */
	public record ScaledDouble(double mantissa, long exp2) {
		public static final ScaledDouble ZERO = new ScaledDouble(0.0, 0L);

		public static ScaledDouble fromDouble(double value) {
			if (value == 0.0 || !Double.isFinite(value)) {
				return ZERO;
			}
			int exp = Math.getExponent(value);
			return new ScaledDouble(Math.scalb(value, -exp), exp);
		}

		public static ScaledDouble fromBigInteger(BigInteger value) {
			Objects.requireNonNull(value, "value");
			int sign = value.signum();
			if (sign == 0) {
				return ZERO;
			}
			if (value.bitLength() <= 1020) {
				return fromDouble(value.doubleValue());
			}
			BigInteger abs = sign < 0 ? value.negate() : value;
			int shift = abs.bitLength() - 54;
			double top = (double) abs.shiftRight(shift).longValue();
			int e = Math.getExponent(top);
			double m = Math.scalb(top, -e);
			return new ScaledDouble(sign < 0 ? -m : m, (long) shift + e);
		}

		public boolean isZero() {
			return this.mantissa == 0.0;
		}

		public ScaledDouble multiplyDouble(double factor) {
			if (this.mantissa == 0.0 || factor == 0.0 || !Double.isFinite(factor)) {
				return ZERO;
			}
			int fe = Math.getExponent(factor);
			double fm = Math.scalb(factor, -fe);
			double prod = this.mantissa * fm;
			int pe = Math.getExponent(prod);
			return new ScaledDouble(Math.scalb(prod, -pe), this.exp2 + fe + pe);
		}

		public double toDouble() {
			if (this.mantissa == 0.0) {
				return 0.0;
			}
			if (this.exp2 > 1023L) {
				return this.mantissa > 0.0 ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
			}
			if (this.exp2 < -1074L) {
				return 0.0;
			}
			return Math.scalb(this.mantissa, (int) this.exp2);
		}
	}

	/**
	 * Extracts the top 53 bits and exact binary exponent in O(segments) time without dense BigInteger conversion.
	 */
	public ScaledDouble toScaledDouble() {
		int sign = signum();
		if (sign == 0) {
			return ScaledDouble.ZERO;
		}
		if (bitLength() <= 1020L) {
			return ScaledDouble.fromDouble(toBigInteger().doubleValue());
		}
		SparseBigInt absVal = abs();
		long absBits = absVal.bitLength();
		long shift = absBits - 54L;
		long top54 = absVal.extractUnsignedLong(shift, absBits);
		double top = (double) top54;
		int e = Math.getExponent(top);
		double m = Math.scalb(top, -e);
		return new ScaledDouble(sign < 0 ? -m : m, shift + e);
	}

	/**
	 * Returns the unsigned integer formed by the lowest {@code bitCount} two's-complement bits
	 * ({@code this mod 2^bitCount}) in O(segments) time for {@code 1 <= bitCount <= 2048}.
	 */
	public BigInteger lowBitsUnsigned(int bitCount) {
		if (bitCount <= 0 || bitCount > 2048) {
			throw new IllegalArgumentException("bitCount must be in [1, 2048]: " + bitCount);
		}
		if (isZero()) {
			return BigInteger.ZERO;
		}
		BigInteger acc = BigInteger.ZERO;
		for (Segment seg : this.segments) {
			if (seg.startBit() >= bitCount) {
				break;
			}
			int lo = (int) seg.startBit();
			int hi = (int) Math.min(bitCount, seg.endBit());
			int width = hi - lo;
			if (seg.kind() == KIND_ONE_RUN) {
				acc = acc.or(allOnes(width).shiftLeft(lo));
			} else if (seg.kind() == KIND_DENSE && seg.bits().signum() != 0) {
				BigInteger slice = hi == seg.endBit() ? seg.bits() : seg.bits().and(allOnes(width));
				if (slice.signum() != 0) {
					acc = acc.or(slice.shiftLeft(lo));
				}
			}
		}
		long highBit = bitLength();
		if (this.signBit == 1 && highBit < bitCount) {
			int lo = (int) highBit;
			int width = bitCount - lo;
			acc = acc.or(allOnes(width).shiftLeft(lo));
		}
		return acc;
	}

	public double doubleValue() {
		int sign = signum();
		if (sign == 0) {
			return 0.0;
		}
		if (bitLength() > 1024L) {
			return sign > 0 ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
		}
		return toBigInteger().doubleValue();
	}

	/**
	 * Converts to BigInteger when bitLength() <= MAX_BIGINT_CONVERSION_BITS, throwing ArithmeticException otherwise.
	 */
	public BigInteger toBigInteger() {
		BigInteger cached = this.cachedBigInt;
		if (cached != null) {
			return cached;
		}
		long bitsLen = bitLength();
		if (bitsLen > MAX_BIGINT_CONVERSION_BITS) {
			throw new ArithmeticException("SparseBigInt exceeds dense BigInteger limit (bitLength=" + bitsLen + ")");
		}
		if (isZero()) {
			return BigInteger.ZERO;
		}
		if (this.signBit == 1 && this.segments.length == 0) {
			return BigInteger.ONE.negate();
		}
		BigInteger acc = BigInteger.ZERO;
		for (Segment seg : this.segments) {
			int start = (int) seg.startBit();
			int end = (int) seg.endBit();
			if (seg.kind() == KIND_ONE_RUN) {
				acc = acc.add(BigInteger.ONE.shiftLeft(end).subtract(BigInteger.ONE.shiftLeft(start)));
			} else if (seg.kind() == KIND_DENSE && seg.bits().signum() != 0) {
				acc = acc.add(seg.bits().shiftLeft(start));
			}
		}
		if (this.signBit == 1) {
			acc = acc.subtract(BigInteger.ONE.shiftLeft((int) bitsLen));
		}
		this.cachedBigInt = acc;
		return acc;
	}

	public SparseBigInt not() {
		int flippedSign = 1 - this.signBit;
		if (this.segments.length == 0) {
			return flippedSign == 0 ? ZERO : NEG_ONE;
		}
		Segment[] flipped = new Segment[this.segments.length];
		for (int i = 0; i < this.segments.length; i++) {
			Segment s = this.segments[i];
			if (s.kind() == KIND_ZERO_RUN) {
				flipped[i] = new Segment(KIND_ONE_RUN, s.startBit(), s.endBit(), null);
			} else if (s.kind() == KIND_ONE_RUN) {
				flipped[i] = new Segment(KIND_ZERO_RUN, s.startBit(), s.endBit(), null);
			} else {
				BigInteger mask = allOnes((int) s.length());
				flipped[i] = new Segment(KIND_DENSE, s.startBit(), s.endBit(), mask.xor(s.bits()));
			}
		}
		return new SparseBigInt(flippedSign, flipped);
	}

	public SparseBigInt negate() {
		if (isZero()) {
			return ZERO;
		}
		return this.not().add(ONE);
	}

	public SparseBigInt abs() {
		return this.signBit == 1 ? negate() : this;
	}

	public SparseBigInt max(SparseBigInt other) {
		return this.compareTo(other) >= 0 ? this : other;
	}

	public SparseBigInt min(SparseBigInt other) {
		return this.compareTo(other) <= 0 ? this : other;
	}

	public SparseBigInt shiftLeft(long n) {
		if (n == 0L || isZero()) {
			return this;
		}
		if (n < 0L) {
			return shiftRight(-n);
		}
		long newHigh = Math.addExact(bitLength(), n);
		if (newHigh > MAX_BIT_SHIFT + 64L) {
			throw new IllegalArgumentException("Bit shift exceeds supported range (bitLength=" + newHigh + ")");
		}
		List<Segment> shifted = new ArrayList<>(this.segments.length + 1);
		shifted.add(new Segment(KIND_ZERO_RUN, 0L, n, null));
		for (Segment s : this.segments) {
			shifted.add(new Segment(s.kind(), s.startBit() + n, s.endBit() + n, s.bits()));
		}
		return normalize(this.signBit, shifted);
	}

	/**
	 * Arithmetic right shift (floorDiv by 2^n for n >= 0).
	 */
	public SparseBigInt shiftRight(long n) {
		if (n == 0L || isZero()) {
			return this;
		}
		if (n < 0L) {
			return shiftLeft(-n);
		}
		long high = bitLength();
		if (n >= high) {
			return this.signBit == 1 ? NEG_ONE : ZERO;
		}
		List<Segment> out = new ArrayList<>(this.segments.length);
		for (Segment s : this.segments) {
			if (s.endBit() <= n) {
				continue;
			}
			long clipStart = Math.max(s.startBit(), n);
			long newStart = clipStart - n;
			long newEnd = s.endBit() - n;
			if (s.kind() == KIND_DENSE) {
				int dropLow = (int) (clipStart - s.startBit());
				BigInteger newBits = dropLow > 0 ? s.bits().shiftRight(dropLow) : s.bits();
				out.add(new Segment(KIND_DENSE, newStart, newEnd, newBits));
			} else {
				out.add(new Segment(s.kind(), newStart, newEnd, null));
			}
		}
		return normalize(this.signBit, out);
	}

	public SparseBigInt add(long delta) {
		return delta == 0L ? this : add(of(delta));
	}

	public SparseBigInt subtract(long delta) {
		return delta == 0L ? this : subtract(of(delta));
	}

	public SparseBigInt subtract(SparseBigInt other) {
		Objects.requireNonNull(other, "other");
		if (other.isZero()) {
			return this;
		}
		if (this.equals(other)) {
			return ZERO;
		}
		return this.add(other.negate());
	}

	public SparseBigInt add(SparseBigInt other) {
		Objects.requireNonNull(other, "other");
		if (this.isZero()) {
			return other;
		}
		if (other.isZero()) {
			return this;
		}
		if (this.bitLength() <= 62L && other.bitLength() <= 62L) {
			return of(this.longValue() + other.longValue());
		}

		long maxBit = Math.max(this.bitLength(), other.bitLength());
		long[] rawPoints = new long[(this.segments.length + other.segments.length) * 2 + 2];
		int count = 0;
		rawPoints[count++] = 0L;
		rawPoints[count++] = maxBit;
		for (Segment s : this.segments) {
			rawPoints[count++] = s.startBit();
			rawPoints[count++] = s.endBit();
		}
		for (Segment s : other.segments) {
			rawPoints[count++] = s.startBit();
			rawPoints[count++] = s.endBit();
		}
		Arrays.sort(rawPoints, 0, count);

		List<Segment> out = new ArrayList<>(count + 4);
		int idxA = 0;
		int idxB = 0;
		int carry = 0;

		for (int i = 0; i < count - 1; i++) {
			long p = rawPoints[i];
			long q = rawPoints[i + 1];
			if (q <= p) {
				continue;
			}
			while (idxA < this.segments.length && this.segments[idxA].endBit() <= p) {
				idxA++;
			}
			while (idxB < other.segments.length && other.segments[idxB].endBit() <= p) {
				idxB++;
			}
			Segment segA = (idxA < this.segments.length && this.segments[idxA].startBit() <= p) ? this.segments[idxA] : null;
			Segment segB = (idxB < other.segments.length && other.segments[idxB].startBit() <= p) ? other.segments[idxB] : null;
			int kindA = segA == null ? (this.signBit == 0 ? KIND_ZERO_RUN : KIND_ONE_RUN) : segA.kind();
			int kindB = segB == null ? (other.signBit == 0 ? KIND_ZERO_RUN : KIND_ONE_RUN) : segB.kind();

			if (kindA != KIND_DENSE && kindB != KIND_DENSE) {
				int aBit = kindA == KIND_ONE_RUN ? 1 : 0;
				int bBit = kindB == KIND_ONE_RUN ? 1 : 0;
				int sumBits = aBit + bBit;
				if (sumBits == 0) {
					if (carry == 0) {
						out.add(new Segment(KIND_ZERO_RUN, p, q, null));
					} else {
						out.add(new Segment(KIND_DENSE, p, p + 1L, BigInteger.ONE));
						if (p + 1L < q) {
							out.add(new Segment(KIND_ZERO_RUN, p + 1L, q, null));
						}
						carry = 0;
					}
				} else if (sumBits == 1) {
					if (carry == 0) {
						out.add(new Segment(KIND_ONE_RUN, p, q, null));
					} else {
						out.add(new Segment(KIND_ZERO_RUN, p, q, null));
						carry = 1;
					}
				} else {
					if (carry == 0) {
						out.add(new Segment(KIND_DENSE, p, p + 1L, BigInteger.ZERO));
						if (p + 1L < q) {
							out.add(new Segment(KIND_ONE_RUN, p + 1L, q, null));
						}
						carry = 1;
					} else {
						out.add(new Segment(KIND_ONE_RUN, p, q, null));
						carry = 1;
					}
				}
			} else {
				int len = (int) (q - p);
				BigInteger aSlice = extractSlice(segA, this.signBit, p, q);
				BigInteger bSlice = extractSlice(segB, other.signBit, p, q);
				BigInteger sum = aSlice.add(bSlice);
				if (carry != 0) {
					sum = sum.add(BigInteger.ONE);
				}
				carry = sum.testBit(len) ? 1 : 0;
				BigInteger low = carry != 0 ? sum.clearBit(len) : sum;
				out.add(new Segment(KIND_DENSE, p, q, low));
			}
		}

		// Infinite sign tail sum: sa + sb + carry.
		int tailSum = this.signBit + other.signBit + carry;
		int outSignBit;
		if (tailSum == 0) {
			outSignBit = 0;
		} else if (tailSum == 1) {
			if (this.signBit == 0 && other.signBit == 0) {
				// Carry into bit maxBit; rest of infinite tail is 0.
				out.add(new Segment(KIND_DENSE, maxBit, maxBit + 1L, BigInteger.ONE));
				outSignBit = 0;
			} else {
				outSignBit = 1;
			}
		} else if (tailSum == 2) {
			if (this.signBit == 1 && other.signBit == 1) {
				// (-1) + (-1) = -2: bit maxBit is 0, rest of infinite tail is 1.
				out.add(new Segment(KIND_DENSE, maxBit, maxBit + 1L, BigInteger.ZERO));
				outSignBit = 1;
			} else {
				// (-1) + 0 + carry(1) = 0.
				outSignBit = 0;
			}
		} else {
			// (-1) + (-1) + carry(1) = -1.
			outSignBit = 1;
		}

		return normalize(outSignBit, out);
	}

	public SparseBigInt multiply(SparseBigInt other) {
		Objects.requireNonNull(other, "other");
		if (this.isZero() || other.isZero()) {
			return ZERO;
		}
		if (this.equals(ONE)) {
			return other;
		}
		if (other.equals(ONE)) {
			return this;
		}
		if (this.equals(NEG_ONE)) {
			return other.negate();
		}
		if (other.equals(NEG_ONE)) {
			return this.negate();
		}

		boolean negResult = (this.signum() < 0) ^ (other.signum() < 0);
		SparseBigInt a = this.abs();
		SparseBigInt b = other.abs();

		long powA = a.exactPowerOfTwoShift();
		if (powA >= 0L) {
			SparseBigInt mag = b.shiftLeft(powA);
			return negResult ? mag.negate() : mag;
		}
		long powB = b.exactPowerOfTwoShift();
		if (powB >= 0L) {
			SparseBigInt mag = a.shiftLeft(powB);
			return negResult ? mag.negate() : mag;
		}

		if (a.fitsInBigInteger() && b.fitsInBigInteger()
			&& (a.bitLength() + b.bitLength()) <= MAX_DENSE_SEGMENT_BITS) {
			SparseBigInt mag = of(a.toBigInteger().multiply(b.toBigInteger()));
			return negResult ? mag.negate() : mag;
		}

		List<SignedTerm> termsA = a.toPositiveSignedTerms();
		List<SignedTerm> termsB = b.toPositiveSignedTerms();
		if ((long) termsA.size() * termsB.size() > 4096L) {
			throw new IllegalArgumentException("Multiplication term count exceeds sparse limit");
		}

		SparseBigInt total = ZERO;
		for (SignedTerm ta : termsA) {
			for (SignedTerm tb : termsB) {
				BigInteger prod = ta.coeff().multiply(tb.coeff());
				if (prod.bitLength() > MAX_DENSE_SEGMENT_BITS) {
					throw new IllegalArgumentException("Dense product exceeds " + MAX_DENSE_SEGMENT_BITS + "-bit limit");
				}
				long shift = Math.addExact(ta.shift(), tb.shift());
				total = total.add(of(prod).shiftLeft(shift));
			}
		}
		return negResult ? total.negate() : total;
	}

	/**
	 * Raises this integer to a non-negative exponent; powers of two run in O(1) up to 2^(2^60).
	 */
	public SparseBigInt pow(long exponent) {
		if (exponent < 0L) {
			throw new IllegalArgumentException("Negative exponent not supported for integer power: " + exponent);
		}
		if (exponent == 0L) {
			return ONE;
		}
		if (exponent == 1L) {
			return this;
		}
		if (this.isZero()) {
			return ZERO;
		}
		if (this.equals(ONE)) {
			return ONE;
		}
		if (this.equals(NEG_ONE)) {
			return (exponent & 1L) == 0L ? ONE : NEG_ONE;
		}

		boolean negResult = this.signBit == 1 && (exponent & 1L) != 0L;
		SparseBigInt mag = this.abs();

		// Factor out trailing zero bits: (odd * 2^tz)^exp = odd^exp << (tz * exp).
		long tz = mag.trailingZeroBits();
		SparseBigInt odd = tz > 0L ? mag.shiftRight(tz) : mag;
		if (odd.equals(ONE)) {
			long totalShift;
			try {
				totalShift = Math.multiplyExact(tz, exponent);
			} catch (ArithmeticException ex) {
				throw new IllegalArgumentException("Power-of-two exponent overflow: 2^(" + tz + "*" + exponent + ")", ex);
			}
			SparseBigInt result = powerOfTwo(totalShift);
			return negResult ? result.negate() : result;
		}

		if (!odd.fitsInBigInteger() || exponent > Integer.MAX_VALUE) {
			throw new IllegalArgumentException(
				"Non-power-of-2 exponentiation exceeds dense limit (" + MAX_DENSE_SEGMENT_BITS
					+ " bits); powers of 2 support exponents up to " + MAX_BIT_SHIFT
			);
		}
		BigInteger oddBig = odd.toBigInteger();
		double oddDouble = oddBig.doubleValue();
		double bitsPerFactor = Double.isFinite(oddDouble) && oddDouble > 0.0
			? Math.log(oddDouble) / Math.log(2.0)
			: oddBig.bitLength();
		double estBits = exponent * bitsPerFactor;
		if (estBits > MAX_DENSE_SEGMENT_BITS) {
			throw new IllegalArgumentException(
				"Dense non-power-of-2 result (~" + (long) estBits + " bits) exceeds limit "
					+ MAX_DENSE_SEGMENT_BITS + " bits; powers of 2 support up to 2^" + MAX_BIT_SHIFT
			);
		}
		BigInteger oddPow = oddBig.pow((int) exponent);
		if (oddPow.bitLength() > MAX_DENSE_SEGMENT_BITS) {
			throw new IllegalArgumentException("Dense power result exceeds " + MAX_DENSE_SEGMENT_BITS + "-bit limit");
		}
		long totalShift = tz > 0L ? Math.multiplyExact(tz, exponent) : 0L;
		SparseBigInt result = of(oddPow).shiftLeft(totalShift);
		return negResult ? result.negate() : result;
	}

	/**
	 * Returns k if this equals +2^k, or -1 otherwise.
	 */
	public long exactPowerOfTwoShift() {
		if (this.signBit != 0 || this.segments.length == 0) {
			return -1L;
		}
		if (this.segments.length == 1) {
			Segment s = this.segments[0];
			if (s.kind() == KIND_DENSE && s.bits().bitCount() == 1) {
				return s.startBit() + s.bits().getLowestSetBit();
			}
			return -1L;
		}
		if (this.segments.length == 2
			&& this.segments[0].kind() == KIND_ZERO_RUN
			&& this.segments[1].kind() == KIND_DENSE
			&& this.segments[1].bits().equals(BigInteger.ONE)) {
			return this.segments[1].startBit();
		}
		return -1L;
	}

	/**
	 * Returns the count of trailing zero bits from bit 0, or 0 for zero.
	 */
	public long trailingZeroBits() {
		if (isZero() || this.segments.length == 0) {
			return 0L;
		}
		Segment first = this.segments[0];
		if (first.kind() == KIND_ZERO_RUN) {
			long tz = first.endBit();
			if (this.segments.length > 1 && this.segments[1].kind() == KIND_DENSE) {
				int low = this.segments[1].bits().getLowestSetBit();
				if (low > 0) {
					tz += low;
				}
			}
			return tz;
		}
		if (first.kind() == KIND_ONE_RUN) {
			return 0L;
		}
		int low = first.bits().getLowestSetBit();
		return low >= 0 ? low : first.endBit();
	}

	/**
	 * Formats verbatim up to maxPlainDigits, or O(1) scientific notation with digit count for larger values.
	 */
	public String toCompactString(int maxPlainDigits) {
		if (isZero()) {
			return "0";
		}
		long bits = abs().bitLength();
		if (bits <= 79L) {
			String plain = toBigInteger().toString();
			int digits = this.signBit == 1 ? plain.length() - 1 : plain.length();
			if (digits <= maxPlainDigits) {
				return plain;
			}
		}
		SparseBigInt absVal = abs();
		long absBits = absVal.bitLength();
		int take = (int) Math.min(53L, absBits);
		long shift = absBits - take;
		long topLong = absVal.extractUnsignedLong(shift, absBits);
		BigDecimal log10Top = BigDecimal.valueOf(Math.log10((double) topLong));
		BigDecimal totalLog10 = BigDecimal.valueOf(shift).multiply(LOG10_2).add(log10Top);
		long exponent = totalLog10.setScale(0, RoundingMode.FLOOR).longValueExact();
		double frac = totalLog10.subtract(BigDecimal.valueOf(exponent)).doubleValue();
		double mantissa = Math.pow(10.0, frac);
		if (mantissa >= 9.99995) {
			mantissa = 1.0;
			exponent++;
		} else if (mantissa < 1.0) {
			mantissa = 1.0;
		}
		String sign = this.signBit == 1 ? "-" : "";
		long digits = exponent + 1L;
		return String.format(Locale.ROOT, "%s%.4fe+%d (%dd)", sign, mantissa, exponent, digits);
	}

	public String toCompactString() {
		return toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS);
	}

	public byte[] toCanonicalBytes() {
		ByteArrayOutputStream baos = new ByteArrayOutputStream(32);
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			writeTo(dos);
		} catch (IOException ex) {
			throw new IllegalStateException("Unexpected ByteArrayOutputStream error", ex);
		}
		return baos.toByteArray();
	}

	public static SparseBigInt fromCanonicalBytes(byte[] bytes) throws IOException {
		Objects.requireNonNull(bytes, "bytes");
		try (var dis = new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes))) {
			return readFrom(dis);
		}
	}

	public void writeTo(DataOutput out) throws IOException {
		Objects.requireNonNull(out, "out");
		if (isZero()) {
			out.writeByte(WIRE_ZERO);
			return;
		}
		if (fitsInBigInteger() && this.segments.length <= 1 && bitLength() <= 8192L) {
			out.writeByte(WIRE_BIGINT);
			byte[] raw = toBigInteger().toByteArray();
			out.writeInt(raw.length);
			out.write(raw);
			return;
		}
		out.writeByte(WIRE_SPARSE);
		out.writeByte(this.signBit);
		out.writeInt(this.segments.length);
		for (Segment s : this.segments) {
			out.writeByte(s.kind());
			out.writeLong(s.startBit());
			out.writeLong(s.endBit());
			if (s.kind() == KIND_DENSE) {
				byte[] raw = s.bits().toByteArray();
				out.writeInt(raw.length);
				out.write(raw);
			}
		}
	}

	public static SparseBigInt readFrom(DataInput in) throws IOException {
		Objects.requireNonNull(in, "in");
		int mode = in.readUnsignedByte();
		if (mode == WIRE_ZERO) {
			return ZERO;
		}
		if (mode == WIRE_BIGINT) {
			int len = in.readInt();
			if (len <= 0 || len > MAX_WIRE_BYTES) {
				throw new IOException("Invalid dense SparseBigInt byte length: " + len);
			}
			byte[] raw = new byte[len];
			in.readFully(raw);
			return of(new BigInteger(raw));
		}
		if (mode != WIRE_SPARSE) {
			throw new IOException("Unknown SparseBigInt wire mode: " + mode);
		}
		int signBit = in.readUnsignedByte();
		if (signBit != 0 && signBit != 1) {
			throw new IOException("Invalid SparseBigInt signBit: " + signBit);
		}
		int segCount = in.readInt();
		if (segCount < 0 || segCount > MAX_SEGMENTS) {
			throw new IOException("Invalid SparseBigInt segment count: " + segCount);
		}
		List<Segment> rawSegs = new ArrayList<>(segCount);
		long prevEnd = 0L;
		for (int i = 0; i < segCount; i++) {
			int kind = in.readUnsignedByte();
			long start = in.readLong();
			long end = in.readLong();
			if (start != prevEnd || end <= start || end > MAX_BIT_SHIFT + 128L) {
				throw new IOException("Invalid SparseBigInt segment bounds: [" + start + ", " + end + ")");
			}
			prevEnd = end;
			if (kind == KIND_ZERO_RUN || kind == KIND_ONE_RUN) {
				rawSegs.add(new Segment(kind, start, end, null));
			} else if (kind == KIND_DENSE) {
				int byteLen = in.readInt();
				if (byteLen <= 0 || byteLen > MAX_WIRE_BYTES) {
					throw new IOException("Invalid SparseBigInt dense segment byte length: " + byteLen);
				}
				byte[] bytes = new byte[byteLen];
				in.readFully(bytes);
				BigInteger bits = new BigInteger(bytes);
				if (bits.signum() < 0 || bits.bitLength() > (end - start)) {
					throw new IOException("Invalid SparseBigInt dense segment payload");
				}
				rawSegs.add(new Segment(KIND_DENSE, start, end, bits));
			} else {
				throw new IOException("Unknown SparseBigInt segment kind: " + kind);
			}
		}
		return normalize(signBit, rawSegs);
	}

	public void writeTo(ByteBuf buf) {
		Objects.requireNonNull(buf, "buf");
		byte[] encoded = toCanonicalBytes();
		if (encoded.length > MAX_WIRE_BYTES) {
			throw new IllegalArgumentException("SparseBigInt payload exceeds wire limit: " + encoded.length);
		}
		VarInt.write(buf, encoded.length);
		buf.writeBytes(encoded);
	}

	public static SparseBigInt readFrom(ByteBuf buf) {
		Objects.requireNonNull(buf, "buf");
		int len = VarInt.read(buf);
		if (len <= 0 || len > MAX_WIRE_BYTES) {
			throw new DecoderException("Invalid SparseBigInt network length: " + len);
		}
		if (buf.readableBytes() < len) {
			throw new DecoderException("Truncated SparseBigInt payload: expected " + len + " bytes");
		}
		byte[] bytes = new byte[len];
		buf.readBytes(bytes);
		try {
			return fromCanonicalBytes(bytes);
		} catch (IOException ex) {
			throw new DecoderException("Malformed SparseBigInt payload", ex);
		}
	}

	@Override
	public int compareTo(SparseBigInt other) {
		Objects.requireNonNull(other, "other");
		if (this == other) {
			return 0;
		}
		if (this.signBit != other.signBit) {
			return this.signBit == 1 ? -1 : 1;
		}
		long bitsA = this.bitLength();
		long bitsB = other.bitLength();
		if (bitsA != bitsB) {
			// Larger bitLength means larger magnitude (higher if positive, lower if negative).
			int cmp = Long.compare(bitsA, bitsB);
			return this.signBit == 0 ? cmp : -cmp;
		}
		if (bitsA == 0L) {
			return 0;
		}

		// Scan top-down for the highest differing bit.
		long cursor = bitsA;
		int idxA = this.segments.length - 1;
		int idxB = other.segments.length - 1;
		while (cursor > 0L) {
			while (idxA >= 0 && this.segments[idxA].startBit() >= cursor) {
				idxA--;
			}
			while (idxB >= 0 && other.segments[idxB].startBit() >= cursor) {
				idxB--;
			}
			Segment segA = this.segments[idxA];
			Segment segB = other.segments[idxB];
			long lo = Math.max(segA.startBit(), segB.startBit());
			int kindA = segA.kind();
			int kindB = segB.kind();
			if (kindA != KIND_DENSE && kindB != KIND_DENSE) {
				if (kindA != kindB) {
					return kindA == KIND_ONE_RUN ? 1 : -1;
				}
			} else {
				BigInteger sliceA = extractSlice(segA, this.signBit, lo, cursor);
				BigInteger sliceB = extractSlice(segB, other.signBit, lo, cursor);
				int cmp = sliceA.compareTo(sliceB);
				if (cmp != 0) {
					return cmp;
				}
			}
			cursor = lo;
		}
		return 0;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof SparseBigInt other)) {
			return false;
		}
		return this.signBit == other.signBit && Arrays.equals(this.segments, other.segments);
	}

	@Override
	public int hashCode() {
		int h = this.cachedHash;
		if (h != 0) {
			return h;
		}
		long acc = mix64(this.signBit * 0x9E3779B97F4A7C15L ^ this.segments.length);
		for (Segment s : this.segments) {
			acc = mix64(acc ^ s.kind());
			acc = mix64(acc ^ s.startBit());
			acc = mix64(acc ^ s.endBit());
			if (s.kind() == KIND_DENSE) {
				acc = mix64(acc ^ s.bits().hashCode());
			}
		}
		h = (int) (acc ^ (acc >>> 32));
		if (h == 0) {
			h = 1;
		}
		this.cachedHash = h;
		return h;
	}

	@Override
	public String toString() {
		return bitLength() <= 256L ? toBigInteger().toString() : toCompactString();
	}

	/**
	 * Formats as a space-free coordinate expression accepted by BigCoordParser (e.g. "2^2147483647+86").
	 */
	public String toCommandExpression() {
		if (isZero()) {
			return "0";
		}
		long bits = abs().bitLength();
		if (bits <= 200L) {
			return toBigInteger().toString();
		}

		boolean negative = signum() < 0;
		SparseBigInt mag = abs();
		List<SignedTerm> rawTerms = mag.toPositiveSignedTerms();
		rawTerms.sort((a, b) -> Long.compare(b.shift(), a.shift()));

		List<SignedTerm> combined = new ArrayList<>(rawTerms.size());
		for (SignedTerm t : rawTerms) {
			if (!combined.isEmpty() && combined.getLast().shift() == t.shift()) {
				SignedTerm prev = combined.getLast();
				BigInteger sum = prev.coeff().add(t.coeff());
				if (sum.signum() == 0) {
					combined.removeLast();
				} else {
					combined.set(combined.size() - 1, new SignedTerm(prev.shift(), sum));
				}
			} else {
				combined.add(t);
			}
		}

		StringBuilder sb = new StringBuilder(64);
		for (SignedTerm t : combined) {
			BigInteger signedCoeff = negative ? t.coeff().negate() : t.coeff();
			if (signedCoeff.signum() == 0) {
				continue;
			}
			boolean termNeg = signedCoeff.signum() < 0;
			BigInteger absCoeff = signedCoeff.abs();
			if (sb.length() == 0) {
				if (termNeg) {
					sb.append('-');
				}
			} else {
				sb.append(termNeg ? '-' : '+');
			}
			if (t.shift() == 0L) {
				sb.append(absCoeff);
			} else if (absCoeff.equals(BigInteger.ONE)) {
				sb.append("2^").append(t.shift());
			} else {
				sb.append(absCoeff).append("*2^").append(t.shift());
			}
			if (sb.length() > 220) {
				break;
			}
		}

		if (sb.length() > 0 && sb.length() <= 220) {
			return sb.toString();
		}
		if (fitsInBigInteger()) {
			String decimal = toBigInteger().toString();
			if (decimal.length() <= 220) {
				return decimal;
			}
		}
		return toCompactString();
	}

	private List<SignedTerm> toPositiveSignedTerms() {
		List<SignedTerm> terms = new ArrayList<>(this.segments.length * 2);
		for (Segment s : this.segments) {
			if (s.kind() == KIND_DENSE && s.bits().signum() != 0) {
				terms.add(new SignedTerm(s.startBit(), s.bits()));
			} else if (s.kind() == KIND_ONE_RUN) {
				terms.add(new SignedTerm(s.endBit(), BigInteger.ONE));
				terms.add(new SignedTerm(s.startBit(), BigInteger.ONE.negate()));
			}
		}
		return terms;
	}

	private long extractUnsignedLong(long fromBit, long toBit) {
		int width = (int) (toBit - fromBit);
		if (width <= 0 || width > 64) {
			throw new IllegalArgumentException("Invalid extract width: " + width);
		}
		long result = 0L;
		for (Segment s : this.segments) {
			if (s.endBit() <= fromBit) {
				continue;
			}
			if (s.startBit() >= toBit) {
				break;
			}
			long lo = Math.max(s.startBit(), fromBit);
			long hi = Math.min(s.endBit(), toBit);
			int offset = (int) (lo - fromBit);
			int len = (int) (hi - lo);
			if (s.kind() == KIND_ONE_RUN) {
				long mask = len == 64 ? -1L : ((1L << len) - 1L);
				result |= (mask << offset);
			} else if (s.kind() == KIND_DENSE) {
				int relLo = (int) (lo - s.startBit());
				long slice = s.bits().shiftRight(relLo).longValue();
				long mask = len == 64 ? -1L : ((1L << len) - 1L);
				result |= ((slice & mask) << offset);
			}
		}
		return result;
	}

	private static BigInteger extractSlice(Segment seg, int signBit, long lo, long hi) {
		int len = (int) (hi - lo);
		if (seg == null) {
			return signBit == 0 ? BigInteger.ZERO : allOnes(len);
		}
		if (seg.kind() == KIND_ZERO_RUN) {
			return BigInteger.ZERO;
		}
		if (seg.kind() == KIND_ONE_RUN) {
			return allOnes(len);
		}
		int relStart = (int) (lo - seg.startBit());
		BigInteger shifted = relStart == 0 ? seg.bits() : seg.bits().shiftRight(relStart);
		if (hi == seg.endBit()) {
			return shifted;
		}
		return shifted.and(allOnes(len));
	}

	private static SparseBigInt normalize(int signBit, List<Segment> raw) {
		if (raw.isEmpty()) {
			return signBit == 0 ? ZERO : NEG_ONE;
		}

		// Merge adjacent same-kind runs.
		List<Segment> pass1 = new ArrayList<>(raw.size());
		for (Segment seg : raw) {
			if (seg.endBit() <= seg.startBit()) {
				continue;
			}
			if (!pass1.isEmpty()) {
				Segment prev = pass1.getLast();
				if (prev.kind() == seg.kind() && prev.kind() != KIND_DENSE) {
					pass1.set(pass1.size() - 1, new Segment(prev.kind(), prev.startBit(), seg.endBit(), null));
					continue;
				}
			}
			pass1.add(seg);
		}

		// Convert short runs (< RUN_THRESHOLD) to DENSE and merge adjacent DENSE segments.
		List<Segment> pass2 = new ArrayList<>(pass1.size());
		for (Segment seg : pass1) {
			Segment cur = seg;
			if (cur.kind() != KIND_DENSE && cur.length() < RUN_THRESHOLD) {
				int len = (int) cur.length();
				BigInteger bits = cur.kind() == KIND_ONE_RUN ? allOnes(len) : BigInteger.ZERO;
				cur = new Segment(KIND_DENSE, cur.startBit(), cur.endBit(), bits);
			}
			if (!pass2.isEmpty() && pass2.getLast().kind() == KIND_DENSE && cur.kind() == KIND_DENSE) {
				Segment prev = pass2.getLast();
				long combinedLen = cur.endBit() - prev.startBit();
				if (combinedLen > MAX_DENSE_SEGMENT_BITS * 2L) {
					throw new IllegalArgumentException("Dense segment exceeds limit: " + combinedLen + " bits");
				}
				BigInteger combined = prev.bits().or(cur.bits().shiftLeft((int) prev.length()));
				pass2.set(pass2.size() - 1, new Segment(KIND_DENSE, prev.startBit(), cur.endBit(), combined));
			} else {
				pass2.add(cur);
			}
		}

		// Split DENSE segments at internal runs >= RUN_THRESHOLD.
		List<Segment> pass3 = new ArrayList<>(pass2.size() + 4);
		for (Segment seg : pass2) {
			if (seg.kind() == KIND_DENSE) {
				splitDenseByRuns(seg.startBit(), (int) seg.length(), seg.bits(), pass3);
			} else {
				pass3.add(seg);
			}
		}

		// Absorb matching boundary bits from DENSE segments into adjacent runs.
		List<Segment> canonical = new ArrayList<>(pass3.size());
		for (Segment seg : pass3) {
			appendAndAbsorb(canonical, seg);
		}

		// Trim high bits matching signBit.
		while (!canonical.isEmpty()) {
			Segment last = canonical.getLast();
			if ((signBit == 0 && last.kind() == KIND_ZERO_RUN) || (signBit == 1 && last.kind() == KIND_ONE_RUN)) {
				canonical.removeLast();
				continue;
			}
			if (last.kind() == KIND_DENSE) {
				int len = (int) last.length();
				int trimmedLen;
				BigInteger trimmedBits;
				if (signBit == 0) {
					trimmedLen = last.bits().bitLength();
					trimmedBits = last.bits();
				} else {
					BigInteger inv = allOnes(len).xor(last.bits());
					trimmedLen = inv.bitLength();
					trimmedBits = trimmedLen == len ? last.bits() : last.bits().and(allOnes(trimmedLen));
				}
				if (trimmedLen == 0) {
					canonical.removeLast();
					continue;
				}
				if (trimmedLen < len) {
					canonical.set(
						canonical.size() - 1,
						new Segment(KIND_DENSE, last.startBit(), last.startBit() + trimmedLen, trimmedBits)
					);
				}
			}
			break;
		}

		if (canonical.size() > MAX_SEGMENTS) {
			throw new IllegalArgumentException("SparseBigInt segment count exceeds limit (" + MAX_SEGMENTS + ")");
		}
		for (Segment s : canonical) {
			if (s.kind() == KIND_DENSE && s.length() > MAX_DENSE_SEGMENT_BITS) {
				throw new IllegalArgumentException(
					"Dense segment length (" + s.length() + " bits) exceeds limit " + MAX_DENSE_SEGMENT_BITS
				);
			}
		}
		if (canonical.isEmpty()) {
			return signBit == 0 ? ZERO : NEG_ONE;
		}
		return new SparseBigInt(signBit, canonical.toArray(new Segment[0]));
	}

	private static void appendAndAbsorb(List<Segment> acc, Segment incoming) {
		if (incoming.endBit() <= incoming.startBit()) {
			return;
		}
		if (acc.isEmpty()) {
			acc.add(incoming);
			return;
		}
		Segment prev = acc.getLast();
		if (prev.kind() == incoming.kind() && prev.kind() != KIND_DENSE) {
			acc.set(acc.size() - 1, new Segment(prev.kind(), prev.startBit(), incoming.endBit(), null));
			return;
		}
		if (prev.kind() != KIND_DENSE && incoming.kind() == KIND_DENSE) {
			// Strip leading bits from incoming DENSE that match prev run.
			int len = (int) incoming.length();
			int matchLow = countLowMatchingBits(incoming.bits(), len, prev.kind() == KIND_ONE_RUN ? 1 : 0);
			if (matchLow > 0) {
				acc.set(acc.size() - 1, new Segment(prev.kind(), prev.startBit(), prev.endBit() + matchLow, null));
				if (matchLow == len) {
					return;
				}
				incoming = new Segment(
					KIND_DENSE,
					incoming.startBit() + matchLow,
					incoming.endBit(),
					incoming.bits().shiftRight(matchLow)
				);
			}
			acc.add(incoming);
			return;
		}
		if (prev.kind() == KIND_DENSE && incoming.kind() != KIND_DENSE) {
			// Strip trailing bits from prev DENSE that match incoming run.
			int len = (int) prev.length();
			int matchHigh = countHighMatchingBits(prev.bits(), len, incoming.kind() == KIND_ONE_RUN ? 1 : 0);
			if (matchHigh > 0) {
				if (matchHigh == len) {
					acc.removeLast();
					appendAndAbsorb(acc, new Segment(incoming.kind(), prev.startBit(), incoming.endBit(), null));
					return;
				}
				int keep = len - matchHigh;
				BigInteger trimmed = prev.bits().and(allOnes(keep));
				acc.set(acc.size() - 1, new Segment(KIND_DENSE, prev.startBit(), prev.startBit() + keep, trimmed));
				incoming = new Segment(incoming.kind(), prev.startBit() + keep, incoming.endBit(), null);
			}
			acc.add(incoming);
			return;
		}
		if (prev.kind() != KIND_DENSE && incoming.kind() != KIND_DENSE) {
			// Opposite-kind runs (ZERO_RUN followed by ONE_RUN or vice versa) stay separate.
			acc.add(incoming);
			return;
		}
		// Both DENSE: merge.
		BigInteger combined = prev.bits().or(incoming.bits().shiftLeft((int) prev.length()));
		acc.set(acc.size() - 1, new Segment(KIND_DENSE, prev.startBit(), incoming.endBit(), combined));
	}

	private static void splitDenseByRuns(long baseBit, int bitLen, BigInteger bits, List<Segment> out) {
		if (bitLen < RUN_THRESHOLD) {
			out.add(new Segment(KIND_DENSE, baseBit, baseBit + bitLen, bits));
			return;
		}
		int wordCount = (bitLen + 63) >>> 6;
		long[] words = toLittleEndianWords(bits, wordCount);

		List<int[]> runs = new ArrayList<>();
		int runBit = -1;
		int runStart = 0;

		for (int wi = 0; wi < wordCount; wi++) {
			int wStart = wi << 6;
			int wLen = Math.min(64, bitLen - wStart);
			long wMask = wLen == 64 ? -1L : ((1L << wLen) - 1L);
			long w = words[wi] & wMask;

			if (w == 0L) {
				if (runBit != 0) {
					if (runBit == 1 && (wStart - runStart) >= RUN_THRESHOLD) {
						runs.add(new int[]{KIND_ONE_RUN, runStart, wStart});
					}
					runBit = 0;
					runStart = wStart;
				}
			} else if (w == wMask) {
				if (runBit != 1) {
					if (runBit == 0 && (wStart - runStart) >= RUN_THRESHOLD) {
						runs.add(new int[]{KIND_ZERO_RUN, runStart, wStart});
					}
					runBit = 1;
					runStart = wStart;
				}
			} else {
				// Mixed word: extend current run into low bits, then start a new run from top bits.
				int lowSame;
				if (runBit == 0) {
					lowSame = Long.numberOfTrailingZeros(w);
				} else if (runBit == 1) {
					lowSame = Long.numberOfTrailingZeros(~w);
				} else {
					lowSame = 0;
				}
				int runEnd = wStart + lowSame;
				if (runBit != -1 && (runEnd - runStart) >= RUN_THRESHOLD) {
					runs.add(new int[]{runBit == 1 ? KIND_ONE_RUN : KIND_ZERO_RUN, runStart, runEnd});
				}
				// Inspect top bit of this word to seed the next candidate run.
				int topBit = (int) ((w >>> (wLen - 1)) & 1L);
				int highSame;
				if (topBit == 0) {
					long shifted = w << (64 - wLen);
					highSame = Long.numberOfLeadingZeros(shifted);
				} else {
					long shifted = (~w) << (64 - wLen);
					highSame = Long.numberOfLeadingZeros(shifted);
				}
				runBit = topBit;
				runStart = wStart + wLen - highSame;
			}
		}
		if (runBit != -1 && (bitLen - runStart) >= RUN_THRESHOLD) {
			runs.add(new int[]{runBit == 1 ? KIND_ONE_RUN : KIND_ZERO_RUN, runStart, bitLen});
		}

		if (runs.isEmpty()) {
			out.add(new Segment(KIND_DENSE, baseBit, baseBit + bitLen, bits));
			return;
		}

		int cursor = 0;
		for (int[] r : runs) {
			int kind = r[0];
			int rStart = r[1];
			int rEnd = r[2];
			if (rStart > cursor) {
				BigInteger slice = sliceBits(bits, cursor, rStart);
				out.add(new Segment(KIND_DENSE, baseBit + cursor, baseBit + rStart, slice));
			}
			out.add(new Segment(kind, baseBit + rStart, baseBit + rEnd, null));
			cursor = rEnd;
		}
		if (cursor < bitLen) {
			BigInteger slice = sliceBits(bits, cursor, bitLen);
			out.add(new Segment(KIND_DENSE, baseBit + cursor, baseBit + bitLen, slice));
		}
	}

	private static long[] toLittleEndianWords(BigInteger unsignedBits, int wordCount) {
		long[] words = new long[wordCount];
		if (unsignedBits.signum() == 0) {
			return words;
		}
		byte[] be = unsignedBits.toByteArray();
		int startIdx = (be.length > 1 && be[0] == 0) ? 1 : 0;
		int bytePos = 0;
		for (int i = be.length - 1; i >= startIdx; i--) {
			int wi = bytePos >>> 3;
			if (wi >= wordCount) {
				break;
			}
			words[wi] |= ((be[i] & 0xFFL) << ((bytePos & 7) << 3));
			bytePos++;
		}
		return words;
	}

	private static BigInteger sliceBits(BigInteger bits, int fromBit, int toBit) {
		BigInteger shifted = fromBit == 0 ? bits : bits.shiftRight(fromBit);
		return shifted.and(allOnes(toBit - fromBit));
	}

	private static int countLowMatchingBits(BigInteger bits, int len, int targetBit) {
		if (targetBit == 0) {
			if (bits.signum() == 0) {
				return len;
			}
			return Math.min(len, bits.getLowestSetBit());
		}
		BigInteger inv = allOnes(len).xor(bits);
		if (inv.signum() == 0) {
			return len;
		}
		return Math.min(len, inv.getLowestSetBit());
	}

	private static int countHighMatchingBits(BigInteger bits, int len, int targetBit) {
		if (targetBit == 0) {
			return len - bits.bitLength();
		}
		BigInteger inv = allOnes(len).xor(bits);
		return len - inv.bitLength();
	}

	private static BigInteger allOnes(int bitCount) {
		if (bitCount <= 0) {
			return BigInteger.ZERO;
		}
		return BigInteger.ONE.shiftLeft(bitCount).subtract(BigInteger.ONE);
	}

	private static long mix64(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
