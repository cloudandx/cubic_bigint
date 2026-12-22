package org.cloudandx.cubic_bigint.cube;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigMath;

/**
 * 4-bit light storage for a 16x16x16 cube, staying uniform without allocating a 2048-byte array until values diverge.
 */
public final class NibbleCube {
	public static final int MAX_LIGHT = 15;
	public static final int BYTE_LENGTH = BigMath.CUBE_VOLUME / 2;

	private static final byte MODE_UNIFORM = 0;
	private static final byte MODE_ARRAY = 1;

	private byte uniformValue;
	private byte[] data;

	public NibbleCube() {
		this(0);
	}

	public NibbleCube(int initialLight) {
		validateLight(initialLight);
		this.uniformValue = (byte) initialLight;
	}

	private NibbleCube(byte[] rawData) {
		if (rawData.length != BYTE_LENGTH) {
			throw new IllegalArgumentException("Expected " + BYTE_LENGTH + " bytes, got " + rawData.length);
		}
		this.data = rawData;
	}

	public boolean isUniform() {
		return data == null;
	}

	/**
	 * Returns the uniform light level, or -1 if backed by a dense array.
	 */
	public int uniformValue() {
		return data == null ? (uniformValue & 0xF) : -1;
	}

	public int get(int localX, int localY, int localZ) {
		return get(BigMath.localIndex(localX, localY, localZ));
	}

	public int get(int index) {
		checkIndex(index);
		if (data == null) {
			return uniformValue & 0xF;
		}
		int byteIndex = index >>> 1;
		int b = data[byteIndex] & 0xFF;
		return (index & 1) == 0 ? (b & 0xF) : (b >>> 4);
	}

	public int set(int localX, int localY, int localZ, int value) {
		return set(BigMath.localIndex(localX, localY, localZ), value);
	}

	/**
	 * Sets the light level at index and returns the previous value.
	 */
	public int set(int index, int value) {
		checkIndex(index);
		validateLight(value);

		if (data == null) {
			int prev = uniformValue & 0xF;
			if (prev == value) {
				return prev;
			}
			inflateFromUniform();
		}

		int byteIndex = index >>> 1;
		int existing = data[byteIndex] & 0xFF;
		int prev;
		if ((index & 1) == 0) {
			prev = existing & 0xF;
			data[byteIndex] = (byte) ((existing & 0xF0) | value);
		} else {
			prev = existing >>> 4;
			data[byteIndex] = (byte) ((existing & 0x0F) | (value << 4));
		}
		return prev;
	}

	public void fill(int value) {
		validateLight(value);
		this.data = null;
		this.uniformValue = (byte) value;
	}

	/**
	 * Collapses the backing array back to uniform mode if all 4096 values match.
	 */
	public void compact() {
		if (data == null) {
			return;
		}
		byte firstByte = data[0];
		int low = firstByte & 0xF;
		int high = (firstByte >>> 4) & 0xF;
		if (low != high) {
			return;
		}
		for (int i = 1; i < BYTE_LENGTH; i++) {
			if (data[i] != firstByte) {
				return;
			}
		}
		this.uniformValue = (byte) low;
		this.data = null;
	}

	public NibbleCube copy() {
		if (data == null) {
			return new NibbleCube(uniformValue & 0xF);
		}
		return new NibbleCube(data.clone());
	}

	/**
	 * Returns a 2048-byte YZX nibble copy matching Minecraft's DataLayer layout.
	 */
	public byte[] copyRawBytes() {
		if (data != null) {
			return data.clone();
		}
		byte[] raw = new byte[BYTE_LENGTH];
		int v = uniformValue & 0xF;
		if (v != 0) {
			Arrays.fill(raw, (byte) ((v << 4) | v));
		}
		return raw;
	}

	/**
	 * Creates a NibbleCube from a 2048-byte YZX nibble array and compacts if uniform.
	 */
	public static NibbleCube fromRawBytes(byte[] rawBytes) {
		Objects.requireNonNull(rawBytes, "rawBytes");
		NibbleCube cube = new NibbleCube(rawBytes.clone());
		cube.compact();
		return cube;
	}

	public void write(DataOutput out) throws IOException {
		Objects.requireNonNull(out, "out");
		compact();
		if (data == null) {
			out.writeByte(MODE_UNIFORM);
			out.writeByte(uniformValue & 0xF);
		} else {
			out.writeByte(MODE_ARRAY);
			out.write(data);
		}
	}

	public static NibbleCube read(DataInput in) throws IOException {
		Objects.requireNonNull(in, "in");
		byte mode = in.readByte();
		if (mode == MODE_UNIFORM) {
			int value = in.readUnsignedByte();
			if (value > MAX_LIGHT) {
				throw new IOException("Invalid uniform light value: " + value);
			}
			return new NibbleCube(value);
		}
		if (mode == MODE_ARRAY) {
			byte[] raw = new byte[BYTE_LENGTH];
			in.readFully(raw);
			return new NibbleCube(raw);
		}
		throw new IOException("Invalid NibbleCube mode: " + mode);
	}

	private void inflateFromUniform() {
		int v = uniformValue & 0xF;
		byte packed = (byte) ((v << 4) | v);
		this.data = new byte[BYTE_LENGTH];
		if (packed != 0) {
			Arrays.fill(this.data, packed);
		}
	}

	private static void validateLight(int value) {
		if ((value & ~MAX_LIGHT) != 0) {
			throw new IllegalArgumentException("Light value out of range [0, 15]: " + value);
		}
	}

	private static void checkIndex(int index) {
		if ((index & ~(BigMath.CUBE_VOLUME - 1)) != 0) {
			throw new IndexOutOfBoundsException("Local cube index out of range [0, 4095]: " + index);
		}
	}
}
