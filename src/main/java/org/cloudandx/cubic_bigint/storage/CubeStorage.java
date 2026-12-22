package org.cloudandx.cubic_bigint.storage;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.cloudandx.cubic_bigint.coord.CubePos;

/** Persistence interface for raw serialized 16x16x16 cube payloads keyed by CubePos. */
public interface CubeStorage extends AutoCloseable {
	void save(CubePos pos, byte[] payload) throws IOException;

	void saveAll(Map<CubePos, byte[]> payloads) throws IOException;

	Optional<byte[]> load(CubePos pos) throws IOException;

	boolean exists(CubePos pos) throws IOException;

	boolean delete(CubePos pos) throws IOException;

	Set<CubePos> listStoredCubes() throws IOException;

	@Override
	void close() throws IOException;
}
