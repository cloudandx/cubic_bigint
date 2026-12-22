package org.cloudandx.cubic_bigint.cube;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Paletted bit-packed storage for fixed-size 3D cube grids, staying uniform without backing arrays until distinct values are added.
 *
 * @param <T> value type stored in the grid
 */
public final class PalettedStorage<T> {
	private static final byte MODE_UNIFORM = 0;
	private static final byte MODE_PALETTED = 1;
	private static final int[] BIT_TIERS = {1, 2, 4, 8, 12, 16};

	/**
	 * Binary serializer for individual palette entries.
	 */
	public interface ValueCodec<T> {
		void write(DataOutput out, T value) throws IOException;

		T read(DataInput in) throws IOException;
	}

	private final int capacity;

	// Uniform mode state (active when data == null).
	private T singleValue;

	// Indirect paletted mode state (active when data != null).
	private List<T> palette;
	private Map<T, Integer> indexByValue;
	private int bitsPerEntry;
	private int entriesPerLong;
	private long entryMask;
	private long[] data;

	public PalettedStorage(int capacity, T initialValue) {
		if (capacity <= 0 || capacity > 65_536) {
			throw new IllegalArgumentException("Capacity out of range [1, 65536]: " + capacity);
		}
		this.capacity = capacity;
		this.singleValue = Objects.requireNonNull(initialValue, "initialValue");
	}

	public int capacity() {
		return capacity;
	}

	public boolean isUniform() {
		return data == null;
	}

	public int paletteSize() {
		return isUniform() ? 1 : palette.size();
	}

	public int bitsPerEntry() {
		return isUniform() ? 0 : bitsPerEntry;
	}

	public T get(int index) {
		checkIndex(index);
		if (isUniform()) {
			return singleValue;
		}
		return palette.get(readRaw(index));
	}

	/**
	 * Replaces the entry at index and returns the previous value.
	 */
	public T set(int index, T value) {
		checkIndex(index);
		Objects.requireNonNull(value, "value");

		if (isUniform()) {
			if (singleValue.equals(value)) {
				return singleValue;
			}
			T previous = singleValue;
			promoteFromUniform(value);
			writeRaw(index, 1);
			return previous;
		}

		int prevId = readRaw(index);
		T previous = palette.get(prevId);
		if (previous.equals(value)) {
			return previous;
		}

		int newId = idFor(value);
		writeRaw(index, newId);
		if (palette.size() > capacity) {
			compact();
		}
		return previous;
	}

	/**
	 * Resets every slot to value and releases backing arrays.
	 */
	public void fill(T value) {
		this.singleValue = Objects.requireNonNull(value, "value");
		this.palette = null;
		this.indexByValue = null;
		this.bitsPerEntry = 0;
		this.entriesPerLong = 0;
		this.entryMask = 0L;
		this.data = null;
	}

	/**
	 * Drops unreferenced palette entries, shrinks bit width, and collapses to uniform mode if one value remains.
	 */
	public void compact() {
		if (isUniform()) {
			return;
		}

		int oldPaletteSize = palette.size();
		int[] remap = new int[oldPaletteSize];
		Arrays.fill(remap, -1);

		List<T> newPalette = new ArrayList<>();
		for (int i = 0; i < capacity; i++) {
			int oldId = readRaw(i);
			if (remap[oldId] == -1) {
				remap[oldId] = newPalette.size();
				newPalette.add(palette.get(oldId));
			}
		}

		if (newPalette.size() == 1) {
			fill(newPalette.getFirst());
			return;
		}

		int targetBits = chooseBits(newPalette.size());
		if (newPalette.size() == oldPaletteSize && targetBits == bitsPerEntry) {
			return;
		}

		int newEntriesPerLong = 64 / targetBits;
		long newMask = (1L << targetBits) - 1L;
		long[] newData = new long[wordCount(capacity, newEntriesPerLong)];

		for (int i = 0; i < capacity; i++) {
			int mappedId = remap[readRaw(i)];
			int wordIndex = i / newEntriesPerLong;
			int bitOffset = (i - wordIndex * newEntriesPerLong) * targetBits;
			newData[wordIndex] |= ((long) mappedId & newMask) << bitOffset;
		}

		Map<T, Integer> newIndexMap = new HashMap<>(newPalette.size() * 2);
		for (int i = 0; i < newPalette.size(); i++) {
			newIndexMap.put(newPalette.get(i), i);
		}

		this.palette = newPalette;
		this.indexByValue = newIndexMap;
		this.bitsPerEntry = targetBits;
		this.entriesPerLong = newEntriesPerLong;
		this.entryMask = newMask;
		this.data = newData;
	}

	public PalettedStorage<T> copy() {
		if (isUniform()) {
			return new PalettedStorage<>(capacity, singleValue);
		}
		PalettedStorage<T> clone = new PalettedStorage<>(capacity, palette.getFirst());
		clone.singleValue = null;
		clone.palette = new ArrayList<>(palette);
		clone.indexByValue = new HashMap<>(indexByValue);
		clone.bitsPerEntry = bitsPerEntry;
		clone.entriesPerLong = entriesPerLong;
		clone.entryMask = entryMask;
		clone.data = data.clone();
		return clone;
	}

	/**
	 * Compacts and writes this storage to out.
	 */
	public void write(DataOutput out, ValueCodec<T> codec) throws IOException {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(codec, "codec");
		compact();

		if (isUniform()) {
			out.writeByte(MODE_UNIFORM);
			codec.write(out, singleValue);
			return;
		}

		out.writeByte(MODE_PALETTED);
		out.writeByte(bitsPerEntry);
		out.writeInt(palette.size());
		for (T entry : palette) {
			codec.write(out, entry);
		}
		out.writeInt(data.length);
		for (long word : data) {
			out.writeLong(word);
		}
	}

	public static <T> PalettedStorage<T> read(DataInput in, int capacity, ValueCodec<T> codec) throws IOException {
		Objects.requireNonNull(in, "in");
		Objects.requireNonNull(codec, "codec");
		byte mode = in.readByte();
		if (mode == MODE_UNIFORM) {
			T value = Objects.requireNonNull(codec.read(in), "Decoded uniform value must not be null");
			return new PalettedStorage<>(capacity, value);
		}
		if (mode != MODE_PALETTED) {
			throw new IOException("Invalid PalettedStorage mode: " + mode);
		}

		int bits = in.readUnsignedByte();
		if (!isSupportedBits(bits)) {
			throw new IOException("Unsupported PalettedStorage bitsPerEntry: " + bits);
		}

		int paletteSize = in.readInt();
		int maxPaletteForBits = 1 << bits;
		if (paletteSize <= 0 || paletteSize > capacity || paletteSize > maxPaletteForBits) {
			throw new IOException("Invalid PalettedStorage palette size: " + paletteSize + " for bits=" + bits);
		}

		List<T> palette = new ArrayList<>(paletteSize);
		Map<T, Integer> indexMap = new HashMap<>(paletteSize * 2);
		for (int i = 0; i < paletteSize; i++) {
			T value = Objects.requireNonNull(codec.read(in), "Decoded palette value must not be null");
			palette.add(value);
			indexMap.put(value, i);
		}

		int entriesPerLong = 64 / bits;
		int expectedWords = wordCount(capacity, entriesPerLong);
		int wordLength = in.readInt();
		if (wordLength != expectedWords) {
			throw new IOException("Unexpected PalettedStorage word count: " + wordLength + " (expected " + expectedWords + ")");
		}

		long[] words = new long[wordLength];
		for (int i = 0; i < wordLength; i++) {
			words[i] = in.readLong();
		}

		long mask = (1L << bits) - 1L;
		for (int i = 0; i < capacity; i++) {
			int wordIndex = i / entriesPerLong;
			int bitOffset = (i - wordIndex * entriesPerLong) * bits;
			int id = (int) ((words[wordIndex] >>> bitOffset) & mask);
			if (id >= paletteSize) {
				throw new IOException("Palette index " + id + " out of bounds for palette size " + paletteSize);
			}
		}

		PalettedStorage<T> storage = new PalettedStorage<>(capacity, palette.getFirst());
		storage.singleValue = null;
		storage.palette = palette;
		storage.indexByValue = indexMap;
		storage.bitsPerEntry = bits;
		storage.entriesPerLong = entriesPerLong;
		storage.entryMask = mask;
		storage.data = words;
		return storage;
	}

	private void promoteFromUniform(T secondValue) {
		this.palette = new ArrayList<>(4);
		this.palette.add(singleValue);
		this.palette.add(secondValue);
		this.indexByValue = new HashMap<>(8);
		this.indexByValue.put(singleValue, 0);
		this.indexByValue.put(secondValue, 1);
		this.singleValue = null;
		this.bitsPerEntry = 1;
		this.entriesPerLong = 64;
		this.entryMask = 1L;
		this.data = new long[wordCount(capacity, 64)];
	}

	private int idFor(T value) {
		Integer existing = indexByValue.get(value);
		if (existing != null) {
			return existing;
		}
		int newId = palette.size();
		if (newId >= (1 << bitsPerEntry)) {
			resizeBits(chooseBits(newId + 1));
		}
		palette.add(value);
		indexByValue.put(value, newId);
		return newId;
	}

	private void resizeBits(int newBits) {
		int newEntriesPerLong = 64 / newBits;
		long newMask = (1L << newBits) - 1L;
		long[] newData = new long[wordCount(capacity, newEntriesPerLong)];

		for (int i = 0; i < capacity; i++) {
			int id = readRaw(i);
			int wordIndex = i / newEntriesPerLong;
			int bitOffset = (i - wordIndex * newEntriesPerLong) * newBits;
			newData[wordIndex] |= ((long) id & newMask) << bitOffset;
		}

		this.bitsPerEntry = newBits;
		this.entriesPerLong = newEntriesPerLong;
		this.entryMask = newMask;
		this.data = newData;
	}

	private int readRaw(int index) {
		int wordIndex = index / entriesPerLong;
		int bitOffset = (index - wordIndex * entriesPerLong) * bitsPerEntry;
		return (int) ((data[wordIndex] >>> bitOffset) & entryMask);
	}

	private void writeRaw(int index, int paletteId) {
		int wordIndex = index / entriesPerLong;
		int bitOffset = (index - wordIndex * entriesPerLong) * bitsPerEntry;
		data[wordIndex] = (data[wordIndex] & ~(entryMask << bitOffset)) | (((long) paletteId & entryMask) << bitOffset);
	}

	private void checkIndex(int index) {
		if (index < 0 || index >= capacity) {
			throw new IndexOutOfBoundsException("Index " + index + " out of bounds for capacity " + capacity);
		}
	}

	private static int chooseBits(int paletteSize) {
		for (int tier : BIT_TIERS) {
			if ((1 << tier) >= paletteSize) {
				return tier;
			}
		}
		throw new IllegalStateException("Palette size exceeds maximum capacity: " + paletteSize);
	}

	private static boolean isSupportedBits(int bits) {
		for (int tier : BIT_TIERS) {
			if (tier == bits) {
				return true;
			}
		}
		return false;
	}

	private static int wordCount(int capacity, int entriesPerLong) {
		return (capacity + entriesPerLong - 1) / entriesPerLong;
	}
}
