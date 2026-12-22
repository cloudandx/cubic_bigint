package org.cloudandx.cubic_bigint.storage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.coord.CubePos;

/**
 * Disk-backed CubeStorage storing cubes in Zlib-compressed 8x8x8 cluster bucket files.
 * Each entry keeps its exact CubePos key, and writes go through temp files under striped locks.
 */
public final class BigCubeStorage implements CubeStorage {
	public static final int BUCKET_MAGIC = 0x43424942; // "CBIB"
	public static final int BUCKET_VERSION = 1;
	private static final int FLAG_ZLIB = 1;
	private static final int LOCK_STRIPES = 256;
	private static final int MAX_PAYLOAD_BYTES = 16 * 1024 * 1024;

	private final Path rootDir;
	private final ReadWriteLock[] locks;
	private final AtomicBoolean closed = new AtomicBoolean(false);

	public BigCubeStorage(Path rootDir) throws IOException {
		this.rootDir = Objects.requireNonNull(rootDir, "rootDir").toAbsolutePath().normalize();
		Files.createDirectories(this.rootDir);
		this.locks = new ReadWriteLock[LOCK_STRIPES];
		for (int i = 0; i < LOCK_STRIPES; i++) {
			this.locks[i] = new ReentrantReadWriteLock();
		}
	}

	public Path rootDir() {
		return rootDir;
	}

	public Path resolveBucketFile(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		return rootDir.resolve(ClusterPos.fromCube(pos).relativeBucketPath());
	}

	@Override
	public void save(CubePos pos, byte[] payload) throws IOException {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(payload, "payload");
		validatePayloadLength(payload.length);

		Path bucketFile = resolveBucketFile(pos);
		ReadWriteLock lock = lockFor(bucketFile);
		lock.writeLock().lock();
		try {
			Map<CubePos, byte[]> entries = readBucketUnlocked(bucketFile);
			entries.put(pos, payload.clone());
			writeBucketUnlocked(bucketFile, entries);
		} finally {
			lock.writeLock().unlock();
		}
	}

	@Override
	public void saveAll(Map<CubePos, byte[]> payloads) throws IOException {
		ensureOpen();
		Objects.requireNonNull(payloads, "payloads");
		if (payloads.isEmpty()) {
			return;
		}

		Map<Path, Map<CubePos, byte[]>> grouped = new HashMap<>();
		for (Map.Entry<CubePos, byte[]> entry : payloads.entrySet()) {
			CubePos pos = Objects.requireNonNull(entry.getKey(), "pos");
			byte[] data = Objects.requireNonNull(entry.getValue(), "payload");
			validatePayloadLength(data.length);
			Path bucketFile = resolveBucketFile(pos);
			grouped.computeIfAbsent(bucketFile, k -> new LinkedHashMap<>()).put(pos, data.clone());
		}

		for (Map.Entry<Path, Map<CubePos, byte[]>> bucketUpdate : grouped.entrySet()) {
			Path bucketFile = bucketUpdate.getKey();
			ReadWriteLock lock = lockFor(bucketFile);
			lock.writeLock().lock();
			try {
				Map<CubePos, byte[]> existing = readBucketUnlocked(bucketFile);
				existing.putAll(bucketUpdate.getValue());
				writeBucketUnlocked(bucketFile, existing);
			} finally {
				lock.writeLock().unlock();
			}
		}
	}

	@Override
	public Optional<byte[]> load(CubePos pos) throws IOException {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");

		Path bucketFile = resolveBucketFile(pos);
		ReadWriteLock lock = lockFor(bucketFile);
		lock.readLock().lock();
		try {
			Map<CubePos, byte[]> entries = readBucketUnlocked(bucketFile);
			byte[] data = entries.get(pos);
			return data == null ? Optional.empty() : Optional.of(data.clone());
		} finally {
			lock.readLock().unlock();
		}
	}

	@Override
	public boolean exists(CubePos pos) throws IOException {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");

		Path bucketFile = resolveBucketFile(pos);
		ReadWriteLock lock = lockFor(bucketFile);
		lock.readLock().lock();
		try {
			if (!Files.exists(bucketFile)) {
				return false;
			}
			return readBucketUnlocked(bucketFile).containsKey(pos);
		} finally {
			lock.readLock().unlock();
		}
	}

	@Override
	public boolean delete(CubePos pos) throws IOException {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");

		Path bucketFile = resolveBucketFile(pos);
		ReadWriteLock lock = lockFor(bucketFile);
		lock.writeLock().lock();
		try {
			if (!Files.exists(bucketFile)) {
				return false;
			}
			Map<CubePos, byte[]> entries = readBucketUnlocked(bucketFile);
			if (entries.remove(pos) == null) {
				return false;
			}
			if (entries.isEmpty()) {
				Files.deleteIfExists(bucketFile);
			} else {
				writeBucketUnlocked(bucketFile, entries);
			}
			return true;
		} finally {
			lock.writeLock().unlock();
		}
	}

	@Override
	public Set<CubePos> listStoredCubes() throws IOException {
		ensureOpen();
		Path bucketsRoot = rootDir.resolve("buckets");
		if (!Files.isDirectory(bucketsRoot)) {
			return Set.of();
		}

		List<Path> bucketFiles = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(bucketsRoot)) {
			walk.filter(Files::isRegularFile)
				.filter(path -> path.getFileName().toString().endsWith(".cbib"))
				.forEach(bucketFiles::add);
		}

		Set<CubePos> result = new HashSet<>();
		for (Path bucketFile : bucketFiles) {
			ReadWriteLock lock = lockFor(bucketFile);
			lock.readLock().lock();
			try {
				if (Files.exists(bucketFile)) {
					result.addAll(readBucketUnlocked(bucketFile).keySet());
				}
			} finally {
				lock.readLock().unlock();
			}
		}
		return result;
	}

	@Override
	public void close() {
		closed.set(true);
	}

	private ReadWriteLock lockFor(Path bucketFile) {
		int h = bucketFile.hashCode();
		h ^= (h >>> 16);
		return locks[h & (LOCK_STRIPES - 1)];
	}

	private void ensureOpen() {
		if (closed.get()) {
			throw new IllegalStateException("BigCubeStorage is closed: " + rootDir);
		}
	}

	private static void validatePayloadLength(int length) {
		if (length < 0 || length > MAX_PAYLOAD_BYTES) {
			throw new IllegalArgumentException("Cube payload size out of bounds: " + length);
		}
	}

	private static Map<CubePos, byte[]> readBucketUnlocked(Path bucketFile) throws IOException {
		if (!Files.exists(bucketFile)) {
			return new LinkedHashMap<>();
		}

		try (DataInputStream headerIn = new DataInputStream(new BufferedInputStream(Files.newInputStream(bucketFile)))) {
			int magic = headerIn.readInt();
			if (magic != BUCKET_MAGIC) {
				throw new IOException(String.format("Corrupt bucket magic in %s: 0x%08X", bucketFile, magic));
			}
			int version = headerIn.readUnsignedShort();
			if (version != BUCKET_VERSION) {
				throw new IOException("Unsupported bucket version " + version + " in " + bucketFile);
			}
			int flags = headerIn.readUnsignedShort();
			if ((flags & ~FLAG_ZLIB) != 0) {
				throw new IOException("Unknown bucket flags " + flags + " in " + bucketFile);
			}

			if ((flags & FLAG_ZLIB) != 0) {
				Inflater inflater = new Inflater();
				try (DataInputStream bodyIn = new DataInputStream(
					new BufferedInputStream(new InflaterInputStream(headerIn, inflater, 8192))
				)) {
					return readEntries(bodyIn, bucketFile);
				} finally {
					inflater.end();
				}
			}
			return readEntries(headerIn, bucketFile);
		}
	}

	private static Map<CubePos, byte[]> readEntries(DataInputStream bodyIn, Path bucketFile) throws IOException {
		int count = bodyIn.readInt();
		if (count < 0 || count > 65_536) {
			throw new IOException("Invalid bucket entry count " + count + " in " + bucketFile);
		}

		Map<CubePos, byte[]> entries = new LinkedHashMap<>(count);
		for (int i = 0; i < count; i++) {
			CubePos pos = BigCoordCodecs.readCubePos(bodyIn);
			int len = bodyIn.readInt();
			if (len < 0 || len > MAX_PAYLOAD_BYTES) {
				throw new IOException("Invalid entry payload length " + len + " in " + bucketFile);
			}
			byte[] payload = new byte[len];
			bodyIn.readFully(payload);
			entries.put(pos, payload);
		}
		return entries;
	}

	private static void writeBucketUnlocked(Path bucketFile, Map<CubePos, byte[]> entries) throws IOException {
		Path parent = bucketFile.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tempFile = bucketFile.resolveSibling(bucketFile.getFileName() + ".tmp");

		boolean moved = false;
		try {
			Deflater deflater = new Deflater(Deflater.BEST_SPEED);
			try (BufferedOutputStream fileOut = new BufferedOutputStream(Files.newOutputStream(tempFile))) {
				fileOut.write((BUCKET_MAGIC >>> 24) & 0xFF);
				fileOut.write((BUCKET_MAGIC >>> 16) & 0xFF);
				fileOut.write((BUCKET_MAGIC >>> 8) & 0xFF);
				fileOut.write(BUCKET_MAGIC & 0xFF);
				fileOut.write((BUCKET_VERSION >>> 8) & 0xFF);
				fileOut.write(BUCKET_VERSION & 0xFF);
				fileOut.write((FLAG_ZLIB >>> 8) & 0xFF);
				fileOut.write(FLAG_ZLIB & 0xFF);

				try (DataOutputStream bodyOut = new DataOutputStream(new DeflaterOutputStream(fileOut, deflater, 8192))) {
					bodyOut.writeInt(entries.size());
					for (Map.Entry<CubePos, byte[]> entry : entries.entrySet()) {
						BigCoordCodecs.writeCubePos(bodyOut, entry.getKey());
						byte[] payload = entry.getValue();
						bodyOut.writeInt(payload.length);
						bodyOut.write(payload);
					}
					bodyOut.flush();
				}
			} finally {
				deflater.end();
			}

			try {
				Files.move(tempFile, bucketFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException ex) {
				Files.move(tempFile, bucketFile, StandardCopyOption.REPLACE_EXISTING);
			}
			moved = true;
		} finally {
			if (!moved) {
				Files.deleteIfExists(tempFile);
			}
		}
	}
}
