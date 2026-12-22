package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.world.entity.Entity;
import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseVec3;

/** Duck interface for accessing BigVec3 and SparseVec3 world positions on Entity. */
public interface CubicEntityAccess {
	BigVec3 cubicBigInt$getBigPosition();

	BigVec3 cubicBigInt$getPrevBigPosition();

	BigVec3 cubicBigInt$getInterpolatedBigPosition(float partialTick);

	void cubicBigInt$setBigPosition(BigVec3 position);

	SparseVec3 cubicBigInt$getSparsePosition();

	void cubicBigInt$setSparsePosition(SparseVec3 position);

	BigAABB cubicBigInt$getBigBoundingBox();

	static CubicEntityAccess of(Entity entity) {
		Objects.requireNonNull(entity, "entity");
		return (CubicEntityAccess) entity;
	}
}
