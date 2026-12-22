package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Layer configuration for Flat Cubic worlds supporting arbitrary negative and positive Y ranges.
 */
public final class FlatCubicSettings {
	public record Layer(long fromY, long toY, BlockState blockState) {
		public Layer {
			Objects.requireNonNull(blockState, "blockState");
		}

		/** Returns {@code true} when {@code fromY > toY}. */
		public boolean isInverted() {
			return this.fromY > this.toY;
		}

		public long minY() {
			return Math.min(this.fromY, this.toY);
		}

		public long maxY() {
			return Math.max(this.fromY, this.toY);
		}

		/** Returns a layer with {@code fromY <= toY}, swapping bounds only when inverted. */
		public Layer normalized() {
			return this.fromY <= this.toY ? this : new Layer(this.toY, this.fromY, this.blockState);
		}

		public boolean contains(long y) {
			return this.fromY <= this.toY && y >= this.fromY && y <= this.toY;
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("fromY", this.fromY);
			obj.addProperty("toY", this.toY);
			obj.add("blockState", BlockStateStringCodec.toJson(this.blockState));
			return obj;
		}

		public static Layer fromJson(JsonObject obj) {
			long from = readLong(obj, "fromY", 0L);
			long to = readLong(obj, "toY", from);
			BlockState state = BlockStateStringCodec.fromJson(obj.get("blockState"), Blocks.STONE.defaultBlockState());
			return new Layer(from, to, state);
		}

		private static long readLong(JsonObject obj, String key, long fallback) {
			if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
				return fallback;
			}
			try {
				if (obj.get(key).getAsJsonPrimitive().isBoolean()) {
					return fallback;
				}
				return obj.get(key).getAsLong();
			} catch (NumberFormatException | UnsupportedOperationException ex) {
				return fallback;
			}
		}
	}

	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Gson COMPACT_GSON = new GsonBuilder().disableHtmlEscaping().create();

	public static final Codec<FlatCubicSettings> CODEC = Codec.STRING.comapFlatMap(
		json -> {
			try {
				return DataResult.success(fromJson(json));
			} catch (RuntimeException ex) {
				return DataResult.error(() -> "Invalid FlatCubicSettings JSON: " + ex.getMessage());
			}
		},
		settings -> settings.toJson(false)
	);

	public List<Layer> layers = new ArrayList<>();
	public String biome = "minecraft:plains";
	public boolean generateStructures = false;

	public static FlatCubicSettings defaults() {
		FlatCubicSettings s = new FlatCubicSettings();
		s.layers.add(new Layer(-64L, -64L, Blocks.BEDROCK.defaultBlockState()));
		s.layers.add(new Layer(-63L, -1L, Blocks.DEEPSLATE.defaultBlockState()));
		s.layers.add(new Layer(0L, 59L, Blocks.STONE.defaultBlockState()));
		s.layers.add(new Layer(60L, 62L, Blocks.DIRT.defaultBlockState()));
		s.layers.add(new Layer(63L, 63L, Blocks.GRASS_BLOCK.defaultBlockState()));
		return s;
	}

	public static FlatCubicSettings classicFlatPreset() {
		FlatCubicSettings s = new FlatCubicSettings();
		s.layers.add(new Layer(0L, 0L, Blocks.BEDROCK.defaultBlockState()));
		s.layers.add(new Layer(1L, 2L, Blocks.DIRT.defaultBlockState()));
		s.layers.add(new Layer(3L, 3L, Blocks.GRASS_BLOCK.defaultBlockState()));
		return s;
	}

	public static FlatCubicSettings deepStonePreset() {
		FlatCubicSettings s = new FlatCubicSettings();
		s.layers.add(new Layer(-1024L, -1L, Blocks.DEEPSLATE.defaultBlockState()));
		s.layers.add(new Layer(0L, 255L, Blocks.STONE.defaultBlockState()));
		s.layers.add(new Layer(256L, 259L, Blocks.DIRT.defaultBlockState()));
		s.layers.add(new Layer(260L, 260L, Blocks.GRASS_BLOCK.defaultBlockState()));
		return s;
	}

	public static FlatCubicSettings waterWorldPreset() {
		FlatCubicSettings s = new FlatCubicSettings();
		s.biome = "minecraft:deep_ocean";
		s.layers.add(new Layer(-64L, -64L, Blocks.BEDROCK.defaultBlockState()));
		s.layers.add(new Layer(-63L, -10L, Blocks.STONE.defaultBlockState()));
		s.layers.add(new Layer(-9L, -5L, Blocks.DIRT.defaultBlockState()));
		s.layers.add(new Layer(-4L, 0L, Blocks.SAND.defaultBlockState()));
		s.layers.add(new Layer(1L, 63L, Blocks.WATER.defaultBlockState()));
		return s;
	}

	public static FlatCubicSettings voidPreset() {
		FlatCubicSettings s = new FlatCubicSettings();
		s.biome = "minecraft:the_void";
		return s;
	}

	public static Map<String, FlatCubicSettings> builtInPresets() {
		Map<String, FlatCubicSettings> map = new LinkedHashMap<>();
		map.put("Default Cubic Flat", defaults());
		map.put("Classic Flat", classicFlatPreset());
		map.put("Deep Stone (-1024..260)", deepStonePreset());
		map.put("Water World", waterWorldPreset());
		map.put("The Void", voidPreset());
		return Collections.unmodifiableMap(map);
	}

	public BlockState blockAt(long worldY) {
		for (int i = this.layers.size() - 1; i >= 0; i--) {
			Layer layer = this.layers.get(i);
			if (layer.contains(worldY)) {
				return layer.blockState();
			}
		}
		return Blocks.AIR.defaultBlockState();
	}

	public long topSolidY() {
		long top = 0L;
		boolean found = false;
		for (Layer layer : this.layers) {
			if (!layer.blockState().isAir() && !layer.isInverted() && (!found || layer.toY() > top)) {
				top = layer.toY();
				found = true;
			}
		}
		return found ? top : 64L;
	}

	/** Returns {@code true} if any layer has {@code fromY > toY}. */
	public boolean hasInvertedLayers() {
		for (Layer layer : this.layers) {
			if (layer.isInverted()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Swaps {@code fromY} and {@code toY} on every inverted layer in place.
	 *
	 * @return number of layers that were fixed
	 */
	public int fixInvertedLayers() {
		int fixed = 0;
		for (int i = 0; i < this.layers.size(); i++) {
			Layer layer = this.layers.get(i);
			if (layer.isInverted()) {
				this.layers.set(i, layer.normalized());
				fixed++;
			}
		}
		return fixed;
	}

	/**
	 * Counts modified fields and layer entries relative to {@code other}
	 * (or {@link #defaults()} when {@code other} is null).
	 */
	public int countDifferencesFrom(FlatCubicSettings other) {
		FlatCubicSettings ref = other != null ? other : defaults();
		int diff = 0;
		if (!Objects.equals(normBiome(this.biome), normBiome(ref.biome))) {
			diff++;
		}
		if (this.generateStructures != ref.generateStructures) {
			diff++;
		}
		int minLayers = Math.min(this.layers.size(), ref.layers.size());
		for (int i = 0; i < minLayers; i++) {
			if (!Objects.equals(this.layers.get(i), ref.layers.get(i))) {
				diff++;
			}
		}
		diff += Math.abs(this.layers.size() - ref.layers.size());
		return diff;
	}

	public FlatCubicSettings copy() {
		FlatCubicSettings copy = new FlatCubicSettings();
		copy.biome = normBiome(this.biome);
		copy.generateStructures = this.generateStructures;
		copy.layers = new ArrayList<>(this.layers);
		return copy;
	}

	public String toJson(boolean pretty) {
		JsonObject root = new JsonObject();
		root.addProperty("biome", this.biome == null ? "minecraft:plains" : this.biome);
		root.addProperty("generateStructures", this.generateStructures);
		JsonArray arr = new JsonArray();
		for (Layer layer : this.layers) {
			arr.add(layer.toJson());
		}
		root.add("layers", arr);
		return (pretty ? PRETTY_GSON : COMPACT_GSON).toJson(root);
	}

	public static FlatCubicSettings fromJson(String json) {
		if (json == null || json.isBlank()) {
			return defaults();
		}
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) {
			throw new IllegalArgumentException("Expected JSON object");
		}
		JsonObject root = parsed.getAsJsonObject();
		FlatCubicSettings s = new FlatCubicSettings();
		if (root.has("biome") && root.get("biome").isJsonPrimitive()) {
			s.biome = root.get("biome").getAsString();
		}
		if (root.has("generateStructures") && root.get("generateStructures").isJsonPrimitive()) {
			s.generateStructures = root.get("generateStructures").getAsBoolean();
		}
		if (root.has("layers") && root.get("layers").isJsonArray()) {
			for (JsonElement elem : root.getAsJsonArray("layers")) {
				if (elem.isJsonObject()) {
					s.layers.add(Layer.fromJson(elem.getAsJsonObject()));
				}
			}
		}
		return s;
	}

	private static String normBiome(String biome) {
		return biome == null || biome.isBlank() ? "minecraft:plains" : biome;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof FlatCubicSettings other)) {
			return false;
		}
		return this.generateStructures == other.generateStructures
			&& Objects.equals(normBiome(this.biome), normBiome(other.biome))
			&& Objects.equals(this.layers, other.layers);
	}

	@Override
	public int hashCode() {
		return Objects.hash(normBiome(this.biome), this.generateStructures, this.layers);
	}
}
