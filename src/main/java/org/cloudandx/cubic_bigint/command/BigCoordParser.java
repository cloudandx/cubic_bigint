package org.cloudandx.cubic_bigint.command;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseVec3;

/**
 * Parses command coordinate tokens and math expressions into BigDecimal or SparseBigDecimal.
 * Supports ~ relative offsets, scientific notation, named constants, +, -, *, x, /, ^, **, and parentheses.
 */
public final class BigCoordParser {
	/** Maximum decimal exponent allowed in dense BigDecimal coordinates. */
	public static final int MAX_EXPONENT_MAGNITUDE = 10_000;

	private static final int MAX_EXACT_FRACTIONAL_SCALE = 64;
	private static final int MAX_NESTING_DEPTH = 64;
	private static final MathContext EXPRESSION_MC = new MathContext(34, BigMath.DEFAULT_ROUNDING);

	private record NamedConstant(String upperName, BigDecimal value) {
	}

	private static final List<NamedConstant> NAMED_CONSTANTS = buildNamedConstants();

	private static List<NamedConstant> buildNamedConstants() {
		List<NamedConstant> list = new ArrayList<>();
		addConst(list, "Byte.MAX_VALUE", BigDecimal.valueOf(Byte.MAX_VALUE));
		addConst(list, "BYTE_MAX", BigDecimal.valueOf(Byte.MAX_VALUE));
		addConst(list, "Byte.MIN_VALUE", BigDecimal.valueOf(Byte.MIN_VALUE));
		addConst(list, "BYTE_MIN", BigDecimal.valueOf(Byte.MIN_VALUE));
		addConst(list, "Short.MAX_VALUE", BigDecimal.valueOf(Short.MAX_VALUE));
		addConst(list, "SHORT_MAX", BigDecimal.valueOf(Short.MAX_VALUE));
		addConst(list, "Short.MIN_VALUE", BigDecimal.valueOf(Short.MIN_VALUE));
		addConst(list, "SHORT_MIN", BigDecimal.valueOf(Short.MIN_VALUE));
		addConst(list, "Integer.MAX_VALUE", BigDecimal.valueOf(Integer.MAX_VALUE));
		addConst(list, "INT.MAX_VALUE", BigDecimal.valueOf(Integer.MAX_VALUE));
		addConst(list, "INT_MAX", BigDecimal.valueOf(Integer.MAX_VALUE));
		addConst(list, "Integer.MIN_VALUE", BigDecimal.valueOf(Integer.MIN_VALUE));
		addConst(list, "INT.MIN_VALUE", BigDecimal.valueOf(Integer.MIN_VALUE));
		addConst(list, "INT_MIN", BigDecimal.valueOf(Integer.MIN_VALUE));
		addConst(list, "Long.MAX_VALUE", BigDecimal.valueOf(Long.MAX_VALUE));
		addConst(list, "LONG_MAX", BigDecimal.valueOf(Long.MAX_VALUE));
		addConst(list, "Long.MIN_VALUE", BigDecimal.valueOf(Long.MIN_VALUE));
		addConst(list, "LONG_MIN", BigDecimal.valueOf(Long.MIN_VALUE));
		addConst(list, "Float.MAX_VALUE", new BigDecimal(Float.toString(Float.MAX_VALUE)));
		addConst(list, "FLOAT_MAX", new BigDecimal(Float.toString(Float.MAX_VALUE)));
		addConst(list, "Float.MIN_VALUE", new BigDecimal(Float.toString(Float.MIN_VALUE)));
		addConst(list, "FLOAT_MIN", new BigDecimal(Float.toString(Float.MIN_VALUE)));
		addConst(list, "Double.MAX_VALUE", BigDecimal.valueOf(Double.MAX_VALUE));
		addConst(list, "DOUBLE_MAX", BigDecimal.valueOf(Double.MAX_VALUE));
		addConst(list, "Double.MIN_VALUE", BigDecimal.valueOf(Double.MIN_VALUE));
		addConst(list, "DOUBLE_MIN", BigDecimal.valueOf(Double.MIN_VALUE));
		addConst(list, "GOOGOL", new BigDecimal(BigInteger.TEN.pow(100)));
		addConst(list, "FARLANDS", BigDecimal.valueOf(12_550_821L));
		addConst(list, "BORDER", BigDecimal.valueOf(29_999_984L));
		addConst(list, "PI", new BigDecimal("3.141592653589793238462643383279503"));
		addConst(list, "TAU", new BigDecimal("6.283185307179586476925286766559006"));
		addConst(list, "E", new BigDecimal("2.718281828459045235360287471352662"));
		// Sort longest name first so prefix matching never splits e.g. INT_MAX or Integer.MAX_VALUE.
		list.sort(Comparator.comparingInt((NamedConstant c) -> c.upperName().length()).reversed());
		return List.copyOf(list);
	}

	private static void addConst(List<NamedConstant> list, String name, BigDecimal value) {
		list.add(new NamedConstant(name.toUpperCase(Locale.ROOT), BigMath.canonicalize(value)));
	}

	private BigCoordParser() {
	}

	/** Parses a single axis token, adding relativeAnchor when prefixed with '~'. */
	public static BigDecimal parseAxis(String rawToken, BigDecimal relativeAnchor) {
		Objects.requireNonNull(rawToken, "rawToken");
		Objects.requireNonNull(relativeAnchor, "relativeAnchor");

		String token = rawToken.trim();
		if (token.isEmpty()) {
			throw new IllegalArgumentException("Coordinate token must not be empty");
		}

		boolean relative = token.startsWith("~");
		String numericPart = relative ? token.substring(1).trim() : token;
		if (relative && numericPart.isEmpty()) {
			return BigMath.canonicalize(relativeAnchor);
		}

		BigDecimal parsed = parseExpression(numericPart);
		BigDecimal result = relative ? relativeAnchor.add(parsed) : parsed;
		return BigMath.canonicalize(result);
	}

	/** Evaluates a coordinate expression without a leading '~' prefix. */
	public static BigDecimal parseExpression(String rawExpression) {
		Objects.requireNonNull(rawExpression, "rawExpression");
		String expr = rawExpression.trim();
		if (expr.isEmpty()) {
			throw new IllegalArgumentException("Coordinate expression must not be empty");
		}
		ExpressionParser parser = new ExpressionParser(expr);
		BigDecimal value = parser.parseExpr(0);
		parser.skipWhitespace();
		if (parser.hasRemaining()) {
			throw new IllegalArgumentException("Unexpected character '" + parser.peek() + "' in coordinate: " + expr);
		}
		validateMagnitude(value, expr);
		return BigMath.canonicalize(value);
	}

	/** Parses a single axis token into a SparseBigDecimal, adding relativeAnchor when prefixed with '~'. */
	public static SparseBigDecimal parseSparseAxis(String rawToken, SparseBigDecimal relativeAnchor) {
		Objects.requireNonNull(rawToken, "rawToken");
		Objects.requireNonNull(relativeAnchor, "relativeAnchor");

		String token = rawToken.trim();
		if (token.isEmpty()) {
			throw new IllegalArgumentException("Coordinate token must not be empty");
		}
		boolean relative = token.startsWith("~");
		String numericPart = relative ? token.substring(1).trim() : token;
		if (relative && numericPart.isEmpty()) {
			return relativeAnchor;
		}
		SparseBigDecimal parsed = parseSparseExpression(numericPart);
		return relative ? relativeAnchor.add(parsed) : parsed;
	}

	/** Evaluates a coordinate expression into a SparseBigDecimal, supporting powers of two up to 2^(2^60). */
	public static SparseBigDecimal parseSparseExpression(String rawExpression) {
		Objects.requireNonNull(rawExpression, "rawExpression");
		String expr = rawExpression.trim();
		if (expr.isEmpty()) {
			throw new IllegalArgumentException("Coordinate expression must not be empty");
		}
		SparseExpressionParser parser = new SparseExpressionParser(expr);
		SparseBigDecimal value = parser.parseExpr(0);
		parser.skipWhitespace();
		if (parser.hasRemaining()) {
			throw new IllegalArgumentException("Unexpected character '" + parser.peek() + "' in coordinate: " + expr);
		}
		return value;
	}

	public static SparseVec3 parseSparseVec3(String xToken, String yToken, String zToken, SparseVec3 anchor) {
		Objects.requireNonNull(anchor, "anchor");
		return new SparseVec3(
			parseSparseAxis(xToken, anchor.x()),
			parseSparseAxis(yToken, anchor.y()),
			parseSparseAxis(zToken, anchor.z())
		);
	}

	/**
	 * Scans one Brigadier coordinate expression starting at start, crossing spaces inside parentheses
	 * or binary operators while stopping before a separate negative coordinate like "100 -50 0".
	 */
	public static int scanCoordinateExpressionEnd(String input, int start) {
		Objects.requireNonNull(input, "input");
		int len = input.length();
		int pos = start;
		int parenDepth = 0;

		while (pos < len) {
			while (pos < len && input.charAt(pos) != ' ') {
				char c = input.charAt(pos);
				if (c == '(') {
					parenDepth++;
				} else if (c == ')' && parenDepth > 0) {
					parenDepth--;
				}
				pos++;
			}
			if (pos >= len || pos == start) {
				break;
			}
			if (parenDepth > 0) {
				while (pos < len && input.charAt(pos) == ' ') {
					pos++;
				}
				continue;
			}

			// If the token ends with a trailing operator (e.g. "2.35× 10^305" or "10^ 305"), continue across spaces.
			char last = input.charAt(pos - 1);
			if (isTrailingContinuationOp(input, start, pos - 1, last)) {
				int probe = skipSpaces(input, pos);
				if (probe < len) {
					pos = probe;
					continue;
				}
				break;
			}

			// Otherwise peek past spaces to see if the next non-space token is a binary operator.
			int probe = skipSpaces(input, pos);
			if (probe >= len) {
				break;
			}
			int opLen = spacedBinaryOperatorLength(input, probe);
			if (opLen > 0) {
				int afterOp = skipSpaces(input, probe + opLen);
				if (afterOp < len) {
					pos = afterOp;
					continue;
				}
			}
			break;
		}
		return pos;
	}

	private static int skipSpaces(String input, int index) {
		int len = input.length();
		while (index < len && input.charAt(index) == ' ') {
			index++;
		}
		return index;
	}

	private static boolean isTrailingContinuationOp(String input, int start, int idx, char last) {
		if (last == '×' || last == '*' || last == '/' || last == '^' || last == '(') {
			return true;
		}
		if (last == '+' || last == '-') {
			return idx > start;
		}
		if (last == 'x' || last == 'X') {
			// Avoid matching named constants ending in 'X' such as INT_MAX or DOUBLE_MAX.
			if (idx > start) {
				char prev = input.charAt(idx - 1);
				return (prev >= '0' && prev <= '9') || prev == ')';
			}
		}
		return false;
	}

	private static int spacedBinaryOperatorLength(String input, int probe) {
		int len = input.length();
		char c = input.charAt(probe);
		if (c == '×' || c == '/' || c == '^') {
			return 1;
		}
		if (c == '*') {
			return (probe + 1 < len && input.charAt(probe + 1) == '*') ? 2 : 1;
		}
		if (c == 'x' || c == 'X') {
			if (probe + 1 < len) {
				char next = input.charAt(probe + 1);
				if (next == ' ' || (next >= '0' && next <= '9') || next == '(' || next == '+' || next == '-' || next == '.') {
					return 1;
				}
			}
			return 0;
		}
		// Only treat '+' / '-' across spaces as binary if ALSO followed by space (keeps "100 -50 0" as 3 coords).
		if ((c == '+' || c == '-') && probe + 1 < len && input.charAt(probe + 1) == ' ') {
			return 1;
		}
		return 0;
	}

	public static boolean containsExpressionSyntax(String token) {
		for (int i = 0; i < token.length(); i++) {
			char c = token.charAt(i);
			if (Character.isLetter(c) || c == '_' || c == '×' || c == '*' || c == '^' || c == '/' || c == '(' || c == ')') {
				return true;
			}
			if (i > 0 && (c == '+' || c == '-')) {
				return true;
			}
		}
		return false;
	}

	public static BigVec3 parseVec3(String xToken, String yToken, String zToken, BigVec3 anchor) {
		Objects.requireNonNull(anchor, "anchor");
		return new BigVec3(
			parseAxis(xToken, anchor.x()),
			parseAxis(yToken, anchor.y()),
			parseAxis(zToken, anchor.z())
		);
	}

	public static BigBlockPos parseBlockPos(String xToken, String yToken, String zToken, BigBlockPos anchor) {
		Objects.requireNonNull(anchor, "anchor");
		BigVec3 parsed = parseVec3(xToken, yToken, zToken, anchor.toMinCornerVec());
		return parsed.toBlockPos();
	}

	public static BigInteger parseIntegerAxis(String rawToken, BigInteger relativeAnchor) {
		Objects.requireNonNull(relativeAnchor, "relativeAnchor");
		BigDecimal decimal = parseAxis(rawToken, new BigDecimal(relativeAnchor));
		return BigMath.floorToBigInt(decimal);
	}

	private static void validateMagnitude(BigDecimal value, String source) {
		int magnitude = value.precision() - value.scale();
		if (Math.abs(magnitude) > MAX_EXPONENT_MAGNITUDE || Math.abs(value.scale()) > MAX_EXPONENT_MAGNITUDE) {
			throw new IllegalArgumentException("Coordinate magnitude exceeds limit ±10^" + MAX_EXPONENT_MAGNITUDE + ": " + source);
		}
	}

	private static final class ExpressionParser {
		private final String input;
		private int pos;

		private ExpressionParser(String input) {
			this.input = input;
		}

		private boolean hasRemaining() {
			return this.pos < this.input.length();
		}

		private char peek() {
			return this.input.charAt(this.pos);
		}

		private void skipWhitespace() {
			while (this.pos < this.input.length() && Character.isWhitespace(this.input.charAt(this.pos))) {
				this.pos++;
			}
		}

		private BigDecimal parseExpr(int depth) {
			checkDepth(depth);
			BigDecimal left = parseTerm(depth + 1);
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					break;
				}
				char op = peek();
				if (op == '+') {
					this.pos++;
					left = left.add(parseTerm(depth + 1));
					validateMagnitude(left, this.input);
				} else if (op == '-') {
					this.pos++;
					left = left.subtract(parseTerm(depth + 1));
					validateMagnitude(left, this.input);
				} else {
					break;
				}
			}
			return left;
		}

		private BigDecimal parseTerm(int depth) {
			checkDepth(depth);
			BigDecimal left = parseUnary(depth + 1);
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					break;
				}
				char op = peek();
				if (isMultiplyOp(op)) {
					this.pos++;
					BigDecimal right = parseUnary(depth + 1);
					left = multiplySafe(left, right);
					validateMagnitude(left, this.input);
				} else if (op == '/') {
					this.pos++;
					BigDecimal right = parseUnary(depth + 1);
					if (right.signum() == 0) {
						throw new IllegalArgumentException("Division by zero in coordinate: " + this.input);
					}
					left = left.divide(right, EXPRESSION_MC);
					validateMagnitude(left, this.input);
				} else {
					break;
				}
			}
			return left;
		}

		private boolean isMultiplyOp(char c) {
			if (c == 'x' || c == 'X' || c == '×') {
				return true;
			}
			if (c == '*') {
				// Distinguish single '*' (multiply) from '**' (exponentiation).
				return this.pos + 1 >= this.input.length() || this.input.charAt(this.pos + 1) != '*';
			}
			return false;
		}

		private BigDecimal parseUnary(int depth) {
			checkDepth(depth);
			skipWhitespace();
			if (!hasRemaining()) {
				throw new IllegalArgumentException("Unexpected end of coordinate expression: " + this.input);
			}
			char c = peek();
			if (c == '+') {
				this.pos++;
				return parseUnary(depth + 1);
			}
			if (c == '-') {
				this.pos++;
				return parseUnary(depth + 1).negate();
			}
			return parsePower(depth + 1);
		}

		private BigDecimal parsePower(int depth) {
			checkDepth(depth);
			BigDecimal base = parsePrimary(depth + 1);
			skipWhitespace();
			if (hasRemaining()) {
				if (peek() == '^') {
					this.pos++;
					BigDecimal exponent = parseUnary(depth + 1);
					return powSafe(base, exponent);
				}
				if (peek() == '*' && this.pos + 1 < this.input.length() && this.input.charAt(this.pos + 1) == '*') {
					this.pos += 2;
					BigDecimal exponent = parseUnary(depth + 1);
					return powSafe(base, exponent);
				}
			}
			return base;
		}

		private BigDecimal parsePrimary(int depth) {
			checkDepth(depth);
			skipWhitespace();
			if (!hasRemaining()) {
				throw new IllegalArgumentException("Unexpected end of coordinate expression: " + this.input);
			}
			char c = peek();
			if (c == '(') {
				this.pos++;
				BigDecimal inner = parseExpr(depth + 1);
				skipWhitespace();
				if (!hasRemaining() || peek() != ')') {
					throw new IllegalArgumentException("Unclosed '(' in coordinate: " + this.input);
				}
				this.pos++;
				return inner;
			}
			if (Character.isLetter(c)) {
				return parseNamedConstant();
			}
			return parseNumberLiteral();
		}

		private BigDecimal parseNamedConstant() {
			String remaining = this.input.substring(this.pos);
			String upperRemaining = remaining.toUpperCase(Locale.ROOT);
			for (NamedConstant constant : NAMED_CONSTANTS) {
				String name = constant.upperName();
				if (!upperRemaining.startsWith(name)) {
					continue;
				}
				int endPos = this.pos + name.length();
				if (isValidConstantBoundary(endPos)) {
					this.pos = endPos;
					return constant.value();
				}
			}
			throw new IllegalArgumentException("Unknown coordinate constant in: " + this.input);
		}

		private boolean isValidConstantBoundary(int endPos) {
			if (endPos >= this.input.length()) {
				return true;
			}
			char next = this.input.charAt(endPos);
			if (Character.isWhitespace(next)
				|| next == '+' || next == '-' || next == '*' || next == '/' || next == '^' || next == '×' || next == ')') {
				return true;
			}
			// Allow 'x' / 'X' right after a constant (e.g. Integer.MAX_VALUEx2) only when followed by a valid operand.
			if ((next == 'x' || next == 'X') && endPos + 1 < this.input.length()) {
				char afterX = this.input.charAt(endPos + 1);
				return isDigit(afterX) || afterX == '.' || afterX == '+' || afterX == '-' || afterX == '('
					|| startsWithKnownConstant(endPos + 1);
			}
			return false;
		}

		private boolean startsWithKnownConstant(int offset) {
			String upperTail = this.input.substring(offset).toUpperCase(Locale.ROOT);
			for (NamedConstant constant : NAMED_CONSTANTS) {
				if (upperTail.startsWith(constant.upperName())) {
					return true;
				}
			}
			return false;
		}

		private BigDecimal parseNumberLiteral() {
			StringBuilder literal = new StringBuilder();
			boolean hasDigits = false;
			boolean lastWasDigit = false;
			while (hasRemaining()) {
				char c = peek();
				if (isDigit(c)) {
					literal.append(c);
					this.pos++;
					hasDigits = true;
					lastWasDigit = true;
				} else if (c == ',' && lastWasDigit
					&& this.pos + 1 < this.input.length()
					&& isDigit(this.input.charAt(this.pos + 1))) {
					// Allow thousands-separator commas inside integer digits (e.g. 36,028,797,018,963,968).
					this.pos++;
					lastWasDigit = false;
				} else {
					break;
				}
			}
			if (hasRemaining() && peek() == '.') {
				literal.append('.');
				this.pos++;
				while (hasRemaining() && isDigit(peek())) {
					literal.append(peek());
					this.pos++;
					hasDigits = true;
				}
			}
			if (!hasDigits) {
				throw new IllegalArgumentException("Invalid coordinate value: " + this.input);
			}
			if (hasRemaining() && (peek() == 'e' || peek() == 'E')) {
				int expStart = this.pos + 1;
				literal.append(peek());
				this.pos++;
				if (hasRemaining() && (peek() == '+' || peek() == '-')) {
					literal.append(peek());
					this.pos++;
				}
				int digitsStart = this.pos;
				while (hasRemaining() && isDigit(peek())) {
					literal.append(peek());
					this.pos++;
				}
				if (this.pos == digitsStart) {
					throw new IllegalArgumentException("Missing exponent in coordinate: " + this.input);
				}
				String expStr = this.input.substring(expStart, this.pos);
				try {
					long exp = Long.parseLong(expStr);
					if (Math.abs(exp) > MAX_EXPONENT_MAGNITUDE) {
						throw new IllegalArgumentException(
							"Coordinate exponent " + exp + " exceeds limit ±" + MAX_EXPONENT_MAGNITUDE
						);
					}
				} catch (NumberFormatException ex) {
					throw new IllegalArgumentException("Invalid exponent in coordinate: " + this.input, ex);
				}
			}

			String cleanLiteral = literal.toString();
			try {
				BigDecimal value = new BigDecimal(cleanLiteral);
				validateMagnitude(value, cleanLiteral);
				return BigMath.canonicalize(value);
			} catch (NumberFormatException ex) {
				throw new IllegalArgumentException("Invalid coordinate value: " + cleanLiteral, ex);
			}
		}

		private BigDecimal multiplySafe(BigDecimal a, BigDecimal b) {
			int estScale = Math.max(0, a.scale()) + Math.max(0, b.scale());
			if (estScale > MAX_EXACT_FRACTIONAL_SCALE) {
				return a.multiply(b, EXPRESSION_MC);
			}
			return a.multiply(b);
		}

		private BigDecimal powSafe(BigDecimal base, BigDecimal exponent) {
			BigDecimal cleanBase = BigMath.canonicalize(base);
			BigDecimal cleanExp = BigMath.canonicalize(exponent);

			if (cleanExp.signum() == 0) {
				return BigDecimal.ONE;
			}
			if (cleanBase.signum() == 0) {
				if (cleanExp.signum() < 0) {
					throw new IllegalArgumentException("Zero cannot be raised to a negative power: " + this.input);
				}
				return BigDecimal.ZERO;
			}

			// Exact integer exponent path (covers 2**88, 10^500, 1.80876x10**24, 10^-5, etc.).
			if (cleanExp.scale() <= 0) {
				BigInteger expBig;
				try {
					expBig = cleanExp.toBigIntegerExact();
				} catch (ArithmeticException ex) {
					throw new IllegalArgumentException("Invalid exponent in coordinate: " + this.input, ex);
				}
				if (cleanBase.compareTo(BigDecimal.ONE) == 0) {
					return BigDecimal.ONE;
				}
				if (cleanBase.compareTo(BigDecimal.ONE.negate()) == 0) {
					return expBig.testBit(0) ? BigDecimal.ONE.negate() : BigDecimal.ONE;
				}

				if (expBig.abs().compareTo(BigInteger.valueOf(MAX_EXPONENT_MAGNITUDE * 4L)) > 0) {
					throw new IllegalArgumentException("Exponent exceeds limit in coordinate: " + this.input);
				}
				int expInt = expBig.intValueExact();
				double absBaseDouble = cleanBase.abs().doubleValue();
				double log10Base = Double.isFinite(absBaseDouble) && absBaseDouble > 0.0
					? Math.log10(absBaseDouble)
					: (cleanBase.precision() - cleanBase.scale());
				double estimatedDigits = Math.abs(expInt * log10Base);
				if (estimatedDigits > MAX_EXPONENT_MAGNITUDE) {
					throw new IllegalArgumentException(
						"Power result exceeds ±10^" + MAX_EXPONENT_MAGNITUDE + " limit: " + this.input
					);
				}

				int absExp = Math.abs(expInt);
				BigDecimal powered;
				if (cleanBase.scale() <= 0) {
					powered = cleanBase.pow(absExp);
				} else if ((long) cleanBase.scale() * absExp <= MAX_EXACT_FRACTIONAL_SCALE) {
					powered = cleanBase.pow(absExp);
				} else {
					powered = cleanBase.pow(absExp, EXPRESSION_MC);
				}
				BigDecimal result = expInt < 0 ? BigDecimal.ONE.divide(powered, EXPRESSION_MC) : powered;
				validateMagnitude(result, this.input);
				return BigMath.canonicalize(result);
			}

			// Fractional exponent fallback for finite positive bases (e.g. 2**0.5, 10^2.5).
			if (cleanBase.signum() < 0) {
				throw new IllegalArgumentException("Negative base with fractional exponent: " + this.input);
			}
			double dBase = cleanBase.doubleValue();
			double dExp = cleanExp.doubleValue();
			double approx = Math.pow(dBase, dExp);
			if (!Double.isFinite(approx)) {
				throw new IllegalArgumentException("Power overflow in coordinate: " + this.input);
			}
			BigDecimal result = BigMath.finiteDecimal(approx);
			validateMagnitude(result, this.input);
			return result;
		}

		private void checkDepth(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				throw new IllegalArgumentException("Expression nesting too deep: " + this.input);
			}
		}

		private static boolean isDigit(char c) {
			return c >= '0' && c <= '9';
		}
	}

	private static final class SparseExpressionParser {
		private static final int MAX_PLAIN_LITERAL_DIGITS = 80_000;

		private final String input;
		private int pos;

		private SparseExpressionParser(String input) {
			this.input = input;
		}

		private boolean hasRemaining() {
			return this.pos < this.input.length();
		}

		private char peek() {
			return this.input.charAt(this.pos);
		}

		private void skipWhitespace() {
			while (this.pos < this.input.length() && Character.isWhitespace(this.input.charAt(this.pos))) {
				this.pos++;
			}
		}

		private SparseBigDecimal parseExpr(int depth) {
			checkDepth(depth);
			SparseBigDecimal left = parseTerm(depth + 1);
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					break;
				}
				char op = peek();
				if (op == '+') {
					this.pos++;
					left = left.add(parseTerm(depth + 1));
				} else if (op == '-') {
					this.pos++;
					left = left.subtract(parseTerm(depth + 1));
				} else {
					break;
				}
			}
			return left;
		}

		private SparseBigDecimal parseTerm(int depth) {
			checkDepth(depth);
			SparseBigDecimal left = parseUnary(depth + 1);
			while (true) {
				skipWhitespace();
				if (!hasRemaining()) {
					break;
				}
				char op = peek();
				if (isMultiplyOp(op)) {
					this.pos++;
					SparseBigDecimal right = parseUnary(depth + 1);
					left = left.multiply(right);
				} else if (op == '/') {
					this.pos++;
					SparseBigDecimal right = parseUnary(depth + 1);
					left = left.divide(right);
				} else {
					break;
				}
			}
			return left;
		}

		private boolean isMultiplyOp(char c) {
			if (c == 'x' || c == 'X' || c == '×') {
				return true;
			}
			if (c == '*') {
				return this.pos + 1 >= this.input.length() || this.input.charAt(this.pos + 1) != '*';
			}
			return false;
		}

		private SparseBigDecimal parseUnary(int depth) {
			checkDepth(depth);
			skipWhitespace();
			if (!hasRemaining()) {
				throw new IllegalArgumentException("Unexpected end of coordinate expression: " + this.input);
			}
			char c = peek();
			if (c == '+') {
				this.pos++;
				return parseUnary(depth + 1);
			}
			if (c == '-') {
				this.pos++;
				return parseUnary(depth + 1).negate();
			}
			return parsePower(depth + 1);
		}

		private SparseBigDecimal parsePower(int depth) {
			checkDepth(depth);
			SparseBigDecimal base = parsePrimary(depth + 1);
			skipWhitespace();
			if (hasRemaining()) {
				if (peek() == '^') {
					this.pos++;
					SparseBigDecimal exponent = parseUnary(depth + 1);
					return base.pow(exponent);
				}
				if (peek() == '*' && this.pos + 1 < this.input.length() && this.input.charAt(this.pos + 1) == '*') {
					this.pos += 2;
					SparseBigDecimal exponent = parseUnary(depth + 1);
					return base.pow(exponent);
				}
			}
			return base;
		}

		private SparseBigDecimal parsePrimary(int depth) {
			checkDepth(depth);
			skipWhitespace();
			if (!hasRemaining()) {
				throw new IllegalArgumentException("Unexpected end of coordinate expression: " + this.input);
			}
			char c = peek();
			if (c == '(') {
				this.pos++;
				SparseBigDecimal inner = parseExpr(depth + 1);
				skipWhitespace();
				if (!hasRemaining() || peek() != ')') {
					throw new IllegalArgumentException("Unclosed '(' in coordinate: " + this.input);
				}
				this.pos++;
				return inner;
			}
			if (Character.isLetter(c)) {
				return parseNamedConstant();
			}
			return parseNumberLiteral();
		}

		private SparseBigDecimal parseNamedConstant() {
			String remaining = this.input.substring(this.pos);
			String upperRemaining = remaining.toUpperCase(Locale.ROOT);
			for (NamedConstant constant : NAMED_CONSTANTS) {
				String name = constant.upperName();
				if (!upperRemaining.startsWith(name)) {
					continue;
				}
				int endPos = this.pos + name.length();
				if (isValidConstantBoundary(endPos)) {
					this.pos = endPos;
					return SparseBigDecimal.of(constant.value());
				}
			}
			throw new IllegalArgumentException("Unknown coordinate constant in: " + this.input);
		}

		private boolean isValidConstantBoundary(int endPos) {
			if (endPos >= this.input.length()) {
				return true;
			}
			char next = this.input.charAt(endPos);
			if (Character.isWhitespace(next)
				|| next == '+' || next == '-' || next == '*' || next == '/' || next == '^' || next == '×' || next == ')') {
				return true;
			}
			if ((next == 'x' || next == 'X') && endPos + 1 < this.input.length()) {
				char afterX = this.input.charAt(endPos + 1);
				return isDigit(afterX) || afterX == '.' || afterX == '+' || afterX == '-' || afterX == '('
					|| startsWithKnownConstant(endPos + 1);
			}
			return false;
		}

		private boolean startsWithKnownConstant(int offset) {
			String upperTail = this.input.substring(offset).toUpperCase(Locale.ROOT);
			for (NamedConstant constant : NAMED_CONSTANTS) {
				if (upperTail.startsWith(constant.upperName())) {
					return true;
				}
			}
			return false;
		}

		private SparseBigDecimal parseNumberLiteral() {
			StringBuilder mantissa = new StringBuilder();
			boolean hasDigits = false;
			boolean lastWasDigit = false;
			while (hasRemaining()) {
				char c = peek();
				if (isDigit(c)) {
					mantissa.append(c);
					this.pos++;
					hasDigits = true;
					lastWasDigit = true;
				} else if (c == ',' && lastWasDigit
					&& this.pos + 1 < this.input.length()
					&& isDigit(this.input.charAt(this.pos + 1))) {
					this.pos++;
					lastWasDigit = false;
				} else {
					break;
				}
			}
			if (hasRemaining() && peek() == '.') {
				mantissa.append('.');
				this.pos++;
				while (hasRemaining() && isDigit(peek())) {
					mantissa.append(peek());
					this.pos++;
					hasDigits = true;
				}
			}
			if (!hasDigits) {
				throw new IllegalArgumentException("Invalid coordinate value: " + this.input);
			}
			if (mantissa.length() > MAX_PLAIN_LITERAL_DIGITS) {
				throw new IllegalArgumentException("Coordinate literal exceeds " + MAX_PLAIN_LITERAL_DIGITS + " digits");
			}

			long sciExp = 0L;
			boolean hasSciExp = false;
			if (hasRemaining() && (peek() == 'e' || peek() == 'E')) {
				hasSciExp = true;
				int expStart = this.pos + 1;
				this.pos++;
				if (hasRemaining() && (peek() == '+' || peek() == '-')) {
					this.pos++;
				}
				int digitsStart = this.pos;
				while (hasRemaining() && isDigit(peek())) {
					this.pos++;
				}
				if (this.pos == digitsStart) {
					throw new IllegalArgumentException("Missing exponent in coordinate: " + this.input);
				}
				String expStr = this.input.substring(expStart, this.pos);
				try {
					sciExp = Long.parseLong(expStr);
				} catch (NumberFormatException ex) {
					throw new IllegalArgumentException("Invalid exponent in coordinate: " + this.input, ex);
				}
			}

			String cleanMantissa = mantissa.toString();
			try {
				BigDecimal baseVal = new BigDecimal(cleanMantissa);
				if (!hasSciExp) {
					return SparseBigDecimal.of(baseVal);
				}
				if (Math.abs(sciExp) > MAX_PLAIN_LITERAL_DIGITS) {
					throw new IllegalArgumentException(
						"Scientific notation exponent " + sciExp + " exceeds dense limit ±" + MAX_PLAIN_LITERAL_DIGITS
					);
				}
				SparseBigDecimal scaleFactor = SparseBigDecimal.of(10L).pow(SparseBigDecimal.of(sciExp));
				return SparseBigDecimal.of(baseVal).multiply(scaleFactor);
			} catch (NumberFormatException ex) {
				throw new IllegalArgumentException("Invalid coordinate value: " + cleanMantissa, ex);
			}
		}

		private void checkDepth(int depth) {
			if (depth > MAX_NESTING_DEPTH) {
				throw new IllegalArgumentException("Expression nesting too deep: " + this.input);
			}
		}

		private static boolean isDigit(char c) {
			return c >= '0' && c <= '9';
		}
	}
}
