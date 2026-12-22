package org.cloudandx.cubic_bigint.worldgen.noise;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;

/**
 * Thread-safe 3D terrain density sampler for Custom Cubic worlds using authentic Beta 1.7.3 /
 * 1.8–1.12.2 Low, High, Selector, and Depth Perlin octave arrays, arbitrary-precision
 * {@link BigSeed} stream derivation, optional 3D noise caves, and preview helpers.
 */
public final class CubicTerrainSampler {
	public static final int CELL_SIZE_XZ = 4;
	public static final int CELL_SIZE_Y = 8;

	private static final double CAVE_MAX_ABS_DENSITY = 1000.0;

	private final BigSeed seed;
	private final CustomCubicSettings settings;
	private final CubicPerlinOctaves lowNoise;
	private final CubicPerlinOctaves highNoise;
	private final CubicPerlinOctaves selectorNoise;
	private final CubicPerlinOctaves depthNoise;
	private final CubicPerlinOctaves cheeseCaveNoise;
	private final CubicPerlinOctaves spaghettiCaveNoiseA;
	private final CubicPerlinOctaves spaghettiCaveNoiseB;

	private final double lowFreqX;
	private final double lowFreqY;
	private final double lowFreqZ;
	private final double highFreqX;
	private final double highFreqY;
	private final double highFreqZ;
	private final double selectorFreqX;
	private final double selectorFreqY;
	private final double selectorFreqZ;
	private final double depthFreqX;
	private final double depthFreqZ;

	public CubicTerrainSampler(long worldSeed, CustomCubicSettings settings) {
		this(
			BigSeed.ofLong(worldSeed),
			settings,
			new CubicPerlinOctaves(worldSeed ^ 0x5DEECE66DL, settings.lowNoiseOctaves),
			new CubicPerlinOctaves(worldSeed ^ 0xBB20B4600A69L, settings.highNoiseOctaves),
			new CubicPerlinOctaves(worldSeed ^ 0x1337C0DECAFEBABEL, settings.selectorNoiseOctaves),
			new CubicPerlinOctaves(worldSeed ^ 0x4F1BBCDCBFA54001L, settings.depthNoiseOctaves),
			new CubicPerlinOctaves(worldSeed ^ 0x7A2B1C3D4E5F6071L, 4),
			new CubicPerlinOctaves(worldSeed ^ 0x243F6A8885A308D3L, 3),
			new CubicPerlinOctaves(worldSeed ^ 0x13198A2E03707344L, 3)
		);
	}

	/**
	 * Constructs a sampler from an arbitrary-precision {@link BigSeed}, deriving independent
	 * domain-separated SHA-256 octave streams so every bit of arbitrarily large seeds affects terrain.
	 */
	public CubicTerrainSampler(BigSeed seed, CustomCubicSettings settings) {
		this(
			Objects.requireNonNull(seed, "seed"),
			Objects.requireNonNull(settings, "settings"),
			new CubicPerlinOctaves(seed, "low", settings.lowNoiseOctaves),
			new CubicPerlinOctaves(seed, "high", settings.highNoiseOctaves),
			new CubicPerlinOctaves(seed, "selector", settings.selectorNoiseOctaves),
			new CubicPerlinOctaves(seed, "depth", settings.depthNoiseOctaves),
			new CubicPerlinOctaves(seed, "cheese", 4),
			new CubicPerlinOctaves(seed, "spagA", 3),
			new CubicPerlinOctaves(seed, "spagB", 3)
		);
	}

	private CubicTerrainSampler(
		BigSeed seed,
		CustomCubicSettings settings,
		CubicPerlinOctaves lowNoise,
		CubicPerlinOctaves highNoise,
		CubicPerlinOctaves selectorNoise,
		CubicPerlinOctaves depthNoise,
		CubicPerlinOctaves cheeseCaveNoise,
		CubicPerlinOctaves spaghettiCaveNoiseA,
		CubicPerlinOctaves spaghettiCaveNoiseB
	) {
		this.seed = Objects.requireNonNull(seed, "seed");
		this.settings = Objects.requireNonNull(settings, "settings");
		this.lowNoise = lowNoise;
		this.highNoise = highNoise;
		this.selectorNoise = selectorNoise;
		this.depthNoise = depthNoise;
		this.cheeseCaveNoise = cheeseCaveNoise;
		this.spaghettiCaveNoiseA = spaghettiCaveNoiseA;
		this.spaghettiCaveNoiseB = spaghettiCaveNoiseB;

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

		this.depthFreqX = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.depthNoisePeriodX, settings.depthNoiseOctaves);
		this.depthFreqZ = CubicPerlinOctaves.baseFrequencyFromPeriod(settings.depthNoisePeriodZ, settings.depthNoiseOctaves);
	}

	public BigSeed seed() {
		return this.seed;
	}

	public CustomCubicSettings settings() {
		return this.settings;
	}

	/**
	 * Evaluates raw 3D terrain density at exact BigInteger block coordinates. Positive values are
	 * solid terrain; negative or NaN values are air/fluid.
	 */
	public double sampleDensity(
		BigInteger blockX,
		BigInteger blockY,
		BigInteger blockZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		HistoricalFarLandsNoise.HistoricalNoiseEngine historical = HistoricalFarLandsNoise.engineFor(this.settings.farLandsMode);
		if (historical != null) {
			return historical.sampleDensity(
				this.seed, this.settings,
				SparseBigInt.of(blockX), SparseBigInt.of(blockY), SparseBigInt.of(blockZ),
				biomeBaseHeight, biomeHeightVariation
			);
		}
		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		if (options.isCappedAbove320(blockY, mode)) {
			return -1.0;
		}
		double low = this.lowNoise.sample3D(blockX, blockY, blockZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options)
			/ 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
		double high = this.highNoise.sample3D(blockX, blockY, blockZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options)
			/ 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
		double selRaw = this.selectorNoise.sample3D(
			blockX, blockY, blockZ, this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		) / 256.0 * this.settings.selectorNoiseFactor + this.settings.selectorNoiseOffset;

		double depth = shapeDepth(
			this.depthNoise.sample2D(blockX, blockZ, this.depthFreqX, this.depthFreqZ, mode)
				/ 8000.0 * this.settings.depthNoiseFactor + this.settings.depthNoiseOffset
		);

		double blended = blendLowHigh(low, high, selRaw);
		double targetHeight = computeTargetHeight(biomeBaseHeight, depth);
		double variation = computeVariation(biomeHeightVariation);

		double yVal = blockY.doubleValue();
		double density = combineDensity(blended, yVal, targetHeight, variation);

		if (shouldApplyNoiseCaves(density)) {
			density = applyNoiseCaves(blockX, blockY, blockZ, density, yVal, targetHeight);
		}
		return density;
	}

	/**
	 * SparseBigInt overload of {@link #sampleDensity} supporting arbitrary coordinates up to {@code 2^(2^60)}.
	 */
	public double sampleDensity(
		SparseBigInt blockX,
		SparseBigInt blockY,
		SparseBigInt blockZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		Objects.requireNonNull(blockX, "blockX");
		Objects.requireNonNull(blockY, "blockY");
		Objects.requireNonNull(blockZ, "blockZ");
		HistoricalFarLandsNoise.HistoricalNoiseEngine historical = HistoricalFarLandsNoise.engineFor(this.settings.farLandsMode);
		if (historical != null) {
			return historical.sampleDensity(
				this.seed, this.settings,
				blockX, blockY, blockZ,
				biomeBaseHeight, biomeHeightVariation
			);
		}
		if (blockX.bitLength() <= 1023L && blockY.bitLength() <= 1023L && blockZ.bitLength() <= 1023L) {
			return sampleDensity(
				blockX.toBigInteger(), blockY.toBigInteger(), blockZ.toBigInteger(),
				biomeBaseHeight, biomeHeightVariation
			);
		}
		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		if (options.isCappedAbove320(blockY, mode)) {
			return -1.0;
		}
		double low = this.lowNoise.sample3D(blockX, blockY, blockZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options)
			/ 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
		double high = this.highNoise.sample3D(blockX, blockY, blockZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options)
			/ 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
		double selRaw = this.selectorNoise.sample3D(
			blockX, blockY, blockZ, this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		) / 256.0 * this.settings.selectorNoiseFactor + this.settings.selectorNoiseOffset;

		double depth = shapeDepth(
			this.depthNoise.sample2D(blockX, blockZ, this.depthFreqX, this.depthFreqZ, mode)
				/ 8000.0 * this.settings.depthNoiseFactor + this.settings.depthNoiseOffset
		);

		double blended = blendLowHigh(low, high, selRaw);
		double targetHeight = computeTargetHeight(biomeBaseHeight, depth);
		double variation = computeVariation(biomeHeightVariation);

		double yVal = blockY.doubleValue();
		double density = combineDensity(blended, yVal, targetHeight, variation);

		if (shouldApplyNoiseCaves(density)
			&& blockX.fitsInBigInteger()
			&& blockY.fitsInBigInteger()
			&& blockZ.fitsInBigInteger()) {
			density = applyNoiseCaves(
				blockX.toBigInteger(), blockY.toBigInteger(), blockZ.toBigInteger(),
				density, yVal, targetHeight
			);
		}
		return density;
	}

	/**
	 * Samples a 4x8x4-spaced 3D density lattice region using exact Beta 1.7.3 / 1.8–1.12.2
	 * {@link CubicPerlinOctaves#populateNoiseArray3D} and {@link CubicPerlinOctaves#populateNoiseArray2D}.
	 *
	 * <p>{@code biomeBaseGrid} and {@code biomeVarGrid} must have length {@code >= sizeX * sizeZ}
	 * indexed {@code ix * sizeZ + iz}. Output has length {@code sizeX * sizeZ * sizeY} indexed
	 * {@code (ix * sizeZ + iz) * sizeY + iy}.
	 */
	public double[] sampleLatticeRegion(
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double[] biomeBaseGrid,
		double[] biomeVarGrid
	) {
		return sampleLatticeRegionInternal(
			startBlockX, startBlockY, startBlockZ,
			sizeX, sizeY, sizeZ,
			biomeBaseGrid, biomeVarGrid,
			false, null, null
		);
	}

	/**
	 * SparseBigInt overload of {@link #sampleLatticeRegion} supporting arbitrary coordinates up to
	 * {@code 2^(2^60)} without dense {@link BigInteger} conversion.
	 */
	public double[] sampleLatticeRegion(
		SparseBigInt startBlockX,
		SparseBigInt startBlockY,
		SparseBigInt startBlockZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double[] biomeBaseGrid,
		double[] biomeVarGrid
	) {
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockY, "startBlockY");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(biomeBaseGrid, "biomeBaseGrid");
		Objects.requireNonNull(biomeVarGrid, "biomeVarGrid");

		HistoricalFarLandsNoise.HistoricalNoiseEngine historical = HistoricalFarLandsNoise.engineFor(this.settings.farLandsMode);
		if (historical != null) {
			return historical.sampleLatticeRegion(
				this.seed, this.settings,
				startBlockX, startBlockY, startBlockZ,
				sizeX, sizeY, sizeZ,
				biomeBaseGrid, biomeVarGrid
			);
		}

		if (startBlockX.bitLength() <= 1023L && startBlockY.bitLength() <= 1023L && startBlockZ.bitLength() <= 1023L) {
			return sampleLatticeRegionInternal(
				startBlockX.toBigInteger(), startBlockY.toBigInteger(), startBlockZ.toBigInteger(),
				sizeX, sizeY, sizeZ,
				biomeBaseGrid, biomeVarGrid,
				false, null, null
			);
		}

		int colCount = sizeX * sizeZ;
		int total = colCount * sizeY;
		if (biomeBaseGrid.length < colCount || biomeVarGrid.length < colCount) {
			throw new IllegalArgumentException("Biome grids too small for " + sizeX + "x" + sizeZ);
		}
		double[] grid = new double[total];

		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		double[] lowArr = new double[total];
		double[] highArr = new double[total];
		double[] selArr = new double[total];
		double[] depthArr = new double[colCount];

		this.lowNoise.populateNoiseArray3D(
			lowArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
		);
		this.highNoise.populateNoiseArray3D(
			highArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
		);
		this.selectorNoise.populateNoiseArray3D(
			selArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		);
		this.depthNoise.populateNoiseArray2D(
			depthArr, startBlockX, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_XZ,
			sizeX, sizeZ,
			this.depthFreqX, this.depthFreqZ, mode
		);

		double lowFactor = this.settings.lowNoiseFactor;
		double lowOffset = this.settings.lowNoiseOffset;
		double highFactor = this.settings.highNoiseFactor;
		double highOffset = this.settings.highNoiseOffset;
		double selFactor = this.settings.selectorNoiseFactor;
		double selOffset = this.settings.selectorNoiseOffset;
		double depthFactor = this.settings.depthNoiseFactor;
		double depthOffset = this.settings.depthNoiseOffset;

		boolean cavesEnabled = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC
			&& this.settings.noiseRouter.noiseCaves()
			&& startBlockX.fitsInBigInteger()
			&& startBlockY.fitsInBigInteger()
			&& startBlockZ.fitsInBigInteger();
		BigInteger denseStartX = cavesEnabled ? startBlockX.toBigInteger() : null;
		BigInteger denseStartY = cavesEnabled ? startBlockY.toBigInteger() : null;
		BigInteger denseStartZ = cavesEnabled ? startBlockZ.toBigInteger() : null;
		double startYDouble = startBlockY.doubleValue();

		int idx = 0;
		for (int ix = 0; ix < sizeX; ix++) {
			BigInteger bigX = cavesEnabled ? denseStartX.add(BigInteger.valueOf((long) ix * CELL_SIZE_XZ)) : null;
			for (int iz = 0; iz < sizeZ; iz++) {
				int colIdx = ix * sizeZ + iz;
				double shapedDepth = shapeDepth(depthArr[colIdx] / 8000.0 * depthFactor + depthOffset);
				double targetHeight = computeTargetHeight(biomeBaseGrid[colIdx], shapedDepth);
				double variation = computeVariation(biomeVarGrid[colIdx]);
				BigInteger bigZ = cavesEnabled ? denseStartZ.add(BigInteger.valueOf((long) iz * CELL_SIZE_XZ)) : null;

				for (int iy = 0; iy < sizeY; iy++) {
					double low = lowArr[idx] / 512.0 * lowFactor + lowOffset;
					double high = highArr[idx] / 512.0 * highFactor + highOffset;
					double sel = selArr[idx] / 256.0 * selFactor + selOffset;

					double blended = blendLowHigh(low, high, sel);
					double wy = startYDouble + (double) iy * CELL_SIZE_Y;
					double density = (!options.allowAbove320()
						&& options.isCappedAbove320(startBlockY.add((long) iy * CELL_SIZE_Y), mode))
						? -1.0
						: combineDensity(blended, wy, targetHeight, variation);

					if (cavesEnabled && density > 0.0 && Double.isFinite(density) && Math.abs(density) <= CAVE_MAX_ABS_DENSITY) {
						density = applyNoiseCaves(
							bigX,
							denseStartY.add(BigInteger.valueOf((long) iy * CELL_SIZE_Y)),
							bigZ,
							density,
							wy,
							targetHeight
						);
					}
					grid[idx] = density;
					idx++;
				}
			}
		}
		return grid;
	}

	/**
	 * Preview variant of {@link #sampleLatticeRegion} using the identical 4x8x4 Perlin array path
	 * while optionally applying NoiseRouter {@code finalDensity} scaling/offset (when not in
	 * {@link GeneratorMode#CLASSIC_CUBIC}) and recording cave-carved flags and column target heights.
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
		return sampleLatticeRegionInternal(
			startBlockX, startBlockY, startBlockZ,
			sizeX, sizeY, sizeZ,
			biomeBaseGrid, biomeVarGrid,
			true, outCaveCarved, outTargetHeights
		);
	}

	private double[] sampleLatticeRegionInternal(
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double[] biomeBaseGrid,
		double[] biomeVarGrid,
		boolean applyPreviewFinalDensity,
		boolean[] outCaveCarved,
		double[] outTargetHeights
	) {
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockY, "startBlockY");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(biomeBaseGrid, "biomeBaseGrid");
		Objects.requireNonNull(biomeVarGrid, "biomeVarGrid");

		int colCount = sizeX * sizeZ;
		int total = colCount * sizeY;
		if (biomeBaseGrid.length < colCount || biomeVarGrid.length < colCount) {
			throw new IllegalArgumentException("Biome grids too small for " + sizeX + "x" + sizeZ);
		}

		HistoricalFarLandsNoise.HistoricalNoiseEngine historical = HistoricalFarLandsNoise.engineFor(this.settings.farLandsMode);
		if (historical != null) {
			if (outTargetHeights != null && outTargetHeights.length >= colCount) {
				for (int c = 0; c < colCount; c++) {
					outTargetHeights[c] = computeTargetHeight(biomeBaseGrid[c], 0.0);
				}
			}
			return historical.sampleLatticeRegion(
				this.seed, this.settings,
				SparseBigInt.of(startBlockX), SparseBigInt.of(startBlockY), SparseBigInt.of(startBlockZ),
				sizeX, sizeY, sizeZ,
				biomeBaseGrid, biomeVarGrid
			);
		}

		double[] grid = new double[total];

		boolean modernMode = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC;
		var fd = this.settings.noiseRouter.finalDensity();
		if (applyPreviewFinalDensity && modernMode && !fd.enabled()) {
			Arrays.fill(grid, fd.offset());
			if (outTargetHeights != null && outTargetHeights.length >= colCount) {
				for (int c = 0; c < colCount; c++) {
					outTargetHeights[c] = computeTargetHeight(biomeBaseGrid[c], 0.0);
				}
			}
			return grid;
		}

		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		double[] lowArr = new double[total];
		double[] highArr = new double[total];
		double[] selArr = new double[total];
		double[] depthArr = new double[colCount];

		this.lowNoise.populateNoiseArray3D(
			lowArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
		);
		this.highNoise.populateNoiseArray3D(
			highArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
		);
		this.selectorNoise.populateNoiseArray3D(
			selArr, startBlockX, startBlockY, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_Y, CELL_SIZE_XZ,
			sizeX, sizeY, sizeZ,
			this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		);
		this.depthNoise.populateNoiseArray2D(
			depthArr, startBlockX, startBlockZ,
			CELL_SIZE_XZ, CELL_SIZE_XZ,
			sizeX, sizeZ,
			this.depthFreqX, this.depthFreqZ, mode
		);

		double lowFactor = this.settings.lowNoiseFactor;
		double lowOffset = this.settings.lowNoiseOffset;
		double highFactor = this.settings.highNoiseFactor;
		double highOffset = this.settings.highNoiseOffset;
		double selFactor = this.settings.selectorNoiseFactor;
		double selOffset = this.settings.selectorNoiseOffset;
		double depthFactor = this.settings.depthNoiseFactor;
		double depthOffset = this.settings.depthNoiseOffset;

		boolean cavesEnabled = modernMode
			&& this.settings.noiseRouter.noiseCaves()
			&& (!applyPreviewFinalDensity || Math.abs(fd.factor()) >= 1.0e-6);
		boolean smallCoords = startBlockX.bitLength() <= 40
			&& startBlockY.bitLength() <= 40
			&& startBlockZ.bitLength() <= 40;
		double startXDouble = startBlockX.doubleValue();
		double startYDouble = startBlockY.doubleValue();
		double startZDouble = startBlockZ.doubleValue();

		int idx = 0;
		for (int ix = 0; ix < sizeX; ix++) {
			BigInteger bigX = (cavesEnabled && !smallCoords) ? startBlockX.add(BigInteger.valueOf((long) ix * CELL_SIZE_XZ)) : null;
			double worldXDouble = startXDouble + (double) ix * CELL_SIZE_XZ;

			for (int iz = 0; iz < sizeZ; iz++) {
				int colIdx = ix * sizeZ + iz;
				double shapedDepth = shapeDepth(depthArr[colIdx] / 8000.0 * depthFactor + depthOffset);
				double targetHeight = computeTargetHeight(biomeBaseGrid[colIdx], shapedDepth);
				double variation = computeVariation(biomeVarGrid[colIdx]);
				if (outTargetHeights != null && colIdx < outTargetHeights.length) {
					outTargetHeights[colIdx] = targetHeight;
				}
				double caveCeiling = applyPreviewFinalDensity && modernMode
					? targetHeight + (fd.offset() / 6.0) * variation
					: targetHeight;

				BigInteger bigZ = (cavesEnabled && !smallCoords) ? startBlockZ.add(BigInteger.valueOf((long) iz * CELL_SIZE_XZ)) : null;
				double worldZDouble = startZDouble + (double) iz * CELL_SIZE_XZ;

				for (int iy = 0; iy < sizeY; iy++) {
					double low = lowArr[idx] / 512.0 * lowFactor + lowOffset;
					double high = highArr[idx] / 512.0 * highFactor + highOffset;
					double sel = selArr[idx] / 256.0 * selFactor + selOffset;

					double blended = blendLowHigh(low, high, sel);
					double wy = startYDouble + (double) iy * CELL_SIZE_Y;
					double density = (!options.allowAbove320()
						&& options.isCappedAbove320(startBlockY.add(BigInteger.valueOf((long) iy * CELL_SIZE_Y)), mode))
						? -1.0
						: combineDensity(blended, wy, targetHeight, variation);

					if (applyPreviewFinalDensity && modernMode) {
						density = density * fd.factor() + fd.offset() * 8.0;
					}

					if (cavesEnabled && density > 0.0 && Double.isFinite(density) && Math.abs(density) <= CAVE_MAX_ABS_DENSITY) {
						double carved = smallCoords
							? applyNoiseCavesDouble(worldXDouble, wy, worldZDouble, density, caveCeiling)
							: applyNoiseCaves(
								bigX,
								startBlockY.add(BigInteger.valueOf((long) iy * CELL_SIZE_Y)),
								bigZ,
								density,
								wy,
								caveCeiling
							);
						if (outCaveCarved != null && idx < outCaveCarved.length && carved <= 0.0) {
							outCaveCarved[idx] = true;
						}
						density = carved;
					}

					grid[idx] = density;
					idx++;
				}
			}
		}
		return grid;
	}

	/**
	 * Samples a 5 x (cellsY + 1) x 5 density grid on the 4x8x4 Beta 1.7.3 noise lattice for a 16xHx16 chunk.
	 */
	public double[] sampleChunkLattice(
		BigInteger chunkMinBlockX,
		BigInteger chunkMinBlockY,
		BigInteger chunkMinBlockZ,
		int blockHeight,
		double[] biomeBaseHeights5x5,
		double[] biomeVariations5x5
	) {
		int cellsX = 16 / CELL_SIZE_XZ;
		int cellsZ = 16 / CELL_SIZE_XZ;
		int cellsY = Math.max(1, (blockHeight + CELL_SIZE_Y - 1) / CELL_SIZE_Y);
		return sampleLatticeRegion(
			chunkMinBlockX,
			chunkMinBlockY,
			chunkMinBlockZ,
			cellsX + 1,
			cellsY + 1,
			cellsZ + 1,
			biomeBaseHeights5x5,
			biomeVariations5x5
		);
	}

	/**
	 * Cached per-column terrain height parameters shared across all Y samples at a given (X, Z).
	 */
	public record PreviewColumn(double depth, double targetHeight, double variation) {
	}

	/**
	 * Reusable mutable holder for preview density sampling so tight render loops avoid heap churn.
	 */
	public static final class PreviewSample {
		public double baseDensity;
		public double finalDensity;
		public boolean carvedByCave;
		public double targetHeight;

		void set(double baseDensity, double finalDensity, boolean carvedByCave, double targetHeight) {
			this.baseDensity = baseDensity;
			this.finalDensity = finalDensity;
			this.carvedByCave = carvedByCave;
			this.targetHeight = targetHeight;
		}
	}

	/**
	 * Evaluates a fast double-precision 2D slice (Z = 0) for the live Customize GUI terrain preview,
	 * including NoiseRouter finalDensity scaling/offset and 3D noise caves when enabled.
	 */
	public double samplePreviewDensity(
		double worldX,
		double worldY,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		PreviewColumn column = preparePreviewColumnDouble(worldX, 0.0, biomeBaseHeight, biomeHeightVariation);
		return samplePreviewInColumnDouble(worldX, worldY, 0.0, column, null);
	}

	/**
	 * Evaluates 3D preview density at exact BigInteger block coordinates, supporting natural overflow
	 * at FarLands, Further Lands, Fringe Lands, and Sky FarLands, plus NoiseRouter finalDensity and
	 * 3D noise caves.
	 */
	public double samplePreviewDensityAt(
		BigInteger worldX,
		BigInteger worldY,
		BigInteger worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		PreviewColumn column = preparePreviewColumn(worldX, worldZ, biomeBaseHeight, biomeHeightVariation);
		return samplePreviewInColumn(worldX, worldY, worldZ, column, null);
	}

	/**
	 * Precomputes column-constant depth, targetHeight, and variation at exact BigInteger (X, Z).
	 */
	public PreviewColumn preparePreviewColumn(
		BigInteger worldX,
		BigInteger worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		double rawDepth = this.depthNoise.sample2D(worldX, worldZ, this.depthFreqX, this.depthFreqZ, this.settings.farLandsMode)
			/ 8000.0 * this.settings.depthNoiseFactor + this.settings.depthNoiseOffset;
		double depth = shapeDepth(rawDepth);
		return new PreviewColumn(depth, computeTargetHeight(biomeBaseHeight, depth), computeVariation(biomeHeightVariation));
	}

	/**
	 * Precomputes column-constant depth, targetHeight, and variation using double precision (X, Z).
	 */
	public PreviewColumn preparePreviewColumnDouble(
		double worldX,
		double worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation
	) {
		double rawDepth = this.depthNoise.sample2D(worldX, worldZ, this.depthFreqX, this.depthFreqZ, this.settings.farLandsMode)
			/ 8000.0 * this.settings.depthNoiseFactor + this.settings.depthNoiseOffset;
		double depth = shapeDepth(rawDepth);
		return new PreviewColumn(depth, computeTargetHeight(biomeBaseHeight, depth), computeVariation(biomeHeightVariation));
	}

	/**
	 * Samples preview density at exact BigInteger (X, Y, Z) reusing a precomputed column.
	 */
	public double samplePreviewInColumn(
		BigInteger worldX,
		BigInteger worldY,
		BigInteger worldZ,
		PreviewColumn column,
		PreviewSample out
	) {
		boolean modernMode = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC;
		var fd = this.settings.noiseRouter.finalDensity();
		if (modernMode && !fd.enabled()) {
			double flat = fd.offset();
			if (out != null) {
				out.set(flat, flat, false, column.targetHeight());
			}
			return flat;
		}

		double baseDensity = sampleBaseDensityInColumn(worldX, worldY, worldZ, column, modernMode);
		double finalDensity = baseDensity;
		boolean carvedByCave = false;
		if (modernMode
			&& this.settings.noiseRouter.noiseCaves()
			&& Math.abs(fd.factor()) >= 1.0e-6
			&& baseDensity > 0.0
			&& Double.isFinite(baseDensity)
			&& Math.abs(baseDensity) <= CAVE_MAX_ABS_DENSITY) {
			double caveCeiling = column.targetHeight() + (fd.offset() / 6.0) * column.variation();
			finalDensity = applyNoiseCaves(worldX, worldY, worldZ, baseDensity, worldY.doubleValue(), caveCeiling);
			carvedByCave = finalDensity <= 0.0;
		}
		if (out != null) {
			out.set(baseDensity, finalDensity, carvedByCave, column.targetHeight());
		}
		return finalDensity;
	}

	/**
	 * Samples preview density at double-precision (X, Y, Z) reusing a precomputed column.
	 */
	public double samplePreviewInColumnDouble(
		double worldX,
		double worldY,
		double worldZ,
		PreviewColumn column,
		PreviewSample out
	) {
		boolean modernMode = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC;
		var fd = this.settings.noiseRouter.finalDensity();
		if (modernMode && !fd.enabled()) {
			double flat = fd.offset();
			if (out != null) {
				out.set(flat, flat, false, column.targetHeight());
			}
			return flat;
		}

		double baseDensity = sampleBaseDensityInColumnDouble(worldX, worldY, worldZ, column, modernMode);
		double finalDensity = baseDensity;
		boolean carvedByCave = false;
		if (modernMode
			&& this.settings.noiseRouter.noiseCaves()
			&& Math.abs(fd.factor()) >= 1.0e-6
			&& baseDensity > 0.0
			&& Double.isFinite(baseDensity)
			&& Math.abs(baseDensity) <= CAVE_MAX_ABS_DENSITY) {
			double caveCeiling = column.targetHeight() + (fd.offset() / 6.0) * column.variation();
			finalDensity = applyNoiseCavesDouble(worldX, worldY, worldZ, baseDensity, caveCeiling);
			carvedByCave = finalDensity <= 0.0;
		}
		if (out != null) {
			out.set(baseDensity, finalDensity, carvedByCave, column.targetHeight());
		}
		return finalDensity;
	}

	/**
	 * Estimates the highest solid terrain surface Y in [minY, maxY] at exact BigInteger (X, Z)
	 * for top-down heightmap rendering. Returns Double.NaN if density overflows to non-finite.
	 */
	public double estimateSurfaceY(
		BigInteger worldX,
		BigInteger worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation,
		double minY,
		double maxY
	) {
		return estimateSurfaceYWithHint(worldX, worldZ, biomeBaseHeight, biomeHeightVariation, minY, maxY, Double.NaN);
	}

	/**
	 * Fast double-precision variant of {@link #estimateSurfaceY} for coherent top-down rendering
	 * when coordinates fit losslessly in double precision.
	 */
	public double estimateSurfaceYDouble(
		double worldX,
		double worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation,
		double minY,
		double maxY,
		double hintY
	) {
		if (minY > maxY) {
			double tmp = minY;
			minY = maxY;
			maxY = tmp;
		}
		boolean modernMode = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC;
		var fd = this.settings.noiseRouter.finalDensity();
		if (modernMode && !fd.enabled()) {
			return fd.offset() > 0.0 ? maxY : minY;
		}

		PreviewColumn column = preparePreviewColumnDouble(worldX, worldZ, biomeBaseHeight, biomeHeightVariation);

		if (Double.isFinite(hintY)
			&& hintY > minY + 8.0
			&& hintY < maxY - 8.0
			&& Math.abs(worldX) < 12_000_000.0
			&& Math.abs(worldZ) < 12_000_000.0
			&& Math.abs(maxY) < 24_000_000.0) {
			double yHi = Math.min(maxY, hintY + 8.0);
			double yLo = Math.max(minY, hintY - 8.0);
			double dHi = sampleBaseDensityInColumnDouble(worldX, yHi, worldZ, column, modernMode);
			if (Double.isNaN(dHi)) {
				return Double.NaN;
			}
			if (dHi <= 0.0) {
				double dLo = sampleBaseDensityInColumnDouble(worldX, yLo, worldZ, column, modernMode);
				if (Double.isNaN(dLo)) {
					return Double.NaN;
				}
				if (dLo > 0.0) {
					return bisectSurfaceDouble(worldX, worldZ, column, modernMode, yLo, dLo, yHi, dHi, 2);
				}
			}
		}

		double dTop = sampleBaseDensityInColumnDouble(worldX, maxY, worldZ, column, modernMode);
		if (Double.isNaN(dTop)) {
			return Double.NaN;
		}
		if (dTop > 0.0) {
			return maxY;
		}

		int steps = 12;
		double stepY = (maxY - minY) / steps;
		double prevY = maxY;
		double prevD = dTop;
		for (int i = 1; i <= steps; i++) {
			double y = (i == steps) ? minY : (maxY - i * stepY);
			double d = sampleBaseDensityInColumnDouble(worldX, y, worldZ, column, modernMode);
			if (Double.isNaN(d)) {
				return Double.NaN;
			}
			if (d > 0.0) {
				return bisectSurfaceDouble(worldX, worldZ, column, modernMode, y, d, prevY, prevD, 3);
			}
			prevY = y;
			prevD = d;
		}
		return minY;
	}

	/**
	 * Fast variant of {@link #estimateSurfaceY} that accepts an optional neighboring surface Y hint
	 * to narrow the vertical search bracket on coherent terrain.
	 */
	public double estimateSurfaceYWithHint(
		BigInteger worldX,
		BigInteger worldZ,
		double biomeBaseHeight,
		double biomeHeightVariation,
		double minY,
		double maxY,
		double hintY
	) {
		if (worldX.bitLength() <= 40
			&& worldZ.bitLength() <= 40
			&& Math.abs(minY) < 1.0e12
			&& Math.abs(maxY) < 1.0e12) {
			return estimateSurfaceYDouble(
				worldX.doubleValue(), worldZ.doubleValue(),
				biomeBaseHeight, biomeHeightVariation, minY, maxY, hintY
			);
		}
		if (minY > maxY) {
			double tmp = minY;
			minY = maxY;
			maxY = tmp;
		}
		boolean modernMode = this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC;
		var fd = this.settings.noiseRouter.finalDensity();
		if (modernMode && !fd.enabled()) {
			return fd.offset() > 0.0 ? maxY : minY;
		}

		PreviewColumn column = preparePreviewColumn(worldX, worldZ, biomeBaseHeight, biomeHeightVariation);
		double dTop = sampleBaseDensityInColumn(worldX, doubleToBigInt(maxY), worldZ, column, modernMode);
		if (Double.isNaN(dTop)) {
			return Double.NaN;
		}
		if (dTop > 0.0) {
			return maxY;
		}

		int steps = 12;
		double stepY = (maxY - minY) / steps;
		double prevY = maxY;
		double prevD = dTop;
		for (int i = 1; i <= steps; i++) {
			double y = (i == steps) ? minY : (maxY - i * stepY);
			double d = sampleBaseDensityInColumn(worldX, doubleToBigInt(y), worldZ, column, modernMode);
			if (Double.isNaN(d)) {
				return Double.NaN;
			}
			if (d > 0.0) {
				return bisectSurfaceBigInt(worldX, worldZ, column, modernMode, y, d, prevY, prevD, 3);
			}
			prevY = y;
			prevD = d;
		}
		return minY;
	}

	private static BigInteger doubleToBigInt(double value) {
		if (!Double.isFinite(value)) {
			return BigInteger.ZERO;
		}
		if (Math.abs(value) < 9.0e18) {
			return BigInteger.valueOf(Math.round(value));
		}
		return java.math.BigDecimal.valueOf(value).toBigInteger();
	}

	private double bisectSurfaceDouble(
		double dx,
		double dz,
		PreviewColumn column,
		boolean modernMode,
		double solidY,
		double solidD,
		double airY,
		double airD,
		int iterations
	) {
		double lo = solidY;
		double dLo = solidD;
		double hi = airY;
		double dHi = airD;
		for (int i = 0; i < iterations; i++) {
			double mid = 0.5 * (lo + hi);
			double dm = sampleBaseDensityInColumnDouble(dx, mid, dz, column, modernMode);
			if (Double.isNaN(dm)) {
				return Double.NaN;
			}
			if (dm > 0.0) {
				lo = mid;
				dLo = dm;
			} else {
				hi = mid;
				dHi = dm;
			}
		}
		double denom = dLo - dHi;
		if (Double.isFinite(denom) && denom > 1.0e-6) {
			double frac = Math.max(0.0, Math.min(1.0, dLo / denom));
			return lo + (hi - lo) * frac;
		}
		return 0.5 * (lo + hi);
	}

	private double bisectSurfaceBigInt(
		BigInteger worldX,
		BigInteger worldZ,
		PreviewColumn column,
		boolean modernMode,
		double solidY,
		double solidD,
		double airY,
		double airD,
		int iterations
	) {
		double lo = solidY;
		double dLo = solidD;
		double hi = airY;
		double dHi = airD;
		for (int i = 0; i < iterations; i++) {
			double mid = 0.5 * (lo + hi);
			double dm = sampleBaseDensityInColumn(worldX, doubleToBigInt(mid), worldZ, column, modernMode);
			if (Double.isNaN(dm)) {
				return Double.NaN;
			}
			if (dm > 0.0) {
				lo = mid;
				dLo = dm;
			} else {
				hi = mid;
				dHi = dm;
			}
		}
		double denom = dLo - dHi;
		if (Double.isFinite(denom) && denom > 1.0e-6) {
			double frac = Math.max(0.0, Math.min(1.0, dLo / denom));
			return lo + (hi - lo) * frac;
		}
		return 0.5 * (lo + hi);
	}

	private double sampleBaseDensityInColumn(
		BigInteger worldX,
		BigInteger worldY,
		BigInteger worldZ,
		PreviewColumn column,
		boolean modernMode
	) {
		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		if (options.isCappedAbove320(worldY, mode)) {
			return -1.0;
		}
		double selRaw = this.selectorNoise.sample3D(
			worldX, worldY, worldZ, this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		) / 256.0 * this.settings.selectorNoiseFactor + this.settings.selectorNoiseOffset;

		double blended;
		if (Double.isNaN(selRaw)) {
			blended = Double.NaN;
		} else if (selRaw < 0.0) {
			blended = this.lowNoise.sample3D(
				worldX, worldY, worldZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
			) / 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
		} else if (selRaw > 1.0) {
			blended = this.highNoise.sample3D(
				worldX, worldY, worldZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
			) / 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
		} else {
			double low = this.lowNoise.sample3D(
				worldX, worldY, worldZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
			) / 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
			double high = this.highNoise.sample3D(
				worldX, worldY, worldZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
			) / 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
			blended = low + (high - low) * selRaw;
		}

		double density = combineDensity(blended, worldY.doubleValue(), column.targetHeight(), column.variation());
		if (modernMode) {
			var fd = this.settings.noiseRouter.finalDensity();
			density = density * fd.factor() + fd.offset() * 8.0;
		}
		return density;
	}

	private double sampleBaseDensityInColumnDouble(
		double worldX,
		double worldY,
		double worldZ,
		PreviewColumn column,
		boolean modernMode
	) {
		FarLandsMode mode = this.settings.farLandsMode;
		FarLandsOptions options = this.settings.farLandsOptions();
		if (options.isCappedAbove320(worldY, mode)) {
			return -1.0;
		}
		double selRaw = this.selectorNoise.sample3D(
			worldX, worldY, worldZ, this.selectorFreqX, this.selectorFreqY, this.selectorFreqZ, mode, options
		) / 256.0 * this.settings.selectorNoiseFactor + this.settings.selectorNoiseOffset;

		double blended;
		if (Double.isNaN(selRaw)) {
			blended = Double.NaN;
		} else if (selRaw < 0.0) {
			blended = this.lowNoise.sample3D(
				worldX, worldY, worldZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
			) / 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
		} else if (selRaw > 1.0) {
			blended = this.highNoise.sample3D(
				worldX, worldY, worldZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
			) / 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
		} else {
			double low = this.lowNoise.sample3D(
				worldX, worldY, worldZ, this.lowFreqX, this.lowFreqY, this.lowFreqZ, mode, options
			) / 512.0 * this.settings.lowNoiseFactor + this.settings.lowNoiseOffset;
			double high = this.highNoise.sample3D(
				worldX, worldY, worldZ, this.highFreqX, this.highFreqY, this.highFreqZ, mode, options
			) / 512.0 * this.settings.highNoiseFactor + this.settings.highNoiseOffset;
			blended = low + (high - low) * selRaw;
		}

		double density = combineDensity(blended, worldY, column.targetHeight(), column.variation());
		if (modernMode) {
			var fd = this.settings.noiseRouter.finalDensity();
			density = density * fd.factor() + fd.offset() * 8.0;
		}
		return density;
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

	private static double combineDensity(double blended, double wy, double targetHeight, double variation) {
		if (Math.abs(blended) >= 1.0e200) {
			return blended;
		}
		double d13 = (wy - targetHeight) * 48.0 / variation;
		if (d13 < 0.0) {
			d13 *= 4.0;
		}
		return blended - d13;
	}

	private boolean shouldApplyNoiseCaves(double density) {
		return this.settings.generatorMode != GeneratorMode.CLASSIC_CUBIC
			&& this.settings.noiseRouter.noiseCaves()
			&& density > 0.0
			&& Double.isFinite(density)
			&& Math.abs(density) <= CAVE_MAX_ABS_DENSITY;
	}

	private double computeTargetHeight(double biomeBaseHeight, double shapedDepth) {
		return this.settings.heightOffset + (biomeBaseHeight * 0.265625 + shapedDepth * 0.2) * this.settings.heightFactor;
	}

	private double computeVariation(double biomeHeightVariation) {
		return Math.max(
			1.0e-3,
			Math.abs(
				this.settings.heightVariationOffset
					+ (biomeHeightVariation * 0.9 + 0.1)
					* this.settings.heightVariationFactor
					* (1.0 + Math.max(0.0, biomeHeightVariation) * this.settings.heightVariationSpecial)
			)
		);
	}

	private static double shapeDepth(double depth) {
		if (depth < 0.0) {
			depth = -depth * 0.3;
		}
		depth = depth * 3.0 - 2.0;
		if (depth < 0.0) {
			depth /= 2.0;
			if (depth < -1.0) {
				depth = -1.0;
			}
			depth /= 1.4;
			depth /= 2.0;
		} else {
			if (depth > 1.0) {
				depth = 1.0;
			}
			depth /= 8.0;
		}
		return depth;
	}

	private double applyNoiseCaves(
		BigInteger blockX,
		BigInteger blockY,
		BigInteger blockZ,
		double density,
		double yVal,
		double targetHeight
	) {
		if (density <= 0.0 || !Double.isFinite(density) || Math.abs(density) > CAVE_MAX_ABS_DENSITY) {
			return density;
		}
		double surfaceGuard = computeCaveSurfaceGuard(yVal, targetHeight);
		if (Double.isNaN(surfaceGuard)) {
			return density;
		}
		FarLandsMode mode = this.settings.farLandsMode;
		double cheeseFreq = 0.015 * this.settings.noiseRouter.cheeseCaveScale();
		double cheese = this.cheeseCaveNoise.sample3D(blockX, blockY, blockZ, cheeseFreq, cheeseFreq * 1.5, cheeseFreq, mode) / 15.0;

		double spagFreq = 0.025 * this.settings.noiseRouter.spaghettiCaveScale();
		double sA = this.spaghettiCaveNoiseA.sample3D(blockX, blockY, blockZ, spagFreq, spagFreq * 1.4, spagFreq, mode) / 7.0;
		double sB = this.spaghettiCaveNoiseB.sample3D(blockX, blockY, blockZ, spagFreq, spagFreq * 1.4, spagFreq, mode) / 7.0;
		double ridge = sA * sA + sB * sB;
		return blendCaveSdf(density, cheese, ridge, surfaceGuard);
	}

	private double applyNoiseCavesDouble(
		double worldX,
		double worldY,
		double worldZ,
		double density,
		double targetHeight
	) {
		if (density <= 0.0 || !Double.isFinite(density) || Math.abs(density) > CAVE_MAX_ABS_DENSITY) {
			return density;
		}
		double surfaceGuard = computeCaveSurfaceGuard(worldY, targetHeight);
		if (Double.isNaN(surfaceGuard)) {
			return density;
		}
		FarLandsMode mode = this.settings.farLandsMode;
		double cheeseFreq = 0.015 * this.settings.noiseRouter.cheeseCaveScale();
		double cheese = this.cheeseCaveNoise.sample3D(worldX, worldY, worldZ, cheeseFreq, cheeseFreq * 1.5, cheeseFreq, mode) / 15.0;

		double spagFreq = 0.025 * this.settings.noiseRouter.spaghettiCaveScale();
		double sA = this.spaghettiCaveNoiseA.sample3D(worldX, worldY, worldZ, spagFreq, spagFreq * 1.4, spagFreq, mode) / 7.0;
		double sB = this.spaghettiCaveNoiseB.sample3D(worldX, worldY, worldZ, spagFreq, spagFreq * 1.4, spagFreq, mode) / 7.0;
		double ridge = sA * sA + sB * sB;
		return blendCaveSdf(density, cheese, ridge, surfaceGuard);
	}

	private double computeCaveSurfaceGuard(double yVal, double targetHeight) {
		double surfaceCeiling = targetHeight < this.settings.waterLevel
			? targetHeight - 6.0
			: targetHeight - 4.0;
		double depthBelowCeiling = surfaceCeiling - yVal;
		if (depthBelowCeiling <= 0.0) {
			return Double.NaN;
		}
		if (depthBelowCeiling >= 16.0) {
			return 0.0;
		}
		double t = 1.0 - depthBelowCeiling / 16.0;
		return t * t * 32.0;
	}

	private double blendCaveSdf(double density, double cheese, double ridge, double surfaceGuard) {
		double result = density;
		if (Double.isFinite(cheese)) {
			double cheeseSdf = (0.38 - cheese) * 40.0 + surfaceGuard;
			result = Math.min(result, cheeseSdf);
		}
		if (Double.isFinite(ridge)) {
			double thresh = Math.max(1.0e-6, 0.008 * this.settings.noiseRouter.noodleCaveScale());
			double spagSdf = (Math.sqrt(Math.max(0.0, ridge)) - Math.sqrt(thresh)) * 55.0 + surfaceGuard;
			result = Math.min(result, spagSdf);
		}
		return result;
	}

	/**
	 * Maps a 26.4.1 biome id path to approximate base height and height variation for Cubic terrain.
	 */
	public static double[] biomeHeightProfile(String biomePath) {
		if (biomePath == null) {
			return new double[]{0.1, 0.2};
		}
		return switch (biomePath) {
			case "deep_ocean", "deep_cold_ocean", "deep_frozen_ocean", "deep_lukewarm_ocean" -> new double[]{-1.8, 0.1};
			case "ocean", "cold_ocean", "frozen_ocean", "lukewarm_ocean", "warm_ocean" -> new double[]{-1.0, 0.1};
			case "river", "frozen_river" -> new double[]{-0.5, 0.05};
			case "beach", "snowy_beach" -> new double[]{0.0, 0.025};
			case "stony_shore" -> new double[]{0.1, 0.8};
			case "swamp", "mangrove_swamp" -> new double[]{-0.2, 0.1};
			case "plains", "sunflower_plains", "snowy_plains", "desert", "savanna", "ice_spikes" -> new double[]{0.125, 0.05};
			case "meadow", "cherry_grove", "pale_garden" -> new double[]{0.4, 0.2};
			case "savanna_plateau", "badlands", "wooded_badlands", "eroded_badlands" -> new double[]{1.2, 0.05};
			case "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "windswept_savanna" -> new double[]{1.0, 0.5};
			case "jagged_peaks", "frozen_peaks", "stony_peaks" -> new double[]{1.8, 0.85};
			case "snowy_slopes", "grove" -> new double[]{1.1, 0.35};
			case "mushroom_fields" -> new double[]{0.2, 0.3};
			default -> new double[]{0.15, 0.2};
		};
	}
}
