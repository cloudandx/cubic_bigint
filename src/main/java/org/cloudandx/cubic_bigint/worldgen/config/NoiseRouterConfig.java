package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.Objects;

import com.google.gson.JsonObject;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Per-channel coordinate scale, amplitude factor, and offset for Minecraft 26.4.1 NoiseRouter entries.
 */
public record NoiseRouterConfig(
	Channel temperature,
	Channel vegetation,
	Channel continents,
	Channel erosion,
	Channel depth,
	Channel ridges,
	Channel chunkSurfaceLevel,
	Channel finalDensity,
	boolean aquifers,
	boolean noiseCaves,
	float cheeseCaveScale,
	float spaghettiCaveScale,
	float noodleCaveScale,
	boolean useLegacyRandomSource,
	BlockState defaultFluid
) {
	public record Channel(boolean enabled, float scaleX, float scaleY, float scaleZ, float factor, float offset) {
		public static final Channel IDENTITY = new Channel(true, 1.0F, 1.0F, 1.0F, 1.0F, 0.0F);

		public Channel {
			scaleX = sanitizePositive(scaleX, 1.0F);
			scaleY = sanitizePositive(scaleY, 1.0F);
			scaleZ = sanitizePositive(scaleZ, 1.0F);
			factor = Double.isFinite(factor) ? factor : 1.0F;
			offset = Double.isFinite(offset) ? offset : 0.0F;
		}

		public boolean isIdentity() {
			return this.enabled
				&& Math.abs(this.scaleX - 1.0F) < 1.0e-6F
				&& Math.abs(this.scaleY - 1.0F) < 1.0e-6F
				&& Math.abs(this.scaleZ - 1.0F) < 1.0e-6F
				&& Math.abs(this.factor - 1.0F) < 1.0e-6F
				&& Math.abs(this.offset) < 1.0e-6F;
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("enabled", this.enabled);
			obj.addProperty("scaleX", this.scaleX);
			obj.addProperty("scaleY", this.scaleY);
			obj.addProperty("scaleZ", this.scaleZ);
			obj.addProperty("factor", this.factor);
			obj.addProperty("offset", this.offset);
			return obj;
		}

		public static Channel fromJson(JsonObject obj) {
			if (obj == null) {
				return IDENTITY;
			}
			return new Channel(
				!obj.has("enabled") || obj.get("enabled").getAsBoolean(),
				obj.has("scaleX") ? obj.get("scaleX").getAsFloat() : 1.0F,
				obj.has("scaleY") ? obj.get("scaleY").getAsFloat() : 1.0F,
				obj.has("scaleZ") ? obj.get("scaleZ").getAsFloat() : 1.0F,
				obj.has("factor") ? obj.get("factor").getAsFloat() : 1.0F,
				obj.has("offset") ? obj.get("offset").getAsFloat() : 0.0F
			);
		}
	}

	public static final NoiseRouterConfig DEFAULT = new NoiseRouterConfig(
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		Channel.IDENTITY,
		true,
		true,
		1.0F,
		1.0F,
		1.0F,
		false,
		Blocks.WATER.defaultBlockState()
	);

	public NoiseRouterConfig {
		temperature = Objects.requireNonNullElse(temperature, Channel.IDENTITY);
		vegetation = Objects.requireNonNullElse(vegetation, Channel.IDENTITY);
		continents = Objects.requireNonNullElse(continents, Channel.IDENTITY);
		erosion = Objects.requireNonNullElse(erosion, Channel.IDENTITY);
		depth = Objects.requireNonNullElse(depth, Channel.IDENTITY);
		ridges = Objects.requireNonNullElse(ridges, Channel.IDENTITY);
		chunkSurfaceLevel = Objects.requireNonNullElse(chunkSurfaceLevel, Channel.IDENTITY);
		finalDensity = Objects.requireNonNullElse(finalDensity, Channel.IDENTITY);
		cheeseCaveScale = sanitizePositive(cheeseCaveScale, 1.0F);
		spaghettiCaveScale = sanitizePositive(spaghettiCaveScale, 1.0F);
		noodleCaveScale = sanitizePositive(noodleCaveScale, 1.0F);
		defaultFluid = Objects.requireNonNullElse(defaultFluid, Blocks.WATER.defaultBlockState());
	}

	public boolean isAllIdentityChannels() {
		return this.temperature.isIdentity()
			&& this.vegetation.isIdentity()
			&& this.continents.isIdentity()
			&& this.erosion.isIdentity()
			&& this.depth.isIdentity()
			&& this.ridges.isIdentity()
			&& this.chunkSurfaceLevel.isIdentity()
			&& this.finalDensity.isIdentity();
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.add("temperature", this.temperature.toJson());
		obj.add("vegetation", this.vegetation.toJson());
		obj.add("continents", this.continents.toJson());
		obj.add("erosion", this.erosion.toJson());
		obj.add("depth", this.depth.toJson());
		obj.add("ridges", this.ridges.toJson());
		obj.add("chunkSurfaceLevel", this.chunkSurfaceLevel.toJson());
		obj.add("finalDensity", this.finalDensity.toJson());
		obj.addProperty("aquifers", this.aquifers);
		obj.addProperty("noiseCaves", this.noiseCaves);
		obj.addProperty("cheeseCaveScale", this.cheeseCaveScale);
		obj.addProperty("spaghettiCaveScale", this.spaghettiCaveScale);
		obj.addProperty("noodleCaveScale", this.noodleCaveScale);
		obj.addProperty("useLegacyRandomSource", this.useLegacyRandomSource);
		obj.add("defaultFluid", BlockStateStringCodec.toJson(this.defaultFluid));
		return obj;
	}

	public static NoiseRouterConfig fromJson(JsonObject obj) {
		if (obj == null) {
			return DEFAULT;
		}
		return new NoiseRouterConfig(
			readChannel(obj, "temperature"),
			readChannel(obj, "vegetation"),
			readChannel(obj, "continents"),
			readChannel(obj, "erosion"),
			readChannel(obj, "depth"),
			readChannel(obj, "ridges"),
			readChannel(obj, "chunkSurfaceLevel"),
			readChannel(obj, "finalDensity"),
			!obj.has("aquifers") || obj.get("aquifers").getAsBoolean(),
			!obj.has("noiseCaves") || obj.get("noiseCaves").getAsBoolean(),
			obj.has("cheeseCaveScale") ? obj.get("cheeseCaveScale").getAsFloat() : 1.0F,
			obj.has("spaghettiCaveScale") ? obj.get("spaghettiCaveScale").getAsFloat() : 1.0F,
			obj.has("noodleCaveScale") ? obj.get("noodleCaveScale").getAsFloat() : 1.0F,
			obj.has("useLegacyRandomSource") && obj.get("useLegacyRandomSource").getAsBoolean(),
			BlockStateStringCodec.fromJson(obj.get("defaultFluid"), Blocks.WATER.defaultBlockState())
		);
	}

	private static Channel readChannel(JsonObject obj, String key) {
		return obj.has(key) && obj.get(key).isJsonObject()
			? Channel.fromJson(obj.getAsJsonObject(key))
			: Channel.IDENTITY;
	}

	private static float sanitizePositive(float value, float fallback) {
		return Float.isFinite(value) && value > 0.0F ? value : fallback;
	}

	public static final class Builder {
		private Channel temperature;
		private Channel vegetation;
		private Channel continents;
		private Channel erosion;
		private Channel depth;
		private Channel ridges;
		private Channel chunkSurfaceLevel;
		private Channel finalDensity;
		private boolean aquifers;
		private boolean noiseCaves;
		private float cheeseCaveScale;
		private float spaghettiCaveScale;
		private float noodleCaveScale;
		private boolean useLegacyRandomSource;
		private BlockState defaultFluid;

		private Builder(NoiseRouterConfig src) {
			this.temperature = src.temperature;
			this.vegetation = src.vegetation;
			this.continents = src.continents;
			this.erosion = src.erosion;
			this.depth = src.depth;
			this.ridges = src.ridges;
			this.chunkSurfaceLevel = src.chunkSurfaceLevel;
			this.finalDensity = src.finalDensity;
			this.aquifers = src.aquifers;
			this.noiseCaves = src.noiseCaves;
			this.cheeseCaveScale = src.cheeseCaveScale;
			this.spaghettiCaveScale = src.spaghettiCaveScale;
			this.noodleCaveScale = src.noodleCaveScale;
			this.useLegacyRandomSource = src.useLegacyRandomSource;
			this.defaultFluid = src.defaultFluid;
		}

		public Builder temperature(Channel channel) {
			this.temperature = channel;
			return this;
		}

		public Builder vegetation(Channel channel) {
			this.vegetation = channel;
			return this;
		}

		public Builder continents(Channel channel) {
			this.continents = channel;
			return this;
		}

		public Builder erosion(Channel channel) {
			this.erosion = channel;
			return this;
		}

		public Builder depth(Channel channel) {
			this.depth = channel;
			return this;
		}

		public Builder ridges(Channel channel) {
			this.ridges = channel;
			return this;
		}

		public Builder chunkSurfaceLevel(Channel channel) {
			this.chunkSurfaceLevel = channel;
			return this;
		}

		public Builder finalDensity(Channel channel) {
			this.finalDensity = channel;
			return this;
		}

		public Builder aquifers(boolean aquifers) {
			this.aquifers = aquifers;
			return this;
		}

		public Builder noiseCaves(boolean noiseCaves) {
			this.noiseCaves = noiseCaves;
			return this;
		}

		public Builder cheeseCaveScale(float scale) {
			this.cheeseCaveScale = scale;
			return this;
		}

		public Builder spaghettiCaveScale(float scale) {
			this.spaghettiCaveScale = scale;
			return this;
		}

		public Builder noodleCaveScale(float scale) {
			this.noodleCaveScale = scale;
			return this;
		}

		public Builder useLegacyRandomSource(boolean legacy) {
			this.useLegacyRandomSource = legacy;
			return this;
		}

		public Builder defaultFluid(BlockState fluid) {
			this.defaultFluid = fluid;
			return this;
		}

		public NoiseRouterConfig build() {
			return new NoiseRouterConfig(
				this.temperature,
				this.vegetation,
				this.continents,
				this.erosion,
				this.depth,
				this.ridges,
				this.chunkSurfaceLevel,
				this.finalDensity,
				this.aquifers,
				this.noiseCaves,
				this.cheeseCaveScale,
				this.spaghettiCaveScale,
				this.noodleCaveScale,
				this.useLegacyRandomSource,
				this.defaultFluid
			);
		}
	}
}
