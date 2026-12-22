package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BigVec3AndAABBTest {
	@Test
	void vec3CanonicalEqualityAndSubBlockPrecisionAtExtremeCoordinates() {
		BigVec3 a = BigVec3.of(new BigDecimal("1.00"), new BigDecimal("-0.0"), new BigDecimal("10.0"));
		BigVec3 b = BigVec3.of(new BigDecimal("1"), BigDecimal.ZERO, new BigDecimal("1E+1"));
		assertEquals(a, b);
		assertEquals(a.hashCode(), b.hashCode());

		BigInteger huge = BigInteger.TEN.pow(100);
		BigVec3 camera = BigVec3.of(huge, huge.negate(), huge);
		BigVec3 entity = camera.add(new BigDecimal("0.000125"), new BigDecimal("-1.75"), new BigDecimal("3.5"));

		Vec3 relativeDouble = entity.relativeToDouble(camera);
		assertEquals(0.000125, relativeDouble.x, 1e-12);
		assertEquals(-1.75, relativeDouble.y, 1e-12);
		assertEquals(3.5, relativeDouble.z, 1e-12);

		Vector3f relativeFloat = entity.relativeToFloat(camera);
		assertEquals(0.000125f, relativeFloat.x, 1e-6f);
		assertEquals(-1.75f, relativeFloat.y, 1e-6f);
		assertEquals(3.5f, relativeFloat.z, 1e-6f);

		assertEquals(BigBlockPos.of(huge, huge.negate().subtract(BigInteger.TWO), huge.add(BigInteger.valueOf(3))), entity.toBlockPos());
	}

	@Test
	void vec3AlgebraWorksAcrossArbitraryMagnitudes() {
		BigVec3 v1 = BigVec3.of(3.0, 4.0, 0.0);
		assertEquals(0, new BigDecimal("5").compareTo(v1.length()));
		assertEquals(BigVec3.of(0.6, 0.8, 0.0), v1.normalize());
		assertEquals(BigVec3.ZERO, BigVec3.ZERO.normalize());

		BigVec3 xAxis = BigVec3.of(1.0, 0.0, 0.0);
		BigVec3 yAxis = BigVec3.of(0.0, 1.0, 0.0);
		assertEquals(BigVec3.of(0.0, 0.0, 1.0), xAxis.cross(yAxis));
		assertEquals(BigDecimal.ZERO, xAxis.dot(yAxis));

		BigVec3 hugeStart = BigVec3.of(BigInteger.TEN.pow(60), BigInteger.ZERO, BigInteger.ZERO);
		BigVec3 hugeEnd = hugeStart.add(new BigDecimal("6"), new BigDecimal("8"), BigDecimal.ZERO);
		assertEquals(0, new BigDecimal("10").compareTo(hugeStart.distanceTo(hugeEnd)));
		assertEquals(hugeStart.add(new BigDecimal("3"), new BigDecimal("4"), BigDecimal.ZERO), hugeStart.lerp(hugeEnd, BigMath.HALF));
	}

	@Test
	void aabbOrdersBoundsAndMatchesVanillaIntersectionRules() {
		BigAABB inverted = new BigAABB(
			new BigDecimal("5"), new BigDecimal("10"), new BigDecimal("-2"),
			new BigDecimal("1"), new BigDecimal("2"), new BigDecimal("-8")
		);
		assertEquals(new BigDecimal("1"), inverted.minX());
		assertEquals(new BigDecimal("5"), inverted.maxX());
		assertEquals(new BigDecimal("2"), inverted.minY());
		assertEquals(new BigDecimal("10"), inverted.maxY());
		assertEquals(new BigDecimal("-8"), inverted.minZ());
		assertEquals(new BigDecimal("-2"), inverted.maxZ());

		BigAABB boxA = BigAABB.unitCube(BigBlockPos.ZERO);
		BigAABB touching = BigAABB.unitCube(BigBlockPos.of(1, 0, 0));
		assertFalse(boxA.intersects(touching));
		assertEquals(Optional.empty(), boxA.intersect(touching));

		BigAABB overlapping = boxA.move(BigMath.HALF, BigDecimal.ZERO, BigDecimal.ZERO);
		assertTrue(boxA.intersects(overlapping));
		Optional<BigAABB> intersection = boxA.intersect(overlapping);
		assertTrue(intersection.isPresent());
		assertEquals(new BigDecimal("0.5"), intersection.get().getXSize());
		assertEquals(BigDecimal.ONE, intersection.get().getYSize());
		assertEquals(BigDecimal.ONE, intersection.get().getZSize());
	}

	@Test
	void aabbBlockCoverageAndRelativeRebasingAreExactAtExtremeCoordinates() {
		BigInteger huge = BigInteger.TEN.pow(80);
		BigBlockPos pos = BigBlockPos.of(huge, huge.negate(), BigInteger.valueOf(-2));
		BigAABB unit = BigAABB.unitCube(pos);
		assertEquals(pos, unit.minBlockPos());
		assertEquals(pos, unit.maxCoveredBlockPos());

		BigAABB fractionalNeg = new BigAABB(
			new BigDecimal("-1.5"), new BigDecimal("0"), new BigDecimal("0"),
			new BigDecimal("-1.0"), new BigDecimal("0"), new BigDecimal("1.0001")
		);
		assertEquals(BigBlockPos.of(-2, 0, 0), fractionalNeg.minBlockPos());
		assertEquals(BigBlockPos.of(-2, 0, 1), fractionalNeg.maxCoveredBlockPos());

		BigVec3 origin = BigVec3.of(huge, huge.negate(), BigInteger.ZERO);
		AABB rel = unit.toRelativeVanilla(origin);
		assertEquals(0.0, rel.minX, 1e-12);
		assertEquals(1.0, rel.maxX, 1e-12);
		assertEquals(0.0, rel.minY, 1e-12);
		assertEquals(1.0, rel.maxY, 1e-12);
		assertEquals(-2.0, rel.minZ, 1e-12);
		assertEquals(-1.0, rel.maxZ, 1e-12);
	}
}
