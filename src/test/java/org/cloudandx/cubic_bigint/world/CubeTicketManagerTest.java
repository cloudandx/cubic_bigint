package org.cloudandx.cubic_bigint.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.cloudandx.cubic_bigint.coord.CubePos;
import org.junit.jupiter.api.Test;

class CubeTicketManagerTest {
	@Test
	void viewDistanceOrdersNearestCubesFirst() {
		CubeViewDistance dist = new CubeViewDistance(2, 1);
		assertEquals(5 * 5 * 3, dist.volume());

		List<CubePos> ordered = dist.orderedCubes(CubePos.ZERO);
		assertEquals(dist.volume(), ordered.size());
		assertEquals(CubePos.ZERO, ordered.getFirst());

		BigInteger prevDistSq = BigInteger.ZERO;
		for (CubePos pos : ordered) {
			BigInteger dSq = pos.distanceSquared(CubePos.ZERO);
			assertTrue(dSq.compareTo(prevDistSq) >= 0);
			prevDistSq = dSq;
		}
	}

	@Test
	void overlappingAnchorsRefCountSharedCubesAndHandleExtremeTeleports() {
		CubeTicketManager manager = new CubeTicketManager();
		UUID playerA = UUID.randomUUID();
		UUID playerB = UUID.randomUUID();
		CubeViewDistance radius1 = new CubeViewDistance(1, 1); // 27 cubes

		CubeTicketManager.TicketDiff diffA = manager.updateTicket(playerA, CubePos.ZERO, radius1);
		assertEquals(27, diffA.added().size());
		assertTrue(diffA.removed().isEmpty());
		assertEquals(27, manager.requiredCubeCount());

		// Second player at identical center adds zero new cubes because all 27 are already required.
		CubeTicketManager.TicketDiff diffB = manager.updateTicket(playerB, CubePos.ZERO, radius1);
		assertTrue(diffB.isEmpty());
		assertEquals(27, manager.requiredCubeCount());

		// Teleport Player A to 10^100: zero cubes around origin should unload because Player B still holds them!
		BigInteger far = BigInteger.TEN.pow(100);
		CubePos farCenter = CubePos.of(far, far.negate(), far);
		CubeTicketManager.TicketDiff teleportA = manager.updateTicket(playerA, farCenter, radius1);
		assertEquals(27, teleportA.added().size());
		assertTrue(teleportA.removed().isEmpty());
		assertEquals(54, manager.requiredCubeCount());
		assertTrue(manager.isRequired(CubePos.ZERO));
		assertTrue(manager.isRequired(farCenter));

		// Removing Player B releases the 27 origin cubes while keeping Player A's 27 far cubes.
		Set<CubePos> removedB = manager.removeTicket(playerB);
		assertEquals(27, removedB.size());
		assertFalse(manager.isRequired(CubePos.ZERO));
		assertTrue(manager.isRequired(farCenter));
		assertEquals(27, manager.requiredCubeCount());
	}
}
