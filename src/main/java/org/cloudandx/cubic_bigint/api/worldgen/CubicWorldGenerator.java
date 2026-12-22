package org.cloudandx.cubic_bigint.api.worldgen;

import net.minecraft.resources.Identifier;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.light.SkyOcclusionProvider;

/**
 * 3D cube world generator registered through CubicWorldGenBridge.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public interface CubicWorldGenerator<B, M> {
	Identifier id();

	/**
	 * Populates base terrain blocks and biomes in the cube.
	 */
	void generateTerrain(CubeData<B, M> cube, CubicGeneratorContext context);

	/**
	 * Optional decoration pass run after base terrain generation.
	 */
	default void decorateFeatures(CubeData<B, M> cube, CubicGeneratorContext context) {
	}

	/**
	 * Returns the baseline sky-occlusion estimator matching this generator's terrain.
	 */
	SkyOcclusionProvider skyOcclusionProvider(CubicGeneratorContext context);
}
