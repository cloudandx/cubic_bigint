package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Configuration for a single custom ore vein entry in Custom Cubic worldgen.
 */
public final class OreConfig {
	public enum Distribution {
		UNIFORM,
		PERIODIC_GAUSS;

		public Distribution next() {
			return this == UNIFORM ? PERIODIC_GAUSS : UNIFORM;
		}

		public static Distribution byName(String name, Distribution fallback) {
			if (name == null) {
				return fallback;
			}
			for (Distribution d : values()) {
				if (d.name().equalsIgnoreCase(name.trim())) {
					return d;
				}
			}
			return fallback;
		}
	}

	private final BlockState blockState;
	private final int spawnSize;
	private final int spawnTries;
	private final float spawnProbability;
	private final Distribution distribution;
	private final float minHeightFactor;
	private final float maxHeightFactor;
	private final float gaussianCenter;
	private final float gaussianSpacing;
	private final float gaussianStdDev;
	private final boolean restrictToBiomes;
	private final List<Identifier> biomes;

	public OreConfig(
		BlockState blockState,
		int spawnSize,
		int spawnTries,
		float spawnProbability,
		Distribution distribution,
		float minHeightFactor,
		float maxHeightFactor,
		float gaussianCenter,
		float gaussianSpacing,
		float gaussianStdDev,
		boolean restrictToBiomes,
		List<Identifier> biomes
	) {
		this.blockState = Objects.requireNonNull(blockState, "blockState");
		this.spawnSize = Math.max(1, Math.min(64, spawnSize));
		this.spawnTries = Math.max(0, Math.min(256, spawnTries));
		this.spawnProbability = Math.max(0.0F, Math.min(1.0F, spawnProbability));
		this.distribution = Objects.requireNonNull(distribution, "distribution");
		this.minHeightFactor = minHeightFactor;
		this.maxHeightFactor = maxHeightFactor;
		this.gaussianCenter = gaussianCenter;
		this.gaussianSpacing = Math.max(0.05F, gaussianSpacing);
		this.gaussianStdDev = Math.max(0.01F, gaussianStdDev);
		this.restrictToBiomes = restrictToBiomes;
		this.biomes = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(biomes, "biomes")));
	}

	public BlockState blockState() {
		return this.blockState;
	}

	public int spawnSize() {
		return this.spawnSize;
	}

	public int spawnTries() {
		return this.spawnTries;
	}

	public float spawnProbability() {
		return this.spawnProbability;
	}

	public Distribution distribution() {
		return this.distribution;
	}

	public float minHeightFactor() {
		return this.minHeightFactor;
	}

	public float maxHeightFactor() {
		return this.maxHeightFactor;
	}

	public float gaussianCenter() {
		return this.gaussianCenter;
	}

	public float gaussianSpacing() {
		return this.gaussianSpacing;
	}

	public float gaussianStdDev() {
		return this.gaussianStdDev;
	}

	public boolean restrictToBiomes() {
		return this.restrictToBiomes;
	}

	public List<Identifier> biomes() {
		return this.biomes;
	}

	public boolean allowsBiome(Identifier biomeId) {
		if (!this.restrictToBiomes) {
			return true;
		}
		return biomeId != null && this.biomes.contains(biomeId);
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public static Builder uniform(BlockState state, int size, int tries, float prob, float minFactor, float maxFactor) {
		return new Builder(state)
			.spawnSize(size)
			.spawnTries(tries)
			.spawnProbability(prob)
			.distribution(Distribution.UNIFORM)
			.minHeightFactor(minFactor)
			.maxHeightFactor(maxFactor);
	}

	public static Builder periodicGauss(
		BlockState state,
		int size,
		int tries,
		float prob,
		float center,
		float spacing,
		float stdDev,
		float minFactor,
		float maxFactor
	) {
		return new Builder(state)
			.spawnSize(size)
			.spawnTries(tries)
			.spawnProbability(prob)
			.distribution(Distribution.PERIODIC_GAUSS)
			.gaussianCenter(center)
			.gaussianSpacing(spacing)
			.gaussianStdDev(stdDev)
			.minHeightFactor(minFactor)
			.maxHeightFactor(maxFactor);
	}

	/**
	 * Default overworld ore list covering classic and 26.4.1 stone/ore blocks.
	 */
	public static List<OreConfig> defaults() {
		float negInf = Float.NEGATIVE_INFINITY;
		float posInf = Float.POSITIVE_INFINITY;
		List<Identifier> mountainBiomes = List.of(
			Identifier.withDefaultNamespace("windswept_hills"),
			Identifier.withDefaultNamespace("windswept_gravelly_hills"),
			Identifier.withDefaultNamespace("windswept_forest"),
			Identifier.withDefaultNamespace("meadow"),
			Identifier.withDefaultNamespace("grove"),
			Identifier.withDefaultNamespace("snowy_slopes"),
			Identifier.withDefaultNamespace("jagged_peaks"),
			Identifier.withDefaultNamespace("frozen_peaks"),
			Identifier.withDefaultNamespace("stony_peaks")
		);
		List<Identifier> badlandsBiomes = List.of(
			Identifier.withDefaultNamespace("badlands"),
			Identifier.withDefaultNamespace("eroded_badlands"),
			Identifier.withDefaultNamespace("wooded_badlands")
		);

		List<OreConfig> list = new ArrayList<>();
		list.add(uniform(Blocks.DIRT.defaultBlockState(), 33, 10, 0.063F, negInf, posInf).build());
		list.add(uniform(Blocks.GRAVEL.defaultBlockState(), 33, 8, 0.063F, negInf, posInf).build());
		list.add(uniform(Blocks.GRANITE.defaultBlockState(), 33, 10, 0.200F, negInf, 0.25F).build());
		list.add(uniform(Blocks.DIORITE.defaultBlockState(), 33, 10, 0.200F, negInf, 0.25F).build());
		list.add(uniform(Blocks.ANDESITE.defaultBlockState(), 33, 10, 0.200F, negInf, 0.25F).build());
		list.add(uniform(Blocks.TUFF.defaultBlockState(), 33, 8, 0.200F, negInf, -1.0F).build());
		list.add(uniform(Blocks.COAL_ORE.defaultBlockState(), 17, 20, 0.125F, negInf, 1.0F).build());
		list.add(uniform(Blocks.IRON_ORE.defaultBlockState(), 9, 20, 0.250F, negInf, 0.0F).build());
		list.add(uniform(Blocks.COPPER_ORE.defaultBlockState(), 10, 16, 0.250F, -1.25F, 0.75F).build());
		list.add(uniform(Blocks.GOLD_ORE.defaultBlockState(), 9, 2, 0.500F, negInf, -0.50F).build());
		list.add(uniform(Blocks.REDSTONE_ORE.defaultBlockState(), 8, 8, 1.000F, negInf, -0.75F).build());
		list.add(uniform(Blocks.DIAMOND_ORE.defaultBlockState(), 8, 1, 1.000F, negInf, -0.75F).build());
		list.add(uniform(Blocks.EMERALD_ORE.defaultBlockState(), 1, 11, 0.286F, negInf, 0.0F)
			.restrictToBiomes(true).biomes(mountainBiomes).build());
		list.add(uniform(Blocks.INFESTED_STONE.defaultBlockState(), 7, 7, 0.250F, negInf, -0.50F)
			.restrictToBiomes(true).biomes(mountainBiomes).build());
		list.add(uniform(Blocks.GOLD_ORE.defaultBlockState(), 20, 2, 0.500F, -0.50F, 0.25F)
			.restrictToBiomes(true).biomes(badlandsBiomes).build());
		list.add(periodicGauss(
			Blocks.LAPIS_ORE.defaultBlockState(),
			7, 1, 0.933F, -0.75F, 3.0F, 0.112F, negInf, -0.50F
		).build());
		return list;
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.add("blockstate", BlockStateStringCodec.toJson(this.blockState));
		obj.addProperty("spawnSize", this.spawnSize);
		obj.addProperty("spawnTries", this.spawnTries);
		obj.addProperty("spawnProbability", this.spawnProbability);
		obj.addProperty("distribution", this.distribution.name());
		obj.addProperty("minHeight", encodeFloat(this.minHeightFactor));
		obj.addProperty("maxHeight", encodeFloat(this.maxHeightFactor));
		if (this.distribution == Distribution.PERIODIC_GAUSS) {
			obj.addProperty("gaussianCenter", this.gaussianCenter);
			obj.addProperty("gaussianSpacing", this.gaussianSpacing);
			obj.addProperty("gaussianStdDev", this.gaussianStdDev);
		}
		obj.addProperty("restrictToBiomes", this.restrictToBiomes);
		if (!this.biomes.isEmpty()) {
			JsonArray arr = new JsonArray();
			for (Identifier biome : this.biomes) {
				arr.add(biome.toString());
			}
			obj.add("biomes", arr);
		}
		return obj;
	}

	public static OreConfig fromJson(JsonObject obj) {
		BlockState state = BlockStateStringCodec.fromJson(obj.get("blockstate"), Blocks.COAL_ORE.defaultBlockState());
		int size = obj.has("spawnSize") ? obj.get("spawnSize").getAsInt() : 8;
		int tries = obj.has("spawnTries") ? obj.get("spawnTries").getAsInt() : 4;
		float prob = obj.has("spawnProbability") ? obj.get("spawnProbability").getAsFloat() : 1.0F;
		Distribution dist = Distribution.byName(
			obj.has("distribution") ? obj.get("distribution").getAsString() : null,
			Distribution.UNIFORM
		);
		float minH = decodeFloat(obj.get("minHeight"), Float.NEGATIVE_INFINITY);
		float maxH = decodeFloat(obj.get("maxHeight"), Float.POSITIVE_INFINITY);
		float gCenter = obj.has("gaussianCenter") ? obj.get("gaussianCenter").getAsFloat() : -0.75F;
		float gSpacing = obj.has("gaussianSpacing") ? obj.get("gaussianSpacing").getAsFloat() : 3.0F;
		float gStd = obj.has("gaussianStdDev") ? obj.get("gaussianStdDev").getAsFloat() : 0.112F;
		boolean restrict = obj.has("restrictToBiomes") && obj.get("restrictToBiomes").getAsBoolean();
		List<Identifier> biomeList = new ArrayList<>();
		if (obj.has("biomes") && obj.get("biomes").isJsonArray()) {
			for (JsonElement elem : obj.getAsJsonArray("biomes")) {
				if (elem.isJsonPrimitive()) {
					Identifier id = Identifier.tryParse(elem.getAsString());
					if (id != null) {
						biomeList.add(id);
					}
				}
			}
		}
		return new OreConfig(state, size, tries, prob, dist, minH, maxH, gCenter, gSpacing, gStd, restrict, biomeList);
	}

	private static String encodeFloat(float value) {
		if (Float.isInfinite(value)) {
			return value < 0.0F ? "-Infinity" : "Infinity";
		}
		return Float.toString(value);
	}

	private static float decodeFloat(JsonElement element, float fallback) {
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		if (element.isJsonPrimitive()) {
			if (element.getAsJsonPrimitive().isNumber()) {
				return element.getAsFloat();
			}
			String raw = element.getAsString().trim();
			if ("-Infinity".equalsIgnoreCase(raw)) {
				return Float.NEGATIVE_INFINITY;
			}
			if ("Infinity".equalsIgnoreCase(raw) || "+Infinity".equalsIgnoreCase(raw)) {
				return Float.POSITIVE_INFINITY;
			}
			try {
				return Float.parseFloat(raw);
			} catch (NumberFormatException ignored) {
				return fallback;
			}
		}
		return fallback;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof OreConfig other)) {
			return false;
		}
		return this.spawnSize == other.spawnSize
			&& this.spawnTries == other.spawnTries
			&& Float.compare(this.spawnProbability, other.spawnProbability) == 0
			&& this.distribution == other.distribution
			&& Float.compare(this.minHeightFactor, other.minHeightFactor) == 0
			&& Float.compare(this.maxHeightFactor, other.maxHeightFactor) == 0
			&& Float.compare(this.gaussianCenter, other.gaussianCenter) == 0
			&& Float.compare(this.gaussianSpacing, other.gaussianSpacing) == 0
			&& Float.compare(this.gaussianStdDev, other.gaussianStdDev) == 0
			&& this.restrictToBiomes == other.restrictToBiomes
			&& this.blockState.equals(other.blockState)
			&& this.biomes.equals(other.biomes);
	}

	@Override
	public int hashCode() {
		return Objects.hash(
			this.blockState,
			this.spawnSize,
			this.spawnTries,
			this.spawnProbability,
			this.distribution,
			this.minHeightFactor,
			this.maxHeightFactor,
			this.gaussianCenter,
			this.gaussianSpacing,
			this.gaussianStdDev,
			this.restrictToBiomes,
			this.biomes
		);
	}

	public static final class Builder {
		private BlockState blockState;
		private int spawnSize = 8;
		private int spawnTries = 4;
		private float spawnProbability = 1.0F;
		private Distribution distribution = Distribution.UNIFORM;
		private float minHeightFactor = Float.NEGATIVE_INFINITY;
		private float maxHeightFactor = Float.POSITIVE_INFINITY;
		private float gaussianCenter = -0.75F;
		private float gaussianSpacing = 3.0F;
		private float gaussianStdDev = 0.112F;
		private boolean restrictToBiomes;
		private List<Identifier> biomes = new ArrayList<>();

		public Builder(BlockState blockState) {
			this.blockState = Objects.requireNonNull(blockState, "blockState");
		}

		private Builder(OreConfig src) {
			this.blockState = src.blockState;
			this.spawnSize = src.spawnSize;
			this.spawnTries = src.spawnTries;
			this.spawnProbability = src.spawnProbability;
			this.distribution = src.distribution;
			this.minHeightFactor = src.minHeightFactor;
			this.maxHeightFactor = src.maxHeightFactor;
			this.gaussianCenter = src.gaussianCenter;
			this.gaussianSpacing = src.gaussianSpacing;
			this.gaussianStdDev = src.gaussianStdDev;
			this.restrictToBiomes = src.restrictToBiomes;
			this.biomes = new ArrayList<>(src.biomes);
		}

		public Builder blockState(BlockState blockState) {
			this.blockState = Objects.requireNonNull(blockState, "blockState");
			return this;
		}

		public Builder spawnSize(int spawnSize) {
			this.spawnSize = spawnSize;
			return this;
		}

		public Builder spawnTries(int spawnTries) {
			this.spawnTries = spawnTries;
			return this;
		}

		public Builder spawnProbability(float spawnProbability) {
			this.spawnProbability = spawnProbability;
			return this;
		}

		public Builder distribution(Distribution distribution) {
			this.distribution = Objects.requireNonNull(distribution, "distribution");
			return this;
		}

		public Builder minHeightFactor(float minHeightFactor) {
			this.minHeightFactor = minHeightFactor;
			return this;
		}

		public Builder maxHeightFactor(float maxHeightFactor) {
			this.maxHeightFactor = maxHeightFactor;
			return this;
		}

		public Builder gaussianCenter(float gaussianCenter) {
			this.gaussianCenter = gaussianCenter;
			return this;
		}

		public Builder gaussianSpacing(float gaussianSpacing) {
			this.gaussianSpacing = gaussianSpacing;
			return this;
		}

		public Builder gaussianStdDev(float gaussianStdDev) {
			this.gaussianStdDev = gaussianStdDev;
			return this;
		}

		public Builder restrictToBiomes(boolean restrictToBiomes) {
			this.restrictToBiomes = restrictToBiomes;
			return this;
		}

		public Builder biomes(List<Identifier> biomes) {
			this.biomes = new ArrayList<>(biomes);
			return this;
		}

		public OreConfig build() {
			return new OreConfig(
				this.blockState,
				this.spawnSize,
				this.spawnTries,
				this.spawnProbability,
				this.distribution,
				this.minHeightFactor,
				this.maxHeightFactor,
				this.gaussianCenter,
				this.gaussianSpacing,
				this.gaussianStdDev,
				this.restrictToBiomes,
				this.biomes
			);
		}
	}
}
