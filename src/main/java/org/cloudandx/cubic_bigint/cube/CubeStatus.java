package org.cloudandx.cubic_bigint.cube;

/**
 * Generation and readiness lifecycle stages for a 16x16x16 cube.
 */
public enum CubeStatus {
	EMPTY(0),
	STRUCTURE_STARTS(1),
	TERRAIN(2),
	FEATURES(3),
	LIT(4),
	FULL(5);

	private static final CubeStatus[] BY_ID = values();
	private final int id;

	CubeStatus(int id) {
		this.id = id;
	}

	public int id() {
		return id;
	}

	public boolean isAtLeast(CubeStatus target) {
		return this.id >= target.id;
	}

	public static CubeStatus byId(int id) {
		if (id < 0 || id >= BY_ID.length) {
			throw new IllegalArgumentException("Unknown CubeStatus id: " + id);
		}
		return BY_ID[id];
	}
}
