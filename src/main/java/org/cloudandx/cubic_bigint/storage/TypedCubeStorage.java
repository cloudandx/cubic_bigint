package org.cloudandx.cubic_bigint.storage;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.CubeData;

/** Typed CubeStorage wrapper that encodes and decodes cubes with a CubeCodec. */
public final class TypedCubeStorage<B, M> implements AutoCloseable {
	private final CubeStorage backing;
	private final CubeCodec<B, M> codec;

	public TypedCubeStorage(CubeStorage backing, CubeCodec<B, M> codec) {
		this.backing = Objects.requireNonNull(backing, "backing");
		this.codec = Objects.requireNonNull(codec, "codec");
	}

	public void saveCube(CubeData<B, M> cube) throws IOException {
		Objects.requireNonNull(cube, "cube");
		byte[] encoded = codec.encodeToBytes(cube);
		backing.save(cube.pos(), encoded);
		cube.clearDirty();
	}

	public void saveCubes(Collection<CubeData<B, M>> cubes) throws IOException {
		Objects.requireNonNull(cubes, "cubes");
		if (cubes.isEmpty()) {
			return;
		}
		Map<CubePos, byte[]> encodedBatch = new LinkedHashMap<>(cubes.size());
		for (CubeData<B, M> cube : cubes) {
			Objects.requireNonNull(cube, "cube");
			encodedBatch.put(cube.pos(), codec.encodeToBytes(cube));
		}
		backing.saveAll(encodedBatch);
		for (CubeData<B, M> cube : cubes) {
			cube.clearDirty();
		}
	}

	public Optional<CubeData<B, M>> loadCube(CubePos pos) throws IOException {
		Optional<byte[]> raw = backing.load(pos);
		if (raw.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(codec.decodeFromBytes(raw.get()));
	}

	public boolean exists(CubePos pos) throws IOException {
		return backing.exists(pos);
	}

	public boolean deleteCube(CubePos pos) throws IOException {
		return backing.delete(pos);
	}

	public Set<CubePos> listStoredCubes() throws IOException {
		return backing.listStoredCubes();
	}

	@Override
	public void close() throws IOException {
		backing.close();
	}
}
