package org.cloudandx.cubic_bigint.world;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.cloudandx.cubic_bigint.coord.CubePos;

/**
 * 3D cube loading radius split into horizontal (X/Z) and vertical (Y) extents.
 */
public record CubeViewDistance(int horizontalRadius, int verticalRadius) {
	public static final int MAX_RADIUS = 64;
	public static final CubeViewDistance DEFAULT = new CubeViewDistance(6, 4);

	public CubeViewDistance {
		if (horizontalRadius < 0 || horizontalRadius > MAX_RADIUS) {
			throw new IllegalArgumentException("horizontalRadius out of range [0, " + MAX_RADIUS + "]: " + horizontalRadius);
		}
		if (verticalRadius < 0 || verticalRadius > MAX_RADIUS) {
			throw new IllegalArgumentException("verticalRadius out of range [0, " + MAX_RADIUS + "]: " + verticalRadius);
		}
	}

	public boolean contains(CubePos center, CubePos candidate) {
		Objects.requireNonNull(center, "center");
		Objects.requireNonNull(candidate, "candidate");
		BigInteger dx = candidate.x().subtract(center.x()).abs();
		if (dx.compareTo(BigInteger.valueOf(horizontalRadius)) > 0) {
			return false;
		}
		BigInteger dz = candidate.z().subtract(center.z()).abs();
		if (dz.compareTo(BigInteger.valueOf(horizontalRadius)) > 0) {
			return false;
		}
		BigInteger dy = candidate.y().subtract(center.y()).abs();
		return dy.compareTo(BigInteger.valueOf(verticalRadius)) <= 0;
	}

	public int volume() {
		int hSide = horizontalRadius * 2 + 1;
		int vSide = verticalRadius * 2 + 1;
		return hSide * hSide * vSide;
	}

	public void forEachCube(CubePos center, Consumer<CubePos> visitor) {
		Objects.requireNonNull(center, "center");
		Objects.requireNonNull(visitor, "visitor");
		for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
			for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
				for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
					visitor.accept(center.offset(dx, dy, dz));
				}
			}
		}
	}

	/**
	 * Returns all cubes in this volume sorted nearest-first by squared distance from center.
	 */
	public List<CubePos> orderedCubes(CubePos center) {
		Objects.requireNonNull(center, "center");
		record Offset(int dx, int dy, int dz, int distSq) {
		}
		List<Offset> offsets = new ArrayList<>(volume());
		for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
			for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
				for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
					offsets.add(new Offset(dx, dy, dz, dx * dx + dy * dy + dz * dz));
				}
			}
		}
		offsets.sort(Comparator.comparingInt(Offset::distSq));

		List<CubePos> result = new ArrayList<>(offsets.size());
		for (Offset off : offsets) {
			result.add(center.offset(off.dx, off.dy, off.dz));
		}
		return result;
	}
}
