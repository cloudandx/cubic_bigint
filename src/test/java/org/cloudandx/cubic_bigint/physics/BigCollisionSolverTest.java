package org.cloudandx.cubic_bigint.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Set;

import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.junit.jupiter.api.Test;

class BigCollisionSolverTest {
	@Test
	void floorLandingAndWallSlidingAreExactAt10ToThe100() {
		BigInteger far = BigInteger.TEN.pow(100);
		BigBlockPos floorPos = BigBlockPos.of(far, far.negate(), far);
		BigBlockPos wallPos = floorPos.offset(1, 1, 0);
		Set<BigBlockPos> solids = Set.of(floorPos, floorPos.east(), wallPos);
		BigBlockCollider collider = solids::contains;

		// Player box 0.6 x 1.8 x 0.6 hovering 0.25 blocks above floorPos top (y = -10^100 + 1).
		BigVec3 startBottom = BigVec3.of(
			new BigDecimal(far).add(new BigDecimal("0.5")),
			new BigDecimal(far.negate()).add(new BigDecimal("1.25")),
			new BigDecimal(far).add(new BigDecimal("0.5"))
		);
		BigAABB playerBox = new BigAABB(
			startBottom.x().subtract(new BigDecimal("0.3")),
			startBottom.y(),
			startBottom.z().subtract(new BigDecimal("0.3")),
			startBottom.x().add(new BigDecimal("0.3")),
			startBottom.y().add(new BigDecimal("1.8")),
			startBottom.z().add(new BigDecimal("0.3"))
		);

		// Fall -1.0 blocks vertically while moving +0.5 east into wallPos and +0.4 south freely.
		BigVec3 desired = BigVec3.of(new BigDecimal("0.5"), new BigDecimal("-1.0"), new BigDecimal("0.4"));
		BigCollisionSolver.CollisionResult result = BigCollisionSolver.resolveMovement(playerBox, desired, collider);

		assertTrue(result.collidedY());
		assertTrue(result.onGround());
		assertTrue(result.collidedX());
		assertFalse(result.collidedZ());
		assertTrue(result.horizontalCollision());

		// Landed flush at floor top (-10^100 + 1), stopped flush at wall west face (10^100 + 1), moved full +0.4 on Z.
		assertEquals(new BigDecimal("-0.25"), result.resolvedDelta().y());
		assertEquals(new BigDecimal("0.2"), result.resolvedDelta().x());
		assertEquals(new BigDecimal("0.4"), result.resolvedDelta().z());
		assertEquals(new BigDecimal(far.negate().add(BigInteger.ONE)), result.finalBox().minY());
		assertEquals(new BigDecimal(far.add(BigInteger.ONE)), result.finalBox().maxX());
	}

	@Test
	void customPartialHeightSlabCollisionStopsAtHalfBlock() {
		BigInteger far = BigInteger.TEN.pow(60);
		BigBlockPos slabPos = BigBlockPos.of(far, BigInteger.ZERO, far);
		BigBlockCollider slabCollider = new BigBlockCollider() {
			@Override
			public boolean isSolidBlock(BigBlockPos pos) {
				return pos.equals(slabPos);
			}

			@Override
			public List<BigAABB> collisionBoxes(BigBlockPos pos) {
				if (!pos.equals(slabPos)) {
					return List.of();
				}
				BigDecimal x0 = new BigDecimal(pos.x());
				BigDecimal z0 = new BigDecimal(pos.z());
				return List.of(new BigAABB(
					x0, BigDecimal.ZERO, z0,
					x0.add(BigDecimal.ONE), new BigDecimal("0.5"), z0.add(BigDecimal.ONE)
				));
			}
		};

		BigAABB box = new BigAABB(
			new BigDecimal(far).add(new BigDecimal("0.2")),
			new BigDecimal("1.0"),
			new BigDecimal(far).add(new BigDecimal("0.2")),
			new BigDecimal(far).add(new BigDecimal("0.8")),
			new BigDecimal("2.0"),
			new BigDecimal(far).add(new BigDecimal("0.8"))
		);

		BigCollisionSolver.CollisionResult result = BigCollisionSolver.resolveMovement(
			box,
			BigVec3.of(0.0, -1.0, 0.0),
			slabCollider
		);

		assertTrue(result.onGround());
		assertEquals(new BigDecimal("-0.5"), result.resolvedDelta().y());
		assertEquals(new BigDecimal("0.5"), result.finalBox().minY());
	}

	@Test
	void excessiveSingleTickSweepThrowsInsteadOfHanging() {
		BigAABB box = BigAABB.unitCube(BigBlockPos.ZERO);
		assertThrows(
			IllegalArgumentException.class,
			() -> BigCollisionSolver.resolveMovement(box, BigVec3.of(500.0, 0.0, 0.0), pos -> false)
		);
	}
}
