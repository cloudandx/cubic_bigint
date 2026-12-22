package org.cloudandx.cubic_bigint.api.worldgen;

/**
 * Creates a CubicWorldGenerator for a given CubicGeneratorContext.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
@FunctionalInterface
public interface CubicWorldGeneratorFactory<B, M> {
	CubicWorldGenerator<B, M> create(CubicGeneratorContext context);
}
