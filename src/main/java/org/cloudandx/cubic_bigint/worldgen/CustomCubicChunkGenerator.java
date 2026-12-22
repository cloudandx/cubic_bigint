package org.cloudandx.cubic_bigint.worldgen;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicNoiseRouterRewriter;
import org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.jspecify.annotations.Nullable;

/**
 * ChunkGenerator for Custom Cubic worlds supporting classic 3D Perlin noise, natural FarLands
 * overflow across X/Y/Z, and Minecraft 26.4.1 NoiseRouter overrides.
 */
public final class CustomCubicChunkGenerator extends ChunkGenerator {
	public static final MapCodec<CustomCubicChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
		instance.group(
			BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
			NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(CustomCubicChunkGenerator::baseSettings),
			CustomCubicSettings.CODEC.optionalFieldOf("cubic_settings", CustomCubicSettings.defaults())
				.forGetter(CustomCubicChunkGenerator::settings)
		).apply(instance, CustomCubicChunkGenerator::new)
	);

	private static final int MAX_EXTRA_ABOVE_BLOCKS = 128;
	private static final int MAX_EXTRA_BELOW_BLOCKS = 128;
	private static final int[] EXTRA_ABOVE_PROBE_OFFSETS = { 16, 48, 80, 112 };
	private static final int[] EXTRA_BELOW_PROBE_OFFSETS = { -16, -48, -80, -112 };
	private static final float[] PARABOLIC_FIELD = new float[25];

	static {
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				PARABOLIC_FIELD[(dx + 2) * 5 + (dz + 2)] = 10.0F / (float) Math.sqrt(dx * dx + dz * dz + 0.2F);
			}
		}
	}

	/**
	 * Applies Beta 1.8 - 1.12.2 5x5 parabolic biome smoothing across a 5x5 chunk lattice from a 9x9
	 * quart grid (cell offsets -2..+6 on X and Z), ensuring identical heights across chunk seams.
	 *
	 * @param rawBase9x9 length 81, indexed {@code gx * 9 + gz}
	 * @param rawVar9x9 length 81, indexed {@code gx * 9 + gz}
	 * @param outBase5x5 length 25, indexed {@code cx * 5 + cz}
	 * @param outVar5x5 length 25, indexed {@code cx * 5 + cz}
	 */
	public static void smoothBiomeGrid5x5(
		double[] rawBase9x9,
		double[] rawVar9x9,
		double[] outBase5x5,
		double[] outVar5x5
	) {
		for (int cx = 0; cx < 5; cx++) {
			for (int cz = 0; cz < 5; cz++) {
				int centerIdx = (cx + 2) * 9 + (cz + 2);
				double centerBase = rawBase9x9[centerIdx];
				double totalVar = 0.0;
				double totalBase = 0.0;
				double totalWeight = 0.0;
				for (int dx = -2; dx <= 2; dx++) {
					for (int dz = -2; dz <= 2; dz++) {
						int nIdx = (cx + 2 + dx) * 9 + (cz + 2 + dz);
						double nBase = rawBase9x9[nIdx];
						double nVar = rawVar9x9[nIdx];
						double weight = PARABOLIC_FIELD[(dx + 2) * 5 + (dz + 2)] / (Math.max(-1.85, nBase) + 2.0);
						if (nBase > centerBase) {
							weight *= 0.5;
						}
						totalVar += nVar * weight;
						totalBase += nBase * weight;
						totalWeight += weight;
					}
				}
				int outIdx = cx * 5 + cz;
				outBase5x5[outIdx] = totalBase / totalWeight;
				outVar5x5[outIdx] = totalVar / totalWeight;
			}
		}
	}

	private final Holder<NoiseGeneratorSettings> baseSettings;
	private final CustomCubicSettings settings;
	private volatile @Nullable NoiseGeneratorSettings effectiveNoiseSettings;
	private volatile @Nullable NoiseBasedChunkGenerator modernDelegate;

	private volatile @Nullable BigSeed cachedSamplerSeed;
	private volatile @Nullable CubicTerrainSampler cachedSampler;

	public CustomCubicChunkGenerator(
		BiomeSource biomeSource,
		Holder<NoiseGeneratorSettings> baseSettings,
		CustomCubicSettings settings
	) {
		super(biomeSource);
		this.baseSettings = Objects.requireNonNull(baseSettings, "baseSettings");
		this.settings = Objects.requireNonNull(settings, "settings").copy();
	}

	public Holder<NoiseGeneratorSettings> baseSettings() {
		return this.baseSettings;
	}

	public CustomCubicSettings settings() {
		return this.settings;
	}

	public NoiseGeneratorSettings effectiveNoiseSettings() {
		ResourceKey<Level> activeDim = BigOriginManager.currentRandomStateDimension();
		if (activeDim != null) {
			BigOriginManager.setServerFarLandsMode(activeDim, this.settings.farLandsMode);
		}
		NoiseGeneratorSettings cached = this.effectiveNoiseSettings;
		if (cached != null) {
			return cached;
		}
		synchronized (this) {
			if (this.effectiveNoiseSettings == null) {
				this.effectiveNoiseSettings = buildEffectiveNoiseSettings(this.baseSettings.value(), this.settings);
			}
			return this.effectiveNoiseSettings;
		}
	}

	private NoiseBasedChunkGenerator modernDelegate() {
		NoiseBasedChunkGenerator cached = this.modernDelegate;
		if (cached != null) {
			return cached;
		}
		synchronized (this) {
			if (this.modernDelegate == null) {
				this.modernDelegate = new NoiseBasedChunkGenerator(
					this.biomeSource,
					Holder.direct(effectiveNoiseSettings())
				);
			}
			return this.modernDelegate;
		}
	}

	public CubicTerrainSampler samplerForSeed(long seed) {
		BigSeed effectiveSeed = this.settings.resolveBigSeed(seed);
		CubicTerrainSampler current = this.cachedSampler;
		if (current != null && effectiveSeed.equals(this.cachedSamplerSeed)) {
			return current;
		}
		synchronized (this) {
			if (this.cachedSampler == null || !effectiveSeed.equals(this.cachedSamplerSeed)) {
				this.cachedSampler = new CubicTerrainSampler(effectiveSeed, this.settings);
				this.cachedSamplerSeed = effectiveSeed;
			}
			return this.cachedSampler;
		}
	}

	private static NoiseGeneratorSettings buildEffectiveNoiseSettings(
		NoiseGeneratorSettings base,
		CustomCubicSettings settings
	) {
		NoiseRouter rewrittenRouter = CubicNoiseRouterRewriter.rewrite(base.noiseRouter(), settings);
		BlockState fluid = settings.lavaOceans
			? Blocks.LAVA.defaultBlockState()
			: settings.noiseRouter.defaultFluid();
		Optional<Aquifer.Config> aquifers = settings.noiseRouter.aquifers() ? base.aquifers() : Optional.empty();
		return new NoiseGeneratorSettings(
			base.noiseSettings(),
			fluid,
			rewrittenRouter,
			base.materialRule(),
			base.spawnTarget(),
			Math.round(settings.waterLevel),
			base.disableMobGeneration(),
			aquifers,
			settings.noiseRouter.useLegacyRandomSource() || base.useLegacyRandomSource(),
			base.debugFunctions()
		);
	}

	@Override
	protected MapCodec<? extends ChunkGenerator> codec() {
		return CODEC;
	}

	@Override
	public ChunkGeneratorStructureState createState(
		HolderLookup<StructureSet> structureSets,
		RandomState randomState,
		long seed
	) {
		Stream<Holder<StructureSet>> filtered = structureSets.listElements()
			.filter(holder -> isStructureSetEnabled(holder.key().identifier(), this.settings))
			.map(h -> h);
		return ChunkGeneratorStructureState.createForFlat(
			randomState,
			seed,
			getOrigin(randomState),
			this.biomeSource,
			filtered
		);
	}

	public static boolean isStructureSetEnabled(Identifier structureSetId, CustomCubicSettings settings) {
		String path = structureSetId.getPath();
		return switch (path) {
			case "villages" -> settings.villages;
			case "strongholds" -> settings.strongholds;
			case "mineshafts" -> settings.mineshafts;
			case "desert_pyramids", "jungle_temples" -> settings.temples;
			case "igloos" -> settings.igloos;
			case "swamp_huts" -> settings.swampHuts;
			case "ocean_monuments" -> settings.oceanMonuments;
			case "woodland_mansions" -> settings.woodlandMansions;
			case "ancient_cities" -> settings.ancientCities;
			case "trial_chambers" -> settings.trialChambers;
			case "pillager_outposts" -> settings.pillagerOutposts;
			case "ruined_portals" -> settings.ruinedPortals;
			case "shipwrecks" -> settings.shipwrecks;
			case "ocean_ruins" -> settings.oceanRuins;
			case "buried_treasures" -> settings.buriedTreasure;
			case "trail_ruins" -> settings.trailRuins;
			default -> true;
		};
	}

	@Override
	public CompletableFuture<ChunkAccess> buildTerrain(
		ChunkAccess chunk,
		Blender blender,
		RandomState randomState,
		StructureManager structureManager,
		@Nullable WorldGenRegion carverBiomeRegion,
		Set<Holder<Biome>> possibleBiomes
	) {
		BigOriginAnchor origin = resolveOrigin(carverBiomeRegion);
		FarLandsOptions farLandsOptions = this.settings.farLandsOptions();
		if (carverBiomeRegion != null) {
			var dim = carverBiomeRegion.getLevel().dimension();
			BigOriginManager.setServerFarLandsMode(dim, this.settings.farLandsMode);
			BigOriginManager.setServerFarLandsOptions(dim, farLandsOptions);
		}

		if (this.settings.generatorMode == GeneratorMode.MODERN_NOISE_ROUTER
			&& !HistoricalFarLandsNoise.hasRegisteredEngine(this.settings.farLandsMode)) {
			BigOriginManager.pushWorldgenFarLandsMode(this.settings.farLandsMode);
			BigOriginManager.pushWorldgenFarLandsOptions(farLandsOptions);
			try {
				return modernDelegate()
					.buildTerrain(chunk, blender, randomState, structureManager, carverBiomeRegion, possibleBiomes)
					.thenApply(builtChunk -> postProcessModernFarLandsVerticalBounds(builtChunk, randomState, origin, farLandsOptions));
			} finally {
				BigOriginManager.popWorldgenFarLandsOptions();
				BigOriginManager.popWorldgenFarLandsMode();
			}
		}

		return CompletableFuture.supplyAsync(
			() -> {
				BigOriginManager.pushWorldgenFarLandsMode(this.settings.farLandsMode);
				BigOriginManager.pushWorldgenFarLandsOptions(farLandsOptions);
				try {
					return generateCubicTerrainChunk(chunk, randomState, origin);
				} finally {
					BigOriginManager.popWorldgenFarLandsOptions();
					BigOriginManager.popWorldgenFarLandsMode();
				}
			},
			Util.backgroundExecutor().forName("cubic_terrain")
		);
	}

	private ChunkAccess postProcessModernFarLandsVerticalBounds(
		ChunkAccess chunk,
		RandomState randomState,
		BigOriginAnchor origin,
		FarLandsOptions options
	) {
		FarLandsMode mode = this.settings.farLandsMode;
		int minLocalY = chunk.getMinY();
		int maxLocalY = minLocalY + chunk.getHeight() - 1;
		SparseBigInt originBlockY = origin.sparseOriginBlockY();

		if (!options.allowAbove320()) {
			SparseBigInt topWorldY = originBlockY.add(maxLocalY);
			if (options.isCappedAbove320(topWorldY, mode)) {
				boolean clearedAny = false;
				for (int localY = maxLocalY; localY >= minLocalY; localY--) {
					if (!options.isCappedAbove320(originBlockY.add(localY), mode)) {
						break;
					}
					int sectionIndex = chunk.getSectionIndex(localY);
					LevelChunkSection section = chunk.getSection(sectionIndex);
					if (section.hasOnlyAir()) {
						continue;
					}
					int sy = localY & 15;
					for (int lx = 0; lx < 16; lx++) {
						for (int lz = 0; lz < 16; lz++) {
							if (!section.getBlockState(lx, sy, lz).isAir()) {
								section.setBlockState(lx, sy, lz, Blocks.AIR.defaultBlockState(), false);
								clearedAny = true;
							}
						}
					}
				}
				if (clearedAny) {
					Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
				}
			}
			return chunk;
		}

		if (!mode.isEnabled() || !options.shouldLiftTopSlideForChunk(origin, chunk.getPos(), mode)) {
			return chunk;
		}

		ChunkPos localPos = chunk.getPos();
		int extraMinY = maxLocalY + 1;
		int extraHeight = MAX_EXTRA_ABOVE_BLOCKS;
		DensityVolume extraVolume = new DensityVolume(
			16, extraHeight, 16,
			localPos.getMinBlockX(), extraMinY, localPos.getMinBlockZ()
		);
		DensityBuffer buffer = DensityBuffer.createUnpooled(extraVolume.size());
		DensityFunction finalDensity = effectiveNoiseSettings().noiseRouter().finalDensity();

		BigOriginManager.pushWorldgenOrigin(origin);
		BigOriginManager.pushWorldgenFarLandsMode(mode);
		BigOriginManager.pushWorldgenFarLandsOptions(options);
		BigOriginManager.pushModernSlideOverrides(true, options.shouldLiftBottomSlideForChunk(origin, localPos, mode));
		try {
			SamplerContext samplerContext = SamplerContext.builder().enableCaches().build();
			randomState.samplersWithContext(samplerContext).get(finalDensity).sampleVolume(buffer, extraVolume);
		} finally {
			BigOriginManager.popModernSlideOverrides();
			BigOriginManager.popWorldgenFarLandsOptions();
			BigOriginManager.popWorldgenFarLandsMode();
			BigOriginManager.popWorldgenOrigin();
		}

		boolean anySolid = false;
		float[] values = buffer.asArrayUnsafe();
		for (int i = 0; i < values.length; i++) {
			if (values[i] > 0.0F) {
				anySolid = true;
				break;
			}
		}
		if (!anySolid) {
			return chunk;
		}

		CubicChunkAccess cubicChunk = CubicChunkAccess.of(chunk);
		Heightmap worldSurfaceWg = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
		Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE);
		Heightmap oceanFloorWg = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
		Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR);
		Heightmap motionBlocking = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING);
		Heightmap motionBlockingNoLeaves = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
		BlockState defaultBlock = Blocks.STONE.defaultBlockState();

		for (int lx = 0; lx < 16; lx++) {
			for (int lz = 0; lz < 16; lz++) {
				int depth = -1;
				for (int iy = extraHeight - 1; iy >= 0; iy--) {
					float d = values[extraVolume.indexUnchecked(lx, iy, lz)];
					if (d > 0.0F) {
						int localY = extraMinY + iy;
						int sectionIndex = chunk.getSectionIndex(localY);
						LevelChunkSection section = cubicChunk.cubicBigInt$getOrCreateSection(sectionIndex);
						BlockState state;
						if (depth < 0) {
							depth = 0;
							state = Blocks.GRASS_BLOCK.defaultBlockState();
						} else if (depth < 3) {
							depth++;
							state = Blocks.DIRT.defaultBlockState();
						} else {
							depth++;
							state = defaultBlock;
						}
						section.setBlockState(lx, localY & 15, lz, state, false);
						worldSurfaceWg.update(lx, localY, lz, state);
						worldSurface.update(lx, localY, lz, state);
						oceanFloorWg.update(lx, localY, lz, state);
						oceanFloor.update(lx, localY, lz, state);
						motionBlocking.update(lx, localY, lz, state);
						motionBlockingNoLeaves.update(lx, localY, lz, state);
					} else {
						depth = -1;
					}
				}
			}
		}
		return chunk;
	}

	private ChunkAccess generateCubicTerrainChunk(
		ChunkAccess chunk,
		RandomState randomState,
		BigOriginAnchor origin
	) {
		CubicTerrainSampler sampler = samplerForSeed(randomState.seed());
		ChunkPos localPos = chunk.getPos();
		int minLocalY = chunk.getMinY();
		int height = chunk.getHeight();
		int maxLocalY = minLocalY + height - 1;

		SparseBigInt minWorldX = origin.sparseOriginBlockX().add(localPos.getMinBlockX());
		SparseBigInt minWorldZ = origin.sparseOriginBlockZ().add(localPos.getMinBlockZ());
		SparseBigInt originBlockY = origin.sparseOriginBlockY();

		// Query a 9x9 biome quart grid around this chunk (local quart coords, which RandomState's
		// OriginShiftedNoise shifts by origin automatically) and apply 5x5 parabolic smoothing.
		double[] rawBase9x9 = new double[81];
		double[] rawVar9x9 = new double[81];
		String[] biomePaths = new String[25];
		NoiseBiomeResolver biomeResolver = this.biomeSource.createCachingResolver(randomState);
		int baseQuartX = localPos.getMinBlockX() >> 2;
		int baseQuartZ = localPos.getMinBlockZ() >> 2;
		int sampleQuartY = Math.round(this.settings.waterLevel) >> 2;

		for (int gx = 0; gx < 9; gx++) {
			int qx = baseQuartX + gx - 2;
			for (int gz = 0; gz < 9; gz++) {
				int qz = baseQuartZ + gz - 2;
				Holder<Biome> biome = biomeResolver.getNoiseBiome(qx, sampleQuartY, qz);
				String path = biome.unwrapKey().map(k -> k.identifier().getPath()).orElse("plains");
				double[] profile = CubicTerrainSampler.biomeHeightProfile(path);
				int gIdx = gx * 9 + gz;
				rawBase9x9[gIdx] = profile[0];
				rawVar9x9[gIdx] = profile[1];
				if (gx >= 2 && gx <= 6 && gz >= 2 && gz <= 6) {
					biomePaths[(gx - 2) * 5 + (gz - 2)] = path;
				}
			}
		}

		double[] biomeBase = new double[25];
		double[] biomeVar = new double[25];
		smoothBiomeGrid5x5(rawBase9x9, rawVar9x9, biomeBase, biomeVar);

		// Dynamically extend generation into sparse extra sections above Y=319 (Far Lands walls,
		// Amplified spires, Sky Far Lands) and below Y=-64 when terrain varies beyond vanilla bounds.
		FarLandsOptions farLandsOptions = this.settings.farLandsOptions();
		boolean probeAbove = farLandsOptions.allowAbove320()
			|| farLandsOptions.isYInVerticalOverflowZone(originBlockY.add(maxLocalY + 16), this.settings.farLandsMode);
		int genMaxLocalY = probeAbove
			? probeExtraAboveMaxLocalY(sampler, minWorldX, originBlockY, minWorldZ, maxLocalY, biomeBase, biomeVar)
			: maxLocalY;
		int genMinLocalY = probeExtraBelowMinLocalY(
			sampler, minWorldX, originBlockY, minWorldZ, minLocalY, origin, biomeBase, biomeVar
		);

		int alignedMinLocalY = Math.floorDiv(genMinLocalY, CubicTerrainSampler.CELL_SIZE_Y) * CubicTerrainSampler.CELL_SIZE_Y;
		int totalHeight = Math.max(CubicTerrainSampler.CELL_SIZE_Y, genMaxLocalY - alignedMinLocalY + 1);
		int cellsY = (totalHeight + CubicTerrainSampler.CELL_SIZE_Y - 1) / CubicTerrainSampler.CELL_SIZE_Y;
		int sizeY = cellsY + 1;
		SparseBigInt genMinWorldY = originBlockY.add(alignedMinLocalY);

		double[] lattice = sampler.sampleLatticeRegion(
			minWorldX, genMinWorldY, minWorldZ, 5, sizeY, 5, biomeBase, biomeVar
		);

		boolean blendRouter = this.settings.generatorMode == GeneratorMode.HYBRID
			&& origin.sparseOriginChunkY().isZero()
			&& !this.settings.noiseRouter.isAllIdentityChannels();

		BlockState fluidState = this.settings.lavaOceans
			? Blocks.LAVA.defaultBlockState()
			: this.settings.noiseRouter.defaultFluid();
		double waterLevel = this.settings.waterLevel;
		boolean originYFitsLong = originBlockY.bitLength() <= 60L;
		long originBlockYLong = originYFitsLong ? originBlockY.longValue() : 0L;
		boolean deepUndergroundFrame = origin.sparseOriginChunkY().signum() < 0;
		SparseBigInt waterLevelSparse = SparseBigInt.of((long) Math.floor(waterLevel));

		Heightmap oceanFloorWg = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
		Heightmap worldSurfaceWg = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
		Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR);
		Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE);
		Heightmap motionBlocking = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING);
		Heightmap motionBlockingNoLeaves = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
		boolean[] columnHitSurface = new boolean[256];
		boolean[] columnHitOceanFloor = new boolean[256];
		CubicChunkAccess cubicChunk = CubicChunkAccess.of(chunk);

		int[] surfaceDepth = new int[256];
		for (int i = 0; i < 256; i++) {
			surfaceDepth[i] = -1;
		}
		// If terrain is capped at our +256 extra ceiling, keep continuing solid columns as stone rather than
		// painting an artificial grass layer at the cap boundary.
		if (genMaxLocalY >= maxLocalY + MAX_EXTRA_ABOVE_BLOCKS) {
			for (int cellX = 0; cellX < 4; cellX++) {
				for (int cellZ = 0; cellZ < 4; cellZ++) {
					double t00 = lattice[(cellX * 5 + cellZ) * sizeY + cellsY];
					double t10 = lattice[((cellX + 1) * 5 + cellZ) * sizeY + cellsY];
					double t01 = lattice[(cellX * 5 + (cellZ + 1)) * sizeY + cellsY];
					double t11 = lattice[((cellX + 1) * 5 + (cellZ + 1)) * sizeY + cellsY];
					for (int subX = 0; subX < 4; subX++) {
						int lx = (cellX << 2) + subX;
						double tx = subX * 0.25;
						double tx0 = subX == 0 ? t00 : (t00 + (t10 - t00) * tx);
						double tx1 = subX == 0 ? t01 : (t01 + (t11 - t01) * tx);
						for (int subZ = 0; subZ < 4; subZ++) {
							int lz = (cellZ << 2) + subZ;
							double topDensity = subZ == 0 ? tx0 : (tx0 + (tx1 - tx0) * (subZ * 0.25));
							if (topDensity > 0.0) {
								surfaceDepth[(lz << 4) | lx] = 4;
							}
						}
					}
				}
			}
		}

		// Single contiguous top-down pass across [alignedMinLocalY .. genMaxLocalY] so surfaceDepth flows
		// cleanly from real summits above Y=319 down through standard sections with zero Y=319 seams.
		for (int cellY = cellsY - 1; cellY >= 0; cellY--) {
			int baseLocalY = alignedMinLocalY + cellY * CubicTerrainSampler.CELL_SIZE_Y;
			for (int subY = CubicTerrainSampler.CELL_SIZE_Y - 1; subY >= 0; subY--) {
				int localY = baseLocalY + subY;
				if (localY > genMaxLocalY || localY < alignedMinLocalY) {
					continue;
				}
				double ty = (double) subY / (double) CubicTerrainSampler.CELL_SIZE_Y;
				int sectionIndex = chunk.getSectionIndex(localY);
				boolean inVanillaRange = localY >= minLocalY && localY <= maxLocalY;
				LevelChunkSection section = inVanillaRange ? chunk.getSection(sectionIndex) : null;
				int sy = localY & 15;

				boolean belowWater;
				boolean belowZero;
				boolean cappedAbove320;
				if (originYFitsLong) {
					long realY = originBlockYLong + localY;
					belowWater = !deepUndergroundFrame && realY <= waterLevel;
					belowZero = realY < 0L;
					cappedAbove320 = !farLandsOptions.allowAbove320()
						&& realY >= FarLandsOptions.VANILLA_CEILING_Y
						&& !farLandsOptions.isYInVerticalOverflowZone((double) realY, this.settings.farLandsMode);
				} else {
					SparseBigInt realY = originBlockY.add(localY);
					belowWater = !deepUndergroundFrame && realY.compareTo(waterLevelSparse) <= 0;
					belowZero = realY.signum() < 0;
					cappedAbove320 = farLandsOptions.isCappedAbove320(realY, this.settings.farLandsMode);
				}

				for (int cellX = 0; cellX < 4; cellX++) {
					for (int cellZ = 0; cellZ < 4; cellZ++) {
						int i00 = (cellX * 5 + cellZ) * sizeY + cellY;
						int i10 = ((cellX + 1) * 5 + cellZ) * sizeY + cellY;
						int i01 = (cellX * 5 + (cellZ + 1)) * sizeY + cellY;
						int i11 = ((cellX + 1) * 5 + (cellZ + 1)) * sizeY + cellY;

						double d000 = lattice[i00];
						double d001 = lattice[i00 + 1];
						double d100 = lattice[i10];
						double d101 = lattice[i10 + 1];
						double d010 = lattice[i01];
						double d011 = lattice[i01 + 1];
						double d110 = lattice[i11];
						double d111 = lattice[i11 + 1];

						double d00 = subY == 0 ? d000 : (d000 + (d001 - d000) * ty);
						double d10 = subY == 0 ? d100 : (d100 + (d101 - d100) * ty);
						double d01 = subY == 0 ? d010 : (d010 + (d011 - d010) * ty);
						double d11 = subY == 0 ? d110 : (d110 + (d111 - d110) * ty);

						String biomePath = biomePaths[cellX * 5 + cellZ];

						for (int subX = 0; subX < 4; subX++) {
							int lx = (cellX << 2) + subX;
							double tx = subX * 0.25;
							double dx0 = subX == 0 ? d00 : (d00 + (d10 - d00) * tx);
							double dx1 = subX == 0 ? d01 : (d01 + (d11 - d01) * tx);

							for (int subZ = 0; subZ < 4; subZ++) {
								int lz = (cellZ << 2) + subZ;
								double tz = subZ * 0.25;
								double density = subZ == 0 ? dx0 : (dx0 + (dx1 - dx0) * tz);

								if (blendRouter && inVanillaRange && Double.isFinite(density)) {
									float routerVal = randomState.sampleBlockValueUncached(
										effectiveNoiseSettings().noiseRouter().finalDensity(),
										localPos.getMinBlockX() + lx,
										localY,
										localPos.getMinBlockZ() + lz
									);
									density = density * 0.65 + routerVal * 16.0 * 0.35;
								}

								int colIdx = (lz << 4) | lx;
								BlockState state;
								if (!cappedAbove320 && density > 0.0) {
									int depth = surfaceDepth[colIdx];
									if (depth < 0) {
										surfaceDepth[colIdx] = 0;
										state = surfaceTopBlock(biomePath, belowWater, belowZero);
									} else if (depth < 3) {
										surfaceDepth[colIdx] = depth + 1;
										state = surfaceFillerBlock(biomePath, belowZero);
									} else {
										surfaceDepth[colIdx] = depth + 1;
										state = belowZero ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState();
									}
								} else {
									surfaceDepth[colIdx] = -1;
									state = belowWater ? fluidState : Blocks.AIR.defaultBlockState();
								}

								if (!state.isAir()) {
									if (section == null) {
										section = cubicChunk.cubicBigInt$getOrCreateSection(sectionIndex);
									}
									section.setBlockState(lx, sy, lz, state, false);
									if (!columnHitSurface[colIdx]) {
										worldSurfaceWg.update(lx, localY, lz, state);
										worldSurface.update(lx, localY, lz, state);
										motionBlocking.update(lx, localY, lz, state);
										motionBlockingNoLeaves.update(lx, localY, lz, state);
										columnHitSurface[colIdx] = true;
									}
									if (!columnHitOceanFloor[colIdx]) {
										boolean hitFloor = oceanFloorWg.update(lx, localY, lz, state);
										oceanFloor.update(lx, localY, lz, state);
										if (hitFloor) {
											columnHitOceanFloor[colIdx] = true;
										}
									}
								}
							}
						}
					}
				}
			}
		}

		boolean carvedAny = false;
		if (this.settings.caves || this.settings.ravines) {
			double centerD = lattice[(2 * 5 + 2) * sizeY + (sizeY / 2)];
			if (Double.isFinite(centerD) && Math.abs(centerD) <= 1000.0) {
				long carveSeed = this.settings.resolveBigSeed(randomState.seed()).toVanillaLong();
				carvedAny = carveClassicCavesAndRavines(chunk, origin, carveSeed, fluidState, waterLevel);
			}
		}

		if (carvedAny) {
			Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
		}
		return chunk;
	}

	/**
	 * Probes multiple horizontal slices above {@code maxLocalY} (+16, +48, +80, +112) so Sky Far
	 * Lands, Far Lands overhangs, and tall spires do not drop extra sections if one slice is air.
	 */
	public static int probeExtraAboveMaxLocalY(
		CubicTerrainSampler sampler,
		BigInteger minWorldX,
		BigInteger originBlockY,
		BigInteger minWorldZ,
		int maxLocalY,
		double[] biomeBase,
		double[] biomeVar
	) {
		return probeExtraAboveMaxLocalY(
			sampler,
			SparseBigInt.of(minWorldX),
			SparseBigInt.of(originBlockY),
			SparseBigInt.of(minWorldZ),
			maxLocalY,
			biomeBase,
			biomeVar
		);
	}

	/**
	 * Sparse-coordinate variant of {@link #probeExtraAboveMaxLocalY} supporting ultra-large origins up to {@code 2^(2^60)}.
	 */
	public static int probeExtraAboveMaxLocalY(
		CubicTerrainSampler sampler,
		SparseBigInt minWorldX,
		SparseBigInt originBlockY,
		SparseBigInt minWorldZ,
		int maxLocalY,
		double[] biomeBase,
		double[] biomeVar
	) {
		for (int offset : EXTRA_ABOVE_PROBE_OFFSETS) {
			SparseBigInt probeWorldY = originBlockY.add(maxLocalY + offset);
			double[] probe = sampler.sampleLatticeRegion(
				minWorldX, probeWorldY, minWorldZ, 5, 1, 5, biomeBase, biomeVar
			);
			for (double d : probe) {
				if (d > 0.0) {
					return maxLocalY + MAX_EXTRA_ABOVE_BLOCKS;
				}
			}
		}
		return maxLocalY;
	}

	/**
	 * Probes multiple horizontal slices below {@code minLocalY} (-16, -48, -80, -112) for non-zero
	 * vertical frames (both high Sky Far Lands and negative Void Far Lands) so extra sections below
	 * the vanilla floor stay reliably populated.
	 */
	public static int probeExtraBelowMinLocalY(
		CubicTerrainSampler sampler,
		BigInteger minWorldX,
		BigInteger originBlockY,
		BigInteger minWorldZ,
		int minLocalY,
		BigOriginAnchor origin,
		double[] biomeBase,
		double[] biomeVar
	) {
		return probeExtraBelowMinLocalY(
			sampler,
			SparseBigInt.of(minWorldX),
			SparseBigInt.of(originBlockY),
			SparseBigInt.of(minWorldZ),
			minLocalY,
			origin,
			biomeBase,
			biomeVar
		);
	}

	/**
	 * Sparse-coordinate variant of {@link #probeExtraBelowMinLocalY} supporting ultra-large origins up to {@code 2^(2^60)}.
	 */
	public static int probeExtraBelowMinLocalY(
		CubicTerrainSampler sampler,
		SparseBigInt minWorldX,
		SparseBigInt originBlockY,
		SparseBigInt minWorldZ,
		int minLocalY,
		BigOriginAnchor origin,
		double[] biomeBase,
		double[] biomeVar
	) {
		if (origin.sparseOriginChunkY().isZero()) {
			return minLocalY;
		}
		for (int offset : EXTRA_BELOW_PROBE_OFFSETS) {
			SparseBigInt probeWorldY = originBlockY.add(minLocalY + offset);
			double[] probe = sampler.sampleLatticeRegion(
				minWorldX, probeWorldY, minWorldZ, 5, 1, 5, biomeBase, biomeVar
			);
			for (double d : probe) {
				if (d > 0.0) {
					return minLocalY - MAX_EXTRA_BELOW_BLOCKS;
				}
			}
		}
		return minLocalY;
	}

	private boolean carveClassicCavesAndRavines(
		ChunkAccess chunk,
		BigOriginAnchor origin,
		long seed,
		BlockState fluidState,
		double waterLevel
	) {
		ChunkPos pos = chunk.getPos();
		int minLocalY = chunk.getMinY();
		int maxLocalY = minLocalY + chunk.getHeight() - 1;
		SparseBigInt sparseOriginY = origin.sparseOriginBlockY();
		boolean originYFitsLong = sparseOriginY.bitLength() <= 52L;
		long realOriginY = originYFitsLong ? sparseOriginY.longValue() : 0L;
		int extremeOriginYSign = originYFitsLong ? 0 : sparseOriginY.signum();
		long originChunkXLow = origin.sparseOriginChunkX().longValue();
		long originChunkYLow = origin.sparseOriginChunkY().longValue();
		long originChunkZLow = origin.sparseOriginChunkZ().longValue();
		boolean carvedAny = false;

		WorldgenRandom rng = new WorldgenRandom(new net.minecraft.world.level.levelgen.LegacyRandomSource(0L));
		int radius = 5;
		for (int ox = -radius; ox <= radius; ox++) {
			for (int oz = -radius; oz <= radius; oz++) {
				long rcx = originChunkXLow + pos.x() + ox;
				long rcz = originChunkZLow + pos.z() + oz;
				rng.setLargeFeatureSeed(seed ^ (originChunkYLow * 0x9E3779B97F4A7C15L), (int) rcx, (int) rcz);

				if (this.settings.caves && rng.nextInt(7) == 0) {
					double wx = (pos.x() + ox) * 16.0 + rng.nextInt(16);
					double wy = minLocalY + 8 + rng.nextInt(Math.max(1, maxLocalY - minLocalY - 16));
					double wz = (pos.z() + oz) * 16.0 + rng.nextInt(16);
					float yaw = rng.nextFloat() * (float) (Math.PI * 2.0);
					float pitch = (rng.nextFloat() - 0.5F) * 0.5F;
					float width = rng.nextFloat() * 2.2F + 1.2F;
					if (carveWorm(chunk, pos, wx, wy, wz, yaw, pitch, width, 1.0F, 36, minLocalY, maxLocalY, realOriginY, extremeOriginYSign, fluidState, waterLevel, rng)) {
						carvedAny = true;
					}
				}

				if (this.settings.ravines && rng.nextInt(40) == 0) {
					double wx = (pos.x() + ox) * 16.0 + rng.nextInt(16);
					double wy = minLocalY + 24 + rng.nextInt(Math.max(1, maxLocalY - minLocalY - 32));
					double wz = (pos.z() + oz) * 16.0 + rng.nextInt(16);
					float yaw = rng.nextFloat() * (float) (Math.PI * 2.0);
					float pitch = (rng.nextFloat() - 0.5F) * 0.15F;
					float width = rng.nextFloat() * 2.0F + 2.0F;
					if (carveWorm(chunk, pos, wx, wy, wz, yaw, pitch, width, 3.0F, 48, minLocalY, maxLocalY, realOriginY, extremeOriginYSign, fluidState, waterLevel, rng)) {
						carvedAny = true;
					}
				}
			}
		}
		return carvedAny;
	}

	private boolean carveWorm(
		ChunkAccess chunk,
		ChunkPos chunkPos,
		double x,
		double y,
		double z,
		float yaw,
		float pitch,
		float baseWidth,
		float verticalStretch,
		int steps,
		int minLocalY,
		int maxLocalY,
		long realOriginY,
		int extremeOriginYSign,
		BlockState fluidState,
		double waterLevel,
		WorldgenRandom rng
	) {
		int minX = chunkPos.getMinBlockX();
		int maxX = minX + 15;
		int minZ = chunkPos.getMinBlockZ();
		int maxZ = minZ + 15;
		boolean carvedAny = false;
		long waterLevelLocal = extremeOriginYSign == 0 ? (long) Math.floor(waterLevel) - realOriginY : 0L;

		for (int step = 0; step < steps; step++) {
			double hr = 1.5 + Math.sin(step * Math.PI / steps) * baseWidth;
			double vr = hr * verticalStretch;
			x += Math.cos(yaw) * Math.cos(pitch);
			y += Math.sin(pitch);
			z += Math.sin(yaw) * Math.cos(pitch);
			pitch = pitch * 0.85F + (rng.nextFloat() - rng.nextFloat()) * 0.15F;
			yaw += (rng.nextFloat() - rng.nextFloat()) * 0.35F;

			if (x + hr < minX || x - hr > maxX || z + hr < minZ || z - hr > maxZ) {
				continue;
			}
			int bx0 = Math.max(minX, (int) Math.floor(x - hr));
			int bx1 = Math.min(maxX, (int) Math.floor(x + hr));
			int by0 = Math.max(minLocalY, (int) Math.floor(y - vr));
			int by1 = Math.min(maxLocalY, (int) Math.floor(y + vr));
			int bz0 = Math.max(minZ, (int) Math.floor(z - hr));
			int bz1 = Math.min(maxZ, (int) Math.floor(z + hr));

			BlockState floodBlock = fluidState.isAir() ? Blocks.CAVE_AIR.defaultBlockState() : fluidState;

			for (int bx = bx0; bx <= bx1; bx++) {
				double nx = (bx + 0.5 - x) / hr;
				int lx = bx & 15;
				for (int bz = bz0; bz <= bz1; bz++) {
					double nz = (bz + 0.5 - z) / hr;
					if (nx * nx + nz * nz >= 1.0) {
						continue;
					}
					int lz = bz & 15;
					// Iterate top-down so flooding propagates cleanly into carved cavities below water.
					for (int by = by1; by >= by0; by--) {
						double ny = (by + 0.5 - y) / vr;
						if (ny > -0.7 && nx * nx + ny * ny + nz * nz < 1.0) {
							LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(by));
							BlockState existing = section.getBlockState(lx, by & 15, lz);
							boolean isCaveAir = existing.is(Blocks.CAVE_AIR);
							boolean carvable = !existing.isAir()
								&& !existing.is(Blocks.WATER)
								&& !existing.is(Blocks.LAVA)
								&& !existing.is(Blocks.BEDROCK);
							if (!carvable && !isCaveAir) {
								continue;
							}
							boolean atOrBelowWater = extremeOriginYSign != 0
								? (extremeOriginYSign < 0)
								: ((realOriginY + by) <= waterLevel);
							if (atOrBelowWater) {
								boolean fluidAbove = isFluidInChunk(chunk, lx, by + 1, lz, minLocalY, maxLocalY);
								if (carvable && fluidAbove && extremeOriginYSign == 0 && by >= waterLevelLocal - 2L) {
									// Preserve shallow riverbed crust directly beneath surface water.
									continue;
								}
								boolean touchesFluid = fluidAbove
									|| isFluidInChunk(chunk, lx - 1, by, lz, minLocalY, maxLocalY)
									|| isFluidInChunk(chunk, lx + 1, by, lz, minLocalY, maxLocalY)
									|| isFluidInChunk(chunk, lx, by, lz - 1, minLocalY, maxLocalY)
									|| isFluidInChunk(chunk, lx, by, lz + 1, minLocalY, maxLocalY);
								boolean shouldFlood = (touchesFluid || this.settings.lavaOceans) && !floodBlock.isAir();
								if (isCaveAir) {
									if (shouldFlood) {
										section.setBlockState(lx, by & 15, lz, floodBlock, false);
										floodCaveAirBelow(chunk, lx, by - 1, lz, minLocalY, floodBlock);
										carvedAny = true;
									}
									continue;
								}
								BlockState carved = shouldFlood ? floodBlock : Blocks.CAVE_AIR.defaultBlockState();
								section.setBlockState(lx, by & 15, lz, carved, false);
								if (shouldFlood) {
									floodCaveAirBelow(chunk, lx, by - 1, lz, minLocalY, floodBlock);
								}
								carvedAny = true;
							} else if (carvable) {
								section.setBlockState(lx, by & 15, lz, Blocks.CAVE_AIR.defaultBlockState(), false);
								carvedAny = true;
							}
						}
					}
				}
			}
		}
		return carvedAny;
	}

	private static void floodCaveAirBelow(
		ChunkAccess chunk,
		int lx,
		int startY,
		int lz,
		int minLocalY,
		BlockState floodBlock
	) {
		for (int fy = startY; fy >= minLocalY; fy--) {
			LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(fy));
			if (!sec.getBlockState(lx, fy & 15, lz).is(Blocks.CAVE_AIR)) {
				break;
			}
			sec.setBlockState(lx, fy & 15, lz, floodBlock, false);
		}
	}

	private static boolean isFluidInChunk(
		ChunkAccess chunk,
		int lx,
		int localY,
		int lz,
		int minLocalY,
		int maxLocalY
	) {
		if (lx < 0 || lx > 15 || lz < 0 || lz > 15 || localY < minLocalY || localY > maxLocalY) {
			return false;
		}
		LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(localY));
		return !sec.getBlockState(lx, localY & 15, lz).getFluidState().isEmpty();
	}

	private static BlockState surfaceTopBlock(String biomePath, boolean belowWater, boolean belowZero) {
		if (belowWater) {
			return switch (biomePath) {
				case "desert", "beach", "warm_ocean", "lukewarm_ocean" -> Blocks.SAND.defaultBlockState();
				case "badlands", "eroded_badlands", "wooded_badlands" -> Blocks.RED_SAND.defaultBlockState();
				default -> Blocks.GRAVEL.defaultBlockState();
			};
		}
		return switch (biomePath) {
			case "desert", "beach" -> Blocks.SAND.defaultBlockState();
			case "badlands", "eroded_badlands", "wooded_badlands" -> Blocks.RED_SAND.defaultBlockState();
			case "mushroom_fields" -> Blocks.MYCELIUM.defaultBlockState();
			case "snowy_plains", "snowy_taiga", "snowy_slopes", "frozen_peaks", "ice_spikes", "grove" -> Blocks.SNOW_BLOCK.defaultBlockState();
			case "jagged_peaks", "stony_peaks", "stony_shore" -> Blocks.STONE.defaultBlockState();
			case "old_growth_pine_taiga", "old_growth_spruce_taiga" -> Blocks.PODZOL.defaultBlockState();
			default -> belowZero ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
		};
	}

	private static BlockState surfaceFillerBlock(String biomePath, boolean belowZero) {
		return switch (biomePath) {
			case "desert", "beach" -> Blocks.SANDSTONE.defaultBlockState();
			case "badlands", "eroded_badlands", "wooded_badlands" -> Blocks.TERRACOTTA.defaultBlockState();
			case "jagged_peaks", "stony_peaks", "stony_shore" -> Blocks.STONE.defaultBlockState();
			default -> belowZero ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.DIRT.defaultBlockState();
		};
	}

	@Override
	public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {
		BigOriginAnchor origin = BigOriginManager.getServerOrigin(level.getLevel().dimension());
		if (origin.sparseOriginChunkY().isZero()) {
			super.applyBiomeDecoration(level, chunk, structureManager);
		}
		long decorateSeed = this.settings.resolveBigSeed(level.getSeed()).toVanillaLong();
		CustomCubicDecorator.decorate(level, chunk, this.settings, origin, decorateSeed);
	}

	@Override
	public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
		if (this.settings.generatorMode == GeneratorMode.MODERN_NOISE_ROUTER
			&& !HistoricalFarLandsNoise.hasRegisteredEngine(this.settings.farLandsMode)) {
			BigOriginManager.pushWorldgenFarLandsMode(this.settings.farLandsMode);
			BigOriginManager.pushWorldgenFarLandsOptions(this.settings.farLandsOptions());
			try {
				return modernDelegate().getBaseColumn(x, z, heightAccessor, randomState);
			} finally {
				BigOriginManager.popWorldgenFarLandsOptions();
				BigOriginManager.popWorldgenFarLandsMode();
			}
		}
		int minY = heightAccessor.getMinY();
		int height = heightAccessor.getHeight();
		NoiseColumn column = new NoiseColumn(minY, height);
		CubicTerrainSampler sampler = samplerForSeed(randomState.seed());
		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		SparseBigInt wx = origin.sparseOriginBlockX().add(x);
		SparseBigInt wz = origin.sparseOriginBlockZ().add(z);
		SparseBigInt originBlockY = origin.sparseOriginBlockY();
		boolean originNotBelowZero = origin.sparseOriginChunkY().signum() >= 0;
		SparseBigInt waterLevelSparse = SparseBigInt.of((long) Math.floor(this.settings.waterLevel));
		BlockState fluid = this.settings.lavaOceans ? Blocks.LAVA.defaultBlockState() : this.settings.noiseRouter.defaultFluid();

		for (int i = 0; i < height; i++) {
			int localY = minY + i;
			SparseBigInt wy = originBlockY.add(localY);
			double d = sampler.sampleDensity(wx, wy, wz, 0.125, 0.1);
			if (d > 0.0) {
				column.setSolid(localY);
			} else if (!fluid.isAir() && originNotBelowZero && wy.compareTo(waterLevelSparse) <= 0) {
				column.setFluid(localY, fluid);
			}
		}
		return column;
	}

	@Override
	public void spawnOriginalMobs(WorldGenRegion level) {
		if (effectiveNoiseSettings().disableMobGeneration()) {
			return;
		}
		ChunkPos center = level.getCenter();
		BlockPos spawnAnchor = center.getWorldPosition().atY(level.getMaxY());
		WorldgenRandom rng = new WorldgenRandom(new net.minecraft.world.level.levelgen.LegacyRandomSource(0L));
		rng.setDecorationSeed(level.getSeed(), center.getMinBlockX(), center.getMinBlockZ());
		NaturalSpawner.spawnMobsForChunkGeneration(level, spawnAnchor, center, rng);
	}

	@Override
	public int getGenDepth() {
		return this.baseSettings.isBound() ? effectiveNoiseSettings().noiseSettings().height() : 384;
	}

	@Override
	public int getSeaLevel() {
		return Math.round(this.settings.waterLevel);
	}

	@Override
	public int getMinY() {
		return this.baseSettings.isBound() ? effectiveNoiseSettings().noiseSettings().minY() : -64;
	}

	@Override
	public void addDebugScreenInfo(
		BiConsumer<String, String> consumer,
		RandomState randomState,
		BlockPos pos,
		SamplerContext context
	) {
		consumer.accept("Cubic WorldGen", this.settings.generatorMode.displayName() + " | FarLands: " + this.settings.farLandsMode.displayName());
	}

	private static BigOriginAnchor resolveOrigin(@Nullable WorldGenRegion region) {
		if (region != null) {
			return BigOriginManager.getServerOrigin(region.getLevel().dimension());
		}
		return BigOriginManager.currentWorldgenOrigin();
	}
}
