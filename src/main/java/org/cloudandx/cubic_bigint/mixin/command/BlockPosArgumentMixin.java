package org.cloudandx.cubic_bigint.mixin.command;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Projects sparse world coordinates into the target level's local frame in BlockPosArgument. */
@Mixin(BlockPosArgument.class)
public abstract class BlockPosArgumentMixin {
	@Inject(
		method = "getLoadedBlockPos(Lcom/mojang/brigadier/context/CommandContext;Lnet/minecraft/server/level/ServerLevel;Ljava/lang/String;)Lnet/minecraft/core/BlockPos;",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$resolveLoadedBigBlockPos(
		CommandContext<CommandSourceStack> context,
		ServerLevel level,
		String name,
		CallbackInfoReturnable<BlockPos> cir
	) throws CommandSyntaxException {
		Coordinates coords = context.getArgument(name, Coordinates.class);
		if (!(coords instanceof WorldCoordinates wc)) {
			return;
		}
		BigOriginAnchor targetOrigin = BigOriginManager.getOrigin(level);
		BigOriginAnchor sourceOrigin = BigOriginManager.getOrigin(context.getSource().getLevel());
		if (targetOrigin.isZero() && sourceOrigin.isZero()
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.x())
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.y())
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.z())) {
			return;
		}

		SparseVec3 worldPos = BigCommandCoordinates.resolveWorldPosition(wc, context.getSource());
		BigCommandCoordinates.LocalResolution resolved = BigCommandCoordinates.toFrameLocal(
			worldPos,
			targetOrigin,
			wc.y() == WorldCoordinates.UNUSED
		);
		if (!resolved.withinLocalFrame()) {
			throw BlockPosArgument.ERROR_NOT_LOADED.create();
		}
		BlockPos localPos = BlockPos.containing(resolved.localVec());
		if (!level.hasChunkAt(localPos)) {
			throw BlockPosArgument.ERROR_NOT_LOADED.create();
		}
		if (!level.isInWorldBounds(localPos)) {
			throw BlockPosArgument.ERROR_OUT_OF_WORLD.create();
		}
		cir.setReturnValue(localPos);
	}

	@Inject(method = "getSpawnablePos", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$resolveSpawnableBigBlockPos(
		CommandContext<CommandSourceStack> context,
		String name,
		CallbackInfoReturnable<BlockPos> cir
	) throws CommandSyntaxException {
		Coordinates coords = context.getArgument(name, Coordinates.class);
		if (!(coords instanceof WorldCoordinates wc)) {
			return;
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(context.getSource().getLevel());
		if (origin.isZero()
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.x())
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.y())
			&& !org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess.hasBigValue(wc.z())) {
			return;
		}
		SparseVec3 worldPos = BigCommandCoordinates.resolveWorldPosition(wc, context.getSource());
		BigCommandCoordinates.LocalResolution resolved = BigCommandCoordinates.toFrameLocal(
			worldPos,
			origin,
			wc.y() == WorldCoordinates.UNUSED
		);
		if (!resolved.withinLocalFrame()) {
			throw BlockPosArgument.ERROR_OUT_OF_BOUNDS.create();
		}
		cir.setReturnValue(BlockPos.containing(resolved.localVec()));
	}
}
