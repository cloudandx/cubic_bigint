package org.cloudandx.cubic_bigint.physics;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;

/**
 * Swept AABB collision solver in BigDecimal world coordinates using vanilla Y, X, Z axis order.
 */
public final class BigCollisionSolver {
	private static final int MAX_SWEEP_BLOCKS_PER_AXIS = 256;

	public record CollisionResult(
		BigVec3 resolvedDelta,
		BigAABB finalBox,
		boolean collidedX,
		boolean collidedY,
		boolean collidedZ,
		boolean onGround
	) {
		public boolean horizontalCollision() {
			return collidedX || collidedZ;
		}
	}

	private BigCollisionSolver() {
	}

	/**
	 * Clips desiredDelta against solid block boxes intersected by moving entityBox.
	 */
	public static CollisionResult resolveMovement(
		BigAABB entityBox,
		BigVec3 desiredDelta,
		BigBlockCollider collider
	) {
		Objects.requireNonNull(entityBox, "entityBox");
		Objects.requireNonNull(desiredDelta, "desiredDelta");
		Objects.requireNonNull(collider, "collider");

		if (desiredDelta.equals(BigVec3.ZERO)) {
			return new CollisionResult(BigVec3.ZERO, entityBox, false, false, false, false);
		}

		BigAABB swept = entityBox.expandTowards(desiredDelta);
		List<BigAABB> obstacles = collectObstacles(swept, collider);

		BigDecimal dy = desiredDelta.y();
		if (dy.signum() != 0) {
			for (BigAABB obstacle : obstacles) {
				dy = clipY(entityBox, obstacle, dy);
			}
		}
		BigAABB afterY = dy.signum() != 0 ? entityBox.move(BigDecimal.ZERO, dy, BigDecimal.ZERO) : entityBox;

		BigDecimal dx = desiredDelta.x();
		if (dx.signum() != 0) {
			for (BigAABB obstacle : obstacles) {
				dx = clipX(afterY, obstacle, dx);
			}
		}
		BigAABB afterX = dx.signum() != 0 ? afterY.move(dx, BigDecimal.ZERO, BigDecimal.ZERO) : afterY;

		BigDecimal dz = desiredDelta.z();
		if (dz.signum() != 0) {
			for (BigAABB obstacle : obstacles) {
				dz = clipZ(afterX, obstacle, dz);
			}
		}
		BigAABB finalBox = dz.signum() != 0 ? afterX.move(BigDecimal.ZERO, BigDecimal.ZERO, dz) : afterX;

		boolean collidedX = dx.compareTo(desiredDelta.x()) != 0;
		boolean collidedY = dy.compareTo(desiredDelta.y()) != 0;
		boolean collidedZ = dz.compareTo(desiredDelta.z()) != 0;
		boolean onGround = collidedY && desiredDelta.y().signum() < 0;

		return new CollisionResult(
			new BigVec3(dx, dy, dz),
			finalBox,
			collidedX,
			collidedY,
			collidedZ,
			onGround
		);
	}

	private static List<BigAABB> collectObstacles(BigAABB region, BigBlockCollider collider) {
		BigBlockPos min = region.minBlockPos();
		BigBlockPos max = region.maxCoveredBlockPos();

		BigInteger spanX = max.x().subtract(min.x()).add(BigInteger.ONE);
		BigInteger spanY = max.y().subtract(min.y()).add(BigInteger.ONE);
		BigInteger spanZ = max.z().subtract(min.z()).add(BigInteger.ONE);
		if (spanX.compareTo(BigInteger.valueOf(MAX_SWEEP_BLOCKS_PER_AXIS)) > 0
			|| spanY.compareTo(BigInteger.valueOf(MAX_SWEEP_BLOCKS_PER_AXIS)) > 0
			|| spanZ.compareTo(BigInteger.valueOf(MAX_SWEEP_BLOCKS_PER_AXIS)) > 0) {
			throw new IllegalArgumentException(
				"Swept collision volume exceeds per-axis limit of " + MAX_SWEEP_BLOCKS_PER_AXIS + " blocks"
			);
		}

		List<BigAABB> obstacles = new ArrayList<>();
		for (BigInteger y = min.y(); y.compareTo(max.y()) <= 0; y = y.add(BigInteger.ONE)) {
			for (BigInteger z = min.z(); z.compareTo(max.z()) <= 0; z = z.add(BigInteger.ONE)) {
				for (BigInteger x = min.x(); x.compareTo(max.x()) <= 0; x = x.add(BigInteger.ONE)) {
					BigBlockPos pos = new BigBlockPos(x, y, z);
					List<BigAABB> boxes = collider.collisionBoxes(pos);
					if (!boxes.isEmpty()) {
						obstacles.addAll(boxes);
					}
				}
			}
		}
		return obstacles;
	}

	private static BigDecimal clipY(BigAABB moving, BigAABB obstacle, BigDecimal dy) {
		if (moving.maxX().compareTo(obstacle.minX()) <= 0 || moving.minX().compareTo(obstacle.maxX()) >= 0
			|| moving.maxZ().compareTo(obstacle.minZ()) <= 0 || moving.minZ().compareTo(obstacle.maxZ()) >= 0) {
			return dy;
		}
		if (dy.signum() > 0 && moving.maxY().compareTo(obstacle.minY()) <= 0) {
			BigDecimal gap = obstacle.minY().subtract(moving.maxY());
			if (gap.compareTo(dy) < 0) {
				return gap;
			}
		} else if (dy.signum() < 0 && moving.minY().compareTo(obstacle.maxY()) >= 0) {
			BigDecimal gap = obstacle.maxY().subtract(moving.minY());
			if (gap.compareTo(dy) > 0) {
				return gap;
			}
		}
		return dy;
	}

	private static BigDecimal clipX(BigAABB moving, BigAABB obstacle, BigDecimal dx) {
		if (moving.maxY().compareTo(obstacle.minY()) <= 0 || moving.minY().compareTo(obstacle.maxY()) >= 0
			|| moving.maxZ().compareTo(obstacle.minZ()) <= 0 || moving.minZ().compareTo(obstacle.maxZ()) >= 0) {
			return dx;
		}
		if (dx.signum() > 0 && moving.maxX().compareTo(obstacle.minX()) <= 0) {
			BigDecimal gap = obstacle.minX().subtract(moving.maxX());
			if (gap.compareTo(dx) < 0) {
				return gap;
			}
		} else if (dx.signum() < 0 && moving.minX().compareTo(obstacle.maxX()) >= 0) {
			BigDecimal gap = obstacle.maxX().subtract(moving.minX());
			if (gap.compareTo(dx) > 0) {
				return gap;
			}
		}
		return dx;
	}

	private static BigDecimal clipZ(BigAABB moving, BigAABB obstacle, BigDecimal dz) {
		if (moving.maxX().compareTo(obstacle.minX()) <= 0 || moving.minX().compareTo(obstacle.maxX()) >= 0
			|| moving.maxY().compareTo(obstacle.minY()) <= 0 || moving.minY().compareTo(obstacle.maxY()) >= 0) {
			return dz;
		}
		if (dz.signum() > 0 && moving.maxZ().compareTo(obstacle.minZ()) <= 0) {
			BigDecimal gap = obstacle.minZ().subtract(moving.maxZ());
			if (gap.compareTo(dz) < 0) {
				return gap;
			}
		} else if (dz.signum() < 0 && moving.minZ().compareTo(obstacle.maxZ()) >= 0) {
			BigDecimal gap = obstacle.maxZ().subtract(moving.minZ());
			if (gap.compareTo(dz) > 0) {
				return gap;
			}
		}
		return dz;
	}
}
