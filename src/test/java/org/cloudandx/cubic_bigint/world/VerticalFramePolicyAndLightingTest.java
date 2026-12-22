package org.cloudandx.cubic_bigint.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.junit.jupiter.api.Test;

class VerticalFramePolicyAndLightingTest {
	@Test
	void classifiesSurfaceHighSkyAndDeepUndergroundAnchorsAccurately() {
		assertEquals(VerticalFramePolicy.VerticalBand.SURFACE_BAND, VerticalFramePolicy.classify(BigOriginAnchor.ZERO));

		BigOriginAnchor horizontalOnly = BigOriginAnchor.forTargetWorldPosition(
			new BigVec3(new BigDecimal(BigInteger.TEN.pow(500)), BigDecimal.valueOf(100), new BigDecimal(BigInteger.TEN.pow(500).negate()))
		);
		assertEquals(VerticalFramePolicy.VerticalBand.SURFACE_BAND, VerticalFramePolicy.classify(horizontalOnly));

		// Reproduces /tp @s Integer.MAX_VALUE Integer.MAX_VALUE Integer.MAX_VALUE.
		BigOriginAnchor intMax3D = BigOriginAnchor.forTargetWorldPosition(
			new BigVec3(
				BigDecimal.valueOf(Integer.MAX_VALUE),
				BigDecimal.valueOf(Integer.MAX_VALUE),
				BigDecimal.valueOf(Integer.MAX_VALUE)
			)
		);
		assertEquals(VerticalFramePolicy.VerticalBand.HIGH_SKY, VerticalFramePolicy.classify(intMax3D));
		assertTrue(intMax3D.originChunkY().signum() > 0);
		assertTrue(intMax3D.originRegionY().signum() > 0);

		BigOriginAnchor deepNeg = BigOriginAnchor.forTargetWorldPosition(
			new BigVec3(BigDecimal.ZERO, new BigDecimal(BigInteger.TEN.pow(500).negate()), BigDecimal.ZERO)
		);
		assertEquals(VerticalFramePolicy.VerticalBand.DEEP_UNDERGROUND, VerticalFramePolicy.classify(deepNeg));
		assertTrue(deepNeg.originChunkY().signum() < 0);
		assertTrue(deepNeg.originRegionY().signum() < 0);
	}

	@Test
	void cullsCloudsWeatherAndHorizonUsingTrueBigIntegerAltitude() {
		float overworldCloudY = 192.33F;

		// Normal surface & extreme horizontal surface (X = 10^500, Y = 100) keep clouds & weather.
		BigOriginAnchor extremeHorizontal = BigOriginAnchor.forTargetWorldPosition(
			new BigVec3(new BigDecimal(BigInteger.TEN.pow(500)), BigDecimal.valueOf(100), BigDecimal.ZERO)
		);
		assertTrue(VerticalFramePolicy.shouldRenderClouds(BigOriginAnchor.ZERO, overworldCloudY, 100.0));
		assertTrue(VerticalFramePolicy.shouldRenderClouds(BigOriginAnchor.ZERO, overworldCloudY, 1000.0));
		assertTrue(VerticalFramePolicy.shouldRenderClouds(extremeHorizontal, overworldCloudY, 100.0));
		assertTrue(VerticalFramePolicy.shouldRenderWeather(extremeHorizontal, 100.0));

		// Extreme native Y = 10000 hides clouds & weather cleanly.
		assertFalse(VerticalFramePolicy.shouldRenderClouds(BigOriginAnchor.ZERO, overworldCloudY, 10000.0));
		assertFalse(VerticalFramePolicy.shouldRenderWeather(BigOriginAnchor.ZERO, 10000.0));

		// Exact reported bug case: OriginChunk[134217728, 134217696, 134217696], localY = 205.6 -> NO clouds, NO weather, NOT below minY.
		BigOriginAnchor highSkyAnchor = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(134_217_728L),
			BigInteger.valueOf(134_217_696L),
			BigInteger.valueOf(134_217_696L)
		);
		assertFalse(VerticalFramePolicy.shouldRenderClouds(highSkyAnchor, overworldCloudY, 205.6));
		assertFalse(VerticalFramePolicy.shouldRenderWeather(highSkyAnchor, 205.6));
		assertFalse(VerticalFramePolicy.isCameraBelowMinY(highSkyAnchor, -200.0, -64));

		// Deep underground at Y = -10^500: NO clouds, NO weather, ALWAYS below minY, sky occluded in Overworld.
		BigOriginAnchor deepAnchor = BigOriginAnchor.forTargetWorldPosition(
			new BigVec3(BigDecimal.ZERO, new BigDecimal(BigInteger.TEN.pow(500).negate()), BigDecimal.ZERO)
		);
		assertFalse(VerticalFramePolicy.shouldRenderClouds(deepAnchor, overworldCloudY, 200.0));
		assertFalse(VerticalFramePolicy.shouldRenderWeather(deepAnchor, 200.0));
		assertTrue(VerticalFramePolicy.isCameraBelowMinY(deepAnchor, 300.0, -64));
		assertTrue(VerticalFramePolicy.isSkyOccludedAboveFrame(Level.OVERWORLD, deepAnchor));
		assertFalse(VerticalFramePolicy.isSkyOccludedAboveFrame(Level.END, deepAnchor));
		assertFalse(VerticalFramePolicy.isSkyOccludedAboveFrame(Level.OVERWORLD, highSkyAnchor));
	}

	@Test
	void deepUndergroundSkyOcclusionKeepsCarvedChambersPitchBlackWhileTorchesStillWork() {
		SimpleBlockSource world = new SimpleBlockSource();
		world.addChunk(0, 0);
		// Solid floor at local Y = 10, open air above inside the deep underground frame.
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				world.setOpaque(x, 10, z);
			}
		}

		CubicLevelLightEngine engine = new CubicLevelLightEngine(world, true, true);
		engine.setSkyOccludedAboveFrame(true);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();

		// Even with zero blocks above inside this deep frame, sky light MUST be 0 (pitch black).
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 11, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 250, 8)));
		assertEquals(0, engine.getRawBrightness(new BlockPos(8, 11, 8), 0));

		// Mining a block or placing/removing a ceiling never leaks sunlight while occluded above.
		world.setOpaque(8, 20, 8);
		engine.checkBlock(new BlockPos(8, 20, 8));
		engine.runLightUpdates();
		world.setAir(8, 20, 8);
		engine.checkBlock(new BlockPos(8, 20, 8));
		engine.runLightUpdates();
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 11, 8)));
		assertEquals(0, engine.getSkyLight(new BlockPos(8, 20, 8)));

		// Torches still illuminate pitch-black deep rooms cleanly and clear with zero ghost light.
		BlockPos torch = new BlockPos(8, 11, 8);
		world.setTorch(8, 11, 8);
		engine.checkBlock(torch);
		engine.runLightUpdates();
		assertEquals(0, engine.getSkyLight(torch));
		assertEquals(14, engine.getBlockLight(torch));
		assertEquals(13, engine.getBlockLight(new BlockPos(9, 11, 8)));
		assertEquals(14, engine.getRawBrightness(torch, 0));

		world.setAir(8, 11, 8);
		engine.checkBlock(torch);
		engine.runLightUpdates();
		assertEquals(0, engine.getBlockLight(torch));
		assertEquals(0, engine.getRawBrightness(torch, 0));

		// Rebasing back to high sky clears & restores full open skylight (15).
		engine.clearAll();
		engine.setSkyOccludedAboveFrame(false);
		engine.propagateLightSources(new ChunkPos(0, 0));
		engine.runLightUpdates();
		assertEquals(15, engine.getSkyLight(new BlockPos(8, 11, 8)));
	}

	private static final class SimpleBlockSource implements CubicLevelLightEngine.BlockSource {
		private final Map<Long, Boolean> chunks = new HashMap<>();
		private final Map<Long, Integer> opacity = new HashMap<>();
		private final Map<Long, Integer> emission = new HashMap<>();

		void addChunk(int cx, int cz) {
			chunks.put(ChunkPos.pack(cx, cz), Boolean.TRUE);
		}

		void setOpaque(int x, int y, int z) {
			long k = BlockPos.asLong(x, y, z);
			opacity.put(k, 15);
			emission.remove(k);
		}

		void setTorch(int x, int y, int z) {
			long k = BlockPos.asLong(x, y, z);
			opacity.remove(k);
			emission.put(k, 14);
		}

		void setAir(int x, int y, int z) {
			long k = BlockPos.asLong(x, y, z);
			opacity.remove(k);
			emission.remove(k);
		}

		@Override
		public boolean hasChunk(int chunkX, int chunkZ) {
			return chunks.containsKey(ChunkPos.pack(chunkX, chunkZ));
		}

		@Override
		public IntList nonEmptySectionYs(int chunkX, int chunkZ) {
			IntArrayList out = new IntArrayList();
			for (int sy = -4; sy <= 20; sy++) {
				if (!isSectionEmpty(chunkX, sy, chunkZ)) {
					out.add(sy);
				}
			}
			return out;
		}

		@Override
		public boolean isSectionEmpty(int chunkX, int sectionY, int chunkZ) {
			int minX = chunkX << 4;
			int minY = sectionY << 4;
			int minZ = chunkZ << 4;
			for (int y = minY; y < minY + 16; y++) {
				for (int z = minZ; z < minZ + 16; z++) {
					for (int x = minX; x < minX + 16; x++) {
						long k = BlockPos.asLong(x, y, z);
						if (opacity.containsKey(k) || emission.containsKey(k)) {
							return false;
						}
					}
				}
			}
			return true;
		}

		@Override
		public int getEmission(int blockX, int blockY, int blockZ) {
			return emission.getOrDefault(BlockPos.asLong(blockX, blockY, blockZ), 0);
		}

		@Override
		public int getSimpleOpacity(int blockX, int blockY, int blockZ) {
			return opacity.getOrDefault(BlockPos.asLong(blockX, blockY, blockZ), 0);
		}

		@Override
		public boolean blocksDirectSkyLight(int blockX, int blockY, int blockZ) {
			return getSimpleOpacity(blockX, blockY, blockZ) > 0;
		}

		@Override
		public int getDirectionalDampening(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, Direction dir) {
			return getSimpleOpacity(toX, toY, toZ);
		}

		@Override
		public void onLightUpdate(LightLayer layer, SectionPos sectionPos) {
		}
	}
}
