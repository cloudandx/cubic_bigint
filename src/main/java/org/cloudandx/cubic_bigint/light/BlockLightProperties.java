package org.cloudandx.cubic_bigint.light;

/**
 * Light emission and opacity lookup for block states used by CubicLightEngine.
 *
 * @param <B> block state type
 */
public interface BlockLightProperties<B> {
	/**
	 * Emitted light level in [0, 15].
	 */
	int emission(B state);

	/**
	 * Light attenuation in [0, 15]: 0 passes vertical skylight unattenuated, 1..14 filters, 15 blocks all light.
	 */
	int opacity(B state);

	/**
	 * Returns true if state interrupts direct skylight.
	 */
	default boolean blocksDirectSkyLight(B state) {
		return opacity(state) > 0;
	}
}
