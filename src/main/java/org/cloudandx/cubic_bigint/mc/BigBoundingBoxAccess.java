package org.cloudandx.cubic_bigint.mc;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.cloudandx.cubic_bigint.coord.BigBoundingBox;

/** Duck interface for accessing BigInteger structure bounds on BoundingBox. */
public interface BigBoundingBoxAccess {
	boolean cubicBigInt$hasBigBounds();

	BigInteger cubicBigInt$getBigMinX();

	BigInteger cubicBigInt$getBigMinY();

	BigInteger cubicBigInt$getBigMinZ();

	BigInteger cubicBigInt$getBigMaxX();

	BigInteger cubicBigInt$getBigMaxY();

	BigInteger cubicBigInt$getBigMaxZ();

	void cubicBigInt$setBigBounds(
		BigInteger minX,
		BigInteger minY,
		BigInteger minZ,
		BigInteger maxX,
		BigInteger maxY,
		BigInteger maxZ
	);

	default BigBoundingBox cubicBigInt$toBigBoundingBox() {
		return new BigBoundingBox(
			cubicBigInt$getBigMinX(),
			cubicBigInt$getBigMinY(),
			cubicBigInt$getBigMinZ(),
			cubicBigInt$getBigMaxX(),
			cubicBigInt$getBigMaxY(),
			cubicBigInt$getBigMaxZ()
		);
	}

	static BigBoundingBoxAccess of(BoundingBox box) {
		Objects.requireNonNull(box, "box");
		return (BigBoundingBoxAccess) (Object) box;
	}

	static BigBoundingBox toBigBoundingBox(BoundingBox box) {
		Objects.requireNonNull(box, "box");
		if ((Object) box instanceof BigBoundingBoxAccess access) {
			return access.cubicBigInt$toBigBoundingBox();
		}
		return BigBoundingBox.fromVanilla(box);
	}

	static BoundingBox createBoundingBox(
		BigInteger minX,
		BigInteger minY,
		BigInteger minZ,
		BigInteger maxX,
		BigInteger maxY,
		BigInteger maxZ
	) {
		BoundingBox box = new BoundingBox(0, 0, 0, 0, 0, 0);
		((BigBoundingBoxAccess) (Object) box).cubicBigInt$setBigBounds(minX, minY, minZ, maxX, maxY, maxZ);
		return box;
	}

	static BoundingBox createBoundingBox(BigBoundingBox box) {
		Objects.requireNonNull(box, "box");
		return createBoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
	}
}
