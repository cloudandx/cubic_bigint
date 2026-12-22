package org.cloudandx.cubic_bigint.light;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.Optional;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.junit.jupiter.api.Test;

class ColumnOpacityIndexTest {
	private static final BlockLightProperties<String> PROPS = new BlockLightProperties<>() {
		@Override
		public int emission(String state) {
			return 0;
		}

		@Override
		public int opacity(String state) {
			return "air".equals(state) ? 0 : 15;
		}
	};

	@Test
	void unvisitedColumnsRespectBaselineAtExtremeYCoordinates() {
		ColumnOpacityIndex index = new ColumnOpacityIndex(SkyOcclusionProvider.flatSurface(64));
		BigInteger huge = BigInteger.TEN.pow(100);

		assertEquals(Optional.of(BigInteger.valueOf(64)), index.effectiveHighestOccluderY(huge, huge.negate()));
		assertFalse(index.isExposedToSky(BigBlockPos.of(huge, huge.negate(), huge)));
		assertFalse(index.isExposedToSky(BigBlockPos.of(huge, BigInteger.valueOf(64), huge)));
		assertTrue(index.isExposedToSky(BigBlockPos.of(huge, BigInteger.valueOf(65), huge)));
		assertTrue(index.isExposedToSky(BigBlockPos.of(huge, huge, huge)));
	}

	@Test
	void highAltitudeRoofRaisesCeilingAndCleansUpMemoryWhenRemoved() {
		ColumnOpacityIndex index = new ColumnOpacityIndex(SkyOcclusionProvider.flatSurface(64));
		BigInteger x = BigInteger.TEN.pow(80);
		BigInteger z = BigInteger.TEN.pow(80).negate();
		BigInteger roofY = BigInteger.TEN.pow(80);
		BigBlockPos roofPos = BigBlockPos.of(x, roofY, z);

		ColumnOpacityIndex.OccluderChange placed = index.updateBlock(roofPos, true);
		assertTrue(placed.changed());
		assertEquals(Optional.of(BigInteger.valueOf(64)), placed.previousTop());
		assertEquals(Optional.of(roofY), placed.currentTop());
		assertFalse(index.isExposedToSky(roofPos.below()));
		assertTrue(index.isExposedToSky(roofPos.above()));
		assertEquals(1, index.trackedColumnCount());

		ColumnOpacityIndex.OccluderChange broken = index.updateBlock(roofPos, false);
		assertTrue(broken.changed());
		assertEquals(Optional.of(roofY), broken.previousTop());
		assertEquals(Optional.of(BigInteger.valueOf(64)), broken.currentTop());
		assertEquals(0, index.trackedColumnCount());
	}

	@Test
	void diggingThroughObservedSurfaceDropsCeilingToCaveFloor() {
		ColumnOpacityIndex index = new ColumnOpacityIndex(SkyOcclusionProvider.flatSurface(64));

		CubeData<String, String> surfaceCube = new CubeData<>(CubePos.of(0, 4, 0), "air", "plains");
		surfaceCube.setBlock(5, 0, 5, "stone"); // y = 64

		CubeData<String, String> caveCube = new CubeData<>(CubePos.of(0, 3, 0), "air", "plains");
		caveCube.setBlock(5, 1, 5, "stone"); // y = 49 (cave floor); y = 50..63 is air

		index.registerCube(surfaceCube, PROPS);
		index.registerCube(caveCube, PROPS);
		assertEquals(Optional.of(BigInteger.valueOf(64)), index.effectiveHighestOccluderY(BigInteger.valueOf(5), BigInteger.valueOf(5)));

		// Mine the surface block at y = 64; cave floor at y = 49 becomes the new highest occluder.
		ColumnOpacityIndex.OccluderChange dug = index.updateBlock(BigBlockPos.of(5, 64, 5), false);
		assertTrue(dug.changed());
		assertEquals(Optional.of(BigInteger.valueOf(49)), dug.currentTop());
		assertTrue(index.isExposedToSky(BigBlockPos.of(5, 50, 5)));
		assertFalse(index.isExposedToSky(BigBlockPos.of(5, 49, 5)));
	}

	@Test
	void openVoidHasNoBaselineOccluderUntilBlockPlaced() {
		ColumnOpacityIndex index = new ColumnOpacityIndex(SkyOcclusionProvider.openVoid());
		BigBlockPos pos = BigBlockPos.of(0, -500, 0);
		assertTrue(index.isExposedToSky(pos));

		index.updateBlock(pos, true);
		assertFalse(index.isExposedToSky(pos));
		assertFalse(index.isExposedToSky(pos.below()));
		assertTrue(index.isExposedToSky(pos.above()));

		index.updateBlock(pos, false);
		assertTrue(index.isExposedToSky(pos.below()));
		assertEquals(0, index.trackedColumnCount());
	}
}
