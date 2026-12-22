package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise;
import org.cloudandx.cubic_bigint.client.gui.worldgen.TerrainPreviewRenderer;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.OriginShiftedNoise;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicChannelDensityFunction;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicNoiseRouterRewriter;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicPerlinOctaves;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.cloudandx.cubic_bigint.worldgen.noise.ModernNoiseRouterPreviewSampler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CubicFarLandsAndNoiseTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void beta173ModeOverflowsNaturallyAtExactFarFurtherSkyVoidAndFringeCoordinates() {
		CustomCubicSettings settings = CustomCubicSettings.beta173FarLandsPreset();
		CubicPerlinOctaves mainNoise = new CubicPerlinOctaves(12345L, settings.lowNoiseOctaves);
		CubicPerlinOctaves selectorNoise = new CubicPerlinOctaves(67890L, settings.selectorNoiseOctaves);

		double mainFreqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodX, settings.lowNoiseOctaves);
		double mainFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodY, settings.lowNoiseOctaves);
		double selFreqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.selectorNoisePeriodX, settings.selectorNoiseOctaves);
		double selFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.selectorNoisePeriodY, settings.selectorNoiseOctaves);

		// Normal region before 12,550,820 remains bounded.
		double beforeFar = mainNoise.sample3D(
			BigInteger.valueOf(12_550_816L), BigInteger.valueOf(64L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(Double.isFinite(beforeFar) && Math.abs(beforeFar) < 100_000.0, "Expected normal noise before Far Lands, got " + beforeFar);

		// Crossing X = 12,550,824 naturally overflows octave 0 into Far Lands.
		double atFarX = mainNoise.sample3D(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(64L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(Math.abs(atFarX) > 1.0e8, "Expected natural Far Lands overflow at X=12,550,828, got " + atFarX);

		// Selector noise stays normal before 1,004,065,920 and naturally overflows past it (Further Lands).
		double selBefore = selectorNoise.sample3D(
			BigInteger.valueOf(1_004_065_000L), BigInteger.valueOf(64L), BigInteger.ZERO,
			selFreqXZ, selFreqY, selFreqXZ, FarLandsMode.BETA_1_7_3
		);
		double selAtFurther = selectorNoise.sample3D(
			BigInteger.valueOf(1_004_066_000L), BigInteger.valueOf(64L), BigInteger.ZERO,
			selFreqXZ, selFreqY, selFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(Double.isFinite(selBefore) && Math.abs(selBefore) < 5_000.0, "Selector should stay normal before Further Lands");
		assertTrue(Math.abs(selAtFurther) > 1.0e8, "Expected natural Further Lands selector overflow, got " + selAtFurther);

		// Vertical Sky (+25,101,648) and Void (-25,101,648) Far Lands overflow naturally.
		double beforeSky = mainNoise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(25_101_632L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		double atSky = mainNoise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(25_101_664L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		double atVoid = mainNoise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_664L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(Math.abs(beforeSky) < 100_000.0);
		assertTrue(Math.abs(atSky) > 1.0e8, "Expected Sky Far Lands overflow at +25,101,664, got " + atSky);
		assertTrue(Math.abs(atVoid) > 1.0e8, "Expected Void Far Lands overflow at -25,101,664, got " + atVoid);

		// Authentic Beta 1.7.3 vertical Further Lands at +-4,016,263,695 overflows selector Y naturally.
		double beforeSkyFurther = selectorNoise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(4_016_263_000L), BigInteger.ZERO,
			selFreqXZ, selFreqY, selFreqXZ, FarLandsMode.BETA_1_7_3
		);
		double atSkyFurther = selectorNoise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(4_016_264_000L), BigInteger.ZERO,
			selFreqXZ, selFreqY, selFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(Double.isFinite(beforeSkyFurther) && Math.abs(beforeSkyFurther) < 5_000.0,
			"Selector should stay normal before Sky Further Lands, got " + beforeSkyFurther);
		assertTrue(Math.abs(atSkyFurther) > 1.0e8, "Expected Sky Further Lands selector overflow at Y=4,016,264,000, got " + atSkyFurther);

		// Fringe Lands (~8.175e48 .. 1e54): native IEEE-754 double naturally overflows Double.MAX_VALUE
		// into ±Infinity / NaN octave-by-octave (zero anti-NaN interception below Double.MAX_VALUE).
		BigInteger fringeX = BigInteger.TEN.pow(52);
		double atFringe = mainNoise.sample3D(
			fringeX, BigInteger.valueOf(64L), BigInteger.ZERO,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		assertTrue(!Double.isFinite(atFringe),
			"Expected natural Double.MAX_VALUE Fringe Lands overflow (Inf/NaN) at 1e52, got " + atFringe);
	}

	@Test
	void beta18Release1182AndOffModesFollowNaturalWrapThresholds() {
		CustomCubicSettings settings = CustomCubicSettings.beta173FarLandsPreset();
		CubicPerlinOctaves noise = new CubicPerlinOctaves(999L, settings.lowNoiseOctaves);
		double fXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodX, settings.lowNoiseOctaves);
		double fY = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodY, settings.lowNoiseOctaves);

		// Beta 1.8-1.12.2 wraps X/Z (normal at 12.55M, overflows past ~5.39e16) and NEVER wraps Y (Sky/Void Far Lands at ±25.1M!).
		double b18Normal = noise.sample3D(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(64L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.BETA_1_8
		);
		double b18Far = noise.sample3D(
			BigInteger.valueOf(60_000_000_000_000_000L), BigInteger.valueOf(64L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.BETA_1_8
		);
		double b18Sky = noise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(25_101_664L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.BETA_1_8
		);
		double b18Void = noise.sample3D(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_664L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.BETA_1_8
		);
		assertTrue(Double.isFinite(b18Normal) && Math.abs(b18Normal) < 100_000.0);
		assertTrue(Math.abs(b18Far) > 1.0e8, "Expected Beta 1.8+ natural long overflow past 5.39e16, got " + b18Far);
		assertTrue(Math.abs(b18Sky) > 1.0e8, "Expected Beta 1.8-1.12.2 authentic Sky Far Lands overflow at Y=+25,101,664, got " + b18Sky);
		assertTrue(Math.abs(b18Void) > 1.0e8, "Expected Beta 1.8-1.12.2 authentic Void Far Lands overflow at Y=-25,101,664, got " + b18Void);

		// Beta 1.8+ Fringe Lands progression (8.1751e48 .. 9.1762e48 .. 4.12e49 .. 1e121) must naturally overflow Double.MAX_VALUE to Inf/NaN.
		// At 9.1762e48, 6*fx^6 ≈ 9.0e307 < Double.MAX_VALUE while 12*fx^6 ≈ 1.80e308 > Double.MAX_VALUE, so varying Y/Z produces both finite & Inf/NaN stripes.
		BigInteger b18FringeMid = new BigInteger("9176200000000000000000000000000000000000000000000"); // 9.1762e48
		boolean sawNonFiniteFringe = false;
		for (int dy = 0; dy < 256 && !sawNonFiniteFringe; dy += 8) {
			double sample = noise.sample3D(
				b18FringeMid, BigInteger.valueOf(dy), BigInteger.ZERO,
				fXZ, fY, fXZ, FarLandsMode.BETA_1_8
			);
			if (!Double.isFinite(sample)) {
				sawNonFiniteFringe = true;
			}
		}
		assertTrue(sawNonFiniteFringe, "Expected Beta 1.8+ natural Double.MAX_VALUE Fringe Lands overflow across Y at 9.1762e48");
		double b18PostFringe = noise.sample3D(
			BigInteger.TEN.pow(121), BigInteger.valueOf(64L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.BETA_1_8
		);
		assertTrue(Double.isNaN(b18PostFringe), "Expected Beta 1.8+ natural post-Fringe NaN at 1e121, got " + b18PostFringe);

		// 1.18.2+ wraps X, Y, and Z (normal at ±25.1M Y and 6e16 XZ; naturally overflows past ~1.81e24).
		double r118Normal = noise.sample3D(
			BigInteger.valueOf(60_000_000_000_000_000L), BigInteger.valueOf(25_101_664L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.RELEASE_1_18_2
		);
		double r118Far = noise.sample3D(
			BigInteger.TEN.pow(25), BigInteger.valueOf(64L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.RELEASE_1_18_2
		);
		assertTrue(Double.isFinite(r118Normal) && Math.abs(r118Normal) < 100_000.0);
		assertTrue(Math.abs(r118Far) > 1.0e8, "Expected 1.18.2+ natural PerlinNoise.wrap overflow past 1.81e24, got " + r118Far);

		// OFF mode stays completely normal and finite even at 2^200 and 10^100.
		double offHuge = noise.sample3D(
			BigInteger.ONE.shiftLeft(200), BigInteger.valueOf(64L), BigInteger.ZERO, fXZ, fY, fXZ, FarLandsMode.OFF
		);
		double offGoogol = noise.sample3D(
			BigInteger.TEN.pow(100), BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate(), fXZ, fY, fXZ, FarLandsMode.OFF
		);
		assertTrue(Double.isFinite(offHuge) && Math.abs(offHuge) < 100_000.0);
		assertTrue(Double.isFinite(offGoogol) && Math.abs(offGoogol) < 100_000.0);
	}

	@Test
	void skyAndVoidFarLandsOvercomeVerticalHeightGradientNaturally() {
		CustomCubicSettings settings = CustomCubicSettings.beta173FarLandsPreset();
		settings.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, settings);

		// Well below Sky Far Lands (+20,000,000): pure open air (strongly negative density).
		double normalHighSky = sampler.sampleDensity(BigInteger.ZERO, BigInteger.valueOf(20_000_000L), BigInteger.ZERO, 0.125, 0.1);
		assertTrue(normalHighSky < -1000.0, "High sky before +25.1M must remain empty air");

		// Past +25,101,648: Sky Far Lands naturally produces both solid structures and air across X/Z.
		boolean foundSkySolid = false;
		boolean foundSkyAir = false;
		for (int dx = 0; dx < 64 && !(foundSkySolid && foundSkyAir); dx += 4) {
			for (int dz = 0; dz < 64 && !(foundSkySolid && foundSkyAir); dz += 4) {
				double d = sampler.sampleDensity(
					BigInteger.valueOf(dx), BigInteger.valueOf(25_101_664L), BigInteger.valueOf(dz), 0.125, 0.1
				);
				if (d > 0.0) {
					foundSkySolid = true;
				} else if (d < 0.0) {
					foundSkyAir = true;
				}
			}
		}
		assertTrue(foundSkySolid && foundSkyAir, "Expected natural Sky Far Lands solid + air terrain past Y=+25,101,648");

		// Past -25,101,648: Void Far Lands naturally produces both pillars and deep cavities across X/Z.
		boolean foundVoidSolid = false;
		boolean foundVoidAir = false;
		for (int dx = 0; dx < 64 && !(foundVoidSolid && foundVoidAir); dx += 4) {
			for (int dz = 0; dz < 64 && !(foundVoidSolid && foundVoidAir); dz += 4) {
				double d = sampler.sampleDensity(
					BigInteger.valueOf(dx), BigInteger.valueOf(-25_101_664L), BigInteger.valueOf(dz), 0.125, 0.1
				);
				if (d > 0.0) {
					foundVoidSolid = true;
				} else if (d < 0.0) {
					foundVoidAir = true;
				}
			}
		}
		assertTrue(foundVoidSolid && foundVoidAir, "Expected natural Void Far Lands pillars + cavities past Y=-25,101,648");
	}

	@Test
	void noiseRouterRewriterScalesOffsetsAndDisablesChannels() {
		DensityFunction c1 = DensityFunctions.constant(2.0F);
		NoiseRouter base = new NoiseRouter(c1, c1, c1, c1, c1, c1, c1, c1);

		// Identity settings return the exact base router untouched.
		CustomCubicSettings identitySettings = CustomCubicSettings.defaults();
		assertSame(base, CubicNoiseRouterRewriter.rewrite(base, identitySettings));

		// Modified channels transform values accurately.
		CustomCubicSettings modified = CustomCubicSettings.defaults();
		modified.noiseRouter = modified.noiseRouter.toBuilder()
			.temperature(new NoiseRouterConfig.Channel(true, 1.0F, 1.0F, 1.0F, 3.0F, 0.5F))
			.finalDensity(new NoiseRouterConfig.Channel(false, 1.0F, 1.0F, 1.0F, 1.0F, -1.25F))
			.build();

		NoiseRouter rewritten = CubicNoiseRouterRewriter.rewrite(base, modified);
		DensitySampler tempSampler = rewritten.temperature().compileSampler(null);
		DensitySampler finalSampler = rewritten.finalDensity().compileSampler(null);

		assertEquals(6.5F, tempSampler.sampleValue(SamplerContext.EMPTY_UNCACHED, 0, 0, 0), 1.0e-5F);
		assertEquals(-1.25F, finalSampler.sampleValue(SamplerContext.EMPTY_UNCACHED, 0, 0, 0), 1.0e-5F);

		DensityVolume vol = new DensityVolume(2, 2, 2, 0, 0, 0);
		DensityBuffer buf = DensityBuffer.createUnpooled(vol.size());
		tempSampler.sampleVolume(SamplerContext.EMPTY_UNCACHED, buf, vol);
		for (int i = 0; i < vol.size(); i++) {
			assertEquals(6.5F, buf.get(i), 1.0e-5F);
		}
		assertTrue(rewritten.temperature() instanceof CubicChannelDensityFunction);
	}

	@Test
	void populateNoiseArray3DMatchesBeta173YCellCachingAndExtendsFarLandsBeyondY320() {
		// 1. startY-invariant populateNoiseArray3D with exact sample3D parity across every Y step
		// while preserving permutation-index caching when py == prevPy.
		CubicPerlinOctaves singleOct = new CubicPerlinOctaves(777L, 1);
		double[] arr = new double[8];
		singleOct.populateNoiseArray3D(
			arr, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO,
			4, 1, 4, 1, 8, 1,
			0.1, 0.05, 0.1, FarLandsMode.BETA_1_7_3
		);
		for (int iy = 0; iy < 8; iy++) {
			double exact = singleOct.sample3D(
				BigInteger.ZERO, BigInteger.valueOf(iy), BigInteger.ZERO,
				0.1, 0.05, 0.1, FarLandsMode.BETA_1_7_3
			);
			assertEquals(exact, arr[iy], 1.0e-12, "populateNoiseArray3D must match sample3D at iy=" + iy);
		}

		// Adjacent chunks with different startY (-64 vs -192) must match bit-for-bit at overlapping Y.
		CubicPerlinOctaves mainOct = new CubicPerlinOctaves(12345L, 16);
		double mainFreqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);
		double mainFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);
		double[] fromMinus64 = new double[1 * 41 * 1];
		double[] fromMinus192 = new double[1 * 57 * 1];
		BigInteger farX = BigInteger.valueOf(12_550_824L);
		mainOct.populateNoiseArray3D(
			fromMinus64, farX, BigInteger.valueOf(-64L), BigInteger.ZERO,
			4, 8, 4, 1, 41, 1,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		mainOct.populateNoiseArray3D(
			fromMinus192, farX, BigInteger.valueOf(-192L), BigInteger.ZERO,
			4, 8, 4, 1, 57, 1,
			mainFreqXZ, mainFreqY, mainFreqXZ, FarLandsMode.BETA_1_7_3
		);
		for (int iy = 0; iy < 41; iy++) {
			assertEquals(fromMinus64[iy], fromMinus192[iy + 16], 1.0e-9,
				"startY=-64 vs startY=-192 must match at overlapping Y=" + (-64 + iy * 8));
		}

		// 2. Edge Far Lands in Classic Cubic (Beta 1.7.3) generate solid terrain past Y=320..560
		// and Void Far Lands generate solid terrain below Y=-64.
		CustomCubicSettings settings = CustomCubicSettings.classicCubicPreset();
		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, settings);
		double[] base5x5 = new double[25];
		double[] var5x5 = new double[25];
		java.util.Arrays.fill(base5x5, 0.125);
		java.util.Arrays.fill(var5x5, 0.05);

		double[] edgeLattice = sampler.sampleChunkLattice(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO,
			240, base5x5, var5x5
		);
		int solidAbove320 = 0;
		int solidAbove480 = 0;
		int airAbove320 = 0;
		int sizeY = 240 / CubicTerrainSampler.CELL_SIZE_Y + 1;
		for (int ix = 0; ix < 5; ix++) {
			for (int iz = 0; iz < 5; iz++) {
				for (int iy = 0; iy < sizeY; iy++) {
					double d = edgeLattice[(ix * 5 + iz) * sizeY + iy];
					int wy = 320 + iy * CubicTerrainSampler.CELL_SIZE_Y;
					if (d > 0.0) {
						solidAbove320++;
						if (wy >= 480) {
							solidAbove480++;
						}
					} else if (d <= 0.0) {
						airAbove320++;
					}
				}
			}
		}
		assertTrue(solidAbove320 > 50, "Expected solid Edge Far Lands terrain above Y=320, got " + solidAbove320);
		assertTrue(solidAbove480 > 10, "Expected solid Edge Far Lands terrain continuing past Y=480..560, got " + solidAbove480);
		assertTrue(airAbove320 > 50, "Expected Swiss-cheese air tunnels inside Edge Far Lands above Y=320, got " + airAbove320);

		// Void Far Lands below Y=-64 (origin at Y=-25,101,696, local Y=-192..-64).
		double[] voidBelowLattice = sampler.sampleChunkLattice(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_696L - 192L), BigInteger.ZERO,
			128, base5x5, var5x5
		);
		int solidVoidBelow = 0;
		int airVoidBelow = 0;
		for (double d : voidBelowLattice) {
			if (d > 0.0) {
				solidVoidBelow++;
			} else if (d <= 0.0) {
				airVoidBelow++;
			}
		}
		assertTrue(solidVoidBelow > 20, "Expected solid Void Far Lands terrain below Y=-64, got " + solidVoidBelow);
		assertTrue(airVoidBelow > 10, "Expected Void Far Lands caverns below Y=-64, got " + airVoidBelow);
	}

	@Test
	void fiveByFiveParabolicBiomeSmoothingEliminatesChunkSeamCliffs() {
		// Sharp boundary at world quart X = 4 between mangrove_swamp (-0.2, 0.1) and windswept_hills (1.0, 0.5).
		double[] swamp = CubicTerrainSampler.biomeHeightProfile("mangrove_swamp");
		double[] hills = CubicTerrainSampler.biomeHeightProfile("windswept_hills");

		double[] rawBaseChunk0 = new double[81];
		double[] rawVarChunk0 = new double[81];
		double[] rawBaseChunk1 = new double[81];
		double[] rawVarChunk1 = new double[81];

		for (int gx = 0; gx < 9; gx++) {
			int qx0 = gx - 2;       // Chunk 0 (baseQuartX = 0)
			int qx1 = 4 + gx - 2;   // Chunk 1 (baseQuartX = 4)
			for (int gz = 0; gz < 9; gz++) {
				int idx = gx * 9 + gz;
				double[] p0 = qx0 < 4 ? swamp : hills;
				double[] p1 = qx1 < 4 ? swamp : hills;
				rawBaseChunk0[idx] = p0[0];
				rawVarChunk0[idx] = p0[1];
				rawBaseChunk1[idx] = p1[0];
				rawVarChunk1[idx] = p1[1];
			}
		}

		double[] base0 = new double[25];
		double[] var0 = new double[25];
		double[] base1 = new double[25];
		double[] var1 = new double[25];
		CustomCubicChunkGenerator.smoothBiomeGrid5x5(rawBaseChunk0, rawVarChunk0, base0, var0);
		CustomCubicChunkGenerator.smoothBiomeGrid5x5(rawBaseChunk1, rawVarChunk1, base1, var1);

		// Shared chunk border (cx=4 of Chunk 0 == cx=0 of Chunk 1) must match to < 1e-12 (zero chunk-seam cliff).
		for (int cz = 0; cz < 5; cz++) {
			assertEquals(base0[4 * 5 + cz], base1[cz], 1.0e-12, "Chunk border base mismatch at cz=" + cz);
			assertEquals(var0[4 * 5 + cz], var1[cz], 1.0e-12, "Chunk border variation mismatch at cz=" + cz);
		}

		// Profile across the boundary must increase monotonically from swamp toward hills with smooth intermediate values.
		double[] ramp = {
			base0[0], base0[5], base0[10], base0[15], base0[20],
			base1[5], base1[10], base1[15], base1[20]
		};
		assertEquals(swamp[0], ramp[0], 1.0e-9);
		assertEquals(hills[0], ramp[ramp.length - 1], 1.0e-9);
		for (int i = 1; i < ramp.length; i++) {
			assertTrue(ramp[i] >= ramp[i - 1] - 1.0e-12, "Expected monotonic biome ramp at step " + i);
		}
		assertTrue(ramp[4] > swamp[0] + 0.05 && ramp[4] < hills[0] - 0.05,
			"Expected smooth intermediate value right on border, got " + ramp[4]);
	}

	@Test
	void lakeBasinValidationRejectsFloatingCliffWaterAndStructureLakes() {
		// Natural terrain predicate checks
		assertTrue(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.STONE.defaultBlockState()));
		assertTrue(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.DIRT.defaultBlockState()));
		assertTrue(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.GRASS_BLOCK.defaultBlockState()));
		assertTrue(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.SAND.defaultBlockState()));
		assertTrue(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.DEEPSLATE.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.AIR.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.WATER.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.LAVA.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.OAK_LOG.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.OAK_PLANKS.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.OAK_LEAVES.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.COBBLESTONE.defaultBlockState()));
		assertFalse(CustomCubicDecorator.isNaturalTerrainBlock(Blocks.BEDROCK.defaultBlockState()));

		int cx = 8, cy = 64, cz = 8, rx = 2, ry = 2, rz = 2;
		BlockState stone = Blocks.STONE.defaultBlockState();
		BlockState air = Blocks.AIR.defaultBlockState();
		BlockState water = Blocks.WATER.defaultBlockState();
		BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
		BlockState log = Blocks.OAK_LOG.defaultBlockState();

		// 1. Enclosed natural surface basin (stone y <= cy, air above) -> accepted for surface, rejected for underground
		CustomCubicDecorator.BlockSampler surfaceBasin = (x, y, z) -> y <= cy ? stone : air;
		assertTrue(CustomCubicDecorator.canPlaceLakeBasin(surfaceBasin, cx, cy, cz, rx, ry, rz, false));
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(surfaceBasin, cx, cy, cz, rx, ry, rz, true),
			"Underground lake must reject open sky without a solid rock roof");

		// 2. Enclosed natural underground basin (solid stone everywhere) -> accepted
		CustomCubicDecorator.BlockSampler undergroundBasin = (x, y, z) -> stone;
		assertTrue(CustomCubicDecorator.canPlaceLakeBasin(undergroundBasin, cx, cy, cz, rx, ry, rz, true));

		// 3. Floating in midair (air underneath the basin floor at y = cy - ry - 1) -> rejected
		CustomCubicDecorator.BlockSampler floating = (x, y, z) -> (y >= cy - ry && y <= cy) ? stone : air;
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(floating, cx, cy, cz, rx, ry, rz, false),
			"Floating lake with air beneath floor must be rejected");

		// 4. Cliff-edge leak (air on rim at x = cx + rx + 1, y = cy) -> rejected
		CustomCubicDecorator.BlockSampler cliffEdge = (x, y, z) -> (x >= cx + rx + 1 || y > cy) ? air : stone;
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(cliffEdge, cx, cy, cz, rx, ry, rz, false),
			"Cliff-edge lake with exposed rim must be rejected");

		// 5. Adjacent ocean/water touching rim -> rejected
		CustomCubicDecorator.BlockSampler waterAdj = (x, y, z) -> {
			if (x == cx + rx + 1 && y == cy && z == cz) return water;
			return y <= cy ? stone : air;
		};
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(waterAdj, cx, cy, cz, rx, ry, rz, false),
			"Lake adjacent to water must be rejected");

		// 6. Village oak_planks inside/above bowl -> rejected
		CustomCubicDecorator.BlockSampler villagePlanks = (x, y, z) -> {
			if (x == cx && y == cy + 1 && z == cz) return planks;
			return y <= cy ? stone : air;
		};
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(villagePlanks, cx, cy, cz, rx, ry, rz, false),
			"Lake carving through village planks must be rejected");

		// 7. Tree oak_log inside upper cavity -> rejected
		CustomCubicDecorator.BlockSampler treeLog = (x, y, z) -> {
			if (x == cx && y == cy + 1 && z == cz) return log;
			return y <= cy ? stone : air;
		};
		assertFalse(CustomCubicDecorator.canPlaceLakeBasin(treeLog, cx, cy, cz, rx, ry, rz, false),
			"Lake carving through tree logs must be rejected");

		// 8. Default lake probability curves are conservatively calibrated (no lake spam)
		CustomCubicSettings defaults = CustomCubicSettings.defaults();
		assertFalse(defaults.lakes.isEmpty());
		var defaultWaterLake = defaults.lakes.get(0);
		assertTrue(defaultWaterLake.surfaceProbability().evaluate(80.0) <= 0.02,
			"Default surface water lake probability should stay conservative (<= 2%)");
		assertTrue(defaultWaterLake.undergroundProbability().evaluate(20.0) <= 0.08,
			"Default underground water lake probability should stay conservative (<= 8%)");
	}

	@Test
	@SuppressWarnings("deprecation")
	void bigOriginManagerGradientWrapFarLandsModesAndVolumeNoiseParity() {
		// 1. Gradient coordinate wrapping across all 4 FarLandsModes.
		double wrappedPos = BigOriginManager.wrapGradientCoordinate(1_000_000.25, FarLandsMode.OFF);
		assertTrue(wrappedPos >= 0.0 && wrappedPos < 256.0, "OFF mode must wrap finite positive into [0,256), got " + wrappedPos);
		double wrappedNeg = BigOriginManager.wrapGradientCoordinate(-513.5, FarLandsMode.OFF);
		assertTrue(wrappedNeg >= 0.0 && wrappedNeg < 256.0, "OFF mode must wrap finite negative into [0,256), got " + wrappedNeg);
		assertEquals(0.0, BigOriginManager.wrapGradientCoordinate(Double.NaN, FarLandsMode.OFF));
		assertEquals(0.0, BigOriginManager.wrapGradientCoordinate(Double.POSITIVE_INFINITY, FarLandsMode.OFF));

		assertEquals(12_550_828.5, BigOriginManager.wrapGradientCoordinate(12_550_828.5, FarLandsMode.BETA_1_7_3));
		assertEquals(25_101_648.5, BigOriginManager.wrapGradientCoordinateY(25_101_648.5, FarLandsMode.BETA_1_7_3));

		double b18X = BigOriginManager.wrapGradientCoordinate(12_550_828.0 * 171.103, FarLandsMode.BETA_1_8);
		assertTrue(Math.abs(b18X) < 16_777_217.0, "BETA_1_8 must wrap horizontal XZ into +/-16,777,216, got " + b18X);
		assertEquals(25_101_648.5, BigOriginManager.wrapGradientCoordinateY(25_101_648.5, FarLandsMode.BETA_1_8),
			"BETA_1_8 must leave Y unwrapped so Sky/Void Far Lands occur naturally");

		// RELEASE_1_18_2: wraps cleanly up to 64-bit Mth.lfloor limit, then overflows past ~1.808764e24 * 171.103.
		assertEquals(12345.5, BigOriginManager.wrapGradientCoordinate(12345.5, FarLandsMode.RELEASE_1_18_2));
		double relNormal = BigOriginManager.wrapGradientCoordinate(6.0e16 * 171.103, FarLandsMode.RELEASE_1_18_2);
		assertTrue(Math.abs(relNormal) <= 16_777_216.0, "RELEASE_1_18_2 at 6e16 must stay wrapped, got " + relNormal);
		double relOverflow = BigOriginManager.wrapGradientCoordinate(2.0e24 * 171.103, FarLandsMode.RELEASE_1_18_2);
		assertTrue(Math.abs(relOverflow) > 1.0e24,
			"RELEASE_1_18_2 past 64-bit Mth.lfloor limit must overflow naturally, got " + relOverflow);

		// 2. Per-dimension and thread-local FarLandsMode propagation.
		BigOriginManager.clearServerOrigins();
		try {
			assertEquals(FarLandsMode.RELEASE_1_18_2, BigOriginManager.getServerFarLandsMode(Level.OVERWORLD));
			assertEquals(FarLandsMode.RELEASE_1_18_2, BigOriginManager.currentFarLandsMode());

			BigOriginManager.setServerFarLandsMode(Level.OVERWORLD, FarLandsMode.BETA_1_7_3);
			assertEquals(FarLandsMode.BETA_1_7_3, BigOriginManager.getServerFarLandsMode(Level.OVERWORLD));
			BigOriginManager.getServerOrigin(Level.OVERWORLD);
			assertEquals(FarLandsMode.BETA_1_7_3, BigOriginManager.currentFarLandsMode(),
				"getServerOrigin(dimension) must propagate dimension FarLandsMode to async noise worker threads");

			BigOriginManager.pushWorldgenFarLandsMode(FarLandsMode.OFF);
			try {
				assertEquals(FarLandsMode.OFF, BigOriginManager.currentFarLandsMode());
			} finally {
				BigOriginManager.popWorldgenFarLandsMode();
			}
			assertEquals(FarLandsMode.BETA_1_7_3, BigOriginManager.currentFarLandsMode());
		} finally {
			BigOriginManager.clearServerOrigins();
		}

		// 3. PerlinNoise and SmearedPerlinNoise volume vs single-point parity via OriginShiftedNoise.
		BigOriginAnchor origin = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(65_536L), BigInteger.valueOf(16L), BigInteger.valueOf(-32_768L)
		);
		DensityVolume vol = new DensityVolume(4, 8, 4, 8, 16, 12);
		double xzScale = 0.03125;
		double yScale = 0.0625;
		float amp = 1.25F;

		for (Noise raw : new Noise[]{
			new PerlinNoise(new LegacyRandomSource(4242L)),
			new SmearedPerlinNoise(new LegacyRandomSource(4242L), 0.25)
		}) {
			Noise shifted = new OriginShiftedNoise(raw, () -> origin);
			DensityBuffer buf = DensityBuffer.createUnpooled(vol.size());
			buf.fill(0.0F);
			shifted.addToVolume(buf, vol, xzScale, yScale, amp);

			int idx = 0;
			for (int ix = 0; ix < vol.sizeX(); ix++) {
				double wx = (vol.blockX(ix) + origin.noiseOffsetX()) * xzScale;
				for (int iz = 0; iz < vol.sizeZ(); iz++) {
					double wz = (vol.blockZ(iz) + origin.noiseOffsetZ()) * xzScale;
					for (int iy = 0; iy < vol.sizeY(); iy++) {
						double wy = (vol.blockY(iy) + origin.noiseOffsetY()) * yScale;
						float expected = amp * raw.get(wx, wy, wz);
						assertEquals(expected, buf.get(idx), 1.0E-5F,
							raw.getClass().getSimpleName() + " addToVolume parity mismatch at idx=" + idx);
						idx++;
					}
				}
			}
		}
	}

	@Test
	void modernNoiseRouterPreviewSamplerExhibitsAuthenticFiveLayerFarLandsIn32BitAnd64Bit() {
		// Verify both 32-bit (BETA_1_7_3) and 64-bit (RELEASE_1_18_2) 5-layer Far Lands physics.
		CustomCubicSettings settings32 = CustomCubicSettings.defaults();
		settings32.generatorMode = GeneratorMode.MODERN_NOISE_ROUTER;
		settings32.farLandsMode = FarLandsMode.BETA_1_7_3;

		CustomCubicSettings settings64 = CustomCubicSettings.defaults();
		assertEquals(GeneratorMode.MODERN_NOISE_ROUTER, settings64.generatorMode);
		assertEquals(FarLandsMode.RELEASE_1_18_2, settings64.farLandsMode);

		assertFiveLayerFarLands(
			"32-bit", settings32,
			BigInteger.valueOf(12_550_828L),
			BigInteger.valueOf(4_218_550_000L),
			BigInteger.valueOf(5_400_500_000L),
			BigInteger.valueOf(16_876_000_000L)
		);
		assertFiveLayerFarLands(
			"64-bit", settings64,
			TerrainPreviewRenderer.parseCoordinateExpression("1808766000000000000000000"),
			TerrainPreviewRenderer.parseCoordinateExpression("608000000000000000000000000"),
			TerrainPreviewRenderer.parseCoordinateExpression("778200000000000000000000000"),
			TerrainPreviewRenderer.parseCoordinateExpression("2432000000000000000000000000")
		);
	}

	private static void assertFiveLayerFarLands(
		String label,
		CustomCubicSettings settings,
		BigInteger layer1X,
		BigInteger layer3X,
		BigInteger layer4X,
		BigInteger layer5X
	) {
		ModernNoiseRouterPreviewSampler sampler = new ModernNoiseRouterPreviewSampler(BigSeed.ofLong(42L), settings);
		double[] bBase = new double[16 * 16];
		double[] bVar = new double[16 * 16];
		java.util.Arrays.fill(bBase, 0.125);
		java.util.Arrays.fill(bVar, 0.05);

		// Layer 1: Solid plateau capped cleanly at Y = 256 with carved caverns inside, strictly Air above Y = 256.
		double[] l1Below = sampler.samplePreviewLatticeRegion(
			layer1X, BigInteger.valueOf(64L), BigInteger.ZERO, 16, 23, 16, bBase, bVar, null, null
		);
		double l1SolidRatio = solidFraction(l1Below);
		assertTrue(l1SolidRatio > 0.45 && l1SolidRatio < 0.99,
			label + " Layer 1 below Y=256 expected solid plateau with carved caves, got solidRatio=" + l1SolidRatio);

		// Layer 1: When allowFarLandsAbove320=true (default), Layer 1 breaks past Y = 256/320;
		// when allowFarLandsAbove320=false, vanilla slideOverworld caps strictly at Y = 256 (0 solid above Y = 256).
		double[] l1Above = sampler.samplePreviewLatticeRegion(
			layer1X, BigInteger.valueOf(256L), BigInteger.ZERO, 16, 12, 16, bBase, bVar, null, null
		);
		int solidAbove256 = 0;
		for (double d : l1Above) {
			if (d > 0.0) {
				solidAbove256++;
			}
		}
		assertTrue(solidAbove256 > 0, label + " Layer 1 with allowFarLandsAbove320=true must break past Y=256/320");

		CustomCubicSettings cappedSettings = settings.copy();
		cappedSettings.allowFarLandsAbove320 = false;
		ModernNoiseRouterPreviewSampler cappedSampler = new ModernNoiseRouterPreviewSampler(BigSeed.ofLong(42L), cappedSettings);
		double[] l1AboveCapped = cappedSampler.samplePreviewLatticeRegion(
			layer1X, BigInteger.valueOf(256L), BigInteger.ZERO, 16, 12, 16, bBase, bVar, null, null
		);
		int solidAbove256Capped = 0;
		for (double d : l1AboveCapped) {
			if (d > 0.0) {
				solidAbove256Capped++;
			}
		}
		assertEquals(0, solidAbove256Capped, label + " Layer 1 plateau with allowFarLandsAbove320=false must cap strictly at Y=256 (0 solid above Y=256)");

		// Layer 3 (Tunneling Lands): cave_cheese overflow hollows out the Layer 1 plateau significantly.
		double[] l3Grid = sampler.samplePreviewLatticeRegion(
			layer3X, BigInteger.valueOf(64L), BigInteger.ZERO, 16, 23, 16, bBase, bVar, null, null
		);
		double l3SolidRatio = solidFraction(l3Grid);
		assertTrue(l3SolidRatio < l1SolidRatio - 0.08,
			label + " Layer 3 Tunneling Lands must hollow Layer 1 plateau (l3=" + l3SolidRatio + ", l1=" + l1SolidRatio + ")");

		// Layer 4 (Embedded Lands): pillar overflow refills Tunneling Lands back to denser rock.
		double[] l4Grid = sampler.samplePreviewLatticeRegion(
			layer4X, BigInteger.valueOf(64L), BigInteger.ZERO, 16, 23, 16, bBase, bVar, null, null
		);
		double l4SolidRatio = solidFraction(l4Grid);
		assertTrue(l4SolidRatio > l3SolidRatio + 0.03,
			label + " Layer 4 Embedded Lands must refill Layer 3 tunnels (l4=" + l4SolidRatio + ", l3=" + l3SolidRatio + ")");

		// Layer 5 (Fading Lands): offset shift overflow produces NaN -> Air above Y=-54 and Lava Sea at Y<=-54.
		double[] l5Grid = sampler.samplePreviewLatticeRegion(
			layer5X, BigInteger.valueOf(-64L), BigInteger.ZERO, 8, 16, 8, bBase, bVar, null, null
		);
		int nanCount = 0;
		for (double d : l5Grid) {
			if (Double.isNaN(d)) {
				nanCount++;
			}
		}
		assertTrue(nanCount > l5Grid.length / 2,
			label + " Layer 5 Fading Lands must produce NaN density via offset overflow (nan=" + nanCount + "/" + l5Grid.length + ")");

		// Verify TerrainPreviewRenderer renders Layer 5 cleanly and probes AIR above Y=-54 + LAVA at Y<=-54.
		TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(BigSeed.ofLong(42L), settings);
		renderer.setCenterCoordinates(layer5X, BigInteger.valueOf(-40L), BigInteger.ZERO);
		renderer.setViewMode(TerrainPreviewRenderer.ViewMode.CROSS_SECTION);
		TerrainPreviewRenderer.RenderResult res = renderer.render(160, 120);
		assertEquals(160 * 120, res.pixels().length);

		boolean sawAirAbove = false;
		boolean sawLavaBelow = false;
		for (int py = 8; py < 112; py += 6) {
			TerrainPreviewRenderer.ProbeResult pr = renderer.probe(80, py, 160, 120);
			if (pr.y().compareTo(BigInteger.valueOf(-50L)) > 0 && pr.material() == TerrainPreviewRenderer.MaterialKind.AIR) {
				sawAirAbove = true;
			}
			if (pr.y().compareTo(BigInteger.valueOf(-56L)) < 0 && pr.material() == TerrainPreviewRenderer.MaterialKind.LAVA) {
				sawLavaBelow = true;
			}
		}
		assertTrue(sawAirAbove, label + " Layer 5 cross-section must probe AIR above Y=-54");
		assertTrue(sawLavaBelow, label + " Layer 5 cross-section must probe LAVA at Y<=-54");
	}

	private static double solidFraction(double[] grid) {
		int solid = 0;
		for (double d : grid) {
			if (d > 0.0) {
				solid++;
			}
		}
		return (double) solid / Math.max(1, grid.length);
	}
}
