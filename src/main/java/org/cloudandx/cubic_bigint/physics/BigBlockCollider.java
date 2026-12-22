package org.cloudandx.cubic_bigint.physics;

import java.util.List;

import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;

/**
 * Block collision shape provider queried by BigCollisionSolver.
 */
@FunctionalInterface
public interface BigBlockCollider {
	boolean isSolidBlock(BigBlockPos pos);

	/**
	 * Returns world-space collision boxes for pos, defaulting to a unit cube when isSolidBlock is true.
	 */
	default List<BigAABB> collisionBoxes(BigBlockPos pos) {
		return isSolidBlock(pos) ? List.of(BigAABB.unitCube(pos)) : List.of();
	}
}
