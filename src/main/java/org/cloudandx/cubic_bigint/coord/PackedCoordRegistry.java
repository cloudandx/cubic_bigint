package org.cloudandx.cubic_bigint.coord;

import java.math.BigInteger;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

import org.jspecify.annotations.Nullable;

/**
 * Packs SectionPos and BlockPos coordinates into 64-bit longs, storing vanilla-range values inline
 * and out-of-range int or BigInteger values as tagged 128x128x128 macro-cell handles.
 * Placing 7-bit local Y in bits 0..6 preserves BlockPos.getFlatIndex (node & -16L) for tagged handles.
 */
public final class PackedCoordRegistry {
	// SectionPos inline ranges: exclude x == -2,097,152 (0x200000) to reserve it as the tag prefix.
	public static final int SECTION_INLINE_MIN_X = -2_097_151;
	public static final int SECTION_INLINE_MAX_X = 2_097_151;
	public static final int SECTION_INLINE_MIN_Z = -2_097_152;
	public static final int SECTION_INLINE_MAX_Z = 2_097_151;
	public static final int SECTION_INLINE_MIN_Y = -524_288;
	public static final int SECTION_INLINE_MAX_Y = 524_287;

	private static final long SECTION_X_MASK = 0x3FFFFFL;
	private static final long SECTION_Z_MASK = 0x3FFFFFL;
	private static final long SECTION_Y_MASK = 0xFFFFFL;
	private static final long SECTION_TAG_BITS = 0x200000L;
	private static final long SECTION_TAG_PREFIX = SECTION_TAG_BITS << 42;
	private static final int SECTION_CELL_ID_SHIFT = 21;
	private static final long SECTION_CELL_ID_MASK = 0x1FFFFFL;
	private static final int MAX_SECTION_CELLS = (int) SECTION_CELL_ID_MASK;

	// BlockPos inline ranges: exclude x == -33,554,432 (0x2000000) to reserve it as the tag prefix.
	public static final int BLOCK_INLINE_MIN_X = -33_554_431;
	public static final int BLOCK_INLINE_MAX_X = 33_554_431;
	public static final int BLOCK_INLINE_MIN_Z = -33_554_432;
	public static final int BLOCK_INLINE_MAX_Z = 33_554_431;
	public static final int BLOCK_INLINE_MIN_Y = -2_048;
	public static final int BLOCK_INLINE_MAX_Y = 2_047;

	private static final long BLOCK_X_MASK = 0x3FFFFFFL;
	private static final long BLOCK_Z_MASK = 0x3FFFFFFL;
	private static final long BLOCK_Y_MASK = 0xFFFL;
	private static final long BLOCK_TAG_BITS = 0x2000000L;
	private static final long BLOCK_TAG_PREFIX = BLOCK_TAG_BITS << 38;
	private static final int BLOCK_CELL_ID_SHIFT = 21;
	private static final long BLOCK_CELL_ID_MASK = 0x1FFFFL;
	private static final int MAX_BLOCK_CELLS = (int) BLOCK_CELL_ID_MASK;

	// Shared 128x128x128 macro-cell local coordinate layout (bits 0..20).
	private static final int CELL_SHIFT = 7;
	private static final int LOCAL_MASK = (1 << CELL_SHIFT) - 1;
	private static final long LOCAL_XYZ_MASK = (1L << 21) - 1L;
	private static final int LOCAL_X_SHIFT = 14;
	private static final int LOCAL_Z_SHIFT = 7;

	private static final CellTable SECTION_CELLS = new CellTable(MAX_SECTION_CELLS, "SectionPos");
	private static final CellTable BLOCK_CELLS = new CellTable(MAX_BLOCK_CELLS, "BlockPos");

	private PackedCoordRegistry() {
	}

	public static boolean isInlineSection(int x, int y, int z) {
		return x >= SECTION_INLINE_MIN_X && x <= SECTION_INLINE_MAX_X
			&& z >= SECTION_INLINE_MIN_Z && z <= SECTION_INLINE_MAX_Z
			&& y >= SECTION_INLINE_MIN_Y && y <= SECTION_INLINE_MAX_Y;
	}

	public static boolean isTaggedSection(long sectionNode) {
		return (sectionNode >>> 42) == SECTION_TAG_BITS
			&& ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK) != 0L;
	}

	public static boolean isBigSection(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return false;
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		return SECTION_CELLS.getEntry(cellId).isBig();
	}

	public static long packSection(int x, int y, int z) {
		if (isInlineSection(x, y, z)) {
			return ((x & SECTION_X_MASK) << 42) | ((z & SECTION_Z_MASK) << 20) | (y & SECTION_Y_MASK);
		}
		int cellId = SECTION_CELLS.getOrCreateIntCell(x >> CELL_SHIFT, y >> CELL_SHIFT, z >> CELL_SHIFT);
		return composeTagged(SECTION_TAG_PREFIX, cellId, x & LOCAL_MASK, y & LOCAL_MASK, z & LOCAL_MASK);
	}

	public static long packSectionBig(BigInteger x, BigInteger y, BigInteger z) {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
		if (BigMath.isWithinIntRange(x) && BigMath.isWithinIntRange(y) && BigMath.isWithinIntRange(z)) {
			return packSection(x.intValue(), y.intValue(), z.intValue());
		}
		int cellId = SECTION_CELLS.getOrCreateBigCell(x.shiftRight(CELL_SHIFT), y.shiftRight(CELL_SHIFT), z.shiftRight(CELL_SHIFT));
		return composeTagged(SECTION_TAG_PREFIX, cellId, x.intValue() & LOCAL_MASK, y.intValue() & LOCAL_MASK, z.intValue() & LOCAL_MASK);
	}

	public static long packSectionBig(CubePos cube) {
		return packSectionBig(cube.x(), cube.y(), cube.z());
	}

	public static int unpackSectionX(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return (int) (sectionNode >> 42);
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		return SECTION_CELLS.getEntry(cellId).baseX + (int) ((sectionNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
	}

	public static int unpackSectionY(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return (int) (sectionNode << 44 >> 44);
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		return SECTION_CELLS.getEntry(cellId).baseY + (int) (sectionNode & LOCAL_MASK);
	}

	public static int unpackSectionZ(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return (int) (sectionNode << 22 >> 42);
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		return SECTION_CELLS.getEntry(cellId).baseZ + (int) ((sectionNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
	}

	public static CubePos unpackSectionBig(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return CubePos.of(
				(int) (sectionNode >> 42),
				(int) (sectionNode << 44 >> 44),
				(int) (sectionNode << 22 >> 42)
			);
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		CellEntry entry = SECTION_CELLS.getEntry(cellId);
		int lx = (int) ((sectionNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
		int ly = (int) (sectionNode & LOCAL_MASK);
		int lz = (int) ((sectionNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
		if (entry.isBig()) {
			return new CubePos(
				entry.bigBaseX.add(BigInteger.valueOf(lx)),
				entry.bigBaseY.add(BigInteger.valueOf(ly)),
				entry.bigBaseZ.add(BigInteger.valueOf(lz))
			);
		}
		return CubePos.of(entry.baseX + lx, entry.baseY + ly, entry.baseZ + lz);
	}

	public static long sectionZeroNode(long sectionNode) {
		if (!isTaggedSection(sectionNode)) {
			return sectionNode & -1048576L;
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		CellEntry entry = SECTION_CELLS.getEntry(cellId);
		int lx = (int) ((sectionNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
		int lz = (int) ((sectionNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
		if (!entry.isBig()) {
			if (entry.baseY == 0) {
				// Same macro-cell already covers Y == 0; just clear local Y bits.
				return sectionNode & ~((long) LOCAL_MASK);
			}
			return packSection(entry.baseX + lx, 0, entry.baseZ + lz);
		}
		if (entry.bigBaseY.signum() == 0) {
			return sectionNode & ~((long) LOCAL_MASK);
		}
		return packSectionBig(
			entry.bigBaseX.add(BigInteger.valueOf(lx)),
			BigInteger.ZERO,
			entry.bigBaseZ.add(BigInteger.valueOf(lz))
		);
	}

	public static long offsetSection(long sectionNode, int stepX, int stepY, int stepZ) {
		if (stepX == 0 && stepY == 0 && stepZ == 0) {
			return sectionNode;
		}
		if (!isTaggedSection(sectionNode)) {
			long nx = (long) ((int) (sectionNode >> 42)) + stepX;
			long ny = (long) ((int) (sectionNode << 44 >> 44)) + stepY;
			long nz = (long) ((int) (sectionNode << 22 >> 42)) + stepZ;
			return packSectionLongs(nx, ny, nz);
		}
		int lx = (int) ((sectionNode >>> LOCAL_X_SHIFT) & LOCAL_MASK) + stepX;
		int ly = (int) (sectionNode & LOCAL_MASK) + stepY;
		int lz = (int) ((sectionNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK) + stepZ;
		if (((lx | ly | lz) & ~LOCAL_MASK) == 0) {
			// Fast path: destination stays inside the same 128x128x128 macro-cell.
			return (sectionNode & ~LOCAL_XYZ_MASK) | ((long) lx << LOCAL_X_SHIFT) | ((long) lz << LOCAL_Z_SHIFT) | (long) ly;
		}
		int cellId = (int) ((sectionNode >>> SECTION_CELL_ID_SHIFT) & SECTION_CELL_ID_MASK);
		CellEntry entry = SECTION_CELLS.getEntry(cellId);
		if (entry.isBig()) {
			return packSectionBig(
				entry.bigBaseX.add(BigInteger.valueOf(lx)),
				entry.bigBaseY.add(BigInteger.valueOf(ly)),
				entry.bigBaseZ.add(BigInteger.valueOf(lz))
			);
		}
		return packSectionLongs((long) entry.baseX + lx, (long) entry.baseY + ly, (long) entry.baseZ + lz);
	}

	public static boolean isInlineBlock(int x, int y, int z) {
		return x >= BLOCK_INLINE_MIN_X && x <= BLOCK_INLINE_MAX_X
			&& z >= BLOCK_INLINE_MIN_Z && z <= BLOCK_INLINE_MAX_Z
			&& y >= BLOCK_INLINE_MIN_Y && y <= BLOCK_INLINE_MAX_Y;
	}

	public static boolean isTaggedBlock(long blockNode) {
		return (blockNode >>> 38) == BLOCK_TAG_BITS
			&& ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK) != 0L;
	}

	public static boolean isBigBlock(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			return false;
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		return BLOCK_CELLS.getEntry(cellId).isBig();
	}

	public static long packBlock(int x, int y, int z) {
		if (isInlineBlock(x, y, z)) {
			return ((x & BLOCK_X_MASK) << 38) | ((z & BLOCK_Z_MASK) << 12) | (y & BLOCK_Y_MASK);
		}
		int cellId = BLOCK_CELLS.getOrCreateIntCell(x >> CELL_SHIFT, y >> CELL_SHIFT, z >> CELL_SHIFT);
		return composeTagged(BLOCK_TAG_PREFIX, cellId, x & LOCAL_MASK, y & LOCAL_MASK, z & LOCAL_MASK);
	}

	public static long packBlockBig(BigInteger x, BigInteger y, BigInteger z) {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
		if (BigMath.isWithinIntRange(x) && BigMath.isWithinIntRange(y) && BigMath.isWithinIntRange(z)) {
			return packBlock(x.intValue(), y.intValue(), z.intValue());
		}
		int cellId = BLOCK_CELLS.getOrCreateBigCell(x.shiftRight(CELL_SHIFT), y.shiftRight(CELL_SHIFT), z.shiftRight(CELL_SHIFT));
		return composeTagged(BLOCK_TAG_PREFIX, cellId, x.intValue() & LOCAL_MASK, y.intValue() & LOCAL_MASK, z.intValue() & LOCAL_MASK);
	}

	public static long packBlockBig(BigBlockPos pos) {
		return packBlockBig(pos.x(), pos.y(), pos.z());
	}

	public static int unpackBlockX(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			return (int) (blockNode >> 38);
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		return BLOCK_CELLS.getEntry(cellId).baseX + (int) ((blockNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
	}

	public static int unpackBlockY(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			return (int) (blockNode << 52 >> 52);
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		return BLOCK_CELLS.getEntry(cellId).baseY + (int) (blockNode & LOCAL_MASK);
	}

	public static int unpackBlockZ(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			return (int) (blockNode << 26 >> 38);
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		return BLOCK_CELLS.getEntry(cellId).baseZ + (int) ((blockNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
	}

	public static BigBlockPos unpackBlockBig(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			return BigBlockPos.of(
				(int) (blockNode >> 38),
				(int) (blockNode << 52 >> 52),
				(int) (blockNode << 26 >> 38)
			);
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		CellEntry entry = BLOCK_CELLS.getEntry(cellId);
		int lx = (int) ((blockNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
		int ly = (int) (blockNode & LOCAL_MASK);
		int lz = (int) ((blockNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
		if (entry.isBig()) {
			return new BigBlockPos(
				entry.bigBaseX.add(BigInteger.valueOf(lx)),
				entry.bigBaseY.add(BigInteger.valueOf(ly)),
				entry.bigBaseZ.add(BigInteger.valueOf(lz))
			);
		}
		return BigBlockPos.of(entry.baseX + lx, entry.baseY + ly, entry.baseZ + lz);
	}

	public static long offsetBlock(long blockNode, int stepX, int stepY, int stepZ) {
		if (stepX == 0 && stepY == 0 && stepZ == 0) {
			return blockNode;
		}
		if (!isTaggedBlock(blockNode)) {
			long nx = (long) ((int) (blockNode >> 38)) + stepX;
			long ny = (long) ((int) (blockNode << 52 >> 52)) + stepY;
			long nz = (long) ((int) (blockNode << 26 >> 38)) + stepZ;
			return packBlockLongs(nx, ny, nz);
		}
		int lx = (int) ((blockNode >>> LOCAL_X_SHIFT) & LOCAL_MASK) + stepX;
		int ly = (int) (blockNode & LOCAL_MASK) + stepY;
		int lz = (int) ((blockNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK) + stepZ;
		if (((lx | ly | lz) & ~LOCAL_MASK) == 0) {
			return (blockNode & ~LOCAL_XYZ_MASK) | ((long) lx << LOCAL_X_SHIFT) | ((long) lz << LOCAL_Z_SHIFT) | (long) ly;
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		CellEntry entry = BLOCK_CELLS.getEntry(cellId);
		if (entry.isBig()) {
			return packBlockBig(
				entry.bigBaseX.add(BigInteger.valueOf(lx)),
				entry.bigBaseY.add(BigInteger.valueOf(ly)),
				entry.bigBaseZ.add(BigInteger.valueOf(lz))
			);
		}
		return packBlockLongs((long) entry.baseX + lx, (long) entry.baseY + ly, (long) entry.baseZ + lz);
	}

	public static long blockNodeToSectionNode(long blockNode) {
		if (!isTaggedBlock(blockNode)) {
			int sx = ((int) (blockNode >> 38)) >> 4;
			int sy = ((int) (blockNode << 52 >> 52)) >> 4;
			int sz = ((int) (blockNode << 26 >> 38)) >> 4;
			return packSection(sx, sy, sz);
		}
		int cellId = (int) ((blockNode >>> BLOCK_CELL_ID_SHIFT) & BLOCK_CELL_ID_MASK);
		CellEntry entry = BLOCK_CELLS.getEntry(cellId);
		int lx = (int) ((blockNode >>> LOCAL_X_SHIFT) & LOCAL_MASK);
		int ly = (int) (blockNode & LOCAL_MASK);
		int lz = (int) ((blockNode >>> LOCAL_Z_SHIFT) & LOCAL_MASK);
		if (entry.isBig()) {
			return packSectionBig(
				entry.bigBaseX.add(BigInteger.valueOf(lx)).shiftRight(4),
				entry.bigBaseY.add(BigInteger.valueOf(ly)).shiftRight(4),
				entry.bigBaseZ.add(BigInteger.valueOf(lz)).shiftRight(4)
			);
		}
		return packSection((entry.baseX + lx) >> 4, (entry.baseY + ly) >> 4, (entry.baseZ + lz) >> 4);
	}

	public static int allocatedSectionCells() {
		return SECTION_CELLS.allocatedCount();
	}

	public static int allocatedBlockCells() {
		return BLOCK_CELLS.allocatedCount();
	}

	private static long packSectionLongs(long x, long y, long z) {
		if (x >= Integer.MIN_VALUE && x <= Integer.MAX_VALUE
			&& y >= Integer.MIN_VALUE && y <= Integer.MAX_VALUE
			&& z >= Integer.MIN_VALUE && z <= Integer.MAX_VALUE) {
			return packSection((int) x, (int) y, (int) z);
		}
		return packSectionBig(BigInteger.valueOf(x), BigInteger.valueOf(y), BigInteger.valueOf(z));
	}

	private static long packBlockLongs(long x, long y, long z) {
		if (x >= Integer.MIN_VALUE && x <= Integer.MAX_VALUE
			&& y >= Integer.MIN_VALUE && y <= Integer.MAX_VALUE
			&& z >= Integer.MIN_VALUE && z <= Integer.MAX_VALUE) {
			return packBlock((int) x, (int) y, (int) z);
		}
		return packBlockBig(BigInteger.valueOf(x), BigInteger.valueOf(y), BigInteger.valueOf(z));
	}

	private static long composeTagged(long prefix, int cellId, int localX, int localY, int localZ) {
		return prefix
			| ((long) cellId << SECTION_CELL_ID_SHIFT)
			| ((long) localX << LOCAL_X_SHIFT)
			| ((long) localZ << LOCAL_Z_SHIFT)
			| (long) localY;
	}

	private record IntCellKey(int cx, int cy, int cz) {
	}

	private record BigCellKey(BigInteger cx, BigInteger cy, BigInteger cz) {
	}

	private static final class CellEntry {
		final int baseX;
		final int baseY;
		final int baseZ;
		final @Nullable BigInteger bigBaseX;
		final @Nullable BigInteger bigBaseY;
		final @Nullable BigInteger bigBaseZ;

		CellEntry(int cellX, int cellY, int cellZ) {
			this.baseX = cellX << CELL_SHIFT;
			this.baseY = cellY << CELL_SHIFT;
			this.baseZ = cellZ << CELL_SHIFT;
			this.bigBaseX = null;
			this.bigBaseY = null;
			this.bigBaseZ = null;
		}

		CellEntry(BigInteger cellX, BigInteger cellY, BigInteger cellZ) {
			this.bigBaseX = cellX.shiftLeft(CELL_SHIFT);
			this.bigBaseY = cellY.shiftLeft(CELL_SHIFT);
			this.bigBaseZ = cellZ.shiftLeft(CELL_SHIFT);
			this.baseX = this.bigBaseX.intValue();
			this.baseY = this.bigBaseY.intValue();
			this.baseZ = this.bigBaseZ.intValue();
		}

		boolean isBig() {
			return this.bigBaseX != null;
		}
	}

	private static final class ThreadCellCache {
		int cellX0;
		int cellY0;
		int cellZ0;
		int id0;
		int cellX1;
		int cellY1;
		int cellZ1;
		int id1;
	}

	private static final class CellTable {
		private static final int SEGMENT_SHIFT = 10;
		private static final int SEGMENT_SIZE = 1 << SEGMENT_SHIFT;
		private static final int SEGMENT_MASK = SEGMENT_SIZE - 1;

		private final int maxCells;
		private final String label;
		private final AtomicInteger nextId = new AtomicInteger(0);
		private final AtomicReferenceArray<AtomicReferenceArray<CellEntry>> segments;
		private final ConcurrentHashMap<IntCellKey, Integer> intMap = new ConcurrentHashMap<>();
		private final ConcurrentHashMap<BigCellKey, Integer> bigMap = new ConcurrentHashMap<>();
		private final ThreadLocal<ThreadCellCache> cache = ThreadLocal.withInitial(ThreadCellCache::new);

		CellTable(int maxCells, String label) {
			this.maxCells = maxCells;
			this.label = label;
			int segmentCount = (maxCells >>> SEGMENT_SHIFT) + 2;
			this.segments = new AtomicReferenceArray<>(segmentCount);
		}

		int getOrCreateIntCell(int cellX, int cellY, int cellZ) {
			ThreadCellCache local = this.cache.get();
			if (local.id0 != 0 && local.cellX0 == cellX && local.cellY0 == cellY && local.cellZ0 == cellZ) {
				return local.id0;
			}
			if (local.id1 != 0 && local.cellX1 == cellX && local.cellY1 == cellY && local.cellZ1 == cellZ) {
				int hit = local.id1;
				// Promote to slot 0.
				local.cellX1 = local.cellX0;
				local.cellY1 = local.cellY0;
				local.cellZ1 = local.cellZ0;
				local.id1 = local.id0;
				local.cellX0 = cellX;
				local.cellY0 = cellY;
				local.cellZ0 = cellZ;
				local.id0 = hit;
				return hit;
			}

			IntCellKey key = new IntCellKey(cellX, cellY, cellZ);
			Integer existing = this.intMap.get(key);
			int id;
			if (existing != null) {
				id = existing;
			} else {
				synchronized (this) {
					Integer recheck = this.intMap.get(key);
					if (recheck != null) {
						id = recheck;
					} else {
						id = allocateSlot(new CellEntry(cellX, cellY, cellZ));
						this.intMap.put(key, id);
					}
				}
			}

			local.cellX1 = local.cellX0;
			local.cellY1 = local.cellY0;
			local.cellZ1 = local.cellZ0;
			local.id1 = local.id0;
			local.cellX0 = cellX;
			local.cellY0 = cellY;
			local.cellZ0 = cellZ;
			local.id0 = id;
			return id;
		}

		int getOrCreateBigCell(BigInteger cellX, BigInteger cellY, BigInteger cellZ) {
			BigCellKey key = new BigCellKey(cellX, cellY, cellZ);
			Integer existing = this.bigMap.get(key);
			if (existing != null) {
				return existing;
			}
			synchronized (this) {
				Integer recheck = this.bigMap.get(key);
				if (recheck != null) {
					return recheck;
				}
				int id = allocateSlot(new CellEntry(cellX, cellY, cellZ));
				this.bigMap.put(key, id);
				return id;
			}
		}

		private int allocateSlot(CellEntry entry) {
			int id = this.nextId.incrementAndGet();
			if (id > this.maxCells) {
				throw new IllegalStateException(this.label + " macro-cell capacity exhausted (" + this.maxCells + ")");
			}
			int segIdx = id >>> SEGMENT_SHIFT;
			AtomicReferenceArray<CellEntry> segment = this.segments.get(segIdx);
			if (segment == null) {
				segment = new AtomicReferenceArray<>(SEGMENT_SIZE);
				this.segments.set(segIdx, segment);
			}
			segment.set(id & SEGMENT_MASK, entry);
			return id;
		}

		CellEntry getEntry(int cellId) {
			AtomicReferenceArray<CellEntry> segment = this.segments.get(cellId >>> SEGMENT_SHIFT);
			if (segment == null) {
				throw new IllegalArgumentException("Unknown " + this.label + " macro-cell handle id: " + cellId);
			}
			CellEntry entry = segment.get(cellId & SEGMENT_MASK);
			if (entry == null) {
				throw new IllegalArgumentException("Uninitialized " + this.label + " macro-cell handle id: " + cellId);
			}
			return entry;
		}

		int allocatedCount() {
			return this.nextId.get();
		}
	}
}
