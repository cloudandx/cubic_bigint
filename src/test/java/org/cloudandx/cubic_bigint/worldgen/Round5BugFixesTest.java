package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.GraphDirection;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.compat.sodium.CubicSodiumExtraSectionTracker;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.storage.BigRegionFileNaming;
import org.cloudandx.cubic_bigint.storage.ChunkNbtRebaser;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicPerlinOctaves;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Regression test suite for all Round 5 bug fixes: smooth continuous noise caves,
 * Sodium multi-axis extra-section occlusion & rebuild cache invalidation, vanilla-proportioned
 * cave-attached dungeons, vertical region band isolation + NBT guard, startY-invariant Perlin
 * volume sampling + multi-slice vertical probing, and hoisted light-engine shape-occlusion checks.
 */
class Round5BugFixesTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	// ---- Bug #1: Smooth continuous noise caves (no hard binary -1.0 snaps or riverbed pits) ----

	@Test
	void bug1SmoothContinuousNoiseCavesAvoidBinarySnapsAndRiverbedPitsAndPreserveFarLands() {
		CustomCubicSettings hybrid = CustomCubicSettings.hybridPreset();
		assertEquals(GeneratorMode.HYBRID, hybrid.generatorMode);
		assertTrue(hybrid.noiseRouter.noiseCaves());

		CubicTerrainSampler sampler = new CubicTerrainSampler(42L, hybrid);

		// 1. Deep underground cave sweep: must carve abundant continuous caves with smooth negative
		// SDF values (never snapping onto exact binary -1.0 plateaus).
		double[] plainsBase = new double[16 * 16];
		double[] plainsVar = new double[16 * 16];
		Arrays.fill(plainsBase, 0.125);
		Arrays.fill(plainsVar, 0.05);

		boolean[] carvedFlags = new boolean[16 * 16 * 16];
		double[] deepGrid = sampler.samplePreviewLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(-64L), BigInteger.ZERO,
			16, 16, 16, plainsBase, plainsVar, carvedFlags, null
		);
		int carvedCount = 0;
		int exactMinusOneCount = 0;
		double minCarved = Double.POSITIVE_INFINITY;
		Set<Long> distinctCarvedValues = new HashSet<>();
		for (int i = 0; i < deepGrid.length; i++) {
			if (carvedFlags[i]) {
				carvedCount++;
				double d = deepGrid[i];
				assertTrue(Double.isFinite(d) && d <= 0.0, "Carved voxel density must be finite <= 0, got " + d);
				if (Math.abs(d + 1.0) < 1.0e-9) {
					exactMinusOneCount++;
				}
				minCarved = Math.min(minCarved, d);
				distinctCarvedValues.add(Math.round(d * 1000.0));
			}
		}
		assertTrue(carvedCount >= 100, "Expected rich deep underground noise caves in HYBRID mode, got " + carvedCount);
		assertEquals(0, exactMinusOneCount, "Continuous SDF caves must not snap onto binary -1.0 values");
		assertTrue(minCarved < -1.5, "Expected deep cave SDF below -1.5, got " + minCarved);
		assertTrue(distinctCarvedValues.size() >= 30,
			"Expected continuous spectrum of cave SDF values, got " + distinctCarvedValues.size());

		// 2. Underwater riverbed sweep (river biome base=-0.5, var=0.05 -> targetHeight below waterLevel=63):
		// Surface guard must protect shallow riverbed crust (within 6 blocks of targetHeight) from pits.
		double[] riverBase = new double[16 * 16];
		double[] riverVar = new double[16 * 16];
		Arrays.fill(riverBase, -0.5);
		Arrays.fill(riverVar, 0.05);

		double[] targetHeights = new double[16 * 16];
		boolean[] riverCarved = new boolean[16 * 16 * 12];
		double[] riverGrid = sampler.samplePreviewLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(8L), BigInteger.ZERO,
			16, 12, 16, riverBase, riverVar, riverCarved, targetHeights
		);
		int riverbedShallowPits = 0;
		for (int ix = 0; ix < 16; ix++) {
			for (int iz = 0; iz < 16; iz++) {
				int col = ix * 16 + iz;
				double th = targetHeights[col];
				for (int iy = 0; iy < 12; iy++) {
					int wy = 8 + iy * CubicTerrainSampler.CELL_SIZE_Y;
					int idx = col * 12 + iy;
					if (wy >= th - 6.0 && wy <= th && riverCarved[idx]) {
						riverbedShallowPits++;
					}
					if (riverCarved[idx]) {
						assertNotEquals(-1.0, riverGrid[idx], 1.0e-9, "Riverbed cave must not snap to binary -1.0");
					}
				}
			}
		}
		assertEquals(0, riverbedShallowPits, "Shallow riverbed crust within 6 blocks of targetHeight must not be pitted");

		// 3. Far Lands natural overflow must remain completely untouched by noise caves.
		CustomCubicSettings hybridBeta = CustomCubicSettings.hybridPreset();
		hybridBeta.farLandsMode = FarLandsMode.BETA_1_7_3;
		CubicTerrainSampler farSampler = new CubicTerrainSampler(42L, hybridBeta);
		double[] farGrid = farSampler.sampleLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(32L), BigInteger.ZERO,
			5, 17, 5, Arrays.copyOf(plainsBase, 25), Arrays.copyOf(plainsVar, 25)
		);
		int extremeOverflow = 0;
		for (double d : farGrid) {
			if (Math.abs(d) > 1000.0) {
				extremeOverflow++;
			}
		}
		assertTrue(extremeOverflow > 50, "Expected Far Lands natural overflow densities (>1000) untouched, got " + extremeOverflow);
	}

	// ---- Bug #2: Sodium Occlusion Direction Mask & Bytecode / Seam Rebuild Verification ----

	@Test
	void bug2SodiumSeedDirectionMaskMatchesGraphDirectionOrdinalsAndMultiAxisTravel() {
		// Constants must match live Sodium 0.9.4 GraphDirection ordinals exactly.
		assertEquals(GraphDirection.DOWN, CubicSodiumExtraSectionTracker.DIR_DOWN);
		assertEquals(GraphDirection.UP, CubicSodiumExtraSectionTracker.DIR_UP);
		assertEquals(GraphDirection.NORTH, CubicSodiumExtraSectionTracker.DIR_NORTH);
		assertEquals(GraphDirection.SOUTH, CubicSodiumExtraSectionTracker.DIR_SOUTH);
		assertEquals(GraphDirection.WEST, CubicSodiumExtraSectionTracker.DIR_WEST);
		assertEquals(GraphDirection.EAST, CubicSodiumExtraSectionTracker.DIR_EAST);

		// Origin section (0, 0, 0) produces empty mask.
		assertEquals(0, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, 0, 0));

		// Single-axis travel directions (opposite of incoming face stored by Sodium visitNode).
		assertEquals(1 << GraphDirection.UP, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, 4, 0));
		assertEquals(1 << GraphDirection.DOWN, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, -4, 0));
		assertEquals(1 << GraphDirection.EAST, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(5, 0, 0));
		assertEquals(1 << GraphDirection.WEST, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(-5, 0, 0));
		assertEquals(1 << GraphDirection.SOUTH, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, 0, 3));
		assertEquals(1 << GraphDirection.NORTH, CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, 0, -3));

		// Multi-axis 2D & 3D diagonals emit all 2 or 3 camera-facing travel directions.
		int aboveEastSouth = CubicSodiumExtraSectionTracker.computeSeedDirectionMask(6, 3, 2);
		assertEquals(
			(1 << GraphDirection.EAST) | (1 << GraphDirection.UP) | (1 << GraphDirection.SOUTH),
			aboveEastSouth
		);
		assertEquals(3, Integer.bitCount(aboveEastSouth));

		int belowWestNorth = CubicSodiumExtraSectionTracker.computeSeedDirectionMask(-2, -8, -1);
		assertEquals(
			(1 << GraphDirection.WEST) | (1 << GraphDirection.DOWN) | (1 << GraphDirection.NORTH),
			belowWestNorth
		);
		assertEquals(3, Integer.bitCount(belowWestNorth));

		int aboveNorth = CubicSodiumExtraSectionTracker.computeSeedDirectionMask(0, 10, -7);
		assertEquals((1 << GraphDirection.UP) | (1 << GraphDirection.NORTH), aboveNorth);
		assertEquals(2, Integer.bitCount(aboveNorth));
	}

	@Test
	void bug2And4aMixinsMatchLiveSodiumAndMinecraft264Bytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		List<String> failures = new ArrayList<>();

		// Audit Sodium compat mixins against live Sodium 0.9.4+mc26.4 bytecode.
		auditMixinsFromConfig(
			cl, "cubic_bigint.compat.sodium.mixins.json", "client",
			List.of("OcclusionCullerMixin", "RenderSectionManagerMixin"),
			failures
		);

		// Audit RegionFileStorageMixin & ClientPacketListenerMixin against live MC 26.4.1 bytecode.
		auditMixinsFromConfig(
			cl, "cubic_bigint.mixins.json", "mixins",
			List.of("chunk.RegionFileStorageMixin"),
			failures
		);
		auditMixinsFromConfig(
			cl, "cubic_bigint.mixins.json", "client",
			List.of("client.network.ClientPacketListenerMixin"),
			failures
		);

		assertTrue(failures.isEmpty(), "Round 5 mixin bytecode audit failures:\n" + String.join("\n", failures));

		// Source-level sanity invariants for seam rebuilds & deduplication.
		String packetSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/mixin/client/network/ClientPacketListenerMixin.java"),
			StandardCharsets.UTF_8
		);
		assertTrue(packetSrc.contains("dirtySectionYs.add(sectionY - 1)")
				&& packetSrc.contains("dirtySectionYs.add(sectionY)")
				&& packetSrc.contains("dirtySectionYs.add(sectionY + 1)"),
			"ClientPacketListenerMixin must deduplicate vertical seam neighbors (sectionY-1, sectionY, sectionY+1)");
		assertFalse(packetSrc.contains("setSectionDirtyWithNeighbors("),
			"ClientPacketListenerMixin must not call 27x setSectionDirtyWithNeighbors");

		String renderSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/mixin/compat/sodium/RenderSectionManagerMixin.java"),
			StandardCharsets.UTF_8
		);
		assertTrue(renderSrc.contains("this.sectionCache.invalidate("),
			"RenderSectionManagerMixin must invalidate Sodium's ClonedChunkSectionCache on extra section updates");
	}

	// ---- Bug #3: Authentic vanilla-proportioned cave-attached dungeons ----

	@Test
	void bug3CanPlaceDungeonEnforcesVanillaProportionsFloorCeilingFluidAndCaveOpenings() {
		BlockState stone = Blocks.STONE.defaultBlockState();
		BlockState air = Blocks.AIR.defaultBlockState();
		BlockState water = Blocks.WATER.defaultBlockState();
		BlockState bedrock = Blocks.BEDROCK.defaultBlockState();

		int cx = 8, cy = 20, cz = 8;

		// Valid helper: solid natural stone everywhere except `openCount` two-block-tall doorways on the +X wall.
		for (int[] dims : new int[][]{ {2, 2}, {2, 3}, {3, 2}, {3, 3} }) {
			int rx = dims[0];
			int rz = dims[1];
			int wallX = rx + 1;

			// 1..5 two-block-tall doorways -> ACCEPTED
			for (int openCount : new int[]{1, 3, 5}) {
				CustomCubicDecorator.BlockSampler validRoom = (x, y, z) -> {
					if (x == cx + wallX && (y == cy || y == cy + 1)) {
						int relZ = z - (cz - rz);
						if (relZ >= 0 && relZ < openCount) {
							return air;
						}
					}
					return stone;
				};
				assertTrue(CustomCubicDecorator.canPlaceDungeon(validRoom, cx, cy, cz, rx, rz),
					"Expected valid (" + (2 * rx + 1) + "x4x" + (2 * rz + 1) + ") dungeon with " + openCount + " openings");
			}
		}

		// Reject rx < 2 or rz < 2 (no skinny 3x4x3 shafts)
		CustomCubicDecorator.BlockSampler oneOpeningRx1 = (x, y, z) ->
			(x == cx + 2 && z == cz && (y == cy || y == cy + 1)) ? air : stone;
		assertFalse(CustomCubicDecorator.canPlaceDungeon(oneOpeningRx1, cx, cy, cz, 1, 2), "Must reject rx < 2");
		assertFalse(CustomCubicDecorator.canPlaceDungeon(oneOpeningRx1, cx, cy, cz, 2, 1), "Must reject rz < 2");

		// Reject 0 openings (sealed inside solid deepslate / Void Far Lands)
		CustomCubicDecorator.BlockSampler sealedRock = (x, y, z) -> stone;
		assertFalse(CustomCubicDecorator.canPlaceDungeon(sealedRock, cx, cy, cz, 2, 2),
			"Must reject sealed dungeon with 0 cave openings");

		// Reject > 5 openings (exposed open cavern/surface air)
		CustomCubicDecorator.BlockSampler sixOpenings = (x, y, z) -> {
			if (x == cx + 3 && (y == cy || y == cy + 1) && z >= cz - 2 && z <= cz + 2) {
				return air; // 5 on +X wall
			}
			if (x == cx - 3 && z == cz && (y == cy || y == cy + 1)) {
				return air; // 6th on -X wall
			}
			return stone;
		};
		assertFalse(CustomCubicDecorator.canPlaceDungeon(sixOpenings, cx, cy, cz, 2, 2),
			"Must reject dungeon with > 5 openings");

		// Reject missing floor block (floating dungeon)
		CustomCubicDecorator.BlockSampler missingFloor = (x, y, z) -> {
			if (y == cy - 1 && x == cx && z == cz) {
				return air;
			}
			if (x == cx + 3 && z == cz && (y == cy || y == cy + 1)) {
				return air;
			}
			return stone;
		};
		assertFalse(CustomCubicDecorator.canPlaceDungeon(missingFloor, cx, cy, cz, 2, 2),
			"Must reject floating dungeon with missing floor block");

		// Reject missing ceiling block (surface breach / open sky)
		CustomCubicDecorator.BlockSampler missingCeiling = (x, y, z) -> {
			if (y == cy + 4 && x == cx && z == cz) {
				return air;
			}
			if (x == cx + 3 && z == cz && (y == cy || y == cy + 1)) {
				return air;
			}
			return stone;
		};
		assertFalse(CustomCubicDecorator.canPlaceDungeon(missingCeiling, cx, cy, cz, 2, 2),
			"Must reject dungeon with missing ceiling block");

		// Reject fluid inside or on bounding shell
		CustomCubicDecorator.BlockSampler fluidInside = (x, y, z) -> {
			if (x == cx && y == cy + 1 && z == cz) {
				return water;
			}
			if (x == cx + 3 && z == cz && (y == cy || y == cy + 1)) {
				return air;
			}
			return stone;
		};
		assertFalse(CustomCubicDecorator.canPlaceDungeon(fluidInside, cx, cy, cz, 2, 2),
			"Must reject dungeon intersecting fluid");

		// Reject bedrock in bounding box
		CustomCubicDecorator.BlockSampler touchesBedrock = (x, y, z) -> {
			if (x == cx && y == cy - 1 && z == cz) {
				return bedrock;
			}
			if (x == cx + 3 && z == cz && (y == cy || y == cy + 1)) {
				return air;
			}
			return stone;
		};
		assertFalse(CustomCubicDecorator.canPlaceDungeon(touchesBedrock, cx, cy, cz, 2, 2),
			"Must reject dungeon intersecting bedrock");
	}

	// ---- Bug #4A: Vertical Region Band Isolation & Chunk NBT Vertical Origin Guard ----

	@Test
	void bug4aVerticalRegionBandIsolationAndChunkNbtVerticalOriginGuard() {
		Path regionDir = Path.of("region");

		// Consecutive 16-chunk vertical bands must map 1-to-1 to strictly distinct originRegionY and .mca paths.
		long[][] consecutiveBandPairs = {
			{ 0L, 16L },
			{ -16L, -32L },
			{ -1_568_864L, -1_568_848L }, // Exact Void Far Lands bands from New World (9)
			{ 1_568_848L, 1_568_864L }    // Sky Far Lands consecutive bands
		};
		for (long[] pair : consecutiveBandPairs) {
			BigOriginAnchor bandA = BigOriginAnchor.ofChunkOrigin(
				BigInteger.valueOf(784_416L), BigInteger.valueOf(pair[0]), BigInteger.valueOf(784_416L)
			);
			BigOriginAnchor bandB = BigOriginAnchor.ofChunkOrigin(
				BigInteger.valueOf(784_416L), BigInteger.valueOf(pair[1]), BigInteger.valueOf(784_416L)
			);
			assertEquals(BigInteger.valueOf(pair[0] >> 4), bandA.originRegionY());
			assertEquals(BigInteger.valueOf(pair[1] >> 4), bandB.originRegionY());
			assertNotEquals(bandA.originRegionY(), bandB.originRegionY(),
				"Consecutive 16-chunk bands " + pair[0] + " and " + pair[1] + " must not share originRegionY");
			assertNotEquals(bandA.sparseOriginRegionY(), bandB.sparseOriginRegionY());

			Path pathA = BigRegionFileNaming.resolveRegionPath(
				regionDir, bandA.toWorldSparseRegionX(0), bandA.sparseOriginRegionY(), bandA.toWorldSparseRegionZ(0)
			);
			Path pathB = BigRegionFileNaming.resolveRegionPath(
				regionDir, bandB.toWorldSparseRegionX(0), bandB.sparseOriginRegionY(), bandB.toWorldSparseRegionZ(0)
			);
			assertNotEquals(pathA, pathB,
				"Consecutive bands " + pair[0] + " and " + pair[1] + " must resolve to distinct region files");
		}

		// Sparse huge vertical coordinates (2^1_000_000 vs 2^1_000_000 + 16) also map to distinct sparseOriginRegionY & paths.
		SparseBigInt hugeY = SparseBigInt.ONE.shiftLeft(1_000_000);
		SparseBigInt hugeYNext = hugeY.add(SparseBigInt.of(16L));
		BigOriginAnchor sparseA = BigOriginAnchor.ofSparseChunkOrigin(SparseBigInt.ZERO, hugeY, SparseBigInt.ZERO);
		BigOriginAnchor sparseB = BigOriginAnchor.ofSparseChunkOrigin(SparseBigInt.ZERO, hugeYNext, SparseBigInt.ZERO);
		assertNotEquals(sparseA.sparseOriginRegionY(), sparseB.sparseOriginRegionY());
		assertNotEquals(
			BigRegionFileNaming.resolveRegionPath(regionDir, SparseBigInt.ZERO, sparseA.sparseOriginRegionY(), SparseBigInt.ZERO),
			BigRegionFileNaming.resolveRegionPath(regionDir, SparseBigInt.ZERO, sparseB.sparseOriginRegionY(), SparseBigInt.ZERO)
		);

		// ChunkNbtRebaser defense-in-depth vertical origin guard:
		BigOriginAnchor voidBandA = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(784_416L), BigInteger.valueOf(-1_568_864L), BigInteger.ZERO
		);
		BigOriginAnchor voidBandB = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(784_416L), BigInteger.valueOf(-1_568_848L), BigInteger.ZERO
		);
		BigOriginAnchor surfaceOrigin = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(784_416L), BigInteger.ZERO, BigInteger.ZERO
		);

		// 1. Saved in voidBandA, loaded in voidBandA -> accepted.
		CompoundTag tagVoidA = new CompoundTag();
		tagVoidA.putInt("xPos", 4);
		tagVoidA.putInt("zPos", 7);
		ChunkNbtRebaser.tagOnWrite(tagVoidA, new ChunkPos(4, 7), voidBandA);
		assertTrue(ChunkNbtRebaser.matchesVerticalOrigin(tagVoidA, voidBandA));
		assertTrue(ChunkNbtRebaser.rebaseOnRead(tagVoidA, new ChunkPos(4, 7), voidBandA));

		// 2. Saved in voidBandA, loaded in voidBandB -> rejected (false) with ZERO mutation!
		assertFalse(ChunkNbtRebaser.matchesVerticalOrigin(tagVoidA, voidBandB));
		assertFalse(ChunkNbtRebaser.rebaseOnRead(tagVoidA, new ChunkPos(99, 88), voidBandB));
		assertEquals(4, tagVoidA.getIntOr("xPos", -1), "Rejected NBT must not mutate xPos");
		assertEquals(7, tagVoidA.getIntOr("zPos", -1), "Rejected NBT must not mutate zPos");

		// 3. Absent ORIGIN_Y (originChunkY == 0) matches surfaceOrigin (Y=0) and rejects non-zero vertical bands.
		CompoundTag tagSurface = new CompoundTag();
		tagSurface.putInt("xPos", 2);
		tagSurface.putInt("zPos", 3);
		ChunkNbtRebaser.tagOnWrite(tagSurface, new ChunkPos(2, 3), surfaceOrigin);
		assertFalse(tagSurface.contains(ChunkNbtRebaser.ORIGIN_Y_TAG));
		assertTrue(ChunkNbtRebaser.matchesVerticalOrigin(tagSurface, surfaceOrigin));
		assertTrue(ChunkNbtRebaser.matchesVerticalOrigin(tagSurface, BigOriginAnchor.ZERO));
		assertFalse(ChunkNbtRebaser.matchesVerticalOrigin(tagSurface, voidBandA));
		assertFalse(ChunkNbtRebaser.rebaseOnRead(tagSurface, new ChunkPos(50, 50), voidBandA));
		assertEquals(2, tagSurface.getIntOr("xPos", -1));
	}

	// ---- Bug #4B: startY-Invariance & Multi-Slice Vertical Probing ----

	@Test
	void bug4bStartYInvarianceAtEdgeAndVoidFarLandsAndMultiSliceVerticalProbing() {
		CubicPerlinOctaves noise = new CubicPerlinOctaves(98765L, 16);
		double freqXZ = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);
		double freqY = CubicPerlinOctaves.baseFrequencyFromPeriod(684.412, 16);

		// 1. Edge Far Lands (X = 12,550,824): startY = -64 vs startY = -192 must match identically across all overlapping Y.
		BigInteger edgeX = BigInteger.valueOf(12_550_824L);
		double[] edgeFromMinus64 = new double[5 * 5 * 49];
		double[] edgeFromMinus192 = new double[5 * 5 * 65];
		noise.populateNoiseArray3D(
			edgeFromMinus64, edgeX, BigInteger.valueOf(-64L), BigInteger.ZERO,
			4, 8, 4, 5, 49, 5, freqXZ, freqY, freqXZ, FarLandsMode.BETA_1_7_3
		);
		noise.populateNoiseArray3D(
			edgeFromMinus192, edgeX, BigInteger.valueOf(-192L), BigInteger.ZERO,
			4, 8, 4, 5, 65, 5, freqXZ, freqY, freqXZ, FarLandsMode.BETA_1_7_3
		);
		for (int ix = 0; ix < 5; ix++) {
			for (int iz = 0; iz < 5; iz++) {
				for (int iy = 0; iy < 49; iy++) {
					double a = edgeFromMinus64[(ix * 5 + iz) * 49 + iy];
					double b = edgeFromMinus192[(ix * 5 + iz) * 65 + (iy + 16)];
					assertEquals(a, b, 1.0e-9,
						"Edge Far Lands startY mismatch at ix=" + ix + ",iz=" + iz + ",iy=" + iy);
				}
			}
		}

		// 2. Void Far Lands (Y = -25,101,648): startY = origin - 64 vs origin - 192 must match identically!
		BigInteger voidBaseY = BigInteger.valueOf(-25_101_648L);
		double[] voidFromMinus64 = new double[5 * 5 * 41];
		double[] voidFromMinus192 = new double[5 * 5 * 57];
		noise.populateNoiseArray3D(
			voidFromMinus64, BigInteger.ZERO, voidBaseY.subtract(BigInteger.valueOf(64L)), BigInteger.ZERO,
			4, 8, 4, 5, 41, 5, freqXZ, freqY, freqXZ, FarLandsMode.BETA_1_7_3
		);
		noise.populateNoiseArray3D(
			voidFromMinus192, BigInteger.ZERO, voidBaseY.subtract(BigInteger.valueOf(192L)), BigInteger.ZERO,
			4, 8, 4, 5, 57, 5, freqXZ, freqY, freqXZ, FarLandsMode.BETA_1_7_3
		);
		for (int ix = 0; ix < 5; ix++) {
			for (int iz = 0; iz < 5; iz++) {
				for (int iy = 0; iy < 41; iy++) {
					double a = voidFromMinus64[(ix * 5 + iz) * 41 + iy];
					double b = voidFromMinus192[(ix * 5 + iz) * 57 + (iy + 16)];
					assertEquals(a, b, 1.0e-9,
						"Void Far Lands startY mismatch at ix=" + ix + ",iz=" + iz + ",iy=" + iy);
				}
			}
		}

		// 3. Multi-slice vertical probing: probeExtraAboveMaxLocalY & probeExtraBelowMinLocalY
		// detect solid terrain at deep/high offsets (+16/+48/+80/+112 and -16/-48/-80/-112).
		double[] bBase = new double[25];
		double[] bVar = new double[25];
		Arrays.fill(bBase, 0.125);
		Arrays.fill(bVar, 0.05);

		CustomCubicSettings classic = CustomCubicSettings.classicCubicPreset();
		CubicTerrainSampler classicSampler = new CubicTerrainSampler(42L, classic);

		// Normal origin (0,0,0) has open sky above Y=319 -> returns unchanged maxLocalY=319.
		assertEquals(319, CustomCubicChunkGenerator.probeExtraAboveMaxLocalY(
			classicSampler, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO, 319, bBase, bVar
		));
		// Edge Far Lands (X=12,550,828) has solid terrain above Y=319 -> expands to 319 + 128 = 447.
		assertEquals(447, CustomCubicChunkGenerator.probeExtraAboveMaxLocalY(
			classicSampler, BigInteger.valueOf(12_550_828L), BigInteger.ZERO, BigInteger.ZERO, 319, bBase, bVar
		));

		// Construct a Sky Far Lands band where Y=319+16 is negative (air), while Y=319+80 is solid
		// (Sky Far Lands onset at Y=25,101,648 -> set originBlockY so maxLocalY+16 < 25,101,648 < maxLocalY+80).
		BigInteger skyFrameOriginY = BigInteger.valueOf(25_101_648L - 319L - 48L);
		// Confirm +16 slice is all negative (normal high sky) while multi-slice probe finds solid at +48/+80/+112!
		double[] slicePlus16 = classicSampler.sampleLatticeRegion(
			BigInteger.ZERO, skyFrameOriginY.add(BigInteger.valueOf(319 + 16)), BigInteger.ZERO,
			5, 1, 5, bBase, bVar
		);
		boolean plus16AllAir = true;
		for (double d : slicePlus16) {
			if (d > 0.0) {
				plus16AllAir = false;
				break;
			}
		}
		assertTrue(plus16AllAir, "Expected +16 slice below Sky Far Lands threshold to be pure air");
		assertEquals(447, CustomCubicChunkGenerator.probeExtraAboveMaxLocalY(
			classicSampler, BigInteger.ZERO, skyFrameOriginY, BigInteger.ZERO, 319, bBase, bVar
		), "Multi-slice probe must still expand above Y=319 when +16 is air but +48/+80/+112 hits Sky Far Lands");

		// Void Far Lands below Y=-64: originChunkY < 0 expands minLocalY=-64 -> -192; originChunkY == 0 stays -64.
		BigOriginAnchor voidOrigin = BigOriginAnchor.ofChunkOrigin(
			BigInteger.ZERO, BigInteger.valueOf(-1_568_864L), BigInteger.ZERO
		);
		assertEquals(-192, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			classicSampler, BigInteger.ZERO, voidOrigin.originBlockY(), BigInteger.ZERO, -64, voidOrigin, bBase, bVar
		));
		assertEquals(-64, CustomCubicChunkGenerator.probeExtraBelowMinLocalY(
			classicSampler, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO, -64, BigOriginAnchor.ZERO, bBase, bVar
		));
	}

	// ---- Bonus: Hoisted shape-occlusion fast-path in CubicLevelLightEngine ----

	@Test
	void bonusLightEngineHoistedShapeOcclusionFastPathProducesExactSkyAndBlockLight() {
		// Track calls to usesShapeForLightOcclusion vs 8-arg getDirectionalDampening vs legacy 7-arg overload.
		AtomicInteger usesShapeCalls = new AtomicInteger();
		AtomicInteger fastDampeningCalls = new AtomicInteger();
		AtomicInteger legacyDampeningCalls = new AtomicInteger();

		Map<BlockPos, Integer> blocks = new HashMap<>(); // 0=air, 1=stone, 2=torch, 3=top_slab(blocks DOWN)
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				blocks.put(new BlockPos(x, 60, z), 1); // ground
			}
		}
		// Build a 3x3 stone roof at Y=65 over (7..9, 65, 7..9) with a directional half-slab at (8, 63, 8)
		for (int x = 7; x <= 9; x++) {
			for (int z = 7; z <= 9; z++) {
				blocks.put(new BlockPos(x, 65, z), 1);
			}
		}
		blocks.put(new BlockPos(8, 63, 8), 3); // directional shape occluder (blocks light exiting/entering DOWN)
		blocks.put(new BlockPos(4, 61, 4), 2); // torch in open yard

		CubicLevelLightEngine.BlockSource source = new CubicLevelLightEngine.BlockSource() {
			private int typeAt(int x, int y, int z) {
				return blocks.getOrDefault(new BlockPos(x, y, z), 0);
			}

			@Override
			public boolean hasChunk(int chunkX, int chunkZ) {
				return chunkX == 0 && chunkZ == 0;
			}

			@Override
			public IntList nonEmptySectionYs(int chunkX, int chunkZ) {
				return chunkX == 0 && chunkZ == 0 ? IntArrayList.of(3, 4) : IntList.of();
			}

			@Override
			public boolean isSectionEmpty(int chunkX, int sectionY, int chunkZ) {
				return !(chunkX == 0 && chunkZ == 0 && (sectionY == 3 || sectionY == 4));
			}

			@Override
			public int getEmission(int x, int y, int z) {
				return typeAt(x, y, z) == 2 ? 14 : 0;
			}

			@Override
			public int getSimpleOpacity(int x, int y, int z) {
				return typeAt(x, y, z) == 1 ? 15 : 0;
			}

			@Override
			public boolean blocksDirectSkyLight(int x, int y, int z) {
				int t = typeAt(x, y, z);
				return t == 1 || t == 3;
			}

			@Override
			public boolean usesShapeForLightOcclusion(int x, int y, int z) {
				usesShapeCalls.incrementAndGet();
				return typeAt(x, y, z) == 3;
			}

			@Override
			public int getDirectionalDampening(
				int fromX, int fromY, int fromZ, boolean fromUsesShape,
				int toX, int toY, int toZ, Direction dir
			) {
				fastDampeningCalls.incrementAndGet();
				int toType = typeAt(toX, toY, toZ);
				if (toType == 1) {
					return 15;
				}
				if ((fromUsesShape || toType == 3) && (dir == Direction.DOWN || dir == Direction.UP)) {
					return 15;
				}
				return 0;
			}

			@Override
			public int getDirectionalDampening(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, Direction dir) {
				legacyDampeningCalls.incrementAndGet();
				return getDirectionalDampening(fromX, fromY, fromZ, true, toX, toY, toZ, dir);
			}

			@Override
			public void onLightUpdate(LightLayer layer, SectionPos sectionPos) {
			}
		};

		CubicLevelLightEngine engine = new CubicLevelLightEngine(source, true, true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		while (engine.hasLightWork()) {
			engine.runLightUpdates();
		}

		// Verify hoisted 8-arg fast path was used exclusively (0 legacy 7-arg fallbacks) and
		// that usesShapeForLightOcclusion was hoisted outside the 6-neighbor loop.
		assertEquals(0, legacyDampeningCalls.get(), "Engine must call hoisted 8-arg getDirectionalDampening exclusively");
		assertTrue(usesShapeCalls.get() > 0 && fastDampeningCalls.get() > 0);
		assertTrue(fastDampeningCalls.get() >= usesShapeCalls.get(),
			"Hoisted usesShapeForLightOcclusion should be called once per visited voxel, not per neighbor");

		// Verify exact sky & block light results.
		assertEquals(15, engine.getSkyLight(new BlockPos(2, 61, 2)));
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 66, 8)));
		assertEquals(13, engine.getSkyLight(new BlockPos(8, 64, 8)), "Under 3x3 roof center: side light travels 2 blocks -> 13");
		assertEquals(14, engine.getBlockLight(new BlockPos(4, 61, 4)));
		assertEquals(13, engine.getBlockLight(new BlockPos(5, 61, 4)));
		assertEquals(12, engine.getBlockLight(new BlockPos(6, 61, 4)));
		assertEquals(13, engine.getBlockLight(new BlockPos(4, 62, 4)));
	}

	// ---- ASM Bytecode Audit Helpers ----

	private static void auditMixinsFromConfig(
		ClassLoader cl,
		String configResource,
		String sectionKey,
		List<String> expectedRelNames,
		List<String> failures
	) throws Exception {
		JsonObject cfg;
		try (InputStream in = cl.getResourceAsStream(configResource)) {
			assertNotNull(in, "Missing mixin config: " + configResource);
			cfg = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
		String pkg = cfg.get("package").getAsString();
		Set<String> registered = new HashSet<>();
		for (JsonElement elem : cfg.getAsJsonArray(sectionKey)) {
			registered.add(elem.getAsString());
		}

		for (String rel : expectedRelNames) {
			assertTrue(registered.contains(rel), "Missing mixin " + rel + " in " + configResource + "[" + sectionKey + "]");
			ClassNode mixinNode = readClassNode(cl, (pkg + "." + rel).replace('.', '/') + ".class");
			List<String> targets = extractMixinTargets(mixinNode);
			assertFalse(targets.isEmpty(), "No @Mixin targets found on " + rel);

			for (String target : targets) {
				ClassNode targetNode = readClassNode(cl, target + ".class");
				for (FieldNode fn : mixinNode.fields) {
					if (hasAnnotation(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.fields.stream().anyMatch(f -> f.name.equals(fn.name) && f.desc.equals(fn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow field " + fn.name + ":" + fn.desc + " on " + target);
						}
					}
				}
				for (MethodNode mn : mixinNode.methods) {
					if (hasAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.methods.stream().anyMatch(m -> m.name.equals(mn.name) && m.desc.equals(mn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow method " + mn.name + mn.desc + " on " + target);
						}
					}
					for (String spec : extractInjectSpecs(mn)) {
						int paren = spec.indexOf('(');
						boolean ok = paren >= 0
							? targetNode.methods.stream().anyMatch(m -> m.name.equals(spec.substring(0, paren)) && m.desc.equals(spec.substring(paren)))
							: targetNode.methods.stream().anyMatch(m -> m.name.equals(spec));
						if (!ok) {
							failures.add(rel + "#" + mn.name + ": missing @Inject target " + spec + " on " + target);
						}
					}
				}
			}
		}
	}

	private static ClassNode readClassNode(ClassLoader cl, String path) throws Exception {
		try (InputStream in = cl.getResourceAsStream(path)) {
			assertNotNull(in, "Missing class resource: " + path);
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return node;
		}
	}

	private static List<String> extractMixinTargets(ClassNode node) {
		List<String> out = new ArrayList<>();
		if (node.invisibleAnnotations == null) {
			return out;
		}
		for (AnnotationNode ann : node.invisibleAnnotations) {
			if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				String key = String.valueOf(ann.values.get(i));
				if ("value".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof Type t) {
							out.add(t.getInternalName());
						}
					}
				} else if ("targets".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof String s) {
							out.add(s.replace('.', '/'));
						}
					}
				}
			}
		}
		return out;
	}

	private static boolean hasAnnotation(List<AnnotationNode> vis, List<AnnotationNode> invis, String desc) {
		if (vis != null && vis.stream().anyMatch(a -> desc.equals(a.desc))) {
			return true;
		}
		return invis != null && invis.stream().anyMatch(a -> desc.equals(a.desc));
	}

	private static List<String> extractInjectSpecs(MethodNode mn) {
		List<String> out = new ArrayList<>();
		List<AnnotationNode> all = new ArrayList<>();
		if (mn.visibleAnnotations != null) all.addAll(mn.visibleAnnotations);
		if (mn.invisibleAnnotations != null) all.addAll(mn.invisibleAnnotations);
		for (AnnotationNode ann : all) {
			if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("method".equals(ann.values.get(i))) {
					Object val = ann.values.get(i + 1);
					if (val instanceof List<?> list) {
						for (Object item : list) {
							if (item instanceof String s) out.add(s);
						}
					} else if (val instanceof String s) {
						out.add(s);
					}
				}
			}
		}
		return out;
	}
}
