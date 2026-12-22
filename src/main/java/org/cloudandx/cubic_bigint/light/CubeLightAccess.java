package org.cloudandx.cubic_bigint.light;

import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;

/**
 * Lookup for loaded 16x16x16 cubes used by CubicLightEngine.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
@FunctionalInterface
public interface CubeLightAccess<B, M> {
	/**
	 * Returns the loaded cube at pos, or null if unloaded.
	 */
	CubeData<B, M> getLoadedCube(CubePos pos);

	default boolean isCubeLoaded(CubePos pos) {
		return getLoadedCube(pos) != null;
	}
}
