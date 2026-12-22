package org.cloudandx.cubic_bigint.mc;

import java.math.BigDecimal;
import java.util.Objects;

import net.minecraft.world.phys.AABB;
import org.cloudandx.cubic_bigint.coord.BigAABB;

/** Duck interface for accessing BigAABB coordinates on AABB. */
public interface BigAABBAccess {
	boolean cubicBigInt$hasBigBox();

	BigAABB cubicBigInt$getBigBox();

	void cubicBigInt$setBigBox(BigAABB box);

	static BigAABBAccess of(AABB box) {
		Objects.requireNonNull(box, "box");
		return (BigAABBAccess) (Object) box;
	}

	static BigAABB toBigAABB(AABB box) {
		Objects.requireNonNull(box, "box");
		if ((Object) box instanceof BigAABBAccess access) {
			return access.cubicBigInt$getBigBox();
		}
		return BigAABB.fromVanilla(box);
	}

	static AABB createAABB(BigAABB box) {
		Objects.requireNonNull(box, "box");
		AABB vanilla = new AABB(
			safeDouble(box.minX()),
			safeDouble(box.minY()),
			safeDouble(box.minZ()),
			safeDouble(box.maxX()),
			safeDouble(box.maxY()),
			safeDouble(box.maxZ())
		);
		((BigAABBAccess) (Object) vanilla).cubicBigInt$setBigBox(box);
		return vanilla;
	}

	private static double safeDouble(BigDecimal val) {
		double d = val.doubleValue();
		return Double.isFinite(d) ? d : 0.0;
	}
}
