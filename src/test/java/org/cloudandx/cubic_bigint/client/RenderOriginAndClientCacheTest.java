package org.cloudandx.cubic_bigint.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.world.CubeViewDistance;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class RenderOriginAndClientCacheTest {
	@Test
	void cameraRelativeOffsetsRemainExactAndFiniteAt300DigitCoordinates() {
		BigInteger far = BigInteger.TEN.pow(300);
		CubePos cameraCube = CubePos.of(far, far.negate(), far);
		BigBlockPos cubeMin = cameraCube.minBlockPos();
		BigVec3 cameraPos = BigVec3.of(
			new BigDecimal(cubeMin.x()).add(new BigDecimal("8.375")),
			new BigDecimal(cubeMin.y()).add(new BigDecimal("1.62")),
			new BigDecimal(cubeMin.z()).add(new BigDecimal("4.125"))
		);

		RenderOriginAnchor anchor = new RenderOriginAnchor(cameraPos);
		assertEquals(cameraCube, anchor.cameraCube());

		Vector3f cubeOffset = anchor.cubeRenderOffset(cameraCube);
		assertTrue(RenderOriginAnchor.isFinite(cubeOffset));
		assertEquals(-8.375f, cubeOffset.x, 1e-5f);
		assertEquals(-1.62f, cubeOffset.y, 1e-5f);
		assertEquals(-4.125f, cubeOffset.z, 1e-5f);

		BigVec3 nearbyEntity = cameraPos.add(new BigDecimal("2.5"), new BigDecimal("-0.5"), new BigDecimal("7.25"));
		Vector3f entityOffset = anchor.pointRenderOffset(nearbyEntity);
		assertEquals(2.5f, entityOffset.x, 1e-5f);
		assertEquals(-0.5f, entityOffset.y, 1e-5f);
		assertEquals(7.25f, entityOffset.z, 1e-5f);

		AABB relativeBox = anchor.boundingBoxRenderOffset(BigAABB.unitCube(cubeMin));
		assertEquals(-8.375, relativeBox.minX, 1e-9);
		assertEquals(-7.375, relativeBox.maxX, 1e-9);
	}

	@Test
	void clientCubeCacheInvalidatesAdjacentBoundaryMeshesAndSortsVisibleCubesNearestFirst() {
		BigInteger far = BigInteger.TEN.pow(120);
		CubePos centerPos = CubePos.of(far, far.negate(), far);
		CubePos westPos = centerPos.relative(Direction.WEST);
		CubePos upPos = centerPos.relative(Direction.UP);
		CubePos farAwayPos = centerPos.offset(10, 0, 0);

		ClientCubeCache<String, String> cache = new ClientCubeCache<>();
		cache.updateCamera(centerPos.blockAt(8, 8, 8).toCenterVec());

		CubeData<String, String> centerCube = new CubeData<>(centerPos, "air", "plains");
		centerCube.setBlock(8, 8, 8, "stone");
		CubeData<String, String> westCube = new CubeData<>(westPos, "air", "plains");
		westCube.setBlock(15, 8, 8, "stone");
		CubeData<String, String> upCube = new CubeData<>(upPos, "air", "plains"); // remains empty air
		CubeData<String, String> farCube = new CubeData<>(farAwayPos, "air", "plains");
		farCube.setBlock(0, 0, 0, "stone");

		cache.putCube(centerCube);
		cache.putCube(westCube);
		cache.putCube(upCube);
		cache.putCube(farCube);

		// Drain initial dirty meshes nearest-first.
		List<CubePos> initialBatch = cache.drainDirtyMeshes(10);
		assertEquals(4, initialBatch.size());
		assertEquals(centerPos, initialBatch.getFirst());
		assertEquals(farAwayPos, initialBatch.getLast());
		assertEquals(0, cache.dirtyMeshCount());

		// Interior edit marks ONLY centerCube dirty.
		assertTrue(cache.setBlock(centerPos.blockAt(5, 5, 5), "dirt"));
		assertTrue(cache.isMeshDirty(centerPos));
		assertFalse(cache.isMeshDirty(westPos));
		assertFalse(cache.isMeshDirty(upPos));
		cache.drainDirtyMeshes(10);

		// Boundary corner edit at (0, 15, 8) marks centerCube + loaded WEST and UP neighbors dirty!
		assertTrue(cache.setBlock(centerPos.blockAt(0, 15, 8), "stone"));
		assertTrue(cache.isMeshDirty(centerPos));
		assertTrue(cache.isMeshDirty(westPos));
		assertTrue(cache.isMeshDirty(upPos));
		assertFalse(cache.isMeshDirty(farAwayPos));

		// Visible cubes within radius (2, 2): excludes empty upCube and out-of-range farCube.
		List<ClientCubeCache.RenderCubeEntry<String, String>> visible = cache.collectVisibleCubes(new CubeViewDistance(2, 2));
		assertEquals(2, visible.size());
		assertEquals(centerPos, visible.get(0).cube().pos());
		assertEquals(westPos, visible.get(1).cube().pos());
		assertTrue(RenderOriginAnchor.isFinite(visible.get(0).cameraRelativeOffset()));
		assertTrue(RenderOriginAnchor.isFinite(visible.get(1).cameraRelativeOffset()));
	}
}
