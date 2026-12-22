package org.cloudandx.cubic_bigint.physics;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;

/**
 * 3D voxel DDA raycaster in BigBlockPos and BigVec3 space.
 */
public final class BigRaycast {
	private static final int DDA_SCALE = 14;

	public record HitResult(
		BigBlockPos blockPos,
		Direction hitFace,
		BigVec3 hitPoint,
		BigDecimal distance
	) {
	}

	private BigRaycast() {
	}

	/**
	 * Casts a ray from origin along direction up to maxDistance blocks, returning the first voxel matching targetPredicate.
	 */
	public static Optional<HitResult> cast(
		BigVec3 origin,
		BigVec3 direction,
		BigDecimal maxDistance,
		Predicate<BigBlockPos> targetPredicate
	) {
		Objects.requireNonNull(origin, "origin");
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(maxDistance, "maxDistance");
		Objects.requireNonNull(targetPredicate, "targetPredicate");

		if (maxDistance.signum() < 0) {
			throw new IllegalArgumentException("maxDistance must be >= 0: " + maxDistance);
		}
		BigVec3 unitDir = direction.normalize(DDA_SCALE);
		if (unitDir.equals(BigVec3.ZERO)) {
			return Optional.empty();
		}

		BigBlockPos startVoxel = origin.toBlockPos();
		if (targetPredicate.test(startVoxel)) {
			Direction fallbackFace = dominantOppositeFace(unitDir);
			return Optional.of(new HitResult(startVoxel, fallbackFace, origin, BigDecimal.ZERO));
		}

		BigInteger vx = startVoxel.x();
		BigInteger vy = startVoxel.y();
		BigInteger vz = startVoxel.z();

		int stepX = unitDir.x().signum();
		int stepY = unitDir.y().signum();
		int stepZ = unitDir.z().signum();

		BigDecimal tDeltaX = stepX == 0 ? null : BigMath.divide(BigDecimal.ONE, unitDir.x().abs(), DDA_SCALE);
		BigDecimal tDeltaY = stepY == 0 ? null : BigMath.divide(BigDecimal.ONE, unitDir.y().abs(), DDA_SCALE);
		BigDecimal tDeltaZ = stepZ == 0 ? null : BigMath.divide(BigDecimal.ONE, unitDir.z().abs(), DDA_SCALE);

		BigDecimal tMaxX = initialTMax(origin.x(), vx, unitDir.x(), stepX);
		BigDecimal tMaxY = initialTMax(origin.y(), vy, unitDir.y(), stepY);
		BigDecimal tMaxZ = initialTMax(origin.z(), vz, unitDir.z(), stepZ);

		BigDecimal traveled = BigDecimal.ZERO;
		Direction enteredFace;

		while (true) {
			int axis = smallestAxis(tMaxX, tMaxY, tMaxZ);
			if (axis < 0) {
				return Optional.empty();
			}

			if (axis == 0) {
				traveled = tMaxX;
				if (traveled.compareTo(maxDistance) > 0) {
					return Optional.empty();
				}
				vx = vx.add(BigInteger.valueOf(stepX));
				tMaxX = tMaxX.add(tDeltaX);
				enteredFace = stepX > 0 ? Direction.WEST : Direction.EAST;
			} else if (axis == 1) {
				traveled = tMaxY;
				if (traveled.compareTo(maxDistance) > 0) {
					return Optional.empty();
				}
				vy = vy.add(BigInteger.valueOf(stepY));
				tMaxY = tMaxY.add(tDeltaY);
				enteredFace = stepY > 0 ? Direction.DOWN : Direction.UP;
			} else {
				traveled = tMaxZ;
				if (traveled.compareTo(maxDistance) > 0) {
					return Optional.empty();
				}
				vz = vz.add(BigInteger.valueOf(stepZ));
				tMaxZ = tMaxZ.add(tDeltaZ);
				enteredFace = stepZ > 0 ? Direction.NORTH : Direction.SOUTH;
			}

			BigBlockPos candidate = new BigBlockPos(vx, vy, vz);
			if (targetPredicate.test(candidate)) {
				BigVec3 hitPoint = origin.add(unitDir.scale(traveled)).roundDefault();
				return Optional.of(new HitResult(candidate, enteredFace, hitPoint, BigMath.roundFractional(traveled, BigMath.DEFAULT_FRACTION_SCALE)));
			}
		}
	}

	private static BigDecimal initialTMax(BigDecimal coord, BigInteger voxel, BigDecimal dirComponent, int step) {
		if (step == 0) {
			return null;
		}
		BigDecimal nextBoundary = step > 0
			? new BigDecimal(voxel.add(BigInteger.ONE))
			: new BigDecimal(voxel);
		BigDecimal distToBoundary = nextBoundary.subtract(coord);
		return BigMath.divide(distToBoundary, dirComponent, DDA_SCALE);
	}

	private static int smallestAxis(BigDecimal tx, BigDecimal ty, BigDecimal tz) {
		int best = -1;
		BigDecimal bestVal = null;
		if (tx != null) {
			best = 0;
			bestVal = tx;
		}
		if (ty != null && (bestVal == null || ty.compareTo(bestVal) < 0)) {
			best = 1;
			bestVal = ty;
		}
		if (tz != null && (bestVal == null || tz.compareTo(bestVal) < 0)) {
			best = 2;
		}
		return best;
	}

	private static Direction dominantOppositeFace(BigVec3 dir) {
		BigDecimal ax = dir.x().abs();
		BigDecimal ay = dir.y().abs();
		BigDecimal az = dir.z().abs();
		if (ax.compareTo(ay) >= 0 && ax.compareTo(az) >= 0) {
			return dir.x().signum() > 0 ? Direction.WEST : Direction.EAST;
		}
		if (ay.compareTo(az) >= 0) {
			return dir.y().signum() > 0 ? Direction.DOWN : Direction.UP;
		}
		return dir.z().signum() > 0 ? Direction.NORTH : Direction.SOUTH;
	}
}
