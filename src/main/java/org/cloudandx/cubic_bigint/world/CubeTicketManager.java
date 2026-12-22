package org.cloudandx.cubic_bigint.world;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.cloudandx.cubic_bigint.coord.CubePos;

/**
 * Reference-counted 3D cube ticket tracker computing load/unload diffs as anchors move.
 */
public final class CubeTicketManager {
	public record Anchor(CubePos center, CubeViewDistance viewDistance) {
		public Anchor {
			Objects.requireNonNull(center, "center");
			Objects.requireNonNull(viewDistance, "viewDistance");
		}
	}

	/**
	 * Cubes that became newly required (added) or dropped to zero tickets (removed).
	 */
	public record TicketDiff(Set<CubePos> added, Set<CubePos> removed) {
		public static final TicketDiff EMPTY = new TicketDiff(Set.of(), Set.of());

		public boolean isEmpty() {
			return added.isEmpty() && removed.isEmpty();
		}
	}

	private final Map<Object, Anchor> anchorsByOwner = new HashMap<>();
	private final Map<CubePos, Integer> refCounts = new HashMap<>();

	/**
	 * Registers or moves owner's anchor and returns the net cube load/unload diff.
	 */
	public TicketDiff updateTicket(Object owner, CubePos center, CubeViewDistance viewDistance) {
		Objects.requireNonNull(owner, "owner");
		Anchor next = new Anchor(center, viewDistance);
		Anchor previous = anchorsByOwner.get(owner);
		if (next.equals(previous)) {
			return TicketDiff.EMPTY;
		}
		anchorsByOwner.put(owner, next);

		Set<CubePos> added = new LinkedHashSet<>();
		Set<CubePos> removed = new LinkedHashSet<>();

		// Acquire new cubes before releasing old ones so overlapping cubes never dip to zero.
		for (CubePos pos : next.viewDistance().orderedCubes(next.center())) {
			if (previous != null && previous.viewDistance().contains(previous.center(), pos)) {
				continue;
			}
			int updated = refCounts.merge(pos, 1, Integer::sum);
			if (updated == 1) {
				added.add(pos);
			}
		}

		if (previous != null) {
			previous.viewDistance().forEachCube(previous.center(), pos -> {
				if (next.viewDistance().contains(next.center(), pos)) {
					return;
				}
				decrementRef(pos, removed);
			});
		}

		return new TicketDiff(Collections.unmodifiableSet(added), Collections.unmodifiableSet(removed));
	}

	/**
	 * Releases all cubes held by owner and returns those whose ticket count reached zero.
	 */
	public Set<CubePos> removeTicket(Object owner) {
		Objects.requireNonNull(owner, "owner");
		Anchor previous = anchorsByOwner.remove(owner);
		if (previous == null) {
			return Set.of();
		}
		Set<CubePos> removed = new LinkedHashSet<>();
		previous.viewDistance().forEachCube(previous.center(), pos -> decrementRef(pos, removed));
		return Collections.unmodifiableSet(removed);
	}

	public boolean isRequired(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		return refCounts.containsKey(pos);
	}

	public int requiredCubeCount() {
		return refCounts.size();
	}

	public int activeOwnerCount() {
		return anchorsByOwner.size();
	}

	public Set<CubePos> requiredCubesView() {
		return Collections.unmodifiableSet(refCounts.keySet());
	}

	public void clear() {
		anchorsByOwner.clear();
		refCounts.clear();
	}

	private void decrementRef(CubePos pos, Set<CubePos> removed) {
		Integer current = refCounts.get(pos);
		if (current == null) {
			return;
		}
		if (current <= 1) {
			refCounts.remove(pos);
			removed.add(pos);
		} else {
			refCounts.put(pos, current - 1);
		}
	}
}
