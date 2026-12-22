package org.cloudandx.cubic_bigint.light;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.junit.jupiter.api.Test;

class CubicLightEngineBlockLightTest {
	private static final BlockLightProperties<String> PROPS = new BlockLightProperties<>() {
		@Override
		public int emission(String state) {
			return switch (state) {
				case "glowstone" -> 15;
				case "torch" -> 14;
				case "dim_lamp", "dim_torch" -> 10;
				default -> 0;
			};
		}

		@Override
		public int opacity(String state) {
			return switch (state) {
				case "air", "torch", "dim_torch" -> 0;
				case "water" -> 2;
				case "stone", "glowstone", "dim_lamp" -> 15;
				default -> 0;
			};
		}
	};

	private static final class TestWorld implements CubeLightAccess<String, String> {
		final Map<CubePos, CubeData<String, String>> cubes = new HashMap<>();
		final CubicLightEngine<String, String> engine;

		TestWorld(SkyOcclusionProvider skyProvider) {
			this.engine = new CubicLightEngine<>(this, PROPS, skyProvider);
		}

		CubeData<String, String> loadAirCube(CubePos pos) {
			CubeData<String, String> cube = new CubeData<>(pos, "air", "plains");
			cubes.put(pos, cube);
			engine.onCubeLoaded(cube);
			return cube;
		}

		void unloadCube(CubePos pos) {
			cubes.remove(pos);
			engine.onCubeUnloaded(pos);
		}

		void setBlock(BigBlockPos pos, String state) {
			CubeData<String, String> cube = cubes.get(pos.toCubePos());
			String old = cube.setBlock(pos.localX(), pos.localY(), pos.localZ(), state);
			engine.onBlockChanged(pos, old, state);
		}

		@Override
		public CubeData<String, String> getLoadedCube(CubePos pos) {
			return cubes.get(pos);
		}
	}

	@Test
	void blockLightPropagatesAcrossCubeBoundariesAtExtremeCoordinatesAndClearsCleanly() {
		BigInteger huge = BigInteger.TEN.pow(100);
		CubePos baseCube = CubePos.of(huge, huge.negate(), huge);
		TestWorld world = new TestWorld(SkyOcclusionProvider.flatSurface(BigInteger.ZERO));

		// Load a 2x2x2 block of cubes around the boundary corner.
		for (int dx = 0; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				for (int dz = 0; dz <= 1; dz++) {
					world.loadAirCube(baseCube.offset(dx, dy, dz));
				}
			}
		}
		world.engine.flushAll();

		// Place glowstone right at the (15, 15, 15) corner of baseCube so light must cross X, Y, and Z cube seams.
		BigBlockPos source = baseCube.blockAt(15, 15, 15);
		world.setBlock(source, "glowstone");
		world.engine.flushAll();

		assertEquals(15, world.engine.getBlockLight(source));
		assertEquals(14, world.engine.getBlockLight(source.east()));
		assertEquals(14, world.engine.getBlockLight(source.above()));
		assertEquals(14, world.engine.getBlockLight(source.south()));
		assertEquals(12, world.engine.getBlockLight(source.offset(1, 1, 1)));
		assertEquals(5, world.engine.getBlockLight(source.offset(10, 0, 0)));
		assertEquals(0, world.engine.getBlockLight(source.offset(15, 0, 0)));

		// Break the glowstone and confirm zero ghost light remains across any of the 8 cubes.
		world.setBlock(source, "air");
		world.engine.flushAll();

		for (CubeData<String, String> cube : world.cubes.values()) {
			for (int i = 0; i < 4096; i++) {
				assertEquals(0, cube.blockLightStorage().get(i), "Ghost block light found in " + cube.pos());
			}
		}
	}

	@Test
	void breakingStrongEmitterPreservesOverlappedWeakerEmitter() {
		TestWorld world = new TestWorld(SkyOcclusionProvider.flatSurface(100));
		world.loadAirCube(CubePos.ZERO);
		world.engine.flushAll();

		BigBlockPos strong = BigBlockPos.of(5, 5, 5);
		BigBlockPos weakTransparent = BigBlockPos.of(7, 5, 5);

		world.setBlock(strong, "glowstone");          // 15 (opaque)
		world.setBlock(weakTransparent, "dim_torch"); // 10 (transparent -> overwhelmed to 13 at distance 2)
		world.engine.flushAll();

		assertEquals(15, world.engine.getBlockLight(strong));
		assertEquals(14, world.engine.getBlockLight(BigBlockPos.of(6, 5, 5)));
		assertEquals(13, world.engine.getBlockLight(weakTransparent));

		// Break the stronger emitter; the weaker emitter must immediately re-seed its 10-level field.
		world.setBlock(strong, "air");
		world.engine.flushAll();

		assertEquals(10, world.engine.getBlockLight(weakTransparent));
		assertEquals(9, world.engine.getBlockLight(BigBlockPos.of(6, 5, 5)));
		assertEquals(8, world.engine.getBlockLight(strong));
		assertEquals(7, world.engine.getBlockLight(BigBlockPos.of(4, 5, 5)));

		// Also verify opaque weaker emitter keeps its own emission (10) while strong light passes around it.
		world.setBlock(weakTransparent, "dim_lamp");
		world.setBlock(strong, "glowstone");
		world.engine.flushAll();
		assertEquals(10, world.engine.getBlockLight(weakTransparent));
		assertEquals(14, world.engine.getBlockLight(BigBlockPos.of(6, 5, 5)));

		world.setBlock(strong, "air");
		world.engine.flushAll();
		assertEquals(10, world.engine.getBlockLight(weakTransparent));
		assertEquals(9, world.engine.getBlockLight(BigBlockPos.of(6, 5, 5)));
		assertEquals(8, world.engine.getBlockLight(strong));
	}

	@Test
	void translucentFilterAndOpaqueWallAttenuateProperly() {
		TestWorld world = new TestWorld(SkyOcclusionProvider.flatSurface(100));
		world.loadAirCube(CubePos.ZERO);
		world.engine.flushAll();

		world.setBlock(BigBlockPos.of(4, 5, 5), "torch"); // 14
		world.setBlock(BigBlockPos.of(5, 5, 5), "water"); // opacity 2 -> 14 - 2 = 12
		world.setBlock(BigBlockPos.of(3, 5, 5), "stone"); // opacity 15 -> 0
		world.engine.flushAll();

		assertEquals(14, world.engine.getBlockLight(BigBlockPos.of(4, 5, 5)));
		assertEquals(12, world.engine.getBlockLight(BigBlockPos.of(5, 5, 5)));
		assertEquals(0, world.engine.getBlockLight(BigBlockPos.of(3, 5, 5)));
		// Light bends around the 1x1 stone block at (3,5,5) to reach (2,5,5) in 4 steps -> 14 - 4 = 10.
		assertEquals(10, world.engine.getBlockLight(BigBlockPos.of(2, 5, 5)));
	}

	@Test
	void deferredBoundaryQueueReconcilesBothAdditionAndRemovalAcrossUnloadReload() {
		TestWorld world = new TestWorld(SkyOcclusionProvider.flatSurface(100));
		world.loadAirCube(CubePos.of(0, 0, 0));
		world.engine.flushAll();

		// Torch placed on east boundary while cube (1, 0, 0) is unloaded.
		BigBlockPos torchPos = BigBlockPos.of(15, 8, 8);
		world.setBlock(torchPos, "torch");
		world.engine.flushAll();
		assertTrue(world.engine.pendingDeferredCubeCount() >= 1);

		// Load east neighbor; light pours across boundary seamlessly.
		CubeData<String, String> eastCube = world.loadAirCube(CubePos.of(1, 0, 0));
		world.engine.flushAll();
		assertEquals(13, world.engine.getBlockLight(BigBlockPos.of(16, 8, 8)));
		assertEquals(12, world.engine.getBlockLight(BigBlockPos.of(17, 8, 8)));

		// Unload east cube (retaining its saved light in eastCube), break torch in west cube, then reload eastCube!
		world.unloadCube(CubePos.of(1, 0, 0));
		world.setBlock(torchPos, "air");
		world.engine.flushAll();
		assertTrue(world.engine.pendingDeferredCubeCount() >= 1);

		world.cubes.put(eastCube.pos(), eastCube);
		world.engine.onCubeLoaded(eastCube);
		world.engine.flushAll();

		assertEquals(0, world.engine.getBlockLight(BigBlockPos.of(16, 8, 8)));
		assertEquals(0, world.engine.getBlockLight(BigBlockPos.of(17, 8, 8)));
	}
}
