package org.cloudandx.cubic_bigint.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.junit.jupiter.api.Test;

class BigRaycastTest {
	@Test
	void axisAlignedAndDiagonalRaycastsHitExactVoxelAndFaceAt10ToThe100() {
		BigInteger far = BigInteger.TEN.pow(100);
		BigBlockPos originBlock = BigBlockPos.of(far, far.negate(), far);
		BigVec3 eye = originBlock.toCenterVec();

		// Look due east (+X) toward block 4 blocks away.
		BigBlockPos eastTarget = originBlock.offset(4, 0, 0);
		BigRaycast.HitResult eastHit = BigRaycast.cast(
			eye,
			BigVec3.of(1.0, 0.0, 0.0),
			new BigDecimal("6"),
			eastTarget::equals
		).orElseThrow();

		assertEquals(eastTarget, eastHit.blockPos());
		assertEquals(Direction.WEST, eastHit.hitFace());
		assertEquals(0, new BigDecimal("3.5").compareTo(eastHit.distance()));
		assertEquals(new BigDecimal(eastTarget.x()), eastHit.hitPoint().x());

		// Diagonal ray along (-1, -1, 0) hitting a floor block below-west.
		BigBlockPos diagTarget = originBlock.offset(-2, -2, 0);
		Optional<BigRaycast.HitResult> diagHit = BigRaycast.cast(
			eye,
			BigVec3.of(-1.0, -1.0, 0.0),
			new BigDecimal("5"),
			diagTarget::equals
		);
		assertTrue(diagHit.isPresent());
		assertEquals(diagTarget, diagHit.get().blockPos());
		assertTrue(diagHit.get().hitFace() == Direction.EAST || diagHit.get().hitFace() == Direction.UP);
	}

	@Test
	void raycastHonorsMaxDistanceAndStartingInsideTarget() {
		BigInteger far = BigInteger.TEN.pow(80);
		BigBlockPos start = BigBlockPos.of(far, BigInteger.ZERO, far);
		BigBlockPos farTarget = start.offset(0, 10, 0);

		Optional<BigRaycast.HitResult> missed = BigRaycast.cast(
			start.toCenterVec(),
			BigVec3.of(0.0, 1.0, 0.0),
			new BigDecimal("5"),
			farTarget::equals
		);
		assertTrue(missed.isEmpty());

		BigRaycast.HitResult inside = BigRaycast.cast(
			start.toCenterVec(),
			BigVec3.of(0.0, 0.0, 1.0),
			new BigDecimal("5"),
			start::equals
		).orElseThrow();
		assertEquals(start, inside.blockPos());
		assertEquals(BigDecimal.ZERO, inside.distance());
		assertEquals(Direction.NORTH, inside.hitFace());
	}
}
