package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.concurrent.CompletableFuture;

import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.Heightmap;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.cloudandx.cubic_bigint.worldgen.CustomCubicChunkGenerator;
import org.cloudandx.cubic_bigint.worldgen.FlatCubicChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Skips surface-band worldgen outside originChunkY == 0, generating empty sky above and solid fill below. */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusTasksMixin {
	@Inject(method = "generateStructureStarts", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$skipStructuresOutsideSurfaceBand(
		WorldGenContext context,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> chunks,
		ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		if (cubicBigInt$band(context) != VerticalFramePolicy.VerticalBand.SURFACE_BAND) {
			context.level().onStructureStartsAvailable(chunk);
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
		}
	}

	@Inject(method = "generateStructureReferences", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$skipStructureRefsOutsideSurfaceBand(
		WorldGenContext context,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> chunks,
		ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		if (cubicBigInt$band(context) != VerticalFramePolicy.VerticalBand.SURFACE_BAND) {
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
		}
	}

	@Inject(method = "buildTerrain", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$generateVerticalBandTerrain(
		WorldGenContext context,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> chunks,
		ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		VerticalFramePolicy.VerticalBand band = cubicBigInt$band(context);
		if (band == VerticalFramePolicy.VerticalBand.SURFACE_BAND) {
			return;
		}

		ServerLevel level = context.level();
		if (band == VerticalFramePolicy.VerticalBand.DEEP_UNDERGROUND) {
			BlockState fillState = VerticalFramePolicy.deepUndergroundFillState(level.dimension());
			if (fillState != null) {
				PalettedContainerFactory factory = level.palettedContainerFactory();
				LevelChunkSection[] sections = chunk.getSections();
				for (int i = 0; i < sections.length; i++) {
					LevelChunkSection existing = sections[i];
					PalettedContainer<BlockState> filled = new PalettedContainer<>(fillState, factory.blockStatesStrategy());
					sections[i] = new LevelChunkSection(
						filled,
						existing != null ? existing.getBiomes() : factory.createForBiomes()
					);
				}
			}
		}

		Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
		Heightmap.copyHeightmap(chunk, Heightmap.Types.WORLD_SURFACE, Heightmap.Types.WORLD_SURFACE_WG);
		Heightmap.copyHeightmap(chunk, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.OCEAN_FLOOR_WG);
		cir.setReturnValue(CompletableFuture.completedFuture(chunk));
	}

	@Inject(method = "generateFeatures", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$skipFeaturesOutsideSurfaceBand(
		WorldGenContext context,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> chunks,
		ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		if (cubicBigInt$band(context) != VerticalFramePolicy.VerticalBand.SURFACE_BAND) {
			if (chunk instanceof ProtoChunk protoChunk) {
				protoChunk.setNoiseBiomeChunk(null);
			}
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
		}
	}

	@Inject(method = "generateSpawn", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$skipMobsOutsideSurfaceBand(
		WorldGenContext context,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> chunks,
		ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		if (cubicBigInt$band(context) != VerticalFramePolicy.VerticalBand.SURFACE_BAND) {
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
		}
	}

	@Unique
	private static VerticalFramePolicy.VerticalBand cubicBigInt$band(WorldGenContext context) {
		if (context.generator() instanceof CustomCubicChunkGenerator || context.generator() instanceof FlatCubicChunkGenerator) {
			return VerticalFramePolicy.VerticalBand.SURFACE_BAND;
		}
		BigOriginAnchor origin = BigOriginManager.getServerOrigin(context.level().dimension());
		return VerticalFramePolicy.classify(origin);
	}
}
