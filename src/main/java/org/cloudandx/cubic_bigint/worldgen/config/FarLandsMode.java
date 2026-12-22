package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.Locale;

/**
 * Historical Far Lands noise era selected when the Far Lands toggle is enabled.
 */
public enum FarLandsMode {
	/** Exact BigInteger lattice reduction with Far Lands disabled. */
	OFF("Off (Exact BigInt)", true),
	/** Indev 20100223 historical noise engine slot (awaiting exact vanilla noise source). */
	INDEV_20100223("Indev 20100223 (Pending Source)", false),
	/** Infdev 20100227 - 20100325 historical noise engine slot (awaiting exact vanilla noise source). */
	INFDEV_20100227("Infdev 20100227-0325 (Pending Source)", false),
	/** Infdev 20100327 historical noise engine slot (awaiting exact vanilla noise source). */
	INFDEV_20100327("Infdev 20100327 (Pending Source)", false),
	/** Beta 1.7.3 unwrapped 3D Perlin noise with natural 32-bit int overflow (XZ 12,550,824, Y 25,101,648). */
	BETA_1_7_3("Beta 1.7.3 (12.55M / Y 25.1M)", true),
	/** Beta 1.8 - Release 1.13.2 XZ-only long wrap modulo 16,777,216 (XZ 5.39e16, Y 25.1M). */
	BETA_1_8("Beta 1.8-1.13.2 (5.39e16 / Y 25.1M)", true),
	/** Release 1.18.2+ PerlinNoise.wrap modulo 33,554,432 natural overflow on X, Y, Z. */
	RELEASE_1_18_2("1.18.2+ (1.81e24)", true);

	private static final FarLandsMode[] ENABLED_VALUES = {
		BETA_1_7_3,
		BETA_1_8,
		RELEASE_1_18_2
	};

	private final String displayName;
	private final boolean noisePortReady;

	FarLandsMode(String displayName, boolean noisePortReady) {
		this.displayName = displayName;
		this.noisePortReady = noisePortReady;
	}

	public String displayName() {
		return this.displayName;
	}

	/** Returns true when Far Lands overflow is enabled (any mode other than {@link #OFF}). */
	public boolean isEnabled() {
		return this != OFF;
	}

	/**
	 * Returns true when this mode's exact historical noise engine is ported and active, or false for
	 * historical Indev/Infdev slots awaiting exact vanilla source code.
	 */
	public boolean isNoisePortReady() {
		return this.noisePortReady;
	}

	/** Returns true for early Indev/Infdev eras dispatched through dedicated historical noise engines. */
	public boolean usesHistoricalEngine() {
		return this == INDEV_20100223 || this == INFDEV_20100227 || this == INFDEV_20100327;
	}

	/** Returns the implemented Far Lands eras shown when the Enable Far Lands toggle is ON. */
	public static FarLandsMode[] enabledValues() {
		return ENABLED_VALUES.clone();
	}

	public FarLandsMode next() {
		FarLandsMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}

	/** Cycles across the implemented enabled eras without returning to {@link #OFF}. */
	public FarLandsMode nextEnabled() {
		for (int i = 0; i < ENABLED_VALUES.length; i++) {
			if (ENABLED_VALUES[i] == this) {
				return ENABLED_VALUES[(i + 1) % ENABLED_VALUES.length];
			}
		}
		return ENABLED_VALUES[0];
	}

	public static FarLandsMode byName(String name, FarLandsMode fallback) {
		if (name == null || name.isBlank()) {
			return fallback;
		}
		String normalized = name.trim().toUpperCase(Locale.ROOT);
		if ("INFDEV_20100227_20100325".equals(normalized) || "INFDEV_20100227_0325".equals(normalized)) {
			return INFDEV_20100227;
		}
		if ("BETA_1_8_1_13_2".equals(normalized) || "BETA_1_8_TO_1_13_2".equals(normalized) || "BETA_1_8_1_12_2".equals(normalized)) {
			return BETA_1_8;
		}
		for (FarLandsMode mode : values()) {
			if (mode.name().equalsIgnoreCase(normalized)) {
				return mode;
			}
		}
		return fallback;
	}
}
