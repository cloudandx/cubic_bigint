package org.cloudandx.cubic_bigint.light;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import org.junit.jupiter.api.Test;

class CubicLevelLightEngineTest {
	private record MockBlock(int opacity, int emission, boolean blocksSky) {
		static final MockBlock AIR = new MockBlock(0, 0, false);
		static final MockBlock STONE = new MockBlock(15, 0, true);
		static final MockBlock GLASS = new MockBlock(0, 0, false);
		static final MockBlock TINTED_GLASS = new MockBlock(15, 0, true);
		static final MockBlock WATER = new MockBlock(1, 0, true);
		static final MockBlock TORCH = new MockBlock(0, 14, false);
		static final MockBlock GLOWSTONE = new MockBlock(15, 15, true);
	}

	private static final class MockWorld implements CubicLevelLightEngine.BlockSource {
		private final Map<Long, Map<Integer, MockBlock[]>> chunks = new HashMap<>();
		final Set<SectionPos> skyNotifications = new HashSet<>();
		final Set<SectionPos> blockNotifications = new HashSet<>();

		void addChunk(int chunkX, int chunkZ) {
			chunks.computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), k -> new HashMap<>());
		}

		void setBlock(int x, int y, int z, MockBlock block) {
			int cx = x >> 4;
			int sy = y >> 4;
			int cz = z >> 4;
			Map<Integer, MockBlock[]> sections = chunks.computeIfAbsent(ChunkPos.pack(cx, cz), k -> new HashMap<>());
			MockBlock[] arr = sections.computeIfAbsent(sy, k -> {
				MockBlock[] empty = new MockBlock[4096];
				java.util.Arrays.fill(empty, MockBlock.AIR);
				return empty;
			});
			arr[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)] = block;
		}

		MockBlock getBlock(int x, int y, int z) {
			Map<Integer, MockBlock[]> sections = chunks.get(ChunkPos.pack(x >> 4, z >> 4));
			if (sections == null) {
				return MockBlock.STONE;
			}
			MockBlock[] arr = sections.get(y >> 4);
			if (arr == null) {
				return MockBlock.AIR;
			}
			return arr[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)];
		}

		@Override
		public boolean hasChunk(int chunkX, int chunkZ) {
			return chunks.containsKey(ChunkPos.pack(chunkX, chunkZ));
		}

		@Override
		public IntList nonEmptySectionYs(int chunkX, int chunkZ) {
			Map<Integer, MockBlock[]> sections = chunks.get(ChunkPos.pack(chunkX, chunkZ));
			if (sections == null) {
				return IntList.of();
			}
			IntArrayList list = new IntArrayList();
			for (Map.Entry<Integer, MockBlock[]> e : sections.entrySet()) {
				if (!isArrayEmpty(e.getValue())) {
					list.add(e.getKey().intValue());
				}
			}
			return list;
		}

		@Override
		public boolean isSectionEmpty(int chunkX, int sectionY, int chunkZ) {
			Map<Integer, MockBlock[]> sections = chunks.get(ChunkPos.pack(chunkX, chunkZ));
			if (sections == null) {
				return true;
			}
			MockBlock[] arr = sections.get(sectionY);
			return arr == null || isArrayEmpty(arr);
		}

		@Override
		public int getEmission(int blockX, int blockY, int blockZ) {
			return getBlock(blockX, blockY, blockZ).emission();
		}

		@Override
		public int getSimpleOpacity(int blockX, int blockY, int blockZ) {
			return getBlock(blockX, blockY, blockZ).opacity();
		}

		@Override
		public boolean blocksDirectSkyLight(int blockX, int blockY, int blockZ) {
			return getBlock(blockX, blockY, blockZ).blocksSky();
		}

		@Override
		public int getDirectionalDampening(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, Direction dir) {
			return getBlock(toX, toY, toZ).opacity();
		}

		@Override
		public void onLightUpdate(LightLayer layer, SectionPos sectionPos) {
			if (layer == LightLayer.SKY) {
				skyNotifications.add(sectionPos);
			} else {
				blockNotifications.add(sectionPos);
			}
		}

		private static boolean isArrayEmpty(MockBlock[] arr) {
			for (MockBlock b : arr) {
				if (b != MockBlock.AIR) {
					return false;
				}
			}
			return true;
		}
	}

	@Test
	void undergroundCaveIsDarkWhileOpenSkyIsBright() {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		// Solid stone ceiling at Y = 60 across the entire chunk, hollow cave below at Y = 10..59.
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setBlock(x, 60, z, MockBlock.STONE);
				world.setBlock(x, 9, z, MockBlock.STONE);
			}
		}

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();

		assertEquals(15, engine.getSkyLight(new BlockPos(8, 61, 8)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 200, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 59, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 30, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 10, 8)));
		assertEquals(OptionalInt.of(60), engine.getHighestOccluderY(8, 8));
	}

	@Test
	void enclosedRoomAtY400IsPitchBlackAndTorchEmitsAndClearsWithoutGhostLight() {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		// Ground far below at Y = 64.
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setBlock(x, 64, z, MockBlock.STONE);
			}
		}

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();

		// Open sky at Y = 402 before building the box.
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 402, 8)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 65, 8)));

		// Build a sealed 5x5x5 obsidian box at X=6..10, Y=400..404, Z=6..10.
		for (int x = 6; x <= 10; x++) {
			for (int y = 400; y <= 404; y++) {
				for (int z = 6; z <= 10; z++) {
					boolean shell = x == 6 || x == 10 || y == 400 || y == 404 || z == 6 || z == 10;
					if (shell) {
						world.setBlock(x, y, z, MockBlock.STONE);
						engine.checkBlock(new BlockPos(x, y, z));
					}
				}
			}
		}
		engine.runLightUpdates();

		// Sealed interior at Y = 402 must be pitch dark (0), while outside at Y = 405 remains bright (15).
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 402, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(7, 401, 7)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 405, 8)));
		assertEquals(OptionalInt.of(404), engine.getHighestOccluderY(8, 8));

		// Extra section Y = 25 (Y=400..415) must be exported for packet sync beyond vanilla [-5, 21).
		IntSet extraSky = engine.getExtraSectionYs(new ChunkPos(0, 0), LightLayer.SKY, -5, 21);
		assertTrue(extraSky.contains(25));

		// Place a torch inside the dark room at (8, 401, 8).
		BlockPos torchPos = new BlockPos(8, 401, 8);
		world.setBlock(8, 401, 8, MockBlock.TORCH);
		engine.checkBlock(torchPos);
		engine.runLightUpdates();

		assertEquals(14, engine.getBlockLight(torchPos));
		assertEquals(13, engine.getBlockLight(new BlockPos(8, 402, 8)));
		assertEquals(12, engine.getBlockLight(new BlockPos(7, 402, 8)));
		assertEquals(14, engine.getRawBrightness(torchPos, 0));

		// Break the torch: every voxel inside the room must return to 0 (no ghost light).
		world.setBlock(8, 401, 8, MockBlock.AIR);
		engine.checkBlock(torchPos);
		engine.runLightUpdates();

		assertEquals(0, engine.getBlockLight(torchPos));
		assertEquals(0, engine.getBlockLight(new BlockPos(8, 402, 8)));
		assertEquals(0, engine.getBlockLight(new BlockPos(7, 402, 8)));

		// Break the roof center block (8, 404, 8): sunlight floods straight into the room.
		world.setBlock(8, 404, 8, MockBlock.AIR);
		engine.checkBlock(new BlockPos(8, 404, 8));
		engine.runLightUpdates();

		assertEquals(15, engine.getSkyLight(new BlockPos(8, 403, 8)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 401, 8)));
		assertEquals(14, engine.getSkyLight(new BlockPos(7, 401, 8)));
	}

	@Test
	void highPlatformCastsShadowDownOntoDistantGroundAndClearsWhenBroken() {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setBlock(x, 64, z, MockBlock.STONE);
			}
		}

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 65, 8)));

		// Cover the entire 16x16 chunk sky at Y = 500.
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setBlock(x, 500, z, MockBlock.STONE);
				engine.checkBlock(new BlockPos(x, 500, z));
			}
		}
		engine.runLightUpdates();

		// Ground at Y = 65 and unloaded mid-air at Y = 250 must both go dark (0).
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 65, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 250, 8)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 501, 8)));

		// Remove the roof at (8, 500, 8): sunlight restores down at Y = 65.
		world.setBlock(8, 500, 8, MockBlock.AIR);
		engine.checkBlock(new BlockPos(8, 500, 8));
		engine.runLightUpdates();
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 65, 8)));
	}

	@Test
	void waterGlassTintedGlassAndDeepNegativeAltitudeTorchWorkAccurately() {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		// Floor at Y = 50.
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setBlock(x, 50, z, MockBlock.STONE);
			}
		}
		// Water shaft enclosed by stone walls at (2, 55..60, 2) so skylight only enters from the water surface above.
		for (int x = 1; x <= 3; x++) {
			for (int z = 1; z <= 3; z++) {
				for (int y = 51; y <= 60; y++) {
					if (x == 2 && z == 2) {
						if (y >= 55) {
							world.setBlock(x, y, z, MockBlock.WATER);
						}
					} else {
						world.setBlock(x, y, z, MockBlock.STONE);
					}
				}
			}
		}
		// Clear glass roof at (6, 60, 6) and tinted glass roof at (10, 60, 10) enclosed by walls.
		world.setBlock(6, 60, 6, MockBlock.GLASS);
		for (int x = 8; x <= 12; x++) {
			for (int y = 51; y <= 60; y++) {
				for (int z = 8; z <= 12; z++) {
					boolean wall = x == 8 || x == 12 || z == 8 || z == 12;
					if (y == 60) {
						world.setBlock(x, y, z, MockBlock.TINTED_GLASS);
					} else if (wall) {
						world.setBlock(x, y, z, MockBlock.STONE);
					}
				}
			}
		}

		// Deep underground torch at Y = -100 (sectionY = -7, below vanilla minY = -64).
		world.setBlock(4, -100, 4, MockBlock.TORCH);

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();

		// Glass lets direct sky 15 pass untouched.
		assertEquals(15, engine.getSkyLight(new BlockPos(6, 59, 6)));
		// Tinted glass blocks sky completely inside sealed box.
		assertEquals(0, engine.getSkyLight(new BlockPos(10, 55, 10)));
		// Water attenuates downward by 1 per block (surface air 15 -> top water 14 -> 13 -> ...).
		assertEquals(15, engine.getSkyLight(new BlockPos(2, 61, 2)));
		assertEquals(14, engine.getSkyLight(new BlockPos(2, 60, 2)));
		assertEquals(13, engine.getSkyLight(new BlockPos(2, 59, 2)));
		// Deep torch at Y = -100 emits and propagates smoothly.
		assertEquals(14, engine.getBlockLight(new BlockPos(4, -100, 4)));
		assertEquals(13, engine.getBlockLight(new BlockPos(4, -101, 4)));
		assertEquals(12, engine.getBlockLight(new BlockPos(5, -101, 4)));
	}

	@Test
	void crossChunkStitchingWorksBeyond33MUsingTaggedHandles() {
		int cxA = 3_125_000; // X = 50,000,000..50,000,015
		int cxB = cxA + 1;   // X = 50,000,016..50,000,031
		MockWorld world = new MockWorld();
		world.addChunk(cxA, 0);
		world.addChunk(cxB, 0);

		int borderX = (cxA << 4) + 15; // 50,000,015
		world.setBlock(borderX, 400, 8, MockBlock.GLOWSTONE);
		world.setBlock(borderX + 1, 399, 8, MockBlock.STONE);

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.propagateLightSources(new ChunkPos(cxA, 0));
		int stepsA = engine.runLightUpdates();
		engine.propagateLightSources(new ChunkPos(cxB, 0));
		int stepsB = engine.runLightUpdates();

		assertTrue(stepsA < 50_000 && stepsB < 50_000, "Sky propagation must not runaway into infinite void (" + stepsA + ", " + stepsB + ")");
		assertEquals(15, engine.getBlockLight(new BlockPos(borderX, 400, 8)));
		assertEquals(14, engine.getBlockLight(new BlockPos(borderX + 1, 400, 8)));
		assertEquals(13, engine.getBlockLight(new BlockPos(borderX + 2, 400, 8)));
		assertTrue(world.blockNotifications.contains(SectionPos.of(cxA, 25, 0)));
		assertTrue(world.blockNotifications.contains(SectionPos.of(cxB, 25, 0)));
	}

	@Test
	void netherDimensionDisablesSkyAndChunkUnloadEvictsDataCleanly() {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		world.setBlock(5, 200, 5, MockBlock.TORCH);

		CubicLevelLightEngine netherEngine = new CubicLevelLightEngine(world, true, false);
		netherEngine.propagateLightSources(new ChunkPos(0, 0));
		netherEngine.runLightUpdates();

		assertEquals(0, netherEngine.getSkyLight(new BlockPos(5, 205, 5)));
		assertNull(netherEngine.getDataLayerData(LightLayer.SKY, SectionPos.of(0, 12, 0)));
		assertEquals(14, netherEngine.getBlockLight(new BlockPos(5, 200, 5)));
		assertNotNull(netherEngine.getDataLayerData(LightLayer.BLOCK, SectionPos.of(0, 12, 0)));

		// Unloading disables & evicts all section layers in the column.
		netherEngine.setLightEnabled(new ChunkPos(0, 0), false);
		assertFalse(netherEngine.lightOnInColumn(SectionPos.getZeroNode(0, 0)));
		assertNull(netherEngine.getDataLayerData(LightLayer.BLOCK, SectionPos.of(0, 12, 0)));
	}

	@Test
	void queuedServerDataLayerSyncAndConcurrentReadsAreThreadSafe() throws Exception {
		MockWorld world = new MockWorld();
		world.addChunk(0, 0);
		CubicLevelLightEngine clientEngine = new CubicLevelLightEngine(world, true, true);

		DataLayer custom = new DataLayer(0);
		custom.set(3, 4, 5, 11);
		clientEngine.queueSectionData(LightLayer.BLOCK, SectionPos.of(0, 30, 0), custom);
		clientEngine.setLightEnabled(new ChunkPos(0, 0), true);

		assertEquals(11, clientEngine.getBlockLight(new BlockPos(3, (30 << 4) + 4, 5)));

		AtomicBoolean stop = new AtomicBoolean(false);
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			Future<?>[] readers = new Future<?>[4];
			for (int i = 0; i < 4; i++) {
				readers[i] = pool.submit(() -> {
					BlockPos probe = new BlockPos(3, 484, 5);
					while (!stop.get()) {
						int v = clientEngine.getRawBrightness(probe, 0);
						assertTrue(v >= 0 && v <= 15);
					}
				});
			}

			for (int i = 0; i < 100; i++) {
				world.setBlock(3, 484, 5, (i & 1) == 0 ? MockBlock.TORCH : MockBlock.AIR);
				clientEngine.checkBlock(new BlockPos(3, 484, 5));
				clientEngine.runLightUpdates();
			}
			stop.set(true);
			for (Future<?> f : readers) {
				f.get();
			}
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void incrementalBudgetCapsHugeQueueSingleCallAndConvergesAcrossTicks() {
		MockWorld world = new MockWorld();
		// 3x3 chunk grid with tall stone pillars and dense torch grid across Y = 0..480 (30 sections/col).
		for (int cx = -1; cx <= 1; cx++) {
			for (int cz = -1; cz <= 1; cz++) {
				world.addChunk(cx, cz);
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						int wx = (cx << 4) + x;
						int wz = (cz << 4) + z;
						world.setBlock(wx, 64, wz, MockBlock.STONE);
						if (((x + z) & 3) == 0) {
							for (int y = 65; y <= 464; y += 4) {
								world.setBlock(wx, y, wz, MockBlock.STONE);
							}
						}
					}
				}
			}
		}

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		for (int cx = -1; cx <= 1; cx++) {
			for (int cz = -1; cz <= 1; cz++) {
				engine.propagateLightSources(new ChunkPos(cx, cz));
			}
		}

		// Enqueue a dense multi-section torch burst to stress the incremental per-tick budget.
		for (int cx = -1; cx <= 1; cx++) {
			for (int cz = -1; cz <= 1; cz++) {
				for (int y = 80; y <= 432; y += 32) {
					int wx = (cx << 4) + 8;
					int wz = (cz << 4) + 8;
					world.setBlock(wx, y, wz, MockBlock.TORCH);
					engine.checkBlock(new BlockPos(wx, y, wz));
				}
			}
		}

		int ticks = 0;
		int totalSteps = 0;
		while (engine.hasLightWork() && ticks < 250) {
			int steps = engine.runLightUpdates();
			assertTrue(steps <= 65_536, "Single runLightUpdates() call must never exceed 65,536-step budget, got " + steps);
			totalSteps += steps;
			ticks++;
		}
		assertFalse(engine.hasLightWork(), "Light engine must converge cleanly within 250 ticks (totalSteps=" + totalSteps + ")");
		assertTrue(totalSteps > 4_096, "Expected substantial light work across 3x3 tall grid, got " + totalSteps);

		// Verify converged sky and block light values after incremental multi-tick drain.
		assertEquals(14, engine.getBlockLight(new BlockPos(8, 400, 8)));
		assertEquals(13, engine.getBlockLight(new BlockPos(9, 400, 8)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 470, 8)));

		// Break center high torch and verify full removal without ghost light.
		world.setBlock(8, 400, 8, MockBlock.AIR);
		engine.checkBlock(new BlockPos(8, 400, 8));
		while (engine.hasLightWork()) {
			int steps = engine.runLightUpdates();
			assertTrue(steps <= 65_536);
		}
		assertEquals(0, engine.getBlockLight(new BlockPos(8, 400, 8)));
	}
}
