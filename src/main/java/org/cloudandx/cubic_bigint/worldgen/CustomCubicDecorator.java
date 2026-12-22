package org.cloudandx.cubic_bigint.worldgen;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.LakeConfig;
import org.cloudandx.cubic_bigint.worldgen.config.OreConfig;

/**
 * Places custom ores (uniform and periodic Gaussian), custom probability-curve lakes, and dungeons
 * for Custom Cubic worlds at any vertical BigOriginAnchor frame.
 */
public final class CustomCubicDecorator {
	/** Read-only block lookup used to validate lake enclosure without requiring a full server world. */
	@FunctionalInterface
	public interface BlockSampler {
		BlockState getBlockState(int x, int y, int z);
	}

	private static final Set<Block> NATURAL_TERRAIN_BLOCKS = buildNaturalTerrainBlocks();

	private static Set<Block> buildNaturalTerrainBlocks() {
		HashSet<Block> blocks = new HashSet<>(List.of(
			Blocks.STONE,
			Blocks.DEEPSLATE,
			Blocks.DIRT,
			Blocks.COARSE_DIRT,
			Blocks.ROOTED_DIRT,
			Blocks.GRASS_BLOCK,
			Blocks.PODZOL,
			Blocks.MYCELIUM,
			Blocks.SAND,
			Blocks.RED_SAND,
			Blocks.SANDSTONE,
			Blocks.RED_SANDSTONE,
			Blocks.TERRACOTTA,
			Blocks.GRAVEL,
			Blocks.SNOW_BLOCK,
			Blocks.MUD,
			Blocks.CLAY,
			Blocks.TUFF,
			Blocks.GRANITE,
			Blocks.DIORITE,
			Blocks.ANDESITE,
			Blocks.CALCITE,
			Blocks.DRIPSTONE_BLOCK,
			Blocks.NETHERRACK,
			Blocks.BASALT,
			Blocks.SMOOTH_BASALT,
			Blocks.BLACKSTONE,
			Blocks.END_STONE
		));
		blocks.addAll(Blocks.DYED_TERRACOTTA.asList());
		return Set.copyOf(blocks);
	}

	private static final Set<Block> CARVABLE_SURFACE_COVER = Set.of(
		Blocks.SNOW,
		Blocks.SHORT_GRASS,
		Blocks.TALL_GRASS,
		Blocks.FERN,
		Blocks.LARGE_FERN,
		Blocks.DEAD_BUSH
	);

	private CustomCubicDecorator() {
	}

	public static void decorate(
		WorldGenLevel level,
		ChunkAccess chunk,
		CustomCubicSettings settings,
		BigOriginAnchor origin,
		long worldSeed
	) {
		ChunkPos localPos = chunk.getPos();
		long realChunkXLow = origin.sparseOriginChunkX().longValue() + localPos.x();
		long realChunkYLow = origin.sparseOriginChunkY().longValue();
		long realChunkZLow = origin.sparseOriginChunkZ().longValue() + localPos.z();
		SparseBigInt sparseOriginY = origin.sparseOriginBlockY();
		boolean extremeOriginY = sparseOriginY.bitLength() > 52L;
		long realOriginY = extremeOriginY ? 0L : sparseOriginY.longValue();

		long chunkSeed = mixSeed(worldSeed, realChunkXLow, realChunkYLow, realChunkZLow);
		Random random = new Random(chunkSeed);

		int minLocalY = chunk.getMinY();
		int maxLocalY = minLocalY + chunk.getHeight() - 1;
		int baseX = localPos.getMinBlockX();
		int baseZ = localPos.getMinBlockZ();

		BlockPos centerProbe = new BlockPos(baseX + 8, Math.max(minLocalY, Math.min(maxLocalY, 64)), baseZ + 8);
		Identifier chunkBiomeId = resolveBiomeId(level.getBiome(centerProbe));

		placeCustomOres(
			level, chunk, settings, random, baseX, baseZ, minLocalY, maxLocalY,
			realOriginY, extremeOriginY, sparseOriginY.signum(), chunkBiomeId
		);
		if (!extremeOriginY && origin.sparseOriginChunkY().signum() <= 0) {
			placeCustomLakes(level, chunk, settings, random, baseX, baseZ, minLocalY, maxLocalY, realOriginY, chunkBiomeId);
		}
		if (settings.dungeons && settings.dungeonCount > 0) {
			placeDungeons(level, settings, random, baseX, baseZ, minLocalY, maxLocalY);
		}
	}

	private static void placeCustomOres(
		WorldGenLevel level,
		ChunkAccess chunk,
		CustomCubicSettings settings,
		Random random,
		int baseX,
		int baseZ,
		int minLocalY,
		int maxLocalY,
		long realOriginY,
		boolean extremeOriginY,
		int originYSign,
		Identifier chunkBiomeId
	) {
		double realMinY = extremeOriginY ? 0.0 : (realOriginY + minLocalY);
		double realMaxY = extremeOriginY ? 0.0 : (realOriginY + maxLocalY);

		for (OreConfig ore : settings.ores) {
			if (ore.spawnTries() <= 0 || ore.spawnProbability() <= 0.0F) {
				continue;
			}
			if (!ore.allowsBiome(chunkBiomeId)) {
				continue;
			}
			double minAllowedY = settings.heightFactorToBlocks(ore.minHeightFactor());
			double maxAllowedY = settings.heightFactorToBlocks(ore.maxHeightFactor());
			int clampedMinLocalY;
			int clampedMaxLocalY;
			if (extremeOriginY) {
				boolean unboundedInDir = originYSign > 0
					? (Double.isInfinite(maxAllowedY) && maxAllowedY > 0.0)
					: (Double.isInfinite(minAllowedY) && minAllowedY < 0.0);
				if (!unboundedInDir) {
					continue;
				}
				clampedMinLocalY = minLocalY;
				clampedMaxLocalY = maxLocalY;
			} else {
				if (realMaxY < minAllowedY || realMinY > maxAllowedY) {
					continue;
				}
				clampedMinLocalY = Double.isInfinite(minAllowedY)
					? minLocalY
					: Math.max(minLocalY, (int) Math.floor(minAllowedY - realOriginY));
				clampedMaxLocalY = Double.isInfinite(maxAllowedY)
					? maxLocalY
					: Math.min(maxLocalY, (int) Math.ceil(maxAllowedY - realOriginY));
			}
			if (clampedMaxLocalY < clampedMinLocalY) {
				continue;
			}

			int span = clampedMaxLocalY - clampedMinLocalY + 1;
			for (int t = 0; t < ore.spawnTries(); t++) {
				if (ore.spawnProbability() < 1.0F && random.nextFloat() > ore.spawnProbability()) {
					continue;
				}
				int localY;
				if (!extremeOriginY && ore.distribution() == OreConfig.Distribution.PERIODIC_GAUSS) {
					double centerBlocks = settings.heightFactorToBlocks(ore.gaussianCenter());
					double spacingBlocks = Math.max(4.0, ore.gaussianSpacing() * settings.expectedHeightVariation);
					double stdDevBlocks = Math.max(1.0, ore.gaussianStdDev() * settings.expectedHeightVariation);
					double k = Math.round(((realMinY + realMaxY) * 0.5 - centerBlocks) / spacingBlocks);
					double beltCenter = centerBlocks + k * spacingBlocks;
					double targetRealY = beltCenter + random.nextGaussian() * stdDevBlocks;
					localY = (int) Math.round(targetRealY - realOriginY);
					if (localY < clampedMinLocalY || localY > clampedMaxLocalY) {
						continue;
					}
				} else {
					localY = clampedMinLocalY + random.nextInt(span);
				}

				int x = baseX + random.nextInt(16);
				int z = baseZ + random.nextInt(16);
				placeOreVein(level, chunk, random, x, localY, z, ore.spawnSize(), ore.blockState(), minLocalY, maxLocalY);
			}
		}
	}

	private static void placeOreVein(
		WorldGenLevel level,
		ChunkAccess chunk,
		Random random,
		int startX,
		int startY,
		int startZ,
		int size,
		BlockState state,
		int minLocalY,
		int maxLocalY
	) {
		int minChunkX = chunk.getPos().getMinBlockX();
		int maxChunkX = minChunkX + 15;
		int minChunkZ = chunk.getPos().getMinBlockZ();
		int maxChunkZ = minChunkZ + 15;

		float angle = random.nextFloat() * (float) Math.PI;
		double dx = Math.sin(angle) * size / 8.0;
		double dz = Math.cos(angle) * size / 8.0;
		double x0 = startX + dx;
		double x1 = startX - dx;
		double z0 = startZ + dz;
		double z1 = startZ - dz;
		double y0 = startY + random.nextInt(3) - 2;
		double y1 = startY + random.nextInt(3) - 2;

		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int i = 0; i < size; i++) {
			float frac = size <= 1 ? 0.5F : (float) i / (float) (size - 1);
			double cx = x0 + (x1 - x0) * frac;
			double cy = y0 + (y1 - y0) * frac;
			double cz = z0 + (z1 - z0) * frac;
			double radius = (Math.sin(Math.PI * frac) + 1.0) * (random.nextDouble() * size / 16.0) + 0.5;
			double rx = radius * 0.5;

			int bx0 = Math.max(minChunkX, (int) Math.floor(cx - rx));
			int bx1 = Math.min(maxChunkX, (int) Math.floor(cx + rx));
			int by0 = Math.max(minLocalY, (int) Math.floor(cy - rx));
			int by1 = Math.min(maxLocalY, (int) Math.floor(cy + rx));
			int bz0 = Math.max(minChunkZ, (int) Math.floor(cz - rx));
			int bz1 = Math.min(maxChunkZ, (int) Math.floor(cz + rx));

			for (int bx = bx0; bx <= bx1; bx++) {
				double nx = (bx + 0.5 - cx) / rx;
				if (nx * nx >= 1.0) {
					continue;
				}
				for (int by = by0; by <= by1; by++) {
					double ny = (by + 0.5 - cy) / rx;
					if (nx * nx + ny * ny >= 1.0) {
						continue;
					}
					for (int bz = bz0; bz <= bz1; bz++) {
						double nz = (bz + 0.5 - cz) / rx;
						if (nx * nx + ny * ny + nz * nz < 1.0) {
							cursor.set(bx, by, bz);
							BlockState existing = level.getBlockState(cursor);
							if (isReplaceableRock(existing)) {
								level.setBlock(cursor, adaptDeepslateOre(state, existing), 2);
							}
						}
					}
				}
			}
		}
	}

	private static void placeCustomLakes(
		WorldGenLevel level,
		ChunkAccess chunk,
		CustomCubicSettings settings,
		Random random,
		int baseX,
		int baseZ,
		int minLocalY,
		int maxLocalY,
		long realOriginY,
		Identifier chunkBiomeId
	) {
		int minChunkX = chunk.getPos().getMinBlockX();
		int maxChunkX = minChunkX + 15;
		int minChunkZ = chunk.getPos().getMinBlockZ();
		int maxChunkZ = minChunkZ + 15;
		BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
		BlockSampler sampler = (x, y, z) -> level.getBlockState(probe.set(x, y, z));

		for (LakeConfig lake : settings.lakes) {
			if (!lake.allowsBiome(chunkBiomeId)) {
				continue;
			}
			// Surface lake attempt: must sit above sea level on solid enclosed ground.
			int sx = baseX + 4 + random.nextInt(8);
			int sz = baseZ + 4 + random.nextInt(8);
			int surfaceY = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, sx & 15, sz & 15) - 1;
			if (surfaceY >= minLocalY + 5
				&& surfaceY <= maxLocalY - 5
				&& (realOriginY + surfaceY) > settings.waterLevel + 1.0) {
				double surfProb = lake.surfaceProbability().evaluate(realOriginY + surfaceY);
				if (surfProb > 0.0 && random.nextDouble() < surfProb) {
					carveLakeBasin(
						level, sampler, random, sx, surfaceY - 1, sz, lake.blockState(), false,
						minChunkX, maxChunkX, minLocalY + 1, maxLocalY - 2, minChunkZ, maxChunkZ
					);
				}
			}

			// Underground lake attempt: strictly below surfaceY - 8 with a solid natural rock roof.
			int ux = baseX + 4 + random.nextInt(8);
			int uz = baseZ + 4 + random.nextInt(8);
			int underSurfaceY = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, ux & 15, uz & 15) - 1;
			if (underSurfaceY > minLocalY + 12) {
				int maxUy = Math.min(maxLocalY - 6, underSurfaceY - 8);
				int minUy = minLocalY + 4;
				if (maxUy >= minUy) {
					int uy = minUy + random.nextInt(maxUy - minUy + 1);
					double underProb = lake.undergroundProbability().evaluate(realOriginY + uy);
					if (underProb > 0.0 && random.nextDouble() < underProb) {
						carveLakeBasin(
							level, sampler, random, ux, uy, uz, lake.blockState(), true,
							minChunkX, maxChunkX, minLocalY + 1, maxLocalY - 2, minChunkZ, maxChunkZ
						);
					}
				}
			}
		}
	}

	/** Returns true only for solid natural terrain blocks allowed to enclose a lake basin. */
	public static boolean isNaturalTerrainBlock(BlockState state) {
		return state != null && NATURAL_TERRAIN_BLOCKS.contains(state.getBlock());
	}

	/**
	 * Pre-validates a lake ellipsoid and its 1-block surrounding shell so lakes never float in air,
	 * leak down cliffs, or cut through villages, trees, oceans, or other structures.
	 */
	public static boolean canPlaceLakeBasin(
		BlockSampler sampler,
		int cx,
		int cy,
		int cz,
		int rx,
		int ry,
		int rz,
		boolean underground
	) {
		if (rx < 1 || ry < 1 || rz < 1) {
			return false;
		}
		if (underground) {
			// Require solid natural rock directly above the underground lake roof.
			int roofY = cy + ry + 1;
			if (!isNaturalTerrainBlock(sampler.getBlockState(cx, roofY, cz))
				|| !isNaturalTerrainBlock(sampler.getBlockState(cx - 1, roofY, cz))
				|| !isNaturalTerrainBlock(sampler.getBlockState(cx + 1, roofY, cz))
				|| !isNaturalTerrainBlock(sampler.getBlockState(cx, roofY, cz - 1))
				|| !isNaturalTerrainBlock(sampler.getBlockState(cx, roofY, cz + 1))) {
				return false;
			}
		}

		for (int dx = -rx - 1; dx <= rx + 1; dx++) {
			for (int dz = -rz - 1; dz <= rz + 1; dz++) {
				for (int dy = -ry - 1; dy <= ry + 1; dy++) {
					boolean inside = isInsideEllipsoid(dx, dy, dz, rx, ry, rz);
					if (inside) {
						BlockState cur = sampler.getBlockState(cx + dx, cy + dy, cz + dz);
						if (cur.is(Blocks.BEDROCK) || !cur.getFluidState().isEmpty()) {
							return false;
						}
						if (dy <= 0) {
							// Entire liquid bowl must carve out of solid natural earth/rock.
							if (!isNaturalTerrainBlock(cur)) {
								return false;
							}
						} else if (!cur.isAir() && !isNaturalTerrainBlock(cur) && !CARVABLE_SURFACE_COVER.contains(cur.getBlock())) {
							// Never carve through logs, leaves, village buildings, or other structures.
							return false;
						}
						continue;
					}

					if (!touchesEllipsoid(dx, dy, dz, rx, ry, rz)) {
						continue;
					}

					BlockState shell = sampler.getBlockState(cx + dx, cy + dy, cz + dz);
					if (dy <= 0) {
						// Every floor and rim block holding the liquid must be solid natural terrain.
						if (!isNaturalTerrainBlock(shell)) {
							return false;
						}
					} else {
						if (!shell.getFluidState().isEmpty()) {
							return false;
						}
						if (underground && isInsideEllipsoid(dx, dy - 1, dz, rx, ry, rz) && !isNaturalTerrainBlock(shell)) {
							return false;
						}
					}
				}
			}
		}
		return true;
	}

	private static boolean isInsideEllipsoid(int dx, int dy, int dz, int rx, int ry, int rz) {
		double nx = (double) dx / (rx + 0.5);
		double ny = (double) dy / (ry + 0.5);
		double nz = (double) dz / (rz + 0.5);
		return nx * nx + ny * ny + nz * nz <= 1.0;
	}

	private static boolean touchesEllipsoid(int dx, int dy, int dz, int rx, int ry, int rz) {
		return isInsideEllipsoid(dx - 1, dy, dz, rx, ry, rz)
			|| isInsideEllipsoid(dx + 1, dy, dz, rx, ry, rz)
			|| isInsideEllipsoid(dx, dy - 1, dz, rx, ry, rz)
			|| isInsideEllipsoid(dx, dy + 1, dz, rx, ry, rz)
			|| isInsideEllipsoid(dx, dy, dz - 1, rx, ry, rz)
			|| isInsideEllipsoid(dx, dy, dz + 1, rx, ry, rz);
	}

	private static void carveLakeBasin(
		WorldGenLevel level,
		BlockSampler sampler,
		Random random,
		int cx,
		int cy,
		int cz,
		BlockState fluidState,
		boolean underground,
		int minX,
		int maxX,
		int minY,
		int maxY,
		int minZ,
		int maxZ
	) {
		int rx = 2 + random.nextInt(2);
		int rz = 2 + random.nextInt(2);
		int ry = 2;

		// Ensure the entire basin plus 1-block shell sits cleanly within bounds (no sliced chunk edges).
		if (cx - rx - 1 < minX || cx + rx + 1 > maxX
			|| cz - rz - 1 < minZ || cz + rz + 1 > maxZ
			|| cy - ry - 1 < minY || cy + ry + 1 > maxY) {
			return;
		}
		if (!canPlaceLakeBasin(sampler, cx, cy, cz, rx, ry, rz, underground)) {
			return;
		}

		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dx = -rx; dx <= rx; dx++) {
			int bx = cx + dx;
			for (int dz = -rz; dz <= rz; dz++) {
				int bz = cz + dz;
				for (int dy = -ry; dy <= ry; dy++) {
					int by = cy + dy;
					if (isInsideEllipsoid(dx, dy, dz, rx, ry, rz)) {
						cursor.set(bx, by, bz);
						level.setBlock(cursor, dy <= 0 ? fluidState : Blocks.AIR.defaultBlockState(), 2);
					}
				}
			}
		}
	}

	/**
	 * Pre-validates a vanilla-proportioned monster room ({@code (2*rx+1) x 4 x (2*rz+1)} interior)
	 * requiring solid natural terrain across the entire floor ({@code dy = -1}) and ceiling
	 * ({@code dy = 4}), zero fluids or bedrock in the bounding box, and {@code 1..5} two-block-tall
	 * perimeter cave doorways so dungeons only spawn attached to real caves.
	 */
	public static boolean canPlaceDungeon(BlockSampler sampler, int cx, int cy, int cz, int rx, int rz) {
		if (rx < 2 || rz < 2) {
			return false;
		}
		int wallX = rx + 1;
		int wallZ = rz + 1;
		int openings = 0;

		for (int dx = -wallX; dx <= wallX; dx++) {
			boolean onXWall = Math.abs(dx) == wallX;
			for (int dz = -wallZ; dz <= wallZ; dz++) {
				boolean onZWall = Math.abs(dz) == wallZ;
				for (int dy = -1; dy <= 4; dy++) {
					BlockState state = sampler.getBlockState(cx + dx, cy + dy, cz + dz);
					if (state == null || state.is(Blocks.BEDROCK) || !state.getFluidState().isEmpty()) {
						return false;
					}
					if (dy == -1 || dy == 4) {
						if (!isNaturalTerrainBlock(state)) {
							return false;
						}
					} else if (state.is(Blocks.SPAWNER) || state.is(Blocks.CHEST)) {
						return false;
					}
				}
				// Count passable 2-block-tall cave openings along non-corner perimeter wall faces.
				if (onXWall ^ onZWall) {
					if (sampler.getBlockState(cx + dx, cy, cz + dz).isAir()
						&& sampler.getBlockState(cx + dx, cy + 1, cz + dz).isAir()) {
						openings++;
						if (openings > 5) {
							return false;
						}
					}
				}
			}
		}
		return openings >= 1;
	}

	private static void placeDungeons(
		WorldGenLevel level,
		CustomCubicSettings settings,
		Random random,
		int baseX,
		int baseZ,
		int minLocalY,
		int maxLocalY
	) {
		int minCy = minLocalY + 2;
		int maxCy = maxLocalY - 5;
		if (maxCy < minCy) {
			return;
		}
		int spanY = maxCy - minCy + 1;
		BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
		BlockSampler sampler = (x, y, z) -> level.getBlockState(probe.set(x, y, z));
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		for (int i = 0; i < settings.dungeonCount; i++) {
			int rx = 2 + random.nextInt(2); // 5 or 7 interior width
			int rz = 2 + random.nextInt(2); // 5 or 7 interior length
			int wallX = rx + 1;
			int wallZ = rz + 1;
			int spanX = 16 - 2 * wallX;
			int spanZ = 16 - 2 * wallZ;
			if (spanX <= 0 || spanZ <= 0) {
				continue;
			}
			int cx = baseX + wallX + random.nextInt(spanX);
			int cy = minCy + random.nextInt(spanY);
			int cz = baseZ + wallZ + random.nextInt(spanZ);

			if (!canPlaceDungeon(sampler, cx, cy, cz, rx, rz)) {
				continue;
			}

			for (int dx = -wallX; dx <= wallX; dx++) {
				for (int dz = -wallZ; dz <= wallZ; dz++) {
					boolean onWall = Math.abs(dx) == wallX || Math.abs(dz) == wallZ;
					for (int dy = -1; dy <= 3; dy++) {
						cursor.set(cx + dx, cy + dy, cz + dz);
						if (dy == -1) {
							BlockState floorBlock = random.nextInt(4) != 0
								? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
								: Blocks.COBBLESTONE.defaultBlockState();
							level.setBlock(cursor, floorBlock, 2);
						} else if (onWall) {
							// Preserve open cave doorways in perimeter walls.
							if (!level.getBlockState(cursor).isAir()) {
								BlockState wallBlock = random.nextInt(4) == 0
									? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
									: Blocks.COBBLESTONE.defaultBlockState();
								level.setBlock(cursor, wallBlock, 2);
							}
						} else {
							level.setBlock(cursor, Blocks.CAVE_AIR.defaultBlockState(), 2);
						}
					}
				}
			}

			cursor.set(cx, cy, cz);
			level.setBlock(cursor, Blocks.SPAWNER.defaultBlockState(), 2);
			if (level.getBlockEntity(cursor) instanceof SpawnerBlockEntity spawner) {
				spawner.setEntityId(pickDungeonMob(random), RandomSource.create(random.nextLong()));
			}
		}
	}

	private static EntityType<?> pickDungeonMob(Random random) {
		int roll = random.nextInt(4);
		if (roll < 2) {
			return EntityTypes.ZOMBIE;
		}
		return roll == 2 ? EntityTypes.SKELETON : EntityTypes.SPIDER;
	}

	private static boolean isReplaceableRock(BlockState state) {
		return state.is(Blocks.STONE)
			|| state.is(Blocks.DEEPSLATE)
			|| state.is(Blocks.GRANITE)
			|| state.is(Blocks.DIORITE)
			|| state.is(Blocks.ANDESITE)
			|| state.is(Blocks.TUFF);
	}

	private static BlockState adaptDeepslateOre(BlockState ore, BlockState host) {
		if (!host.is(Blocks.DEEPSLATE)) {
			return ore;
		}
		if (ore.is(Blocks.COAL_ORE)) {
			return Blocks.DEEPSLATE_COAL_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.IRON_ORE)) {
			return Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.COPPER_ORE)) {
			return Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.GOLD_ORE)) {
			return Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.REDSTONE_ORE)) {
			return Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.DIAMOND_ORE)) {
			return Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.LAPIS_ORE)) {
			return Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState();
		}
		if (ore.is(Blocks.EMERALD_ORE)) {
			return Blocks.DEEPSLATE_EMERALD_ORE.defaultBlockState();
		}
		return ore;
	}

	private static Identifier resolveBiomeId(Holder<Biome> holder) {
		return holder.unwrapKey().map(ResourceKey::identifier).orElse(null);
	}

	private static long mixSeed(long worldSeed, long cx, long cy, long cz) {
		long h = worldSeed ^ (cx * 341873128712L) ^ (cy * 425067799819L) ^ (cz * 132897987541L);
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		return h ^ (h >>> 31);
	}
}
