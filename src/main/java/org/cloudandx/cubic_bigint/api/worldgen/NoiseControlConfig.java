package org.cloudandx.cubic_bigint.api.worldgen;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Tunable terrain noise parameters shared with world generators; allowFarLands defaults to false.
 */
public record NoiseControlConfig(
	boolean allowFarLands,
	double horizontalScale,
	double verticalScale,
	double heightAmplitude,
	long baseSurfaceY,
	double caveThreshold,
	int octaves,
	Map<String, Double> customParameters
) {
	public static final NoiseControlConfig DEFAULT = new NoiseControlConfig(
		false,
		1.0,
		1.0,
		24.0,
		64L,
		0.45,
		4,
		Map.of()
	);

	public NoiseControlConfig {
		if (!Double.isFinite(horizontalScale) || horizontalScale <= 0.0) {
			throw new IllegalArgumentException("horizontalScale must be finite and > 0: " + horizontalScale);
		}
		if (!Double.isFinite(verticalScale) || verticalScale <= 0.0) {
			throw new IllegalArgumentException("verticalScale must be finite and > 0: " + verticalScale);
		}
		if (!Double.isFinite(heightAmplitude) || heightAmplitude < 0.0) {
			throw new IllegalArgumentException("heightAmplitude must be finite and >= 0: " + heightAmplitude);
		}
		if (!Double.isFinite(caveThreshold)) {
			throw new IllegalArgumentException("caveThreshold must be finite: " + caveThreshold);
		}
		if (octaves < 1 || octaves > 16) {
			throw new IllegalArgumentException("octaves must be in [1, 16]: " + octaves);
		}
		Objects.requireNonNull(customParameters, "customParameters");
		Map<String, Double> copy = new LinkedHashMap<>(customParameters.size());
		for (Map.Entry<String, Double> entry : customParameters.entrySet()) {
			String key = Objects.requireNonNull(entry.getKey(), "custom parameter key");
			Double val = Objects.requireNonNull(entry.getValue(), "custom parameter value");
			if (!Double.isFinite(val)) {
				throw new IllegalArgumentException("Non-finite custom parameter '" + key + "': " + val);
			}
			copy.put(key, val);
		}
		customParameters = Collections.unmodifiableMap(copy);
	}

	public static Builder builder() {
		return new Builder(DEFAULT);
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public double customParameter(String key, double fallback) {
		Objects.requireNonNull(key, "key");
		Double value = customParameters.get(key);
		return value != null ? value : fallback;
	}

	public static final class Builder {
		private boolean allowFarLands;
		private double horizontalScale;
		private double verticalScale;
		private double heightAmplitude;
		private long baseSurfaceY;
		private double caveThreshold;
		private int octaves;
		private final Map<String, Double> customParameters;

		private Builder(NoiseControlConfig source) {
			this.allowFarLands = source.allowFarLands;
			this.horizontalScale = source.horizontalScale;
			this.verticalScale = source.verticalScale;
			this.heightAmplitude = source.heightAmplitude;
			this.baseSurfaceY = source.baseSurfaceY;
			this.caveThreshold = source.caveThreshold;
			this.octaves = source.octaves;
			this.customParameters = new LinkedHashMap<>(source.customParameters);
		}

		public Builder allowFarLands(boolean allowFarLands) {
			this.allowFarLands = allowFarLands;
			return this;
		}

		public Builder horizontalScale(double horizontalScale) {
			this.horizontalScale = horizontalScale;
			return this;
		}

		public Builder verticalScale(double verticalScale) {
			this.verticalScale = verticalScale;
			return this;
		}

		public Builder heightAmplitude(double heightAmplitude) {
			this.heightAmplitude = heightAmplitude;
			return this;
		}

		public Builder baseSurfaceY(long baseSurfaceY) {
			this.baseSurfaceY = baseSurfaceY;
			return this;
		}

		public Builder caveThreshold(double caveThreshold) {
			this.caveThreshold = caveThreshold;
			return this;
		}

		public Builder octaves(int octaves) {
			this.octaves = octaves;
			return this;
		}

		public Builder customParameter(String key, double value) {
			this.customParameters.put(Objects.requireNonNull(key, "key"), value);
			return this;
		}

		public NoiseControlConfig build() {
			return new NoiseControlConfig(
				allowFarLands,
				horizontalScale,
				verticalScale,
				heightAmplitude,
				baseSurfaceY,
				caveThreshold,
				octaves,
				customParameters
			);
		}
	}
}
