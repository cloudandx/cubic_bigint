package org.cloudandx.cubic_bigint.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import net.minecraft.nbt.CompoundTag;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.CubeStatus;
import org.cloudandx.cubic_bigint.cube.PalettedStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BigCubeStorageTest {
	private static final PalettedStorage.ValueCodec<String> UTF_CODEC = new PalettedStorage.ValueCodec<>() {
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
	void pathLengthStaysFixedEvenAtThousandDigitCoordinates(@TempDir Path tempDir) throws IOException {
		BigInteger thousandDigits = BigInteger.TEN.pow(1000).add(BigInteger.valueOf(777));
		CubePos farPos = CubePos.of(thousandDigits, thousandDigits.negate(), thousandDigits);

		String relPath = ClusterPos.fromCube(farPos).relativeBucketPath();
		assertEquals(51, relPath.length());

		try (BigCubeStorage storage = new BigCubeStorage(tempDir)) {
			byte[] payload = "far-world-cube-payload".getBytes(StandardCharsets.UTF_8);
			storage.save(farPos, payload);

			assertTrue(storage.exists(farPos));
			assertArrayEquals(payload, storage.load(farPos).orElseThrow());
			assertEquals(Set.of(farPos), storage.listStoredCubes());
		}
	}

	@Test
	void clusteringGroups8x8x8CubesAndCleansUpEmptyBucketsOnDelete(@TempDir Path tempDir) throws IOException {
		try (BigCubeStorage storage = new BigCubeStorage(tempDir)) {
			CubePos c0 = CubePos.of(0, 0, 0);
			CubePos c1 = CubePos.of(7, 7, 7);
			CubePos nextCluster = CubePos.of(8, 0, 0);
			CubePos negCluster = CubePos.of(-1, -1, -1);

			assertEquals(storage.resolveBucketFile(c0), storage.resolveBucketFile(c1));
			assertNotEquals(storage.resolveBucketFile(c0), storage.resolveBucketFile(nextCluster));
			assertNotEquals(storage.resolveBucketFile(c0), storage.resolveBucketFile(negCluster));

			Map<CubePos, byte[]> batch = new LinkedHashMap<>();
			batch.put(c0, new byte[]{1, 2, 3});
			batch.put(c1, new byte[]{4, 5, 6});
			batch.put(negCluster, new byte[]{7, 8, 9});
			storage.saveAll(batch);

			Path cluster0File = storage.resolveBucketFile(c0);
			assertTrue(Files.exists(cluster0File));
			assertArrayEquals(new byte[]{1, 2, 3}, storage.load(c0).orElseThrow());
			assertArrayEquals(new byte[]{4, 5, 6}, storage.load(c1).orElseThrow());
			assertArrayEquals(new byte[]{7, 8, 9}, storage.load(negCluster).orElseThrow());

			assertTrue(storage.delete(c0));
			assertFalse(storage.exists(c0));
			assertTrue(Files.exists(cluster0File));
			assertTrue(storage.exists(c1));

			assertTrue(storage.delete(c1));
			assertFalse(storage.exists(c1));
			assertFalse(Files.exists(cluster0File));
			assertFalse(storage.delete(c1));
		}
	}

	@Test
	void typedStorageRoundTripsFullCubeAndClearsDirtyFlag(@TempDir Path tempDir) throws IOException {
		CubeCodec<String, String> codec = new CubeCodec<>("minecraft:air", UTF_CODEC, UTF_CODEC);
		BigInteger huge = BigInteger.TEN.pow(500);
		CubePos pos = CubePos.of(huge, BigInteger.valueOf(-128), huge.negate());

		try (TypedCubeStorage<String, String> storage = new TypedCubeStorage<>(new BigCubeStorage(tempDir), codec)) {
			CubeData<String, String> cube = new CubeData<>(pos, "minecraft:air", "minecraft:plains");
			cube.setStatus(CubeStatus.LIT);
			cube.setBlock(3, 4, 5, "minecraft:diamond_ore");
			cube.setBlockLight(3, 5, 5, 11);
			cube.setSkyLight(3, 15, 5, 15);
			CompoundTag sign = new CompoundTag();
			sign.putString("text", "deep world");
			cube.setBlockEntityTag(3, 4, 5, sign);
			assertTrue(cube.isDirty());

			storage.saveCube(cube);
			assertFalse(cube.isDirty());

			CubeData<String, String> loaded = storage.loadCube(pos).orElseThrow();
			assertEquals(pos, loaded.pos());
			assertEquals(CubeStatus.LIT, loaded.status());
			assertEquals("minecraft:diamond_ore", loaded.getBlock(3, 4, 5));
			assertEquals(11, loaded.getBlockLight(3, 5, 5));
			assertEquals(15, loaded.getSkyLight(3, 15, 5));
			assertEquals("deep world", loaded.getBlockEntityTag(3, 4, 5).orElseThrow().getString("text").orElseThrow());
			assertFalse(loaded.isDirty());
		}
	}

	@Test
	void concurrentReadsAndWritesAcrossSharedAndDistinctBucketsSucceed(@TempDir Path tempDir) throws Exception {
		BigInteger base = BigInteger.TEN.pow(80);
		try (BigCubeStorage storage = new BigCubeStorage(tempDir)) {
			ExecutorService pool = Executors.newFixedThreadPool(8);
			try {
				List<Callable<Void>> tasks = new ArrayList<>();
				for (int t = 0; t < 8; t++) {
					final int threadId = t;
					tasks.add(() -> {
						for (int i = 0; i < 20; i++) {
							CubePos pos = CubePos.of(
								base.add(BigInteger.valueOf(threadId * 2L + (i % 2))),
								BigInteger.valueOf(i),
								base.negate()
							);
							byte[] payload = ("t" + threadId + "_" + i).getBytes(StandardCharsets.UTF_8);
							storage.save(pos, payload);
							assertArrayEquals(payload, storage.load(pos).orElseThrow());
						}
						return null;
					});
				}
				List<Future<Void>> futures = pool.invokeAll(tasks);
				for (Future<Void> future : futures) {
					future.get();
				}
			} finally {
				pool.shutdownNow();
			}

			assertEquals(160, storage.listStoredCubes().size());
		}
	}

	@Test
	void closedStorageRejectsFurtherOperations(@TempDir Path tempDir) throws IOException {
		BigCubeStorage storage = new BigCubeStorage(tempDir);
		storage.close();
		assertThrows(IllegalStateException.class, () -> storage.exists(CubePos.ZERO));
	}
}
