package org.cloudandx.cubic_bigint.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import org.junit.jupiter.api.Test;

class BigNumericArgumentParserTest {
	@Test
	void parsesDoubleExpressionsForWorldBorderAndStopsBeforeNextArgument() throws Exception {
		DoubleArgumentType borderSize = DoubleArgumentType.doubleArg(1.0D, Double.MAX_VALUE);

		StringReader powReader = new StringReader("2^33");
		assertEquals(8_589_934_592.0D, (Double) BigNumericArgumentParser.tryParseExpression(powReader, borderSize));
		assertEquals("", powReader.getRemaining());

		StringReader trailingTimeReader = new StringReader("2**33 10");
		assertEquals(8_589_934_592.0D, (Double) BigNumericArgumentParser.tryParseExpression(trailingTimeReader, borderSize));
		assertEquals(" 10", trailingTimeReader.getRemaining());

		StringReader spacedOpReader = new StringReader("2 ^ 33 10");
		assertEquals(8_589_934_592.0D, (Double) BigNumericArgumentParser.tryParseExpression(spacedOpReader, borderSize));
		assertEquals(" 10", spacedOpReader.getRemaining());

		StringReader multReader = new StringReader("2x10^9");
		assertEquals(2_000_000_000.0D, (Double) BigNumericArgumentParser.tryParseExpression(multReader, borderSize));

		StringReader maxDoubleReader = new StringReader("Double.MAX_VALUE");
		assertEquals(Double.MAX_VALUE, (Double) BigNumericArgumentParser.tryParseExpression(maxDoubleReader, borderSize));

		StringReader maxIntReader = new StringReader("Integer.MAX_VALUE");
		assertEquals((double) Integer.MAX_VALUE, (Double) BigNumericArgumentParser.tryParseExpression(maxIntReader, borderSize));

		StringReader parenReader = new StringReader("(2^10+24)*2");
		assertEquals(2096.0D, (Double) BigNumericArgumentParser.tryParseExpression(parenReader, borderSize));
	}

	@Test
	void enforcesDoubleBoundsAndResetsCursorOnError() {
		DoubleArgumentType borderSize = DoubleArgumentType.doubleArg(1.0D, Double.MAX_VALUE);

		StringReader overflowReader = new StringReader("2^2000");
		CommandSyntaxException high = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(overflowReader, borderSize)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.doubleTooHigh(), high.getType());
		assertEquals(0, overflowReader.getCursor());

		StringReader tooLowReader = new StringReader("-2^10");
		CommandSyntaxException low = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(tooLowReader, borderSize)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.doubleTooLow(), low.getType());
		assertEquals(0, tooLowReader.getCursor());
	}

	@Test
	void parsesFloatIntegerAndLongExpressionsWithBoundsValidation() throws Exception {
		FloatArgumentType floatArg = FloatArgumentType.floatArg(0.0F, Float.MAX_VALUE);
		StringReader floatReader = new StringReader("2^20");
		assertEquals(1_048_576.0F, (Float) BigNumericArgumentParser.tryParseExpression(floatReader, floatArg));
		assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(new StringReader("2^200"), floatArg)
		);

		IntegerArgumentType intArg = IntegerArgumentType.integer();
		assertEquals(1_073_741_824, (Integer) BigNumericArgumentParser.tryParseExpression(new StringReader("2^30"), intArg));
		assertEquals(
			Integer.MAX_VALUE,
			(Integer) BigNumericArgumentParser.tryParseExpression(new StringReader("2^31-1"), intArg)
		);
		assertEquals(
			Integer.MAX_VALUE,
			(Integer) BigNumericArgumentParser.tryParseExpression(new StringReader("Integer.MAX_VALUE"), intArg)
		);
		assertEquals(
			Integer.MIN_VALUE,
			(Integer) BigNumericArgumentParser.tryParseExpression(new StringReader("Integer.MIN_VALUE"), intArg)
		);

		CommandSyntaxException intTooHigh = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(new StringReader("2^31"), intArg)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooHigh(), intTooHigh.getType());

		CommandSyntaxException hugeIntTooHigh = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(new StringReader("2^200000"), intArg)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.integerTooHigh(), hugeIntTooHigh.getType());

		CommandSyntaxException fractionalInt = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(new StringReader("3/2"), intArg)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedInt(), fractionalInt.getType());

		LongArgumentType longArg = LongArgumentType.longArg();
		assertEquals(1L << 62, (Long) BigNumericArgumentParser.tryParseExpression(new StringReader("2^62"), longArg));
		assertEquals(
			Long.MAX_VALUE,
			(Long) BigNumericArgumentParser.tryParseExpression(new StringReader("Long.MAX_VALUE"), longArg)
		);
		assertEquals(
			Long.MIN_VALUE,
			(Long) BigNumericArgumentParser.tryParseExpression(new StringReader("Long.MIN_VALUE"), longArg)
		);
		CommandSyntaxException longTooHigh = assertThrows(
			CommandSyntaxException.class,
			() -> BigNumericArgumentParser.tryParseExpression(new StringReader("2^63"), longArg)
		);
		assertEquals(CommandSyntaxException.BUILT_IN_EXCEPTIONS.longTooHigh(), longTooHigh.getType());
	}

	@Test
	void leavesPlainLiteralsInvalidTokensAndNonNumericArgumentsUntouched() throws Exception {
		DoubleArgumentType doubleArg = DoubleArgumentType.doubleArg();

		StringReader plain = new StringReader("59999968");
		assertNull(BigNumericArgumentParser.tryParseExpression(plain, doubleArg));
		assertEquals(0, plain.getCursor());

		StringReader negativePlain = new StringReader("-123.5");
		assertNull(BigNumericArgumentParser.tryParseExpression(negativePlain, doubleArg));
		assertEquals(0, negativePlain.getCursor());

		StringReader invalid = new StringReader("not_an_expr");
		assertNull(BigNumericArgumentParser.tryParseExpression(invalid, doubleArg));
		assertEquals(0, invalid.getCursor());

		StringReader strReader = new StringReader("2^33");
		assertNull(BigNumericArgumentParser.tryParseExpression(strReader, StringArgumentType.word()));
		assertEquals(0, strReader.getCursor());

		StringReader boolReader = new StringReader("2^33");
		assertNull(BigNumericArgumentParser.tryParseExpression(boolReader, BoolArgumentType.bool()));
		assertEquals(0, boolReader.getCursor());
	}
}
