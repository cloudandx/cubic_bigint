package org.cloudandx.cubic_bigint.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;

import org.cloudandx.cubic_bigint.coord.BigMath;
import org.junit.jupiter.api.Test;

class PalettedStorageTest {
	private static final PalettedStorage.ValueCodec<String> STRING_CODEC = new PalettedStorage.ValueCodec<>() {
		@Override
		public void write(DataOutput out, String value) throws IOException {
			out.writeUTF(value);
		}

		@Override
		public String read(DataInput in) throws IOException {
			return in.readUTF();
		}
	};

	@Test
	void uniformPromotionUpgradesThroughAllBitTiersUpTo4096DistinctValues() {
		PalettedStorage<String> storage = new PalettedStorage<>(BigMath.CUBE_VOLUME, "air");
		assertTrue(storage.isUniform());
		assertEquals(0, storage.bitsPerEntry());
		assertEquals(1, storage.paletteSize());

		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			storage.set(i, "block_" + i);
		}

		assertFalse(storage.isUniform());
		assertEquals(12, storage.bitsPerEntry());
		assertEquals(BigMath.CUBE_VOLUME, storage.paletteSize());
		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			assertEquals("block_" + i, storage.get(i));
		}

		// Repeatedly overwriting one slot with brand-new states must reclaim dead palette entries.
		for (int extra = 0; extra < 100; extra++) {
			storage.set(0, "extra_" + extra);
		}
		assertEquals(12, storage.bitsPerEntry());
		assertEquals(BigMath.CUBE_VOLUME, storage.paletteSize());
		assertEquals("extra_99", storage.get(0));
	}

	@Test
	void compactShrinksBitWidthAndCollapsesBackToUniform() {
		PalettedStorage<String> storage = new PalettedStorage<>(BigMath.CUBE_VOLUME, "air");
		for (int i = 0; i < 30; i++) {
			storage.set(i, "stone_" + i);
		}
		assertEquals(8, storage.bitsPerEntry());

		for (int i = 2; i < 30; i++) {
			storage.set(i, "air");
		}
		storage.compact();
		assertEquals(2, storage.bitsPerEntry());
		assertEquals(3, storage.paletteSize());
		assertEquals("stone_0", storage.get(0));
		assertEquals("stone_1", storage.get(1));
		assertEquals("air", storage.get(2));

		storage.set(0, "air");
		storage.set(1, "air");
		storage.compact();
		assertTrue(storage.isUniform());
		assertEquals(0, storage.bitsPerEntry());
		assertEquals("air", storage.get(4095));
	}

	@Test
	void binaryRoundTripPreservesUniformAndPalettedContents() throws IOException {
		PalettedStorage<String> uniform = new PalettedStorage<>(64, "plains");
		PalettedStorage<String> uniformDecoded = roundTrip(uniform, 64);
		assertTrue(uniformDecoded.isUniform());
		assertEquals("plains", uniformDecoded.get(63));

		PalettedStorage<String> mixed = new PalettedStorage<>(BigMath.CUBE_VOLUME, "air");
		for (int i = 0; i < 500; i++) {
			mixed.set(i * 7, "mat_" + (i % 19));
		}
		PalettedStorage<String> copy = mixed.copy();
		copy.set(0, "changed");
		assertFalse("changed".equals(mixed.get(0)));

		PalettedStorage<String> decoded = roundTrip(mixed, BigMath.CUBE_VOLUME);
		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			assertEquals(mixed.get(i), decoded.get(i));
		}
	}

	@Test
	void outOfBoundsIndicesThrow() {
		PalettedStorage<String> storage = new PalettedStorage<>(64, "plains");
		assertThrows(IndexOutOfBoundsException.class, () -> storage.get(-1));
		assertThrows(IndexOutOfBoundsException.class, () -> storage.get(64));
		assertThrows(IndexOutOfBoundsException.class, () -> storage.set(64, "desert"));
	}

	private static PalettedStorage<String> roundTrip(PalettedStorage<String> input, int capacity) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			input.write(dos, STRING_CODEC);
		}
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
			return PalettedStorage.read(dis, capacity, STRING_CODEC);
		}
	}
}
