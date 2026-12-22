package org.cloudandx.cubic_bigint.worldgen.config;

import java.math.BigInteger;

import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.jspecify.annotations.Nullable;

/**
 * Per-world controls for vertical Far Lands limits and Sky/Void Y-axis overflow.
 *
 * @param allowAbove320 whether horizontal Far Lands terrain may break past vanilla Y=320
 * @param skyFarLands   whether positive-Y vertical noise overflow (Sky Far Lands) is enabled
 * @param voidFarLands  whether negative-Y vertical noise overflow (Void Far Lands) is enabled
 */
public record FarLandsOptions(boolean allowAbove320, boolean skyFarLands, boolean voidFarLands) {
	/** Default behavior: allow Far Lands above Y=320 and enable both Sky and Void Far Lands. */
	public static final FarLandsOptions DEFAULT = new FarLandsOptions(true, true, true);

	/** Vanilla Overworld build-height ceiling enforced when {@link #allowAbove320()} is false. */
	public static final long VANILLA_CEILING_Y = 320L;
	public static final SparseBigInt VANILLA_CEILING_Y_SPARSE = SparseBigInt.of(VANILLA_CEILING_Y);
	public static final BigInteger VANILLA_CEILING_Y_BIG = BigInteger.valueOf(VANILLA_CEILING_Y);

	private static final long BETA_XZ_THRESHOLD = 12_500_000L;
	private static final long BETA_Y_THRESHOLD = 25_000_000L;

	/**
	 * Returns true when vertical (Y-axis) noise overflow must be suppressed for coordinates with the
	 * given sign ({@code signY > 0} for Sky, {@code signY < 0} for Void).
	 */
	public boolean suppressVerticalOverflow(int signY) {
		if (signY > 0) {
			return !this.skyFarLands;
		}
		if (signY < 0) {
			return !this.voidFarLands;
		}
		return false;
	}

	/** Double-coordinate overload of {@link #suppressVerticalOverflow(int)}. */
	public boolean suppressVerticalOverflow(double worldY) {
		if (worldY > 0.0) {
			return !this.skyFarLands;
		}
		if (worldY < 0.0) {
			return !this.voidFarLands;
		}
		return false;
	}

	/**
	 * Returns true when {@code worldY} lies inside the natural vertical Far Lands overflow regime
	 * of {@code mode} and that side (Sky or Void) is enabled.
	 */
	public boolean isYInVerticalOverflowZone(@Nullable SparseBigInt worldY, @Nullable FarLandsMode mode) {
		if (worldY == null || mode == null || !mode.isEnabled()) {
			return false;
		}
		int sign = worldY.signum();
		if (sign == 0 || suppressVerticalOverflow(sign)) {
			return false;
		}
		long bits = worldY.bitLength();
		return switch (mode) {
			case OFF -> false;
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3, BETA_1_8 -> {
				if (bits > 60L) {
					yield true;
				}
				yield Math.abs(worldY.longValue()) >= BETA_Y_THRESHOLD;
			}
			case RELEASE_1_18_2 -> bits >= 79L;
		};
	}

	/** BigInteger overload of {@link #isYInVerticalOverflowZone(SparseBigInt, FarLandsMode)}. */
	public boolean isYInVerticalOverflowZone(@Nullable BigInteger worldY, @Nullable FarLandsMode mode) {
		if (worldY == null || mode == null || !mode.isEnabled()) {
			return false;
		}
		int sign = worldY.signum();
		if (sign == 0 || suppressVerticalOverflow(sign)) {
			return false;
		}
		int bits = worldY.bitLength();
		return switch (mode) {
			case OFF -> false;
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3, BETA_1_8 ->
				bits > 60 || Math.abs(worldY.longValue()) >= BETA_Y_THRESHOLD;
			case RELEASE_1_18_2 -> bits >= 79;
		};
	}

	/** Double overload of {@link #isYInVerticalOverflowZone(SparseBigInt, FarLandsMode)}. */
	public boolean isYInVerticalOverflowZone(double worldY, @Nullable FarLandsMode mode) {
		if (mode == null || !mode.isEnabled() || Double.isNaN(worldY) || worldY == 0.0) {
			return false;
		}
		if (suppressVerticalOverflow(worldY)) {
			return false;
		}
		double absY = Math.abs(worldY);
		return switch (mode) {
			case OFF -> false;
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3, BETA_1_8 -> absY >= BETA_Y_THRESHOLD;
			case RELEASE_1_18_2 -> absY >= 3.0e23;
		};
	}

	/**
	 * Returns true when horizontal {@code (worldX, worldZ)} lies inside the natural Far Lands
	 * overflow regime of {@code mode}.
	 */
	public static boolean isHorizontalInFarLandsZone(
		@Nullable SparseBigInt worldX,
		@Nullable SparseBigInt worldZ,
		@Nullable FarLandsMode mode
	) {
		if (mode == null || !mode.isEnabled()) {
			return false;
		}
		return isAxisHorizontalOverflow(worldX, mode) || isAxisHorizontalOverflow(worldZ, mode);
	}

	private static boolean isAxisHorizontalOverflow(@Nullable SparseBigInt axis, FarLandsMode mode) {
		if (axis == null || axis.isZero()) {
			return false;
		}
		long bits = axis.bitLength();
		return switch (mode) {
			case OFF -> false;
			case INDEV_20100223, INFDEV_20100227, INFDEV_20100327, BETA_1_7_3 ->
				bits > 60L || Math.abs(axis.longValue()) >= BETA_XZ_THRESHOLD;
			case BETA_1_8 -> bits >= 55L;
			case RELEASE_1_18_2 -> bits >= 79L;
		};
	}

	/**
	 * Returns true when this chunk sits inside a horizontal Far Lands zone or an enabled Sky Far
	 * Lands zone so vanilla 26.4.1 NoiseRouter top-slide clamping should lift above Y=320.
	 */
	public boolean shouldLiftTopSlideForChunk(
		BigOriginAnchor origin,
		ChunkPos chunkPos,
		@Nullable FarLandsMode mode
	) {
		if (mode == null || !mode.isEnabled()) {
			return false;
		}
		SparseBigInt originY = origin.sparseOriginBlockY();
		if (this.skyFarLands && isYInVerticalOverflowZone(originY.add(320L), mode)) {
			return true;
		}
		if (!this.allowAbove320) {
			return false;
		}
		SparseBigInt wx = origin.sparseOriginBlockX().add(chunkPos.getMinBlockX());
		SparseBigInt wz = origin.sparseOriginBlockZ().add(chunkPos.getMinBlockZ());
		return isHorizontalInFarLandsZone(wx, wz, mode);
	}

	/**
	 * Returns true when this chunk sits below Y=-64 inside a Void Far Lands or horizontal Far Lands
	 * zone so vanilla 26.4.1 NoiseRouter bottom-slide clamping should lift naturally.
	 */
	public boolean shouldLiftBottomSlideForChunk(
		BigOriginAnchor origin,
		ChunkPos chunkPos,
		@Nullable FarLandsMode mode
	) {
		if (mode == null || !mode.isEnabled()) {
			return false;
		}
		if (origin.sparseOriginChunkY().signum() >= 0) {
			return false;
		}
		SparseBigInt originY = origin.sparseOriginBlockY();
		if (this.voidFarLands && isYInVerticalOverflowZone(originY.add(-64L), mode)) {
			return true;
		}
		SparseBigInt wx = origin.sparseOriginBlockX().add(chunkPos.getMinBlockX());
		SparseBigInt wz = origin.sparseOriginBlockZ().add(chunkPos.getMinBlockZ());
		return isHorizontalInFarLandsZone(wx, wz, mode);
	}

	/**
	 * Returns true when terrain at {@code worldY} should be capped to air because breaking past
	 * Y=320 is disabled and {@code worldY} is not in an enabled Sky Far Lands overflow zone.
	 */
	public boolean isCappedAbove320(@Nullable SparseBigInt worldY, @Nullable FarLandsMode mode) {
		if (this.allowAbove320 || worldY == null) {
			return false;
		}
		if (worldY.compareTo(VANILLA_CEILING_Y_SPARSE) < 0) {
			return false;
		}
		return !isYInVerticalOverflowZone(worldY, mode);
	}

	/** BigInteger overload of {@link #isCappedAbove320(SparseBigInt, FarLandsMode)}. */
	public boolean isCappedAbove320(@Nullable BigInteger worldY, @Nullable FarLandsMode mode) {
		if (this.allowAbove320 || worldY == null) {
			return false;
		}
		if (worldY.compareTo(VANILLA_CEILING_Y_BIG) < 0) {
			return false;
		}
		return !isYInVerticalOverflowZone(worldY, mode);
	}

	/** Double overload of {@link #isCappedAbove320(SparseBigInt, FarLandsMode)}. */
	public boolean isCappedAbove320(double worldY, @Nullable FarLandsMode mode) {
		if (this.allowAbove320 || Double.isNaN(worldY) || worldY < (double) VANILLA_CEILING_Y) {
			return false;
		}
		return !isYInVerticalOverflowZone(worldY, mode);
	}
}
