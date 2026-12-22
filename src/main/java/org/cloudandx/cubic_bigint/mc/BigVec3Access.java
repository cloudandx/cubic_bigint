package org.cloudandx.cubic_bigint.mc;

import java.math.BigDecimal;
import java.util.Objects;

import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.jspecify.annotations.Nullable;

/** Duck interface for accessing BigDecimal and SparseVec3 coordinates on Vec3. */
public interface BigVec3Access {
	boolean cubicBigInt$hasBigCoords();

	BigDecimal cubicBigInt$getBigX();

	BigDecimal cubicBigInt$getBigY();

	BigDecimal cubicBigInt$getBigZ();

	void cubicBigInt$setBigCoords(BigVec3 vec);

	@Nullable SparseVec3 cubicBigInt$getSparseWorldPos();

	void cubicBigInt$setSparseWorldPos(@Nullable SparseVec3 sparseWorldPos);

	default BigVec3 cubicBigInt$toBigVec3() {
		return new BigVec3(cubicBigInt$getBigX(), cubicBigInt$getBigY(), cubicBigInt$getBigZ());
	}

	static BigVec3Access of(Vec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return (BigVec3Access) vec;
	}

	static Vec3 createVec3(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		double dx = vec.x().doubleValue();
		double dy = vec.y().doubleValue();
		double dz = vec.z().doubleValue();
		Vec3 vanilla = new Vec3(
			Double.isFinite(dx) ? dx : 0.0,
			Double.isFinite(dy) ? dy : 0.0,
			Double.isFinite(dz) ? dz : 0.0
		);
		((BigVec3Access) vanilla).cubicBigInt$setBigCoords(vec);
		return vanilla;
	}

	static Vec3 withSparseWorldPos(Vec3 localVec, SparseVec3 sparseWorldPos) {
		Objects.requireNonNull(localVec, "localVec");
		Objects.requireNonNull(sparseWorldPos, "sparseWorldPos");
		if (localVec instanceof BigVec3Access access) {
			access.cubicBigInt$setSparseWorldPos(sparseWorldPos);
		}
		return localVec;
	}

	static @Nullable SparseVec3 getSparseWorldPos(@Nullable Vec3 vec) {
		if (vec instanceof BigVec3Access access) {
			return access.cubicBigInt$getSparseWorldPos();
		}
		return null;
	}
}
