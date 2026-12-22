package org.cloudandx.cubic_bigint.worldgen;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.jspecify.annotations.Nullable;

/**
 * ChunkGenerator for Flat Cubic worlds generating custom block layers across arbitrary Y heights.
 */
public final class FlatCubicChunkGenerator extends ChunkGenerator {
	public static final MapCodec<FlatCubicChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
		instance.group(
			BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
			FlatCubicSettings.CODEC.optionalFieldOf("flat_settings", FlatCubicSettings.defaults())
				.forGetter(FlatCubicChunkGenerator::settings)
		).apply(instance, FlatCubicChunkGenerator::new)
	);

	private final FlatCubicSettings settings;

	public FlatCubicChunkGenerator(BiomeSource biomeSource, FlatCubicSettings settings) {
		super(biomeSource);
		this.settings = Objects.requireNonNull(settings, "settings").copy();
	}

	public FlatCubicSettings settings() {
		return this.settings;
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
		Stream<Holder<StructureSet>> sets = this.settings.generateStructures
			? structureSets.listElements().map(h -> h)
			: Stream.empty();
		return ChunkGeneratorStructureState.createForFlat(randomState, seed, getOrigin(randomState), this.biomeSource, sets);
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
		BigOriginAnchor origin = carverBiomeRegion != null
			? BigOriginManager.getServerOrigin(carverBiomeRegion.getLevel().dimension())
			: BigOriginManager.currentWorldgenOrigin();
		int minLocalY = chunk.getMinY();
		int maxLocalY = minLocalY + chunk.getHeight() - 1;
		Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
		Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

		boolean originYFitsLong = origin.originBlockY().bitLength() <= 60;
		long originYLong = originYFitsLong ? origin.originBlockY().longValue() : 0L;

		for (int localY = minLocalY; localY <= maxLocalY; localY++) {
			BlockState layerBlock;
			if (originYFitsLong) {
				layerBlock = this.settings.blockAt(originYLong + localY);
			} else {
				BigInteger realY = origin.originBlockY().add(BigInteger.valueOf(localY));
				if (realY.bitLength() > 62) {
					continue;
				}
				layerBlock = this.settings.blockAt(realY.longValue());
			}
			if (layerBlock.isAir()) {
				continue;
			}
			LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(localY));
			int sy = localY & 15;
			for (int lx = 0; lx < 16; lx++) {
				for (int lz = 0; lz < 16; lz++) {
					section.setBlockState(lx, sy, lz, layerBlock, false);
					oceanFloor.update(lx, localY, lz, layerBlock);
					worldSurface.update(lx, localY, lz, layerBlock);
				}
			}
		}

		Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
		return CompletableFuture.completedFuture(chunk);
	}

	@Override
	public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
		int minY = heightAccessor.getMinY();
		int height = heightAccessor.getHeight();
		NoiseColumn column = new NoiseColumn(minY, height);
		BigOriginAnchor origin = BigOriginManager.currentWorldgenOrigin();
		long originY = origin.originBlockY().bitLength() <= 60 ? origin.originBlockY().longValue() : 0L;
		for (int i = 0; i < height; i++) {
			int localY = minY + i;
			BlockState state = this.settings.blockAt(originY + localY);
			if (!state.isAir()) {
				if (!state.getFluidState().isEmpty()) {
					column.setFluid(localY, state);
				} else {
					column.setSolid(localY);
				}
			}
		}
		return column;
	}

	@Override
	public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
		long top = this.settings.topSolidY() + 1L;
		return (int) Math.max(heightAccessor.getMinY(), Math.min(heightAccessor.getMaxY(), top));
	}

	@Override
	public void spawnOriginalMobs(WorldGenRegion level) {
	}

	@Override
	public int getGenDepth() {
		return 384;
	}

	@Override
	public int getSeaLevel() {
		return -63;
	}

	@Override
	public int getMinY() {
		return -64;
	}

	@Override
	public void addDebugScreenInfo(
		BiConsumer<String, String> consumer,
		RandomState randomState,
		BlockPos pos,
		SamplerContext context
	) {
		consumer.accept("Cubic WorldGen", "Flat Cubic (" + this.settings.layers.size() + " layers)");
	}
}
