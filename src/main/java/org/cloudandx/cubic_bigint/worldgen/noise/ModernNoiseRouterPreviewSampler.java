package org.cloudandx.cubic_bigint.worldgen.noise;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;

import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;

/**
 * Thread-safe preview sampler faithful to Minecraft 1.18.2+ through 26.4.1 {@code NoiseRouter}
 * terrain and authentic 5-layer natural-overflow Far Lands physics.
 *
 * <p>Models {@code old_blended_noise} (Layer 1 Far Lands / Layer 2 Farther Lands) with
 * {@code RangeChoice} and {@code Y = 256} plateau clamping, {@code cave_cheese} (Layer 3 Tunneling
 * Lands), {@code pillar} (Layer 4 Embedded Lands), and {@code offset} {@code shift_x}/{@code shift_z}
 * (Layer 5 Fading Lands degenerating into {@code NaN} and {@code Y <= -54} Lava Sea), plus vertical
 * Sky/Void Far Lands — all driven purely by natural coordinate overflow under the active
 * {@link FarLandsMode} with zero hardcoded distortion.
 */
public final class ModernNoiseRouterPreviewSampler {
	public static final int CELL_SIZE_XZ = CubicTerrainSampler.CELL_SIZE_XZ;
	public static final int CELL_SIZE_Y = CubicTerrainSampler.CELL_SIZE_Y;
	public static final double LAVA_SEA_LEVEL = -54.0;
	public static final double PLATEAU_TOP_Y = 256.0;

	// Exact 1.18.2+ 5-layer frequencies matching 32-bit and 64-bit natural overflow boundaries:
	// Layer 1 (old_blended_noise): 171.103 XZ / 85.5515 Y -> 12,550,824 (32-bit) / 1.808764e24 (64-bit)
	// Layer 2 (selector):          2.1387875 XZ / 0.534696875 Y -> 1,004,065,920 / 1.447e26
	// Layer 3 (cave_cheese):       171.103 / 336.1133 = 0.5090635 XZ, 0.3393757 Y -> 4,218,498,602 / 6.0794978e26
	// Layer 4 (pillar):            171.103 / 430.225  = 0.3977058 XZ, 0.1 Y -> 5,399,678,354 / 7.7817572e26
	// Layer 5 (offset shift):      171.103 / 1344.4533 = 0.127266 XZ -> 16,873,997,408 / 2.4317991e27
	public static final double CAVE_CHEESE_FREQ_XZ = 171.103 / 336.1133;
	public static final double CAVE_CHEESE_FREQ_Y = 0.3393757;
	public static final double PILLAR_FREQ_XZ = 171.103 / 430.225;
	public static final double PILLAR_FREQ_Y = 0.1;
	public static final double OFFSET_SHIFT_FREQ_XZ = 171.103 / 1344.4533;

	private static final double RANGE_CHOICE_MIN = -1_000_000.0;
	private static final double RANGE_CHOICE_MAX = 1.5625;
	private static final double SLIDE_TOP_START_Y = 240.0;
	private static final double SLIDE_TOP_TARGET = -0.078125;
	private static final double OVERWORLD_FRAME_LIMIT_Y = 1024.0;

	private final BigSeed seed;
	private final CustomCubicSettings settings;

	// Layer 1 & 2: old_blended_noise
	private final CubicPerlinOctaves lowNoise;
	private final CubicPerlinOctaves highNoise;
	private final CubicPerlinOctaves selectorNoise;

	// Layer 3: cave_cheese + modern spaghetti/entrance caves
	private final CubicPerlinOctaves caveCheeseNoise;
	private final CubicPerlinOctaves caveLayerNoise;
	private final CubicPerlinOctaves spaghettiNoiseA;
	private final CubicPerlinOctaves spaghettiNoiseB;

	// Layer 4: pillar + rareness/thickness modulation
	private final CubicPerlinOctaves pillarNoise;
	private final CubicPerlinOctaves pillarRarenessNoise;
	private final CubicPerlinOctaves pillarThicknessNoise;

	// Layer 5: offset shift_x / shift_z + 2D macro climate splines
	private final CubicPerlinOctaves shiftXNoise;
	private final CubicPerlinOctaves shiftZNoise;
	private final CubicPerlinOctaves continentsNoise;
	private final CubicPerlinOctaves erosionNoise;
	private final CubicPerlinOctaves ridgesNoise;

	private final double lowFreqX;
	private final double lowFreqY;
	private final double lowFreqZ;
	private final double highFreqX;
	private final double highFreqY;
	private final double highFreqZ;
	private final double selectorFreqX;
	private final double selectorFreqY;
	private final double selectorFreqZ;

	public ModernNoiseRouterPreviewSampler(long worldSeed, CustomCubicSettings settings) {
		this(BigSeed.ofLong(worldSeed), settings);
	}

	/**
	 * Constructs a 1.18.2+–26.4.1 NoiseRouter preview sampler with domain-separated SHA-256 octave
	 * streams derived from an arbitrary-precision {@link BigSeed}.
	 */
	public ModernNoiseRouterPreviewSampler(BigSeed seed, CustomCubicSettings settings) {
		this.seed = Objects.requireNonNull(seed, "seed");
		this.settings = Objects.requireNonNull(settings, "settings");

		this.lowNoise = new CubicPerlinOctaves(seed, "modern_low", settings.lowNoiseOctaves);
		this.highNoise = new CubicPerlinOctaves(seed, "modern_high", settings.highNoiseOctaves);
		this.selectorNoise = new CubicPerlinOctaves(seed, "modern_selector", settings.selectorNoiseOctaves);

		this.caveCheeseNoise = new CubicPerlinOctaves(seed, "modern_cave_cheese", 8);
		this.caveLayerNoise = new CubicPerlinOctaves(seed, "modern_cave_layer", 2);
		this.spaghettiNoiseA = new CubicPerlinOctaves(seed, "modern_spag_a", 3);
		this.spaghettiNoiseB = new CubicPerlinOctaves(seed, "modern_spag_b", 3);

		this.pillarNoise = new CubicPerlinOctaves(seed, "modern_pillar", 5);
		this.pillarRarenessNoise = new CubicPerlinOctaves(seed, "modern_pillar_rare", 2);
		this.pillarThicknessNoise = new CubicPerlinOctaves(seed, "modern_pillar_thick", 2);

		this.shiftXNoise = new CubicPerlinOctaves(seed, "modern_shift_x", 6);
		this.shiftZNoise = new CubicPerlinOctaves(seed, "modern_shift_z", 6);
		this.continentsNoise = new CubicPerlinOctaves(seed, "modern_continents", 4);
		this.erosionNoise = new CubicPerlinOctaves(seed, "modern_erosion", 4);
		this.ridgesNoise = new CubicPerlinOctaves(seed, "modern_ridges", 4);

		this.lowFreqX = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodX, settings.lowNoiseOctaves);
		this.lowFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodY, settings.lowNoiseOctaves);
		this.lowFreqZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.lowNoisePeriodZ, settings.lowNoiseOctaves);

		this.highFreqX = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.highNoisePeriodX, settings.highNoiseOctaves);
		this.highFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.highNoisePeriodY, settings.highNoiseOctaves);
		this.highFreqZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.highNoisePeriodZ, settings.highNoiseOctaves);

		this.selectorFreqX = CubicPerlinOctaves.baseFrequencyFromPeriod(
			settings.selectorNoisePeriodX,
			settings.selectorNoiseOctaves
		);
		this.selectorFreqY = CubicPerlinOctaves.baseFrequencyFromPeriod(
			settings.selectorNoisePeriodY,
			settings.selectorNoiseOctaves
		);
		this.selectorFreqZ = CubicPerlinOctaves.baseFrequencyFromPeriod(
			settings.selectorNoisePeriodZ,
			settings.selectorNoiseOctaves
		);
	}

	public BigSeed seed() {
		return this.seed;
	}

	public CustomCubicSettings settings() {
		return this.settings;
	}

	/**
	 * Evaluates a world-aligned 4x8x4 density lattice region using the 1.18.2+–26.4.1 5-layer
	 * {@code NoiseRouter} density pipeline.
	 *
	 * <p>Returns {@code sizeX * sizeZ * sizeY} densities indexed {@code (ix * sizeZ + iz) * sizeY + iy}.
	 * In Layer 5 Fading Lands, {@code offset} overflow naturally propagates {@link Double#NaN} through
	 * {@code sloped_cheese} into {@code final_density}, signalling open air above {@code Y = -54} and
	 * Lava Sea at {@code Y <= -54}.
	 */
	public double[] samplePreviewLatticeRegion(
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double[] biomeBaseGrid,
		double[] biomeVarGrid,
		boolean[] outCaveCarved,
		double[] outTargetHeights
	) {
		return samplePreviewLatticeRegion(
			startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y,
			sizeX, sizeY, sizeZ,
			biomeBaseGrid, biomeVarGrid,
			outCaveCarved, outTargetHeights
		);
	}

	/**
	 * Evaluates a world-aligned lattice region with custom horizontal/vertical cell stride using
	 * the 1.18.2+–26.4.1 5-layer {@code NoiseRouter} density pipeline.
	 */
	public double[] samplePreviewLatticeRegion(
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int stepXZ,
		int stepY,
		int sizeX,
		int sizeY,
		int sizeZ,
		double[] biomeBaseGrid,
		double[] biomeVarGrid,
		boolean[] outCaveCarved,
		double[] outTargetHeights
	) {
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockY, "startBlockY");
		Objects.requireNonNull(startBlockZ, "startBlockZ");

		int colCount = sizeX * sizeZ;
		int total = colCount * sizeY;
		double[] grid = new double[total];

		NoiseRouterConfig router = this.settings.noiseRouter;
		NoiseRouterConfig.Channel fd = router.finalDensity();
		if (!fd.enabled()) {
			Arrays.fill(grid, fd.offset());
			if (outTargetHeights != null && outTargetHeights.length >= colCount) {
				Arrays.fill(outTargetHeights, 0, colCount, this.settings.heightOffset);
			}
			return grid;
		}

		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();

		// Evaluate Layer 5 (offset shift_x / shift_z -> 2D climate splines) first so full-NaN
		// Layer 5 Fading Lands regions short-circuit 3D noise evaluation with bit-exact results.
		double[] shiftXArr = new double[colCount];
		double[] shiftZArr = new double[colCount];
		this.shiftXNoise.populateNoiseArray2D(
			shiftXArr, startBlockX, startBlockZ,
			stepXZ, stepXZ,
			sizeX, sizeZ,
			OFFSET_SHIFT_FREQ_XZ, OFFSET_SHIFT_FREQ_XZ, mode
		);
		this.shiftZNoise.populateNoiseArray2D(
			shiftZArr, startBlockZ, startBlockX,
			stepXZ, stepXZ,
			sizeZ, sizeX,
			OFFSET_SHIFT_FREQ_XZ, OFFSET_SHIFT_FREQ_XZ, mode
		);

		double[] colSurfaceOffset = new double[colCount];
		double[] colFactor = new double[colCount];
		double[] colJagged = new double[colCount];
		evaluateShiftedTerrainSplines(
			startBlockX, startBlockZ, stepXZ, sizeX, sizeZ,
			shiftXArr, shiftZArr,
			biomeBaseGrid, biomeVarGrid,
			mode, router,
			colSurfaceOffset, colFactor, colJagged
		);

		boolean allNan = true;
		for (int i = 0; i < colCount; i++) {
			if (!Double.isNaN(colSurfaceOffset[i])) {
				allNan = false;
				break;
			}
		}
		if (allNan) {
			Arrays.fill(grid, Double.NaN);
			if (outTargetHeights != null && outTargetHeights.length >= colCount) {
				Arrays.fill(outTargetHeights, 0, colCount, this.settings.heightOffset);
			}
			return grid;
		}

		double[] lowArr = new double[total];
		double[] highArr = new double[total];
		double[] selArr = new double[total];

		// Layer 1 & Layer 2: old_blended_noise (171.103 XZ / 85.5515 Y; selector 2.1387875 XZ / 0.534696875 Y)
		this.lowNoise.populateNoiseArray3D(
			lowArr, startBlockX, startBlockY, startBlockZ,
			stepXZ, stepY, stepXZ,
			sizeX, sizeY, sizeZ,
			this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
		);
		this.highNoise.populateNoiseArray3D(
			highArr, startBlockX, startBlockY, startBlockZ,
			stepXZ, stepY, stepXZ,
			sizeX, sizeY, sizeZ,
			this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
		);
		this.selectorNoise.populateNoiseArray3D(
			selArr, startBlockX, startBlockY, startBlockZ,
			stepXZ, stepY, stepXZ,
			sizeX, sizeY, sizeZ,
			this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		);

		// Layer 3: cave_cheese + spaghetti/entrances
		boolean cavesEnabled = router.noiseCaves();
		double cheeseScale = router.cheeseCaveScale();
		double spagScale = router.spaghettiCaveScale();
		double noodleScale = router.noodleCaveScale();

		double[] cheeseArr = new double[total];
		double[] layerArr = new double[total];
		double[] spagAArr = new double[total];
		double[] spagBArr = new double[total];
		double[] pillarArr = new double[total];
		double[] pillarRareArr = new double[total];
		double[] pillarThickArr = new double[total];
		if (cavesEnabled) {
			this.caveCheeseNoise.populateNoiseArray3D(
				cheeseArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				CAVE_CHEESE_FREQ_XZ * cheeseScale, CAVE_CHEESE_FREQ_Y * cheeseScale, CAVE_CHEESE_FREQ_XZ * cheeseScale, mode, options
			);
			this.caveLayerNoise.populateNoiseArray3D(
				layerArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				0.032, 0.256, 0.032, mode, options
			);
			this.spaghettiNoiseA.populateNoiseArray3D(
				spagAArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				0.042 * spagScale, 0.068 * spagScale, 0.042 * spagScale, mode, options
			);
			this.spaghettiNoiseB.populateNoiseArray3D(
				spagBArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				0.042 * spagScale, 0.068 * spagScale, 0.042 * spagScale, mode, options
			);

			// Layer 4: pillar + rareness/thickness modulation
			this.pillarNoise.populateNoiseArray3D(
				pillarArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				PILLAR_FREQ_XZ, PILLAR_FREQ_Y, PILLAR_FREQ_XZ, mode, options
			);
			this.pillarRarenessNoise.populateNoiseArray3D(
				pillarRareArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				0.015, 0.015, 0.015, mode, options
			);
			this.pillarThicknessNoise.populateNoiseArray3D(
				pillarThickArr, startBlockX, startBlockY, startBlockZ,
				stepXZ, stepY, stepXZ,
				sizeX, sizeY, sizeZ,
				0.025, 0.025, 0.025, mode, options
			);
		}

		double lowFactor = this.settings.lowNoiseFactor;
		double lowOffset = this.settings.lowNoiseOffset;
		double highFactor = this.settings.highNoiseFactor;
		double highOffset = this.settings.highNoiseOffset;
		double selFactor = this.settings.selectorNoiseFactor;
		double selOffset = this.settings.selectorNoiseOffset;
		double heightOffset = this.settings.heightOffset;
		double heightScale = Math.max(8.0, this.settings.heightFactor);
		double varScale = Math.max(8.0, this.settings.heightVariationFactor) / 64.0;

		NoiseRouterConfig.Channel depthCh = router.depth();
		double depthFactor = depthCh.enabled() ? depthCh.factor() : 0.0;
		double depthOffset = depthCh.enabled() ? depthCh.offset() : 0.0;

		double startYDouble = startBlockY.doubleValue();
		boolean inOverworldFrame = Math.abs(startYDouble) <= OVERWORLD_FRAME_LIMIT_Y
			&& Math.abs(startYDouble + (double) (sizeY - 1) * stepY) <= OVERWORLD_FRAME_LIMIT_Y * 2.0;

		int idx = 0;
		for (int ix = 0; ix < sizeX; ix++) {
			for (int iz = 0; iz < sizeZ; iz++) {
				int colIdx = ix * sizeZ + iz;
				double surfOff = colSurfaceOffset[colIdx];
				double factor = colFactor[colIdx];
				double jagged = colJagged[colIdx];
				double estSurfaceY = Double.isFinite(surfOff)
					? (heightOffset + surfOff * heightScale)
					: heightOffset;
				if (outTargetHeights != null && colIdx < outTargetHeights.length) {
					outTargetHeights[colIdx] = estSurfaceY;
				}

				for (int iy = 0; iy < sizeY; iy++) {
					double wy = startYDouble + (double) iy * stepY;

					// 1. old_blended_noise (exact 4x8x4 BlendedNoise scaling)
					double low = lowArr[idx] / 512.0 * lowFactor + lowOffset;
					double high = highArr[idx] / 512.0 * highFactor + highOffset;
					double sel = selArr[idx] / 256.0 * selFactor + selOffset;
					double oldBlended = blendLowHigh(low, high, sel) / 128.0;

					// 2. Vertical depth gradient + continents/erosion/ridges spline -> sloped_cheese
					double yGrad;
					if (inOverworldFrame) {
						yGrad = (heightOffset - wy) / 128.0 * depthFactor + depthOffset;
					} else {
						double bandMidY = startYDouble + (double) (sizeY - 1) * 0.5 * stepY;
						yGrad = (bandMidY - wy) / 128.0 * depthFactor + depthOffset;
					}
					double depthVal = yGrad + surfOff;
					double jaggedTerm = jagged * Math.max(0.0, oldBlended);
					double shapedBase = 4.0 * quarterNegative((depthVal + jaggedTerm) * factor / varScale);
					double slopedCheese = shapedBase + oldBlended;

					// 3. Vanilla 1.18.2+ underground caves & pillar network
					double density;
					boolean carved = false;
					if (Double.isNaN(slopedCheese)) {
						density = Double.NaN;
					} else if (!inOverworldFrame && Math.abs(oldBlended) <= 1.0e4 && Math.abs(cheeseArr[idx]) <= 1.0e4) {
						density = wy > PLATEAU_TOP_Y ? -1.0 : 1.0;
					} else {
						double rawCheese = cheeseArr[idx] / 90.0;
						double cheeseNoise = clampKeepNaN(0.24 + rawCheese, -1.0, 1.0);
						double cheeseBias = clampKeepNaN(1.5 - 0.64 * slopedCheese, 0.0, 0.35);
						double layerNorm = layerArr[idx] / 3.0;
						double layerSq = 4.0 * layerNorm * layerNorm;
						double cheeseCave = cheeseNoise + cheeseBias + layerSq * 0.14;

						// Spaghetti / entrance tunnels
						double sA = spagAArr[idx] / 7.0;
						double sB = spagBArr[idx] / 7.0;
						double spagVal = (sA * sA + sB * sB) * 3.8 - 0.095 * noodleScale;
						double cavesMin = Math.min(cheeseCave, spagVal);

						// Layer 4 pillars: max(cavesMin, pillarRangeChoice)
						double rawPillar = pillarArr[idx] / 22.0;
						double rare = clampKeepNaN(pillarRareArr[idx] / 3.0, -1.0, 1.0) * 0.5 - 0.35;
						double thick = clampKeepNaN(pillarThickArr[idx] / 3.0 * 0.45 + 0.65, 0.0, 1.1);
						double pillarVal = (rawPillar * 2.0 + rare) * (thick * thick * thick);
						double pillarChoice = (pillarVal >= RANGE_CHOICE_MIN && pillarVal < 0.03)
							? RANGE_CHOICE_MIN
							: pillarVal;
						double undergroundDensity = cavesEnabled ? Math.max(cavesMin, pillarChoice) : 1.0;

						if (slopedCheese >= RANGE_CHOICE_MIN && slopedCheese < RANGE_CHOICE_MAX) {
							density = slopedCheese;
							if (cavesEnabled && density > 0.0 && spagVal < -0.025 && wy < estSurfaceY - 2.0) {
								density = Math.min(density, spagVal);
								carved = density <= 0.0;
							}
						} else {
							density = undergroundDensity;
							carved = cavesEnabled && density <= 0.0 && (!inOverworldFrame || wy < PLATEAU_TOP_Y - 4.0);
						}

						// Apply vanilla slideOverworld top ceiling clamp at Y = 240..256 in surface frame,
						// lifting it cleanly for Far Lands overflow when allowAbove320 is enabled.
						boolean liftOverworldTop = mode.isEnabled()
							&& options.allowAbove320()
							&& (Math.abs(oldBlended) > 1.0e4 || Math.abs(cheeseArr[idx]) > 1.0e4);
						if (inOverworldFrame && !Double.isNaN(density) && !liftOverworldTop) {
							density = applyOverworldSlide(density, wy);
							if (wy >= PLATEAU_TOP_Y - 4.0) {
								carved = false;
							}
						}
					}

					// Cap horizontal Far Lands at Y = 319 when breaking past Y=320 is disabled.
					if (!Double.isNaN(density)
						&& !options.allowAbove320()
						&& options.isCappedAbove320(startBlockY.add(BigInteger.valueOf((long) iy * stepY)), mode)) {
						density = -1.0;
						carved = false;
					}

					// Apply user NoiseRouter finalDensity scaling / offset
					if (!Double.isNaN(density)) {
						density = density * fd.factor() + fd.offset();
					}

					if (outCaveCarved != null && idx < outCaveCarved.length) {
						outCaveCarved[idx] = carved && !Double.isNaN(density) && density <= 0.0;
					}
					grid[idx] = density;
					idx++;
				}
			}
		}
		return grid;
	}

	/**
	 * Evaluates a single arbitrary-precision world point by trilinearly interpolating its enclosing
	 * world-aligned 4x8x4 NoiseRouter density cell.
	 */
	public double samplePoint(
		BigInteger worldX,
		BigInteger worldY,
		BigInteger worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		BigInteger startX = worldX.shiftRight(2).shiftLeft(2);
		BigInteger startY = worldY.shiftRight(3).shiftLeft(3);
		BigInteger startZ = worldZ.shiftRight(2).shiftLeft(2);
		double tx = Math.max(0.0, Math.min(1.0, worldX.subtract(startX).doubleValue() * 0.25));
		double ty = Math.max(0.0, Math.min(1.0, worldY.subtract(startY).doubleValue() * 0.125));
		double tz = Math.max(0.0, Math.min(1.0, worldZ.subtract(startZ).doubleValue() * 0.25));
		double[] bBase = { biomeBaseHeight, biomeBaseHeight, biomeBaseHeight, biomeBaseHeight };
		double[] bVar = { biomeHeightVariation, biomeHeightVariation, biomeHeightVariation, biomeHeightVariation };
		double[] cell = samplePreviewLatticeRegion(startX, startY, startZ, 2, 2, 2, bBase, bVar, null, null);
		double d00 = lerp(ty, cell[0], cell[1]);
		double d01 = lerp(ty, cell[2], cell[3]);
		double d10 = lerp(ty, cell[4], cell[5]);
		double d11 = lerp(ty, cell[6], cell[7]);
		return lerp(tz, lerp(tx, d00, d10), lerp(tx, d01, d11));
	}

	private static double lerp(double t, double a, double b) {
		return a + t * (b - a);
	}

	private void evaluateShiftedTerrainSplines(
		BigInteger startBlockX,
		BigInteger startBlockZ,
		int stepXZ,
		int sizeX,
		int sizeZ,
		double[] shiftXArr,
		double[] shiftZArr,
		double[] biomeBaseGrid,
		double[] biomeVarGrid,
		FarLandsMode mode,
		NoiseRouterConfig router,
		double[] outSurfaceOffset,
		double[] outFactor,
		double[] outJagged
	) {
		NoiseRouterConfig.Channel contCh = router.continents();
		NoiseRouterConfig.Channel erosCh = router.erosion();
		NoiseRouterConfig.Channel ridgeCh = router.ridges();

		double contFreqX = 0.0045 * contCh.scaleX();
		double contFreqZ = 0.0045 * contCh.scaleZ();
		double erosFreqX = 0.0075 * erosCh.scaleX();
		double erosFreqZ = 0.0075 * erosCh.scaleZ();
		double ridgeFreqX = 0.0125 * ridgeCh.scaleX();
		double ridgeFreqZ = 0.0125 * ridgeCh.scaleZ();

		boolean exactOff = mode == FarLandsMode.OFF;
		double baseContX = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockX.doubleValue() * contFreqX, mode);
		double baseContZ = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockZ.doubleValue() * contFreqZ, mode);
		double baseErosX = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockX.doubleValue() * erosFreqX, mode);
		double baseErosZ = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockZ.doubleValue() * erosFreqZ, mode);
		double baseRidgeX = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockX.doubleValue() * ridgeFreqX, mode);
		double baseRidgeZ = exactOff ? 0.0 : CubicPerlinOctaves.applyOverflowWrap(startBlockZ.doubleValue() * ridgeFreqZ, mode);

		double offBaseX = exactOff ? startBlockX.and(BigInteger.valueOf(0x3FFFFFL)).doubleValue() : 0.0;
		double offBaseZ = exactOff ? startBlockZ.and(BigInteger.valueOf(0x3FFFFFL)).doubleValue() : 0.0;

		for (int ix = 0; ix < sizeX; ix++) {
			double relX = (double) ix * stepXZ;
			for (int iz = 0; iz < sizeZ; iz++) {
				int colIdx = ix * sizeZ + iz;
				double relZ = (double) iz * stepXZ;

				// shift_x / shift_z: small [-0.22..+0.22] noise-space warp on normal terrain,
				// naturally explodes at Layer 5 (16,873,997,408 32-bit / 2.4317991e27 64-bit).
				double shiftX = shiftXArr[colIdx] / 63.0 * 0.35;
				double shiftZ = shiftZArr[iz * sizeX + ix] / 63.0 * 0.35;

				double cont = 0.0;
				double eros = 0.0;
				double ridge = 0.0;

				if (contCh.enabled()) {
					double sx = exactOff ? (offBaseX + relX) * contFreqX + shiftX : (baseContX + relX * contFreqX + shiftX);
					double sz = exactOff ? (offBaseZ + relZ) * contFreqZ + shiftZ : (baseContZ + relZ * contFreqZ + shiftZ);
					double rawC = this.continentsNoise.sample2D(sx, sz, 1.0, 1.0, mode) / 15.0;
					cont = rawC * contCh.factor() + contCh.offset();
				}
				if (erosCh.enabled()) {
					double sx = exactOff ? (offBaseX + relX) * erosFreqX + shiftX : (baseErosX + relX * erosFreqX + shiftX);
					double sz = exactOff ? (offBaseZ + relZ) * erosFreqZ + shiftZ : (baseErosZ + relZ * erosFreqZ + shiftZ);
					double rawE = this.erosionNoise.sample2D(sx, sz, 1.0, 1.0, mode) / 15.0;
					eros = rawE * erosCh.factor() + erosCh.offset();
				}
				if (ridgeCh.enabled()) {
					double sx = exactOff ? (offBaseX + relX) * ridgeFreqX + shiftX : (baseRidgeX + relX * ridgeFreqX + shiftX);
					double sz = exactOff ? (offBaseZ + relZ) * ridgeFreqZ + shiftZ : (baseRidgeZ + relZ * ridgeFreqZ + shiftZ);
					double rawR = this.ridgesNoise.sample2D(sx, sz, 1.0, 1.0, mode) / 15.0;
					ridge = rawR * ridgeCh.factor() + ridgeCh.offset();
				}

				// Nested cubic spline evaluation over shifted (continents, erosion, ridges):
				// - On normal terrain (|cont|, |eros|, |ridge| <= 1.5): smooth modern 1.18+ landforms.
				// - In Layer 5 Fading Lands: overflowed shift_x/shift_z drives shifted noise into nested
				//   cubic overflow -> Double.NaN (gradual fade in 32-bit BETA_1_7_3, abrupt halt in 64-bit).
				double contCube = cont * cont * cont;
				double erosCube = eros * eros * eros;
				double splineCheck = contCube * erosCube + ridge * ridge * ridge;
				if (!Double.isFinite(shiftX) || !Double.isFinite(shiftZ) || !Double.isFinite(splineCheck)) {
					outSurfaceOffset[colIdx] = Double.NaN;
					outFactor[colIdx] = Double.NaN;
					outJagged[colIdx] = Double.NaN;
					continue;
				}

				double biomeBase = (biomeBaseGrid != null && colIdx < biomeBaseGrid.length) ? biomeBaseGrid[colIdx] : 0.125;
				double biomeVar = (biomeVarGrid != null && colIdx < biomeVarGrid.length) ? biomeVarGrid[colIdx] : 0.05;

				double cClamped = clampKeepNaN(cont, -1.0, 1.0);
				double eClamped = clampKeepNaN(eros, -1.0, 1.0);
				double pv = 1.0 - Math.abs(3.0 * Math.abs(clampKeepNaN(ridge, -1.0, 1.0)) - 2.0);
				double mountainMask = Math.max(0.0, cClamped + 0.1) * Math.max(0.0, 0.45 - eClamped);

				double modernOffset = biomeBase * 0.24
					+ cClamped * 0.18
					+ mountainMask * (0.28 + Math.max(0.0, pv) * 0.42);
				double factor = Math.max(1.2, 4.6 - biomeVar * 2.2 - mountainMask * 2.0);
				double jagged = Math.max(0.0, mountainMask * Math.max(0.0, pv - 0.15) * 1.4);

				outSurfaceOffset[colIdx] = modernOffset;
				outFactor[colIdx] = factor;
				outJagged[colIdx] = jagged;
			}
		}
	}

	private static double applyOverworldSlide(double density, double wy) {
		double result = density;
		if (wy >= PLATEAU_TOP_Y) {
			return SLIDE_TOP_TARGET;
		}
		if (wy > SLIDE_TOP_START_Y) {
			double t = (PLATEAU_TOP_Y - wy) / (PLATEAU_TOP_Y - SLIDE_TOP_START_Y);
			double clampedD = Math.max(-64.0, Math.min(64.0, result));
			result = SLIDE_TOP_TARGET + t * (clampedD - SLIDE_TOP_TARGET);
		}
		if (wy < -48.0) {
			double t = Math.max(0.0, Math.min(1.0, (-48.0 - wy) / 16.0));
			double clampedD = Math.max(-64.0, Math.min(64.0, result));
			result = clampedD + t * (0.1171875 - clampedD);
		}
		return result;
	}

	private static double quarterNegative(double v) {
		return v > 0.0 ? v : v * 0.25;
	}

	private static double blendLowHigh(double low, double high, double selRaw) {
		if (Double.isNaN(selRaw)) {
			return Double.NaN;
		}
		if (selRaw < 0.0) {
			return low;
		}
		if (selRaw > 1.0) {
			return high;
		}
		return low + (high - low) * selRaw;
	}

	private static double clampKeepNaN(double v, double min, double max) {
		if (Double.isNaN(v)) {
			return Double.NaN;
		}
		return Math.max(min, Math.min(max, v));
	}
}
