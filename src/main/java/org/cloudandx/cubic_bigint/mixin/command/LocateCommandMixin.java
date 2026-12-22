package org.cloudandx.cubic_bigint.mixin.command;

import java.time.Duration;
import java.util.function.Predicate;

import com.mojang.datafixers.util.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.commands.LocateCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pushes the active origin during /locate lookups and formats locate output and /tp links with real world coordinates. */
@Mixin(LocateCommand.class)
public abstract class LocateCommandMixin {
	@Shadow
	@Final
	private static Logger LOGGER;

	@Redirect(
		method = "locateStructure",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/level/chunk/ChunkGenerator;findNearestMapStructure(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/HolderSet;Lnet/minecraft/core/BlockPos;IZ)Lcom/mojang/datafixers/util/Pair;"
		)
	)
	private static @Nullable Pair<BlockPos, Holder<Structure>> cubicBigInt$locateStructureWithOrigin(
		ChunkGenerator generator,
		ServerLevel level,
		HolderSet<Structure> target,
		BlockPos pos,
		int radius,
		boolean skipKnownStructures
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		BigOriginManager.pushWorldgenOrigin(origin);
		try {
			return generator.findNearestMapStructure(level, target, pos, radius, skipKnownStructures);
		} finally {
			BigOriginManager.popWorldgenOrigin();
		}
	}

	@Redirect(
		method = "locateBiome",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerLevel;findClosestBiome3d(Ljava/util/function/Predicate;Lnet/minecraft/core/BlockPos;III)Lcom/mojang/datafixers/util/Pair;"
		)
	)
	private static @Nullable Pair<BlockPos, Holder<Biome>> cubicBigInt$locateBiomeWithOrigin(
		ServerLevel level,
		Predicate<Holder<Biome>> predicate,
		BlockPos pos,
		int radius,
		int horizontalStep,
		int verticalStep
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		BigOriginManager.pushWorldgenOrigin(origin);
		try {
			return level.findClosestBiome3d(predicate, pos, radius, horizontalStep, verticalStep);
		} finally {
			BigOriginManager.popWorldgenOrigin();
		}
	}

	@Inject(
		method = "showLocateResult(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/core/BlockPos;Lcom/mojang/datafixers/util/Pair;Ljava/lang/String;ZLjava/lang/String;Ljava/time/Duration;)I",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$showRealLocateResult(
		CommandSourceStack source,
		BlockPos sourcePos,
		Pair<BlockPos, ? extends Holder<?>> found,
		String successMessageKey,
		boolean includeY,
		String foundName,
		Duration taskDuration,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		BlockPos foundPos = found.getFirst();
		long dx = (long) foundPos.getX() - sourcePos.getX();
		long dz = (long) foundPos.getZ() - sourcePos.getZ();
		long dy = includeY ? (long) foundPos.getY() - sourcePos.getY() : 0L;
		double distDouble = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz);
		int distance = distDouble >= Integer.MAX_VALUE ? Integer.MAX_VALUE : Mth.floor(distDouble);

		SparseBigInt realX = origin.sparseOriginBlockX().add(foundPos.getX());
		SparseBigInt realY = origin.sparseOriginBlockY().add(foundPos.getY());
		SparseBigInt realZ = origin.sparseOriginBlockZ().add(foundPos.getZ());

		String displayedX = realX.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS);
		String displayedY = includeY ? realY.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS) : "~";
		String displayedZ = realZ.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS);
		String tpSuggestion = BigCommandCoordinates.buildClickableTpCommand(realX, includeY ? realY : null, realZ);

		Component coordinates = ComponentUtils.wrapInSquareBrackets(
			Component.translatable("chat.coordinates", displayedX, displayedY, displayedZ)
		).withStyle(
			style -> style.withColor(ChatFormatting.GREEN)
				.withClickEvent(new ClickEvent.SuggestCommand(tpSuggestion))
				.withHoverEvent(new HoverEvent.ShowText(Component.translatable("chat.coordinates.tooltip")))
		);
		source.sendSuccess(() -> Component.translatable(successMessageKey, foundName, coordinates, distance), false);
		LOGGER.info("Locating element {} took {} ms", foundName, taskDuration.toMillis());
		cir.setReturnValue(distance);
	}
}
