package org.cloudandx.cubic_bigint.light;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

/**
 * Supplies baseline sky-occlusion heights for unvisited columns without loading the column between them.
 */
@FunctionalInterface
public interface SkyOcclusionProvider {
	/**
	 * Returns the estimated highest sky-blocking Y in column (blockX, blockZ), or empty for open void.
	 */
	Optional<BigInteger> estimatedSkyOccluderY(BigInteger blockX, BigInteger blockZ);

	static SkyOcclusionProvider openVoid() {
		return (x, z) -> Optional.empty();
	}

	static SkyOcclusionProvider flatSurface(BigInteger surfaceY) {
		Objects.requireNonNull(surfaceY, "surfaceY");
		Optional<BigInteger> surface = Optional.of(surfaceY);
		return (x, z) -> surface;
	}

	static SkyOcclusionProvider flatSurface(long surfaceY) {
		return flatSurface(BigInteger.valueOf(surfaceY));
	}
}
