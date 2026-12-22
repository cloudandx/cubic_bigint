package org.cloudandx.cubic_bigint.mc;

import java.math.BigDecimal;
import java.util.Objects;

import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;

/** Duck interface for accessing BigDecimal and SparseBigDecimal values on WorldCoordinate. */
public interface BigWorldCoordinateAccess {
	boolean cubicBigInt$hasBigValue();

	BigDecimal cubicBigInt$getBigValue();

	void cubicBigInt$setBigValue(BigDecimal value);

	SparseBigDecimal cubicBigInt$getSparseValue();

	void cubicBigInt$setSparseValue(SparseBigDecimal value);

	static BigWorldCoordinateAccess of(WorldCoordinate coord) {
		Objects.requireNonNull(coord, "coord");
		return (BigWorldCoordinateAccess) (Object) coord;
	}

	static BigDecimal getBigValue(WorldCoordinate coord) {
		Objects.requireNonNull(coord, "coord");
		if ((Object) coord instanceof BigWorldCoordinateAccess access) {
			return access.cubicBigInt$getBigValue();
		}
		double v = coord.value();
		return Double.isFinite(v) ? BigMath.finiteDecimal(v) : BigDecimal.ZERO;
	}

	static SparseBigDecimal getSparseValue(WorldCoordinate coord) {
		Objects.requireNonNull(coord, "coord");
		if ((Object) coord instanceof BigWorldCoordinateAccess access) {
			return access.cubicBigInt$getSparseValue();
		}
		double v = coord.value();
		return SparseBigDecimal.of(Double.isFinite(v) ? v : 0.0);
	}

	static boolean hasBigValue(WorldCoordinate coord) {
		return (Object) coord instanceof BigWorldCoordinateAccess access && access.cubicBigInt$hasBigValue();
	}

	static WorldCoordinate create(boolean relative, BigDecimal bigValue) {
		Objects.requireNonNull(bigValue, "bigValue");
		return create(relative, SparseBigDecimal.of(bigValue));
	}

	static WorldCoordinate create(boolean relative, SparseBigDecimal sparseValue) {
		Objects.requireNonNull(sparseValue, "sparseValue");
		double approx = sparseValue.doubleValue();
		double safeDouble = Double.isFinite(approx) ? approx : 0.0;
		WorldCoordinate coord = new WorldCoordinate(relative, safeDouble);
		if ((Object) coord instanceof BigWorldCoordinateAccess access) {
			access.cubicBigInt$setSparseValue(sparseValue);
		}
		return coord;
	}
}
