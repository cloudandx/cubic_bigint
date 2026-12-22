package org.cloudandx.cubic_bigint.compat.sodium;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;

/** Tracks non-empty sparse vertical SectionPos entries in Sodium's render graph outside vanilla Y bounds. */
public final class CubicSodiumExtraSectionTracker {
	/** Sodium GraphDirection ordinals (0=DOWN, 1=UP, 2=NORTH, 3=SOUTH, 4=WEST, 5=EAST). */
	public static final int DIR_DOWN = 0;
	public static final int DIR_UP = 1;
	public static final int DIR_NORTH = 2;
	public static final int DIR_SOUTH = 3;
	public static final int DIR_WEST = 4;
	public static final int DIR_EAST = 5;

	private static final Map<Object, Set<SectionPos>> ACTIVE_BY_LEVEL = new ConcurrentHashMap<>();

	private CubicSodiumExtraSectionTracker() {
	}

	/**
	 * Computes the bitmask of travel directions (Sodium {@code GraphDirection} ordinals) from the
	 * camera section to a target section offset {@code (dx, dy, dz)}. Sodium stores the opposite of
	 * each travel direction as the incoming face on the target section.
	 */
	public static int computeSeedDirectionMask(int dx, int dy, int dz) {
		int mask = 0;
		if (dy < 0) {
			mask |= 1 << DIR_DOWN;
		} else if (dy > 0) {
			mask |= 1 << DIR_UP;
		}
		if (dz < 0) {
			mask |= 1 << DIR_NORTH;
		} else if (dz > 0) {
			mask |= 1 << DIR_SOUTH;
		}
		if (dx < 0) {
			mask |= 1 << DIR_WEST;
		} else if (dx > 0) {
			mask |= 1 << DIR_EAST;
		}
		return mask;
	}

	public static void register(Level level, int sectionX, int sectionY, int sectionZ) {
		registerKey(level, sectionX, sectionY, sectionZ);
	}

	public static void unregister(Level level, int sectionX, int sectionY, int sectionZ) {
		unregisterKey(level, sectionX, sectionY, sectionZ);
	}

	public static void clear(Level level) {
		clearKey(level);
	}

	public static Collection<SectionPos> view(Level level) {
		return viewKey(level);
	}

	public static void registerKey(Object levelKey, int sectionX, int sectionY, int sectionZ) {
		if (levelKey == null) {
			return;
		}
		ACTIVE_BY_LEVEL
			.computeIfAbsent(levelKey, ignored -> ConcurrentHashMap.newKeySet())
			.add(SectionPos.of(sectionX, sectionY, sectionZ));
	}

	public static void unregisterKey(Object levelKey, int sectionX, int sectionY, int sectionZ) {
		if (levelKey == null) {
			return;
		}
		Set<SectionPos> set = ACTIVE_BY_LEVEL.get(levelKey);
		if (set != null) {
			set.remove(SectionPos.of(sectionX, sectionY, sectionZ));
			if (set.isEmpty()) {
				ACTIVE_BY_LEVEL.remove(levelKey, set);
			}
		}
	}

	public static void clearKey(Object levelKey) {
		if (levelKey != null) {
			ACTIVE_BY_LEVEL.remove(levelKey);
		}
	}

	public static Collection<SectionPos> viewKey(Object levelKey) {
		if (levelKey == null) {
			return Collections.emptyList();
		}
		Set<SectionPos> set = ACTIVE_BY_LEVEL.get(levelKey);
		if (set == null || set.isEmpty()) {
			return Collections.emptyList();
		}
		return set;
	}
}
