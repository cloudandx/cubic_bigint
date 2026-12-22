package org.cloudandx.cubic_bigint.worldgen.config;

/**
 * Selects which terrain density pipeline generates blocks in a Custom Cubic world.
 */
public enum GeneratorMode {
	/** Classic 3D Low/High/Selector/Depth Perlin terrain with full vertical height. */
	CLASSIC_CUBIC("Classic Cubic 3D"),
	/** Modern 26.4.1 NoiseRouter terrain with channel overrides and aquifers. */
	MODERN_NOISE_ROUTER("Modern 26.4 NoiseRouter"),
	/** Blends 26.4.1 NoiseRouter macro terrain/caves with Cubic 3D vertical noise. */
	HYBRID("Hybrid (26.4 + Cubic 3D)");

	private final String displayName;

	GeneratorMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return this.displayName;
	}

	public GeneratorMode next() {
		GeneratorMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}

	public static GeneratorMode byName(String name, GeneratorMode fallback) {
		if (name == null || name.isBlank()) {
			return fallback;
		}
		for (GeneratorMode mode : values()) {
			if (mode.name().equalsIgnoreCase(name.trim())) {
				return mode;
			}
		}
		return fallback;
	}
}
