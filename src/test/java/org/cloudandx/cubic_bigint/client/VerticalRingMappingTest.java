package org.cloudandx.cubic_bigint.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Tests vertical ring-buffer slot mapping used by RotatingSectionStorageMixin.
 */
class VerticalRingMappingTest {
	@Test
	void verticalRingMappingIsBijectiveAndPreservesUnchangedSlotsAcrossSlides() {
		int gridHeight = 24;
		int[] cameraSectionYs = {-500, -10, -4, 0, 4, 20, 21, 22, 1000};

		for (int centerY : cameraSectionYs) {
			int minY = centerY - (gridHeight / 2);
			int maxY = minY + gridHeight - 1;
			int[] slotSectionY = new int[gridHeight];
			Set<Integer> covered = new HashSet<>();

			for (int gridY = 0; gridY < gridHeight; gridY++) {
				int ringSectionY = minY + Math.floorMod(gridY - minY, gridHeight);
				assertTrue(ringSectionY >= minY && ringSectionY <= maxY);
				slotSectionY[gridY] = ringSectionY;
				covered.add(ringSectionY);
				assertEquals(gridY, Math.floorMod(ringSectionY, gridHeight));
			}

			assertEquals(gridHeight, covered.size());
			for (int sectionY = minY; sectionY <= maxY; sectionY++) {
				int lookupSlot = Math.floorMod(sectionY, gridHeight);
				assertEquals(sectionY, slotSectionY[lookupSlot]);
			}
		}

		// Sliding up by 1 section (e.g. Y=320 -> Y=336) must reuse exactly 1 slot and keep the other 23 untouched.
		int prevMin = 20 - 12;
		int nextMin = 21 - 12;
		int changed = 0;
		for (int gridY = 0; gridY < gridHeight; gridY++) {
			int prevSecY = prevMin + Math.floorMod(gridY - prevMin, gridHeight);
			int nextSecY = nextMin + Math.floorMod(gridY - nextMin, gridHeight);
			if (prevSecY != nextSecY) {
				changed++;
			}
		}
		assertEquals(1, changed);
	}
}
