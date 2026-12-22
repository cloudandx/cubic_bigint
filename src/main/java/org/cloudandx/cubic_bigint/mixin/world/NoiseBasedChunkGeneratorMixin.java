package org.cloudandx.cubic_bigint.mixin.world;

import java.util.Set;

import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Pushes the dimension origin, Far Lands options, and slide override flags onto buildTerrain
 * worker threads so NoiseRouter evaluation and carvers observe consistent worldgen context.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {
	@Inject(
		method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;Lnet/minecraft/world/level/levelgen/NoiseSettings;)Lnet/minecraft/world/level/chunk/ChunkAccess;",
		at = @At("HEAD")
	)
	private void cubicBigInt$pushOriginForAsyncTerrain(
		ChunkAccess chunk,
		Blender blender,
		RandomState randomState,
		StructureManager structureManager,
		@Nullable WorldGenRegion carverBiomeRegion,
		Set<Holder<Biome>> possibleBiomes,
		NoiseSettings noiseSettings,
		CallbackInfoReturnable<ChunkAccess> cir
	) {
		if (carverBiomeRegion != null) {
			var dim = carverBiomeRegion.getLevel().dimension();
			BigOriginAnchor origin = BigOriginManager.getServerOrigin(dim);
			FarLandsMode mode = BigOriginManager.getServerFarLandsMode(dim);
			FarLandsOptions options = BigOriginManager.getServerFarLandsOptions(dim);
			BigOriginManager.pushWorldgenOrigin(origin);
			BigOriginManager.pushWorldgenFarLandsMode(mode);
			BigOriginManager.pushWorldgenFarLandsOptions(options);
			BigOriginManager.pushModernSlideOverrides(
				options.shouldLiftTopSlideForChunk(origin, chunk.getPos(), mode),
				options.shouldLiftBottomSlideForChunk(origin, chunk.getPos(), mode)
			);
		}
	}

	@Inject(
		method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;Lnet/minecraft/world/level/levelgen/NoiseSettings;)Lnet/minecraft/world/level/chunk/ChunkAccess;",
		at = @At("RETURN")
	)
	private void cubicBigInt$popOriginForAsyncTerrain(
		ChunkAccess chunk,
		Blender blender,
		RandomState randomState,
		StructureManager structureManager,
		@Nullable WorldGenRegion carverBiomeRegion,
		Set<Holder<Biome>> possibleBiomes,
		NoiseSettings noiseSettings,
		CallbackInfoReturnable<ChunkAccess> cir
	) {
		if (carverBiomeRegion != null) {
			BigOriginManager.popModernSlideOverrides();
			BigOriginManager.popWorldgenFarLandsOptions();
			BigOriginManager.popWorldgenFarLandsMode();
			BigOriginManager.popWorldgenOrigin();
		}
	}
}
