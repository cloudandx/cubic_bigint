package org.cloudandx.cubic_bigint.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.junit.jupiter.api.Test;

class BigCoordParserTest {
	@Test
	void parsesAbsoluteDecimalsScientificNotationAndRelativeTildeOffsets() {
		BigInteger huge = BigInteger.TEN.pow(100);
		BigVec3 anchor = BigVec3.of(huge, BigInteger.valueOf(64), huge.negate());

		BigVec3 parsed = BigCoordParser.parseVec3("~", "~-1000.5", "1e200", anchor);
		assertEquals(new BigDecimal(huge), parsed.x());
		assertEquals(new BigDecimal("-936.5"), parsed.y());
		assertEquals(new BigDecimal(BigInteger.TEN.pow(200)), parsed.z());

		BigVec3 shifted = BigCoordParser.parseVec3("~1e50", "~0.25", "~-1", anchor);
		assertEquals(new BigDecimal(huge.add(BigInteger.TEN.pow(50))), shifted.x());
		assertEquals(new BigDecimal("64.25"), shifted.y());
		assertEquals(new BigDecimal(huge.negate().subtract(BigInteger.ONE)), shifted.z());

		BigBlockPos block = BigCoordParser.parseBlockPos("-0.1", "64", "~5", BigBlockPos.of(0, 0, 10));
		assertEquals(BigBlockPos.of(-1, 64, 15), block);
	}

	@Test
	void parsesMultiplicationAndPowerExpressionsWithExactBigDecimalPrecision() {
		// Multiplication synonyms: x, X, ×, * and exponentiation synonyms: **, ^
		BigDecimal expectedFartherest = new BigDecimal("1808760000000000000000000");
		assertEquals(0, BigCoordParser.parseExpression("1.80876x10**24").compareTo(expectedFartherest));
		assertEquals(0, BigCoordParser.parseExpression("1.80876X10^24").compareTo(expectedFartherest));
		assertEquals(0, BigCoordParser.parseExpression("1.80876×10^24").compareTo(expectedFartherest));
		assertEquals(0, BigCoordParser.parseExpression("1.80876*10**24").compareTo(expectedFartherest));

		// Exact arbitrary-precision integer powers (2^88, 2^31 - 1, 10^500)
		BigDecimal twoTo88 = new BigDecimal(BigInteger.TWO.pow(88));
		assertEquals(0, BigCoordParser.parseExpression("2**88").compareTo(twoTo88));
		assertEquals(0, BigCoordParser.parseExpression("2^88").compareTo(twoTo88));
		assertEquals(0, BigCoordParser.parseExpression("2**31-1").compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("-2**31").compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("(-2)**3").compareTo(BigDecimal.valueOf(-8)));
		assertEquals(0, BigCoordParser.parseExpression("10**500").compareTo(new BigDecimal(BigInteger.TEN.pow(500))));

		// Right-associativity, parentheses, division, negative exponents, and relative expressions
		assertEquals(0, BigCoordParser.parseExpression("2**3**2").compareTo(BigDecimal.valueOf(512)));
		assertEquals(0, BigCoordParser.parseExpression("(2+3)x(4+6)").compareTo(BigDecimal.valueOf(50)));
		assertEquals(0, BigCoordParser.parseExpression("10**-3").compareTo(new BigDecimal("0.001")));
		assertEquals(0, BigCoordParser.parseExpression("10^-2").compareTo(new BigDecimal("0.01")));
		assertEquals(0, BigCoordParser.parseExpression("100/4").compareTo(BigDecimal.valueOf(25)));

		BigVec3 rel = BigCoordParser.parseVec3("~2**10", "~", "~-3x10^4", BigVec3.of(100, 64, 500));
		assertEquals(0, rel.x().compareTo(BigDecimal.valueOf(1124)));
		assertEquals(0, rel.y().compareTo(BigDecimal.valueOf(64)));
		assertEquals(0, rel.z().compareTo(BigDecimal.valueOf(-29500)));

		assertTrue(BigCoordParser.containsExpressionSyntax("2**88"));
		assertTrue(BigCoordParser.containsExpressionSyntax("1.8×10^24"));
		assertTrue(BigCoordParser.containsExpressionSyntax("Integer.MAX_VALUE"));
		assertFalse(BigCoordParser.containsExpressionSyntax("-12345.67"));
	}

	@Test
	void parsesNamedNumericLimitsAndCombinesThemWithExpressions() {
		assertEquals(0, BigCoordParser.parseExpression("Integer.MAX_VALUE").compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("integer.max_value").compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("INT_MAX").compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("Integer.MIN_VALUE").compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("Long.MAX_VALUE").compareTo(BigDecimal.valueOf(Long.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("LONG_MIN").compareTo(BigDecimal.valueOf(Long.MIN_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("Short.MAX_VALUE").compareTo(BigDecimal.valueOf(Short.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("Byte.MAX_VALUE").compareTo(BigDecimal.valueOf(Byte.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("Float.MAX_VALUE").compareTo(new BigDecimal(Float.toString(Float.MAX_VALUE))));
		assertEquals(0, BigCoordParser.parseExpression("Double.MAX_VALUE").compareTo(BigDecimal.valueOf(Double.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("DOUBLE_MAX").compareTo(BigDecimal.valueOf(Double.MAX_VALUE)));
		assertEquals(0, BigCoordParser.parseExpression("GOOGOL").compareTo(new BigDecimal(BigInteger.TEN.pow(100))));
		assertEquals(0, BigCoordParser.parseExpression("FARLANDS").compareTo(BigDecimal.valueOf(12_550_821L)));

		// Arithmetic combinations with constants (including 'x' adjacent to MAX_VALUE).
		assertEquals(0, BigCoordParser.parseExpression("Integer.MAX_VALUE+1").compareTo(BigDecimal.valueOf(2_147_483_648L)));
		assertEquals(0, BigCoordParser.parseExpression("Integer.MAX_VALUEx2").compareTo(BigDecimal.valueOf(4_294_967_294L)));
		assertEquals(0, BigCoordParser.parseExpression("2xInteger.MAX_VALUE").compareTo(BigDecimal.valueOf(4_294_967_294L)));
		assertEquals(0, BigCoordParser.parseExpression("INT_MAXxINT_MAX").compareTo(
			BigDecimal.valueOf(Integer.MAX_VALUE).multiply(BigDecimal.valueOf(Integer.MAX_VALUE))
		));
		assertEquals(0, BigCoordParser.parseExpression("Double.MAX_VALUE*10").compareTo(
			BigDecimal.valueOf(Double.MAX_VALUE).multiply(BigDecimal.TEN)
		));
		assertEquals(0, BigCoordParser.parseExpression("-Double.MAX_VALUE").compareTo(
			BigDecimal.valueOf(Double.MAX_VALUE).negate()
		));
		assertEquals(0, BigCoordParser.parseAxis("~Integer.MAX_VALUE", BigDecimal.TEN).compareTo(
			BigDecimal.valueOf(2_147_483_657L)
		));

		// Must not spuriously match prefix of player names or invalid identifiers.
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("PIzza"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("Explorer"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("INT_MAXfoo"));
	}

	@Test
	void scansSpacedOperatorExpressionsAndCommasAcrossBrigadierCoordinateTriples() {
		// Exact command pasted by the user: "2.354248971867 × 10^305 128 0"
		String pasted = "2.354248971867 × 10^305 128 0";
		int xEnd = BigCoordParser.scanCoordinateExpressionEnd(pasted, 0);
		assertEquals("2.354248971867 × 10^305", pasted.substring(0, xEnd));
		assertEquals(0, BigCoordParser.parseExpression(pasted.substring(0, xEnd)).compareTo(new BigDecimal("2.354248971867E305")));
		int yStart = xEnd + 1;
		int yEnd = BigCoordParser.scanCoordinateExpressionEnd(pasted, yStart);
		assertEquals("128", pasted.substring(yStart, yEnd));
		int zStart = yEnd + 1;
		int zEnd = BigCoordParser.scanCoordinateExpressionEnd(pasted, zStart);
		assertEquals("0", pasted.substring(zStart, zEnd));

		// ASCII 'x', '*', '/', '^', '**', spaced '+', '-', parentheses, and named constants.
		String spacedAscii = "2.354 x 10 ^ 305 Double.MAX_VALUE / 1000 (10 + 5) * 2";
		int e1 = BigCoordParser.scanCoordinateExpressionEnd(spacedAscii, 0);
		assertEquals("2.354 x 10 ^ 305", spacedAscii.substring(0, e1));
		assertEquals(0, BigCoordParser.parseExpression(spacedAscii.substring(0, e1)).compareTo(new BigDecimal("2.354E305")));
		int e2 = BigCoordParser.scanCoordinateExpressionEnd(spacedAscii, e1 + 1);
		assertEquals("Double.MAX_VALUE / 1000", spacedAscii.substring(e1 + 1, e2));
		assertTrue(BigCoordParser.parseExpression(spacedAscii.substring(e1 + 1, e2)).compareTo(BigDecimal.TEN.pow(304)) > 0);
		int e3 = BigCoordParser.scanCoordinateExpressionEnd(spacedAscii, e2 + 1);
		assertEquals("(10 + 5) * 2", spacedAscii.substring(e2 + 1, e3));
		assertEquals(0, BigCoordParser.parseExpression(spacedAscii.substring(e2 + 1, e3)).compareTo(BigDecimal.valueOf(30)));

		// INT_MAX ends with 'X' and MUST NOT swallow the following coordinate!
		String intMaxTriple = "INT_MAX 100 -50";
		int m1 = BigCoordParser.scanCoordinateExpressionEnd(intMaxTriple, 0);
		assertEquals("INT_MAX", intMaxTriple.substring(0, m1));
		int m2 = BigCoordParser.scanCoordinateExpressionEnd(intMaxTriple, m1 + 1);
		assertEquals("100", intMaxTriple.substring(m1 + 1, m2));
		int m3 = BigCoordParser.scanCoordinateExpressionEnd(intMaxTriple, m2 + 1);
		assertEquals("-50", intMaxTriple.substring(m2 + 1, m3));

		// Negative coordinates stay separate, whereas "2^31 - 1" joins cleanly.
		String negAndSub = "2^31 - 1 -50 -200";
		int n1 = BigCoordParser.scanCoordinateExpressionEnd(negAndSub, 0);
		assertEquals("2^31 - 1", negAndSub.substring(0, n1));
		assertEquals(0, BigCoordParser.parseExpression(negAndSub.substring(0, n1)).compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)));
		int n2 = BigCoordParser.scanCoordinateExpressionEnd(negAndSub, n1 + 1);
		assertEquals("-50", negAndSub.substring(n1 + 1, n2));

		// Comma-grouped integers (e.g. copy-pasted from tables) parse seamlessly.
		String withCommas = "36,028,797,018,963,968 100 0";
		int c1 = BigCoordParser.scanCoordinateExpressionEnd(withCommas, 0);
		assertEquals("36,028,797,018,963,968", withCommas.substring(0, c1));
		assertEquals(0, BigCoordParser.parseExpression(withCommas.substring(0, c1)).compareTo(BigDecimal.valueOf(1L << 55)));
		assertEquals(0, BigCoordParser.parseExpression("12,550,824.05").compareTo(new BigDecimal("12550824.05")));

		// Bare relative '~' followed by another coordinate must NOT swallow the next coordinate.
		String tildeCoords = "~ 100 ~-5";
		assertEquals(1, BigCoordParser.scanCoordinateExpressionEnd(tildeCoords, 1));
	}

	@Test
	void rejectsMalformedTokensDivisionByZeroAndExcessiveExponents() {
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseAxis("", BigDecimal.ZERO));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseAxis("abc", BigDecimal.ZERO));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseAxis("1e", BigDecimal.ZERO));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseAxis("1e999999", BigDecimal.ZERO));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseAxis("1e-999999", BigDecimal.ZERO));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("10**100000"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("10^99999"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("10*"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("2^"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("(2+3"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("10/0"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseExpression("0**-1"));
	}
}
