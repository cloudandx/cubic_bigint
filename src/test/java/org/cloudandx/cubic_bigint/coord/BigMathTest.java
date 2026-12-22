package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;

class BigMathTest {
	@Test
	void floorDivAndMod16HoldIdentityAcrossBoundariesAndExtremeValues() {
		BigInteger huge = BigInteger.TEN.pow(100);
		BigInteger[] samples = {
			BigInteger.valueOf(-33),
			BigInteger.valueOf(-32),
			BigInteger.valueOf(-17),
			BigInteger.valueOf(-16),
			BigInteger.valueOf(-15),
			BigInteger.valueOf(-1),
			BigInteger.ZERO,
			BigInteger.ONE,
			BigInteger.valueOf(15),
			BigInteger.valueOf(16),
			BigInteger.valueOf(17),
			BigInteger.valueOf(32),
			huge,
			huge.add(BigInteger.valueOf(15)),
			huge.negate(),
			huge.negate().subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(500).subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(500).negate().subtract(BigInteger.valueOf(7))
		};

		for (BigInteger value : samples) {
			BigInteger cube = BigMath.floorDiv16(value);
			int local = BigMath.floorMod16(value);
			assertTrue(local >= 0 && local < 16, "local must be in [0, 15] for " + value);
			assertEquals(value, BigMath.cubeToMinBlock(cube).add(BigInteger.valueOf(local)));
			assertEquals(BigMath.cubeToMinBlock(cube).add(BigInteger.valueOf(15)), BigMath.cubeToMaxBlock(cube));
		}

		assertEquals(BigInteger.valueOf(-1), BigMath.floorDiv16(BigInteger.valueOf(-1)));
		assertEquals(15, BigMath.floorMod16(BigInteger.valueOf(-1)));
		assertEquals(BigInteger.valueOf(-1), BigMath.floorDiv16(BigInteger.valueOf(-16)));
		assertEquals(0, BigMath.floorMod16(BigInteger.valueOf(-16)));
		assertEquals(BigInteger.valueOf(-2), BigMath.floorDiv16(BigInteger.valueOf(-17)));
		assertEquals(15, BigMath.floorMod16(BigInteger.valueOf(-17)));
	}

	@Test
	void localIndexPacksAndUnpacksAll4096Positions() {
		boolean[] seen = new boolean[BigMath.CUBE_VOLUME];
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					int index = BigMath.localIndex(x, y, z);
					assertFalse(seen[index]);
					seen[index] = true;
					assertEquals(x, BigMath.localX(index));
					assertEquals(y, BigMath.localY(index));
					assertEquals(z, BigMath.localZ(index));
				}
			}
		}

		assertThrows(IllegalArgumentException.class, () -> BigMath.localIndex(-1, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> BigMath.localIndex(0, 16, 0));
		assertThrows(IllegalArgumentException.class, () -> BigMath.localIndex(0, 0, 16));
		assertThrows(IllegalArgumentException.class, () -> BigMath.localX(-1));
		assertThrows(IllegalArgumentException.class, () -> BigMath.localY(4096));
	}

	@Test
	void floorAndCeilHandleNegativeFractionsAndHugeDecimals() {
		assertEquals(BigInteger.valueOf(-1), BigMath.floorToBigInt(new BigDecimal("-0.000001")));
		assertEquals(BigInteger.valueOf(-1), BigMath.floorToBigInt(new BigDecimal("-1.0")));
		assertEquals(BigInteger.ZERO, BigMath.ceilToBigInt(new BigDecimal("-0.000001")));
		assertEquals(BigInteger.ONE, BigMath.ceilToBigInt(new BigDecimal("0.000001")));

		BigInteger huge = BigInteger.TEN.pow(100);
		BigDecimal justBelowHuge = new BigDecimal(huge).subtract(new BigDecimal("0.0000000001"));
		assertEquals(huge.subtract(BigInteger.ONE), BigMath.floorToBigInt(justBelowHuge));
		assertEquals(huge, BigMath.ceilToBigInt(justBelowHuge));
	}

	@Test
	void canonicalizeNormalizesEquivalentDecimals() {
		assertEquals(BigDecimal.ZERO, BigMath.canonicalize(new BigDecimal("0.0000")));
		assertEquals(BigDecimal.ZERO, BigMath.canonicalize(new BigDecimal("-0.0")));

		BigDecimal a = BigMath.canonicalize(new BigDecimal("10.000"));
		BigDecimal b = BigMath.canonicalize(new BigDecimal("10"));
		BigDecimal c = BigMath.canonicalize(new BigDecimal("1E+1"));
		assertEquals(BigDecimal.TEN, a);
		assertEquals(a, b);
		assertEquals(b, c);
		assertEquals(a.hashCode(), c.hashCode());

		BigDecimal d = BigMath.canonicalize(new BigDecimal("1.500"));
		BigDecimal e = BigMath.canonicalize(new BigDecimal("1.5"));
		assertEquals(d, e);
		assertEquals(d.hashCode(), e.hashCode());
	}

	@Test
	void dividePreservesFullIntegerPrecisionAtHugeMagnitudes() {
		BigInteger threeHundredOnes = BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(3)).add(BigInteger.ONE);
		BigDecimal quotient = BigMath.divide(new BigDecimal(threeHundredOnes), BigDecimal.valueOf(3), 12);
		BigDecimal expected = new BigDecimal(BigInteger.TEN.pow(100)).add(new BigDecimal("0.333333333333"));
		assertEquals(0, expected.compareTo(quotient));

		assertThrows(ArithmeticException.class, () -> BigMath.divide(BigDecimal.ONE, BigDecimal.ZERO));
	}

	@Test
	void sqrtPreservesHugeIntegerRootsAndRejectsNegative() {
		assertEquals(BigDecimal.ZERO, BigMath.sqrt(BigDecimal.ZERO));
		assertEquals(0, new BigDecimal("2").compareTo(BigMath.sqrt(BigDecimal.valueOf(4))));

		BigInteger root = BigInteger.TEN.pow(100).add(BigInteger.valueOf(42));
		BigDecimal squared = new BigDecimal(root.multiply(root));
		assertEquals(0, new BigDecimal(root).compareTo(BigMath.sqrt(squared, 12)));

		assertThrows(ArithmeticException.class, () -> BigMath.sqrt(new BigDecimal("-1")));
	}

	@Test
	void finiteDecimalRejectsNonFiniteDoubles() {
		assertEquals(BigDecimal.ZERO, BigMath.finiteDecimal(-0.0));
		assertThrows(IllegalArgumentException.class, () -> BigMath.finiteDecimal(Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> BigMath.finiteDecimal(Double.POSITIVE_INFINITY));
		assertThrows(IllegalArgumentException.class, () -> BigMath.finiteDecimal(Double.NEGATIVE_INFINITY));
	}
}
