package org.cloudandx.cubic_bigint.worldgen.config;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig;

/**
 * Full configuration for Custom Cubic world generation, covering classic CubicWorldGen parameters,
 * FarLands natural overflow modes, and Minecraft 26.4.1 NoiseRouter settings.
 */
public final class CustomCubicSettings {
	public static final int FORMAT_VERSION = 7;

	/** Metadata descriptor for built-in Custom Cubic presets used by Studio UI cards. */
	public record PresetMeta(
		String key,
		String langKey,
		String categoryBadgeKey,
		String descriptionLangKey,
		Supplier<CustomCubicSettings> factory
	) {
		public CustomCubicSettings create() {
			return this.factory.get();
		}
	}

	/** Exception thrown by strict JSON parsing when a specific field has an invalid type or value. */
	public static final class JsonFieldException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;

		private final String fieldName;
		private final String reason;

		public JsonFieldException(String fieldName, String reason) {
			super("Field '" + fieldName + "' " + reason);
			this.fieldName = fieldName;
			this.reason = reason;
		}

		public String fieldName() {
			return this.fieldName;
		}

		public String reason() {
			return this.reason;
		}
	}

	// Exact Beta 1.7.3 / CubicWorldGen periods: 2^(octaves-1) / freq.
	public static final double DEFAULT_DEPTH_PERIOD_XZ = 655.36;
	public static final double DEFAULT_SELECTOR_PERIOD_XZ = 128.0 / 2.1387875;
	public static final double DEFAULT_SELECTOR_PERIOD_Y = 128.0 / 0.534696875;
	public static final double DEFAULT_MAIN_PERIOD_XZ = 32768.0 / 171.103;
	public static final double DEFAULT_MAIN_PERIOD_Y = 32768.0 / 85.5515;

	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Gson COMPACT_GSON = new GsonBuilder().disableHtmlEscaping().create();

	public static final Codec<CustomCubicSettings> CODEC = Codec.STRING.comapFlatMap(
		json -> {
			try {
				return DataResult.success(fromJson(json));
			} catch (RuntimeException ex) {
				return DataResult.error(() -> "Invalid CustomCubicSettings JSON: " + ex.getMessage());
			}
		},
		settings -> settings.toJson(false)
	);

	// Basic settings and structures
	public float waterLevel = 63.0F;
	public boolean caves = true;
	public boolean strongholds = true;
	public boolean villages = true;
	public boolean mineshafts = true;
	public boolean temples = true;
	public boolean oceanMonuments = true;
	public boolean woodlandMansions = true;
	public boolean ravines = true;
	public boolean dungeons = true;
	public int dungeonCount = 7;
	public boolean lavaOceans = false;

	// 26.4.1 modern structures
	public boolean ancientCities = true;
	public boolean trialChambers = true;
	public boolean pillagerOutposts = true;
	public boolean ruinedPortals = true;
	public boolean shipwrecks = true;
	public boolean oceanRuins = true;
	public boolean buriedTreasure = true;
	public boolean trailRuins = true;
	public boolean igloos = true;
	public boolean swampHuts = true;

	// Empty string means follow the Create New World seed.
	public String worldSeed = "";

	// Empty string means "All" biomes.
	public String biome = "";
	public int biomeSize = 4;
	public int riverSize = 4;

	// Expected heights
	public boolean lockExpectedHeights = true;
	public float expectedBaseHeight = 64.0F;
	public float expectedHeightVariation = 64.0F;
	public float actualHeight = 256.0F;

	// Height variation and height
	public float heightVariationFactor = 64.0F;
	public float heightVariationSpecial = 0.25F;
	public float heightVariationOffset = 0.0F;
	public float heightFactor = 64.0F;
	public float heightOffset = 64.0F;

	// Depth noise
	public double depthNoisePeriodX = DEFAULT_DEPTH_PERIOD_XZ;
	public double depthNoisePeriodZ = DEFAULT_DEPTH_PERIOD_XZ;
	public int depthNoiseOctaves = 16;
	public double depthNoiseFactor = 1.024;
	public double depthNoiseOffset = 0.0;

	// Selector noise
	public double selectorNoisePeriodX = DEFAULT_SELECTOR_PERIOD_XZ;
	public double selectorNoisePeriodY = DEFAULT_SELECTOR_PERIOD_Y;
	public double selectorNoisePeriodZ = DEFAULT_SELECTOR_PERIOD_XZ;
	public int selectorNoiseOctaves = 8;
	public double selectorNoiseFactor = 12.8;
	public double selectorNoiseOffset = 0.5;

	// Low noise
	public double lowNoisePeriodX = DEFAULT_MAIN_PERIOD_XZ;
	public double lowNoisePeriodY = DEFAULT_MAIN_PERIOD_Y;
	public double lowNoisePeriodZ = DEFAULT_MAIN_PERIOD_XZ;
	public int lowNoiseOctaves = 16;
	public double lowNoiseFactor = 1.0;
	public double lowNoiseOffset = 0.0;

	// High noise
	public double highNoisePeriodX = DEFAULT_MAIN_PERIOD_XZ;
	public double highNoisePeriodY = DEFAULT_MAIN_PERIOD_Y;
	public double highNoisePeriodZ = DEFAULT_MAIN_PERIOD_XZ;
	public int highNoiseOctaves = 16;
	public double highNoiseFactor = 1.0;
	public double highNoiseOffset = 0.0;

	// Ores and lakes
	public List<OreConfig> ores = new ArrayList<>();
	public List<LakeConfig> lakes = new ArrayList<>();

	// Mode, FarLands, and 26.4.1 NoiseRouter
	public GeneratorMode generatorMode = GeneratorMode.MODERN_NOISE_ROUTER;
	public FarLandsMode farLandsMode = FarLandsMode.RELEASE_1_18_2;
	public FarLandsMode lastEnabledFarLandsMode = FarLandsMode.RELEASE_1_18_2;
	public boolean allowFarLandsAbove320 = true;
	public boolean skyFarLands = true;
	public boolean voidFarLands = true;
	public NoiseRouterConfig noiseRouter = NoiseRouterConfig.DEFAULT;

	/** Returns an immutable snapshot of the active Far Lands height and vertical-overflow options. */
	public FarLandsOptions farLandsOptions() {
		return new FarLandsOptions(this.allowFarLandsAbove320, this.skyFarLands, this.voidFarLands);
	}

	public boolean isFarLandsEnabled() {
		return this.farLandsMode != FarLandsMode.OFF;
	}

	public void setFarLandsEnabled(boolean enabled) {
		if (enabled) {
			if (this.farLandsMode == FarLandsMode.OFF) {
				this.farLandsMode = (this.lastEnabledFarLandsMode != null && this.lastEnabledFarLandsMode.isEnabled())
					? this.lastEnabledFarLandsMode
					: FarLandsMode.BETA_1_7_3;
			}
		} else {
			if (this.farLandsMode.isEnabled()) {
				this.lastEnabledFarLandsMode = this.farLandsMode;
			}
			this.farLandsMode = FarLandsMode.OFF;
		}
	}

	public void selectFarLandsEra(FarLandsMode mode) {
		if (mode == null || mode == FarLandsMode.OFF) {
			setFarLandsEnabled(false);
			return;
		}
		this.farLandsMode = mode;
		this.lastEnabledFarLandsMode = mode;
	}

	public static CustomCubicSettings defaults() {
		CustomCubicSettings s = new CustomCubicSettings();
		s.ores = new ArrayList<>(OreConfig.defaults());
		s.lakes = new ArrayList<>(LakeConfig.defaults());
		return s;
	}

	/**
	 * Classic CubicWorldGen / Beta 1.7.3 preset with 3D Perlin noise, 5x5 parabolic biome
	 * smoothing, and natural 32-bit overflow Far Lands at 12,550,824 and Y ±25,101,648.
	 */
	public static CustomCubicSettings classicCubicPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		return s;
	}

	public static CustomCubicSettings hybridPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.HYBRID;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		return s;
	}

	public static CustomCubicSettings beta173FarLandsPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		s.noiseRouter = s.noiseRouter.toBuilder().aquifers(false).noiseCaves(false).build();
		return s;
	}

	public static CustomCubicSettings amplifiedPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		s.heightVariationFactor = 192.0F;
		s.heightFactor = 128.0F;
		s.expectedHeightVariation = 192.0F;
		s.actualHeight = 512.0F;
		s.selectorNoiseFactor = 18.0;
		return s;
	}

	public static CustomCubicSettings cavesPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		s.heightFactor = 0.0F;
		s.heightVariationFactor = 0.0F;
		s.heightOffset = 100000.0F;
		s.lowNoiseFactor = 2.0;
		s.highNoiseFactor = 2.0;
		s.selectorNoiseFactor = 16.0;
		return s;
	}

	public static CustomCubicSettings floatingIslandsPreset() {
		CustomCubicSettings s = defaults();
		s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		s.waterLevel = -1000.0F;
		s.heightFactor = 32.0F;
		s.heightOffset = 96.0F;
		s.heightVariationFactor = 96.0F;
		s.lowNoisePeriodY = 128.0;
		s.highNoisePeriodY = 128.0;
		s.selectorNoisePeriodY = 64.0;
		return s;
	}

	public static CustomCubicSettings modern264Preset() {
		return defaults();
	}

	public static Map<String, CustomCubicSettings> builtInPresets() {
		Map<String, CustomCubicSettings> map = new LinkedHashMap<>();
		for (PresetMeta meta : builtInPresetMeta()) {
			map.put(meta.key(), meta.create());
		}
		return Collections.unmodifiableMap(map);
	}

	/**
	 * Returns ordered metadata for all built-in presets, including localization keys under
	 * {@code gui.cubic_bigint.worldgen.*} and a factory for fresh instances.
	 */
	public static List<PresetMeta> builtInPresetMeta() {
		return List.of(
			new PresetMeta(
				"Default (26.4 NoiseRouter)",
				"preset.default_modern.title",
				"preset.badge.modern",
				"preset.default_modern.desc",
				CustomCubicSettings::defaults
			),
			new PresetMeta(
				"Classic Cubic (Beta 1.7.3)",
				"preset.classic_cubic.title",
				"preset.badge.balanced",
				"preset.classic_cubic.desc",
				CustomCubicSettings::classicCubicPreset
			),
			new PresetMeta(
				"Beta 1.7.3 FarLands",
				"preset.beta_1_7_3_farlands.title",
				"preset.badge.retro",
				"preset.beta_1_7_3_farlands.desc",
				CustomCubicSettings::beta173FarLandsPreset
			),
			new PresetMeta(
				"Hybrid (Classic + 26.4)",
				"preset.default_hybrid.title",
				"preset.badge.balanced",
				"preset.default_hybrid.desc",
				CustomCubicSettings::hybridPreset
			),
			new PresetMeta(
				"Amplified Cubic",
				"preset.amplified_cubic.title",
				"preset.badge.extreme",
				"preset.amplified_cubic.desc",
				CustomCubicSettings::amplifiedPreset
			),
			new PresetMeta(
				"Endless Caves",
				"preset.endless_caves.title",
				"preset.badge.underground",
				"preset.endless_caves.desc",
				CustomCubicSettings::cavesPreset
			),
			new PresetMeta(
				"Floating Islands",
				"preset.floating_islands.title",
				"preset.badge.sky",
				"preset.floating_islands.desc",
				CustomCubicSettings::floatingIslandsPreset
			)
		);
	}

	public CustomCubicSettings copy() {
		CustomCubicSettings c = new CustomCubicSettings();
		c.waterLevel = this.waterLevel;
		c.caves = this.caves;
		c.strongholds = this.strongholds;
		c.villages = this.villages;
		c.mineshafts = this.mineshafts;
		c.temples = this.temples;
		c.oceanMonuments = this.oceanMonuments;
		c.woodlandMansions = this.woodlandMansions;
		c.ravines = this.ravines;
		c.dungeons = this.dungeons;
		c.dungeonCount = this.dungeonCount;
		c.lavaOceans = this.lavaOceans;

		c.ancientCities = this.ancientCities;
		c.trialChambers = this.trialChambers;
		c.pillagerOutposts = this.pillagerOutposts;
		c.ruinedPortals = this.ruinedPortals;
		c.shipwrecks = this.shipwrecks;
		c.oceanRuins = this.oceanRuins;
		c.buriedTreasure = this.buriedTreasure;
		c.trailRuins = this.trailRuins;
		c.igloos = this.igloos;
		c.swampHuts = this.swampHuts;

		c.worldSeed = normSeed(this.worldSeed);
		c.biome = this.biome == null ? "" : this.biome;
		c.biomeSize = this.biomeSize;
		c.riverSize = this.riverSize;

		c.lockExpectedHeights = this.lockExpectedHeights;
		c.expectedBaseHeight = this.expectedBaseHeight;
		c.expectedHeightVariation = this.expectedHeightVariation;
		c.actualHeight = this.actualHeight;

		c.heightVariationFactor = this.heightVariationFactor;
		c.heightVariationSpecial = this.heightVariationSpecial;
		c.heightVariationOffset = this.heightVariationOffset;
		c.heightFactor = this.heightFactor;
		c.heightOffset = this.heightOffset;

		c.depthNoisePeriodX = this.depthNoisePeriodX;
		c.depthNoisePeriodZ = this.depthNoisePeriodZ;
		c.depthNoiseOctaves = this.depthNoiseOctaves;
		c.depthNoiseFactor = this.depthNoiseFactor;
		c.depthNoiseOffset = this.depthNoiseOffset;

		c.selectorNoisePeriodX = this.selectorNoisePeriodX;
		c.selectorNoisePeriodY = this.selectorNoisePeriodY;
		c.selectorNoisePeriodZ = this.selectorNoisePeriodZ;
		c.selectorNoiseOctaves = this.selectorNoiseOctaves;
		c.selectorNoiseFactor = this.selectorNoiseFactor;
		c.selectorNoiseOffset = this.selectorNoiseOffset;

		c.lowNoisePeriodX = this.lowNoisePeriodX;
		c.lowNoisePeriodY = this.lowNoisePeriodY;
		c.lowNoisePeriodZ = this.lowNoisePeriodZ;
		c.lowNoiseOctaves = this.lowNoiseOctaves;
		c.lowNoiseFactor = this.lowNoiseFactor;
		c.lowNoiseOffset = this.lowNoiseOffset;

		c.highNoisePeriodX = this.highNoisePeriodX;
		c.highNoisePeriodY = this.highNoisePeriodY;
		c.highNoisePeriodZ = this.highNoisePeriodZ;
		c.highNoiseOctaves = this.highNoiseOctaves;
		c.highNoiseFactor = this.highNoiseFactor;
		c.highNoiseOffset = this.highNoiseOffset;

		c.ores = new ArrayList<>(this.ores);
		c.lakes = new ArrayList<>(this.lakes);
		c.generatorMode = this.generatorMode;
		c.farLandsMode = this.farLandsMode;
		c.lastEnabledFarLandsMode = this.lastEnabledFarLandsMode;
		c.allowFarLandsAbove320 = this.allowFarLandsAbove320;
		c.skyFarLands = this.skyFarLands;
		c.voidFarLands = this.voidFarLands;
		c.noiseRouter = this.noiseRouter;
		return c;
	}

	/**
	 * Counts modified scalar, list, and NoiseRouter parameters relative to {@code other}
	 * (or {@link #defaults()} when {@code other} is null).
	 */
	public int countDifferencesFrom(CustomCubicSettings other) {
		CustomCubicSettings ref = other != null ? other : defaults();
		int total = 0;
		for (int page = 0; page < 5; page++) {
			total += countPageDifferencesFrom(page, ref);
		}
		return total;
	}

	/**
	 * Counts modified parameters belonging to a specific Studio tab (0=Basic, 1=Ores, 2=Lakes,
	 * 3=Advanced Terrain, 4=NoiseRouter).
	 */
	public int countPageDifferencesFrom(int pageIndex, CustomCubicSettings other) {
		CustomCubicSettings ref = other != null ? other : defaults();
		return switch (pageIndex) {
			case 0 -> countBasicDifferences(ref);
			case 1 -> countListDifferences(this.ores, ref.ores);
			case 2 -> countListDifferences(this.lakes, ref.lakes);
			case 3 -> countTerrainDifferences(ref);
			case 4 -> countNoiseRouterDifferences(this.noiseRouter, ref.noiseRouter);
			default -> throw new IllegalArgumentException("Unknown settings page index: " + pageIndex);
		};
	}

	/**
	 * Resets only the fields belonging to the specified Studio tab back to {@link #defaults()}:
	 * 0=Basic, 1=Ores, 2=Lakes, 3=Advanced Terrain, 4=NoiseRouter.
	 */
	public void resetPageToDefaults(int pageIndex) {
		CustomCubicSettings d = defaults();
		switch (pageIndex) {
			case 0 -> {
				this.waterLevel = d.waterLevel;
				this.caves = d.caves;
				this.strongholds = d.strongholds;
				this.villages = d.villages;
				this.mineshafts = d.mineshafts;
				this.temples = d.temples;
				this.oceanMonuments = d.oceanMonuments;
				this.woodlandMansions = d.woodlandMansions;
				this.ravines = d.ravines;
				this.dungeons = d.dungeons;
				this.dungeonCount = d.dungeonCount;
				this.lavaOceans = d.lavaOceans;
				this.ancientCities = d.ancientCities;
				this.trialChambers = d.trialChambers;
				this.pillagerOutposts = d.pillagerOutposts;
				this.ruinedPortals = d.ruinedPortals;
				this.shipwrecks = d.shipwrecks;
				this.oceanRuins = d.oceanRuins;
				this.buriedTreasure = d.buriedTreasure;
				this.trailRuins = d.trailRuins;
				this.igloos = d.igloos;
				this.swampHuts = d.swampHuts;
				this.worldSeed = d.worldSeed;
				this.biome = d.biome;
				this.biomeSize = d.biomeSize;
				this.riverSize = d.riverSize;
				this.generatorMode = d.generatorMode;
				this.farLandsMode = d.farLandsMode;
				this.lastEnabledFarLandsMode = d.lastEnabledFarLandsMode;
				this.allowFarLandsAbove320 = d.allowFarLandsAbove320;
				this.skyFarLands = d.skyFarLands;
				this.voidFarLands = d.voidFarLands;
			}
			case 1 -> this.ores = new ArrayList<>(d.ores);
			case 2 -> this.lakes = new ArrayList<>(d.lakes);
			case 3 -> copyTerrainNoiseFieldsFrom(d);
			case 4 -> this.noiseRouter = d.noiseRouter;
			default -> throw new IllegalArgumentException("Unknown settings page index: " + pageIndex);
		}
	}

	/**
	 * Resets height, height variation, all 4 Perlin noise groups, sea level, and
	 * {@code noiseRouter.finalDensity} back to defaults while keeping ores, lakes, structures,
	 * and other router channels intact. Used for degenerate-terrain rescue.
	 */
	public void resetTerrainParametersToDefaults() {
		CustomCubicSettings d = defaults();
		this.waterLevel = d.waterLevel;
		copyTerrainNoiseFieldsFrom(d);
		this.noiseRouter = this.noiseRouter.toBuilder()
			.finalDensity(NoiseRouterConfig.Channel.IDENTITY)
			.build();
	}

	private void copyTerrainNoiseFieldsFrom(CustomCubicSettings src) {
		this.lockExpectedHeights = src.lockExpectedHeights;
		this.expectedBaseHeight = src.expectedBaseHeight;
		this.expectedHeightVariation = src.expectedHeightVariation;
		this.actualHeight = src.actualHeight;

		this.heightVariationFactor = src.heightVariationFactor;
		this.heightVariationSpecial = src.heightVariationSpecial;
		this.heightVariationOffset = src.heightVariationOffset;
		this.heightFactor = src.heightFactor;
		this.heightOffset = src.heightOffset;

		this.depthNoisePeriodX = src.depthNoisePeriodX;
		this.depthNoisePeriodZ = src.depthNoisePeriodZ;
		this.depthNoiseOctaves = src.depthNoiseOctaves;
		this.depthNoiseFactor = src.depthNoiseFactor;
		this.depthNoiseOffset = src.depthNoiseOffset;

		this.selectorNoisePeriodX = src.selectorNoisePeriodX;
		this.selectorNoisePeriodY = src.selectorNoisePeriodY;
		this.selectorNoisePeriodZ = src.selectorNoisePeriodZ;
		this.selectorNoiseOctaves = src.selectorNoiseOctaves;
		this.selectorNoiseFactor = src.selectorNoiseFactor;
		this.selectorNoiseOffset = src.selectorNoiseOffset;

		this.lowNoisePeriodX = src.lowNoisePeriodX;
		this.lowNoisePeriodY = src.lowNoisePeriodY;
		this.lowNoisePeriodZ = src.lowNoisePeriodZ;
		this.lowNoiseOctaves = src.lowNoiseOctaves;
		this.lowNoiseFactor = src.lowNoiseFactor;
		this.lowNoiseOffset = src.lowNoiseOffset;

		this.highNoisePeriodX = src.highNoisePeriodX;
		this.highNoisePeriodY = src.highNoisePeriodY;
		this.highNoisePeriodZ = src.highNoisePeriodZ;
		this.highNoiseOctaves = src.highNoiseOctaves;
		this.highNoiseFactor = src.highNoiseFactor;
		this.highNoiseOffset = src.highNoiseOffset;
	}

	private int countBasicDifferences(CustomCubicSettings ref) {
		int diff = 0;
		if (diffFloat(this.waterLevel, ref.waterLevel)) diff++;
		if (this.caves != ref.caves) diff++;
		if (this.strongholds != ref.strongholds) diff++;
		if (this.villages != ref.villages) diff++;
		if (this.mineshafts != ref.mineshafts) diff++;
		if (this.temples != ref.temples) diff++;
		if (this.oceanMonuments != ref.oceanMonuments) diff++;
		if (this.woodlandMansions != ref.woodlandMansions) diff++;
		if (this.ravines != ref.ravines) diff++;
		if (this.dungeons != ref.dungeons) diff++;
		if (this.dungeonCount != ref.dungeonCount) diff++;
		if (this.lavaOceans != ref.lavaOceans) diff++;
		if (this.ancientCities != ref.ancientCities) diff++;
		if (this.trialChambers != ref.trialChambers) diff++;
		if (this.pillagerOutposts != ref.pillagerOutposts) diff++;
		if (this.ruinedPortals != ref.ruinedPortals) diff++;
		if (this.shipwrecks != ref.shipwrecks) diff++;
		if (this.oceanRuins != ref.oceanRuins) diff++;
		if (this.buriedTreasure != ref.buriedTreasure) diff++;
		if (this.trailRuins != ref.trailRuins) diff++;
		if (this.igloos != ref.igloos) diff++;
		if (this.swampHuts != ref.swampHuts) diff++;
		if (!Objects.equals(normSeed(this.worldSeed), normSeed(ref.worldSeed))) diff++;
		if (!Objects.equals(normBiome(this.biome), normBiome(ref.biome))) diff++;
		if (this.biomeSize != ref.biomeSize) diff++;
		if (this.riverSize != ref.riverSize) diff++;
		if (this.generatorMode != ref.generatorMode) diff++;
		if (this.farLandsMode != ref.farLandsMode) diff++;
		if (this.allowFarLandsAbove320 != ref.allowFarLandsAbove320) diff++;
		if (this.skyFarLands != ref.skyFarLands) diff++;
		if (this.voidFarLands != ref.voidFarLands) diff++;
		return diff;
	}

	private int countTerrainDifferences(CustomCubicSettings ref) {
		int diff = 0;
		if (this.lockExpectedHeights != ref.lockExpectedHeights) diff++;
		if (diffFloat(this.expectedBaseHeight, ref.expectedBaseHeight)) diff++;
		if (diffFloat(this.expectedHeightVariation, ref.expectedHeightVariation)) diff++;
		if (diffFloat(this.actualHeight, ref.actualHeight)) diff++;
		if (diffFloat(this.heightVariationFactor, ref.heightVariationFactor)) diff++;
		if (diffFloat(this.heightVariationSpecial, ref.heightVariationSpecial)) diff++;
		if (diffFloat(this.heightVariationOffset, ref.heightVariationOffset)) diff++;
		if (diffFloat(this.heightFactor, ref.heightFactor)) diff++;
		if (diffFloat(this.heightOffset, ref.heightOffset)) diff++;
		if (diffDouble(this.depthNoisePeriodX, ref.depthNoisePeriodX)) diff++;
		if (diffDouble(this.depthNoisePeriodZ, ref.depthNoisePeriodZ)) diff++;
		if (this.depthNoiseOctaves != ref.depthNoiseOctaves) diff++;
		if (diffDouble(this.depthNoiseFactor, ref.depthNoiseFactor)) diff++;
		if (diffDouble(this.depthNoiseOffset, ref.depthNoiseOffset)) diff++;
		if (diffDouble(this.selectorNoisePeriodX, ref.selectorNoisePeriodX)) diff++;
		if (diffDouble(this.selectorNoisePeriodY, ref.selectorNoisePeriodY)) diff++;
		if (diffDouble(this.selectorNoisePeriodZ, ref.selectorNoisePeriodZ)) diff++;
		if (this.selectorNoiseOctaves != ref.selectorNoiseOctaves) diff++;
		if (diffDouble(this.selectorNoiseFactor, ref.selectorNoiseFactor)) diff++;
		if (diffDouble(this.selectorNoiseOffset, ref.selectorNoiseOffset)) diff++;
		if (diffDouble(this.lowNoisePeriodX, ref.lowNoisePeriodX)) diff++;
		if (diffDouble(this.lowNoisePeriodY, ref.lowNoisePeriodY)) diff++;
		if (diffDouble(this.lowNoisePeriodZ, ref.lowNoisePeriodZ)) diff++;
		if (this.lowNoiseOctaves != ref.lowNoiseOctaves) diff++;
		if (diffDouble(this.lowNoiseFactor, ref.lowNoiseFactor)) diff++;
		if (diffDouble(this.lowNoiseOffset, ref.lowNoiseOffset)) diff++;
		if (diffDouble(this.highNoisePeriodX, ref.highNoisePeriodX)) diff++;
		if (diffDouble(this.highNoisePeriodY, ref.highNoisePeriodY)) diff++;
		if (diffDouble(this.highNoisePeriodZ, ref.highNoisePeriodZ)) diff++;
		if (this.highNoiseOctaves != ref.highNoiseOctaves) diff++;
		if (diffDouble(this.highNoiseFactor, ref.highNoiseFactor)) diff++;
		if (diffDouble(this.highNoiseOffset, ref.highNoiseOffset)) diff++;
		return diff;
	}

	private static <T> int countListDifferences(List<T> a, List<T> b) {
		int min = Math.min(a.size(), b.size());
		int diff = Math.abs(a.size() - b.size());
		for (int i = 0; i < min; i++) {
			if (!Objects.equals(a.get(i), b.get(i))) {
				diff++;
			}
		}
		return diff;
	}

	private static int countNoiseRouterDifferences(NoiseRouterConfig a, NoiseRouterConfig b) {
		int diff = 0;
		if (!Objects.equals(a.temperature(), b.temperature())) diff++;
		if (!Objects.equals(a.vegetation(), b.vegetation())) diff++;
		if (!Objects.equals(a.continents(), b.continents())) diff++;
		if (!Objects.equals(a.erosion(), b.erosion())) diff++;
		if (!Objects.equals(a.depth(), b.depth())) diff++;
		if (!Objects.equals(a.ridges(), b.ridges())) diff++;
		if (!Objects.equals(a.chunkSurfaceLevel(), b.chunkSurfaceLevel())) diff++;
		if (!Objects.equals(a.finalDensity(), b.finalDensity())) diff++;
		if (a.aquifers() != b.aquifers()) diff++;
		if (a.noiseCaves() != b.noiseCaves()) diff++;
		if (diffFloat(a.cheeseCaveScale(), b.cheeseCaveScale())) diff++;
		if (diffFloat(a.spaghettiCaveScale(), b.spaghettiCaveScale())) diff++;
		if (diffFloat(a.noodleCaveScale(), b.noodleCaveScale())) diff++;
		if (a.useLegacyRandomSource() != b.useLegacyRandomSource()) diff++;
		if (!Objects.equals(a.defaultFluid(), b.defaultFluid())) diff++;
		return diff;
	}

	private static boolean diffFloat(float a, float b) {
		if (!Float.isFinite(a) || !Float.isFinite(b)) {
			return Float.compare(a, b) != 0;
		}
		return Math.abs(a - b) > 1.0e-5F;
	}

	private static boolean diffDouble(double a, double b) {
		if (!Double.isFinite(a) || !Double.isFinite(b)) {
			return Double.compare(a, b) != 0;
		}
		return Math.abs(a - b) > 1.0e-6;
	}

	private static String normBiome(String biome) {
		return biome == null ? "" : biome;
	}

	private static String normSeed(String seed) {
		return seed == null ? "" : seed.trim();
	}

	/**
	 * Resolves the effective arbitrary-precision {@link BigSeed}, parsing {@link #worldSeed}
	 * when non-blank and otherwise falling back to {@code fallbackWorldSeed}.
	 */
	public BigSeed resolveBigSeed(long fallbackWorldSeed) {
		String trimmed = normSeed(this.worldSeed);
		if (!trimmed.isEmpty()) {
			SettingsValidation.ValidationResult<BigSeed> validated = BigSeed.validate(trimmed);
			if (validated.valid() && validated.value() != null) {
				return validated.value();
			}
		}
		return BigSeed.ofLong(fallbackWorldSeed);
	}

	/**
	 * Converts a normalized height factor (e.g. 0.25 = 25%) into a block Y coordinate.
	 */
	public double heightFactorToBlocks(float factor) {
		if (Float.isInfinite(factor)) {
			return factor < 0.0F ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
		}
		return this.expectedBaseHeight + factor * this.expectedHeightVariation;
	}

	public NoiseControlConfig toNoiseControlConfig() {
		double hScale = DEFAULT_MAIN_PERIOD_XZ / Math.max(1.0e-4, this.lowNoisePeriodX);
		double vScale = DEFAULT_MAIN_PERIOD_Y / Math.max(1.0e-4, this.lowNoisePeriodY);
		int clampedOctaves = Math.max(1, Math.min(16, this.lowNoiseOctaves));
		return NoiseControlConfig.builder()
			.allowFarLands(this.farLandsMode != FarLandsMode.OFF)
			.horizontalScale(Math.max(1.0e-4, hScale))
			.verticalScale(Math.max(1.0e-4, vScale))
			.heightAmplitude(Math.max(0.0, this.heightVariationFactor))
			.baseSurfaceY(Math.round(this.heightOffset))
			.octaves(clampedOctaves)
			.customParameter("waterLevel", this.waterLevel)
			.customParameter("heightFactor", this.heightFactor)
			.customParameter("selectorFactor", this.selectorNoiseFactor)
			.build();
	}

	public JsonObject toJsonObject() {
		JsonObject root = new JsonObject();
		root.addProperty("waterLevel", this.waterLevel);
		root.addProperty("caves", this.caves);
		root.addProperty("strongholds", this.strongholds);
		root.addProperty("villages", this.villages);
		root.addProperty("mineshafts", this.mineshafts);
		root.addProperty("temples", this.temples);
		root.addProperty("oceanMonuments", this.oceanMonuments);
		root.addProperty("woodlandMansions", this.woodlandMansions);
		root.addProperty("ravines", this.ravines);
		root.addProperty("dungeons", this.dungeons);
		root.addProperty("dungeonCount", this.dungeonCount);
		root.addProperty("lavaOceans", this.lavaOceans);

		root.addProperty("ancientCities", this.ancientCities);
		root.addProperty("trialChambers", this.trialChambers);
		root.addProperty("pillagerOutposts", this.pillagerOutposts);
		root.addProperty("ruinedPortals", this.ruinedPortals);
		root.addProperty("shipwrecks", this.shipwrecks);
		root.addProperty("oceanRuins", this.oceanRuins);
		root.addProperty("buriedTreasure", this.buriedTreasure);
		root.addProperty("trailRuins", this.trailRuins);
		root.addProperty("igloos", this.igloos);
		root.addProperty("swampHuts", this.swampHuts);

		root.addProperty("worldSeed", normSeed(this.worldSeed));
		root.addProperty("biome", this.biome == null ? "" : this.biome);
		root.addProperty("biomeSize", this.biomeSize);
		root.addProperty("riverSize", this.riverSize);

		root.addProperty("lockExpectedHeights", this.lockExpectedHeights);
		root.addProperty("expectedBaseHeight", this.expectedBaseHeight);
		root.addProperty("expectedHeightVariation", this.expectedHeightVariation);
		root.addProperty("actualHeight", this.actualHeight);

		root.addProperty("heightVariationFactor", this.heightVariationFactor);
		root.addProperty("heightVariationSpecial", this.heightVariationSpecial);
		root.addProperty("heightVariationOffset", this.heightVariationOffset);
		root.addProperty("heightFactor", this.heightFactor);
		root.addProperty("heightOffset", this.heightOffset);

		root.addProperty("depthNoisePeriodX", this.depthNoisePeriodX);
		root.addProperty("depthNoisePeriodZ", this.depthNoisePeriodZ);
		root.addProperty("depthNoiseOctaves", this.depthNoiseOctaves);
		root.addProperty("depthNoiseFactor", this.depthNoiseFactor);
		root.addProperty("depthNoiseOffset", this.depthNoiseOffset);

		root.addProperty("selectorNoisePeriodX", this.selectorNoisePeriodX);
		root.addProperty("selectorNoisePeriodY", this.selectorNoisePeriodY);
		root.addProperty("selectorNoisePeriodZ", this.selectorNoisePeriodZ);
		root.addProperty("selectorNoiseOctaves", this.selectorNoiseOctaves);
		root.addProperty("selectorNoiseFactor", this.selectorNoiseFactor);
		root.addProperty("selectorNoiseOffset", this.selectorNoiseOffset);

		root.addProperty("lowNoisePeriodX", this.lowNoisePeriodX);
		root.addProperty("lowNoisePeriodY", this.lowNoisePeriodY);
		root.addProperty("lowNoisePeriodZ", this.lowNoisePeriodZ);
		root.addProperty("lowNoiseOctaves", this.lowNoiseOctaves);
		root.addProperty("lowNoiseFactor", this.lowNoiseFactor);
		root.addProperty("lowNoiseOffset", this.lowNoiseOffset);

		root.addProperty("highNoisePeriodX", this.highNoisePeriodX);
		root.addProperty("highNoisePeriodY", this.highNoisePeriodY);
		root.addProperty("highNoisePeriodZ", this.highNoisePeriodZ);
		root.addProperty("highNoiseOctaves", this.highNoiseOctaves);
		root.addProperty("highNoiseFactor", this.highNoiseFactor);
		root.addProperty("highNoiseOffset", this.highNoiseOffset);

		JsonArray oreArr = new JsonArray();
		for (OreConfig ore : this.ores) {
			oreArr.add(ore.toJson());
		}
		root.add("standardOres", oreArr);

		JsonArray lakeArr = new JsonArray();
		for (LakeConfig lake : this.lakes) {
			lakeArr.add(lake.toJson());
		}
		root.add("lakes", lakeArr);

		root.addProperty("generatorMode", this.generatorMode.name());
		root.addProperty("farLandsMode", this.farLandsMode.name());
		root.addProperty("allowFarLandsAbove320", this.allowFarLandsAbove320);
		root.addProperty("skyFarLands", this.skyFarLands);
		root.addProperty("voidFarLands", this.voidFarLands);
		root.add("noiseRouter", this.noiseRouter.toJson());
		root.addProperty("version", FORMAT_VERSION);
		return root;
	}

	public String toJson(boolean pretty) {
		return (pretty ? PRETTY_GSON : COMPACT_GSON).toJson(toJsonObject());
	}

	public static CustomCubicSettings fromJson(String json) {
		if (json == null || json.isBlank()) {
			return defaults();
		}
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) {
			throw new IllegalArgumentException("Expected JSON object");
		}
		return fromJsonObject(parsed.getAsJsonObject());
	}

	/**
	 * Strictly parses JSON syntax and validates every present field's type and constraints,
	 * throwing {@link JsonFieldException} or {@link IllegalArgumentException} on any mismatch.
	 */
	public static CustomCubicSettings fromJsonStrict(String json) {
		if (json == null || json.isBlank()) {
			throw new IllegalArgumentException("JSON cannot be empty");
		}
		JsonElement parsed;
		try (JsonReader reader = new JsonReader(new StringReader(json))) {
			reader.setStrictness(Strictness.STRICT);
			parsed = JsonParser.parseReader(reader);
			if (reader.peek() != JsonToken.END_DOCUMENT) {
				throw new IllegalArgumentException("Unexpected trailing content after JSON object");
			}
		} catch (JsonParseException | IOException ex) {
			throw new IllegalArgumentException(ex.getMessage(), ex);
		}
		if (!parsed.isJsonObject()) {
			throw new IllegalArgumentException("Expected JSON object at root");
		}
		return fromJsonObjectStrict(parsed.getAsJsonObject());
	}

	/**
	 * Strictly validates all present fields on {@code root} and constructs a settings instance.
	 */
	public static CustomCubicSettings fromJsonObjectStrict(JsonObject root) {
		if (root == null) {
			throw new IllegalArgumentException("Expected JSON object at root");
		}
		CustomCubicSettings s = defaults();
		s.waterLevel = requireFloat(root, "waterLevel", s.waterLevel);
		s.caves = requireBool(root, "caves", s.caves);
		s.strongholds = requireBool(root, "strongholds", s.strongholds);
		s.villages = requireBool(root, "villages", s.villages);
		s.mineshafts = requireBool(root, "mineshafts", s.mineshafts);
		s.temples = requireBool(root, "temples", s.temples);
		s.oceanMonuments = requireBool(root, "oceanMonuments", s.oceanMonuments);
		s.woodlandMansions = requireBool(root, "woodlandMansions", s.woodlandMansions);
		s.ravines = requireBool(root, "ravines", s.ravines);
		s.dungeons = requireBool(root, "dungeons", s.dungeons);
		s.dungeonCount = clampInt(requireInt(root, "dungeonCount", s.dungeonCount, 0, 100), 0, 100);
		s.lavaOceans = requireBool(root, "lavaOceans", s.lavaOceans);

		s.ancientCities = requireBool(root, "ancientCities", s.ancientCities);
		s.trialChambers = requireBool(root, "trialChambers", s.trialChambers);
		s.pillagerOutposts = requireBool(root, "pillagerOutposts", s.pillagerOutposts);
		s.ruinedPortals = requireBool(root, "ruinedPortals", s.ruinedPortals);
		s.shipwrecks = requireBool(root, "shipwrecks", s.shipwrecks);
		s.oceanRuins = requireBool(root, "oceanRuins", s.oceanRuins);
		s.buriedTreasure = requireBool(root, "buriedTreasure", s.buriedTreasure);
		s.trailRuins = requireBool(root, "trailRuins", s.trailRuins);
		s.igloos = requireBool(root, "igloos", s.igloos);
		s.swampHuts = requireBool(root, "swampHuts", s.swampHuts);

		if (root.has("worldSeed")) {
			String rawSeed = requireString(root, "worldSeed").trim();
			SettingsValidation.ValidationResult<BigSeed> validated = BigSeed.validate(rawSeed);
			if (!validated.valid()) {
				throw new JsonFieldException(
					"worldSeed",
					validated.fallbackDetail() != null ? validated.fallbackDetail() : "is not a valid seed"
				);
			}
			s.worldSeed = rawSeed;
		}
		if (root.has("biome")) {
			String rawBiome = requireString(root, "biome").trim();
			s.biome = ("-1".equals(rawBiome) || "all".equalsIgnoreCase(rawBiome)) ? "" : rawBiome;
		}
		s.biomeSize = requireInt(root, "biomeSize", s.biomeSize, 1, 8);
		s.riverSize = requireInt(root, "riverSize", s.riverSize, 1, 8);

		s.lockExpectedHeights = requireBool(root, "lockExpectedHeights", s.lockExpectedHeights);
		s.expectedBaseHeight = requireFloat(root, "expectedBaseHeight", s.expectedBaseHeight);
		s.expectedHeightVariation = requirePositiveFloat(root, "expectedHeightVariation", s.expectedHeightVariation);
		s.actualHeight = requireMinFloat(root, "actualHeight", s.actualHeight, 16.0F);

		s.heightVariationFactor = requireFloat(root, "heightVariationFactor", s.heightVariationFactor);
		s.heightVariationSpecial = requireFloat(root, "heightVariationSpecial", s.heightVariationSpecial);
		s.heightVariationOffset = requireFloat(root, "heightVariationOffset", s.heightVariationOffset);
		s.heightFactor = requireFloat(root, "heightFactor", s.heightFactor);
		s.heightOffset = requireFloat(root, "heightOffset", s.heightOffset);

		s.depthNoisePeriodX = requirePositiveDouble(root, "depthNoisePeriodX", s.depthNoisePeriodX);
		s.depthNoisePeriodZ = requirePositiveDouble(root, "depthNoisePeriodZ", s.depthNoisePeriodZ);
		s.depthNoiseOctaves = requireInt(root, "depthNoiseOctaves", s.depthNoiseOctaves, 1, 16);
		s.depthNoiseFactor = requireDouble(root, "depthNoiseFactor", s.depthNoiseFactor);
		s.depthNoiseOffset = requireDouble(root, "depthNoiseOffset", s.depthNoiseOffset);

		s.selectorNoisePeriodX = requirePositiveDouble(root, "selectorNoisePeriodX", s.selectorNoisePeriodX);
		s.selectorNoisePeriodY = requirePositiveDouble(root, "selectorNoisePeriodY", s.selectorNoisePeriodY);
		s.selectorNoisePeriodZ = requirePositiveDouble(root, "selectorNoisePeriodZ", s.selectorNoisePeriodZ);
		s.selectorNoiseOctaves = requireInt(root, "selectorNoiseOctaves", s.selectorNoiseOctaves, 1, 16);
		s.selectorNoiseFactor = requireDouble(root, "selectorNoiseFactor", s.selectorNoiseFactor);
		s.selectorNoiseOffset = requireDouble(root, "selectorNoiseOffset", s.selectorNoiseOffset);

		s.lowNoisePeriodX = requirePositiveDouble(root, "lowNoisePeriodX", s.lowNoisePeriodX);
		s.lowNoisePeriodY = requirePositiveDouble(root, "lowNoisePeriodY", s.lowNoisePeriodY);
		s.lowNoisePeriodZ = requirePositiveDouble(root, "lowNoisePeriodZ", s.lowNoisePeriodZ);
		s.lowNoiseOctaves = requireInt(root, "lowNoiseOctaves", s.lowNoiseOctaves, 1, 16);
		s.lowNoiseFactor = requireDouble(root, "lowNoiseFactor", s.lowNoiseFactor);
		s.lowNoiseOffset = requireDouble(root, "lowNoiseOffset", s.lowNoiseOffset);

		s.highNoisePeriodX = requirePositiveDouble(root, "highNoisePeriodX", s.highNoisePeriodX);
		s.highNoisePeriodY = requirePositiveDouble(root, "highNoisePeriodY", s.highNoisePeriodY);
		s.highNoisePeriodZ = requirePositiveDouble(root, "highNoisePeriodZ", s.highNoisePeriodZ);
		s.highNoiseOctaves = requireInt(root, "highNoiseOctaves", s.highNoiseOctaves, 1, 16);
		s.highNoiseFactor = requireDouble(root, "highNoiseFactor", s.highNoiseFactor);
		s.highNoiseOffset = requireDouble(root, "highNoiseOffset", s.highNoiseOffset);

		if (root.has("standardOres")) {
			JsonElement oresElem = root.get("standardOres");
			if (!oresElem.isJsonArray()) {
				throw new JsonFieldException("standardOres", "must be a JSON array");
			}
			List<OreConfig> parsedOres = new ArrayList<>();
			JsonArray arr = oresElem.getAsJsonArray();
			for (int i = 0; i < arr.size(); i++) {
				JsonElement elem = arr.get(i);
				String path = "standardOres[" + i + "]";
				if (!elem.isJsonObject()) {
					throw new JsonFieldException(path, "must be a JSON object");
				}
				JsonObject oreObj = elem.getAsJsonObject();
				validateOreJson(oreObj, path);
				parsedOres.add(OreConfig.fromJson(oreObj));
			}
			s.ores = parsedOres;
		}

		if (root.has("lakes")) {
			JsonElement lakesElem = root.get("lakes");
			if (!lakesElem.isJsonArray()) {
				throw new JsonFieldException("lakes", "must be a JSON array");
			}
			List<LakeConfig> parsedLakes = new ArrayList<>();
			JsonArray arr = lakesElem.getAsJsonArray();
			for (int i = 0; i < arr.size(); i++) {
				JsonElement elem = arr.get(i);
				String path = "lakes[" + i + "]";
				if (!elem.isJsonObject()) {
					throw new JsonFieldException(path, "must be a JSON object");
				}
				JsonObject lakeObj = elem.getAsJsonObject();
				validateLakeJson(lakeObj, path);
				parsedLakes.add(LakeConfig.fromJson(lakeObj));
			}
			s.lakes = parsedLakes;
		}

		if (root.has("generatorMode")) {
			String raw = requireString(root, "generatorMode");
			GeneratorMode parsed = GeneratorMode.byName(raw, null);
			if (parsed == null) {
				throw new JsonFieldException("generatorMode", "has unknown value '" + raw + "'");
			}
			s.generatorMode = parsed;
		}
		if (root.has("farLandsMode")) {
			String raw = requireString(root, "farLandsMode");
			FarLandsMode parsed = FarLandsMode.byName(raw, null);
			if (parsed == null) {
				throw new JsonFieldException("farLandsMode", "has unknown value '" + raw + "'");
			}
			s.selectFarLandsEra(parsed);
		}
		if (root.has("enableFarLands")) {
			boolean enabled = requireBool(root, "enableFarLands", s.isFarLandsEnabled());
			s.setFarLandsEnabled(enabled);
		}
		s.allowFarLandsAbove320 = requireBool(root, "allowFarLandsAbove320", s.allowFarLandsAbove320);
		s.skyFarLands = requireBool(root, "skyFarLands", s.skyFarLands);
		s.voidFarLands = requireBool(root, "voidFarLands", s.voidFarLands);
		if (root.has("noiseRouter")) {
			JsonElement nrElem = root.get("noiseRouter");
			if (!nrElem.isJsonObject()) {
				throw new JsonFieldException("noiseRouter", "must be a JSON object");
			}
			JsonObject nrObj = nrElem.getAsJsonObject();
			validateNoiseRouterJson(nrObj);
			s.noiseRouter = NoiseRouterConfig.fromJson(nrObj);
		} else if (s.lavaOceans) {
			s.noiseRouter = s.noiseRouter.toBuilder().defaultFluid(Blocks.LAVA.defaultBlockState()).build();
		}
		if (root.has("version")) {
			requireInt(root, "version", FORMAT_VERSION, 1, 1000);
		}
		return s;
	}

	public static CustomCubicSettings fromJsonObject(JsonObject root) {
		CustomCubicSettings s = defaults();
		s.waterLevel = getFloat(root, "waterLevel", s.waterLevel);
		s.caves = getBool(root, "caves", s.caves);
		s.strongholds = getBool(root, "strongholds", s.strongholds);
		s.villages = getBool(root, "villages", s.villages);
		s.mineshafts = getBool(root, "mineshafts", s.mineshafts);
		s.temples = getBool(root, "temples", s.temples);
		s.oceanMonuments = getBool(root, "oceanMonuments", s.oceanMonuments);
		s.woodlandMansions = getBool(root, "woodlandMansions", s.woodlandMansions);
		s.ravines = getBool(root, "ravines", s.ravines);
		s.dungeons = getBool(root, "dungeons", s.dungeons);
		s.dungeonCount = clampInt(getInt(root, "dungeonCount", s.dungeonCount), 0, 100);
		s.lavaOceans = getBool(root, "lavaOceans", s.lavaOceans);

		s.ancientCities = getBool(root, "ancientCities", s.ancientCities);
		s.trialChambers = getBool(root, "trialChambers", s.trialChambers);
		s.pillagerOutposts = getBool(root, "pillagerOutposts", s.pillagerOutposts);
		s.ruinedPortals = getBool(root, "ruinedPortals", s.ruinedPortals);
		s.shipwrecks = getBool(root, "shipwrecks", s.shipwrecks);
		s.oceanRuins = getBool(root, "oceanRuins", s.oceanRuins);
		s.buriedTreasure = getBool(root, "buriedTreasure", s.buriedTreasure);
		s.trailRuins = getBool(root, "trailRuins", s.trailRuins);
		s.igloos = getBool(root, "igloos", s.igloos);
		s.swampHuts = getBool(root, "swampHuts", s.swampHuts);

		if (root.has("worldSeed") && root.get("worldSeed").isJsonPrimitive()) {
			s.worldSeed = root.get("worldSeed").getAsString().trim();
		}
		if (root.has("biome") && root.get("biome").isJsonPrimitive()) {
			String rawBiome = root.get("biome").getAsString().trim();
			s.biome = ("-1".equals(rawBiome) || "all".equalsIgnoreCase(rawBiome)) ? "" : rawBiome;
		}
		s.biomeSize = clampInt(getInt(root, "biomeSize", s.biomeSize), 1, 8);
		s.riverSize = clampInt(getInt(root, "riverSize", s.riverSize), 1, 8);

		s.lockExpectedHeights = getBool(root, "lockExpectedHeights", s.lockExpectedHeights);
		s.expectedBaseHeight = getFloat(root, "expectedBaseHeight", s.expectedBaseHeight);
		s.expectedHeightVariation = Math.max(1.0F, getFloat(root, "expectedHeightVariation", s.expectedHeightVariation));
		s.actualHeight = Math.max(16.0F, getFloat(root, "actualHeight", s.actualHeight));

		s.heightVariationFactor = getFloat(root, "heightVariationFactor", s.heightVariationFactor);
		s.heightVariationSpecial = getFloat(root, "heightVariationSpecial", s.heightVariationSpecial);
		s.heightVariationOffset = getFloat(root, "heightVariationOffset", s.heightVariationOffset);
		s.heightFactor = getFloat(root, "heightFactor", s.heightFactor);
		s.heightOffset = getFloat(root, "heightOffset", s.heightOffset);

		s.depthNoisePeriodX = positiveDouble(root, "depthNoisePeriodX", s.depthNoisePeriodX);
		s.depthNoisePeriodZ = positiveDouble(root, "depthNoisePeriodZ", s.depthNoisePeriodZ);
		s.depthNoiseOctaves = clampInt(getInt(root, "depthNoiseOctaves", s.depthNoiseOctaves), 1, 16);
		s.depthNoiseFactor = getDouble(root, "depthNoiseFactor", s.depthNoiseFactor);
		s.depthNoiseOffset = getDouble(root, "depthNoiseOffset", s.depthNoiseOffset);

		s.selectorNoisePeriodX = positiveDouble(root, "selectorNoisePeriodX", s.selectorNoisePeriodX);
		s.selectorNoisePeriodY = positiveDouble(root, "selectorNoisePeriodY", s.selectorNoisePeriodY);
		s.selectorNoisePeriodZ = positiveDouble(root, "selectorNoisePeriodZ", s.selectorNoisePeriodZ);
		s.selectorNoiseOctaves = clampInt(getInt(root, "selectorNoiseOctaves", s.selectorNoiseOctaves), 1, 16);
		s.selectorNoiseFactor = getDouble(root, "selectorNoiseFactor", s.selectorNoiseFactor);
		s.selectorNoiseOffset = getDouble(root, "selectorNoiseOffset", s.selectorNoiseOffset);

		s.lowNoisePeriodX = positiveDouble(root, "lowNoisePeriodX", s.lowNoisePeriodX);
		s.lowNoisePeriodY = positiveDouble(root, "lowNoisePeriodY", s.lowNoisePeriodY);
		s.lowNoisePeriodZ = positiveDouble(root, "lowNoisePeriodZ", s.lowNoisePeriodZ);
		s.lowNoiseOctaves = clampInt(getInt(root, "lowNoiseOctaves", s.lowNoiseOctaves), 1, 16);
		s.lowNoiseFactor = getDouble(root, "lowNoiseFactor", s.lowNoiseFactor);
		s.lowNoiseOffset = getDouble(root, "lowNoiseOffset", s.lowNoiseOffset);

		s.highNoisePeriodX = positiveDouble(root, "highNoisePeriodX", s.highNoisePeriodX);
		s.highNoisePeriodY = positiveDouble(root, "highNoisePeriodY", s.highNoisePeriodY);
		s.highNoisePeriodZ = positiveDouble(root, "highNoisePeriodZ", s.highNoisePeriodZ);
		s.highNoiseOctaves = clampInt(getInt(root, "highNoiseOctaves", s.highNoiseOctaves), 1, 16);
		s.highNoiseFactor = getDouble(root, "highNoiseFactor", s.highNoiseFactor);
		s.highNoiseOffset = getDouble(root, "highNoiseOffset", s.highNoiseOffset);

		if (root.has("standardOres") && root.get("standardOres").isJsonArray()) {
			List<OreConfig> parsedOres = new ArrayList<>();
			for (JsonElement elem : root.getAsJsonArray("standardOres")) {
				if (elem.isJsonObject()) {
					parsedOres.add(OreConfig.fromJson(elem.getAsJsonObject()));
				}
			}
			s.ores = parsedOres;
		}
		if (root.has("lakes") && root.get("lakes").isJsonArray()) {
			List<LakeConfig> parsedLakes = new ArrayList<>();
			for (JsonElement elem : root.getAsJsonArray("lakes")) {
				if (elem.isJsonObject()) {
					parsedLakes.add(LakeConfig.fromJson(elem.getAsJsonObject()));
				}
			}
			s.lakes = parsedLakes;
		}

		if (root.has("generatorMode") && root.get("generatorMode").isJsonPrimitive()) {
			s.generatorMode = GeneratorMode.byName(root.get("generatorMode").getAsString(), s.generatorMode);
		}
		if (root.has("farLandsMode") && root.get("farLandsMode").isJsonPrimitive()) {
			FarLandsMode parsed = FarLandsMode.byName(root.get("farLandsMode").getAsString(), s.farLandsMode);
			s.selectFarLandsEra(parsed);
		}
		if (root.has("enableFarLands")) {
			s.setFarLandsEnabled(getBool(root, "enableFarLands", s.isFarLandsEnabled()));
		}
		s.allowFarLandsAbove320 = getBool(root, "allowFarLandsAbove320", s.allowFarLandsAbove320);
		s.skyFarLands = getBool(root, "skyFarLands", s.skyFarLands);
		s.voidFarLands = getBool(root, "voidFarLands", s.voidFarLands);
		if (root.has("noiseRouter") && root.get("noiseRouter").isJsonObject()) {
			s.noiseRouter = NoiseRouterConfig.fromJson(root.getAsJsonObject("noiseRouter"));
		} else if (s.lavaOceans) {
			s.noiseRouter = s.noiseRouter.toBuilder().defaultFluid(Blocks.LAVA.defaultBlockState()).build();
		}
		return s;
	}

	private static boolean getBool(JsonObject obj, String key, boolean fallback) {
		if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
			return fallback;
		}
		JsonPrimitive prim = obj.get(key).getAsJsonPrimitive();
		if (prim.isBoolean()) {
			return prim.getAsBoolean();
		}
		if (prim.isString()) {
			String raw = prim.getAsString().trim();
			if ("true".equalsIgnoreCase(raw)) {
				return true;
			}
			if ("false".equalsIgnoreCase(raw)) {
				return false;
			}
		}
		return fallback;
	}

	private static int getInt(JsonObject obj, String key, int fallback) {
		if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
			return fallback;
		}
		try {
			JsonPrimitive prim = obj.get(key).getAsJsonPrimitive();
			if (prim.isBoolean()) {
				return fallback;
			}
			return prim.getAsInt();
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			return fallback;
		}
	}

	private static float getFloat(JsonObject obj, String key, float fallback) {
		if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
			return fallback;
		}
		try {
			JsonPrimitive prim = obj.get(key).getAsJsonPrimitive();
			if (prim.isBoolean()) {
				return fallback;
			}
			float v = prim.getAsFloat();
			return Float.isFinite(v) ? v : fallback;
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			return fallback;
		}
	}

	private static double getDouble(JsonObject obj, String key, double fallback) {
		if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
			return fallback;
		}
		try {
			JsonPrimitive prim = obj.get(key).getAsJsonPrimitive();
			if (prim.isBoolean()) {
				return fallback;
			}
			double v = prim.getAsDouble();
			return Double.isFinite(v) ? v : fallback;
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			return fallback;
		}
	}

	private static double positiveDouble(JsonObject obj, String key, double fallback) {
		double v = getDouble(obj, key, fallback);
		return v > 1.0e-6 ? v : fallback;
	}

	private static boolean requireBool(JsonObject obj, String key, boolean fallback) {
		return requireBool(obj, key, key, fallback);
	}

	private static boolean requireBool(JsonObject obj, String key, String path, boolean fallback) {
		if (!obj.has(key)) {
			return fallback;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isBoolean()) {
			throw new JsonFieldException(path, "must be a boolean");
		}
		return elem.getAsBoolean();
	}

	private static int requireInt(JsonObject obj, String key, int fallback, int min, int max) {
		return requireInt(obj, key, key, fallback, min, max);
	}

	private static int requireInt(JsonObject obj, String key, String path, int fallback, int min, int max) {
		if (!obj.has(key)) {
			return fallback;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
			throw new JsonFieldException(path, "must be an integer");
		}
		double d;
		try {
			d = elem.getAsDouble();
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			throw new JsonFieldException(path, "must be an integer");
		}
		if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
			throw new JsonFieldException(path, "must be an integer");
		}
		int value = (int) d;
		if (value < min || value > max) {
			throw new JsonFieldException(path, "must be between " + min + " and " + max);
		}
		return value;
	}

	private static float requireFloat(JsonObject obj, String key, float fallback) {
		return requireFloat(obj, key, key, fallback);
	}

	private static float requireFloat(JsonObject obj, String key, String path, float fallback) {
		if (!obj.has(key)) {
			return fallback;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
			throw new JsonFieldException(path, "must be a finite number");
		}
		try {
			float v = elem.getAsFloat();
			if (!Float.isFinite(v)) {
				throw new JsonFieldException(path, "must be a finite number");
			}
			return v;
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			throw new JsonFieldException(path, "must be a finite number");
		}
	}

	private static float requirePositiveFloat(JsonObject obj, String key, float fallback) {
		return requirePositiveFloat(obj, key, key, fallback);
	}

	private static float requirePositiveFloat(JsonObject obj, String key, String path, float fallback) {
		if (!obj.has(key)) {
			return fallback;
		}
		float v = requireFloat(obj, key, path, fallback);
		if (v <= 0.0F) {
			throw new JsonFieldException(path, "must be greater than 0");
		}
		return v;
	}

	private static float requireMinFloat(JsonObject obj, String key, float fallback, float min) {
		if (!obj.has(key)) {
			return fallback;
		}
		float v = requireFloat(obj, key, key, fallback);
		if (v < min) {
			throw new JsonFieldException(key, "must be at least " + min);
		}
		return v;
	}

	private static double requireDouble(JsonObject obj, String key, double fallback) {
		return requireDouble(obj, key, key, fallback);
	}

	private static double requireDouble(JsonObject obj, String key, String path, double fallback) {
		if (!obj.has(key)) {
			return fallback;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
			throw new JsonFieldException(path, "must be a finite number");
		}
		try {
			double v = elem.getAsDouble();
			if (!Double.isFinite(v)) {
				throw new JsonFieldException(path, "must be a finite number");
			}
			return v;
		} catch (NumberFormatException | UnsupportedOperationException ex) {
			throw new JsonFieldException(path, "must be a finite number");
		}
	}

	private static double requirePositiveDouble(JsonObject obj, String key, double fallback) {
		if (!obj.has(key)) {
			return fallback;
		}
		double v = requireDouble(obj, key, key, fallback);
		if (v <= 0.0) {
			throw new JsonFieldException(key, "must be greater than 0");
		}
		return v;
	}

	private static String requireString(JsonObject obj, String key) {
		return requireString(obj, key, key);
	}

	private static String requireString(JsonObject obj, String key, String path) {
		JsonElement elem = obj.get(key);
		if (elem == null || !elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isString()) {
			throw new JsonFieldException(path, "must be a string");
		}
		return elem.getAsString();
	}

	private static void validateBlockStateJson(JsonElement elem, String path) {
		if (elem == null || elem.isJsonNull()) {
			throw new JsonFieldException(path, "must be a block ID string or blockstate object");
		}
		if (elem.isJsonPrimitive()) {
			if (!elem.getAsJsonPrimitive().isString()) {
				throw new JsonFieldException(path, "must be a block ID string or blockstate object");
			}
			return;
		}
		if (!elem.isJsonObject()) {
			throw new JsonFieldException(path, "must be a block ID string or blockstate object");
		}
		JsonObject obj = elem.getAsJsonObject();
		if (obj.has("Name")) {
			requireString(obj, "Name", path + ".Name");
		} else if (obj.has("block")) {
			requireString(obj, "block", path + ".block");
		} else {
			throw new JsonFieldException(path, "must contain a 'Name' string");
		}
		if (obj.has("Properties") && !obj.get("Properties").isJsonObject()) {
			throw new JsonFieldException(path + ".Properties", "must be a JSON object");
		}
	}

	private static void validateOreJson(JsonObject oreObj, String path) {
		if (oreObj.has("blockstate")) {
			validateBlockStateJson(oreObj.get("blockstate"), path + ".blockstate");
		}
		requireInt(oreObj, "spawnSize", path + ".spawnSize", 8, 1, 64);
		requireInt(oreObj, "spawnTries", path + ".spawnTries", 4, 0, 256);
		float prob = requireFloat(oreObj, "spawnProbability", path + ".spawnProbability", 1.0F);
		if (prob < 0.0F || prob > 1.0F) {
			throw new JsonFieldException(path + ".spawnProbability", "must be between 0 and 1");
		}
		if (oreObj.has("distribution")) {
			String raw = requireString(oreObj, "distribution", path + ".distribution");
			if (OreConfig.Distribution.byName(raw, null) == null) {
				throw new JsonFieldException(path + ".distribution", "has unknown value '" + raw + "'");
			}
		}
		validateExtendedFloatField(oreObj, "minHeight", path + ".minHeight");
		validateExtendedFloatField(oreObj, "maxHeight", path + ".maxHeight");
		requireFloat(oreObj, "gaussianCenter", path + ".gaussianCenter", -0.75F);
		requirePositiveFloat(oreObj, "gaussianSpacing", path + ".gaussianSpacing", 3.0F);
		requirePositiveFloat(oreObj, "gaussianStdDev", path + ".gaussianStdDev", 0.112F);
		requireBool(oreObj, "restrictToBiomes", path + ".restrictToBiomes", false);
		validateStringArrayField(oreObj, "biomes", path + ".biomes");
	}

	private static void validateExtendedFloatField(JsonObject obj, String key, String path) {
		if (!obj.has(key)) {
			return;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonPrimitive()) {
			throw new JsonFieldException(path, "must be a number or Infinity string");
		}
		JsonPrimitive prim = elem.getAsJsonPrimitive();
		if (prim.isNumber()) {
			if (!Float.isFinite(prim.getAsFloat())) {
				throw new JsonFieldException(path, "must be a valid number");
			}
			return;
		}
		if (prim.isString()) {
			String raw = prim.getAsString().trim();
			if ("-Infinity".equalsIgnoreCase(raw) || "Infinity".equalsIgnoreCase(raw) || "+Infinity".equalsIgnoreCase(raw)) {
				return;
			}
			try {
				float parsed = Float.parseFloat(raw);
				if (Float.isFinite(parsed)) {
					return;
				}
			} catch (NumberFormatException ignored) {
			}
		}
		throw new JsonFieldException(path, "must be a number or Infinity string");
	}

	private static void validateLakeJson(JsonObject lakeObj, String path) {
		if (lakeObj.has("block")) {
			validateBlockStateJson(lakeObj.get("block"), path + ".block");
		}
		if (lakeObj.has("biomeSelect")) {
			String raw = requireString(lakeObj, "biomeSelect", path + ".biomeSelect");
			if (LakeConfig.BiomeSelectMode.byName(raw, null) == null) {
				throw new JsonFieldException(path + ".biomeSelect", "has unknown value '" + raw + "'");
			}
		}
		validateStringArrayField(lakeObj, "biomes", path + ".biomes");
		validateCurveField(lakeObj, "surfaceProbability", path + ".surfaceProbability");
		validateCurveField(lakeObj, "mainProbability", path + ".mainProbability");
		validateCurveField(lakeObj, "undergroundProbability", path + ".undergroundProbability");
	}

	private static void validateStringArrayField(JsonObject obj, String key, String path) {
		if (!obj.has(key)) {
			return;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonArray()) {
			throw new JsonFieldException(path, "must be a JSON array of strings");
		}
		JsonArray arr = elem.getAsJsonArray();
		for (int i = 0; i < arr.size(); i++) {
			JsonElement item = arr.get(i);
			if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
				throw new JsonFieldException(path + "[" + i + "]", "must be a string");
			}
		}
	}

	private static void validateCurveField(JsonObject obj, String key, String path) {
		if (!obj.has(key)) {
			return;
		}
		JsonElement elem = obj.get(key);
		if (!elem.isJsonArray()) {
			throw new JsonFieldException(path, "must be an array of {y, v} points");
		}
		JsonArray arr = elem.getAsJsonArray();
		for (int i = 0; i < arr.size(); i++) {
			JsonElement item = arr.get(i);
			String ptPath = path + "[" + i + "]";
			if (!item.isJsonObject()) {
				throw new JsonFieldException(ptPath, "must be a JSON object");
			}
			JsonObject pt = item.getAsJsonObject();
			if (!pt.has("y") || !pt.has("v")) {
				throw new JsonFieldException(ptPath, "must contain numeric 'y' and 'v' fields");
			}
			requireDouble(pt, "y", ptPath + ".y", 0.0);
			requireDouble(pt, "v", ptPath + ".v", 0.0);
		}
	}

	private static void validateNoiseRouterJson(JsonObject nrObj) {
		String[] channels = {
			"temperature", "vegetation", "continents", "erosion",
			"depth", "ridges", "chunkSurfaceLevel", "finalDensity"
		};
		for (String ch : channels) {
			if (!nrObj.has(ch)) {
				continue;
			}
			String path = "noiseRouter." + ch;
			JsonElement elem = nrObj.get(ch);
			if (!elem.isJsonObject()) {
				throw new JsonFieldException(path, "must be a JSON object");
			}
			JsonObject chObj = elem.getAsJsonObject();
			requireBool(chObj, "enabled", path + ".enabled", true);
			requirePositiveFloat(chObj, "scaleX", path + ".scaleX", 1.0F);
			requirePositiveFloat(chObj, "scaleY", path + ".scaleY", 1.0F);
			requirePositiveFloat(chObj, "scaleZ", path + ".scaleZ", 1.0F);
			requireFloat(chObj, "factor", path + ".factor", 1.0F);
			requireFloat(chObj, "offset", path + ".offset", 0.0F);
		}
		requireBool(nrObj, "aquifers", "noiseRouter.aquifers", true);
		requireBool(nrObj, "noiseCaves", "noiseRouter.noiseCaves", true);
		requirePositiveFloat(nrObj, "cheeseCaveScale", "noiseRouter.cheeseCaveScale", 1.0F);
		requirePositiveFloat(nrObj, "spaghettiCaveScale", "noiseRouter.spaghettiCaveScale", 1.0F);
		requirePositiveFloat(nrObj, "noodleCaveScale", "noiseRouter.noodleCaveScale", 1.0F);
		requireBool(nrObj, "useLegacyRandomSource", "noiseRouter.useLegacyRandomSource", false);
		if (nrObj.has("defaultFluid")) {
			validateBlockStateJson(nrObj.get("defaultFluid"), "noiseRouter.defaultFluid");
		}
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof CustomCubicSettings other)) {
			return false;
		}
		return Float.compare(this.waterLevel, other.waterLevel) == 0
			&& this.caves == other.caves
			&& this.strongholds == other.strongholds
			&& this.villages == other.villages
			&& this.mineshafts == other.mineshafts
			&& this.temples == other.temples
			&& this.oceanMonuments == other.oceanMonuments
			&& this.woodlandMansions == other.woodlandMansions
			&& this.ravines == other.ravines
			&& this.dungeons == other.dungeons
			&& this.dungeonCount == other.dungeonCount
			&& this.lavaOceans == other.lavaOceans
			&& this.ancientCities == other.ancientCities
			&& this.trialChambers == other.trialChambers
			&& this.pillagerOutposts == other.pillagerOutposts
			&& this.ruinedPortals == other.ruinedPortals
			&& this.shipwrecks == other.shipwrecks
			&& this.oceanRuins == other.oceanRuins
			&& this.buriedTreasure == other.buriedTreasure
			&& this.trailRuins == other.trailRuins
			&& this.igloos == other.igloos
			&& this.swampHuts == other.swampHuts
			&& Objects.equals(normSeed(this.worldSeed), normSeed(other.worldSeed))
			&& Objects.equals(normBiome(this.biome), normBiome(other.biome))
			&& this.biomeSize == other.biomeSize
			&& this.riverSize == other.riverSize
			&& this.lockExpectedHeights == other.lockExpectedHeights
			&& Float.compare(this.expectedBaseHeight, other.expectedBaseHeight) == 0
			&& Float.compare(this.expectedHeightVariation, other.expectedHeightVariation) == 0
			&& Float.compare(this.actualHeight, other.actualHeight) == 0
			&& Float.compare(this.heightVariationFactor, other.heightVariationFactor) == 0
			&& Float.compare(this.heightVariationSpecial, other.heightVariationSpecial) == 0
			&& Float.compare(this.heightVariationOffset, other.heightVariationOffset) == 0
			&& Float.compare(this.heightFactor, other.heightFactor) == 0
			&& Float.compare(this.heightOffset, other.heightOffset) == 0
			&& Double.compare(this.depthNoisePeriodX, other.depthNoisePeriodX) == 0
			&& Double.compare(this.depthNoisePeriodZ, other.depthNoisePeriodZ) == 0
			&& this.depthNoiseOctaves == other.depthNoiseOctaves
			&& Double.compare(this.depthNoiseFactor, other.depthNoiseFactor) == 0
			&& Double.compare(this.depthNoiseOffset, other.depthNoiseOffset) == 0
			&& Double.compare(this.selectorNoisePeriodX, other.selectorNoisePeriodX) == 0
			&& Double.compare(this.selectorNoisePeriodY, other.selectorNoisePeriodY) == 0
			&& Double.compare(this.selectorNoisePeriodZ, other.selectorNoisePeriodZ) == 0
			&& this.selectorNoiseOctaves == other.selectorNoiseOctaves
			&& Double.compare(this.selectorNoiseFactor, other.selectorNoiseFactor) == 0
			&& Double.compare(this.selectorNoiseOffset, other.selectorNoiseOffset) == 0
			&& Double.compare(this.lowNoisePeriodX, other.lowNoisePeriodX) == 0
			&& Double.compare(this.lowNoisePeriodY, other.lowNoisePeriodY) == 0
			&& Double.compare(this.lowNoisePeriodZ, other.lowNoisePeriodZ) == 0
			&& this.lowNoiseOctaves == other.lowNoiseOctaves
			&& Double.compare(this.lowNoiseFactor, other.lowNoiseFactor) == 0
			&& Double.compare(this.lowNoiseOffset, other.lowNoiseOffset) == 0
			&& Double.compare(this.highNoisePeriodX, other.highNoisePeriodX) == 0
			&& Double.compare(this.highNoisePeriodY, other.highNoisePeriodY) == 0
			&& Double.compare(this.highNoisePeriodZ, other.highNoisePeriodZ) == 0
			&& this.highNoiseOctaves == other.highNoiseOctaves
			&& Double.compare(this.highNoiseFactor, other.highNoiseFactor) == 0
			&& Double.compare(this.highNoiseOffset, other.highNoiseOffset) == 0
			&& Objects.equals(this.ores, other.ores)
			&& Objects.equals(this.lakes, other.lakes)
			&& this.generatorMode == other.generatorMode
			&& this.farLandsMode == other.farLandsMode
			&& this.allowFarLandsAbove320 == other.allowFarLandsAbove320
			&& this.skyFarLands == other.skyFarLands
			&& this.voidFarLands == other.voidFarLands
			&& Objects.equals(this.noiseRouter, other.noiseRouter);
	}

	@Override
	public int hashCode() {
		return Objects.hash(
			this.waterLevel,
			this.caves,
			this.dungeonCount,
			normSeed(this.worldSeed),
			normBiome(this.biome),
			this.biomeSize,
			this.riverSize,
			this.heightFactor,
			this.heightOffset,
			this.heightVariationFactor,
			this.lowNoisePeriodX,
			this.lowNoiseOctaves,
			this.ores,
			this.lakes,
			this.generatorMode,
			this.farLandsMode,
			this.allowFarLandsAbove320,
			this.skyFarLands,
			this.voidFarLands,
			this.noiseRouter
		);
	}
}
