package org.cloudandx.cubic_bigint.worldgen.noise;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;
import java.util.Random;

import net.minecraft.util.Mth;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseBigInt.ScaledDouble;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.jspecify.annotations.Nullable;

/**
 * Multi-octave 3D/2D Perlin noise matching Beta 1.7.3 and Beta 1.8–1.12.2 octave stepping with
 * authentic per-era coordinate wrapping, natural 32-bit integer truncation overflow, and an
 * exponent-separated 53-bit mantissa path for extreme coordinates up to {@code 2^(2^60)}.
 */
public final class CubicPerlinOctaves {
	private static final long BETA_1_8_MOD_LONG = 16_777_216L;
	private static final double RELEASE_1_18_MOD = 33_554_432.0;
	private static final long FAST_BIT_LIMIT = 1023L;
	private static final long AXIS_EXP_SAFE_CAP = 1L << 54;
	private static final int CAP_EXP = 800;

	private final Octave[] octaves;

	public CubicPerlinOctaves(long seed, int octaveCount) {
		int count = Math.max(1, Math.min(16, octaveCount));
		this.octaves = new Octave[count];
		Random random = new Random(seed);
		for (int i = 0; i < count; i++) {
			this.octaves[i] = new Octave(random);
		}
	}

	/**
	 * Constructs octaves from an arbitrary-precision {@link BigSeed} by deriving an independent
	 * SHA-256 stream seed per octave so every bit of arbitrarily large seeds affects terrain.
	 */
	public CubicPerlinOctaves(BigSeed seed, String domain, int octaveCount) {
		Objects.requireNonNull(seed, "seed");
		Objects.requireNonNull(domain, "domain");
		int count = Math.max(1, Math.min(16, octaveCount));
		this.octaves = new Octave[count];
		for (int i = 0; i < count; i++) {
			long octaveSeed = seed.deriveStreamSeed(domain, i);
			long folded = octaveSeed ^ (octaveSeed >>> 48);
			this.octaves[i] = new Octave(new Random(folded));
		}
	}

	public int octaveCount() {
		return this.octaves.length;
	}

	/**
	 * Computes octave 0 frequency from a CubicWorldGen period: 2^(octaves - 1) / period.
	 */
	public static double baseFrequencyFromPeriod(double period, int octaves) {
		int clamped = Math.max(1, Math.min(16, octaves));
		double scale = (double) (1 << (clamped - 1));
		return scale / Math.max(1.0e-9, period);
	}

	/**
	 * Populates a 3D lattice array using a {@code (ix -> iz -> iy)} triple loop with permutation-index
	 * caching across shared Y cells, {@code startY}-invariant {@code fy} gradient evaluation matching
	 * {@link #sample3D}, and authentic per-era coordinate wrapping. Output is indexed
	 * {@code (ix * sizeZ + iz) * sizeY + iy}.
	 */
	public void populateNoiseArray3D(
		double[] out,
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode
	) {
		populateNoiseArray3D(
			out, startBlockX, startBlockY, startBlockZ,
			stepX, stepY, stepZ, sizeX, sizeY, sizeZ,
			baseFreqX, baseFreqY, baseFreqZ, mode, FarLandsOptions.DEFAULT
		);
	}

	/**
	 * Options-aware overload of {@link #populateNoiseArray3D} honoring Sky and Void Y-axis overflow toggles.
	 */
	public void populateNoiseArray3D(
		double[] out,
		BigInteger startBlockX,
		BigInteger startBlockY,
		BigInteger startBlockZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockY, "startBlockY");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(mode, "mode");
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
			return;
		}
		int total = sizeX * sizeZ * sizeY;
		if (out.length < total) {
			throw new IllegalArgumentException("Output buffer too small: " + out.length + " < " + total);
		}
		Arrays.fill(out, 0, total, 0.0);

		boolean exactOff = mode == FarLandsMode.OFF;
		boolean exactY = exactOff || isRangeSuppressedY(startBlockY, (long) (sizeY - 1) * stepY, opts);
		if (!exactOff && needsScaledPath3D(
			mode,
			startBlockX.bitLength(), exactY ? 0L : startBlockY.bitLength(), startBlockZ.bitLength(),
			startBlockX, exactY ? BigInteger.ZERO : startBlockY, startBlockZ,
			stepX, exactY ? 0 : stepY, stepZ, sizeX, exactY ? 1 : sizeY, sizeZ,
			baseFreqX, baseFreqY, baseFreqZ
		)) {
			populateNoiseArray3DScaled(
				out,
				ScaledDouble.fromBigInteger(startBlockX),
				ScaledDouble.fromBigInteger(startBlockY),
				ScaledDouble.fromBigInteger(startBlockZ),
				stepX, stepY, stepZ,
				sizeX, sizeY, sizeZ,
				baseFreqX, baseFreqY, baseFreqZ,
				mode,
				exactY ? startBlockY : null,
				null
			);
			return;
		}

		double startX = exactOff ? 0.0 : startBlockX.doubleValue();
		double startY = exactY ? 0.0 : startBlockY.doubleValue();
		double startZ = exactOff ? 0.0 : startBlockZ.doubleValue();

		double d = 1.0;
		for (Octave octave : this.octaves) {
			double fx = baseFreqX * d;
			double fy = baseFreqY * d;
			double fz = baseFreqZ * d;
			double invAmp = 1.0 / d;

			double originX;
			double originY;
			double originZ;
			boolean directY = !exactY
				&& Math.abs(startY) <= 1.0e12
				&& (mode != FarLandsMode.RELEASE_1_18_2 || Math.abs(startY * fy) < 1.6e7);
			if (exactOff) {
				originX = exactMod256(startBlockX, fx, octave.xOffset);
				originY = exactMod256(startBlockY, fy, octave.yOffset);
				originZ = exactMod256(startBlockZ, fz, octave.zOffset);
			} else {
				originX = applyOverflowWrap(startX * fx, mode) + octave.xOffset;
				originY = exactY
					? exactMod256(startBlockY, fy, octave.yOffset)
					: (directY ? startY : (applyOverflowWrapY(startY * fy, mode) + octave.yOffset));
				originZ = applyOverflowWrap(startZ * fz, mode) + octave.zOffset;
			}

			octave.populate3D(
				out,
				originX,
				originY,
				originZ,
				(double) stepX * fx,
				directY ? (double) stepY : (double) stepY * fy,
				(double) stepZ * fz,
				fy,
				sizeX,
				sizeY,
				sizeZ,
				invAmp,
				exactOff,
				directY
			);
			d *= 0.5;
		}
	}

	/**
	 * SparseBigInt overload of {@link #populateNoiseArray3D} supporting arbitrary coordinates up to
	 * {@code 2^(2^60)} without dense {@link BigInteger} conversion.
	 */
	public void populateNoiseArray3D(
		double[] out,
		SparseBigInt startBlockX,
		SparseBigInt startBlockY,
		SparseBigInt startBlockZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode
	) {
		populateNoiseArray3D(
			out, startBlockX, startBlockY, startBlockZ,
			stepX, stepY, stepZ, sizeX, sizeY, sizeZ,
			baseFreqX, baseFreqY, baseFreqZ, mode, FarLandsOptions.DEFAULT
		);
	}

	/**
	 * Options-aware SparseBigInt overload of {@link #populateNoiseArray3D}.
	 */
	public void populateNoiseArray3D(
		double[] out,
		SparseBigInt startBlockX,
		SparseBigInt startBlockY,
		SparseBigInt startBlockZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockY, "startBlockY");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(mode, "mode");
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
			return;
		}
		int total = sizeX * sizeZ * sizeY;
		if (out.length < total) {
			throw new IllegalArgumentException("Output buffer too small: " + out.length + " < " + total);
		}
		if (startBlockX.bitLength() <= FAST_BIT_LIMIT
			&& startBlockY.bitLength() <= FAST_BIT_LIMIT
			&& startBlockZ.bitLength() <= FAST_BIT_LIMIT) {
			populateNoiseArray3D(
				out,
				startBlockX.toBigInteger(),
				startBlockY.toBigInteger(),
				startBlockZ.toBigInteger(),
				stepX, stepY, stepZ,
				sizeX, sizeY, sizeZ,
				baseFreqX, baseFreqY, baseFreqZ,
				mode,
				opts
			);
			return;
		}
		Arrays.fill(out, 0, total, 0.0);
		boolean exactY = mode == FarLandsMode.OFF || isRangeSuppressedY(startBlockY, (long) (sizeY - 1) * stepY, opts);
		if (mode == FarLandsMode.OFF) {
			double d = 1.0;
			for (Octave octave : this.octaves) {
				double fx = baseFreqX * d;
				double fy = baseFreqY * d;
				double fz = baseFreqZ * d;
				double invAmp = 1.0 / d;
				double originX = exactMod256(startBlockX, fx, octave.xOffset);
				double originY = exactMod256(startBlockY, fy, octave.yOffset);
				double originZ = exactMod256(startBlockZ, fz, octave.zOffset);
				octave.populate3D(
					out,
					originX, originY, originZ,
					(double) stepX * fx, (double) stepY * fy, (double) stepZ * fz,
					fy,
					sizeX, sizeY, sizeZ,
					invAmp,
					true,
					false
				);
				d *= 0.5;
			}
			return;
		}
		populateNoiseArray3DScaled(
			out,
			startBlockX.toScaledDouble(),
			startBlockY.toScaledDouble(),
			startBlockZ.toScaledDouble(),
			stepX, stepY, stepZ,
			sizeX, sizeY, sizeZ,
			baseFreqX, baseFreqY, baseFreqZ,
			mode,
			null,
			exactY ? startBlockY : null
		);
	}

	/**
	 * Populates a 2D depth lattice array using the exact Beta 1.7.3 2D gradient loop
	 * {@code (ix -> iz)} and authentic per-era coordinate wrapping. Output is indexed
	 * {@code ix * sizeZ + iz}.
	 */
	public void populateNoiseArray2D(
		double[] out,
		BigInteger startBlockX,
		BigInteger startBlockZ,
		int stepX,
		int stepZ,
		int sizeX,
		int sizeZ,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(mode, "mode");
		if (sizeX <= 0 || sizeZ <= 0) {
			return;
		}
		int total = sizeX * sizeZ;
		if (out.length < total) {
			throw new IllegalArgumentException("Output buffer too small: " + out.length + " < " + total);
		}
		Arrays.fill(out, 0, total, 0.0);

		boolean exactOff = mode == FarLandsMode.OFF;
		if (!exactOff && needsScaledPath2D(
			mode,
			startBlockX.bitLength(), startBlockZ.bitLength(),
			startBlockX, startBlockZ,
			stepX, stepZ, sizeX, sizeZ,
			baseFreqX, baseFreqZ
		)) {
			populateNoiseArray2DScaled(
				out,
				ScaledDouble.fromBigInteger(startBlockX),
				ScaledDouble.fromBigInteger(startBlockZ),
				stepX, stepZ,
				sizeX, sizeZ,
				baseFreqX, baseFreqZ,
				mode
			);
			return;
		}

		double startX = exactOff ? 0.0 : startBlockX.doubleValue();
		double startZ = exactOff ? 0.0 : startBlockZ.doubleValue();

		double d = 1.0;
		for (Octave octave : this.octaves) {
			double fx = baseFreqX * d;
			double fz = baseFreqZ * d;
			double invAmp = 1.0 / d;

			double originX;
			double originZ;
			if (exactOff) {
				originX = exactMod256(startBlockX, fx, octave.xOffset);
				originZ = exactMod256(startBlockZ, fz, octave.zOffset);
			} else {
				originX = applyOverflowWrap(startX * fx, mode) + octave.xOffset;
				originZ = applyOverflowWrap(startZ * fz, mode) + octave.zOffset;
			}

			octave.populate2D(
				out,
				originX,
				originZ,
				(double) stepX * fx,
				(double) stepZ * fz,
				sizeX,
				sizeZ,
				invAmp,
				exactOff
			);
			d *= 0.5;
		}
	}

	/**
	 * SparseBigInt overload of {@link #populateNoiseArray2D} supporting arbitrary coordinates up to
	 * {@code 2^(2^60)} without dense {@link BigInteger} conversion.
	 */
	public void populateNoiseArray2D(
		double[] out,
		SparseBigInt startBlockX,
		SparseBigInt startBlockZ,
		int stepX,
		int stepZ,
		int sizeX,
		int sizeZ,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(startBlockX, "startBlockX");
		Objects.requireNonNull(startBlockZ, "startBlockZ");
		Objects.requireNonNull(mode, "mode");
		if (sizeX <= 0 || sizeZ <= 0) {
			return;
		}
		int total = sizeX * sizeZ;
		if (out.length < total) {
			throw new IllegalArgumentException("Output buffer too small: " + out.length + " < " + total);
		}
		if (startBlockX.bitLength() <= FAST_BIT_LIMIT && startBlockZ.bitLength() <= FAST_BIT_LIMIT) {
			populateNoiseArray2D(
				out,
				startBlockX.toBigInteger(),
				startBlockZ.toBigInteger(),
				stepX, stepZ,
				sizeX, sizeZ,
				baseFreqX, baseFreqZ,
				mode
			);
			return;
		}
		Arrays.fill(out, 0, total, 0.0);
		if (mode == FarLandsMode.OFF) {
			double d = 1.0;
			for (Octave octave : this.octaves) {
				double fx = baseFreqX * d;
				double fz = baseFreqZ * d;
				double invAmp = 1.0 / d;
				double originX = exactMod256(startBlockX, fx, octave.xOffset);
				double originZ = exactMod256(startBlockZ, fz, octave.zOffset);
				octave.populate2D(
					out,
					originX, originZ,
					(double) stepX * fx, (double) stepZ * fz,
					sizeX, sizeZ,
					invAmp,
					true
				);
				d *= 0.5;
			}
			return;
		}
		populateNoiseArray2DScaled(
			out,
			startBlockX.toScaledDouble(),
			startBlockZ.toScaledDouble(),
			stepX, stepZ,
			sizeX, sizeZ,
			baseFreqX, baseFreqZ,
			mode
		);
	}

	/**
	 * Samples 3D multi-octave Perlin noise at arbitrary BigInteger block coordinates.
	 */
	public double sample3D(
		BigInteger blockX,
		BigInteger blockY,
		BigInteger blockZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode
	) {
		return sample3D(blockX, blockY, blockZ, baseFreqX, baseFreqY, baseFreqZ, mode, FarLandsOptions.DEFAULT);
	}

	/** Options-aware overload of {@link #sample3D(BigInteger, BigInteger, BigInteger, double, double, double, FarLandsMode)}. */
	public double sample3D(
		BigInteger blockX,
		BigInteger blockY,
		BigInteger blockZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		boolean exactOff = mode == FarLandsMode.OFF;
		boolean exactY = exactOff || opts.suppressVerticalOverflow(blockY.signum());
		if (!exactOff && needsScaledPath3D(
			mode,
			blockX.bitLength(), exactY ? 0L : blockY.bitLength(), blockZ.bitLength(),
			blockX, exactY ? BigInteger.ZERO : blockY, blockZ,
			0, 0, 0, 1, 1, 1,
			baseFreqX, baseFreqY, baseFreqZ
		)) {
			return sample3DScaled(
				ScaledDouble.fromBigInteger(blockX),
				ScaledDouble.fromBigInteger(blockY),
				ScaledDouble.fromBigInteger(blockZ),
				baseFreqX, baseFreqY, baseFreqZ,
				mode,
				exactY ? blockY : null,
				null
			);
		}
		double sum = 0.0;
		double d = 1.0;
		double rawX = exactOff ? 0.0 : blockX.doubleValue();
		double rawY = exactY ? 0.0 : blockY.doubleValue();
		double rawZ = exactOff ? 0.0 : blockZ.doubleValue();

		for (Octave octave : this.octaves) {
			double fx = baseFreqX * d;
			double fy = baseFreqY * d;
			double fz = baseFreqZ * d;
			double sx;
			double sy;
			double sz;
			if (exactOff) {
				sx = exactMod256(blockX, fx, octave.xOffset);
				sy = exactMod256(blockY, fy, octave.yOffset);
				sz = exactMod256(blockZ, fz, octave.zOffset);
			} else {
				sx = applyOverflowWrap(rawX * fx, mode) + octave.xOffset;
				sy = exactY
					? exactMod256(blockY, fy, octave.yOffset)
					: (applyOverflowWrapY(rawY * fy, mode) + octave.yOffset);
				sz = applyOverflowWrap(rawZ * fz, mode) + octave.zOffset;
			}
			sum += octave.noise3D(sx, sy, sz) / d;
			d *= 0.5;
		}
		return sum;
	}

	/**
	 * Samples 3D multi-octave Perlin noise at arbitrary SparseBigInt block coordinates up to {@code 2^(2^60)}.
	 */
	public double sample3D(
		SparseBigInt blockX,
		SparseBigInt blockY,
		SparseBigInt blockZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode
	) {
		return sample3D(blockX, blockY, blockZ, baseFreqX, baseFreqY, baseFreqZ, mode, FarLandsOptions.DEFAULT);
	}

	/** Options-aware SparseBigInt overload of {@link #sample3D}. */
	public double sample3D(
		SparseBigInt blockX,
		SparseBigInt blockY,
		SparseBigInt blockZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		if (blockX.bitLength() <= FAST_BIT_LIMIT
			&& blockY.bitLength() <= FAST_BIT_LIMIT
			&& blockZ.bitLength() <= FAST_BIT_LIMIT) {
			return sample3D(
				blockX.toBigInteger(), blockY.toBigInteger(), blockZ.toBigInteger(),
				baseFreqX, baseFreqY, baseFreqZ, mode, opts
			);
		}
		if (mode == FarLandsMode.OFF) {
			double sum = 0.0;
			double d = 1.0;
			for (Octave octave : this.octaves) {
				double sx = exactMod256(blockX, baseFreqX * d, octave.xOffset);
				double sy = exactMod256(blockY, baseFreqY * d, octave.yOffset);
				double sz = exactMod256(blockZ, baseFreqZ * d, octave.zOffset);
				sum += octave.noise3D(sx, sy, sz) / d;
				d *= 0.5;
			}
			return sum;
		}
		boolean exactY = opts.suppressVerticalOverflow(blockY.signum());
		return sample3DScaled(
			blockX.toScaledDouble(), blockY.toScaledDouble(), blockZ.toScaledDouble(),
			baseFreqX, baseFreqY, baseFreqZ, mode,
			null,
			exactY ? blockY : null
		);
	}

	/**
	 * Fast double-coordinate 3D overload used for small-offset single-point sampling.
	 */
	public double sample3D(
		double x,
		double y,
		double z,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode
	) {
		return sample3D(x, y, z, baseFreqX, baseFreqY, baseFreqZ, mode, FarLandsOptions.DEFAULT);
	}

	/** Options-aware double overload of {@link #sample3D}. */
	public double sample3D(
		double x,
		double y,
		double z,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) {
			return Double.NaN;
		}
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		boolean exactY = mode == FarLandsMode.OFF || opts.suppressVerticalOverflow(y);
		if (mode != FarLandsMode.OFF && needsScaledPathDouble3D(x, exactY ? 0.0 : y, z, baseFreqX, baseFreqY, baseFreqZ, mode)) {
			double wrappedYForScaled = exactY ? wrapMod256(y * baseFreqY) : y;
			return sample3DScaled(
				toScaledDoubleOrInf(x),
				exactY ? ScaledDouble.fromDouble(wrappedYForScaled) : toScaledDoubleOrInf(y),
				toScaledDoubleOrInf(z),
				baseFreqX, exactY ? 1.0 : baseFreqY, baseFreqZ, mode,
				null, null
			);
		}
		double sum = 0.0;
		double d = 1.0;
		for (Octave octave : this.octaves) {
			double sx = applyOverflowWrap(x * baseFreqX * d, mode) + octave.xOffset;
			double sy = exactY
				? wrapMod256(y * baseFreqY * d + octave.yOffset)
				: (applyOverflowWrapY(y * baseFreqY * d, mode) + octave.yOffset);
			double sz = applyOverflowWrap(z * baseFreqZ * d, mode) + octave.zOffset;
			sum += octave.noise3D(sx, sy, sz) / d;
			d *= 0.5;
		}
		return sum;
	}

	/**
	 * Samples 2D multi-octave Perlin noise (depth noise) at arbitrary BigInteger coordinates.
	 */
	public double sample2D(
		BigInteger blockX,
		BigInteger blockZ,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		if (mode != FarLandsMode.OFF && needsScaledPath2D(
			mode,
			blockX.bitLength(), blockZ.bitLength(),
			blockX, blockZ,
			0, 0, 1, 1,
			baseFreqX, baseFreqZ
		)) {
			return sample2DScaled(
				ScaledDouble.fromBigInteger(blockX),
				ScaledDouble.fromBigInteger(blockZ),
				baseFreqX, baseFreqZ,
				mode
			);
		}
		double sum = 0.0;
		double d = 1.0;
		double rawX = mode == FarLandsMode.OFF ? 0.0 : blockX.doubleValue();
		double rawZ = mode == FarLandsMode.OFF ? 0.0 : blockZ.doubleValue();

		for (Octave octave : this.octaves) {
			double fx = baseFreqX * d;
			double fz = baseFreqZ * d;
			double sx;
			double sz;
			if (mode == FarLandsMode.OFF) {
				sx = exactMod256(blockX, fx, octave.xOffset);
				sz = exactMod256(blockZ, fz, octave.zOffset);
			} else {
				sx = applyOverflowWrap(rawX * fx, mode) + octave.xOffset;
				sz = applyOverflowWrap(rawZ * fz, mode) + octave.zOffset;
			}
			sum += octave.noise2D(sx, sz) / d;
			d *= 0.5;
		}
		return sum;
	}

	/**
	 * Samples 2D multi-octave Perlin noise at arbitrary SparseBigInt coordinates up to {@code 2^(2^60)}.
	 */
	public double sample2D(
		SparseBigInt blockX,
		SparseBigInt blockZ,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		if (blockX.bitLength() <= FAST_BIT_LIMIT && blockZ.bitLength() <= FAST_BIT_LIMIT) {
			return sample2D(blockX.toBigInteger(), blockZ.toBigInteger(), baseFreqX, baseFreqZ, mode);
		}
		if (mode == FarLandsMode.OFF) {
			double sum = 0.0;
			double d = 1.0;
			for (Octave octave : this.octaves) {
				double sx = exactMod256(blockX, baseFreqX * d, octave.xOffset);
				double sz = exactMod256(blockZ, baseFreqZ * d, octave.zOffset);
				sum += octave.noise2D(sx, sz) / d;
				d *= 0.5;
			}
			return sum;
		}
		return sample2DScaled(
			blockX.toScaledDouble(), blockZ.toScaledDouble(),
			baseFreqX, baseFreqZ, mode
		);
	}

	public double sample2D(double x, double z, double baseFreqX, double baseFreqZ, FarLandsMode mode) {
		if (Double.isNaN(x) || Double.isNaN(z)) {
			return Double.NaN;
		}
		if (mode != FarLandsMode.OFF && needsScaledPathDouble2D(x, z, baseFreqX, baseFreqZ, mode)) {
			return sample2DScaled(
				toScaledDoubleOrInf(x), toScaledDoubleOrInf(z),
				baseFreqX, baseFreqZ, mode
			);
		}
		double sum = 0.0;
		double d = 1.0;
		for (Octave octave : this.octaves) {
			double sx = applyOverflowWrap(x * baseFreqX * d, mode) + octave.xOffset;
			double sz = applyOverflowWrap(z * baseFreqZ * d, mode) + octave.zOffset;
			sum += octave.noise2D(sx, sz) / d;
			d *= 0.5;
		}
		return sum;
	}

	/**
	 * Applies the historical horizontal (X/Z) coordinate wrap function for each era so overflow
	 * occurs naturally.
	 */
	public static double applyOverflowWrap(double value, FarLandsMode mode) {
		return switch (mode) {
			case OFF -> {
				double wrapped = value % 256.0;
				yield wrapped < 0.0 ? wrapped + 256.0 : wrapped;
			}
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3 -> value;
			case BETA_1_8 -> {
				long k = Mth.lfloor(value);
				double frac = value - (double) k;
				k %= BETA_1_8_MOD_LONG;
				yield frac + (double) k;
			}
			case RELEASE_1_18_2 -> value - (double) Mth.lfloor(value / RELEASE_1_18_MOD + 0.5) * RELEASE_1_18_MOD;
		};
	}

	/**
	 * Applies the historical vertical (Y) coordinate wrap function for each era.
	 *
	 * <p>In both {@link FarLandsMode#BETA_1_7_3} and {@link FarLandsMode#BETA_1_8} (Beta 1.8 through
	 * Release 1.12.2), vanilla {@code NoiseGeneratorOctaves} never wraps Y, preserving authentic
	 * Sky/Void Far Lands at Y = ±25,101,648.
	 */
	public static double applyOverflowWrapY(double value, FarLandsMode mode) {
		return switch (mode) {
			case OFF -> {
				double wrapped = value % 256.0;
				yield wrapped < 0.0 ? wrapped + 256.0 : wrapped;
			}
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3, BETA_1_8 -> value;
			case RELEASE_1_18_2 -> value - (double) Mth.lfloor(value / RELEASE_1_18_MOD + 0.5) * RELEASE_1_18_MOD;
		};
	}

	private static boolean needsScaledPath3D(
		FarLandsMode mode,
		long bitsX,
		long bitsY,
		long bitsZ,
		BigInteger startX,
		BigInteger startY,
		BigInteger startZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double freqX,
		double freqY,
		double freqZ
	) {
		return bitsX > FAST_BIT_LIMIT || bitsY > FAST_BIT_LIMIT || bitsZ > FAST_BIT_LIMIT;
	}

	private static boolean needsScaledPath2D(
		FarLandsMode mode,
		long bitsX,
		long bitsZ,
		BigInteger startX,
		BigInteger startZ,
		int stepX,
		int stepZ,
		int sizeX,
		int sizeZ,
		double freqX,
		double freqZ
	) {
		return bitsX > FAST_BIT_LIMIT || bitsZ > FAST_BIT_LIMIT;
	}

	private static boolean needsScaledPathDouble3D(
		double x,
		double y,
		double z,
		double freqX,
		double freqY,
		double freqZ,
		FarLandsMode mode
	) {
		return !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z);
	}

	private static boolean needsScaledPathDouble2D(
		double x,
		double z,
		double freqX,
		double freqZ,
		FarLandsMode mode
	) {
		return !Double.isFinite(x) || !Double.isFinite(z);
	}

	private static ScaledDouble toScaledDoubleOrInf(double v) {
		if (Double.isFinite(v)) {
			return ScaledDouble.fromDouble(v);
		}
		return new ScaledDouble(v > 0.0 ? 1.0 : -1.0, 1024L);
	}

	private record AxisEval(int p, ScaledDouble f, ScaledDouble f1, ScaledDouble fade) {
	}

	private static AxisEval evaluateAxisScaled(
		ScaledDouble baseCoord,
		long blockDelta,
		double freq,
		double offset,
		FarLandsMode mode,
		boolean isY,
		long axisExpShift
	) {
		ScaledDouble coord = baseCoord;
		if (blockDelta != 0L) {
			if (coord.isZero()) {
				coord = ScaledDouble.fromDouble((double) blockDelta);
			} else if (coord.exp2() <= FAST_BIT_LIMIT) {
				coord = scaledAdd(coord, ScaledDouble.fromDouble((double) blockDelta));
			}
		}
		ScaledDouble scaled = coord.multiplyDouble(freq);
		if (!scaled.isZero() && scaled.exp2() < 900L) {
			double raw = scaled.toDouble();
			double wrapped = isY ? applyOverflowWrapY(raw, mode) : applyOverflowWrap(raw, mode);
			scaled = ScaledDouble.fromDouble(wrapped + offset);
		} else if (scaled.isZero()) {
			scaled = ScaledDouble.fromDouble(offset);
		}
		if (axisExpShift > 0L && !scaled.isZero()) {
			scaled = new ScaledDouble(scaled.mantissa(), scaled.exp2() - axisExpShift);
		}

		long vE = scaled.exp2();
		if (scaled.isZero() || vE < 31L) {
			double v = scaled.toDouble();
			int floor = (int) v;
			if (v < (double) floor) {
				floor--;
			}
			int p = floor & 255;
			double fd = v - (double) floor;
			double u = fd * fd * fd * (fd * (fd * 6.0 - 15.0) + 10.0);
			return new AxisEval(p, ScaledDouble.fromDouble(fd), ScaledDouble.fromDouble(fd - 1.0), ScaledDouble.fromDouble(u));
		}
		if (vE <= 60L) {
			double v = scaled.toDouble();
			int floor = (int) v;
			if (v < (double) floor) {
				floor--;
			}
			int p = floor & 255;
			double fd = v - (double) floor;
			int sf = fd == 0.0 ? 0 : Math.max(0, Math.getExponent(fd));
			double fS = Math.scalb(fd, -sf);
			double fadeRaw = fS * fS * fS * (fS * (fS * 6.0 - Math.scalb(15.0, -sf)) + Math.scalb(10.0, -2 * sf));
			ScaledDouble fadeNorm = ScaledDouble.fromDouble(fadeRaw);
			ScaledDouble fade = fadeNorm.isZero()
				? ScaledDouble.ZERO
				: new ScaledDouble(fadeNorm.mantissa(), fadeNorm.exp2() + 5L * sf);
			return new AxisEval(p, ScaledDouble.fromDouble(fd), ScaledDouble.fromDouble(fd - 1.0), fade);
		}
		double m = scaled.mantissa();
		double fadeRaw = 6.0 * m * m * m * m * m;
		ScaledDouble fadeNorm = ScaledDouble.fromDouble(fadeRaw);
		ScaledDouble fade = fadeNorm.isZero()
			? ScaledDouble.ZERO
			: new ScaledDouble(fadeNorm.mantissa(), fadeNorm.exp2() + 5L * vE);
		return new AxisEval(255, scaled, scaled, fade);
	}

	private static boolean isRangeSuppressedY(BigInteger startY, long spanBlocks, FarLandsOptions opts) {
		if (opts.skyFarLands() && opts.voidFarLands()) {
			return false;
		}
		int s0 = startY.signum();
		int s1 = spanBlocks == 0L ? s0 : startY.add(BigInteger.valueOf(spanBlocks)).signum();
		if (s0 > 0 && s1 > 0) {
			return !opts.skyFarLands();
		}
		if (s0 < 0 && s1 < 0) {
			return !opts.voidFarLands();
		}
		return false;
	}

	private static boolean isRangeSuppressedY(SparseBigInt startY, long spanBlocks, FarLandsOptions opts) {
		if (opts.skyFarLands() && opts.voidFarLands()) {
			return false;
		}
		int s0 = startY.signum();
		int s1 = spanBlocks == 0L ? s0 : startY.add(spanBlocks).signum();
		if (s0 > 0 && s1 > 0) {
			return !opts.skyFarLands();
		}
		if (s0 < 0 && s1 < 0) {
			return !opts.voidFarLands();
		}
		return false;
	}

	private static AxisEval evaluateExactModAxis(double wrappedCoord) {
		int floor = (int) wrappedCoord;
		if (wrappedCoord < (double) floor) {
			floor--;
		}
		int p = floor & 255;
		double fd = wrappedCoord - (double) floor;
		double u = fd * fd * fd * (fd * (fd * 6.0 - 15.0) + 10.0);
		return new AxisEval(p, ScaledDouble.fromDouble(fd), ScaledDouble.fromDouble(fd - 1.0), ScaledDouble.fromDouble(u));
	}

	private void populateNoiseArray3DScaled(
		double[] out,
		ScaledDouble startX,
		ScaledDouble startY,
		ScaledDouble startZ,
		int stepX,
		int stepY,
		int stepZ,
		int sizeX,
		int sizeY,
		int sizeZ,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable BigInteger exactBigY,
		@Nullable SparseBigInt exactSparseY
	) {
		int total = sizeX * sizeZ * sizeY;
		double[] accM = new double[total];
		long[] accE = new long[total];

		boolean suppressY = exactBigY != null || exactSparseY != null;
		long yExpForShift = suppressY ? 0L : (startY.isZero() ? 0L : startY.exp2());
		long maxAxisE = Math.max(
			startX.isZero() ? 0L : startX.exp2(),
			Math.max(yExpForShift, startZ.isZero() ? 0L : startZ.exp2())
		);
		long sharedShift = maxAxisE > AXIS_EXP_SAFE_CAP ? (maxAxisE - AXIS_EXP_SAFE_CAP) : 0L;
		long shiftX = (sharedShift > 0L && !startX.isZero() && startX.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftY = (!suppressY && sharedShift > 0L && !startY.isZero() && startY.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftZ = (sharedShift > 0L && !startZ.isZero() && startZ.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;

		AxisEval[] xEvals = new AxisEval[sizeX];
		AxisEval[] yEvals = new AxisEval[sizeY];
		AxisEval[] zEvals = new AxisEval[sizeZ];

		double d = 1.0;
		for (int k = 0; k < this.octaves.length; k++) {
			Octave octave = this.octaves[k];
			double fx = baseFreqX * d;
			double fy = baseFreqY * d;
			double fz = baseFreqZ * d;

			for (int ix = 0; ix < sizeX; ix++) {
				xEvals[ix] = evaluateAxisScaled(startX, (long) ix * stepX, fx, octave.xOffset, mode, false, shiftX);
			}
			if (suppressY) {
				double baseWrappedY = exactSparseY != null
					? exactMod256(exactSparseY, fy, octave.yOffset)
					: exactMod256(exactBigY, fy, octave.yOffset);
				for (int iy = 0; iy < sizeY; iy++) {
					yEvals[iy] = evaluateExactModAxis(wrapMod256(baseWrappedY + (double) ((long) iy * stepY) * fy));
				}
			} else {
				for (int iy = 0; iy < sizeY; iy++) {
					yEvals[iy] = evaluateAxisScaled(startY, (long) iy * stepY, fy, octave.yOffset, mode, true, shiftY);
				}
			}
			for (int iz = 0; iz < sizeZ; iz++) {
				zEvals[iz] = evaluateAxisScaled(startZ, (long) iz * stepZ, fz, octave.zOffset, mode, false, shiftZ);
			}

			int idx = 0;
			for (int ix = 0; ix < sizeX; ix++) {
				AxisEval ax = xEvals[ix];
				for (int iz = 0; iz < sizeZ; iz++) {
					AxisEval az = zEvals[iz];
					for (int iy = 0; iy < sizeY; iy++) {
						ScaledDouble sample = octave.noise3DScaled(ax, yEvals[iy], az);
						if (!sample.isZero()) {
							accumulateScaled(accM, accE, idx, sample.mantissa(), sample.exp2() + k);
						}
						idx++;
					}
				}
			}
			d *= 0.5;
		}

		for (int i = 0; i < total; i++) {
			out[i] = finalizeScaledOutput(accM[i], accE[i]);
		}
	}

	private void populateNoiseArray2DScaled(
		double[] out,
		ScaledDouble startX,
		ScaledDouble startZ,
		int stepX,
		int stepZ,
		int sizeX,
		int sizeZ,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		int total = sizeX * sizeZ;
		double[] accM = new double[total];
		long[] accE = new long[total];

		long maxAxisE = Math.max(
			startX.isZero() ? 0L : startX.exp2(),
			startZ.isZero() ? 0L : startZ.exp2()
		);
		long sharedShift = maxAxisE > AXIS_EXP_SAFE_CAP ? (maxAxisE - AXIS_EXP_SAFE_CAP) : 0L;
		long shiftX = (sharedShift > 0L && !startX.isZero() && startX.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftZ = (sharedShift > 0L && !startZ.isZero() && startZ.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;

		AxisEval[] xEvals = new AxisEval[sizeX];
		AxisEval[] zEvals = new AxisEval[sizeZ];

		double d = 1.0;
		for (int k = 0; k < this.octaves.length; k++) {
			Octave octave = this.octaves[k];
			double fx = baseFreqX * d;
			double fz = baseFreqZ * d;

			for (int ix = 0; ix < sizeX; ix++) {
				xEvals[ix] = evaluateAxisScaled(startX, (long) ix * stepX, fx, octave.xOffset, mode, false, shiftX);
			}
			for (int iz = 0; iz < sizeZ; iz++) {
				zEvals[iz] = evaluateAxisScaled(startZ, (long) iz * stepZ, fz, octave.zOffset, mode, false, shiftZ);
			}

			int idx = 0;
			for (int ix = 0; ix < sizeX; ix++) {
				AxisEval ax = xEvals[ix];
				for (int iz = 0; iz < sizeZ; iz++) {
					ScaledDouble sample = octave.noise2DScaled(ax, zEvals[iz]);
					if (!sample.isZero()) {
						accumulateScaled(accM, accE, idx, sample.mantissa(), sample.exp2() + k);
					}
					idx++;
				}
			}
			d *= 0.5;
		}

		for (int i = 0; i < total; i++) {
			out[i] = finalizeScaledOutput(accM[i], accE[i]);
		}
	}

	private double sample3DScaled(
		ScaledDouble x,
		ScaledDouble y,
		ScaledDouble z,
		double baseFreqX,
		double baseFreqY,
		double baseFreqZ,
		FarLandsMode mode,
		@Nullable BigInteger exactBigY,
		@Nullable SparseBigInt exactSparseY
	) {
		boolean suppressY = exactBigY != null || exactSparseY != null;
		long yExpForShift = suppressY ? 0L : (y.isZero() ? 0L : y.exp2());
		long maxAxisE = Math.max(
			x.isZero() ? 0L : x.exp2(),
			Math.max(yExpForShift, z.isZero() ? 0L : z.exp2())
		);
		long sharedShift = maxAxisE > AXIS_EXP_SAFE_CAP ? (maxAxisE - AXIS_EXP_SAFE_CAP) : 0L;
		long shiftX = (sharedShift > 0L && !x.isZero() && x.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftY = (!suppressY && sharedShift > 0L && !y.isZero() && y.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftZ = (sharedShift > 0L && !z.isZero() && z.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;

		ScaledDouble acc = ScaledDouble.ZERO;
		double d = 1.0;
		for (int k = 0; k < this.octaves.length; k++) {
			Octave octave = this.octaves[k];
			AxisEval ax = evaluateAxisScaled(x, 0L, baseFreqX * d, octave.xOffset, mode, false, shiftX);
			AxisEval ay = suppressY
				? evaluateExactModAxis(exactSparseY != null
					? exactMod256(exactSparseY, baseFreqY * d, octave.yOffset)
					: exactMod256(exactBigY, baseFreqY * d, octave.yOffset))
				: evaluateAxisScaled(y, 0L, baseFreqY * d, octave.yOffset, mode, true, shiftY);
			AxisEval az = evaluateAxisScaled(z, 0L, baseFreqZ * d, octave.zOffset, mode, false, shiftZ);
			ScaledDouble sample = octave.noise3DScaled(ax, ay, az);
			if (!sample.isZero()) {
				acc = scaledAdd(acc, new ScaledDouble(sample.mantissa(), sample.exp2() + k));
			}
			d *= 0.5;
		}
		return finalizeScaledOutput(acc.mantissa(), acc.exp2());
	}

	private double sample2DScaled(
		ScaledDouble x,
		ScaledDouble z,
		double baseFreqX,
		double baseFreqZ,
		FarLandsMode mode
	) {
		long maxAxisE = Math.max(
			x.isZero() ? 0L : x.exp2(),
			z.isZero() ? 0L : z.exp2()
		);
		long sharedShift = maxAxisE > AXIS_EXP_SAFE_CAP ? (maxAxisE - AXIS_EXP_SAFE_CAP) : 0L;
		long shiftX = (sharedShift > 0L && !x.isZero() && x.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;
		long shiftZ = (sharedShift > 0L && !z.isZero() && z.exp2() > AXIS_EXP_SAFE_CAP) ? sharedShift : 0L;

		ScaledDouble acc = ScaledDouble.ZERO;
		double d = 1.0;
		for (int k = 0; k < this.octaves.length; k++) {
			Octave octave = this.octaves[k];
			AxisEval ax = evaluateAxisScaled(x, 0L, baseFreqX * d, octave.xOffset, mode, false, shiftX);
			AxisEval az = evaluateAxisScaled(z, 0L, baseFreqZ * d, octave.zOffset, mode, false, shiftZ);
			ScaledDouble sample = octave.noise2DScaled(ax, az);
			if (!sample.isZero()) {
				acc = scaledAdd(acc, new ScaledDouble(sample.mantissa(), sample.exp2() + k));
			}
			d *= 0.5;
		}
		return finalizeScaledOutput(acc.mantissa(), acc.exp2());
	}

	private static void accumulateScaled(double[] accM, long[] accE, int idx, double bm, long be) {
		double am = accM[idx];
		if (am == 0.0) {
			accM[idx] = bm;
			accE[idx] = be;
			return;
		}
		long ae = accE[idx];
		if (ae < be) {
			double tm = am; am = bm; bm = tm;
			long te = ae; ae = be; be = te;
		}
		long diff = ae - be;
		if (diff > 60L) {
			accM[idx] = am;
			accE[idx] = ae;
			return;
		}
		double sum = am + Math.scalb(bm, (int) -diff);
		if (sum == 0.0) {
			accM[idx] = 0.0;
			accE[idx] = 0L;
			return;
		}
		int se = Math.getExponent(sum);
		accM[idx] = Math.scalb(sum, -se);
		accE[idx] = ae + se;
	}

	private static ScaledDouble scaledAdd(ScaledDouble a, ScaledDouble b) {
		if (a.isZero()) {
			return b;
		}
		if (b.isZero()) {
			return a;
		}
		ScaledDouble hi = a;
		ScaledDouble lo = b;
		if (hi.exp2() < lo.exp2()) {
			hi = b;
			lo = a;
		}
		long diff = hi.exp2() - lo.exp2();
		if (diff > 60L) {
			return hi;
		}
		double sum = hi.mantissa() + Math.scalb(lo.mantissa(), (int) -diff);
		if (sum == 0.0) {
			return ScaledDouble.ZERO;
		}
		int se = Math.getExponent(sum);
		return new ScaledDouble(Math.scalb(sum, -se), hi.exp2() + se);
	}

	private static ScaledDouble scaledSub(ScaledDouble a, ScaledDouble b) {
		if (b.isZero()) {
			return a;
		}
		return scaledAdd(a, new ScaledDouble(-b.mantissa(), b.exp2()));
	}

	private static ScaledDouble scaledMul(ScaledDouble a, ScaledDouble b) {
		if (a.isZero() || b.isZero()) {
			return ScaledDouble.ZERO;
		}
		double prod = a.mantissa() * b.mantissa();
		if (prod == 0.0) {
			return ScaledDouble.ZERO;
		}
		int pe = Math.getExponent(prod);
		return new ScaledDouble(Math.scalb(prod, -pe), a.exp2() + b.exp2() + pe);
	}

	private static ScaledDouble scaledLerp(ScaledDouble t, ScaledDouble a, ScaledDouble b) {
		ScaledDouble diff = scaledSub(b, a);
		if (diff.isZero() || t.isZero()) {
			return a;
		}
		return scaledAdd(a, scaledMul(t, diff));
	}

	private static double finalizeScaledOutput(double m, long e) {
		if (m == 0.0) {
			return 0.0;
		}
		if (e >= CAP_EXP) {
			return Math.scalb(m, CAP_EXP);
		}
		if (e <= -900L) {
			return 0.0;
		}
		return Math.scalb(m, (int) e);
	}

	private static double exactMod256(BigInteger coord, double freq, double offset) {
		if (coord.bitLength() <= 45) {
			return wrapMod256(coord.longValue() * freq + offset);
		}
		return exactMod256Binary(coord, null, freq, offset);
	}

	private static double exactMod256(SparseBigInt coord, double freq, double offset) {
		if (coord.bitLength() <= 45L) {
			return wrapMod256(coord.longValue() * freq + offset);
		}
		return exactMod256Binary(null, coord, freq, offset);
	}

	private static double exactMod256Binary(BigInteger dense, SparseBigInt sparse, double freq, double offset) {
		if (freq == 0.0 || !Double.isFinite(freq)) {
			return wrapMod256(offset);
		}
		boolean negFreq = freq < 0.0;
		double absFreq = Math.abs(freq);
		long rawBits = Double.doubleToRawLongBits(absFreq);
		int rawExp = (int) ((rawBits >>> 52) & 0x7FFL);
		long sigBits = rawBits & 0x000F_FFFF_FFFF_FFFFL;
		long sig;
		int exp;
		if (rawExp == 0) {
			sig = sigBits;
			exp = -1074;
		} else {
			sig = (1L << 52) | sigBits;
			exp = rawExp - 1075;
		}
		if (sig == 0L) {
			return wrapMod256(offset);
		}
		int tz = Long.numberOfTrailingZeros(sig);
		sig >>>= tz;
		exp += tz;
		if (exp >= 8) {
			return wrapMod256(offset);
		}
		int k = 8 - exp;
		BigInteger mask = BigInteger.ONE.shiftLeft(k).subtract(BigInteger.ONE);
		BigInteger low = sparse != null ? sparse.lowBitsUnsigned(k) : dense.and(mask);
		if (low.signum() == 0) {
			return wrapMod256(offset);
		}
		BigInteger prod = low.multiply(BigInteger.valueOf(sig));
		if (negFreq) {
			prod = prod.negate();
		}
		BigInteger rem = prod.and(mask);
		if (rem.signum() == 0) {
			return wrapMod256(offset);
		}
		ScaledDouble sd = ScaledDouble.fromBigInteger(rem);
		double remDouble = Math.scalb(sd.mantissa(), (int) (sd.exp2() + exp));
		return wrapMod256(remDouble + offset);
	}

	private static double wrapMod256(double value) {
		double mod = value % 256.0;
		return mod < 0.0 ? mod + 256.0 : mod;
	}

	private static final class Octave {
		private final int[] perm = new int[512];
		private final double xOffset;
		private final double yOffset;
		private final double zOffset;

		private Octave(Random random) {
			this.xOffset = random.nextDouble() * 256.0;
			this.yOffset = random.nextDouble() * 256.0;
			this.zOffset = random.nextDouble() * 256.0;
			for (int i = 0; i < 256; i++) {
				this.perm[i] = i;
			}
			for (int i = 0; i < 256; i++) {
				int swap = random.nextInt(256 - i) + i;
				int tmp = this.perm[i];
				this.perm[i] = this.perm[swap];
				this.perm[swap] = tmp;
				this.perm[i + 256] = this.perm[i];
			}
		}

		// (ix -> iz -> iy) 3D Perlin loop caching permutation indices per Y cell while always
		// evaluating gradients with the current fy so output is 100% startY-invariant and preserves
		// natural 32-bit int floor truncation overflow without losing step variation at 10^24+.
		private void populate3D(
			double[] out,
			double originX,
			double originY,
			double originZ,
			double stepFx,
			double stepFy,
			double stepFz,
			double fyFreq,
			int sizeX,
			int sizeY,
			int sizeZ,
			double invAmp,
			boolean wrapMod256,
			boolean directY
		) {
			int idx = 0;
			int aa = 0;
			int ab = 0;
			int ba = 0;
			int bb = 0;

			for (int ix = 0; ix < sizeX; ix++) {
				double vx = originX + (double) ix * stepFx;
				if (wrapMod256) {
					vx %= 256.0;
					if (vx < 0.0) {
						vx += 256.0;
					}
				}
				int floorX = (int) vx;
				if (vx < (double) floorX) {
					floorX--;
				}
				int px = floorX & 255;
				double fx = vx - (double) floorX;
				double u = fx * fx * fx * (fx * (fx * 6.0 - 15.0) + 10.0);

				for (int iz = 0; iz < sizeZ; iz++) {
					double vz = originZ + (double) iz * stepFz;
					if (wrapMod256) {
						vz %= 256.0;
						if (vz < 0.0) {
							vz += 256.0;
						}
					}
					int floorZ = (int) vz;
					if (vz < (double) floorZ) {
						floorZ--;
					}
					int pz = floorZ & 255;
					double fz = vz - (double) floorZ;
					double w = fz * fz * fz * (fz * (fz * 6.0 - 15.0) + 10.0);

					int prevPy = -1;
					for (int iy = 0; iy < sizeY; iy++) {
						double vy = directY
							? ((originY + (double) iy * stepFy) * fyFreq + this.yOffset)
							: (originY + (double) iy * stepFy);
						if (wrapMod256) {
							vy %= 256.0;
							if (vy < 0.0) {
								vy += 256.0;
							}
						}
						int floorY = (int) vy;
						if (vy < (double) floorY) {
							floorY--;
						}
						int py = floorY & 255;
						double fy = vy - (double) floorY;
						double v = fy * fy * fy * (fy * (fy * 6.0 - 15.0) + 10.0);

						if (iy == 0 || py != prevPy) {
							prevPy = py;
							int a = this.perm[px] + py;
							aa = this.perm[a] + pz;
							ab = this.perm[a + 1] + pz;
							int b = this.perm[px + 1] + py;
							ba = this.perm[b] + pz;
							bb = this.perm[b + 1] + pz;
						}

						double lerp1 = lerp(u, grad3D(this.perm[aa], fx, fy, fz), grad3D(this.perm[ba], fx - 1.0, fy, fz));
						double lerp2 = lerp(u, grad3D(this.perm[ab], fx, fy - 1.0, fz), grad3D(this.perm[bb], fx - 1.0, fy - 1.0, fz));
						double lerp3 = lerp(u, grad3D(this.perm[aa + 1], fx, fy, fz - 1.0), grad3D(this.perm[ba + 1], fx - 1.0, fy, fz - 1.0));
						double lerp4 = lerp(u, grad3D(this.perm[ab + 1], fx, fy - 1.0, fz - 1.0), grad3D(this.perm[bb + 1], fx - 1.0, fy - 1.0, fz - 1.0));

						double y0 = lerp(v, lerp1, lerp2);
						double y1 = lerp(v, lerp3, lerp4);
						out[idx++] += lerp(w, y0, y1) * invAmp;
					}
				}
			}
		}

		private void populate2D(
			double[] out,
			double originX,
			double originZ,
			double stepFx,
			double stepFz,
			int sizeX,
			int sizeZ,
			double invAmp,
			boolean wrapMod256
		) {
			int idx = 0;
			for (int ix = 0; ix < sizeX; ix++) {
				double vx = originX + (double) ix * stepFx;
				if (wrapMod256) {
					vx %= 256.0;
					if (vx < 0.0) {
						vx += 256.0;
					}
				}
				int floorX = (int) vx;
				if (vx < (double) floorX) {
					floorX--;
				}
				int px = floorX & 255;
				double fx = vx - (double) floorX;
				double u = fx * fx * fx * (fx * (fx * 6.0 - 15.0) + 10.0);

				int a = this.perm[px];
				int b = this.perm[px + 1];

				for (int iz = 0; iz < sizeZ; iz++) {
					double vz = originZ + (double) iz * stepFz;
					if (wrapMod256) {
						vz %= 256.0;
						if (vz < 0.0) {
							vz += 256.0;
						}
					}
					int floorZ = (int) vz;
					if (vz < (double) floorZ) {
						floorZ--;
					}
					int pz = floorZ & 255;
					double fz = vz - (double) floorZ;
					double w = fz * fz * fz * (fz * (fz * 6.0 - 15.0) + 10.0);

					int aa = this.perm[a] + pz;
					int ba = this.perm[b] + pz;

					double l0 = lerp(u, grad2D(this.perm[aa], fx, fz), grad2D(this.perm[ba], fx - 1.0, fz));
					double l1 = lerp(u, grad2D(this.perm[aa + 1], fx, fz - 1.0), grad2D(this.perm[ba + 1], fx - 1.0, fz - 1.0));
					out[idx++] += lerp(w, l0, l1) * invAmp;
				}
			}
		}

		// Authentic Java 32-bit int floor truncation without clamping fx or fade(fx).
		private double noise3D(double x, double y, double z) {
			int ix = (int) x;
			int iy = (int) y;
			int iz = (int) z;
			if (x < (double) ix) {
				ix--;
			}
			if (y < (double) iy) {
				iy--;
			}
			if (z < (double) iz) {
				iz--;
			}

			int px = ix & 255;
			int py = iy & 255;
			int pz = iz & 255;

			double fx = x - (double) ix;
			double fy = y - (double) iy;
			double fz = z - (double) iz;

			double u = fx * fx * fx * (fx * (fx * 6.0 - 15.0) + 10.0);
			double v = fy * fy * fy * (fy * (fy * 6.0 - 15.0) + 10.0);
			double w = fz * fz * fz * (fz * (fz * 6.0 - 15.0) + 10.0);

			int a = this.perm[px] + py;
			int aa = this.perm[a] + pz;
			int ab = this.perm[a + 1] + pz;
			int b = this.perm[px + 1] + py;
			int ba = this.perm[b] + pz;
			int bb = this.perm[b + 1] + pz;

			double l0 = lerp(u, grad3D(this.perm[aa], fx, fy, fz), grad3D(this.perm[ba], fx - 1.0, fy, fz));
			double l1 = lerp(u, grad3D(this.perm[ab], fx, fy - 1.0, fz), grad3D(this.perm[bb], fx - 1.0, fy - 1.0, fz));
			double l2 = lerp(u, grad3D(this.perm[aa + 1], fx, fy, fz - 1.0), grad3D(this.perm[ba + 1], fx - 1.0, fy, fz - 1.0));
			double l3 = lerp(u, grad3D(this.perm[ab + 1], fx, fy - 1.0, fz - 1.0), grad3D(this.perm[bb + 1], fx - 1.0, fy - 1.0, fz - 1.0));

			double y0 = lerp(v, l0, l1);
			double y1 = lerp(v, l2, l3);
			return lerp(w, y0, y1);
		}

		private double noise2D(double x, double z) {
			int ix = (int) x;
			int iz = (int) z;
			if (x < (double) ix) {
				ix--;
			}
			if (z < (double) iz) {
				iz--;
			}

			int px = ix & 255;
			int pz = iz & 255;

			double fx = x - (double) ix;
			double fz = z - (double) iz;

			double u = fx * fx * fx * (fx * (fx * 6.0 - 15.0) + 10.0);
			double w = fz * fz * fz * (fz * (fz * 6.0 - 15.0) + 10.0);

			int a = this.perm[px];
			int aa = this.perm[a] + pz;
			int b = this.perm[px + 1];
			int ba = this.perm[b] + pz;

			double l0 = lerp(u, grad2D(this.perm[aa], fx, fz), grad2D(this.perm[ba], fx - 1.0, fz));
			double l1 = lerp(u, grad2D(this.perm[aa + 1], fx, fz - 1.0), grad2D(this.perm[ba + 1], fx - 1.0, fz - 1.0));
			return lerp(w, l0, l1);
		}

		private ScaledDouble noise3DScaled(AxisEval ax, AxisEval ay, AxisEval az) {
			int a = this.perm[ax.p()] + ay.p();
			int aa = this.perm[a] + az.p();
			int ab = this.perm[a + 1] + az.p();
			int b = this.perm[ax.p() + 1] + ay.p();
			int ba = this.perm[b] + az.p();
			int bb = this.perm[b + 1] + az.p();

			ScaledDouble fx = ax.f();
			ScaledDouble fx1 = ax.f1();
			ScaledDouble fy = ay.f();
			ScaledDouble fy1 = ay.f1();
			ScaledDouble fz = az.f();
			ScaledDouble fz1 = az.f1();

			ScaledDouble l0 = scaledLerp(ax.fade(), scaledGrad3D(this.perm[aa], fx, fy, fz), scaledGrad3D(this.perm[ba], fx1, fy, fz));
			ScaledDouble l1 = scaledLerp(ax.fade(), scaledGrad3D(this.perm[ab], fx, fy1, fz), scaledGrad3D(this.perm[bb], fx1, fy1, fz));
			ScaledDouble l2 = scaledLerp(ax.fade(), scaledGrad3D(this.perm[aa + 1], fx, fy, fz1), scaledGrad3D(this.perm[ba + 1], fx1, fy, fz1));
			ScaledDouble l3 = scaledLerp(ax.fade(), scaledGrad3D(this.perm[ab + 1], fx, fy1, fz1), scaledGrad3D(this.perm[bb + 1], fx1, fy1, fz1));

			ScaledDouble y0 = scaledLerp(ay.fade(), l0, l1);
			ScaledDouble y1 = scaledLerp(ay.fade(), l2, l3);
			return scaledLerp(az.fade(), y0, y1);
		}

		private ScaledDouble noise2DScaled(AxisEval ax, AxisEval az) {
			int a = this.perm[ax.p()];
			int aa = this.perm[a] + az.p();
			int b = this.perm[ax.p() + 1];
			int ba = this.perm[b] + az.p();

			ScaledDouble fx = ax.f();
			ScaledDouble fx1 = ax.f1();
			ScaledDouble fz = az.f();
			ScaledDouble fz1 = az.f1();

			ScaledDouble l0 = scaledLerp(ax.fade(), scaledGrad2D(this.perm[aa], fx, fz), scaledGrad2D(this.perm[ba], fx1, fz));
			ScaledDouble l1 = scaledLerp(ax.fade(), scaledGrad2D(this.perm[aa + 1], fx, fz1), scaledGrad2D(this.perm[ba + 1], fx1, fz1));
			return scaledLerp(az.fade(), l0, l1);
		}

		private static ScaledDouble scaledGrad3D(int hash, ScaledDouble x, ScaledDouble y, ScaledDouble z) {
			int h = hash & 15;
			ScaledDouble u = h < 8 ? x : y;
			ScaledDouble v = h < 4 ? y : (h == 12 || h == 14 ? x : z);
			ScaledDouble su = ((h & 1) == 0 || u.isZero()) ? u : new ScaledDouble(-u.mantissa(), u.exp2());
			ScaledDouble sv = ((h & 2) == 0 || v.isZero()) ? v : new ScaledDouble(-v.mantissa(), v.exp2());
			return scaledAdd(su, sv);
		}

		private static ScaledDouble scaledGrad2D(int hash, ScaledDouble x, ScaledDouble z) {
			return scaledGrad3D(hash, x, ScaledDouble.ZERO, z);
		}

		private static double lerp(double t, double a, double b) {
			return a + t * (b - a);
		}

		private static double grad3D(int hash, double x, double y, double z) {
			int h = hash & 15;
			double u = h < 8 ? x : y;
			double v = h < 4 ? y : (h == 12 || h == 14 ? x : z);
			return ((h & 1) == 0 ? u : -u) + ((h & 2) == 0 ? v : -v);
		}

		private static double grad2D(int hash, double x, double z) {
			return grad3D(hash, x, 0.0, z);
		}
	}
}
