package org.cloudandx.cubic_bigint.world;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.jspecify.annotations.Nullable;

/**
 * Registry of active BigOriginAnchor frames and FarLandsMode policies per dimension for server,
 * client, and worldgen threads.
 */
public final class BigOriginManager {
	private static final double RELEASE_1_18_2_WRAP_PERIOD = 3.3554432E7;
	private static final double RELEASE_1_18_2_HALF_PERIOD = 1.6777216E7;
	private static final long MAX_UNSHIFTED_AXIS_EXP = 1L << 54;
	private static final int EXTREME_FLOAT_EXP_THRESHOLD = 110;
	private static final long FAST_PATH_MAX_BITS = 960L;
	private static final long EXACT_OFF_FAST_BITS = 50L;

	/**
	 * Exponent-separated per-axis Perlin coordinate state for extreme coordinates beyond float range.
	 */
	public record ScaledAxisState(
		int floor,
		double fM,
		long fE,
		double f1M,
		long f1E,
		double smoothM,
		long smoothE,
		double rawFracY,
		double rawScaledCoord
	) {
	}

	private static final Map<ResourceKey<Level>, BigOriginAnchor> SERVER_ORIGINS = new ConcurrentHashMap<>();
	private static final Map<ResourceKey<Level>, FarLandsMode> SERVER_FAR_LANDS_MODES = new ConcurrentHashMap<>();
	private static final Map<ResourceKey<Level>, FarLandsOptions> SERVER_FAR_LANDS_OPTIONS = new ConcurrentHashMap<>();
	private static final ThreadLocal<Deque<ResourceKey<Level>>> RANDOM_STATE_DIMENSIONS = ThreadLocal.withInitial(ArrayDeque::new);
	private static final ThreadLocal<Deque<BigOriginAnchor>> WORLDGEN_ORIGINS = ThreadLocal.withInitial(ArrayDeque::new);
	private static final ThreadLocal<@Nullable Deque<FarLandsMode>> WORLDGEN_FAR_LANDS_MODES = new ThreadLocal<>();
	private static final ThreadLocal<@Nullable FarLandsMode> LAST_DIMENSION_FAR_LANDS_MODE = new ThreadLocal<>();
	private static final ThreadLocal<@Nullable Deque<FarLandsOptions>> WORLDGEN_FAR_LANDS_OPTIONS = new ThreadLocal<>();
	private static final ThreadLocal<@Nullable FarLandsOptions> LAST_DIMENSION_FAR_LANDS_OPTIONS = new ThreadLocal<>();
	private static final ThreadLocal<@Nullable Deque<Integer>> WORLDGEN_SLIDE_OVERRIDES = new ThreadLocal<>();
	private static final ThreadLocal<BigOriginAnchor> VOLUME_NOISE_ORIGIN = new ThreadLocal<>();
	private static final ThreadLocal<Boolean> VOLUME_NOISE_FORCE_EXTREME = new ThreadLocal<>();
	private static final ThreadLocal<Long> VOLUME_NOISE_REF_EXP = new ThreadLocal<>();

	/** Saved thread-local volume noise context restored after a NoiseStack evaluation completes. */
	public record VolumeNoiseState(@Nullable BigOriginAnchor origin, @Nullable Boolean forceExtreme, @Nullable Long refExp) {
	}

	private static volatile @Nullable ResourceKey<Level> clientDimension;
	private static volatile BigOriginAnchor clientOrigin = BigOriginAnchor.ZERO;

	private BigOriginManager() {
	}

	public static BigOriginAnchor getServerOrigin(@Nullable ResourceKey<Level> dimension) {
		if (dimension == null) {
			return BigOriginAnchor.ZERO;
		}
		if (!SERVER_FAR_LANDS_MODES.isEmpty()) {
			FarLandsMode dimMode = SERVER_FAR_LANDS_MODES.get(dimension);
			if (dimMode != null) {
				LAST_DIMENSION_FAR_LANDS_MODE.set(dimMode);
			} else {
				LAST_DIMENSION_FAR_LANDS_MODE.remove();
			}
		}
		if (!SERVER_FAR_LANDS_OPTIONS.isEmpty()) {
			FarLandsOptions dimOpts = SERVER_FAR_LANDS_OPTIONS.get(dimension);
			if (dimOpts != null) {
				LAST_DIMENSION_FAR_LANDS_OPTIONS.set(dimOpts);
			} else {
				LAST_DIMENSION_FAR_LANDS_OPTIONS.remove();
			}
		}
		return SERVER_ORIGINS.getOrDefault(dimension, BigOriginAnchor.ZERO);
	}

	public static void setServerOrigin(ResourceKey<Level> dimension, BigOriginAnchor origin) {
		Objects.requireNonNull(dimension, "dimension");
		Objects.requireNonNull(origin, "origin");
		if (origin.isZero()) {
			SERVER_ORIGINS.remove(dimension);
		} else {
			SERVER_ORIGINS.put(dimension, origin);
		}
	}

	public static void removeServerOrigin(ResourceKey<Level> dimension) {
		if (dimension != null) {
			SERVER_ORIGINS.remove(dimension);
			SERVER_FAR_LANDS_MODES.remove(dimension);
			SERVER_FAR_LANDS_OPTIONS.remove(dimension);
		}
	}

	public static void clearServerOrigins() {
		SERVER_ORIGINS.clear();
		SERVER_FAR_LANDS_MODES.clear();
		SERVER_FAR_LANDS_OPTIONS.clear();
		LAST_DIMENSION_FAR_LANDS_MODE.remove();
		LAST_DIMENSION_FAR_LANDS_OPTIONS.remove();
	}

	public static void setServerFarLandsMode(ResourceKey<Level> dimension, @Nullable FarLandsMode mode) {
		Objects.requireNonNull(dimension, "dimension");
		if (mode == null) {
			SERVER_FAR_LANDS_MODES.remove(dimension);
		} else {
			SERVER_FAR_LANDS_MODES.put(dimension, mode);
		}
	}

	public static FarLandsMode getServerFarLandsMode(@Nullable ResourceKey<Level> dimension) {
		if (dimension == null) {
			return FarLandsMode.RELEASE_1_18_2;
		}
		return SERVER_FAR_LANDS_MODES.getOrDefault(dimension, FarLandsMode.RELEASE_1_18_2);
	}

	public static void pushWorldgenFarLandsMode(@Nullable FarLandsMode mode) {
		Deque<FarLandsMode> stack = WORLDGEN_FAR_LANDS_MODES.get();
		if (stack == null) {
			stack = new ArrayDeque<>(2);
			WORLDGEN_FAR_LANDS_MODES.set(stack);
		}
		stack.push(mode != null ? mode : FarLandsMode.RELEASE_1_18_2);
	}

	public static void popWorldgenFarLandsMode() {
		Deque<FarLandsMode> stack = WORLDGEN_FAR_LANDS_MODES.get();
		if (stack == null) {
			return;
		}
		if (!stack.isEmpty()) {
			stack.pop();
		}
		if (stack.isEmpty()) {
			WORLDGEN_FAR_LANDS_MODES.remove();
		}
	}

	/**
	 * Returns the active FarLandsMode on the current thread, preferring explicit worldgen pushes,
	 * then the last dimension queried on this worker thread, and defaulting to RELEASE_1_18_2.
	 */
	public static FarLandsMode currentFarLandsMode() {
		Deque<FarLandsMode> stack = WORLDGEN_FAR_LANDS_MODES.get();
		if (stack != null) {
			FarLandsMode top = stack.peek();
			if (top != null) {
				return top;
			}
		}
		FarLandsMode dimMode = LAST_DIMENSION_FAR_LANDS_MODE.get();
		if (dimMode != null) {
			return dimMode;
		}
		return FarLandsMode.RELEASE_1_18_2;
	}

	public static void setServerFarLandsOptions(ResourceKey<Level> dimension, @Nullable FarLandsOptions options) {
		Objects.requireNonNull(dimension, "dimension");
		if (options == null) {
			SERVER_FAR_LANDS_OPTIONS.remove(dimension);
		} else {
			SERVER_FAR_LANDS_OPTIONS.put(dimension, options);
		}
	}

	public static FarLandsOptions getServerFarLandsOptions(@Nullable ResourceKey<Level> dimension) {
		if (dimension == null) {
			return FarLandsOptions.DEFAULT;
		}
		return SERVER_FAR_LANDS_OPTIONS.getOrDefault(dimension, FarLandsOptions.DEFAULT);
	}

	public static void pushWorldgenFarLandsOptions(@Nullable FarLandsOptions options) {
		Deque<FarLandsOptions> stack = WORLDGEN_FAR_LANDS_OPTIONS.get();
		if (stack == null) {
			stack = new ArrayDeque<>(2);
			WORLDGEN_FAR_LANDS_OPTIONS.set(stack);
		}
		stack.push(options != null ? options : FarLandsOptions.DEFAULT);
	}

	public static void popWorldgenFarLandsOptions() {
		Deque<FarLandsOptions> stack = WORLDGEN_FAR_LANDS_OPTIONS.get();
		if (stack == null) {
			return;
		}
		if (!stack.isEmpty()) {
			stack.pop();
		}
		if (stack.isEmpty()) {
			WORLDGEN_FAR_LANDS_OPTIONS.remove();
		}
	}

	public static FarLandsOptions currentFarLandsOptions() {
		Deque<FarLandsOptions> stack = WORLDGEN_FAR_LANDS_OPTIONS.get();
		if (stack != null) {
			FarLandsOptions top = stack.peek();
			if (top != null) {
				return top;
			}
		}
		FarLandsOptions dimOpts = LAST_DIMENSION_FAR_LANDS_OPTIONS.get();
		if (dimOpts != null) {
			return dimOpts;
		}
		return FarLandsOptions.DEFAULT;
	}

	public static void pushModernSlideOverrides(boolean liftTopSlide, boolean liftBottomSlide) {
		Deque<Integer> stack = WORLDGEN_SLIDE_OVERRIDES.get();
		if (stack == null) {
			stack = new ArrayDeque<>(2);
			WORLDGEN_SLIDE_OVERRIDES.set(stack);
		}
		int mask = (liftTopSlide ? 1 : 0) | (liftBottomSlide ? 2 : 0);
		stack.push(mask);
	}

	public static void popModernSlideOverrides() {
		Deque<Integer> stack = WORLDGEN_SLIDE_OVERRIDES.get();
		if (stack == null) {
			return;
		}
		if (!stack.isEmpty()) {
			stack.pop();
		}
		if (stack.isEmpty()) {
			WORLDGEN_SLIDE_OVERRIDES.remove();
		}
	}

	public static boolean shouldLiftModernTopSlide() {
		Deque<Integer> stack = WORLDGEN_SLIDE_OVERRIDES.get();
		Integer mask = stack != null ? stack.peek() : null;
		return mask != null && (mask & 1) != 0;
	}

	public static boolean shouldLiftModernBottomSlide() {
		Deque<Integer> stack = WORLDGEN_SLIDE_OVERRIDES.get();
		Integer mask = stack != null ? stack.peek() : null;
		return mask != null && (mask & 2) != 0;
	}

	/**
	 * Applies horizontal/default GradientNoise coordinate wrapping according to the active FarLandsMode.
	 */
	public static double wrapGradientCoordinate(double x, @Nullable FarLandsMode mode) {
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		return switch (effective) {
			case OFF -> {
				if (!Double.isFinite(x)) {
					yield 0.0;
				}
				double r = x % 256.0;
				if (r < 0.0) {
					r += 256.0;
				}
				yield r >= 256.0 ? 0.0 : r;
			}
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3 -> x;
			case BETA_1_8 -> {
				long k = Mth.lfloor(x);
				yield (x - (double) k) + (double) (k % 16_777_216L);
			}
			case RELEASE_1_18_2 -> {
				if (x >= -RELEASE_1_18_2_HALF_PERIOD && x < RELEASE_1_18_2_HALF_PERIOD) {
					yield x;
				}
				yield x - (double) Mth.lfloor(x / RELEASE_1_18_2_WRAP_PERIOD + 0.5) * RELEASE_1_18_2_WRAP_PERIOD;
			}
		};
	}

	/**
	 * Applies vertical GradientNoise coordinate wrapping. Honors Sky/Void suppression toggles from
	 * {@link #currentFarLandsOptions()} and leaves Y unwrapped in BETA_1_8 when enabled so authentic
	 * Sky and Void Far Lands occur at Y = +/-25,101,648.
	 */
	public static double wrapGradientCoordinateY(double y, @Nullable FarLandsMode mode) {
		return wrapGradientCoordinateY(y, mode, currentFarLandsOptions());
	}

	/** Explicit-options overload of {@link #wrapGradientCoordinateY(double, FarLandsMode)}. */
	public static double wrapGradientCoordinateY(
		double y,
		@Nullable FarLandsMode mode,
		@Nullable FarLandsOptions options
	) {
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		FarLandsOptions opts = options != null ? options : FarLandsOptions.DEFAULT;
		if (effective != FarLandsMode.OFF && opts.suppressVerticalOverflow(y)) {
			return wrapGradientCoordinate(y, FarLandsMode.OFF);
		}
		if (effective == FarLandsMode.BETA_1_8) {
			return y;
		}
		return wrapGradientCoordinate(y, effective);
	}

	/**
	 * Computes exact {@code (coord * scale) mod 256.0} in {@code [0.0, 256.0)} using O(segments)
	 * low-bit extraction, supporting arbitrarily large {@link SparseBigInt} coordinates up to {@code 2^(2^60)}.
	 */
	public static double exactMod256(SparseBigInt coord, double scale) {
		if (coord == null || coord.isZero() || scale == 0.0 || !Double.isFinite(scale)) {
			return 0.0;
		}
		boolean negScale = scale < 0.0;
		double absScale = Math.abs(scale);
		long rawBits = Double.doubleToRawLongBits(absScale);
		int biasedExp = (int) ((rawBits >>> 52) & 0x7FFL);
		long mant = rawBits & 0x000F_FFFF_FFFF_FFFFL;
		long sig;
		int exp;
		if (biasedExp == 0) {
			sig = mant;
			exp = -1074;
		} else {
			sig = mant | (1L << 52);
			exp = biasedExp - 1023 - 52;
		}
		int tz = Long.numberOfTrailingZeros(sig);
		sig >>>= tz;
		exp += tz;
		if (exp >= 8) {
			return 0.0;
		}
		int bitsNeeded = 8 - exp;
		BigInteger lowCoord = coord.lowBitsUnsigned(bitsNeeded);
		BigInteger mask = BigInteger.ONE.shiftLeft(bitsNeeded).subtract(BigInteger.ONE);
		BigInteger prodMod = lowCoord.multiply(BigInteger.valueOf(sig)).and(mask);
		if (negScale && prodMod.signum() != 0) {
			prodMod = BigInteger.ONE.shiftLeft(bitsNeeded).subtract(prodMod);
		}
		if (prodMod.signum() == 0) {
			return 0.0;
		}
		SparseBigInt.ScaledDouble sd = SparseBigInt.ScaledDouble.fromBigInteger(prodMod);
		double r = Math.scalb(sd.mantissa(), (int) (sd.exp2() + exp));
		if (r >= 256.0) {
			r -= 256.0;
		}
		return r < 0.0 ? 0.0 : r;
	}

	/**
	 * Computes exact {@code ((originBlock + localCoord) * scale) mod 256.0} in {@code [0.0, 256.0)}.
	 */
	public static double exactMod256(SparseBigInt originBlock, double localCoord, double scale) {
		if (scale == 0.0 || !Double.isFinite(scale)) {
			return 0.0;
		}
		double finiteLocal = Double.isFinite(localCoord) ? localCoord : 0.0;
		double base;
		double fracPart;
		if (Math.abs(finiteLocal) <= 4.5e15) {
			long localFloor = (long) Math.floor(finiteLocal);
			fracPart = (finiteLocal - (double) localFloor) * scale;
			SparseBigInt sumInt = localFloor == 0L ? originBlock : originBlock.add(localFloor);
			base = exactMod256(sumInt, scale);
		} else {
			base = exactMod256(originBlock, scale);
			double localScaled = finiteLocal * scale;
			fracPart = Double.isFinite(localScaled) ? (localScaled % 256.0) : 0.0;
		}
		double r = (base + fracPart) % 256.0;
		if (r < 0.0) {
			r += 256.0;
		}
		return r >= 256.0 ? 0.0 : r;
	}

	/**
	 * Produces a deterministic, finite wrapped noise coordinate for single-point climate/biome queries
	 * when an origin exceeds {@code Double.MAX_VALUE} or raw single-point evaluation produces NaN/Infinity.
	 */
	public static double safeSingleSampleCoord(
		SparseBigInt originBlock,
		double localCoord,
		double scale,
		@Nullable FarLandsMode mode,
		boolean isY
	) {
		return exactMod256(originBlock, localCoord, scale);
	}

	/**
	 * Returns true when vanilla's float volume-noise loop would overflow Float.MAX_VALUE or lose
	 * precision at extreme coordinates, requiring the exponent-separated double path.
	 */
	public static boolean needsExtremeVolumePath(
		@Nullable BigOriginAnchor origin,
		DensityVolume volume,
		double xzScale,
		double yScale,
		@Nullable FarLandsMode mode
	) {
		if (origin == null || origin.isZero()) {
			return false;
		}
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		SparseBigInt bx = origin.sparseOriginBlockX();
		SparseBigInt by = origin.sparseOriginBlockY();
		SparseBigInt bz = origin.sparseOriginBlockZ();
		if (effective == FarLandsMode.OFF) {
			return bx.bitLength() > EXACT_OFF_FAST_BITS
				|| by.bitLength() > EXACT_OFF_FAST_BITS
				|| bz.bitLength() > EXACT_OFF_FAST_BITS;
		}
		if (by.bitLength() > EXACT_OFF_FAST_BITS && currentFarLandsOptions().suppressVerticalOverflow(by.signum())) {
			return true;
		}
		if (origin.isSparseOnly()
			|| bx.bitLength() > FAST_PATH_MAX_BITS
			|| by.bitLength() > FAST_PATH_MAX_BITS
			|| bz.bitLength() > FAST_PATH_MAX_BITS) {
			return true;
		}
		double ox = origin.noiseOffsetX();
		double oy = origin.noiseOffsetY();
		double oz = origin.noiseOffsetZ();
		if (!Double.isFinite(ox) || !Double.isFinite(oy) || !Double.isFinite(oz)) {
			return true;
		}
		int sizeX = volume.sizeX();
		int sizeY = volume.sizeY();
		int sizeZ = volume.sizeZ();
		if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
			return false;
		}
		int sx = maxFracExponent(ox, volume.blockX(0), volume.blockX(sizeX - 1), xzScale, effective, false);
		int sy = maxFracExponent(oy, volume.blockY(0), volume.blockY(sizeY - 1), yScale, effective, true);
		int sz = maxFracExponent(oz, volume.blockZ(0), volume.blockZ(sizeZ - 1), xzScale, effective, false);
		if (sx < 0 || sy < 0 || sz < 0) {
			return true;
		}
		return 5 * (sx + sy + sz) + Math.max(sx, Math.max(sy, sz)) >= EXTREME_FLOAT_EXP_THRESHOLD;
	}

	private static int maxFracExponent(
		double originOffset,
		int blockFirst,
		int blockLast,
		double scale,
		FarLandsMode mode,
		boolean isY
	) {
		int e0 = singleFracExponent((blockFirst + originOffset) * scale, mode, isY);
		if (e0 < 0) {
			return -1;
		}
		int e1 = singleFracExponent((blockLast + originOffset) * scale, mode, isY);
		if (e1 < 0) {
			return -1;
		}
		return Math.max(e0, e1);
	}

	private static int singleFracExponent(double raw, FarLandsMode mode, boolean isY) {
		if (!Double.isFinite(raw)) {
			return -1;
		}
		double wrapped = isY ? wrapGradientCoordinateY(raw, mode) : wrapGradientCoordinate(raw, mode);
		if (!Double.isFinite(wrapped)) {
			return -1;
		}
		int floor = Mth.floor(wrapped);
		double frac = Math.abs(wrapped - (double) floor);
		if (!Double.isFinite(frac)) {
			return -1;
		}
		// Account conservatively for offset in [0, 256) when frac is near the 32-bit overflow edge.
		double upper = frac + 256.0;
		return Math.max(0, Math.getExponent(frac < 1.0 ? frac : upper));
	}

	/**
	 * Shared exponent shift subtracted from any axis exponent above {@code 2^54} so exponent sums
	 * never overflow 64-bit {@code long} even for ultra-sparse coordinates up to {@code 2^(2^60)}.
	 */
	public static long computeAxisExpShift(BigOriginAnchor origin, @Nullable FarLandsMode mode) {
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		if (effective == FarLandsMode.OFF) {
			return 0L;
		}
		long maxE = Math.max(
			unwrappedAxisBitExp(origin.sparseOriginBlockX(), effective, false),
			Math.max(
				unwrappedAxisBitExp(origin.sparseOriginBlockY(), effective, true),
				unwrappedAxisBitExp(origin.sparseOriginBlockZ(), effective, false)
			)
		);
		return maxE > MAX_UNSHIFTED_AXIS_EXP ? maxE - MAX_UNSHIFTED_AXIS_EXP : 0L;
	}

	/**
	 * Deterministic origin exponent baseline used to preserve relative octave weights across all
	 * layers of a {@code NoiseStack} without overflowing {@code Float.MAX_VALUE}.
	 */
	public static long computeOriginRefExp(BigOriginAnchor origin, @Nullable FarLandsMode mode) {
		return computeOriginRefExp(origin, mode, computeAxisExpShift(origin, mode));
	}

	public static long computeOriginRefExp(BigOriginAnchor origin, @Nullable FarLandsMode mode, long axisExpShift) {
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		if (effective == FarLandsMode.OFF) {
			return 0L;
		}
		long ex = shiftAxisExp(unwrappedAxisBitExp(origin.sparseOriginBlockX(), effective, false), axisExpShift);
		long ey = shiftAxisExp(unwrappedAxisBitExp(origin.sparseOriginBlockY(), effective, true), axisExpShift);
		long ez = shiftAxisExp(unwrappedAxisBitExp(origin.sparseOriginBlockZ(), effective, false), axisExpShift);
		int activeAxes = (ex > 0L ? 1 : 0) + (ey > 0L ? 1 : 0) + (ez > 0L ? 1 : 0);
		if (activeAxes == 0) {
			return 0L;
		}
		// Headroom for base frequencies up to 2^8 per active axis (e.g. BlendedNoise 171.103).
		long freqHeadroom = (5L * activeAxes + 1L) * 8L;
		return 5L * (ex + ey + ez) + Math.max(ex, Math.max(ey, ez)) + freqHeadroom;
	}

	private static long unwrappedAxisBitExp(SparseBigInt axis, FarLandsMode mode, boolean isY) {
		long bits = axis.bitLength();
		if (bits == 0L) {
			return 0L;
		}
		if (isY && mode != FarLandsMode.OFF && currentFarLandsOptions().suppressVerticalOverflow(axis.signum())) {
			return 0L;
		}
		boolean overflows = switch (mode) {
			case OFF -> false;
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3 -> bits >= 24L;
			case BETA_1_8 -> isY ? bits >= 24L : bits >= 55L;
			case RELEASE_1_18_2 -> bits >= 80L;
		};
		return overflows ? Math.max(0L, bits - 1L) : 0L;
	}

	private static long shiftAxisExp(long exp, long axisExpShift) {
		return (axisExpShift > 0L && exp > MAX_UNSHIFTED_AXIS_EXP) ? (exp - axisExpShift) : exp;
	}

	/**
	 * Evaluates one Perlin axis in exponent-separated form from {@code originBlock + localBlock},
	 * applying active {@link FarLandsMode} wrapping and {@code offset}.
	 */
	public static ScaledAxisState evaluateScaledAxis(
		SparseBigInt originBlock,
		int localBlock,
		double scale,
		double offset,
		@Nullable FarLandsMode mode,
		boolean isY,
		long axisExpShift
	) {
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		boolean exactModAxis = effective == FarLandsMode.OFF
			|| (isY && currentFarLandsOptions().suppressVerticalOverflow(originBlock.add(localBlock).signum()));
		if (exactModAxis) {
			double wrapped = exactMod256(originBlock.add(localBlock), scale);
			double v = wrapped + offset;
			int floor = Mth.floor(v);
			double f = v - (double) floor;
			double f1 = f - 1.0;
			double smooth = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
			SparseBigInt.ScaledDouble fSd = SparseBigInt.ScaledDouble.fromDouble(f);
			SparseBigInt.ScaledDouble f1Sd = SparseBigInt.ScaledDouble.fromDouble(f1);
			SparseBigInt.ScaledDouble smSd = SparseBigInt.ScaledDouble.fromDouble(smooth);
			return new ScaledAxisState(
				floor, fSd.mantissa(), fSd.exp2(), f1Sd.mantissa(), f1Sd.exp2(),
				smSd.mantissa(), smSd.exp2(), f, wrapped
			);
		}

		SparseBigInt.ScaledDouble sd;
		double rawScaled = Double.NaN;
		if (originBlock.bitLength() <= FAST_PATH_MAX_BITS) {
			double raw = (originBlock.doubleValue() + (double) localBlock) * scale;
			rawScaled = raw;
			if (Double.isFinite(raw)) {
				double wrapped = isY ? wrapGradientCoordinateY(raw, effective) : wrapGradientCoordinate(raw, effective);
				sd = SparseBigInt.ScaledDouble.fromDouble(wrapped + offset);
			} else {
				sd = originBlock.toScaledDouble().multiplyDouble(scale);
				if (axisExpShift > 0L && sd.exp2() > MAX_UNSHIFTED_AXIS_EXP) {
					sd = new SparseBigInt.ScaledDouble(sd.mantissa(), sd.exp2() - axisExpShift);
				}
			}
		} else {
			sd = originBlock.toScaledDouble().multiplyDouble(scale);
			if (sd.exp2() < 900L) {
				double raw = sd.toDouble();
				rawScaled = raw;
				double wrapped = isY ? wrapGradientCoordinateY(raw, effective) : wrapGradientCoordinate(raw, effective);
				sd = SparseBigInt.ScaledDouble.fromDouble(wrapped + offset);
			} else if (axisExpShift > 0L && sd.exp2() > MAX_UNSHIFTED_AXIS_EXP) {
				sd = new SparseBigInt.ScaledDouble(sd.mantissa(), sd.exp2() - axisExpShift);
			}
		}

		if (sd.isZero()) {
			return new ScaledAxisState(0, 0.0, 0L, -1.0, 0L, 0.0, 0L, 0.0, rawScaled);
		}

		long vE = sd.exp2();
		if (vE < 31L) {
			double v = sd.toDouble();
			int floor = Mth.floor(v);
			double f = v - (double) floor;
			double f1 = f - 1.0;
			double smooth = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
			SparseBigInt.ScaledDouble fSd = SparseBigInt.ScaledDouble.fromDouble(f);
			SparseBigInt.ScaledDouble f1Sd = SparseBigInt.ScaledDouble.fromDouble(f1);
			SparseBigInt.ScaledDouble smSd = SparseBigInt.ScaledDouble.fromDouble(smooth);
			return new ScaledAxisState(
				floor, fSd.mantissa(), fSd.exp2(), f1Sd.mantissa(), f1Sd.exp2(),
				smSd.mantissa(), smSd.exp2(), f, rawScaled
			);
		}
		if (vE <= 60L) {
			double v = sd.toDouble();
			int floor = Mth.floor(v);
			double f = v - (double) floor;
			double f1 = f - 1.0;
			int sf = Math.max(0, Math.getExponent(f));
			double fS = Math.scalb(f, -sf);
			double fadeRaw = fS * fS * fS * (fS * (fS * 6.0 - Math.scalb(15.0, -sf)) + Math.scalb(10.0, -2 * sf));
			SparseBigInt.ScaledDouble fSd = SparseBigInt.ScaledDouble.fromDouble(f);
			SparseBigInt.ScaledDouble f1Sd = SparseBigInt.ScaledDouble.fromDouble(f1);
			SparseBigInt.ScaledDouble smSd = normalizeScaled(fadeRaw, 5L * sf);
			return new ScaledAxisState(
				floor, fSd.mantissa(), fSd.exp2(), f1Sd.mantissa(), f1Sd.exp2(),
				smSd.mantissa(), smSd.exp2(), f, rawScaled
			);
		}
		double vM = sd.mantissa();
		double vM2 = vM * vM;
		double fadeRaw = 6.0 * vM2 * vM2 * vM;
		SparseBigInt.ScaledDouble smSd = normalizeScaled(fadeRaw, 5L * vE);
		return new ScaledAxisState(
			Integer.MAX_VALUE, vM, vE, vM, vE,
			smSd.mantissa(), smSd.exp2(), Double.NaN, Double.NaN
		);
	}

	public static SparseBigInt.ScaledDouble normalizeScaled(double mantissa, long exp2) {
		if (mantissa == 0.0 || !Double.isFinite(mantissa)) {
			return SparseBigInt.ScaledDouble.ZERO;
		}
		int e = Math.getExponent(mantissa);
		return new SparseBigInt.ScaledDouble(Math.scalb(mantissa, -e), exp2 + e);
	}

	public static SparseBigInt.ScaledDouble scaledAdd(double aM, long aE, double bM, long bE) {
		if (aM == 0.0) {
			return normalizeScaled(bM, bE);
		}
		if (bM == 0.0) {
			return normalizeScaled(aM, aE);
		}
		if (aE < bE) {
			double tmpM = aM;
			long tmpE = aE;
			aM = bM;
			aE = bE;
			bM = tmpM;
			bE = tmpE;
		}
		long diff = aE - bE;
		if (diff > 60L) {
			return normalizeScaled(aM, aE);
		}
		return normalizeScaled(aM + Math.scalb(bM, -(int) diff), aE);
	}

	public static SparseBigInt.ScaledDouble scaledMul(double aM, long aE, double bM, long bE) {
		if (aM == 0.0 || bM == 0.0) {
			return SparseBigInt.ScaledDouble.ZERO;
		}
		return normalizeScaled(aM * bM, aE + bE);
	}

	public static SparseBigInt.ScaledDouble scaledLerp(
		double tM,
		long tE,
		double aM,
		long aE,
		double bM,
		long bE
	) {
		SparseBigInt.ScaledDouble diff = scaledAdd(bM, bE, -aM, aE);
		if (diff.isZero() || tM == 0.0) {
			return normalizeScaled(aM, aE);
		}
		SparseBigInt.ScaledDouble delta = scaledMul(tM, tE, diff.mantissa(), diff.exp2());
		return scaledAdd(aM, aE, delta.mantissa(), delta.exp2());
	}

	public static double scaleToExp(double mantissa, long exp2, long targetExp) {
		if (mantissa == 0.0) {
			return 0.0;
		}
		long diff = targetExp - exp2;
		if (diff > 60L) {
			return 0.0;
		}
		return Math.scalb(mantissa, -(int) diff);
	}

	/**
	 * Exponent-tracked trilinear interpolation matching {@code Mth.lerp3} without overflow or
	 * cancellation even when {@code tx/ty/tz} exceed {@code Double.MAX_VALUE}.
	 */
	public static SparseBigInt.ScaledDouble scaledLerp3(
		double txM,
		long txE,
		double tyM,
		long tyE,
		double tzM,
		long tzE,
		long cornerExp,
		double c000,
		double c100,
		double c010,
		double c110,
		double c001,
		double c101,
		double c011,
		double c111
	) {
		SparseBigInt.ScaledDouble lx00 = scaledLerp(txM, txE, c000, cornerExp, c100, cornerExp);
		SparseBigInt.ScaledDouble lx10 = scaledLerp(txM, txE, c010, cornerExp, c110, cornerExp);
		SparseBigInt.ScaledDouble lx01 = scaledLerp(txM, txE, c001, cornerExp, c101, cornerExp);
		SparseBigInt.ScaledDouble lx11 = scaledLerp(txM, txE, c011, cornerExp, c111, cornerExp);
		SparseBigInt.ScaledDouble ly0 = scaledLerp(tyM, tyE, lx00.mantissa(), lx00.exp2(), lx10.mantissa(), lx10.exp2());
		SparseBigInt.ScaledDouble ly1 = scaledLerp(tyM, tyE, lx01.mantissa(), lx01.exp2(), lx11.mantissa(), lx11.exp2());
		return scaledLerp(tzM, tzE, ly0.mantissa(), ly0.exp2(), ly1.mantissa(), ly1.exp2());
	}

	/**
	 * Computes the exact per-stack maximum exponent baseline for a {@code NoiseStack.addToVolume} call
	 * so all octaves share one uniform shift with zero octave inversion or discontinuity.
	 */
	public static long computeStackVolumeRefExp(
		@Nullable BigOriginAnchor origin,
		DensityVolume volume,
		double xzScale,
		double yScale,
		@Nullable FarLandsMode mode
	) {
		if (origin == null || origin.isZero()) {
			return 0L;
		}
		FarLandsMode effective = mode != null ? mode : FarLandsMode.RELEASE_1_18_2;
		if (effective == FarLandsMode.OFF) {
			return 0L;
		}
		long axisExpShift = computeAxisExpShift(origin, effective);
		if (origin.isSparseOnly()
			|| origin.sparseOriginBlockX().bitLength() > FAST_PATH_MAX_BITS
			|| origin.sparseOriginBlockY().bitLength() > FAST_PATH_MAX_BITS
			|| origin.sparseOriginBlockZ().bitLength() > FAST_PATH_MAX_BITS) {
			return computeOriginRefExp(origin, effective, axisExpShift);
		}
		double ox = origin.noiseOffsetX();
		double oy = origin.noiseOffsetY();
		double oz = origin.noiseOffsetZ();
		int sizeX = volume.sizeX();
		int sizeY = volume.sizeY();
		int sizeZ = volume.sizeZ();
		if (!Double.isFinite(ox) || !Double.isFinite(oy) || !Double.isFinite(oz)
			|| sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
			return computeOriginRefExp(origin, effective, axisExpShift);
		}
		int sx = maxFracExponent(ox, volume.blockX(0), volume.blockX(sizeX - 1), xzScale, effective, false);
		int sy = maxFracExponent(oy, volume.blockY(0), volume.blockY(sizeY - 1), yScale, effective, true);
		int sz = maxFracExponent(oz, volume.blockZ(0), volume.blockZ(sizeZ - 1), xzScale, effective, false);
		if (sx < 0 || sy < 0 || sz < 0) {
			return computeOriginRefExp(origin, effective, axisExpShift);
		}
		return 5L * ((long) sx + sy + sz) + Math.max(sx, Math.max(sy, sz)) + 16L;
	}

	/**
	 * Converts an exponent-separated octave sample multiplied by {@code amplitude} into a finite
	 * {@code float} while applying one uniform shift across every layer of a {@code NoiseStack}
	 * so relative octave weights never invert.
	 */
	public static float scaleVolumeNoiseToFloat(
		SparseBigInt.ScaledDouble val,
		float amplitude,
		long originRefExp
	) {
		if (val == null || val.isZero() || amplitude == 0.0F || !Float.isFinite(amplitude)) {
			return 0.0F;
		}
		SparseBigInt.ScaledDouble out = val.multiplyDouble(amplitude);
		if (out.isZero()) {
			return 0.0F;
		}
		long shift = Math.max(0L, originRefExp - 104L);
		long shiftedExp = out.exp2() - shift;
		if (shiftedExp < -149L) {
			return 0.0F;
		}
		if (shiftedExp > 108L) {
			shiftedExp = 108L;
		}
		float f = (float) Math.scalb(out.mantissa(), (int) shiftedExp);
		return Float.isFinite(f) ? f : (out.mantissa() >= 0.0 ? Float.MAX_VALUE * 0.25F : -Float.MAX_VALUE * 0.25F);
	}

	public static BigOriginAnchor getClientOrigin(@Nullable ResourceKey<Level> dimension) {
		if (dimension == null) {
			return clientOrigin;
		}
		ResourceKey<Level> activeDim = clientDimension;
		if (activeDim == null || activeDim.equals(dimension)) {
			return clientOrigin;
		}
		return BigOriginAnchor.ZERO;
	}

	public static void setClientOrigin(@Nullable ResourceKey<Level> dimension, BigOriginAnchor origin) {
		clientDimension = dimension;
		clientOrigin = origin == null ? BigOriginAnchor.ZERO : origin;
	}

	public static void resetClientOrigin() {
		clientDimension = null;
		clientOrigin = BigOriginAnchor.ZERO;
	}

	public static BigOriginAnchor getOrigin(@Nullable Level level) {
		if (level == null) {
			return BigOriginAnchor.ZERO;
		}
		if (level.isClientSide()) {
			return getClientOrigin(level.dimension());
		}
		return getServerOrigin(level.dimension());
	}

	public static void pushRandomStateDimension(@Nullable ResourceKey<Level> dimension) {
		if (dimension != null) {
			RANDOM_STATE_DIMENSIONS.get().push(dimension);
		}
	}

	public static @Nullable ResourceKey<Level> currentRandomStateDimension() {
		return RANDOM_STATE_DIMENSIONS.get().peek();
	}

	public static void popRandomStateDimension() {
		Deque<ResourceKey<Level>> stack = RANDOM_STATE_DIMENSIONS.get();
		if (!stack.isEmpty()) {
			stack.pop();
		}
		if (stack.isEmpty()) {
			RANDOM_STATE_DIMENSIONS.remove();
		}
	}

	public static void pushWorldgenOrigin(@Nullable BigOriginAnchor origin) {
		WORLDGEN_ORIGINS.get().push(origin != null ? origin : BigOriginAnchor.ZERO);
	}

	public static BigOriginAnchor currentWorldgenOrigin() {
		Deque<BigOriginAnchor> stack = WORLDGEN_ORIGINS.get();
		BigOriginAnchor top = stack.peek();
		if (top != null) {
			return top;
		}
		if (stack.isEmpty()) {
			WORLDGEN_ORIGINS.remove();
		}
		return BigOriginAnchor.ZERO;
	}

	public static void popWorldgenOrigin() {
		Deque<BigOriginAnchor> stack = WORLDGEN_ORIGINS.get();
		if (!stack.isEmpty()) {
			stack.pop();
		}
		if (stack.isEmpty()) {
			WORLDGEN_ORIGINS.remove();
			LAST_DIMENSION_FAR_LANDS_MODE.remove();
			LAST_DIMENSION_FAR_LANDS_OPTIONS.remove();
		}
	}

	/**
	 * Installs origin as the thread-local offset for vanilla volume noise calls and returns the previous value.
	 */
	public static @Nullable BigOriginAnchor setVolumeNoiseOrigin(@Nullable BigOriginAnchor origin) {
		BigOriginAnchor previous = VOLUME_NOISE_ORIGIN.get();
		if (origin == null || origin.isZero()) {
			VOLUME_NOISE_ORIGIN.remove();
		} else {
			VOLUME_NOISE_ORIGIN.set(origin);
		}
		return previous;
	}

	public static @Nullable BigOriginAnchor currentVolumeNoiseOrigin() {
		return VOLUME_NOISE_ORIGIN.get();
	}

	public static void restoreVolumeNoiseOrigin(@Nullable BigOriginAnchor previous) {
		if (previous == null || previous.isZero()) {
			VOLUME_NOISE_ORIGIN.remove();
		} else {
			VOLUME_NOISE_ORIGIN.set(previous);
		}
	}

	/**
	 * Installs origin plus stack-wide extreme-path flags so every octave in a NoiseStack shares one
	 * path and one uniform exponent shift.
	 */
	public static VolumeNoiseState pushVolumeNoiseState(
		@Nullable BigOriginAnchor origin,
		boolean forceExtreme,
		long refExp
	) {
		VolumeNoiseState prev = new VolumeNoiseState(
			VOLUME_NOISE_ORIGIN.get(),
			VOLUME_NOISE_FORCE_EXTREME.get(),
			VOLUME_NOISE_REF_EXP.get()
		);
		if (origin == null || origin.isZero()) {
			VOLUME_NOISE_ORIGIN.remove();
			VOLUME_NOISE_FORCE_EXTREME.remove();
			VOLUME_NOISE_REF_EXP.remove();
		} else {
			VOLUME_NOISE_ORIGIN.set(origin);
			if (forceExtreme) {
				VOLUME_NOISE_FORCE_EXTREME.set(Boolean.TRUE);
				VOLUME_NOISE_REF_EXP.set(refExp);
			} else {
				VOLUME_NOISE_FORCE_EXTREME.remove();
				VOLUME_NOISE_REF_EXP.remove();
			}
		}
		return prev;
	}

	public static boolean isVolumeNoiseForceExtreme() {
		return Boolean.TRUE.equals(VOLUME_NOISE_FORCE_EXTREME.get());
	}

	public static @Nullable Long currentVolumeNoiseRefExp() {
		return VOLUME_NOISE_REF_EXP.get();
	}

	public static void restoreVolumeNoiseState(@Nullable VolumeNoiseState previous) {
		if (previous == null) {
			VOLUME_NOISE_ORIGIN.remove();
			VOLUME_NOISE_FORCE_EXTREME.remove();
			VOLUME_NOISE_REF_EXP.remove();
			return;
		}
		restoreVolumeNoiseOrigin(previous.origin());
		if (previous.forceExtreme() == null) {
			VOLUME_NOISE_FORCE_EXTREME.remove();
		} else {
			VOLUME_NOISE_FORCE_EXTREME.set(previous.forceExtreme());
		}
		if (previous.refExp() == null) {
			VOLUME_NOISE_REF_EXP.remove();
		} else {
			VOLUME_NOISE_REF_EXP.set(previous.refExp());
		}
	}
}
