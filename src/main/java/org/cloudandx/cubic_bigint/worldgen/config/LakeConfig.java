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
 * Configuration for a custom surface and underground lake entry.
 */
public final class LakeConfig {
	public enum BiomeSelectMode {
		EXCLUDE,
		INCLUDE;

		public BiomeSelectMode toggle() {
			return this == EXCLUDE ? INCLUDE : EXCLUDE;
		}

		public static BiomeSelectMode byName(String name, BiomeSelectMode fallback) {
			if (name == null) {
				return fallback;
			}
			for (BiomeSelectMode mode : values()) {
				if (mode.name().equalsIgnoreCase(name.trim())) {
					return mode;
				}
			}
			return fallback;
		}
	}

	private final BlockState blockState;
	private final BiomeSelectMode biomeSelectMode;
	private final List<Identifier> biomes;
	private final ProbabilityCurve undergroundProbability;
	private final ProbabilityCurve surfaceProbability;

	public LakeConfig(
		BlockState blockState,
		BiomeSelectMode biomeSelectMode,
		List<Identifier> biomes,
		ProbabilityCurve undergroundProbability,
		ProbabilityCurve surfaceProbability
	) {
		this.blockState = Objects.requireNonNull(blockState, "blockState");
		this.biomeSelectMode = Objects.requireNonNull(biomeSelectMode, "biomeSelectMode");
		this.biomes = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(biomes, "biomes")));
		this.undergroundProbability = Objects.requireNonNull(undergroundProbability, "undergroundProbability");
		this.surfaceProbability = Objects.requireNonNull(surfaceProbability, "surfaceProbability");
	}

	public BlockState blockState() {
		return this.blockState;
	}

	public BiomeSelectMode biomeSelectMode() {
		return this.biomeSelectMode;
	}

	public List<Identifier> biomes() {
		return this.biomes;
	}

	public ProbabilityCurve undergroundProbability() {
		return this.undergroundProbability;
	}

	public ProbabilityCurve surfaceProbability() {
		return this.surfaceProbability;
	}

	public boolean allowsBiome(Identifier biomeId) {
		boolean listed = biomeId != null && this.biomes.contains(biomeId);
		return this.biomeSelectMode == BiomeSelectMode.INCLUDE ? listed : !listed;
	}

	public LakeConfig withBlockState(BlockState newState) {
		return new LakeConfig(newState, this.biomeSelectMode, this.biomes, this.undergroundProbability, this.surfaceProbability);
	}

	public LakeConfig withBiomeSelectMode(BiomeSelectMode mode) {
		return new LakeConfig(this.blockState, mode, this.biomes, this.undergroundProbability, this.surfaceProbability);
	}

	public LakeConfig withBiomes(List<Identifier> newBiomes) {
		return new LakeConfig(this.blockState, this.biomeSelectMode, newBiomes, this.undergroundProbability, this.surfaceProbability);
	}

	public LakeConfig withUndergroundProbability(ProbabilityCurve curve) {
		return new LakeConfig(this.blockState, this.biomeSelectMode, this.biomes, curve, this.surfaceProbability);
	}

	public LakeConfig withSurfaceProbability(ProbabilityCurve curve) {
		return new LakeConfig(this.blockState, this.biomeSelectMode, this.biomes, this.undergroundProbability, curve);
	}

	public static List<LakeConfig> defaults() {
		List<LakeConfig> list = new ArrayList<>();
		list.add(new LakeConfig(
			Blocks.LAVA.defaultBlockState(),
			BiomeSelectMode.EXCLUDE,
			List.of(),
			ProbabilityCurve.defaultLavaUnderground(),
			ProbabilityCurve.defaultLavaSurface()
		));
		list.add(new LakeConfig(
			Blocks.WATER.defaultBlockState(),
			BiomeSelectMode.EXCLUDE,
			List.of(Identifier.withDefaultNamespace("desert")),
			ProbabilityCurve.defaultWaterUnderground(),
			ProbabilityCurve.defaultWaterSurface()
		));
		return list;
	}

	public static LakeConfig createDefaultFor(BlockState blockState) {
		return new LakeConfig(
			blockState,
			BiomeSelectMode.EXCLUDE,
			List.of(),
			ProbabilityCurve.constant(0.2),
			ProbabilityCurve.constant(0.2)
		);
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.add("block", BlockStateStringCodec.toJson(this.blockState));
		JsonArray biomeArr = new JsonArray();
		for (Identifier biome : this.biomes) {
			biomeArr.add(biome.toString());
		}
		obj.add("biomes", biomeArr);
		obj.addProperty("biomeSelect", this.biomeSelectMode.name());
		obj.add("surfaceProbability", this.surfaceProbability.toJson());
		obj.add("mainProbability", this.undergroundProbability.toJson());
		return obj;
	}

	public static LakeConfig fromJson(JsonObject obj) {
		BlockState state = BlockStateStringCodec.fromJson(obj.get("block"), Blocks.WATER.defaultBlockState());
		BiomeSelectMode mode = BiomeSelectMode.byName(
			obj.has("biomeSelect") ? obj.get("biomeSelect").getAsString() : null,
			BiomeSelectMode.EXCLUDE
		);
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
		ProbabilityCurve surface = ProbabilityCurve.fromJson(obj.get("surfaceProbability"), ProbabilityCurve.constant(0.05));
		JsonElement undergroundElem = obj.has("mainProbability") ? obj.get("mainProbability") : obj.get("undergroundProbability");
		ProbabilityCurve underground = ProbabilityCurve.fromJson(undergroundElem, ProbabilityCurve.constant(0.01));
		return new LakeConfig(state, mode, biomeList, underground, surface);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof LakeConfig other)) {
			return false;
		}
		return this.blockState.equals(other.blockState)
			&& this.biomeSelectMode == other.biomeSelectMode
			&& this.biomes.equals(other.biomes)
			&& this.undergroundProbability.equals(other.undergroundProbability)
			&& this.surfaceProbability.equals(other.surfaceProbability);
	}

	@Override
	public int hashCode() {
		return Objects.hash(this.blockState, this.biomeSelectMode, this.biomes, this.undergroundProbability, this.surfaceProbability);
	}
}
