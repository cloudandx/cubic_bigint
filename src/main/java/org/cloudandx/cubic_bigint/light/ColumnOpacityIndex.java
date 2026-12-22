package org.cloudandx.cubic_bigint.light;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.cube.CubeData;

/**
 * Per-column tracker of sky-blocking blocks across BigInteger Y coordinates using 16-bit masks per
 * observed cube and falling back to SkyOcclusionProvider for unobserved terrain.
 */
public final class ColumnOpacityIndex {
	/**
	 * Before/after highest sky-occluding block Y for a column.
	 */
	public record OccluderChange(Optional<BigInteger> previousTop, Optional<BigInteger> currentTop) {
		public boolean changed() {
			return !previousTop.equals(currentTop);
		}
	}

	private final SkyOcclusionProvider baselineProvider;
	private final Map<ColumnPos, ColumnTrack> columns = new HashMap<>();

	public ColumnOpacityIndex(SkyOcclusionProvider baselineProvider) {
		this.baselineProvider = Objects.requireNonNull(baselineProvider, "baselineProvider");
	}

	/**
	 * Records 16-bit sky-occlusion masks for all columns in cube and returns columns whose highest occluder changed.
	 */
	public <B, M> Map<ColumnPos, OccluderChange> registerCube(
		CubeData<B, M> cube,
		BlockLightProperties<B> properties
	) {
		Objects.requireNonNull(cube, "cube");
		Objects.requireNonNull(properties, "properties");

		BigInteger cubeY = cube.pos().y();
		BigInteger minX = cube.pos().minBlockX();
		BigInteger minZ = cube.pos().minBlockZ();
		Map<ColumnPos, OccluderChange> changes = new HashMap<>();

		boolean uniformBlocks = cube.blockStorage().isUniform();
		int uniformMask = 0;
		if (uniformBlocks) {
			uniformMask = properties.blocksDirectSkyLight(cube.getBlock(0, 0, 0)) ? 0xFFFF : 0;
		}

		for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
			BigInteger worldZ = minZ.add(BigInteger.valueOf(lz));
			for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
				int mask;
				if (uniformBlocks) {
					mask = uniformMask;
				} else {
					mask = 0;
					for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
						if (properties.blocksDirectSkyLight(cube.getBlock(lx, ly, lz))) {
							mask |= (1 << ly);
						}
					}
				}

				BigInteger worldX = minX.add(BigInteger.valueOf(lx));
				ColumnPos col = new ColumnPos(worldX, worldZ);
				OccluderChange change = setColumnCubeMask(col, cubeY, mask);
				if (change.changed()) {
					changes.put(col, change);
				}
			}
		}
		return changes;
	}

	/**
	 * Updates one block's sky-blocking bit and returns any change to the column's highest occluder.
	 */
	public OccluderChange updateBlock(BigBlockPos pos, boolean blocksSky) {
		Objects.requireNonNull(pos, "pos");
		ColumnPos col = ColumnPos.fromBlock(pos);
		BigInteger cubeY = pos.cubeY();
		int bit = 1 << pos.localY();

		ColumnTrack track = columns.get(col);
		if (track == null) {
			Optional<BigInteger> baseline = baselineProvider.estimatedSkyOccluderY(col.x(), col.z());
			if (!blocksSky && isAboveBaselineCube(cubeY, baseline)) {
				return new OccluderChange(baseline, baseline);
			}
			track = new ColumnTrack(baseline);
			columns.put(col, track);
		}

		Optional<BigInteger> previous = track.effectiveHighestOccluderY();
		int existingMask = track.observedCubeMasks.getOrDefault(cubeY, (short) 0) & 0xFFFF;
		int updatedMask = blocksSky ? (existingMask | bit) : (existingMask & ~bit);
		applyCubeMask(col, track, cubeY, updatedMask);
		Optional<BigInteger> current = track.effectiveHighestOccluderY();
		return new OccluderChange(previous, current);
	}

	/**
	 * Returns the highest sky-occluding block Y in column (blockX, blockZ), or empty if open to sky.
	 */
	public Optional<BigInteger> effectiveHighestOccluderY(BigInteger blockX, BigInteger blockZ) {
		Objects.requireNonNull(blockX, "blockX");
		Objects.requireNonNull(blockZ, "blockZ");
		ColumnPos col = new ColumnPos(blockX, blockZ);
		ColumnTrack track = columns.get(col);
		if (track != null) {
			return track.effectiveHighestOccluderY();
		}
		return baselineProvider.estimatedSkyOccluderY(blockX, blockZ);
	}

	/**
	 * Returns true if pos lies above the highest sky-occluding block in its column.
	 */
	public boolean isExposedToSky(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		Optional<BigInteger> highest = effectiveHighestOccluderY(pos.x(), pos.z());
		return highest.isEmpty() || pos.y().compareTo(highest.get()) > 0;
	}

	public int trackedColumnCount() {
		return columns.size();
	}

	public void clear() {
		columns.clear();
	}

	private OccluderChange setColumnCubeMask(ColumnPos col, BigInteger cubeY, int mask) {
		ColumnTrack track = columns.get(col);
		if (track == null) {
			Optional<BigInteger> baseline = baselineProvider.estimatedSkyOccluderY(col.x(), col.z());
			if (mask == 0 && isAboveBaselineCube(cubeY, baseline)) {
				return new OccluderChange(baseline, baseline);
			}
			track = new ColumnTrack(baseline);
			columns.put(col, track);
		}

		Optional<BigInteger> previous = track.effectiveHighestOccluderY();
		applyCubeMask(col, track, cubeY, mask);
		Optional<BigInteger> current = track.effectiveHighestOccluderY();
		return new OccluderChange(previous, current);
	}

	private void applyCubeMask(ColumnPos col, ColumnTrack track, BigInteger cubeY, int mask) {
		if (mask == 0 && isAboveBaselineCube(cubeY, track.baselineOccluderY)) {
			track.observedCubeMasks.remove(cubeY);
			if (track.observedCubeMasks.isEmpty()) {
				columns.remove(col);
			}
		} else {
			track.observedCubeMasks.put(cubeY, (short) (mask & 0xFFFF));
		}
		track.recomputeCachedTop();
	}

	private static boolean isAboveBaselineCube(BigInteger cubeY, Optional<BigInteger> baseline) {
		if (baseline.isEmpty()) {
			return true;
		}
		return cubeY.compareTo(BigMath.floorDiv16(baseline.get())) > 0;
	}

	private static final class ColumnTrack {
		final Optional<BigInteger> baselineOccluderY;
		final TreeMap<BigInteger, Short> observedCubeMasks = new TreeMap<>();
		Optional<BigInteger> cachedTop;

		ColumnTrack(Optional<BigInteger> baselineOccluderY) {
			this.baselineOccluderY = baselineOccluderY;
			this.cachedTop = baselineOccluderY;
		}

		Optional<BigInteger> effectiveHighestOccluderY() {
			return cachedTop;
		}

		void recomputeCachedTop() {
			BigInteger highestObserved = null;
			for (Map.Entry<BigInteger, Short> entry : observedCubeMasks.descendingMap().entrySet()) {
				int mask = entry.getValue() & 0xFFFF;
				if (mask != 0) {
					int highestBit = 31 - Integer.numberOfLeadingZeros(mask);
					highestObserved = BigMath.cubeToMinBlock(entry.getKey()).add(BigInteger.valueOf(highestBit));
					break;
				}
			}

			BigInteger unobservedBaseline = null;
			if (baselineOccluderY.isPresent()) {
				BigInteger baseY = baselineOccluderY.get();
				BigInteger probeCubeY = BigMath.floorDiv16(baseY);
				if (!observedCubeMasks.containsKey(probeCubeY)) {
					unobservedBaseline = baseY;
				} else {
					BigInteger cursor = probeCubeY.subtract(BigInteger.ONE);
					while (observedCubeMasks.containsKey(cursor)) {
						cursor = cursor.subtract(BigInteger.ONE);
					}
					unobservedBaseline = BigMath.cubeToMaxBlock(cursor);
				}
			}

			if (highestObserved == null && unobservedBaseline == null) {
				cachedTop = Optional.empty();
			} else if (highestObserved == null) {
				cachedTop = Optional.of(unobservedBaseline);
			} else if (unobservedBaseline == null) {
				cachedTop = Optional.of(highestObserved);
			} else {
				cachedTop = Optional.of(highestObserved.max(unobservedBaseline));
			}
		}
	}
}
