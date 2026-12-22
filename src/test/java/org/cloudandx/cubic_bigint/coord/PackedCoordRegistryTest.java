package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

class PackedCoordRegistryTest {
	@Test
	void inlineSectionAndBlockHandlesMatchVanillaBitLayoutsExactly() {
		int[][] sectionCases = {
			{0, 0, 0},
			{-1, -1, -1},
			{1_875_011, 4, -6},
			{2_097_151, 7, -17},
			{-2_097_151, -524_288, -2_097_152},
			{2_097_151, 524_287, 2_097_151}
		};
		for (int[] c : sectionCases) {
			long packed = PackedCoordRegistry.packSection(c[0], c[1], c[2]);
			assertFalse(PackedCoordRegistry.isTaggedSection(packed));
			assertEquals(SectionPos.asLong(c[0], c[1], c[2]), packed);
			assertEquals(c[0], PackedCoordRegistry.unpackSectionX(packed));
			assertEquals(c[1], PackedCoordRegistry.unpackSectionY(packed));
			assertEquals(c[2], PackedCoordRegistry.unpackSectionZ(packed));
		}

		int[][] blockCases = {
			{0, 0, 0},
			{-1, -1, -1},
			{30_000_176, 64, -85},
			{33_554_416, 118, -269},
			{-33_554_431, -2_048, -33_554_432},
			{33_554_431, 2_047, 33_554_431}
		};
		for (int[] c : blockCases) {
			long packed = PackedCoordRegistry.packBlock(c[0], c[1], c[2]);
			assertFalse(PackedCoordRegistry.isTaggedBlock(packed));
			assertEquals(BlockPos.asLong(c[0], c[1], c[2]), packed);
			assertEquals(c[0], PackedCoordRegistry.unpackBlockX(packed));
			assertEquals(c[1], PackedCoordRegistry.unpackBlockY(packed));
			assertEquals(c[2], PackedCoordRegistry.unpackBlockZ(packed));
		}
	}

	@Test
	void sentinelsNeverCollideWithTaggedHandles() {
		assertFalse(PackedCoordRegistry.isTaggedSection(0L));
		assertFalse(PackedCoordRegistry.isTaggedSection(-1L));
		assertFalse(PackedCoordRegistry.isTaggedSection(Long.MAX_VALUE));
		assertFalse(PackedCoordRegistry.isTaggedSection(Long.MIN_VALUE));

		assertFalse(PackedCoordRegistry.isTaggedBlock(0L));
		assertFalse(PackedCoordRegistry.isTaggedBlock(-1L));
		assertFalse(PackedCoordRegistry.isTaggedBlock(Long.MAX_VALUE));
		assertFalse(PackedCoordRegistry.isTaggedBlock(Long.MIN_VALUE));

		// Reserved tag-prefix boundary coordinates must produce tagged handles distinct from Long.MIN_VALUE.
		long secBoundary = PackedCoordRegistry.packSection(-2_097_152, 0, 0);
		assertTrue(PackedCoordRegistry.isTaggedSection(secBoundary));
		assertNotEquals(Long.MIN_VALUE, secBoundary);
		assertEquals(-2_097_152, PackedCoordRegistry.unpackSectionX(secBoundary));
		assertEquals(0, PackedCoordRegistry.unpackSectionY(secBoundary));
		assertEquals(0, PackedCoordRegistry.unpackSectionZ(secBoundary));

		long blockBoundary = PackedCoordRegistry.packBlock(-33_554_432, 0, 0);
		assertTrue(PackedCoordRegistry.isTaggedBlock(blockBoundary));
		assertNotEquals(Long.MIN_VALUE, blockBoundary);
		assertEquals(-33_554_432, PackedCoordRegistry.unpackBlockX(blockBoundary));
		assertEquals(0, PackedCoordRegistry.unpackBlockY(blockBoundary));
		assertEquals(0, PackedCoordRegistry.unpackBlockZ(blockBoundary));
	}

	@Test
	void sectionPosCrossing2To25AndExtremeIntsRoundTripsLosslessly() {
		int[][] overflowSections = {
			{2_097_152, 7, -17},
			{2_097_153, 7, -17},
			{-2_097_152, -1, -1},
			{-2_097_153, 0, 2_097_152},
			{10_000_000, 600_000, -10_000_000},
			{0, 524_288, 0},
			{0, -524_289, 0},
			{Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE},
			{Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE},
			{Integer.MAX_VALUE, 0, Integer.MIN_VALUE}
		};

		for (int[] c : overflowSections) {
			long handle = PackedCoordRegistry.packSection(c[0], c[1], c[2]);
			assertTrue(PackedCoordRegistry.isTaggedSection(handle), "Expected tagged handle for " + c[0] + "," + c[1] + "," + c[2]);
			assertFalse(PackedCoordRegistry.isBigSection(handle));
			assertEquals(handle, PackedCoordRegistry.packSection(c[0], c[1], c[2]));
			assertEquals(c[0], PackedCoordRegistry.unpackSectionX(handle));
			assertEquals(c[1], PackedCoordRegistry.unpackSectionY(handle));
			assertEquals(c[2], PackedCoordRegistry.unpackSectionZ(handle));

			long zero = PackedCoordRegistry.sectionZeroNode(handle);
			assertEquals(PackedCoordRegistry.packSection(c[0], 0, c[2]), zero);
			assertEquals(c[0], PackedCoordRegistry.unpackSectionX(zero));
			assertEquals(0, PackedCoordRegistry.unpackSectionY(zero));
			assertEquals(c[2], PackedCoordRegistry.unpackSectionZ(zero));
		}

		// Crossing inline <-> tagged boundary in both directions must produce identical canonical handles.
		long left = PackedCoordRegistry.packSection(2_097_151, 7, -17);
		long right = PackedCoordRegistry.packSection(2_097_152, 7, -17);
		assertFalse(PackedCoordRegistry.isTaggedSection(left));
		assertTrue(PackedCoordRegistry.isTaggedSection(right));
		assertEquals(right, PackedCoordRegistry.offsetSection(left, 1, 0, 0));
		assertEquals(left, PackedCoordRegistry.offsetSection(right, -1, 0, 0));
		assertEquals(PackedCoordRegistry.packSection(2_097_153, 8, -16), PackedCoordRegistry.offsetSection(right, 1, 1, 1));
	}

	@Test
	void blockPosPast33MAndHighAltitudesRoundTripsAndPreservesFlatIndexAndSectionConversion() {
		int[][] overflowBlocks = {
			{33_554_432, 118, -269},
			{33_554_447, 118, -269},
			{-33_554_432, -64, 33_554_432},
			{0, 2_048, 0},
			{0, -2_049, 0},
			{100_000_000, 50_000, -100_000_000},
			{Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE},
			{Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}
		};

		for (int[] c : overflowBlocks) {
			long handle = PackedCoordRegistry.packBlock(c[0], c[1], c[2]);
			assertTrue(PackedCoordRegistry.isTaggedBlock(handle));
			assertEquals(handle, PackedCoordRegistry.packBlock(c[0], c[1], c[2]));
			assertEquals(c[0], PackedCoordRegistry.unpackBlockX(handle));
			assertEquals(c[1], PackedCoordRegistry.unpackBlockY(handle));
			assertEquals(c[2], PackedCoordRegistry.unpackBlockZ(handle));

			// BlockPos.getFlatIndex (node & -16L) must floor Y to a multiple of 16 while preserving X and Z.
			long flat = handle & -16L;
			assertTrue(PackedCoordRegistry.isTaggedBlock(flat));
			assertEquals(c[0], PackedCoordRegistry.unpackBlockX(flat));
			assertEquals(c[1] & ~15, PackedCoordRegistry.unpackBlockY(flat));
			assertEquals(c[2], PackedCoordRegistry.unpackBlockZ(flat));

			// SectionPos.blockToSection must convert losslessly to the exact section handle.
			long section = PackedCoordRegistry.blockNodeToSectionNode(handle);
			assertEquals(c[0] >> 4, PackedCoordRegistry.unpackSectionX(section));
			assertEquals(c[1] >> 4, PackedCoordRegistry.unpackSectionY(section));
			assertEquals(c[2] >> 4, PackedCoordRegistry.unpackSectionZ(section));
		}

		// Crossing inline <-> tagged boundary for BlockPos.
		long before = PackedCoordRegistry.packBlock(33_554_431, 100, -269);
		long after = PackedCoordRegistry.packBlock(33_554_432, 100, -269);
		assertEquals(after, PackedCoordRegistry.offsetBlock(before, 1, 0, 0));
		assertEquals(before, PackedCoordRegistry.offsetBlock(after, -1, 0, 0));
	}

	@Test
	void arbitraryPrecisionBigIntegerCoordinatesRoundTripAndOffsetCorrectly() {
		BigInteger hugeX = new BigInteger("100000000000000000000000000000000000000000000000000");
		BigInteger hugeY = new BigInteger("-98765432109876543210987654321");
		BigInteger hugeZ = new BigInteger("424242424242424242424242424242");

		long secHandle = PackedCoordRegistry.packSectionBig(hugeX, hugeY, hugeZ);
		assertTrue(PackedCoordRegistry.isTaggedSection(secHandle));
		assertTrue(PackedCoordRegistry.isBigSection(secHandle));
		assertEquals(new CubePos(hugeX, hugeY, hugeZ), PackedCoordRegistry.unpackSectionBig(secHandle));

		long secShifted = PackedCoordRegistry.offsetSection(secHandle, 1, -2, 3);
		assertEquals(
			new CubePos(hugeX.add(BigInteger.ONE), hugeY.subtract(BigInteger.TWO), hugeZ.add(BigInteger.valueOf(3))),
			PackedCoordRegistry.unpackSectionBig(secShifted)
		);

		long secZero = PackedCoordRegistry.sectionZeroNode(secHandle);
		assertEquals(new CubePos(hugeX, BigInteger.ZERO, hugeZ), PackedCoordRegistry.unpackSectionBig(secZero));

		long blockHandle = PackedCoordRegistry.packBlockBig(hugeX, hugeY, hugeZ);
		assertTrue(PackedCoordRegistry.isTaggedBlock(blockHandle));
		assertTrue(PackedCoordRegistry.isBigBlock(blockHandle));
		assertEquals(new BigBlockPos(hugeX, hugeY, hugeZ), PackedCoordRegistry.unpackBlockBig(blockHandle));

		long flatBig = blockHandle & -16L;
		assertEquals(
			new BigBlockPos(hugeX, hugeY.andNot(BigInteger.valueOf(15)), hugeZ),
			PackedCoordRegistry.unpackBlockBig(flatBig)
		);

		long derivedSection = PackedCoordRegistry.blockNodeToSectionNode(blockHandle);
		assertEquals(
			new CubePos(BigMath.floorDiv16(hugeX), BigMath.floorDiv16(hugeY), BigMath.floorDiv16(hugeZ)),
			PackedCoordRegistry.unpackSectionBig(derivedSection)
		);

		// Boundary transition: Integer.MAX_VALUE + 1 stepped down by 1 must normalize to the exact int handle.
		BigInteger justOverInt = BigInteger.valueOf((long) Integer.MAX_VALUE + 1L);
		long overHandle = PackedCoordRegistry.packSectionBig(justOverInt, BigInteger.ZERO, BigInteger.ZERO);
		assertTrue(PackedCoordRegistry.isBigSection(overHandle));
		long steppedBack = PackedCoordRegistry.offsetSection(overHandle, -1, 0, 0);
		assertFalse(PackedCoordRegistry.isBigSection(steppedBack));
		assertEquals(PackedCoordRegistry.packSection(Integer.MAX_VALUE, 0, 0), steppedBack);
	}

	@Test
	void macroCellAmortizationAndConcurrentSafetyHoldUnderLoad() throws Exception {
		int baseX = 50_000_000;
		int baseY = 64;
		int baseZ = -10_000_000;

		int cellsBefore = PackedCoordRegistry.allocatedBlockCells();
		for (int dx = 0; dx < 64; dx++) {
			for (int dy = 0; dy < 32; dy++) {
				for (int dz = 0; dz < 64; dz++) {
					long h = PackedCoordRegistry.packBlock(baseX + dx, baseY + dy, baseZ + dz);
					assertEquals(baseX + dx, PackedCoordRegistry.unpackBlockX(h));
				}
			}
		}
		int cellsAdded = PackedCoordRegistry.allocatedBlockCells() - cellsBefore;
		assertTrue(cellsAdded <= 8, "131,072 blocks in a 64x32x64 volume should allocate at most 8 macro-cells, got " + cellsAdded);

		// 8 concurrent threads packing overlapping macro-cells must observe identical deterministic handles.
		int threads = 8;
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Callable<long[]>> tasks = new ArrayList<>();
			for (int t = 0; t < threads; t++) {
				tasks.add(() -> {
					long[] results = new long[512];
					for (int i = 0; i < results.length; i++) {
						int sx = 3_000_000 + (i * 3);
						int sy = (i % 16) - 8;
						int sz = -3_000_000 + (i * 5);
						long h = PackedCoordRegistry.packSection(sx, sy, sz);
						assertEquals(sx, PackedCoordRegistry.unpackSectionX(h));
						assertEquals(sy, PackedCoordRegistry.unpackSectionY(h));
						assertEquals(sz, PackedCoordRegistry.unpackSectionZ(h));
						results[i] = h;
					}
					return results;
				});
			}

			List<Future<long[]>> futures = pool.invokeAll(tasks);
			long[] baseline = futures.getFirst().get();
			for (int t = 1; t < threads; t++) {
				long[] other = futures.get(t).get();
				for (int i = 0; i < baseline.length; i++) {
					assertEquals(baseline[i], other[i], "Concurrent handle mismatch at index " + i);
				}
			}
		} finally {
			pool.shutdownNow();
		}
	}
}
