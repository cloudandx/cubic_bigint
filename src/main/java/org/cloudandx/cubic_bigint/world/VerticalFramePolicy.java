package org.cloudandx.cubic_bigint.world;

import java.util.Objects;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * Vertical-band rules for floating-origin frames based on the sign of originChunkY
 * (negative deep underground, zero surface band, positive high sky).
 */
public final class VerticalFramePolicy {
	/**
	 * Vertical distance in blocks beyond which clouds and surface weather are skipped.
	 */
	public static final double MAX_ATMOSPHERE_VERTICAL_DISTANCE = 4096.0;

	private static final SparseBigDecimal MAX_ATMOSPHERE_DISTANCE_SPARSE =
		SparseBigDecimal.of(MAX_ATMOSPHERE_VERTICAL_DISTANCE);

	public enum VerticalBand {
		DEEP_UNDERGROUND,
		SURFACE_BAND,
		HIGH_SKY
	}

	private VerticalFramePolicy() {
	}

	public static VerticalBand classify(BigOriginAnchor origin) {
		Objects.requireNonNull(origin, "origin");
		int sign = origin.sparseOriginChunkY().signum();
		if (sign > 0) {
			return VerticalBand.HIGH_SKY;
		}
		if (sign < 0) {
			return VerticalBand.DEEP_UNDERGROUND;
		}
		return VerticalBand.SURFACE_BAND;
	}

	/**
	 * Returns true when solid terrain above a negative originChunkY frame blocks direct skylight (all dimensions except End).
	 */
	public static boolean isSkyOccludedAboveFrame(@Nullable ResourceKey<Level> dimension, BigOriginAnchor origin) {
		Objects.requireNonNull(origin, "origin");
		return origin.sparseOriginChunkY().signum() < 0 && !Level.END.equals(dimension);
	}

	/**
	 * Returns true if the camera's world Y is within maxVerticalDistance of cloudBottomY.
	 */
	public static boolean shouldRenderClouds(
		BigOriginAnchor origin,
		float cloudBottomY,
		double localCameraY,
		double maxVerticalDistance
	) {
		Objects.requireNonNull(origin, "origin");
		if (!Float.isFinite(cloudBottomY) || !Double.isFinite(localCameraY) || !Double.isFinite(maxVerticalDistance)) {
			return false;
		}
		SparseBigDecimal realCameraY = realCameraY(origin, localCameraY);
		SparseBigDecimal verticalDistance = SparseBigDecimal.of((double) cloudBottomY).subtract(realCameraY).abs();
		SparseBigDecimal limit = maxVerticalDistance == MAX_ATMOSPHERE_VERTICAL_DISTANCE
			? MAX_ATMOSPHERE_DISTANCE_SPARSE
			: SparseBigDecimal.of(Math.max(0.0, maxVerticalDistance));
		return verticalDistance.compareTo(limit) <= 0;
	}

	public static boolean shouldRenderClouds(BigOriginAnchor origin, float cloudBottomY, double localCameraY) {
		return shouldRenderClouds(origin, cloudBottomY, localCameraY, MAX_ATMOSPHERE_VERTICAL_DISTANCE);
	}

	/**
	 * Returns true when surface precipitation should render (surface band within MAX_ATMOSPHERE_VERTICAL_DISTANCE).
	 */
	public static boolean shouldRenderWeather(BigOriginAnchor origin, double localCameraY) {
		Objects.requireNonNull(origin, "origin");
		if (origin.sparseOriginChunkY().signum() != 0 || !Double.isFinite(localCameraY)) {
			return false;
		}
		return Math.abs(localCameraY) <= MAX_ATMOSPHERE_VERTICAL_DISTANCE;
	}

	/**
	 * Returns true if the camera's world eye Y is below vanilla minY.
	 */
	public static boolean isCameraBelowMinY(BigOriginAnchor origin, double localEyeY, int minY) {
		Objects.requireNonNull(origin, "origin");
		int sign = origin.sparseOriginChunkY().signum();
		if (sign > 0) {
			return false;
		}
		if (sign < 0) {
			return true;
		}
		return Double.isFinite(localEyeY) && localEyeY < (double) minY;
	}

	/**
	 * Returns the subterranean fill block for DEEP_UNDERGROUND frames, or null for the End.
	 */
	public static @Nullable BlockState deepUndergroundFillState(@Nullable ResourceKey<Level> dimension) {
		if (Level.END.equals(dimension)) {
			return null;
		}
		if (Level.NETHER.equals(dimension)) {
			return Blocks.NETHERRACK.defaultBlockState();
		}
		return Blocks.DEEPSLATE.defaultBlockState();
	}

	private static SparseBigDecimal realCameraY(BigOriginAnchor origin, double localCameraY) {
		SparseBigDecimal localDec = SparseBigDecimal.of(localCameraY);
		if (origin.sparseOriginChunkY().isZero()) {
			return localDec;
		}
		return SparseBigDecimal.of(origin.sparseOriginBlockY()).add(localDec);
	}
}
