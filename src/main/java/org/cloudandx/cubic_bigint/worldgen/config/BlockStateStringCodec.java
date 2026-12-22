package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Serializes and parses BlockState values to and from JSON objects or id strings.
 */
public final class BlockStateStringCodec {
	private BlockStateStringCodec() {
	}

	public static JsonObject toJson(BlockState state) {
		JsonObject obj = new JsonObject();
		Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
		obj.addProperty("Name", id.toString());
		if (!state.getProperties().isEmpty()) {
			JsonObject props = new JsonObject();
			for (Property<?> prop : state.getProperties()) {
				props.addProperty(prop.getName(), propertyValueName(prop, state.getValue(prop)));
			}
			obj.add("Properties", props);
		}
		return obj;
	}

	public static BlockState fromJson(JsonElement element, BlockState fallback) {
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return fromIdString(element.getAsString(), fallback);
		}
		if (!element.isJsonObject()) {
			return fallback;
		}
		JsonObject obj = element.getAsJsonObject();
		String name = obj.has("Name") ? obj.get("Name").getAsString()
			: (obj.has("block") ? obj.get("block").getAsString() : null);
		if (name == null || name.isBlank()) {
			return fallback;
		}
		BlockState state = fromIdString(name, fallback);
		if (obj.has("Properties") && obj.get("Properties").isJsonObject()) {
			JsonObject props = obj.getAsJsonObject("Properties");
			for (Map.Entry<String, JsonElement> entry : props.entrySet()) {
				if (!entry.getValue().isJsonPrimitive()) {
					continue;
				}
				Property<?> prop = state.getBlock().getStateDefinition().getProperty(entry.getKey());
				if (prop != null) {
					state = applyProperty(state, prop, entry.getValue().getAsString());
				}
			}
		}
		return state;
	}

	public static BlockState fromIdString(String idText, BlockState fallback) {
		if (idText == null || idText.isBlank()) {
			return fallback;
		}
		Identifier id = Identifier.tryParse(idText.trim());
		if (id == null) {
			return fallback;
		}
		Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(id);
		return block.map(Block::defaultBlockState).orElse(fallback);
	}

	public static String formatId(BlockState state) {
		return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
	}

	public static String formatProperties(BlockState state) {
		if (state.getProperties().isEmpty()) {
			return "[]";
		}
		StringBuilder sb = new StringBuilder("[");
		boolean first = true;
		for (Property<?> prop : state.getProperties()) {
			if (!first) {
				sb.append(", ");
			}
			first = false;
			sb.append(prop.getName()).append('=').append(propertyValueName(prop, state.getValue(prop)));
		}
		return sb.append(']').toString();
	}

	@SuppressWarnings("unchecked")
	private static <T extends Comparable<T>> String propertyValueName(Property<T> property, Comparable<?> value) {
		return property.getName((T) value);
	}

	private static <T extends Comparable<T>> BlockState applyProperty(
		BlockState state,
		Property<T> property,
		String valueName
	) {
		return property.getValue(valueName).map(val -> state.setValue(property, val)).orElse(state);
	}

	public static BlockState defaultBlockFallback() {
		return Blocks.STONE.defaultBlockState();
	}
}
