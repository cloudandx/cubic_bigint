package org.cloudandx.cubic_bigint.worldgen;

import java.util.Optional;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenBridge;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicChannelDensityFunction;

/**
 * Registry keys and dimension builders for Custom Cubic and Flat Cubic world presets.
 */
public final class CubicWorldPresets {
	public static final ResourceKey<WorldPreset> CUSTOM_CUBIC = ResourceKey.create(
		Registries.WORLD_PRESET,
		CubicBigInt.id("custom_cubic")
	);
	public static final ResourceKey<WorldPreset> FLAT_CUBIC = ResourceKey.create(
		Registries.WORLD_PRESET,
		CubicBigInt.id("flat_cubic")
	);

	private static volatile boolean registered;
	private static volatile CustomCubicSettings activeCustomSettings = CustomCubicSettings.defaults();

	private CubicWorldPresets() {
	}

	public static synchronized void register() {
		if (registered) {
			return;
		}
		Registry.register(
			BuiltInRegistries.DENSITY_FUNCTION_TYPE,
			CubicBigInt.id("channel_transform"),
			CubicChannelDensityFunction.CODEC
		);
		Registry.register(
			BuiltInRegistries.CHUNK_GENERATOR,
			CubicBigInt.id("custom_cubic"),
			CustomCubicChunkGenerator.CODEC
		);
		Registry.register(
			BuiltInRegistries.CHUNK_GENERATOR,
			CubicBigInt.id("flat_cubic"),
			FlatCubicChunkGenerator.CODEC
		);
		CubicWorldGenBridge.vanilla().register(
			CustomCubicBridgeGenerator.ID,
			ctx -> new CustomCubicBridgeGenerator(activeCustomSettings())
		);
		registered = true;
	}

	/** Returns a defensive deep copy of the active Custom Cubic bridge settings. */
	public static CustomCubicSettings activeCustomSettings() {
		return activeCustomSettings.copy();
	}

	public static void setActiveCustomSettings(CustomCubicSettings settings) {
		if (settings == null) {
			resetActiveCustomSettings();
			return;
		}
		CustomCubicSettings copy = settings.copy();
		activeCustomSettings = copy;
		syncBridgeNoiseConfig(copy);
	}

	/** Resets cached bridge settings to clean factory defaults so cancelled or prior worlds never leak. */
	public static void resetActiveCustomSettings() {
		CustomCubicSettings defaults = CustomCubicSettings.defaults();
		activeCustomSettings = defaults;
		syncBridgeNoiseConfig(defaults);
	}

	private static void syncBridgeNoiseConfig(CustomCubicSettings settings) {
		try {
			CubicWorldGenBridge.vanilla().setGlobalNoiseConfig(settings.toNoiseControlConfig());
		} catch (IllegalStateException ignored) {
			// Vanilla bridge is not initialized yet in early/headless contexts.
		}
	}

	public static WorldDimensions applyCustomCubicSettings(
		RegistryAccess.Frozen registries,
		WorldDimensions existing,
		CustomCubicSettings settings
	) {
		CustomCubicSettings copy = settings != null ? settings.copy() : CustomCubicSettings.defaults();
		setActiveCustomSettings(copy);
		BiomeSource biomeSource = resolveCustomBiomeSource(registries, copy.biome);
		Holder<NoiseGeneratorSettings> baseNoise = registries.lookupOrThrow(Registries.NOISE_SETTINGS)
			.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
		ChunkGenerator generator = new CustomCubicChunkGenerator(biomeSource, baseNoise, copy.copy());
		return existing.replaceOverworldGenerator(registries, generator);
	}

	public static WorldDimensions applyFlatCubicSettings(
		RegistryAccess.Frozen registries,
		WorldDimensions existing,
		FlatCubicSettings settings
	) {
		FlatCubicSettings copy = settings != null ? settings.copy() : FlatCubicSettings.defaults();
		copy.fixInvertedLayers();
		BiomeSource biomeSource = resolveSingleBiomeSource(registries, copy.biome);
		ChunkGenerator generator = new FlatCubicChunkGenerator(biomeSource, copy);
		return existing.replaceOverworldGenerator(registries, generator);
	}

	private static BiomeSource resolveCustomBiomeSource(RegistryAccess.Frozen registries, String biomeIdText) {
		if (biomeIdText != null && !biomeIdText.isBlank()) {
			return resolveSingleBiomeSource(registries, biomeIdText);
		}
		Holder<MultiNoiseBiomeSourceParameterList> overworldParams = registries
			.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
			.getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
		return MultiNoiseBiomeSource.createFromPreset(overworldParams);
	}

	private static BiomeSource resolveSingleBiomeSource(RegistryAccess.Frozen registries, String biomeIdText) {
		Registry<Biome> biomeRegistry = registries.lookupOrThrow(Registries.BIOME);
		if (biomeIdText != null && !biomeIdText.isBlank()) {
			Identifier parsed = Identifier.tryParse(biomeIdText.trim());
			if (parsed != null) {
				Optional<Holder.Reference<Biome>> match = biomeRegistry.get(ResourceKey.create(Registries.BIOME, parsed));
				if (match.isPresent()) {
					return new FixedBiomeSource(match.get());
				}
			}
		}
		return new FixedBiomeSource(biomeRegistry.getOrThrow(Biomes.PLAINS));
	}
}
