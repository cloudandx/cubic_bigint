package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Optional;
import java.util.function.Predicate;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pushes the active origin during /place worldgen calls and formats /place feedback with real world coordinates. */
@Mixin(PlaceCommand.class)
public abstract class PlaceCommandMixin {
	@Redirect(
		method = "placeFeature",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/level/levelgen/feature/Feature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z"
		)
	)
	private static boolean cubicBigInt$placeFeatureWithOrigin(
		Feature feature,
		WorldGenLevel level,
		ChunkGenerator generator,
		RandomSource random,
		BlockPos pos
	) {
		BigOriginAnchor origin = level instanceof ServerLevel serverLevel
			? BigOriginManager.getOrigin(serverLevel)
			: BigOriginManager.currentWorldgenOrigin();
		BigOriginManager.pushWorldgenOrigin(origin);
		try {
			return feature.place(level, generator, random, pos);
		} finally {
			BigOriginManager.popWorldgenOrigin();
		}
	}

	@Inject(
		method = "placeFeature",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/core/Holder;getRegisteredNameIfPresent()Ljava/util/Optional;"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealPlaceFeatureCoords(
		CommandSourceStack source,
		Holder<Feature> featureHolder,
		BlockPos pos,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		Optional<String> key = featureHolder.getRegisteredNameIfPresent();
		if (key.isPresent()) {
			String id = key.get();
			source.sendSuccess(
				() -> Component.translatable("commands.place.feature.success", id, real[0], real[1], real[2]),
				true
			);
		} else {
			source.sendSuccess(
				() -> Component.translatable("commands.place.feature.success.inline", real[0], real[1], real[2]),
				true
			);
		}
		cir.setReturnValue(1);
	}

	@Redirect(
		method = "placeJigsaw",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/level/levelgen/structure/pools/JigsawPlacement;generateJigsaw(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/Holder;Lnet/minecraft/resources/Identifier;ILnet/minecraft/core/BlockPos;Z)Z"
		)
	)
	private static boolean cubicBigInt$placeJigsawWithOrigin(
		ServerLevel level,
		Holder<StructureTemplatePool> pool,
		Identifier target,
		int maxDepth,
		BlockPos pos,
		boolean keepJigsaws
	) {
		BigOriginManager.pushWorldgenOrigin(BigOriginManager.getOrigin(level));
		try {
			return JigsawPlacement.generateJigsaw(level, pool, target, maxDepth, pos, keepJigsaws);
		} finally {
			BigOriginManager.popWorldgenOrigin();
		}
	}

	@Inject(
		method = "placeJigsaw",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealPlaceJigsawCoords(
		CommandSourceStack source,
		Holder<StructureTemplatePool> pool,
		Identifier target,
		int maxDepth,
		BlockPos pos,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		source.sendSuccess(
			() -> Component.translatable("commands.place.jigsaw.success", real[0], real[1], real[2]),
			true
		);
		cir.setReturnValue(1);
	}

	@Redirect(
		method = "placeStructure",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/level/levelgen/structure/Structure;generate(Lnet/minecraft/core/Holder;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/HolderGetter$Provider;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/biome/Climate$Sampler;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;"
		)
	)
	private static @Nullable StructureStart cubicBigInt$placeStructureWithOrigin(
		Structure structure,
		Holder<Structure> structureHolder,
		ResourceKey<Level> dimension,
		HolderGetter.Provider registries,
		ChunkGenerator chunkGenerator,
		BiomeSource biomeSource,
		Climate.Sampler climateSampler,
		RandomState randomState,
		StructureTemplateManager templateManager,
		long seed,
		ChunkPos chunkPos,
		LevelHeightAccessor heightAccessor,
		Predicate<Holder<Biome>> validBiome
	) {
		BigOriginAnchor origin = heightAccessor instanceof ServerLevel serverLevel
			? BigOriginManager.getOrigin(serverLevel)
			: BigOriginManager.getServerOrigin(dimension);
		BigOriginManager.pushWorldgenOrigin(origin);
		try {
			return structure.generate(
				structureHolder,
				dimension,
				registries,
				chunkGenerator,
				biomeSource,
				climateSampler,
				randomState,
				templateManager,
				seed,
				chunkPos,
				heightAccessor,
				validBiome
			);
		} finally {
			BigOriginManager.popWorldgenOrigin();
		}
	}

	@Inject(
		method = "placeStructure",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealPlaceStructureCoords(
		CommandSourceStack source,
		Holder.Reference<Structure> structureHolder,
		BlockPos pos,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		String id = structureHolder.key().identifier().toString();
		source.sendSuccess(
			() -> Component.translatable("commands.place.structure.success", id, real[0], real[1], real[2]),
			true
		);
		cir.setReturnValue(1);
	}

	@Inject(
		method = "placeTemplate",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealPlaceTemplateCoords(
		CommandSourceStack source,
		Identifier template,
		BlockPos pos,
		Rotation rotation,
		Mirror mirror,
		float integrity,
		int seed,
		boolean strict,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		source.sendSuccess(
			() -> Component.translatable(
				"commands.place.template.success",
				Component.translationArg(template),
				real[0],
				real[1],
				real[2]
			),
			true
		);
		cir.setReturnValue(1);
	}
}
