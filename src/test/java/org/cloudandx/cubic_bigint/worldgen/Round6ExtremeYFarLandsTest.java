package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseBigInt.ScaledDouble;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicPerlinOctaves;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Regression test suite for Round 6 extreme-Y and ultra-sparse Far Lands fixes:
 * {@link SparseBigInt#toScaledDouble()} / {@link SparseBigInt#lowBitsUnsigned(int)},
 * exact {@code New World (11)} ({@code 9.1762e48}) reproduction, pure Sky/Void Far Lands up to
 * {@code 2^(2^59)}, fast-path bit-exact parity, {@link FarLandsMode#OFF} extreme-coord safety,
 * positive & negative vertical-band floor probing, {@link BigOriginManager} exponent-safe volume
 * & single-point helpers, and live MC 26.4.1 / Sodium 0.9.4 ASM bytecode audits.
 */
class Round6ExtremeYFarLandsTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	// ---- 1. SparseBigInt.toScaledDouble() & lowBitsUnsigned(int) ----

	@Test
	void sparseBigIntToScaledDoubleAndLowBitsUnsignedAreExactUpToTwoPowTwoPow59() {
		// Zero & small signed values
		assertEquals(ScaledDouble.ZERO, SparseBigInt.ZERO.toScaledDouble());
		assertEquals(BigInteger.ZERO, SparseBigInt.ZERO.lowBitsUnsigned(64));

		ScaledDouble sdPos42 = SparseBigInt.of(42L).toScaledDouble();
		assertEquals(42.0, sdPos42.toDouble(), 0.0);
		assertTrue(sdPos42.mantissa() >= 1.0 && sdPos42.mantissa() < 2.0);
		assertEquals(BigInteger.valueOf(42L), SparseBigInt.of(42L).lowBitsUnsigned(16));

		ScaledDouble sdNeg42 = SparseBigInt.of(-42L).toScaledDouble();
		assertEquals(-42.0, sdNeg42.toDouble(), 0.0);
		assertTrue(sdNeg42.mantissa() <= -1.0 && sdNeg42.mantissa() > -2.0);

		// Two's-complement negative wrap: -1 mod 2^k == 2^k - 1, -3 mod 2^8 == 253
		assertEquals(BigInteger.ONE.shiftLeft(16).subtract(BigInteger.ONE), SparseBigInt.of(-1L).lowBitsUnsigned(16));
		assertEquals(BigInteger.valueOf(253L), SparseBigInt.of(-3L).lowBitsUnsigned(8));
		assertEquals(BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE), SparseBigInt.of(-1L).lowBitsUnsigned(128));

		// 2^2000 - 1 (dense BigInteger beyond Double.MAX_VALUE)
		BigInteger twoPow2000Minus1 = BigInteger.ONE.shiftLeft(2000).subtract(BigInteger.ONE);
		SparseBigInt sp2000 = SparseBigInt.of(twoPow2000Minus1);
		ScaledDouble sd2000 = sp2000.toScaledDouble();
		assertEquals(ScaledDouble.fromBigInteger(twoPow2000Minus1), sd2000);
		assertEquals(2000L, sd2000.exp2(), "2^2000 - 1 rounds to 1.0 * 2^2000 in 53-bit IEEE mantissa");
		assertEquals(1.0, sd2000.mantissa(), 1.0e-15);
		assertEquals(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE), sp2000.lowBitsUnsigned(64));

		// ±2^2,147,483,647 (Integer.MAX_VALUE shift)
		SparseBigInt twoPowIntMax = SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE);
		ScaledDouble sdPosIntMax = twoPowIntMax.toScaledDouble();
		assertEquals(1.0, sdPosIntMax.mantissa(), 0.0);
		assertEquals((long) Integer.MAX_VALUE, sdPosIntMax.exp2());
		assertEquals(BigInteger.ZERO, twoPowIntMax.lowBitsUnsigned(1024));

		ScaledDouble sdNegIntMax = twoPowIntMax.negate().toScaledDouble();
		assertEquals(-1.0, sdNegIntMax.mantissa(), 0.0);
		assertEquals((long) Integer.MAX_VALUE, sdNegIntMax.exp2());
		assertEquals(BigInteger.ZERO, twoPowIntMax.negate().lowBitsUnsigned(1024));

		// -2^2,147,483,647 - 1 -> low 64 bits are all 1s (2^64 - 1)
		SparseBigInt negIntMaxMinus1 = twoPowIntMax.negate().subtract(SparseBigInt.ONE);
		assertEquals(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE), negIntMaxMinus1.lowBitsUnsigned(64));

		// Ultra-sparse 2^(2^59)
		long exp59 = 1L << 59;
		SparseBigInt twoPowTwoPow59 = SparseBigInt.ONE.shiftLeft(exp59);
		ScaledDouble sd59 = twoPowTwoPow59.toScaledDouble();
		assertEquals(1.0, sd59.mantissa(), 0.0);
		assertEquals(exp59, sd59.exp2());
		assertEquals(BigInteger.ZERO, twoPowTwoPow59.lowBitsUnsigned(512));
		assertEquals(BigInteger.valueOf(7L), twoPowTwoPow59.add(7L).lowBitsUnsigned(64));
	}

	// ---- 2. Exact User Save Reproduction (New World (11): X = 9.1762e48) ----

	@Test
	void exactNewWorld11ExtremeFringeAndExtremeYProducesNaturalDoubleOverflow() {
		CustomCubicSettings settings = CustomCubicSettings.classicCubicPreset();
		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, settings);
		double[] bBase = filled(25, 0.125);
		double[] bVar = filled(25, 0.05);

		BigInteger xFringe = new BigInteger("9176200000000000000000000000000000000000000000000"); // 9.1762e48
		BigInteger y100M = BigInteger.valueOf(100_000_000L);

		// Below Double.MAX_VALUE at X = 9.1762e48, native IEEE-754 double naturally overflows into Fringe Lands (Inf/NaN).
		double[] surfaceGrid = sampler.sampleLatticeRegion(
			xFringe, BigInteger.valueOf(180L), BigInteger.ZERO, 5, 33, 5, bBase, bVar
		);
		boolean sawNonFinite = false;
		for (double d : surfaceGrid) {
			if (!Double.isFinite(d)) {
				sawNonFinite = true;
				break;
			}
		}
		assertTrue(sawNonFinite, "Expected natural Double.MAX_VALUE Fringe Lands overflow at (9.1762e48, 180, 0)");

		// Pure Sky Far Lands at (0, 100_000_000, 0) remains finite patterned solid + air.
		double[] highYGrid = sampler.sampleLatticeRegion(
			BigInteger.ZERO, y100M, BigInteger.ZERO, 5, 33, 5, bBase, bVar
		);
		assertFiniteSolidAndAir(highYGrid, "(0, 100_000_000, 0)");
	}

	// ---- 3. Pure Sky & Void Far Lands Across All Extreme Heights ----

	@Test
	void pureSkyAndVoidFarLandsStayFiniteAndPatternedAcrossAllExtremeHeightsAndModes() {
		double[] bBase = filled(25, 0.125);
		double[] bVar = filled(25, 0.05);

		SparseBigInt[] extremeHeights = {
			SparseBigInt.of(25_101_700L),
			SparseBigInt.of(-25_101_700L),
			SparseBigInt.of(1_000_000_000_000L),
			SparseBigInt.of(-1_000_000_000_000L),
			SparseBigInt.of(BigInteger.TEN.pow(40)),
			SparseBigInt.of(BigInteger.TEN.pow(40).negate()),
			SparseBigInt.of(BigInteger.TEN.pow(400)),
			SparseBigInt.of(BigInteger.TEN.pow(400).negate()),
			SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE),
			SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE).negate(),
			SparseBigInt.ONE.shiftLeft(1L << 59),
			SparseBigInt.ONE.shiftLeft(1L << 59).negate()
		};

		// BETA_1_7_3 and BETA_1_8: patterned solid + air Sky/Void Far Lands at every extreme height!
		for (FarLandsMode mode : new FarLandsMode[]{ FarLandsMode.BETA_1_7_3, FarLandsMode.BETA_1_8 }) {
			CustomCubicSettings settings = CustomCubicSettings.classicCubicPreset();
			settings.farLandsMode = mode;
			CubicTerrainSampler sampler = new CubicTerrainSampler(42L, settings);

			for (SparseBigInt y : extremeHeights) {
				double[] grid = sampler.sampleLatticeRegion(
					SparseBigInt.ZERO, y, SparseBigInt.ZERO, 5, 33, 5, bBase, bVar
				);
				assertFiniteSolidAndAir(grid, mode + " Y_bits=" + y.bitLength() + " sign=" + y.signum());
			}
		}

		// RELEASE_1_18_2: clean sky/underground at Y = ±1e20 (below 64-bit 3.09e26), and finite Far Lands at ±1e49, ±1e400, ±2^IntMax.
		CustomCubicSettings relSettings = CustomCubicSettings.classicCubicPreset();
		relSettings.farLandsMode = FarLandsMode.RELEASE_1_18_2;
		CubicTerrainSampler relSampler = new CubicTerrainSampler(42L, relSettings);

		double[] skyAt1e20 = relSampler.sampleLatticeRegion(
			SparseBigInt.ZERO, SparseBigInt.of(BigInteger.TEN.pow(20)), SparseBigInt.ZERO, 5, 9, 5, bBase, bVar
		);
		for (double d : skyAt1e20) {
			assertTrue(Double.isFinite(d) && d < 0.0, "RELEASE_1_18_2 at Y=+1e20 must be pure sky (<0), got " + d);
		}
		double[] deepAtNeg1e20 = relSampler.sampleLatticeRegion(
			SparseBigInt.ZERO, SparseBigInt.of(BigInteger.TEN.pow(20).negate()), SparseBigInt.ZERO, 5, 9, 5, bBase, bVar
		);
		for (double d : deepAtNeg1e20) {
			assertTrue(Double.isFinite(d) && d > 0.0, "RELEASE_1_18_2 at Y=-1e20 must be solid underground (>0), got " + d);
		}

		for (SparseBigInt y : new SparseBigInt[]{
			SparseBigInt.of(BigInteger.TEN.pow(40)),
			SparseBigInt.of(BigInteger.TEN.pow(40).negate()),
			SparseBigInt.of(BigInteger.TEN.pow(400)),
			SparseBigInt.of(BigInteger.TEN.pow(400).negate()),
			SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE),
			SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE).negate()
		}) {
			double[] grid = relSampler.sampleLatticeRegion(
				SparseBigInt.ZERO, y, SparseBigInt.ZERO, 5, 33, 5, bBase, bVar
			);
			assertFiniteSolidAndAir(grid, "RELEASE_1_18_2 Y_bits=" + y.bitLength() + " sign=" + y.signum());
		}
	}

	// ---- 4. Authentic Fast-Path Preservation & BigInteger vs SparseBigInt Bit-Exact Parity ----

	@Test
	void fastPathBigIntegerVsSparseBigIntAndPopulateVsSampleAreBitExact() {
		CubicPerlinOctaves oct = new CubicPerlinOctaves(12345L, 16);
		double freqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);
		double freqY = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);

		BigInteger[][] coords = {
			{ BigInteger.ZERO, BigInteger.valueOf(64L), BigInteger.ZERO },
			{ BigInteger.valueOf(12_550_824L), BigInteger.valueOf(64L), BigInteger.ZERO },
			{ BigInteger.valueOf(1_004_065_920L), BigInteger.valueOf(64L), BigInteger.ZERO },
			{ BigInteger.ZERO, BigInteger.valueOf(25_101_648L), BigInteger.ZERO },
			{ BigInteger.ZERO, BigInteger.valueOf(-25_101_648L), BigInteger.ZERO }
		};

		for (FarLandsMode mode : FarLandsMode.values()) {
			for (BigInteger[] c : coords) {
				double[] bigGrid3 = new double[3 * 5 * 3];
				double[] sparseGrid3 = new double[3 * 5 * 3];
				oct.populateNoiseArray3D(
					bigGrid3, c[0], c[1], c[2], 4, 8, 4, 3, 5, 3, freqXZ, freqY, freqXZ, mode
				);
				oct.populateNoiseArray3D(
					sparseGrid3, SparseBigInt.of(c[0]), SparseBigInt.of(c[1]), SparseBigInt.of(c[2]),
					4, 8, 4, 3, 5, 3, freqXZ, freqY, freqXZ, mode
				);
				for (int i = 0; i < bigGrid3.length; i++) {
					assertEquals(
						Double.doubleToRawLongBits(bigGrid3[i]),
						Double.doubleToRawLongBits(sparseGrid3[i]),
						"0-ULP mismatch between BigInteger and SparseBigInt populateNoiseArray3D (" + mode + ")"
					);
				}

				// Compare origin sample against sample3D BigInteger and SparseBigInt overloads
				double sampleBig = oct.sample3D(c[0], c[1], c[2], freqXZ, freqY, freqXZ, mode);
				double sampleSparse = oct.sample3D(
					SparseBigInt.of(c[0]), SparseBigInt.of(c[1]), SparseBigInt.of(c[2]),
					freqXZ, freqY, freqXZ, mode
				);
				assertEquals(Double.doubleToRawLongBits(sampleBig), Double.doubleToRawLongBits(sampleSparse),
					"0-ULP mismatch between BigInteger and SparseBigInt sample3D");
				assertEquals(sampleBig, bigGrid3[0], 1.0e-12,
					"populateNoiseArray3D[0] must match sample3D (" + mode + ")");

				// 2D depth parity
				double[] bigGrid2 = new double[3 * 3];
				double[] sparseGrid2 = new double[3 * 3];
				oct.populateNoiseArray2D(bigGrid2, c[0], c[2], 4, 4, 3, 3, freqXZ, freqXZ, mode);
				oct.populateNoiseArray2D(sparseGrid2, SparseBigInt.of(c[0]), SparseBigInt.of(c[2]), 4, 4, 3, 3, freqXZ, freqXZ, mode);
				for (int i = 0; i < bigGrid2.length; i++) {
					assertEquals(
						Double.doubleToRawLongBits(bigGrid2[i]),
						Double.doubleToRawLongBits(sparseGrid2[i]),
						"0-ULP mismatch between BigInteger and SparseBigInt populateNoiseArray2D"
					);
				}
				double s2Big = oct.sample2D(c[0], c[2], freqXZ, freqXZ, mode);
				double s2Sparse = oct.sample2D(SparseBigInt.of(c[0]), SparseBigInt.of(c[2]), freqXZ, freqXZ, mode);
				assertEquals(Double.doubleToRawLongBits(s2Big), Double.doubleToRawLongBits(s2Sparse));
				assertEquals(s2Big, bigGrid2[0], 1.0e-12);
			}
		}
	}

	// ---- 5. FarLandsMode.OFF at Extreme Y & Ultra-Sparse Coordinates ----

	@Test
	void farLandsOffProducesCleanSkyUndergroundAndBoundedHorizontalNoiseAtUltraSparseCoords() {
		CustomCubicSettings offSettings = CustomCubicSettings.classicCubicPreset();
		offSettings.farLandsMode = FarLandsMode.OFF;
		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, offSettings);
		double[] bBase = filled(25, 0.125);
		double[] bVar = filled(25, 0.05);

		SparseBigInt pos10e400 = SparseBigInt.of(BigInteger.TEN.pow(400));
		SparseBigInt neg10e400 = pos10e400.negate();
		SparseBigInt posIntMax = SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE);
		SparseBigInt negIntMax = posIntMax.negate();

		// Positive extreme Y -> pure sky (<= 0, no fake solid blocks, no NaN)
		for (SparseBigInt highY : new SparseBigInt[]{ pos10e400, posIntMax }) {
			double[] grid = sampler.sampleLatticeRegion(SparseBigInt.ZERO, highY, SparseBigInt.ZERO, 5, 9, 5, bBase, bVar);
			for (double d : grid) {
				assertFalse(Double.isNaN(d), "OFF mode high sky must never produce NaN");
				assertTrue(d <= 0.0, "OFF mode at extreme +Y must stay pure sky (<= 0), got " + d);
			}
		}

		// Negative extreme Y -> solid underground (> 0, no NaN)
		for (SparseBigInt deepY : new SparseBigInt[]{ neg10e400, negIntMax }) {
			double[] grid = sampler.sampleLatticeRegion(SparseBigInt.ZERO, deepY, SparseBigInt.ZERO, 5, 9, 5, bBase, bVar);
			for (double d : grid) {
				assertFalse(Double.isNaN(d), "OFF mode deep underground must never produce NaN");
				assertTrue(d > 0.0, "OFF mode at extreme -Y must stay solid underground (> 0), got " + d);
			}
		}

		// Horizontal extreme X = ±2^2,147,483,647 at Y=64 -> strictly bounded finite Perlin noise & normal terrain
		CubicPerlinOctaves oct = new CubicPerlinOctaves(42L, 16);
		double freqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);
		for (SparseBigInt hx : new SparseBigInt[]{ posIntMax, negIntMax, posIntMax.add(12345L), negIntMax.subtract(77L) }) {
			double n = oct.sample3D(hx, SparseBigInt.of(64L), SparseBigInt.ZERO, freqXZ, freqXZ, freqXZ, FarLandsMode.OFF);
			assertTrue(Double.isFinite(n) && Math.abs(n) < 100_000.0,
				"OFF mode horizontal noise at ±2^IntMax must be bounded & finite, got " + n);
			double mod = BigOriginManager.exactMod256(hx, freqXZ);
			assertTrue(Double.isFinite(mod) && mod >= 0.0 && mod < 256.0,
				"exactMod256 must stay in [0, 256), got " + mod);
		}
		// Subnormal and large power-of-two scale edge cases on exactMod256
		double subMod = BigOriginManager.exactMod256(posIntMax.add(1L), Double.MIN_VALUE);
		assertTrue(Double.isFinite(subMod) && subMod >= 0.0 && subMod < 256.0);
		assertEquals(0.0, BigOriginManager.exactMod256(posIntMax.add(3L), 256.0), 0.0);
	}

	// ---- 6. Positive & Negative Vertical Band Below-Floor Probing + Sparse Origin ----

	@Test
	void probeExtraBelowMinLocalYWorksForZeroPositiveNegativeAndSparseOrigins() {
		CustomCubicSettings classic = CustomCubicSettings.classicCubicPreset();
		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, classic);
		double[] bBase = filled(25, 0.125);
		double[] bVar = filled(25, 0.05);

		// 1. ZERO origin -> stays at vanilla floor -64
		assertEquals(-64, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			sampler, SparseBigInt.ZERO, SparseBigInt.ZERO, SparseBigInt.ZERO,
			-64, BigOriginAnchor.ZERO, bBase, bVar
		));

		// 2. Positive vertical band inside Sky Far Lands (Y = 25,101,824 -> originChunkY > 0) -> expands to -192
		BigOriginAnchor skyBand = BigOriginAnchor.ofChunkOrigin(
			BigInteger.ZERO, BigInteger.valueOf(25_101_824L >> 4), BigInteger.ZERO
		);
		assertTrue(skyBand.sparseOriginChunkY().signum() > 0);
		assertEquals(-192, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			sampler, skyBand.sparseOriginBlockX(), skyBand.sparseOriginBlockY(), skyBand.sparseOriginBlockZ(),
			-64, skyBand, bBase, bVar
		), "Positive Sky Far Lands vertical band must probe and extend below minLocalY=-64 to -192");

		// 3. Negative vertical band inside Void Far Lands (Y = -25,101,824 -> originChunkY < 0) -> expands to -192
		BigOriginAnchor voidBand = BigOriginAnchor.ofChunkOrigin(
			BigInteger.ZERO, BigInteger.valueOf((-25_101_824L) >> 4), BigInteger.ZERO
		);
		assertTrue(voidBand.sparseOriginChunkY().signum() < 0);
		assertEquals(-192, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			sampler, voidBand.sparseOriginBlockX(), voidBand.sparseOriginBlockY(), voidBand.sparseOriginBlockZ(),
			-64, voidBand, bBase, bVar
		), "Negative Void Far Lands vertical band must probe and extend below minLocalY=-64 to -192");

		// 4. Ultra-sparse +2^2,147,483,647 and -2^2,147,483,647 (isSparseOnly() == true): never throws, extends both ways
		SparseBigInt sparseChunkPos = SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE - 4);
		BigOriginAnchor sparsePosOrigin = BigOriginAnchor.ofSparseChunkOrigin(SparseBigInt.ZERO, sparseChunkPos, SparseBigInt.ZERO);
		BigOriginAnchor sparseNegOrigin = BigOriginAnchor.ofSparseChunkOrigin(SparseBigInt.ZERO, sparseChunkPos.negate(), SparseBigInt.ZERO);
		assertTrue(sparsePosOrigin.isSparseOnly());
		assertTrue(sparseNegOrigin.isSparseOnly());

		assertEquals(-192, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			sampler, sparsePosOrigin.sparseOriginBlockX(), sparsePosOrigin.sparseOriginBlockY(), sparsePosOrigin.sparseOriginBlockZ(),
			-64, sparsePosOrigin, bBase, bVar
		));
		assertEquals(447, CustomCubicChunkGenerator.probeExtraAboveMaxLocalY(
			sampler, sparsePosOrigin.sparseOriginBlockX(), sparsePosOrigin.sparseOriginBlockY(), sparsePosOrigin.sparseOriginBlockZ(),
			319, bBase, bVar
		));
		assertEquals(-192, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			sampler, sparseNegOrigin.sparseOriginBlockX(), sparseNegOrigin.sparseOriginBlockY(), sparseNegOrigin.sparseOriginBlockZ(),
			-64, sparseNegOrigin, bBase, bVar
		));
		assertEquals(447, CustomCubicChunkGenerator.probeExtraAboveMaxLocalY(
			sampler, sparseNegOrigin.sparseOriginBlockX(), sparseNegOrigin.sparseOriginBlockY(), sparseNegOrigin.sparseOriginBlockZ(),
			319, bBase, bVar
		));
	}

	// ---- 7. Modern NoiseRouter (BigOriginManager Exponent-Safe Volume & Single-Point Helpers) ----

	@Test
	void bigOriginManagerExponentSafeVolumeAndSinglePointHelpersPreserveOctaveRatiosWithZeroNaN() {
		DensityVolume vol = new DensityVolume(5, 17, 5, 0, 0, 0);

		// Fast path stays false for ZERO and classic X=12,550,824, true for extreme Y=30M, 1e49, 10^400, 2^IntMax.
		assertFalse(BigOriginManager.needsExtremeVolumePath(BigOriginAnchor.ZERO, vol, 0.25, 0.25, FarLandsMode.BETA_1_7_3));
		BigOriginAnchor origin30M = BigOriginAnchor.ofChunkOrigin(BigInteger.ZERO, BigInteger.valueOf(30_000_000L >> 4), BigInteger.ZERO);
		assertTrue(BigOriginManager.needsExtremeVolumePath(origin30M, vol, 171.103, 85.5515, FarLandsMode.BETA_1_7_3));

		SparseBigInt[] testYs = {
			SparseBigInt.of(30_000_000L),
			SparseBigInt.of(BigInteger.TEN.pow(49)),
			SparseBigInt.of(BigInteger.TEN.pow(400)),
			SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE),
			SparseBigInt.ONE.shiftLeft(1L << 58)
		};

		for (SparseBigInt yBlocks : testYs) {
			SparseBigInt yChunks = yBlocks.shiftRight(4);
			BigOriginAnchor origin = BigOriginAnchor.ofSparseChunkOrigin(SparseBigInt.ZERO, yChunks, SparseBigInt.ZERO);
			assertTrue(BigOriginManager.needsExtremeVolumePath(origin, vol, 171.103, 85.5515, FarLandsMode.BETA_1_7_3));

			long axisShift = BigOriginManager.computeAxisExpShift(origin, FarLandsMode.BETA_1_7_3);
			long refExp = BigOriginManager.computeOriginRefExp(origin, FarLandsMode.BETA_1_7_3, axisShift);
			assertTrue(refExp > 0L, "Expected positive originRefExp at bits=" + yBlocks.bitLength());

			// Evaluate two consecutive octaves (freq=1.0 amp=1.0 vs freq=0.5 amp=2.0):
			// At huge Y, fade(Y) ~ Y^5 and grad ~ Y -> sample ~ Y^6; halving freq scales Y^6 by 2^-6 = 1/64,
			// doubling amp gives exact 2^-5 = 1/32 ratio between consecutive octaves!
			BigOriginManager.ScaledAxisState ax0 = BigOriginManager.evaluateScaledAxis(
				SparseBigInt.ZERO, 3, 1.0, 0.37, FarLandsMode.BETA_1_7_3, false, axisShift
			);
			BigOriginManager.ScaledAxisState az0 = BigOriginManager.evaluateScaledAxis(
				SparseBigInt.ZERO, 5, 1.0, 0.71, FarLandsMode.BETA_1_7_3, false, axisShift
			);
			BigOriginManager.ScaledAxisState ayOct0 = BigOriginManager.evaluateScaledAxis(
				origin.sparseOriginBlockY(), 12, 1.0, 0.19, FarLandsMode.BETA_1_7_3, true, axisShift
			);
			BigOriginManager.ScaledAxisState ayOct1 = BigOriginManager.evaluateScaledAxis(
				origin.sparseOriginBlockY(), 12, 0.5, 0.19, FarLandsMode.BETA_1_7_3, true, axisShift
			);

			ScaledDouble v0 = evalTestCornerLerp(ax0, ayOct0, az0);
			ScaledDouble v1 = evalTestCornerLerp(ax0, ayOct1, az0);
			float f0 = BigOriginManager.scaleVolumeNoiseToFloat(v0, 1.0F, refExp);
			float f1 = BigOriginManager.scaleVolumeNoiseToFloat(v1, 2.0F, refExp);
			assertTrue(Float.isFinite(f0) && f0 != 0.0F, "Expected finite non-zero float for octave 0 at bits=" + yBlocks.bitLength() + ", got " + f0);
			assertTrue(Float.isFinite(f1) && f1 != 0.0F, "Expected finite non-zero float for octave 1 at bits=" + yBlocks.bitLength() + ", got " + f1);

			// For large Y (bitLength >= 40, where offset & localBlock are negligible), octave ratio must stay 32.0x!
			if (yBlocks.bitLength() >= 40L) {
				double ratio = (double) f0 / (double) f1;
				assertEquals(32.0, ratio, 0.01,
					"Octave ratio must be preserved at 32.0x without float saturation at bits=" + yBlocks.bitLength());
			}

			// Verify zero octave inversion: whenever dominant octave has exp2 > 75, a tiny exp2=75 octave must NEVER exceed it!
			if (v0.exp2() > 75L) {
				float lowOct = BigOriginManager.scaleVolumeNoiseToFloat(new ScaledDouble(1.5, 75L), 1.0F, refExp);
				assertTrue(Math.abs(lowOct) < Math.abs(f0),
					"Lower-magnitude octave (exp2=75) must never invert above dominant octave at bits=" + yBlocks.bitLength());
			}

			// Verify computeStackVolumeRefExp stays proportional to actual fractional overflow (not raw origin block).
			long stackRef = BigOriginManager.computeStackVolumeRefExp(origin, vol, 171.103, 85.5515, FarLandsMode.BETA_1_7_3);
			assertTrue(stackRef > 0L, "Expected positive stackRefExp at bits=" + yBlocks.bitLength());

			// Single-point safe coordinate & OriginShiftedNoise fallback must always be finite!
			double safeY = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockY(), 12.5, 0.0125, FarLandsMode.BETA_1_7_3, true);
			assertTrue(Double.isFinite(safeY) && safeY >= 0.0 && safeY < 256.0);

			PerlinNoise raw = new PerlinNoise(new LegacyRandomSource(42L));
			OriginShiftedNoise shifted = new OriginShiftedNoise(raw, () -> origin);
			float pt = shifted.get(3.0, 12.0, 5.0);
			assertTrue(Float.isFinite(pt), "OriginShiftedNoise.get must return finite float at bits=" + yBlocks.bitLength());
			DensityBuffer buf = DensityBuffer.createUnpooled(vol.size());
			buf.fill(0.0F);
			shifted.addToVolume(buf, vol, 0.0125, 0.0125, 1.0F);
			for (int i = 0; i < vol.size(); i++) {
				assertTrue(Float.isFinite(buf.get(i)), "OriginShiftedNoise.addToVolume must produce finite floats");
			}
		}
	}

	// ---- 8. Live MC 26.4.1 & Sodium 0.9.4+mc26.4 ASM Bytecode Audit ----

	@Test
	void round6MixinsAndReferencedMembersMatchLiveMinecraft264AndSodium094Bytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		List<String> failures = new ArrayList<>();

		// Audit common world mixins against MC 26.4.1
		auditMixinsFromConfig(
			cl, "cubic_bigint.mixins.json", "mixins",
			List.of("world.PerlinNoiseMixin", "world.SmearedPerlinNoiseMixin", "world.NoiseFunctionSamplerMixin"),
			failures
		);
		// Audit Sodium RenderSectionManagerMixin against Sodium 0.9.4+mc26.4
		auditMixinsFromConfig(
			cl, "cubic_bigint.compat.sodium.mixins.json", "client",
			List.of("RenderSectionManagerMixin"),
			failures
		);

		// Verify exact live helper method descriptors referenced by Round 6 code.
		assertMethodExists(cl, "net/minecraft/world/level/levelgen/synth/SmearedPerlinNoise", "computeFudgeY", "(DD)D", failures);
		assertMethodExists(cl, "net/minecraft/world/level/levelgen/synth/GradientNoise$Gradient", "dot", "(DDD)D", failures);
		assertMethodExists(cl, "net/caffeinemc/mods/sodium/client/render/chunk/storage/SectionStorage", "getConsistent",
			"(J)Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;", failures);
		assertMethodExists(cl, "net/caffeinemc/mods/sodium/client/render/chunk/RenderSection", "isBuilt", "()Z", failures);
		assertMethodExists(cl, "net/caffeinemc/mods/sodium/client/render/chunk/tree/RemovableMultiForest", "add",
			"(Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;)V", failures);

		assertTrue(failures.isEmpty(), "Round 6 bytecode audit failures:\n" + String.join("\n", failures));
	}

	// ---- Helpers ----

	private static ScaledDouble evalTestCornerLerp(
		BigOriginManager.ScaledAxisState ax,
		BigOriginManager.ScaledAxisState ay,
		BigOriginManager.ScaledAxisState az
	) {
		long gE = Math.max(0L, Math.max(
			Math.max(ax.fE(), ax.f1E()),
			Math.max(Math.max(ay.fE(), ay.f1E()), Math.max(az.fE(), az.f1E()))
		));
		double sx0 = BigOriginManager.scaleToExp(ax.fM(), ax.fE(), gE);
		double sx1 = BigOriginManager.scaleToExp(ax.f1M(), ax.f1E(), gE);
		double sy0 = BigOriginManager.scaleToExp(ay.fM(), ay.fE(), gE);
		double sy1 = BigOriginManager.scaleToExp(ay.f1M(), ay.f1E(), gE);
		double sz0 = BigOriginManager.scaleToExp(az.fM(), az.fE(), gE);
		double sz1 = BigOriginManager.scaleToExp(az.f1M(), az.f1E(), gE);
		return BigOriginManager.scaledLerp3(
			ax.smoothM(), ax.smoothE(),
			ay.smoothM(), ay.smoothE(),
			az.smoothM(), az.smoothE(),
			gE,
			sx0 + sy0, sx1 - sy0, -sx0 + sy1, sx1 + sy1,
			sx0 + sz1, -sx1 + sy0 - sz1, sy1 + sz1, -sy1 + sz0
		);
	}

	private static void assertFiniteSolidAndAir(double[] grid, String label) {
		int solid = 0;
		int air = 0;
		for (double d : grid) {
			assertTrue(Double.isFinite(d), label + ": expected finite density (0 NaN, 0 Infinity), got " + d);
			if (d > 0.0) {
				solid++;
			} else {
				air++;
			}
		}
		assertTrue(solid > 0, label + ": expected solid Far Lands cells (> 0), got 0");
		assertTrue(air > 0, label + ": expected air Far Lands cavities (<= 0), got 0");
	}

	private static double[] filled(int len, double val) {
		double[] arr = new double[len];
		Arrays.fill(arr, val);
		return arr;
	}

	private static void assertMethodExists(
		ClassLoader cl,
		String internalClass,
		String name,
		String desc,
		List<String> failures
	) throws Exception {
		if (!hasMethodInHierarchy(cl, internalClass, name, desc, new HashSet<>())) {
			failures.add("Missing method " + internalClass + "#" + name + desc);
		}
	}

	private static boolean hasMethodInHierarchy(
		ClassLoader cl,
		String internalClass,
		String name,
		String desc,
		Set<String> visited
	) throws Exception {
		if (internalClass == null || !visited.add(internalClass)) {
			return false;
		}
		ClassNode node = readClassNode(cl, internalClass + ".class");
		if (node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))) {
			return true;
		}
		if (node.superName != null && !"java/lang/Object".equals(node.superName)
			&& hasMethodInHierarchy(cl, node.superName, name, desc, visited)) {
			return true;
		}
		if (node.interfaces != null) {
			for (String iface : node.interfaces) {
				if (hasMethodInHierarchy(cl, iface, name, desc, visited)) {
					return true;
				}
			}
		}
		return false;
	}

	private static void auditMixinsFromConfig(
		ClassLoader cl,
		String configResource,
		String sectionKey,
		List<String> expectedRelNames,
		List<String> failures
	) throws Exception {
		JsonObject cfg;
		try (InputStream in = cl.getResourceAsStream(configResource)) {
			assertNotNull(in, "Missing mixin config: " + configResource);
			cfg = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
		String pkg = cfg.get("package").getAsString();
		Set<String> registered = new HashSet<>();
		for (JsonElement elem : cfg.getAsJsonArray(sectionKey)) {
			registered.add(elem.getAsString());
		}
		for (String rel : expectedRelNames) {
			assertTrue(registered.contains(rel), "Missing mixin " + rel + " in " + configResource + "[" + sectionKey + "]");
			ClassNode mixinNode = readClassNode(cl, (pkg + "." + rel).replace('.', '/') + ".class");
			List<String> targets = extractMixinTargets(mixinNode);
			assertFalse(targets.isEmpty(), "No @Mixin targets found on " + rel);
			for (String target : targets) {
				ClassNode targetNode = readClassNode(cl, target + ".class");
				for (FieldNode fn : mixinNode.fields) {
					if (hasAnnotation(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.fields.stream().anyMatch(f -> f.name.equals(fn.name) && f.desc.equals(fn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow field " + fn.name + ":" + fn.desc + " on " + target);
						}
					}
				}
				for (MethodNode mn : mixinNode.methods) {
					if (hasAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.methods.stream().anyMatch(m -> m.name.equals(mn.name) && m.desc.equals(mn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow method " + mn.name + mn.desc + " on " + target);
						}
					}
					for (String spec : extractInjectSpecs(mn)) {
						int paren = spec.indexOf('(');
						boolean ok = paren >= 0
							? targetNode.methods.stream().anyMatch(m -> m.name.equals(spec.substring(0, paren)) && m.desc.equals(spec.substring(paren)))
							: targetNode.methods.stream().anyMatch(m -> m.name.equals(spec));
						if (!ok) {
							failures.add(rel + "#" + mn.name + ": missing @Inject target " + spec + " on " + target);
						}
					}
				}
			}
		}
	}

	private static ClassNode readClassNode(ClassLoader cl, String path) throws Exception {
		try (InputStream in = cl.getResourceAsStream(path)) {
			assertNotNull(in, "Missing class resource: " + path);
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return node;
		}
	}

	private static List<String> extractMixinTargets(ClassNode node) {
		List<String> out = new ArrayList<>();
		if (node.invisibleAnnotations == null) {
			return out;
		}
		for (AnnotationNode ann : node.invisibleAnnotations) {
			if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				String key = String.valueOf(ann.values.get(i));
				if ("value".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof Type t) {
							out.add(t.getInternalName());
						}
					}
				} else if ("targets".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof String s) {
							out.add(s.replace('.', '/'));
						}
					}
				}
			}
		}
		return out;
	}

	private static boolean hasAnnotation(List<AnnotationNode> vis, List<AnnotationNode> invis, String desc) {
		if (vis != null && vis.stream().anyMatch(a -> desc.equals(a.desc))) {
			return true;
		}
		return invis != null && invis.stream().anyMatch(a -> desc.equals(a.desc));
	}

	private static List<String> extractInjectSpecs(MethodNode mn) {
		List<String> out = new ArrayList<>();
		List<AnnotationNode> all = new ArrayList<>();
		if (mn.visibleAnnotations != null) all.addAll(mn.visibleAnnotations);
		if (mn.invisibleAnnotations != null) all.addAll(mn.invisibleAnnotations);
		for (AnnotationNode ann : all) {
			if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("method".equals(ann.values.get(i))) {
					Object val = ann.values.get(i + 1);
					if (val instanceof List<?> list) {
						for (Object item : list) {
							if (item instanceof String s) out.add(s);
						}
					} else if (val instanceof String s) {
						out.add(s);
					}
				}
			}
		}
		return out;
	}
}
