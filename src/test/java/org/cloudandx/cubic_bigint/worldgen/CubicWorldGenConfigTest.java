package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.config.LakeConfig;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;
import org.cloudandx.cubic_bigint.worldgen.config.OreConfig;
import org.cloudandx.cubic_bigint.worldgen.config.ProbabilityCurve;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CubicWorldGenConfigTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void customCubicSettingsJsonRoundTripsAllClassicAnd264Fields() {
		CustomCubicSettings original = CustomCubicSettings.defaults();
		original.waterLevel = 72.5F;
		original.caves = false;
		original.ancientCities = false;
		original.trialChambers = false;
		original.biome = "minecraft:cherry_grove";
		original.biomeSize = 6;
		original.riverSize = 2;
		original.generatorMode = GeneratorMode.CLASSIC_CUBIC;
		original.farLandsMode = FarLandsMode.RELEASE_1_18_2;
		original.lowNoisePeriodX = 250.5;
		original.selectorNoiseOctaves = 6;
		original.noiseRouter = original.noiseRouter.toBuilder()
			.continents(new NoiseRouterConfig.Channel(true, 1.5F, 1.0F, 1.5F, 2.0F, 0.25F))
			.finalDensity(new NoiseRouterConfig.Channel(true, 1.0F, 0.5F, 1.0F, 1.25F, -0.1F))
			.aquifers(false)
			.cheeseCaveScale(1.75F)
			.defaultFluid(Blocks.LAVA.defaultBlockState())
			.build();
		original.ores.add(OreConfig.periodicGauss(
			Blocks.TNT.defaultBlockState(), 12, 5, 0.75F, -0.5F, 2.5F, 0.2F, Float.NEGATIVE_INFINITY, 0.5F
		).restrictToBiomes(true).biomes(List.of(Identifier.withDefaultNamespace("pale_garden"))).build());
		original.lakes.add(new LakeConfig(
			Blocks.TNT.defaultBlockState(),
			LakeConfig.BiomeSelectMode.INCLUDE,
			List.of(Identifier.withDefaultNamespace("plains")),
			ProbabilityCurve.of(new ProbabilityCurve.Point(-100.0, 0.1), new ProbabilityCurve.Point(50.0, 0.02)),
			ProbabilityCurve.constant(0.15)
		));

		String json = original.toJson(true);
		CustomCubicSettings restored = CustomCubicSettings.fromJson(json);

		assertEquals(original, restored);
		assertEquals(72.5F, restored.waterLevel);
		assertFalse(restored.caves);
		assertFalse(restored.ancientCities);
		assertFalse(restored.trialChambers);
		assertEquals("minecraft:cherry_grove", restored.biome);
		assertEquals(GeneratorMode.CLASSIC_CUBIC, restored.generatorMode);
		assertEquals(FarLandsMode.RELEASE_1_18_2, restored.farLandsMode);
		assertFalse(restored.noiseRouter.aquifers());
		assertEquals(1.75F, restored.noiseRouter.cheeseCaveScale());
		assertEquals(Blocks.LAVA.defaultBlockState(), restored.noiseRouter.defaultFluid());
		assertEquals(2.0F, restored.noiseRouter.continents().factor());
		assertEquals(original.ores.size(), restored.ores.size());
		assertEquals(original.lakes.size(), restored.lakes.size());
	}

	@Test
	void allBuiltInCustomAndFlatPresetsRoundTripCleanly() {
		for (CustomCubicSettings preset : CustomCubicSettings.builtInPresets().values()) {
			assertEquals(preset, CustomCubicSettings.fromJson(preset.toJson(false)));
		}
		for (FlatCubicSettings preset : FlatCubicSettings.builtInPresets().values()) {
			assertEquals(preset, FlatCubicSettings.fromJson(preset.toJson(true)));
		}
	}

	@Test
	void probabilityCurveEvaluatesLinearlyAndFlattensEdges() {
		ProbabilityCurve curve = ProbabilityCurve.of(
			new ProbabilityCurve.Point(0.0, 0.10),
			new ProbabilityCurve.Point(100.0, 0.30)
		);
		assertEquals(0.10, curve.evaluate(-50.0), 1.0e-9);
		assertEquals(0.20, curve.evaluate(50.0), 1.0e-9);
		assertEquals(0.30, curve.evaluate(250.0), 1.0e-9);

		ProbabilityCurve flat = curve.makeFlatEdges();
		assertEquals(4, flat.points().size());
		assertEquals(0.10, flat.points().get(0).value(), 1.0e-9);
		assertEquals(0.10, flat.points().get(1).value(), 1.0e-9);
		assertEquals(0.30, flat.points().get(2).value(), 1.0e-9);
		assertEquals(0.30, flat.points().get(3).value(), 1.0e-9);
	}

	@Test
	void flatCubicSettingsResolvesNegativeAndHighLayers() {
		FlatCubicSettings flat = FlatCubicSettings.deepStonePreset();
		assertEquals(Blocks.AIR.defaultBlockState(), flat.blockAt(-2000L));
		assertEquals(Blocks.DEEPSLATE.defaultBlockState(), flat.blockAt(-500L));
		assertEquals(Blocks.STONE.defaultBlockState(), flat.blockAt(100L));
		assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), flat.blockAt(260L));
		assertEquals(Blocks.AIR.defaultBlockState(), flat.blockAt(261L));
		assertEquals(260L, flat.topSolidY());
	}

	@Test
	void structureSetFilteringHonorsClassicAndModernToggles() {
		CustomCubicSettings s = CustomCubicSettings.defaults();
		s.villages = false;
		s.ancientCities = false;
		s.trialChambers = false;
		s.strongholds = true;

		assertFalse(CustomCubicChunkGenerator.isStructureSetEnabled(Identifier.withDefaultNamespace("villages"), s));
		assertFalse(CustomCubicChunkGenerator.isStructureSetEnabled(Identifier.withDefaultNamespace("ancient_cities"), s));
		assertFalse(CustomCubicChunkGenerator.isStructureSetEnabled(Identifier.withDefaultNamespace("trial_chambers"), s));
		assertTrue(CustomCubicChunkGenerator.isStructureSetEnabled(Identifier.withDefaultNamespace("strongholds"), s));
	}
}
