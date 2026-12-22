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

class CubicLightEngineSkyLightTest {
	private static final BlockLightProperties<String> PROPS = new BlockLightProperties<>() {
		@Override
		public int emission(String state) {
			return "torch".equals(state) ? 14 : 0;
		}

		@Override
		public int opacity(String state) {
			return switch (state) {
				case "air", "torch" -> 0;
				case "water" -> 1;
				case "stone" -> 15;
				default -> 0;
			};
		}
	};

	private static final class SkyWorld implements CubeLightAccess<String, String> {
		final Map<CubePos, CubeData<String, String>> cubes = new HashMap<>();
		final CubicLightEngine<String, String> engine;

		SkyWorld(SkyOcclusionProvider provider) {
			this.engine = new CubicLightEngine<>(this, PROPS, provider);
		}

		CubeData<String, String> loadCube(CubeData<String, String> cube) {
			cubes.put(cube.pos(), cube);
			engine.onCubeLoaded(cube);
			return cube;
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
	void deepUndergroundStartsPitchDarkAndHighSkyStartsFullBright() {
		SkyWorld world = new SkyWorld(SkyOcclusionProvider.flatSurface(64));
		BigInteger far = BigInteger.TEN.pow(50);

		CubeData<String, String> deepCave = new CubeData<>(CubePos.of(far, far.negate(), far), "air", "deep_dark");
		CubeData<String, String> highSky = new CubeData<>(CubePos.of(far, far, far), "air", "plains");

		world.loadCube(deepCave);
		world.loadCube(highSky);
		world.engine.flushAll();

		assertTrue(deepCave.skyLightStorage().isUniform());
		assertEquals(0, deepCave.skyLightStorage().uniformValue());
		assertEquals(0, world.engine.getSkyLight(deepCave.pos().blockAt(8, 8, 8)));

		assertTrue(highSky.skyLightStorage().isUniform());
		assertEquals(15, highSky.skyLightStorage().uniformValue());
		assertEquals(15, world.engine.getSkyLight(highSky.pos().blockAt(8, 8, 8)));
	}

	@Test
	void waterUnderOpenSkyAttenuatesSkylightSmoothly() {
		SkyWorld world = new SkyWorld(SkyOcclusionProvider.flatSurface(10));
		CubeData<String, String> cube = new CubeData<>(CubePos.of(0, 0, 0), "air", "ocean");
		// Fill column (5, y, 5) with water for y = 0..10.
		for (int y = 0; y <= 10; y++) {
			cube.setBlock(5, y, 5, "water");
		}
		// Surround with stone at y = 0..10 so side air cannot leak sideways into the water column.
		for (int x = 4; x <= 6; x++) {
			for (int z = 4; z <= 6; z++) {
				if (x == 5 && z == 5) {
					continue;
				}
				for (int y = 0; y <= 10; y++) {
					cube.setBlock(x, y, z, "stone");
				}
			}
		}

		world.loadCube(cube);
		world.engine.flushAll();

		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(5, 11, 5)));
		assertEquals(14, world.engine.getSkyLight(BigBlockPos.of(5, 10, 5)));
		assertEquals(13, world.engine.getSkyLight(BigBlockPos.of(5, 9, 5)));
		assertEquals(9, world.engine.getSkyLight(BigBlockPos.of(5, 5, 5)));
		assertEquals(4, world.engine.getSkyLight(BigBlockPos.of(5, 0, 5)));
	}

	@Test
	void highFloatingRoofCastsDarkShadowAcrossUnloadedVerticalGapAndClearsOnRemoval() {
		SkyWorld world = new SkyWorld(SkyOcclusionProvider.openVoid());

		// Load 3x3 ground cubes at cy = 0 (Y = 0..15) and 3x3 high sky cubes at cy = 10 (Y = 160..175).
		// Cubes cy = 1..9 in between are intentionally NOT loaded!
		for (int cx = -1; cx <= 1; cx++) {
			for (int cz = -1; cz <= 1; cz++) {
				world.loadCube(new CubeData<>(CubePos.of(cx, 0, cz), "air", "plains"));
				world.loadCube(new CubeData<>(CubePos.of(cx, 10, cz), "air", "plains"));
			}
		}
		world.engine.flushAll();

		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 8, 8)));

		// Build a 35x35 opaque roof at Y = 165 centered around (8, 165, 8) -> spans X in [-9..25], Z in [-9..25].
		for (int x = -9; x <= 25; x++) {
			for (int z = -9; z <= 25; z++) {
				world.setBlock(BigBlockPos.of(x, 165, z), "stone");
			}
		}
		world.engine.flushAll();

		// Above the roof stays full bright; directly below the wide roof center (both at Y=164 and ground Y=8) is pitch dark!
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 166, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(8, 164, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(8, 8, 8)));
		// Just inside the roof perimeter receives horizontal skylight falloff (14).
		assertEquals(14, world.engine.getSkyLight(BigBlockPos.of(25, 8, 8)));
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(26, 8, 8)));

		// Punch a 1x1 skylight hole in the center of the roof at (8, 165, 8).
		world.setBlock(BigBlockPos.of(8, 165, 8), "air");
		world.engine.flushAll();

		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 164, 8)));
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 8, 8)));
		assertEquals(14, world.engine.getSkyLight(BigBlockPos.of(9, 8, 8)));

		// Remove the rest of the roof and confirm full sky light restores everywhere.
		for (int x = -9; x <= 25; x++) {
			for (int z = -9; z <= 25; z++) {
				if (x == 8 && z == 8) {
					continue;
				}
				world.setBlock(BigBlockPos.of(x, 165, z), "air");
			}
		}
		world.engine.flushAll();

		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 8, 8)));
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(0, 8, 0)));
	}

	@Test
	void diggingShaftIntoEnclosedCaveBringsSunlightAndResealingRestoresDarkness() {
		SkyWorld world = new SkyWorld(SkyOcclusionProvider.flatSurface(64));

		// Surface cube cy = 4 (Y = 64..79): solid stone lid at Y = 64, open air above (65..79).
		CubeData<String, String> surfaceCube = new CubeData<>(CubePos.of(0, 4, 0), "air", "plains");
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				surfaceCube.setBlock(x, 0, z, "stone");
			}
		}

		// Underground cube cy = 3 (Y = 48..63): hollow cave at Y = 50..62, solid stone ceiling at 63 and floor at 49.
		CubeData<String, String> caveCube = new CubeData<>(CubePos.of(0, 3, 0), "air", "plains");
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				caveCube.setBlock(x, 15, z, "stone"); // Y = 63
				caveCube.setBlock(x, 1, z, "stone");  // Y = 49
				caveCube.setBlock(x, 0, z, "stone");  // Y = 48
			}
		}

		world.loadCube(surfaceCube);
		world.loadCube(caveCube);
		world.engine.flushAll();

		// Cave starts completely dark while surface stays bright.
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 65, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(8, 55, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(10, 55, 8)));

		// Dig a 1x1 vertical shaft through Y = 64 and Y = 63 at (8, *, 8).
		world.setBlock(BigBlockPos.of(8, 64, 8), "air");
		world.setBlock(BigBlockPos.of(8, 63, 8), "air");

		// Verify budgeted incremental stepping converges identically to flushAll.
		int steps = 0;
		while (world.engine.hasPendingWork()) {
			steps += world.engine.runUpdates(16);
		}
		assertTrue(steps > 0);

		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 63, 8)));
		assertEquals(15, world.engine.getSkyLight(BigBlockPos.of(8, 50, 8)));
		assertEquals(14, world.engine.getSkyLight(BigBlockPos.of(9, 55, 8)));
		assertEquals(13, world.engine.getSkyLight(BigBlockPos.of(10, 55, 8)));

		// Reseal the shaft at Y = 64 -> cave returns to complete darkness (0).
		world.setBlock(BigBlockPos.of(8, 64, 8), "stone");
		world.engine.flushAll();

		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(8, 63, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(8, 50, 8)));
		assertEquals(0, world.engine.getSkyLight(BigBlockPos.of(10, 55, 8)));
	}
}
