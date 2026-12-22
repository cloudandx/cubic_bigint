package org.cloudandx.cubic_bigint.worldgen.noise;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.jspecify.annotations.Nullable;

/**
 * Registry and clean-room dispatch boundary for era-specific historical Far Lands noise engines.
 *
 * <p>Beta 1.7.3, Beta 1.8 - Release 1.13.2, and Release 1.18.2+ execute directly through the ported
 * {@link CubicPerlinOctaves} / {@link CubicTerrainSampler} and vanilla 26.4.1 NoiseRouter pipelines.
 * Indev 20100223, Infdev 20100227 - 20100325, and Infdev 20100327 plug into dedicated
 * {@link HistoricalNoiseEngine} implementations once their exact vanilla noise formulas are supplied.
 */
public final class HistoricalFarLandsNoise {
	/**
	 * Dedicated noise-to-density engine for a historical Minecraft era (e.g. Indev 20100223 or
	 * Infdev 20100227 - 20100325 2D/combined noise, or Infdev 20100327 3D noise).
	 */
	public interface HistoricalNoiseEngine {
		FarLandsMode era();

		/**
		 * Populates a 4x8x4-aligned lattice region indexed {@code (ix * sizeZ + iz) * sizeY + iy}.
		 */
		double[] sampleLatticeRegion(
			BigSeed seed,
			CustomCubicSettings settings,
			SparseBigInt startBlockX,
			SparseBigInt startBlockY,
			SparseBigInt startBlockZ,
			int sizeX,
			int sizeY,
			int sizeZ,
			double[] biomeBaseGrid,
			double[] biomeVarGrid
		);

		/**
		 * Samples density at a single block coordinate (positive = solid, <= 0 = air/fluid).
		 */
		double sampleDensity(
			BigSeed seed,
			CustomCubicSettings settings,
			SparseBigInt blockX,
			SparseBigInt blockY,
			SparseBigInt blockZ,
			double biomeBaseHeight,
			double biomeHeightVariation
		);
	}

	private static final Map<FarLandsMode, HistoricalNoiseEngine> ENGINES = new ConcurrentHashMap<>();

	private HistoricalFarLandsNoise() {
	}

	/** Registers a dedicated historical noise engine for an era. */
	public static void registerEngine(HistoricalNoiseEngine engine) {
		Objects.requireNonNull(engine, "engine");
		ENGINES.put(Objects.requireNonNull(engine.era(), "engine.era"), engine);
	}

	/** Removes any registered historical noise engine for {@code mode}. */
	public static @Nullable HistoricalNoiseEngine unregisterEngine(@Nullable FarLandsMode mode) {
		return mode == null ? null : ENGINES.remove(mode);
	}

	/** Returns the registered historical noise engine for {@code mode}, or {@code null} if none. */
	public static @Nullable HistoricalNoiseEngine engineFor(@Nullable FarLandsMode mode) {
		return mode == null ? null : ENGINES.get(mode);
	}

	/** Returns true when {@code mode} has a dedicated custom historical engine installed. */
	public static boolean hasRegisteredEngine(@Nullable FarLandsMode mode) {
		return engineFor(mode) != null;
	}
}
