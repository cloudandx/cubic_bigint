package org.cloudandx.cubic_bigint.api.worldgen;

import java.util.Objects;

import net.minecraft.resources.Identifier;

/**
 * Context passed to a CubicWorldGenerator during cube generation and sky-occlusion queries.
 */
public record CubicGeneratorContext(
	long worldSeed,
	Identifier dimensionId,
	NoiseControlConfig noiseConfig
) {
	public CubicGeneratorContext {
		Objects.requireNonNull(dimensionId, "dimensionId");
		Objects.requireNonNull(noiseConfig, "noiseConfig");
	}

	public CubicGeneratorContext withNoiseConfig(NoiseControlConfig updated) {
		return new CubicGeneratorContext(worldSeed, dimensionId, updated);
	}
}
