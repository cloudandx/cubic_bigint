package org.cloudandx.cubic_bigint.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.cloudandx.cubic_bigint.api.worldgen.CubicGeneratorContext;
import org.cloudandx.cubic_bigint.api.worldgen.FallbackCubicWorldGenerator;
import org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.PalettedStorage;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.diagnostic.CubicWatchdog;
import org.cloudandx.cubic_bigint.light.BlockLightProperties;
import org.cloudandx.cubic_bigint.storage.BigCubeStorage;
import org.cloudandx.cubic_bigint.storage.BigRegionFileNaming;
import org.cloudandx.cubic_bigint.storage.ChunkNbtRebaser;
import org.cloudandx.cubic_bigint.storage.TypedCubeStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests origin rebases, memory eviction, diagnostics, and fallback generation at huge coordinates.
 */
class OriginRebaseMemoryAndHugeCoordTest {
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

	private static final BlockLightProperties<String> LIGHT_PROPS = new BlockLightProperties<>() {
		@Override
		public int emission(String state) {
			return "torch".equals(state) ? 14 : 0;
		}

		@Override
		public int opacity(String state) {
			return switch (state) {
				case "air", "torch" -> 0;
				default -> 15;
			};
		}
	};

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@BeforeEach
	void setUp() {
		ChunkDiagnosticTracker.resetForTesting();
		CubicWatchdog.resetCooldownsForTesting();
		BigOriginManager.clearServerOrigins();
	}

	@AfterEach
	void tearDown() {
		ChunkDiagnosticTracker.resetForTesting();
		CubicWatchdog.resetCooldownsForTesting();
		BigOriginManager.clearServerOrigins();
	}

	@Test
	void compactFormatterHandles2200And50000DigitCoordinatesFastAndReadably() {
		assertEquals("134217727", BigCoordFormat.formatInteger(BigInteger.valueOf(134_217_727L)));
		assertEquals("-4294967296", BigCoordFormat.formatInteger(BigInteger.valueOf(-4_294_967_296L)));

		BigInteger huge2200 = BigInteger.TEN.pow(2200).multiply(BigInteger.valueOf(2));
		String fmt2200 = BigCoordFormat.formatInteger(huge2200);
		assertTrue(fmt2200.contains("e+2200"), "Expected exponent 2200: " + fmt2200);
		assertTrue(fmt2200.contains("(2201d)"), "Expected digit count 2201d: " + fmt2200);
		assertTrue(fmt2200.length() < 32, "Compact format must stay short: " + fmt2200);

		BigInteger huge50k = BigInteger.TEN.pow(50_000).negate();
		String fmt50k = BigCoordFormat.formatInteger(huge50k);
		assertTrue(fmt50k.startsWith("-1.0000e+50000"), "Expected -1.0000e+50000: " + fmt50k);
		assertTrue(fmt50k.length() < 32);

		BigVec3 hugeVec = new BigVec3(
			new BigDecimal(huge2200).add(new BigDecimal("0.25")),
			new BigDecimal("104.5"),
			new BigDecimal("-83.95")
		);
		String vecFmt = BigCoordFormat.formatVec3(hugeVec);
		assertTrue(vecFmt.length() < 80, "Formatted BigVec3 should be compact: " + vecFmt);
		assertTrue(vecFmt.contains("104.5"));
	}

	@Test
	void diagnosticsAndWatchdogStayCompactAt2200DigitsAndClearDimensionOnRebase() {
		BigInteger originChunkX = BigInteger.TEN.pow(2199).multiply(BigInteger.valueOf(12)).shiftRight(5).shiftLeft(5);
		BigOriginAnchor origin = BigOriginAnchor.ofChunkOrigin(originChunkX, BigInteger.ZERO, BigInteger.ZERO);
		BigOriginManager.setServerOrigin(Level.OVERWORLD, origin);
		ChunkDiagnosticTracker.markServerRunning(true, Thread.currentThread());

		ChunkDiagnosticTracker.recordPlayerPosition(
			"Explorer",
			Level.OVERWORLD,
			origin.toWorldPos(3.25, 104.4, -83.95),
			3.25,
			104.4,
			-83.95,
			origin
		);
		long opId = ChunkDiagnosticTracker.beginChunkStep(Level.OVERWORLD, new ChunkPos(0, -10), ChunkStatus.FULL, null);
		long netherOpId = ChunkDiagnosticTracker.beginChunkStep(Level.NETHER, new ChunkPos(1, 1), ChunkStatus.FULL, null);

		String report = ChunkDiagnosticTracker.buildDiagnosticReport("TEST_2200D", 10);
		assertTrue(report.length() < 2048, "Report must not expand raw 2200-digit integers; length=" + report.length());
		assertTrue(report.contains("Explorer"));
		assertTrue(report.contains("d)"));

		// Clearing Overworld in-flight operations during rebase leaves Nether operations untouched.
		ChunkDiagnosticTracker.clearInFlightForDimension(Level.OVERWORLD);
		assertEquals(1, ChunkDiagnosticTracker.snapshotInFlight().size());
		assertEquals("minecraft:the_nether", ChunkDiagnosticTracker.snapshotInFlight().getFirst().dimension());
		ChunkDiagnosticTracker.endChunkStep(opId, null, null);
		ChunkDiagnosticTracker.endChunkStep(netherOpId, null, null);
	}

	@Test
	void cubicWorldManagerAvoidsUntouchedDirtySavesUnticketedLeaksAndEvictsAllOnRebase(@TempDir Path tempDir)
		throws IOException {
		FallbackCubicWorldGenerator<String, String> generator = new FallbackCubicWorldGenerator<>(
			"air", "grass", "dirt", "stone", "deepslate", "plains"
		);
		CubicGeneratorContext context = new CubicGeneratorContext(
			42L,
			Identifier.fromNamespaceAndPath("minecraft", "overworld"),
			NoiseControlConfig.DEFAULT
		);
		CubeCodec<String, String> codec = new CubeCodec<>("air", UTF_CODEC, UTF_CODEC);

		BigInteger hugeCubeX = BigInteger.TEN.pow(2199);
		CubePos surfaceCenter = CubePos.of(hugeCubeX, BigInteger.valueOf(4), BigInteger.ZERO);
		BigBlockPos editedBlock = surfaceCenter.blockAt(3, 5, 7);
		BigBlockPos distantUnloadedBlock = CubePos.of(hugeCubeX.add(BigInteger.valueOf(100)), BigInteger.valueOf(4), BigInteger.ZERO)
			.blockAt(0, 0, 0);

		try (CubicWorldManager<String, String> world = new CubicWorldManager<>(
			new TypedCubeStorage<>(new BigCubeStorage(tempDir), codec),
			generator,
			context,
			LIGHT_PROPS,
			"air",
			"plains"
		)) {
			UUID playerId = UUID.randomUUID();
			world.updateAnchor(playerId, surfaceCenter, new CubeViewDistance(1, 1));
			world.tick(27, 0, 4096);
			assertEquals(27, world.loadedCubeCount());

			// Untouched procedurally generated cubes should not waste disk writes.
			assertEquals(0, world.saveDirtyCubes());

			// setBlockIfLoaded must not load or leak unticketed distant cubes.
			assertEquals(Optional.empty(), world.setBlockIfLoaded(distantUnloadedBlock, "stone"));
			assertEquals(27, world.loadedCubeCount());

			// setBlockIfLoaded updates resident cubes and marks them dirty for persistence.
			assertTrue(world.setBlockIfLoaded(editedBlock, "torch").isPresent());
			assertTrue(world.lightEngine().opacityIndex().trackedColumnCount() > 0);

			// Rebase eviction saves the single edited cube and frees 100% of cubes, tickets, and column caches.
			int savedOnRebase = world.flushAndEvictAllForOriginRebase();
			assertEquals(1, savedOnRebase);
			assertEquals(0, world.loadedCubeCount());
			assertEquals(0, world.pendingLoadCount());
			assertEquals(0, world.pendingUnloadCount());
			assertEquals(0, world.ticketManager().requiredCubeCount());
			assertEquals(0, world.lightEngine().opacityIndex().trackedColumnCount());
			assertFalse(world.lightEngine().hasPendingWork());

			// Reloading the edited cube restores the persisted torch cleanly.
			CubeData<String, String> reloaded = world.getOrLoadCube(surfaceCenter);
			assertEquals("torch", reloaded.getBlock(3, 5, 7));
			assertFalse(reloaded.isDirty());
		}
	}

	@Test
	void fallbackGeneratorCubeBatchMatchesSingleColumnSurfaceYAt2200Digits() {
		FallbackCubicWorldGenerator<String, String> generator = new FallbackCubicWorldGenerator<>(
			"air", "grass", "dirt", "stone", "deepslate", "plains"
		);
		CubicGeneratorContext ctx = new CubicGeneratorContext(
			987654321L,
			Identifier.fromNamespaceAndPath("minecraft", "overworld"),
			NoiseControlConfig.DEFAULT
		);

		BigInteger hugeX = BigInteger.TEN.pow(2200).add(BigInteger.valueOf(12345));
		BigInteger hugeZ = BigInteger.TEN.pow(2200).negate().add(BigInteger.valueOf(678));
		BigInteger sampleSurfaceY = generator.computeSurfaceY(hugeX, hugeZ, ctx);
		CubePos cubePos = CubePos.fromBlock(hugeX, sampleSurfaceY, hugeZ);

		CubeData<String, String> cube = new CubeData<>(cubePos, "air", "plains");
		generator.generateTerrain(cube, ctx);

		BigInteger minX = cubePos.minBlockX();
		BigInteger minY = cubePos.minBlockY();
		BigInteger maxY = cubePos.maxBlockY();
		BigInteger minZ = cubePos.minBlockZ();
		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				BigInteger expectedSurface = generator.computeSurfaceY(
					minX.add(BigInteger.valueOf(lx)),
					minZ.add(BigInteger.valueOf(lz)),
					ctx
				);
				if (expectedSurface.compareTo(minY) >= 0 && expectedSurface.compareTo(maxY) <= 0) {
					int ly = expectedSurface.subtract(minY).intValueExact();
					assertEquals("grass", cube.getBlock(lx, ly, lz));
				}
			}
		}
	}

	@Test
	void chunkNbtRebaserAndRegionKeySupport70000DigitOriginsWithoutUtfOverflow() {
		BigInteger originAVal = BigInteger.TEN.pow(70_000).shiftRight(5).shiftLeft(5);
		BigInteger originBVal = originAVal.subtract(BigInteger.valueOf(32));
		BigOriginAnchor originA = BigOriginAnchor.ofChunkOrigin(originAVal, BigInteger.ZERO, BigInteger.ZERO);
		BigOriginAnchor originB = BigOriginAnchor.ofChunkOrigin(originBVal, BigInteger.ZERO, BigInteger.ZERO);

		CompoundTag tag = new CompoundTag();
		tag.putInt("xPos", 5);
		tag.putInt("zPos", 10);
		ChunkNbtRebaser.tagOnWrite(tag, new ChunkPos(5, 10), originA);

		// Beyond writeUTF's 65,535-byte cap, origin metadata stores compact binary byte arrays.
		assertTrue(tag.getByteArray(ChunkNbtRebaser.ORIGIN_X_BYTES_TAG).isPresent());
		assertTrue(tag.getString(ChunkNbtRebaser.ORIGIN_X_TAG).isEmpty());

		ChunkNbtRebaser.rebaseOnRead(tag, new ChunkPos(37, 10), originB);
		assertEquals(37, tag.getIntOr("xPos", -1));
		assertEquals(10, tag.getIntOr("zPos", -1));

		BigRegionFileNaming.RegionKey k1 = BigRegionFileNaming.regionKey(originAVal, BigInteger.ZERO, BigInteger.ZERO);
		BigRegionFileNaming.RegionKey k2 = BigRegionFileNaming.regionKey(originAVal, BigInteger.ZERO, BigInteger.ZERO);
		BigRegionFileNaming.RegionKey k3 = BigRegionFileNaming.regionKey(originBVal, BigInteger.ZERO, BigInteger.ZERO);
		assertEquals(k1, k2);
		assertEquals(k1.hashCode(), k2.hashCode());
		assertNotEquals(k1, k3);
	}
}
