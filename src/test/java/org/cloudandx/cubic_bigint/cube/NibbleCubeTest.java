package org.cloudandx.cubic_bigint.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import org.cloudandx.cubic_bigint.coord.BigMath;
import org.junit.jupiter.api.Test;

class NibbleCubeTest {
	@Test
	void evenAndOddNibblesDoNotCrossTalkAcrossAll4096Voxels() {
		NibbleCube nibbles = new NibbleCube(0);
		assertTrue(nibbles.isUniform());
		assertEquals(0, nibbles.uniformValue());

		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			int value = (i * 5 + 3) & 15;
			assertEquals(0, nibbles.set(i, value));
		}
		assertFalse(nibbles.isUniform());
		assertEquals(-1, nibbles.uniformValue());

		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			int expected = (i * 5 + 3) & 15;
			assertEquals(expected, nibbles.get(i));
		}

		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			nibbles.set(i, 15);
		}
		nibbles.compact();
		assertTrue(nibbles.isUniform());
		assertEquals(15, nibbles.uniformValue());
	}

	@Test
	void serializationIsCompactForUniformAndExactForDense() throws IOException {
		NibbleCube uniformSky = new NibbleCube(15);
		byte[] uniformBytes = encode(uniformSky);
		assertEquals(2, uniformBytes.length);
		NibbleCube decodedUniform = decode(uniformBytes);
		assertTrue(decodedUniform.isUniform());
		assertEquals(15, decodedUniform.get(15, 15, 15));

		NibbleCube dense = new NibbleCube(0);
		dense.set(0, 0, 0, 14);
		dense.set(1, 0, 0, 7);
		dense.set(15, 15, 15, 11);
		byte[] denseBytes = encode(dense);
		assertEquals(1 + NibbleCube.BYTE_LENGTH, denseBytes.length);

		NibbleCube decodedDense = decode(denseBytes);
		assertEquals(14, decodedDense.get(0, 0, 0));
		assertEquals(7, decodedDense.get(1, 0, 0));
		assertEquals(11, decodedDense.get(15, 15, 15));
		assertEquals(0, decodedDense.get(8, 8, 8));
	}

	@Test
	void invalidValuesThrow() {
		NibbleCube nibbles = new NibbleCube(0);
		assertThrows(IllegalArgumentException.class, () -> new NibbleCube(16));
		assertThrows(IllegalArgumentException.class, () -> nibbles.set(0, -1));
		assertThrows(IllegalArgumentException.class, () -> nibbles.set(0, 16));
		assertThrows(IndexOutOfBoundsException.class, () -> nibbles.get(4096));
	}

	private static byte[] encode(NibbleCube nibbles) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			nibbles.write(dos);
		}
		return baos.toByteArray();
	}

	private static NibbleCube decode(byte[] bytes) throws IOException {
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
			return NibbleCube.read(dis);
		}
	}
}
