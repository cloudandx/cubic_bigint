package org.cloudandx.cubic_bigint.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.UUID;

import net.minecraft.resources.Identifier;
import org.cloudandx.cubic_bigint.api.worldgen.CubicGeneratorContext;
import org.cloudandx.cubic_bigint.api.worldgen.FallbackCubicWorldGenerator;
import org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.CubeStatus;
import org.cloudandx.cubic_bigint.cube.PalettedStorage;
import org.cloudandx.cubic_bigint.light.BlockLightProperties;
import org.cloudandx.cubic_bigint.storage.BigCubeStorage;
import org.cloudandx.cubic_bigint.storage.TypedCubeStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CubicWorldManagerIntegrationTest {
	private static final PalettedStorage.ValueCodec<String> UTF_CODEC = new PalettedStorage.ValueCodec<>() {
		@Override
		public void write(DataOutput out, String value) throws IOException {
			out.writeUTF(value);
		}

		@Override
		public String read(DataInput in) throws IOException {
			return in.readUTF();
		}
	};

	private static final BlockLightProperties<String> LIGHT_PROPS = new BlockLightProperties<>() {
		@Override
		public int emission(String state) {
			return "torch".equals(state) ? 14 : 0;
		}

		@Override
		public int opacity(String state) {
			return switch (state) {
				case "air", "torch" -> 0;
				default -> 15;
			};
		}
	};

	@Test
	void endToEndGenerationLightingTicketSchedulingAndDiskPersistenceAtExtremeCoords(@TempDir Path tempDir)
		throws IOException {
		FallbackCubicWorldGenerator<String, String> generator = new FallbackCubicWorldGenerator<>(
			"air", "grass", "dirt", "stone", "deepslate", "plains"
		);
		CubicGeneratorContext context = new CubicGeneratorContext(
			9999L,
			Identifier.fromNamespaceAndPath("minecraft", "overworld"),
			NoiseControlConfig.builder().allowFarLands(true).baseSurfaceY(64L).heightAmplitude(16.0).build()
		);
		CubeCodec<String, String> codec = new CubeCodec<>("air", UTF_CODEC, UTF_CODEC);

		BigInteger far = BigInteger.TEN.pow(80);
		CubePos deepCubePos = CubePos.of(far, far.negate(), far);
		CubePos highSkyCubePos = CubePos.of(far, far, far);
		BigBlockPos chamberCenter = deepCubePos.blockAt(8, 8, 8);
		UUID playerId = UUID.randomUUID();

		try (CubicWorldManager<String, String> world = new CubicWorldManager<>(
			new TypedCubeStorage<>(new BigCubeStorage(tempDir), codec),
			generator,
			context,
			LIGHT_PROPS,
			"air",
			"plains"
		)) {
			// Drive 3D loading around a deep underground anchor.
			world.updateAnchor(playerId, deepCubePos, new CubeViewDistance(0, 0));
			CubicWorldManager.TickStats stats = world.tick(4, 4, 4096);
			assertEquals(1, stats.cubesLoaded());
			assertEquals(CubeStatus.FULL, world.getLoadedCube(deepCubePos).status());

			// Deep underground generates solid deepslate and pitch-dark sky light (0).
			assertEquals("deepslate", world.getBlock(chamberCenter));
			assertEquals(0, world.getSkyLight(chamberCenter));

			// Carve a small 3x3x3 cave and place a torch at the center.
			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dz = -1; dz <= 1; dz++) {
						world.setBlock(chamberCenter.offset(dx, dy, dz), "air");
					}
				}
			}
			world.setBlock(chamberCenter, "torch");
			world.lightEngine().flushAll();

			assertEquals(14, world.getBlockLight(chamberCenter));
			assertEquals(13, world.getBlockLight(chamberCenter.east()));
			assertEquals(0, world.getSkyLight(chamberCenter)); // Still pitch dark underground!

			// High sky cube generates air with full bright sky light (15).
			CubeData<String, String> skyCube = world.getOrLoadCube(highSkyCubePos);
			world.lightEngine().flushAll();
			assertTrue(skyCube.isEmpty());
			assertEquals(15, world.getSkyLight(highSkyCubePos.blockAt(8, 8, 8)));

			// Move player away so deepCubePos unloads and flushes to disk.
			world.removeAnchor(playerId);
			CubicWorldManager.TickStats unloadStats = world.tick(4, 4, 4096);
			assertEquals(1, unloadStats.cubesUnloaded());
			assertNull(world.getLoadedCube(deepCubePos));

			// Live-update noise config and verify context reflects the new settings.
			NoiseControlConfig updated = context.noiseConfig().toBuilder().baseSurfaceY(200L).build();
			world.updateNoiseConfig(updated);
			assertEquals(200L, world.generatorContext().noiseConfig().baseSurfaceY());
		}

		// Re-open storage from disk and verify the carved torch chamber survived at 10^80!
		try (CubicWorldManager<String, String> reloaded = new CubicWorldManager<>(
			new TypedCubeStorage<>(new BigCubeStorage(tempDir), codec),
			generator,
			context,
			LIGHT_PROPS,
			"air",
			"plains"
		)) {
			CubeData<String, String> restored = reloaded.getOrLoadCube(deepCubePos);
			reloaded.lightEngine().flushAll();
			assertFalse(restored.isDirty());
			assertEquals("torch", reloaded.getBlock(chamberCenter));
			assertEquals("air", reloaded.getBlock(chamberCenter.east()));
			assertEquals(14, reloaded.getBlockLight(chamberCenter));
			assertEquals(13, reloaded.getBlockLight(chamberCenter.east()));
			assertEquals(0, reloaded.getSkyLight(chamberCenter));
		}
	}
}
