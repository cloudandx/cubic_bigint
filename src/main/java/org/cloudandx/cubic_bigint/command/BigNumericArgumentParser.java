package org.cloudandx.cubic_bigint.command;

import java.math.BigInteger;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.jspecify.annotations.Nullable;

/** Evaluates math expressions for Brigadier numeric arguments wrapped by BrigadierWrapperArgument. */
public final class BigNumericArgumentParser {
	private BigNumericArgumentParser() {
	}

	/** Tries to parse an expression matching original; returns null without advancing reader on plain or invalid tokens. */
	public static @Nullable Object tryParseExpression(StringReader reader, Object original)
		throws CommandSyntaxException {
		if (!(original instanceof DoubleArgumentType)
			&& !(original instanceof FloatArgumentType)
			&& !(original instanceof IntegerArgumentType)
			&& !(original instanceof LongArgumentType)) {
			return null;
		}
		if (!reader.canRead()) {
			return null;
		}

		int start = reader.getCursor();
		int end = BigCoordParser.scanCoordinateExpressionEnd(reader.getString(), start);
		if (end <= start) {
			return null;
		}
		String raw = reader.getString().substring(start, end);
		if (!BigCoordParser.containsExpressionSyntax(raw)) {
			return null;
		}

		SparseBigDecimal parsed;
		try {
			parsed = BigCoordParser.parseSparseExpression(raw);
		} catch (IllegalArgumentException ignored) {
			return null;
		}

		if (original instanceof DoubleArgumentType doubleArg) {
			return validateDouble(reader, start, end, parsed, doubleArg.getMinimum(), doubleArg.getMaximum());
		}
		if (original instanceof FloatArgumentType floatArg) {
			return validateFloat(reader, start, end, parsed, floatArg.getMinimum(), floatArg.getMaximum());
		}
		if (original instanceof IntegerArgumentType intArg) {
			return validateInteger(reader, start, end, parsed, intArg.getMinimum(), intArg.getMaximum());
		}
		if (original instanceof LongArgumentType longArg) {
			return validateLong(reader, start, end, parsed, longArg.getMinimum(), longArg.getMaximum());
		}
		return null;
	}

	private static Double validateDouble(
		StringReader reader,
		int start,
		int end,
		SparseBigDecimal parsed,
		double min,
		double max
	) throws CommandSyntaxException {
		double value = parsed.doubleValue();
		if (Double.isNaN(value)) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedDouble().createWithContext(reader);
		}
		if (value < min) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.doubleTooLow().createWithContext(reader, value, min);
		}
		if (value > max) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.doubleTooHigh().createWithContext(reader, value, max);
		}
		reader.setCursor(end);
		return value;
	}

	private static Float validateFloat(
		StringReader reader,
		int start,
		int end,
		SparseBigDecimal parsed,
		float min,
		float max
	) throws CommandSyntaxException {
		double asDouble = parsed.doubleValue();
		float value = (float) asDouble;
		if (Float.isNaN(value)) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedFloat().createWithContext(reader);
		}
		if (value < min) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.floatTooLow().createWithContext(reader, value, min);
		}
		if (value > max) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.floatTooHigh().createWithContext(reader, value, max);
		}
		reader.setCursor(end);
		return value;
	}

	private static Integer validateInteger(
		StringReader reader,
		int start,
		int end,
		SparseBigDecimal parsed,
		int min,
		int max
	) throws CommandSyntaxException {
		if (!parsed.isInteger()) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedInt().createWithContext(reader);
		}
		if (!parsed.fitsInBigDecimal()) {
			reader.setCursor(start);
			if (parsed.signum() < 0) {
				throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooLow().createWithContext(reader, Integer.MIN_VALUE, min);
			}
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooHigh().createWithContext(reader, Integer.MAX_VALUE, max);
		}
		BigInteger exact = parsed.toBigDecimal().toBigIntegerExact();
		BigInteger minBig = BigInteger.valueOf(min);
		BigInteger maxBig = BigInteger.valueOf(max);
		if (exact.compareTo(minBig) < 0) {
			reader.setCursor(start);
			int clamped = exact.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) < 0 ? Integer.MIN_VALUE : exact.intValue();
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooLow().createWithContext(reader, clamped, min);
		}
		if (exact.compareTo(maxBig) > 0) {
			reader.setCursor(start);
			int clamped = exact.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0 ? Integer.MAX_VALUE : exact.intValue();
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooHigh().createWithContext(reader, clamped, max);
		}
		reader.setCursor(end);
		return exact.intValueExact();
	}

	private static Long validateLong(
		StringReader reader,
		int start,
		int end,
		SparseBigDecimal parsed,
		long min,
		long max
	) throws CommandSyntaxException {
		if (!parsed.isInteger()) {
			reader.setCursor(start);
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedLong().createWithContext(reader);
		}
		if (!parsed.fitsInBigDecimal()) {
			reader.setCursor(start);
			if (parsed.signum() < 0) {
				throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.longTooLow().createWithContext(reader, Long.MIN_VALUE, min);
			}
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.longTooHigh().createWithContext(reader, Long.MAX_VALUE, max);
		}
		BigInteger exact = parsed.toBigDecimal().toBigIntegerExact();
		BigInteger minBig = BigInteger.valueOf(min);
		BigInteger maxBig = BigInteger.valueOf(max);
		if (exact.compareTo(minBig) < 0) {
			reader.setCursor(start);
			long clamped = exact.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0 ? Long.MIN_VALUE : exact.longValue();
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.longTooLow().createWithContext(reader, clamped, min);
		}
		if (exact.compareTo(maxBig) > 0) {
			reader.setCursor(start);
			long clamped = exact.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0 ? Long.MAX_VALUE : exact.longValue();
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.longTooHigh().createWithContext(reader, clamped, max);
		}
		reader.setCursor(end);
		return exact.longValueExact();
	}
}
