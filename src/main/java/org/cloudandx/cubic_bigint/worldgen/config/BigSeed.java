package org.cloudandx.cubic_bigint.worldgen.config;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

import org.jspecify.annotations.Nullable;

/**
 * Arbitrary-precision {@link BigInteger} world seed supporting decimal literals, math expressions
 * (e.g. {@code 2^256}, {@code Long.MAX_VALUE + 1}), and SHA-256 hashed text seeds.
 *
 * <p>Per-stream seeds are derived via SHA-256 over the full big-endian byte representation so every
 * bit of a multi-hundred-digit seed contributes to terrain generation.
 */
public final class BigSeed {
	public static final int MAX_EXPONENT = 16384;

	private static final int MAX_NESTING_DEPTH = 64;
	private static final long MAX_RESULT_BITS = MAX_EXPONENT * 4L;
	private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
	private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
	private static final BigInteger MAX_EXPONENT_BIG = BigInteger.valueOf(MAX_EXPONENT);
	private static final BigInteger GOOGOL = BigInteger.TEN.pow(100);

	private static final ThreadLocal<MessageDigest> SHA256 = ThreadLocal.withInitial(() -> {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	});

	private final BigInteger value;
	private final byte[] bigIntBytes;
	private final boolean exceedsLong;
	private final long vanillaLong;

	private BigSeed(BigInteger value) {
		this.value = Objects.requireNonNull(value, "value");
		this.bigIntBytes = value.toByteArray();
		this.exceedsLong = value.compareTo(LONG_MIN) < 0 || value.compareTo(LONG_MAX) > 0;
		this.vanillaLong = this.exceedsLong ? foldToLong(this.bigIntBytes) : value.longValueExact();
	}

	public static BigSeed of(BigInteger value) {
		return new BigSeed(Objects.requireNonNull(value, "value"));
	}

	public static BigSeed ofLong(long value) {
		return new BigSeed(BigInteger.valueOf(value));
	}

	/**
	 * Parses a seed string into a {@link BigSeed}.
	 *
	 * <p>Accepts exact signed arbitrary-precision decimal integers (with optional {@code _} or
	 * {@code ,} separators), integer math expressions ({@code ^}, {@code **}, {@code *}, {@code x},
	 * {@code +}, {@code -}, parentheses, {@code Integer.MAX_VALUE}, {@code Long.MAX_VALUE}), and
	 * arbitrary non-numeric text (hashed via SHA-256 into a 256-bit signed {@link BigInteger}).
	 *
	 * @throws IllegalArgumentException if {@code raw} is null/blank or contains an exponent exceeding
	 *     {@link #MAX_EXPONENT}
	 */
	public static BigSeed parse(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new IllegalArgumentException("Seed must not be empty");
		}
		String trimmed = raw.trim();

		BigInteger exactDecimal = tryParseDecimalInteger(trimmed);
		if (exactDecimal != null) {
			return new BigSeed(exactDecimal);
		}

		BigInteger evaluated = tryEvaluateExpression(trimmed);
		if (evaluated != null) {
			return new BigSeed(evaluated);
		}

		return new BigSeed(hashTextToSigned256(trimmed));
	}

	/**
	 * Non-destructively validates a user-entered seed string.
	 *
	 * <p>Blank or null input returns {@code ValidationResult.ok(null)} to indicate inheriting the
	 * active Create New World seed.
	 */
	public static SettingsValidation.ValidationResult<BigSeed> validate(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return SettingsValidation.ValidationResult.ok(null);
		}
		try {
			return SettingsValidation.ValidationResult.ok(parse(raw));
		} catch (ExponentTooLargeException ex) {
			return SettingsValidation.ValidationResult.error(
				"validation.seed_exponent_too_large",
				ex.getMessage(),
				MAX_EXPONENT
			);
		} catch (IllegalArgumentException ex) {
			String msg = ex.getMessage() != null ? ex.getMessage() : "Invalid seed";
			return SettingsValidation.ValidationResult.error("validation.not_number", msg);
		}
	}

	/**
	 * Generates a random signed {@link BigSeed} of the requested bit length (clamped to
	 * {@code [1, MAX_EXPONENT]}).
	 */
	public static BigSeed randomBigInt(int bitLength) {
		int bits = Math.max(1, Math.min(MAX_EXPONENT, bitLength));
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (bits == 1) {
			return ofLong(rng.nextBoolean() ? 1L : -1L);
		}
		BigInteger magnitude = new BigInteger(bits - 1, rng).setBit(bits - 1);
		if (rng.nextBoolean()) {
			magnitude = magnitude.negate();
		}
		return new BigSeed(magnitude);
	}

	public BigInteger value() {
		return this.value;
	}

	/**
	 * Returns exact {@code longValueExact()} when within signed 64-bit {@code long} bounds, or a
	 * deterministic SHA-256 folded 64-bit value otherwise.
	 */
	public long toVanillaLong() {
		return this.vanillaLong;
	}

	public int bitLength() {
		return this.value.bitLength();
	}

	public boolean exceedsLong() {
		return this.exceedsLong;
	}

	/**
	 * Derives a domain-separated 64-bit seed using {@code SHA-256(bigIntBytes || 0x00 || domainUtf8
	 * || indexBigEndian)} so every bit of arbitrarily large seeds affects every octave stream.
	 */
	public long deriveStreamSeed(String domain, int index) {
		Objects.requireNonNull(domain, "domain");
		MessageDigest md = SHA256.get();
		md.reset();
		md.update(this.bigIntBytes);
		md.update((byte) 0x00);
		md.update(domain.getBytes(StandardCharsets.UTF_8));
		md.update((byte) (index >>> 24));
		md.update((byte) (index >>> 16));
		md.update((byte) (index >>> 8));
		md.update((byte) index);
		byte[] digest = md.digest();
		return mixDigestToLong(digest);
	}

	public String canonicalString() {
		return this.value.toString();
	}

	/**
	 * Formats the canonical decimal representation to fit within {@code maxChars}, preserving both
	 * leading and trailing digits with an ellipsis when truncated.
	 */
	public String formatCompact(int maxChars) {
		String text = canonicalString();
		if (maxChars <= 0) {
			return "";
		}
		if (text.length() <= maxChars) {
			return text;
		}
		if (maxChars <= 3) {
			return text.substring(0, maxChars);
		}
		int body = maxChars - 3;
		int head = (body + 1) / 2;
		int tail = body - head;
		return text.substring(0, head) + "..." + text.substring(text.length() - tail);
	}

	@Override
	public boolean equals(Object obj) {
		return this == obj || (obj instanceof BigSeed other && this.value.equals(other.value));
	}

	@Override
	public int hashCode() {
		return this.value.hashCode();
	}

	@Override
	public String toString() {
		return canonicalString();
	}

	private static long foldToLong(byte[] bytes) {
		MessageDigest md = SHA256.get();
		md.reset();
		md.update(bytes);
		return mixDigestToLong(md.digest());
	}

	private static BigInteger hashTextToSigned256(String text) {
		MessageDigest md = SHA256.get();
		md.reset();
		md.update(text.getBytes(StandardCharsets.UTF_8));
		return new BigInteger(md.digest());
	}

	private static long mixDigestToLong(byte[] digest) {
		long h0 = readLongBE(digest, 0);
		long h1 = readLongBE(digest, 8);
		long h2 = readLongBE(digest, 16);
		long h3 = readLongBE(digest, 24);
		return h0 ^ h1 ^ h2 ^ h3;
	}

	private static long readLongBE(byte[] b, int off) {
		return ((long) (b[off] & 0xFF) << 56)
			| ((long) (b[off + 1] & 0xFF) << 48)
			| ((long) (b[off + 2] & 0xFF) << 40)
			| ((long) (b[off + 3] & 0xFF) << 32)
			| ((long) (b[off + 4] & 0xFF) << 24)
			| ((long) (b[off + 5] & 0xFF) << 16)
			| ((long) (b[off + 6] & 0xFF) << 8)
			| ((long) (b[off + 7] & 0xFF));
	}

	private static @Nullable BigInteger tryParseDecimalInteger(String s) {
		int len = s.length();
		if (len == 0) {
			return null;
		}
		int idx = 0;
		char first = s.charAt(0);
		if (first == '+' || first == '-') {
			idx = 1;
			if (idx >= len) {
				return null;
			}
		}
		if (!isAsciiDigit(s.charAt(idx)) || !isAsciiDigit(s.charAt(len - 1))) {
			return null;
		}
		StringBuilder cleaned = new StringBuilder(len);
		if (first == '-') {
			cleaned.append('-');
		}
		boolean prevSep = false;
		for (int i = idx; i < len; i++) {
			char c = s.charAt(i);
			if (isAsciiDigit(c)) {
				cleaned.append(c);
				prevSep = false;
			} else if ((c == '_' || c == ',') && !prevSep) {
				prevSep = true;
			} else {
				return null;
			}
		}
		return new BigInteger(cleaned.toString());
	}

	private static @Nullable BigInteger tryEvaluateExpression(String expr) {
		ExprParser parser = new ExprParser(expr);
		BigInteger result = parser.parseAddSub(0);
		if (result == null) {
			return null;
		}
		parser.skipWhitespace();
		if (parser.hasRemaining()) {
			return null;
		}
		return result;
	}

	private static boolean isAsciiDigit(char c) {
		return c >= '0' && c <= '9';
	}

	private static final class ExponentTooLargeException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;

		private ExponentTooLargeException(String message) {
			super(message);
		}
	}

	private static final class ExprParser {
		private final String input;
		private final int len;
		private int pos;

		private ExprParser(String input) {
			this.input = input;
			this.len = input.length();
		}

		private boolean hasRemaining() {
			return this.pos < this.len;
		}

		private void skipWhitespace() {
			while (this.pos < this.len && Character.isWhitespace(this.input.charAt(this.pos))) {
				this.pos++;
			}
		}

		private @Nullable BigInteger parseAddSub(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				return null;
			}
			BigInteger left = parseMul(depth + 1);
			if (left == null) {
				return null;
			}
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					return left;
				}
				char op = this.input.charAt(this.pos);
				if (op != '+' && op != '-') {
					return left;
				}
				this.pos++;
				BigInteger right = parseMul(depth + 1);
				if (right == null) {
					return null;
				}
				left = op == '+' ? left.add(right) : left.subtract(right);
				checkResultMagnitude(left);
			}
		}

		private @Nullable BigInteger parseMul(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				return null;
			}
			BigInteger left = parseUnary(depth + 1);
			if (left == null) {
				return null;
			}
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					return left;
				}
				char c = this.input.charAt(this.pos);
				boolean isMul = false;
				if (c == '*' && (this.pos + 1 >= this.len || this.input.charAt(this.pos + 1) != '*')) {
					isMul = true;
				} else if (c == '×') {
					isMul = true;
				} else if (c == 'x' || c == 'X') {
					// Treat 'x' as multiplication only when not part of an identifier word.
					boolean nextIsLetter = this.pos + 1 < this.len && Character.isLetter(this.input.charAt(this.pos + 1));
					if (!nextIsLetter) {
						isMul = true;
					}
				}
				if (!isMul) {
					return left;
				}
				this.pos++;
				BigInteger right = parseUnary(depth + 1);
				if (right == null) {
					return null;
				}
				if (left.signum() != 0 && right.signum() != 0
					&& (long) left.bitLength() + right.bitLength() > MAX_RESULT_BITS + 64L) {
					throw new ExponentTooLargeException("Result exceeds maximum allowed bit size (" + MAX_EXPONENT + ")");
				}
				left = left.multiply(right);
				checkResultMagnitude(left);
			}
		}

		private @Nullable BigInteger parseUnary(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				return null;
			}
			skipWhitespace();
			if (!hasRemaining()) {
				return null;
			}
			char c = this.input.charAt(this.pos);
			if (c == '+') {
				this.pos++;
				return parseUnary(depth + 1);
			}
			if (c == '-') {
				this.pos++;
				BigInteger operand = parseUnary(depth + 1);
				return operand == null ? null : operand.negate();
			}
			return parsePower(depth + 1);
		}

		private @Nullable BigInteger parsePower(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				return null;
			}
			BigInteger base = parsePrimary(depth + 1);
			if (base == null) {
				return null;
			}
			skipWhitespace();
			if (!hasRemaining()) {
				return base;
			}
			int opLen = 0;
			if (this.input.charAt(this.pos) == '^') {
				opLen = 1;
			} else if (this.input.charAt(this.pos) == '*'
				&& this.pos + 1 < this.len
				&& this.input.charAt(this.pos + 1) == '*') {
				opLen = 2;
			}
			if (opLen == 0) {
				return base;
			}
			this.pos += opLen;
			BigInteger exp = parseUnary(depth + 1);
			if (exp == null || exp.signum() < 0) {
				return null;
			}
			if (exp.compareTo(MAX_EXPONENT_BIG) > 0) {
				throw new ExponentTooLargeException("Exponent " + exp + " exceeds max " + MAX_EXPONENT);
			}
			int expInt = exp.intValueExact();
			if (expInt == 0) {
				return BigInteger.ONE;
			}
			if (base.signum() == 0) {
				return BigInteger.ZERO;
			}
			BigInteger absBase = base.abs();
			if (!absBase.equals(BigInteger.ONE)) {
				long estBits = (long) Math.max(1, absBase.bitLength() - 1) * expInt;
				if (estBits > MAX_RESULT_BITS) {
					throw new ExponentTooLargeException(
						"Power magnitude exceeds maximum allowed size (max exponent " + MAX_EXPONENT + ")"
					);
				}
			}
			BigInteger pow = base.pow(expInt);
			checkResultMagnitude(pow);
			return pow;
		}

		private @Nullable BigInteger parsePrimary(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				return null;
			}
			skipWhitespace();
			if (!hasRemaining()) {
				return null;
			}
			char c = this.input.charAt(this.pos);
			if (c == '(') {
				this.pos++;
				BigInteger inner = parseAddSub(depth + 1);
				if (inner == null) {
					return null;
				}
				skipWhitespace();
				if (!hasRemaining() || this.input.charAt(this.pos) != ')') {
					return null;
				}
				this.pos++;
				return inner;
			}
			if (isAsciiDigit(c)) {
				return parseIntegerLiteral();
			}
			if (Character.isLetter(c)) {
				return parseNamedConstant();
			}
			return null;
		}

		private @Nullable BigInteger parseIntegerLiteral() {
			int start = this.pos;
			StringBuilder digits = new StringBuilder();
			boolean prevSep = false;
			while (this.pos < this.len) {
				char c = this.input.charAt(this.pos);
				if (isAsciiDigit(c)) {
					digits.append(c);
					prevSep = false;
					this.pos++;
				} else if ((c == '_' || c == ',') && !prevSep && this.pos + 1 < this.len && isAsciiDigit(this.input.charAt(this.pos + 1))) {
					prevSep = true;
					this.pos++;
				} else {
					break;
				}
			}
			if (digits.isEmpty() || this.pos == start) {
				return null;
			}
			return new BigInteger(digits.toString());
		}

		private @Nullable BigInteger parseNamedConstant() {
			int start = this.pos;
			while (this.pos < this.len) {
				char c = this.input.charAt(this.pos);
				if (Character.isLetterOrDigit(c) || c == '_' || c == '.') {
					this.pos++;
				} else {
					break;
				}
			}
			String token = this.input.substring(start, this.pos).toUpperCase(Locale.ROOT);
			return switch (token) {
				case "INTEGER.MAX_VALUE", "INT.MAX_VALUE", "INT_MAX" -> BigInteger.valueOf(Integer.MAX_VALUE);
				case "INTEGER.MIN_VALUE", "INT.MIN_VALUE", "INT_MIN" -> BigInteger.valueOf(Integer.MIN_VALUE);
				case "LONG.MAX_VALUE", "LONG_MAX" -> LONG_MAX;
				case "LONG.MIN_VALUE", "LONG_MIN" -> LONG_MIN;
				case "GOOGOL" -> GOOGOL;
				default -> null;
			};
		}

		private static void checkResultMagnitude(BigInteger value) {
			if (value.bitLength() > MAX_RESULT_BITS + 64L) {
				throw new ExponentTooLargeException("Seed magnitude exceeds maximum allowed size (max exponent " + MAX_EXPONENT + ")");
			}
		}
	}
}
