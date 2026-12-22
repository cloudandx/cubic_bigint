package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class CubePosAndBlockPosTest {
	@Test
	void blockAndCubeConversionsMatchAtNegativeAndExtremeCoordinates() {
		BigInteger hugeX = BigInteger.TEN.pow(120).add(BigInteger.valueOf(13));
		BigInteger hugeY = BigInteger.TEN.pow(120).negate().subtract(BigInteger.valueOf(1));
		BigInteger hugeZ = BigInteger.TEN.pow(300);

		BigBlockPos pos = BigBlockPos.of(hugeX, hugeY, hugeZ);
		CubePos cube = pos.toCubePos();
		BigBlockPos reconstructed = cube.blockAt(pos.localX(), pos.localY(), pos.localZ());
		assertEquals(pos, reconstructed);
		assertEquals(cube.minBlockPos().offset(15, 15, 15), cube.maxBlockPos());

		BigBlockPos negCorner = BigBlockPos.of(-1, -16, -17);
		assertEquals(CubePos.of(-1, -1, -2), negCorner.toCubePos());
		assertEquals(15, negCorner.localX());
		assertEquals(0, negCorner.localY());
		assertEquals(15, negCorner.localZ());
	}

	@Test
	void directionalOffsetsAndExactDistancesWorkAtArbitraryScale() {
		BigInteger base = BigInteger.TEN.pow(80);
		BigBlockPos start = BigBlockPos.of(base, base.negate(), BigInteger.ZERO);

		assertEquals(start.offset(0, 1, 0), start.above());
		assertEquals(start.offset(0, -1, 0), start.below());
		assertEquals(start.offset(0, 0, -1), start.north());
		assertEquals(start.offset(0, 0, 1), start.south());
		assertEquals(start.offset(-1, 0, 0), start.west());
		assertEquals(start.offset(1, 0, 0), start.east());

		BigBlockPos shifted = start.relative(Direction.EAST, 3).relative(Direction.UP, 4);
		assertEquals(BigInteger.valueOf(7), start.manhattanDistance(shifted));
		assertEquals(BigInteger.valueOf(4), start.chebyshevDistance(shifted));
		assertEquals(BigInteger.valueOf(25), start.distanceSquared(shifted));

		CubePos c1 = CubePos.of(base, BigInteger.ZERO, BigInteger.ZERO);
		CubePos c2 = c1.relative(Direction.SOUTH, 5).relative(Direction.DOWN, 2);
		assertEquals(BigInteger.valueOf(5), c1.chebyshevDistance(c2));
		assertEquals(BigInteger.valueOf(7), c1.manhattanDistance(c2));
		assertEquals(BigInteger.valueOf(29), c1.distanceSquared(c2));
	}

	@Test
	void vanillaConversionChecksBoundsAndSupportsRelativeOrigin() {
		BigInteger huge = BigInteger.TEN.pow(50);
		BigBlockPos origin = BigBlockPos.of(huge, huge.negate(), huge);
		BigBlockPos neighbor = origin.offset(12, -4, 7);

		assertThrows(ArithmeticException.class, origin::toVanillaExact);
		assertEquals(new BlockPos(12, -4, 7), neighbor.toRelativeVanilla(origin));

		BigBlockPos local = BigBlockPos.of(-123, 64, 999);
		assertEquals(new BlockPos(-123, 64, 999), local.toVanillaExact());
		assertEquals(local, BigBlockPos.fromVanilla(local.toVanillaExact()));
	}

	@Test
	void hashDistributionAvoidsTrivialGridCollisions() {
		BigInteger base = BigInteger.TEN.pow(60);
		Set<Integer> hashes = new HashSet<>();
		for (int x = 0; x < 10; x++) {
			for (int y = 0; y < 10; y++) {
				for (int z = 0; z < 10; z++) {
					hashes.add(CubePos.of(base, base, base).offset(x, y, z).hashCode());
				}
			}
		}
		assertTrue(hashes.size() > 990, "Expected near-unique hashes across 1000 adjacent cubes, got " + hashes.size());
	}
}
