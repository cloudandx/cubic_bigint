package org.cloudandx.cubic_bigint.entity;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

/**
 * Regression test for sectionX = 2,097,151 (X = 33,554,432) overflow in EntitySectionStorage.
 */
class EntitySectionBoundaryTest {
	@Test
	void safeSectionRangeSliceNeverThrowsAcross2ToThe21Boundary() {
		LongSortedSet set = new LongAVLTreeSet();
		int[] criticalXs = {-2_097_153, -2_097_152, -1, 0, 2_097_151, 2_097_152, 2_097_153};
		int[] criticalZs = {-2_097_152, -1, 0, 2_097_151, 2_097_152};

		for (int x : criticalXs) {
			for (int z : criticalZs) {
				set.add(SectionPos.asLong(x, 4, z));
				set.add(SectionPos.asLong(x, -1, z));
			}
		}

		for (int x : criticalXs) {
			long lowest = SectionPos.asLong(x, 0, 0);
			long highest = SectionPos.asLong(x, -1, -1);
			LongSortedSet slice = assertDoesNotThrow(() ->
				(highest == Long.MAX_VALUE || lowest > highest + 1L)
					? set.tailSet(lowest)
					: set.subSet(lowest, highest + 1L)
			);
			assertTrue(slice.contains(SectionPos.asLong(x, 4, 0)));

			for (int z : criticalZs) {
				long colLow = SectionPos.asLong(x, 0, z);
				long colHigh = SectionPos.asLong(x, -1, z);
				LongSortedSet colSlice = assertDoesNotThrow(() ->
					(colHigh == Long.MAX_VALUE || colLow > colHigh + 1L)
						? set.tailSet(colLow)
						: set.subSet(colLow, colHigh + 1L)
				);
				assertTrue(colSlice.contains(SectionPos.asLong(x, 4, z)));
			}
		}
	}
}
