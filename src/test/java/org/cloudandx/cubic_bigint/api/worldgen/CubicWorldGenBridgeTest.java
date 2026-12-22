package org.cloudandx.cubic_bigint.api.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.resources.Identifier;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.light.SkyOcclusionProvider;
import org.junit.jupiter.api.Test;

class CubicWorldGenBridgeTest {
	private static final Identifier OVERWORLD = Identifier.fromNamespaceAndPath("minecraft", "overworld");
	private static final Identifier NETHER = Identifier.fromNamespaceAndPath("minecraft", "the_nether");
	private static final Identifier ADDON_GEN_ID = Identifier.fromNamespaceAndPath("cubic_bigint_worldgen", "player_noise");

	@Test
	void bridgeSupportsAddonRegistrationDimensionBindingNoiseTuningAndFallback() {
		CubicWorldGenBridge<String, String> bridge = new CubicWorldGenBridge<>(
			FallbackCubicWorldGenerator.DEFAULT_ID,
			ctx -> createFallback()
		);

		assertThrows(IllegalArgumentException.class, () -> bridge.unregister(FallbackCubicWorldGenerator.DEFAULT_ID));
		assertEquals(FallbackCubicWorldGenerator.DEFAULT_ID, bridge.createGenerator(bridge.createContext(1L, OVERWORLD)).id());

		// Simulate companion mod "CubicBigInt WorldGen" registering a player-controlled generator.
		bridge.register(ADDON_GEN_ID, ctx -> new CubicWorldGenerator<>() {
			@Override
			public Identifier id() {
				return ADDON_GEN_ID;
			}

			@Override
			public void generateTerrain(CubeData<String, String> cube, CubicGeneratorContext context) {
				double scale = context.noiseConfig().customParameter("ridge_factor", 1.0);
				cube.fillBlocks(scale > 2.0 ? "basalt" : "stone");
			}

			@Override
			public SkyOcclusionProvider skyOcclusionProvider(CubicGeneratorContext context) {
				return SkyOcclusionProvider.flatSurface(context.noiseConfig().baseSurfaceY());
			}
		});

		bridge.bindDimension(NETHER, ADDON_GEN_ID);
		NoiseControlConfig customNoise = NoiseControlConfig.builder()
			.allowFarLands(true)
			.baseSurfaceY(120L)
			.customParameter("ridge_factor", 3.5)
			.build();
		bridge.setDimensionNoiseConfig(NETHER, customNoise);

		CubicGeneratorContext overworldCtx = bridge.createContext(42L, OVERWORLD);
		CubicGeneratorContext netherCtx = bridge.createContext(42L, NETHER);
		assertEquals(FallbackCubicWorldGenerator.DEFAULT_ID, bridge.createGenerator(overworldCtx).id());
		assertEquals(ADDON_GEN_ID, bridge.createGenerator(netherCtx).id());
		assertEquals(3.5, netherCtx.noiseConfig().customParameter("ridge_factor", 0.0));
		assertTrue(netherCtx.noiseConfig().allowFarLands());

		CubeData<String, String> netherCube = new CubeData<>(CubePos.ZERO, "air", "nether_wastes");
		bridge.createGenerator(netherCtx).generateTerrain(netherCube, netherCtx);
		assertEquals("basalt", netherCube.getBlock(0, 0, 0));

		// Unregistering addon cleanly falls back to core generator.
		assertTrue(bridge.unregister(ADDON_GEN_ID));
		assertFalse(bridge.registeredIds().contains(ADDON_GEN_ID));
		assertEquals(FallbackCubicWorldGenerator.DEFAULT_ID, bridge.createGenerator(netherCtx).id());
	}

	@Test
	void fallbackGeneratorIsCrashFreeInBothFarLandsAndExactModesAcrossExtremeCoordinates() {
		FallbackCubicWorldGenerator<String, String> generator = createFallback();

		NoiseControlConfig farLandsConfig = NoiseControlConfig.builder()
			.allowFarLands(true)
			.baseSurfaceY(64L)
			.heightAmplitude(20.0)
			.build();
		NoiseControlConfig exactConfig = farLandsConfig.toBuilder()
			.allowFarLands(false)
			.build();

		BigInteger[] extremeCoords = {
			BigInteger.ZERO,
			BigInteger.valueOf(12_550_825L), // Classic FarLands zone
			BigInteger.TEN.pow(50),
			BigInteger.TEN.pow(400),         // Exceeds IEEE-754 double max (~1.8e308)
			BigInteger.TEN.pow(400).negate()
		};

		for (NoiseControlConfig config : new NoiseControlConfig[]{farLandsConfig, exactConfig}) {
			CubicGeneratorContext ctx = new CubicGeneratorContext(1337L, OVERWORLD, config);
			SkyOcclusionProvider skyProvider = generator.skyOcclusionProvider(ctx);

			for (BigInteger x : extremeCoords) {
				BigInteger surfaceY = generator.computeSurfaceY(x, x.negate(), ctx);
				assertEquals(Optional.of(surfaceY), skyProvider.estimatedSkyOccluderY(x, x.negate()));

				CubePos surfaceCubePos = CubePos.fromBlock(x, surfaceY, x.negate());
				CubeData<String, String> surfaceCube = new CubeData<>(surfaceCubePos, "air", "plains");
				generator.generateTerrain(surfaceCube, ctx);

				int lx = x.intValue() & 15;
				int ly = surfaceY.intValue() & 15;
				int lz = x.negate().intValue() & 15;
				assertEquals("grass", surfaceCube.getBlock(lx, ly, lz));

				CubeData<String, String> skyCube = new CubeData<>(CubePos.of(x, BigInteger.TEN.pow(20), x), "air", "plains");
				generator.generateTerrain(skyCube, ctx);
				assertTrue(skyCube.isEmpty());

				CubeData<String, String> deepCube = new CubeData<>(CubePos.of(x, BigInteger.TEN.pow(20).negate(), x), "air", "plains");
				generator.generateTerrain(deepCube, ctx);
				assertEquals("deepslate", deepCube.getBlock(8, 8, 8));
			}
		}
	}

	private static FallbackCubicWorldGenerator<String, String> createFallback() {
		return new FallbackCubicWorldGenerator<>("air", "grass", "dirt", "stone", "deepslate", "plains");
	}
}
