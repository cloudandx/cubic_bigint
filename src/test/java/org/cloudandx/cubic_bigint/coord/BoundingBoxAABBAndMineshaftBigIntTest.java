package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.junit.jupiter.api.Test;

class BoundingBoxAABBAndMineshaftBigIntTest {
	@Test
	void mineshaftMidpointDoesNotOverflowAtNegativeTwoBillionCrashCoords() {
		// Exact coordinates from the live crash in chunk local=(-133433239, 7):
		// Vanilla (x0 + x1) / 2 overflowed int to +12,551,836 (chunk 784489).
		int chunkMinX = -133_433_239 << 4; // -2,134,931,824
		int chunkMaxX = chunkMinX + 15;    // -2,134,931,809
		int chunkMinZ = 7 << 4;            // 112
		int chunkMaxZ = chunkMinZ + 15;    // 127

		BigBoundingBox chunkBB = new BigBoundingBox(
			BigInteger.valueOf(chunkMinX),
			BigInteger.valueOf(-64),
			BigInteger.valueOf(chunkMinZ),
			BigInteger.valueOf(chunkMaxX),
			BigInteger.valueOf(319),
			BigInteger.valueOf(chunkMaxZ)
		);
		BigBoundingBox pieceBB = new BigBoundingBox(
			BigInteger.valueOf(chunkMinX + 1),
			BigInteger.valueOf(20),
			BigInteger.valueOf(chunkMinZ + 3),
			BigInteger.valueOf(chunkMaxX + 4),
			BigInteger.valueOf(25),
			BigInteger.valueOf(chunkMinZ + 6)
		);

		// Confirm vanilla 32-bit int midpoint genuinely overflows on these exact bounds.
		int vanillaOverflowMidX = (chunkMinX + chunkMaxX) / 2;
		assertTrue(vanillaOverflowMidX > 0, "Sanity check: 32-bit int sum must overflow positive");
		assertEquals(784_489, vanillaOverflowMidX >> 4);

		Optional<BigBoundingBox> scanOpt = pieceBB.intersectExpandedOneWith(chunkBB);
		assertTrue(scanOpt.isPresent());
		BigBoundingBox scan = scanOpt.get();
		BigBlockPos mid = scan.midpoint();

		assertTrue(mid.x().compareTo(chunkBB.minX()) >= 0 && mid.x().compareTo(chunkBB.maxX()) <= 0);
		assertTrue(mid.y().compareTo(chunkBB.minY()) >= 0 && mid.y().compareTo(chunkBB.maxY()) <= 0);
		assertTrue(mid.z().compareTo(chunkBB.minZ()) >= 0 && mid.z().compareTo(chunkBB.maxZ()) <= 0);
		assertEquals(BigInteger.valueOf(-2_134_931_816L), mid.x());
		assertEquals(BigInteger.valueOf(-133_433_239L), BigMath.floorDiv16(mid.x()));
	}

	@Test
	void bigBoundingBoxHandlesIntMaxBoundariesOrientBoxAndExtremeGoogolCoords() {
		BigInteger intMax = BigInteger.valueOf(Integer.MAX_VALUE);
		BigInteger intMin = BigInteger.valueOf(Integer.MIN_VALUE);

		// orientBox crossing Integer.MAX_VALUE must stay strictly ordered and un-inverted.
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			BigBoundingBox oriented = BigBoundingBox.orientBox(
				intMax,
				BigInteger.valueOf(64),
				intMax,
				0, 0, 0,
				5, 4, 10,
				dir
			);
			assertTrue(oriented.minX().compareTo(oriented.maxX()) <= 0);
			assertTrue(oriented.minY().compareTo(oriented.maxY()) <= 0);
			assertTrue(oriented.minZ().compareTo(oriented.maxZ()) <= 0);
			assertEquals(BigInteger.valueOf(4), oriented.ySpan());
		}

		// Infinite 32-bit box center and spans must never overflow signed int.
		BigBoundingBox infinite = new BigBoundingBox(intMin, intMin, intMin, intMax, intMax, intMax);
		assertEquals(BigInteger.valueOf(4_294_967_296L), infinite.xSpan());
		assertEquals(Integer.MAX_VALUE, infinite.clampedXSpan());
		assertEquals(BigBlockPos.ZERO, infinite.getCenter());

		// toBigAABB at Integer.MAX_VALUE must yield max = 2^31 (not wrapped to -2^31).
		BigBoundingBox edgeBlock = BigBoundingBox.of(new BigBlockPos(intMax, intMax, intMax));
		BigAABB edgeAabb = edgeBlock.toBigAABB();
		assertEquals(0, edgeAabb.minX().compareTo(new BigDecimal(intMax)));
		assertEquals(0, edgeAabb.maxX().compareTo(new BigDecimal(intMax.add(BigInteger.ONE))));
		assertEquals(0, edgeAabb.getXSize().compareTo(BigDecimal.ONE));

		// Arbitrary precision at 10^50.
		BigInteger base = BigInteger.TEN.pow(50);
		BigBoundingBox farBox = new BigBoundingBox(
			base, BigInteger.valueOf(10), base.negate(),
			base.add(BigInteger.valueOf(14)), BigInteger.valueOf(20), base.negate().add(BigInteger.valueOf(8))
		);
		assertFalse(farBox.fitsInIntRange());
		assertEquals(BigInteger.valueOf(15), farBox.xSpan());
		assertEquals(base.add(BigInteger.valueOf(7)), farBox.getCenter().x());
		assertTrue(farBox.isInside(base.add(BigInteger.valueOf(5)), BigInteger.valueOf(15), base.negate().add(BigInteger.valueOf(3))));
		assertFalse(farBox.isInside(base.subtract(BigInteger.ONE), BigInteger.valueOf(15), base.negate()));

		BigBoundingBox shifted = farBox.moved(BigInteger.valueOf(100), BigInteger.ZERO, BigInteger.valueOf(-50));
		assertEquals(base.add(BigInteger.valueOf(100)), shifted.minX());
		assertTrue(farBox.encapsulate(shifted).intersects(shifted));
	}

	@Test
	void bigAABBPreservesSubBlockPrecisionAtExtremeCoordinates() {
		BigDecimal tenTo50 = new BigDecimal(BigInteger.TEN.pow(50));
		BigVec3 center = new BigVec3(tenTo50.add(new BigDecimal("0.5")), new BigDecimal("64.25"), tenTo50.negate());
		BigAABB playerBox = BigAABB.ofSize(center, new BigDecimal("0.6"), new BigDecimal("1.8"), new BigDecimal("0.6"));

		assertEquals(0, playerBox.getXSize().compareTo(new BigDecimal("0.6")));
		assertEquals(0, playerBox.getYSize().compareTo(new BigDecimal("1.8")));
		assertEquals(0, playerBox.getCenter().x().compareTo(center.x()));
		assertTrue(playerBox.contains(center));
		assertTrue(playerBox.intersects(playerBox.move(new BigDecimal("0.3"), BigDecimal.ZERO, BigDecimal.ZERO)));
		assertFalse(playerBox.intersects(playerBox.move(new BigDecimal("0.7"), BigDecimal.ZERO, BigDecimal.ZERO)));
	}

	@Test
	void rebasedOriginSnapsBackToZeroWhenReturningToNativeZone() {
		// Reproduces saved world origin OriginChunk[134217664, 0, 0] (X=2,147,482,624).
		BigOriginAnchor savedRebased = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(134_217_664L),
			BigInteger.ZERO,
			BigInteger.ZERO
		);
		BigVec3 nativeTarget = new BigVec3(
			new BigDecimal("10000.25"),
			new BigDecimal("105.6"),
			new BigDecimal("0.4889")
		);
		assertTrue(savedRebased.shouldRebaseForTarget(nativeTarget),
			"Teleporting from a rebased origin back into native ±65,536 coordinates must rebase to ZERO");
		assertEquals(BigOriginAnchor.ZERO, BigOriginAnchor.forTargetWorldPosition(nativeTarget));

		// Teleporting to Edge Far Lands (X=12,550,802) rebases cleanly to keep float32 rendering crisp.
		BigVec3 farLandsTarget = new BigVec3(
			new BigDecimal("12550802.2506292"),
			new BigDecimal("105.6"),
			new BigDecimal("0.4889")
		);
		assertTrue(savedRebased.shouldRebaseForTarget(farLandsTarget));
		BigOriginAnchor farLandsOrigin = BigOriginAnchor.forTargetWorldPosition(farLandsTarget);
		assertFalse(farLandsOrigin.isZero());
		assertEquals(BigInteger.valueOf(784_416L), farLandsOrigin.originChunkX());
		assertTrue(Math.abs(farLandsOrigin.toLocalVec3(farLandsTarget).x) < 512.0);

		// Nearby teleport within ±32,768 of a rebased anchor outside native zone does not churn.
		BigVec3 nearbyBeyondIntMax = new BigVec3(
			new BigDecimal("2147500000"),
			new BigDecimal("100"),
			BigDecimal.ZERO
		);
		assertFalse(savedRebased.shouldRebaseForTarget(nearbyBeyondIntMax));

		// Jumping > 32,768 away from a rebased anchor triggers a clean rebase.
		BigVec3 distantBeyondComfort = new BigVec3(
			new BigDecimal("2147600000"),
			new BigDecimal("100"),
			BigDecimal.ZERO
		);
		assertTrue(savedRebased.shouldRebaseForTarget(distantBeyondComfort));

		// Native origin stays at ZERO inside ±65,536 and rebases past it.
		assertFalse(BigOriginAnchor.ZERO.shouldRebaseForTarget(nativeTarget));
		assertFalse(BigOriginAnchor.ZERO.shouldRebaseForTarget(BigVec3.of(65_536.0, 100.0, -65_536.0)));
		assertTrue(BigOriginAnchor.ZERO.shouldRebaseForTarget(farLandsTarget));
	}
}
