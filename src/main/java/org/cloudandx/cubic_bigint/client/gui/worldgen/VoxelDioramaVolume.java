package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.cloudandx.cubic_bigint.worldgen.noise.ModernNoiseRouterPreviewSampler;

/**
 * Thread-safe, immutable 3D voxel diorama cache built in parallel over a world-aligned 4x8x4
 * {@link CubicTerrainSampler#samplePreviewLatticeRegion} density lattice with 5x5 parabolic biome
 * smoothing matching Beta 1.8–1.12.2 / Beta 1.7.3 world generation.
 *
 * <p>Camera orbiting, 2.5D rotation, and camera zooming reuse this volume with zero noise sampling;
 * it is rebuilt only when terrain settings, {@link BigSeed}, world anchor/pan, or voxel resolution
 * changes.
 */
public final class VoxelDioramaVolume {
	public static final byte MAT_AIR = 0;
	public static final byte MAT_CAVE_AIR = 1;
	public static final byte MAT_WATER = 2;
	public static final byte MAT_LAVA = 3;
	public static final byte MAT_GRASS = 4;
	public static final byte MAT_DIRT = 5;
	public static final byte MAT_STONE = 6;
	public static final byte MAT_DEEPSLATE = 7;
	public static final byte MAT_SAND = 8;
	public static final byte MAT_SANDSTONE = 9;
	public static final byte MAT_RED_SAND = 10;
	public static final byte MAT_TERRACOTTA_0 = 11;
	public static final byte MAT_TERRACOTTA_1 = 12;
	public static final byte MAT_TERRACOTTA_2 = 13;
	public static final byte MAT_TERRACOTTA_3 = 14;
	public static final byte MAT_TERRACOTTA_4 = 15;
	public static final byte MAT_SNOW = 16;
	public static final byte MAT_ICE = 17;
	public static final byte MAT_PODZOL = 18;
	public static final byte MAT_MYCELIUM = 19;
	public static final byte MAT_CHERRY = 20;
	public static final byte MAT_MUD = 21;
	public static final byte MAT_BEDROCK = 22;
	public static final byte MAT_NAN = 23;

	public static final int DEFAULT_SIZE_X = 96;
	public static final int DEFAULT_SIZE_Y = 84;
	public static final int DEFAULT_SIZE_Z = 96;
	public static final double Y_ORIGIN_FRAC = 0.44;

	private static final BigInteger CLIMATE_WRAP_MASK = BigInteger.valueOf(0x3FFFFFL);

	private static final double[] PARABOLIC_FIELD = new double[25];
	static {
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				PARABOLIC_FIELD[(dx + 2) * 5 + (dz + 2)] = 10.0 / Math.sqrt(dx * dx + dz * dz + 0.2);
			}
		}
	}

	private static final String[] BIOME_TABLE = {
		"plains",
		"forest",
		"taiga",
		"swamp",
		"desert",
		"badlands",
		"savanna",
		"jagged_peaks",
		"snowy_slopes",
		"snowy_plains",
		"cherry_grove",
		"mushroom_fields",
		"ocean",
		"deep_ocean",
		"windswept_hills"
	};

	private final int sizeX;
	private final int sizeY;
	private final int sizeZ;
	private final BigInteger anchorX;
	private final BigInteger anchorY;
	private final BigInteger anchorZ;
	private final double panX;
	private final double panY;
	private final double panZ;
	private final double blocksPerVoxelXZ;
	private final double blocksPerVoxelY;
	private final String lockedBiome;
	private final byte[] materials;
	private final byte[] biomeIds;
	private final short[] surfaceY;
	private final TerrainPreviewRenderer.TerrainHealth health;

	private VoxelDioramaVolume(
		int sizeX,
		int sizeY,
		int sizeZ,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		double panX,
		double panY,
		double panZ,
		double blocksPerVoxelXZ,
		double blocksPerVoxelY,
		String lockedBiome,
		byte[] materials,
		byte[] biomeIds,
		short[] surfaceY,
		TerrainPreviewRenderer.TerrainHealth health
	) {
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		this.anchorX = anchorX;
		this.anchorY = anchorY;
		this.anchorZ = anchorZ;
		this.panX = panX;
		this.panY = panY;
		this.panZ = panZ;
		this.blocksPerVoxelXZ = blocksPerVoxelXZ;
		this.blocksPerVoxelY = blocksPerVoxelY;
		this.lockedBiome = lockedBiome;
		this.materials = materials;
		this.biomeIds = biomeIds;
		this.surfaceY = surfaceY;
		this.health = health;
	}

	public int sizeX() {
		return this.sizeX;
	}

	public int sizeY() {
		return this.sizeY;
	}

	public int sizeZ() {
		return this.sizeZ;
	}

	public double blocksPerVoxelXZ() {
		return this.blocksPerVoxelXZ;
	}

	public double blocksPerVoxelY() {
		return this.blocksPerVoxelY;
	}

	public BigInteger anchorX() {
		return this.anchorX;
	}

	public BigInteger anchorY() {
		return this.anchorY;
	}

	public BigInteger anchorZ() {
		return this.anchorZ;
	}

	public double panX() {
		return this.panX;
	}

	public double panY() {
		return this.panY;
	}

	public double panZ() {
		return this.panZ;
	}

	public TerrainPreviewRenderer.TerrainHealth health() {
		return this.health;
	}

	public byte materialAt(int x, int y, int z) {
		if (x < 0 || x >= this.sizeX || y < 0 || y >= this.sizeY || z < 0 || z >= this.sizeZ) {
			return MAT_AIR;
		}
		return this.materials[(x * this.sizeZ + z) * this.sizeY + y];
	}

	public boolean isOpaqueAt(int x, int y, int z) {
		return isOpaqueMaterial(materialAt(x, y, z));
	}

	public boolean isFluidAt(int x, int y, int z) {
		byte m = materialAt(x, y, z);
		return m == MAT_WATER || m == MAT_LAVA;
	}

	public String biomeAt(int x, int z) {
		if (this.lockedBiome != null) {
			return this.lockedBiome;
		}
		int cx = Math.max(0, Math.min(this.sizeX - 1, x));
		int cz = Math.max(0, Math.min(this.sizeZ - 1, z));
		int id = this.biomeIds[cx * this.sizeZ + cz] & 0xFF;
		return id < BIOME_TABLE.length ? BIOME_TABLE[id] : "plains";
	}

	public int surfaceVoxelY(int x, int z) {
		int cx = Math.max(0, Math.min(this.sizeX - 1, x));
		int cz = Math.max(0, Math.min(this.sizeZ - 1, z));
		return this.surfaceY[cx * this.sizeZ + cz];
	}

	public BigInteger worldX(int vx) {
		double rel = (vx - (this.sizeX - 1) * 0.5) * this.blocksPerVoxelXZ;
		return this.anchorX.add(BigInteger.valueOf(Math.round(this.panX + rel)));
	}

	public BigInteger worldY(int vy) {
		double rel = (vy - (this.sizeY - 1) * Y_ORIGIN_FRAC) * this.blocksPerVoxelY;
		return this.anchorY.add(BigInteger.valueOf(Math.round(this.panY + rel)));
	}

	public BigInteger worldZ(int vz) {
		double rel = (vz - (this.sizeZ - 1) * 0.5) * this.blocksPerVoxelXZ;
		return this.anchorZ.add(BigInteger.valueOf(Math.round(this.panZ + rel)));
	}

	public static boolean isOpaqueMaterial(byte mat) {
		return mat != MAT_AIR && mat != MAT_CAVE_AIR && mat != MAT_WATER;
	}

	public static boolean isSolidMaterial(byte mat) {
		return mat >= MAT_GRASS && mat != MAT_NAN;
	}

	public static TerrainPreviewRenderer.MaterialKind toMaterialKind(byte mat) {
		return switch (mat) {
			case MAT_AIR -> TerrainPreviewRenderer.MaterialKind.AIR;
			case MAT_CAVE_AIR -> TerrainPreviewRenderer.MaterialKind.CAVE;
			case MAT_WATER -> TerrainPreviewRenderer.MaterialKind.WATER;
			case MAT_LAVA -> TerrainPreviewRenderer.MaterialKind.LAVA;
			case MAT_NAN -> TerrainPreviewRenderer.MaterialKind.NAN;
			default -> TerrainPreviewRenderer.MaterialKind.SOLID;
		};
	}

	/**
	 * Builds a cached 3D voxel diorama in parallel across {@code pool} by always sampling the
	 * world-aligned 4x8x4 cell lattice via {@link CubicTerrainSampler#samplePreviewLatticeRegion}
	 * (or {@link ModernNoiseRouterPreviewSampler#samplePreviewLatticeRegion} in
	 * {@link GeneratorMode#MODERN_NOISE_ROUTER}) and trilinearly interpolating every voxel inside
	 * its 4x8x4 cell.
	 */
	public static VoxelDioramaVolume build(
		CubicTerrainSampler sampler,
		CustomCubicSettings settings,
		BigSeed bigSeed,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		double panX,
		double panY,
		double panZ,
		double blocksPerVoxelXZ,
		double blocksPerVoxelY,
		double biomeSize,
		double biomeOffset,
		boolean viewingFringeLands,
		ExecutorService pool,
		AtomicBoolean cancelled
	) {
		return build(
			sampler,
			null,
			settings,
			bigSeed,
			anchorX,
			anchorY,
			anchorZ,
			panX,
			panY,
			panZ,
			blocksPerVoxelXZ,
			blocksPerVoxelY,
			biomeSize,
			biomeOffset,
			viewingFringeLands,
			pool,
			cancelled
		);
	}

	/**
	 * Builds a cached 3D voxel diorama using a prebuilt {@link ModernNoiseRouterPreviewSampler}
	 * when {@link GeneratorMode#MODERN_NOISE_ROUTER} is active.
	 */
	public static VoxelDioramaVolume build(
		CubicTerrainSampler sampler,
		ModernNoiseRouterPreviewSampler modernSampler,
		CustomCubicSettings settings,
		BigSeed bigSeed,
		BigInteger anchorX,
		BigInteger anchorY,
		BigInteger anchorZ,
		double panX,
		double panY,
		double panZ,
		double blocksPerVoxelXZ,
		double blocksPerVoxelY,
		double biomeSize,
		double biomeOffset,
		boolean viewingFringeLands,
		ExecutorService pool,
		AtomicBoolean cancelled
	) {
		Objects.requireNonNull(sampler, "sampler");
		Objects.requireNonNull(settings, "settings");
		Objects.requireNonNull(bigSeed, "bigSeed");

		boolean useModern = settings.generatorMode == GeneratorMode.MODERN_NOISE_ROUTER;
		ModernNoiseRouterPreviewSampler effectiveModern = useModern
			? (modernSampler != null ? modernSampler : new ModernNoiseRouterPreviewSampler(bigSeed, settings))
			: null;

		int sizeX = DEFAULT_SIZE_X;
		int sizeY = DEFAULT_SIZE_Y;
		int sizeZ = DEFAULT_SIZE_Z;

		// Split pan into exact integer + [0, 1) fraction so lattice offsets remain small even at 10^48.
		long panFloorX = (long) Math.floor(panX);
		long panFloorY = (long) Math.floor(panY);
		long panFloorZ = (long) Math.floor(panZ);
		double panFracX = panX - panFloorX;
		double panFracY = panY - panFloorY;
		double panFracZ = panZ - panFloorZ;

		BigInteger centerExactX = anchorX.add(BigInteger.valueOf(panFloorX));
		BigInteger centerExactY = anchorY.add(BigInteger.valueOf(panFloorY));
		BigInteger centerExactZ = anchorZ.add(BigInteger.valueOf(panFloorZ));

		double halfSpanX = (sizeX - 1) * 0.5 * blocksPerVoxelXZ;
		double minOffY = -(sizeY - 1) * Y_ORIGIN_FRAC * blocksPerVoxelY;
		double maxOffY = (sizeY - 1) * (1.0 - Y_ORIGIN_FRAC) * blocksPerVoxelY;
		double halfSpanZ = (sizeZ - 1) * 0.5 * blocksPerVoxelXZ;

		BigInteger minBlockX = centerExactX.add(BigInteger.valueOf((long) Math.floor(panFracX - halfSpanX)));
		BigInteger maxBlockX = centerExactX.add(BigInteger.valueOf((long) Math.ceil(panFracX + halfSpanX)));
		BigInteger minBlockY = centerExactY.add(BigInteger.valueOf((long) Math.floor(panFracY + minOffY)));
		BigInteger maxBlockY = centerExactY.add(BigInteger.valueOf((long) Math.ceil(panFracY + maxOffY)));
		BigInteger minBlockZ = centerExactZ.add(BigInteger.valueOf((long) Math.floor(panFracZ - halfSpanZ)));
		BigInteger maxBlockZ = centerExactZ.add(BigInteger.valueOf((long) Math.ceil(panFracZ + halfSpanZ)));

		// Align lattice bounds exactly to world 4x8x4 cells (shiftRight/shiftLeft floors signed BigIntegers).
		BigInteger startLatX = floorMultiplePow2(minBlockX, 2);
		BigInteger startLatY = floorMultiplePow2(minBlockY, 3);
		BigInteger startLatZ = floorMultiplePow2(minBlockZ, 2);

		int latSizeX = Math.max(2, maxBlockX.subtract(startLatX).intValueExact() / CubicTerrainSampler.CELL_SIZE_XZ + 2);
		// Include +1 extra top cell so underground ceiling checks reuse the sampled lattice directly.
		int latSizeY = Math.max(3, maxBlockY.subtract(startLatY).intValueExact() / CubicTerrainSampler.CELL_SIZE_Y + 3);
		int latSizeZ = Math.max(2, maxBlockZ.subtract(startLatZ).intValueExact() / CubicTerrainSampler.CELL_SIZE_XZ + 2);

		double baseShiftX = centerExactX.subtract(startLatX).doubleValue();
		double baseShiftY = centerExactY.subtract(startLatY).doubleValue();
		double baseShiftZ = centerExactZ.subtract(startLatZ).doubleValue();

		String lockedBiome = lockedBiomePath(settings);
		boolean lava = isLavaFluid(settings);
		double waterLevel = settings.waterLevel;
		long climateSeed = bigSeed.toVanillaLong();

		// 1. Compute 5x5 parabolic smoothed biome heights & variations across the 4-block quart lattice.
		int latCols = latSizeX * latSizeZ;
		double[] latBiomeBase = new double[latCols];
		double[] latBiomeVar = new double[latCols];
		smoothBiomeGrid5x5(
			startLatX, startLatZ,
			latSizeX, latSizeZ,
			lockedBiome, climateSeed, biomeSize, biomeOffset,
			latBiomeBase, latBiomeVar
		);

		if (cancelled != null && cancelled.get()) {
			return null;
		}

		// 2. Sample the world-aligned 4x8x4 density lattice in parallel X strips via samplePreviewLatticeRegion.
		int latTotal = latCols * latSizeY;
		double[] latticeDensity = new double[latTotal];
		boolean[] latticeCave = new boolean[latTotal];
		double[] latticeTargetH = new double[latCols];

		int tasks = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));
		int latStrips = Math.min(tasks, latSizeX);
		List<Callable<Void>> latticeJobs = new ArrayList<>(latStrips);
		for (int s = 0; s < latStrips; s++) {
			int lxStart = (latSizeX * s) / latStrips;
			int lxEnd = (latSizeX * (s + 1)) / latStrips;
			if (lxStart >= lxEnd) {
				continue;
			}
			int stripWidth = lxEnd - lxStart;
			latticeJobs.add(() -> {
				if (cancelled != null && cancelled.get()) {
					return null;
				}
				BigInteger stripStartX = startLatX.add(BigInteger.valueOf((long) lxStart * CubicTerrainSampler.CELL_SIZE_XZ));
				int stripCols = stripWidth * latSizeZ;
				double[] stripBase = new double[stripCols];
				double[] stripVar = new double[stripCols];
				System.arraycopy(latBiomeBase, lxStart * latSizeZ, stripBase, 0, stripCols);
				System.arraycopy(latBiomeVar, lxStart * latSizeZ, stripVar, 0, stripCols);

				boolean[] stripCave = new boolean[stripCols * latSizeY];
				double[] stripTarget = new double[stripCols];
				double[] stripDensity = useModern
					? effectiveModern.samplePreviewLatticeRegion(
						stripStartX,
						startLatY,
						startLatZ,
						stripWidth,
						latSizeY,
						latSizeZ,
						stripBase,
						stripVar,
						stripCave,
						stripTarget
					)
					: sampler.samplePreviewLatticeRegion(
						stripStartX,
						startLatY,
						startLatZ,
						stripWidth,
						latSizeY,
						latSizeZ,
						stripBase,
						stripVar,
						stripCave,
						stripTarget
					);

				System.arraycopy(stripDensity, 0, latticeDensity, lxStart * latSizeZ * latSizeY, stripDensity.length);
				System.arraycopy(stripCave, 0, latticeCave, lxStart * latSizeZ * latSizeY, stripCave.length);
				System.arraycopy(stripTarget, 0, latticeTargetH, lxStart * latSizeZ, stripTarget.length);
				return null;
			});
		}
		if (!runParallel(pool, latticeJobs, cancelled)) {
			return null;
		}

		// 3. Trilinearly interpolate every voxel inside its world-aligned 4x8x4 cell in parallel X strips.
		byte[] materials = new byte[sizeX * sizeY * sizeZ];
		byte[] biomeIds = new byte[sizeX * sizeZ];
		short[] surfaceY = new short[sizeX * sizeZ];
		Arrays.fill(surfaceY, (short) -1);

		double climateBaseX = climateCoordDouble(centerExactX);
		double climateBaseZ = climateCoordDouble(centerExactZ);
		double baseCenterYDouble = centerExactY.doubleValue();

		long[] stripStats = new long[tasks * 5]; // [solid, openSky, cave, fluid, nan]
		List<Callable<Void>> fillJobs = new ArrayList<>(tasks);
		for (int t = 0; t < tasks; t++) {
			final int stripIdx = t;
			int xStart = (sizeX * t) / tasks;
			int xEnd = (sizeX * (t + 1)) / tasks;
			if (xStart >= xEnd) {
				continue;
			}
			fillJobs.add(() -> {
				long solidCount = 0;
				long openSkyCount = 0;
				long caveCount = 0;
				long fluidCount = 0;
				long nanCount = 0;

				for (int vx = xStart; vx < xEnd; vx++) {
					if (cancelled != null && cancelled.get()) {
						return null;
					}
					double offX = panFracX + (vx - (sizeX - 1) * 0.5) * blocksPerVoxelXZ;
					double cellPosX = (baseShiftX + offX) * 0.25;
					int cx0 = Math.max(0, Math.min(latSizeX - 2, (int) Math.floor(cellPosX)));
					int cx1 = cx0 + 1;
					double tx = Math.max(0.0, Math.min(1.0, cellPosX - cx0));
					double climateX = climateBaseX + offX;

					for (int vz = 0; vz < sizeZ; vz++) {
						double offZ = panFracZ + (vz - (sizeZ - 1) * 0.5) * blocksPerVoxelXZ;
						double cellPosZ = (baseShiftZ + offZ) * 0.25;
						int cz0 = Math.max(0, Math.min(latSizeZ - 2, (int) Math.floor(cellPosZ)));
						int cz1 = cz0 + 1;
						double tz = Math.max(0.0, Math.min(1.0, cellPosZ - cz0));
						double climateZ = climateBaseZ + offZ;

						String biome = lockedBiome != null
							? lockedBiome
							: resolveOrganicBiome(climateX, climateZ, climateSeed, biomeSize, biomeOffset);
						int colIdx = vx * sizeZ + vz;
						biomeIds[colIdx] = biomeToId(biome);

						int c00 = (cx0 * latSizeZ + cz0) * latSizeY;
						int c10 = (cx1 * latSizeZ + cz0) * latSizeY;
						int c01 = (cx0 * latSizeZ + cz1) * latSizeY;
						int c11 = (cx1 * latSizeZ + cz1) * latSizeY;

						double colTargetHeight = latticeTargetH[cx0 * latSizeZ + cz0];

						// Check extra top lattice cell to detect subterranean start (e.g. heightOffset = +100000).
						double topOffY = panFracY + ((sizeY - 1) - (sizeY - 1) * Y_ORIGIN_FRAC) * blocksPerVoxelY;
						double topWorldY = baseCenterYDouble + topOffY;
						boolean openToSky = true;
						if (topWorldY < colTargetHeight - 6.0) {
							int topLy = latSizeY - 1;
							double a0 = trilerp(tx, latticeDensity[c00 + topLy], latticeDensity[c10 + topLy]);
							double a1 = trilerp(tx, latticeDensity[c01 + topLy], latticeDensity[c11 + topLy]);
							double aboveD = trilerp(tz, a0, a1);
							if (aboveD > 0.0) {
								openToSky = false;
							}
						}

						double solidDepth = 0.0;
						double solidAbove = openToSky ? 0.0 : 32.0;
						double airGap = openToSky ? 100.0 : 0.0;
						boolean inSurfaceCrust = false;
						boolean prevSolid = !openToSky;
						int matBase = colIdx * sizeY;

						for (int vy = sizeY - 1; vy >= 0; vy--) {
							double offY = panFracY + (vy - (sizeY - 1) * Y_ORIGIN_FRAC) * blocksPerVoxelY;
							double worldY = baseCenterYDouble + offY;
							double cellPosY = (baseShiftY + offY) * 0.125;
							int cy0 = Math.max(0, Math.min(latSizeY - 2, (int) Math.floor(cellPosY)));
							int cy1 = cy0 + 1;
							double ty = Math.max(0.0, Math.min(1.0, cellPosY - cy0));

							double d00 = trilerp(ty, latticeDensity[c00 + cy0], latticeDensity[c00 + cy1]);
							double d10 = trilerp(ty, latticeDensity[c10 + cy0], latticeDensity[c10 + cy1]);
							double d01 = trilerp(ty, latticeDensity[c01 + cy0], latticeDensity[c01 + cy1]);
							double d11 = trilerp(ty, latticeDensity[c11 + cy0], latticeDensity[c11 + cy1]);
							double dx0 = trilerp(tx, d00, d10);
							double dx1 = trilerp(tx, d01, d11);
							double d = trilerp(tz, dx0, dx1);

							if (Double.isNaN(d)) {
								if (useModern) {
									// Authentic 1.18.2+ Layer 5 Fading Lands: air above Y=-54, Lava Sea at Y<=-54.
									if (worldY <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
										fluidCount++;
										materials[matBase + vy] = MAT_LAVA;
									} else {
										openSkyCount++;
										materials[matBase + vy] = MAT_AIR;
									}
								} else {
									nanCount++;
									materials[matBase + vy] = MAT_NAN;
								}
								prevSolid = false;
								inSurfaceCrust = false;
								continue;
							}

							if (d > 0.0) {
								solidCount++;
								if (!prevSolid) {
									solidDepth = 0.0;
									boolean exposedTop = openToSky && (solidAbove == 0.0 || (solidAbove < 10.0 && airGap >= 12.0));
									inSurfaceCrust = exposedTop;
									if (exposedTop && surfaceY[colIdx] < 0) {
										surfaceY[colIdx] = (short) vy;
									}
								}
								materials[matBase + vy] = classifySolidMaterial(
									biome, worldY, solidDepth, waterLevel, inSurfaceCrust
								);
								solidDepth += blocksPerVoxelY;
								solidAbove += blocksPerVoxelY;
								airGap = 0.0;
								if (solidAbove >= 10.0) {
									openToSky = false;
								}
								prevSolid = true;
							} else {
								airGap += blocksPerVoxelY;
								boolean carvedByCave = latticeCave[c00 + cy0]
									|| latticeCave[c10 + cy0]
									|| latticeCave[c01 + cy0]
									|| latticeCave[c00 + cy1];
								if (useModern && worldY <= ModernNoiseRouterPreviewSampler.LAVA_SEA_LEVEL) {
									// Authentic 1.18.2+ deep lava aquifer & Void Far Lands lava sea below Y = -54.
									fluidCount++;
									materials[matBase + vy] = MAT_LAVA;
								} else if (carvedByCave) {
									caveCount++;
									materials[matBase + vy] = MAT_CAVE_AIR;
								} else if (!openToSky
									&& (worldY <= waterLevel || (solidAbove >= 18.0 && worldY < colTargetHeight - 10.0))) {
									caveCount++;
									materials[matBase + vy] = MAT_CAVE_AIR;
								} else if (worldY <= waterLevel) {
									fluidCount++;
									materials[matBase + vy] = lava ? MAT_LAVA : MAT_WATER;
								} else {
									openSkyCount++;
									materials[matBase + vy] = MAT_AIR;
								}
								prevSolid = false;
								inSurfaceCrust = false;
							}
						}
					}
				}

				int off = stripIdx * 5;
				stripStats[off] = solidCount;
				stripStats[off + 1] = openSkyCount;
				stripStats[off + 2] = caveCount;
				stripStats[off + 3] = fluidCount;
				stripStats[off + 4] = nanCount;
				return null;
			});
		}

		if (!runParallel(pool, fillJobs, cancelled)) {
			return null;
		}

		long solid = 0;
		long openSky = 0;
		long cave = 0;
		long fluid = 0;
		long nan = 0;
		for (int t = 0; t < tasks; t++) {
			int off = t * 5;
			solid += stripStats[off];
			openSky += stripStats[off + 1];
			cave += stripStats[off + 2];
			fluid += stripStats[off + 3];
			nan += stripStats[off + 4];
		}

		TerrainPreviewRenderer.TerrainHealth health = computeHealth(solid, openSky, cave, fluid, nan, viewingFringeLands);
		return new VoxelDioramaVolume(
			sizeX, sizeY, sizeZ,
			anchorX, anchorY, anchorZ,
			panX, panY, panZ,
			blocksPerVoxelXZ, blocksPerVoxelY,
			lockedBiome,
			materials, biomeIds, surfaceY,
			health
		);
	}

	/**
	 * Exact Beta 1.8–1.12.2 5x5 parabolic biome smoothing over a 4-block quart grid.
	 */
	static void smoothBiomeGrid5x5(
		BigInteger startLatX,
		BigInteger startLatZ,
		int latSizeX,
		int latSizeZ,
		String lockedBiome,
		long climateSeed,
		double biomeSize,
		double biomeOffset,
		double[] outBase,
		double[] outVar
	) {
		smoothBiomeGrid5x5(
			startLatX, startLatZ, CubicTerrainSampler.CELL_SIZE_XZ,
			latSizeX, latSizeZ, lockedBiome, climateSeed, biomeSize, biomeOffset, outBase, outVar
		);
	}

	static void smoothBiomeGrid5x5(
		BigInteger startLatX,
		BigInteger startLatZ,
		int stepXZ,
		int latSizeX,
		int latSizeZ,
		String lockedBiome,
		long climateSeed,
		double biomeSize,
		double biomeOffset,
		double[] outBase,
		double[] outVar
	) {
		if (lockedBiome != null) {
			double[] p = CubicTerrainSampler.biomeHeightProfile(lockedBiome);
			Arrays.fill(outBase, 0, latSizeX * latSizeZ, p[0]);
			Arrays.fill(outVar, 0, latSizeX * latSizeZ, p[1]);
			return;
		}

		int padX = latSizeX + 4;
		int padZ = latSizeZ + 4;
		double[] rawBase = new double[padX * padZ];
		double[] rawVar = new double[padX * padZ];

		double baseClimateX = climateCoordDouble(startLatX);
		double baseClimateZ = climateCoordDouble(startLatZ);

		for (int px = 0; px < padX; px++) {
			double wx = baseClimateX + (double) (px - 2) * stepXZ;
			int row = px * padZ;
			for (int pz = 0; pz < padZ; pz++) {
				double wz = baseClimateZ + (double) (pz - 2) * stepXZ;
				String b = resolveOrganicBiome(wx, wz, climateSeed, biomeSize, biomeOffset);
				double[] p = CubicTerrainSampler.biomeHeightProfile(b);
				rawBase[row + pz] = p[0];
				rawVar[row + pz] = p[1];
			}
		}

		for (int lx = 0; lx < latSizeX; lx++) {
			int outRow = lx * latSizeZ;
			for (int lz = 0; lz < latSizeZ; lz++) {
				double centerBase = rawBase[(lx + 2) * padZ + (lz + 2)];
				double sumBase = 0.0;
				double sumVar = 0.0;
				double sumWeight = 0.0;

				for (int dx = -2; dx <= 2; dx++) {
					int nRow = (lx + 2 + dx) * padZ;
					int kRow = (dx + 2) * 5;
					for (int dz = -2; dz <= 2; dz++) {
						int nIdx = nRow + (lz + 2 + dz);
						double nb = rawBase[nIdx];
						double nv = rawVar[nIdx];
						double denom = Math.max(0.05, nb + 2.0);
						double w = PARABOLIC_FIELD[kRow + (dz + 2)] / denom;
						if (nb > centerBase) {
							w *= 0.5;
						}
						sumBase += nb * w;
						sumVar += nv * w;
						sumWeight += w;
					}
				}
				outBase[outRow + lz] = sumBase / sumWeight;
				outVar[outRow + lz] = sumVar / sumWeight;
			}
		}
	}

	static BigInteger floorMultiplePow2(BigInteger value, int shift) {
		return value.shiftRight(shift).shiftLeft(shift);
	}

	static double climateCoordDouble(BigInteger coord) {
		if (coord.bitLength() <= 40) {
			return coord.doubleValue();
		}
		return coord.and(CLIMATE_WRAP_MASK).doubleValue();
	}

	static double trilerp(double t, double a, double b) {
		if (a == b) {
			return a;
		}
		if (t <= 0.0) {
			return a;
		}
		if (t >= 1.0) {
			return b;
		}
		return a + t * (b - a);
	}

	private static boolean runParallel(ExecutorService pool, List<Callable<Void>> jobs, AtomicBoolean cancelled) {
		if (cancelled != null && cancelled.get()) {
			return false;
		}
		if (pool == null || jobs.size() <= 1) {
			try {
				for (Callable<Void> job : jobs) {
					if (cancelled != null && cancelled.get()) {
						return false;
					}
					job.call();
				}
				return cancelled == null || !cancelled.get();
			} catch (Exception ex) {
				throw new RuntimeException("Voxel diorama build failed", ex);
			}
		}
		List<Future<Void>> futures = new ArrayList<>(jobs.size());
		for (Callable<Void> job : jobs) {
			futures.add(pool.submit(job));
		}
		for (Future<Void> f : futures) {
			try {
				f.get();
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return false;
			} catch (ExecutionException ex) {
				throw new RuntimeException("Voxel diorama worker failed", ex.getCause());
			}
		}
		return cancelled == null || !cancelled.get();
	}

	private static byte classifySolidMaterial(
		String biome,
		double worldY,
		double depthBelowSurface,
		double waterLevel,
		boolean inSurfaceCrust
	) {
		if (!inSurfaceCrust) {
			if (worldY < -60.0 && worldY >= -68.0) {
				return MAT_BEDROCK;
			}
			return worldY < 0.0 ? MAT_DEEPSLATE : MAT_STONE;
		}
		boolean submerged = worldY < waterLevel - 0.5;
		boolean badlands = isBadlands(biome);

		if (depthBelowSurface < 2.2) {
			if (submerged) {
				if (biome.contains("desert") || biome.contains("beach") || biome.contains("warm_ocean")) {
					return MAT_SAND;
				}
				if (biome.contains("swamp")) {
					return MAT_MUD;
				}
				return MAT_SAND;
			}
			return switch (biome) {
				case "desert", "beach" -> MAT_SAND;
				case "badlands", "wooded_badlands", "eroded_badlands" -> MAT_RED_SAND;
				case "jagged_peaks", "frozen_peaks", "stony_peaks" -> worldY > waterLevel + 28.0 ? MAT_SNOW : MAT_STONE;
				case "snowy_slopes", "snowy_plains", "snowy_beach", "grove" -> MAT_SNOW;
				case "ice_spikes" -> MAT_ICE;
				case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "snowy_taiga" -> MAT_PODZOL;
				case "mushroom_fields" -> MAT_MYCELIUM;
				case "cherry_grove" -> MAT_CHERRY;
				case "swamp", "mangrove_swamp" -> worldY < waterLevel + 2.5 ? MAT_MUD : MAT_GRASS;
				case "ocean", "deep_ocean", "cold_ocean", "deep_cold_ocean", "frozen_ocean", "lukewarm_ocean", "warm_ocean" -> MAT_SAND;
				default -> worldY > waterLevel + 66.0 ? MAT_SNOW : MAT_GRASS;
			};
		}

		if (badlands && depthBelowSurface < 18.0 && worldY > waterLevel - 14.0) {
			int band = Math.floorMod((int) Math.floor(worldY * 0.5), 5);
			return (byte) (MAT_TERRACOTTA_0 + band);
		}

		if (depthBelowSurface < 6.0) {
			if (submerged) {
				return MAT_SANDSTONE;
			}
			return switch (biome) {
				case "desert", "beach" -> MAT_SANDSTONE;
				case "jagged_peaks", "frozen_peaks", "stony_peaks" -> MAT_STONE;
				case "snowy_slopes", "snowy_plains", "ice_spikes" -> MAT_ICE;
				case "swamp", "mangrove_swamp" -> MAT_MUD;
				default -> MAT_DIRT;
			};
		}

		if (worldY < -60.0 && worldY >= -68.0) {
			return MAT_BEDROCK;
		}
		return worldY < 0.0 ? MAT_DEEPSLATE : MAT_STONE;
	}

	private static boolean isBadlands(String biome) {
		return "badlands".equals(biome) || "wooded_badlands".equals(biome) || "eroded_badlands".equals(biome);
	}

	private static String lockedBiomePath(CustomCubicSettings settings) {
		if (settings.biome == null || settings.biome.isBlank()) {
			return null;
		}
		String b = settings.biome.trim();
		int colon = b.indexOf(':');
		return colon >= 0 ? b.substring(colon + 1) : b;
	}

	private static boolean isLavaFluid(CustomCubicSettings settings) {
		if (settings.lavaOceans) {
			return true;
		}
		return settings.noiseRouter != null
			&& settings.noiseRouter.defaultFluid() != null
			&& settings.noiseRouter.defaultFluid().is(Blocks.LAVA);
	}

	private static byte biomeToId(String biome) {
		for (int i = 0; i < BIOME_TABLE.length; i++) {
			if (BIOME_TABLE[i].equals(biome)) {
				return (byte) i;
			}
		}
		return 0;
	}

	private static TerrainPreviewRenderer.TerrainHealth computeHealth(
		long solidCount,
		long openSkyCount,
		long caveCount,
		long fluidCount,
		long nanCount,
		boolean viewingFringeLands
	) {
		long airCount = openSkyCount + caveCount;
		long total = Math.max(1L, solidCount + airCount + fluidCount + nanCount);
		double solidRatio = (double) solidCount / total;
		double airRatio = (double) airCount / total;
		double openSkyRatio = (double) openSkyCount / total;
		double fluidRatio = (double) fluidCount / total;
		double nanRatio = (double) nanCount / total;

		TerrainPreviewRenderer.TerrainHealth.Status status = TerrainPreviewRenderer.TerrainHealth.Status.OK;
		if (nanRatio > 0.25) {
			if (!viewingFringeLands) {
				status = TerrainPreviewRenderer.TerrainHealth.Status.EXTREME_NAN;
			}
		} else if (solidRatio < 0.005) {
			status = TerrainPreviewRenderer.TerrainHealth.Status.EMPTY_VOID;
		} else if (solidRatio > 0.995 || (openSkyRatio + fluidRatio) < 0.005) {
			status = TerrainPreviewRenderer.TerrainHealth.Status.SOLID_WALL;
		}
		return new TerrainPreviewRenderer.TerrainHealth(status, solidRatio, airRatio, fluidRatio, nanRatio);
	}

	// ---- Shared Organic 2D Continental Climate Fields (used by Diorama & Top-Down) ----

	static String resolveOrganicBiome(double worldX, double worldZ, long seed, double biomeSize, double biomeOffset) {
		double macroScale = Math.max(48.0, biomeSize * 2.8);
		double sx = (worldX - biomeOffset) / macroScale;
		double sz = worldZ / macroScale;

		double cont = climateFbm(sx, sz, seed ^ 0x243F6A8885A308D3L);
		if (cont < -0.34) {
			return "deep_ocean";
		}
		if (cont < -0.10) {
			return "ocean";
		}

		double temp = climateFbm(sx * 0.85 + 17.3, sz * 0.85 - 9.1, seed ^ 0x13198A2E03707344L);
		double humid = climateFbm(sx * 0.95 - 11.7, sz * 0.95 + 23.4, seed ^ 0xA4093822299F31D0L);
		double ridge = 1.0 - Math.abs(climateFbm(sx * 1.35 + 5.2, sz * 1.35 + 13.8, seed ^ 0x082EFA98EC4E6C89L));

		if (cont > 0.34 && ridge > 0.62) {
			if (temp > 0.26 && humid < 0.08) {
				return "badlands";
			}
			return temp < 0.15 ? "jagged_peaks" : "windswept_hills";
		}
		if (temp < -0.30) {
			if (cont > 0.20) {
				return "snowy_slopes";
			}
			return humid > -0.05 ? "taiga" : "snowy_plains";
		}
		if (temp > 0.30) {
			if (humid < -0.14) {
				return "desert";
			}
			if (humid < 0.16) {
				return "badlands";
			}
			return "savanna";
		}
		if (humid < -0.22) {
			return "plains";
		}
		if (humid < 0.16) {
			return ridge > 0.78 ? "cherry_grove" : "forest";
		}
		if (humid < 0.44) {
			return "swamp";
		}
		return "mushroom_fields";
	}

	static void sampleOrganicProfile(
		double worldX,
		double worldZ,
		String lockedBiome,
		String resolvedBiome,
		long seed,
		double biomeSize,
		double biomeOffset,
		double[] out
	) {
		if (lockedBiome != null) {
			double[] p = CubicTerrainSampler.biomeHeightProfile(resolvedBiome);
			out[0] = p[0];
			out[1] = p[1];
			return;
		}
		double[] p = CubicTerrainSampler.biomeHeightProfile(resolvedBiome);
		out[0] = p[0];
		out[1] = p[1];
	}

	private static double climateFbm(double x, double z, long salt) {
		double n0 = smoothValueNoise2D(x, z, salt);
		double n1 = smoothValueNoise2D(x * 2.13 + 31.7, z * 2.13 - 17.9, salt ^ 0x9E3779B97F4A7C15L);
		return n0 * 0.68 + n1 * 0.32;
	}

	private static double smoothValueNoise2D(double x, double z, long salt) {
		int ix = (int) Math.floor(x);
		int iz = (int) Math.floor(z);
		double fx = x - ix;
		double fz = z - iz;
		double ux = fx * fx * (3.0 - 2.0 * fx);
		double uz = fz * fz * (3.0 - 2.0 * fz);

		double v00 = hash2D(ix, iz, salt);
		double v10 = hash2D(ix + 1, iz, salt);
		double v01 = hash2D(ix, iz + 1, salt);
		double v11 = hash2D(ix + 1, iz + 1, salt);

		double a = v00 + (v10 - v00) * ux;
		double b = v01 + (v11 - v01) * ux;
		return a + (b - a) * uz;
	}

	private static double hash2D(int x, int z, long salt) {
		long h = salt ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xBF58476D1CE4E5B9L);
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		h ^= (h >>> 31);
		return ((h >>> 40) / (double) (1L << 24)) * 2.0 - 1.0;
	}
}
