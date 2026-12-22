package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Optional;
import java.util.function.Predicate;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Either;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /fillbiome region feedback with rebased world coordinates. */
@Mixin(FillBiomeCommand.class)
public abstract class FillBiomeCommandMixin {
	@Inject(
		method = "fill(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Holder$Reference;Ljava/util/function/Predicate;)I",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$fillWithRealFeedback(
		CommandSourceStack source,
		BlockPos rawFrom,
		BlockPos rawTo,
		Holder.Reference<Biome> biome,
		Predicate<Holder<Biome>> filter,
		CallbackInfoReturnable<Integer> cir
	) throws CommandSyntaxException {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		Either<Integer, CommandSyntaxException> result = FillBiomeCommand.fill(
			source.getLevel(),
			rawFrom,
			rawTo,
			biome,
			filter,
			ignored -> {}
		);
		Optional<CommandSyntaxException> exception = result.right();
		if (exception.isPresent()) {
			throw exception.get();
		}
		int count = result.left().orElseThrow();
		BoundingBox region = BoundingBox.fromCorners(rawFrom, rawTo);
		String[] minReal = BigCommandCoordinates.formatRealBlockCoords(
			new BlockPos(region.minX(), region.minY(), region.minZ()),
			origin
		);
		String[] maxReal = BigCommandCoordinates.formatRealBlockCoords(
			new BlockPos(region.maxX(), region.maxY(), region.maxZ()),
			origin
		);
		source.sendSuccess(
			() -> Component.translatable(
				"commands.fillbiome.success.count",
				count,
				minReal[0],
				minReal[1],
				minReal[2],
				maxReal[0],
				maxReal[1],
				maxReal[2]
			),
			true
		);
		cir.setReturnValue(count);
	}
}
