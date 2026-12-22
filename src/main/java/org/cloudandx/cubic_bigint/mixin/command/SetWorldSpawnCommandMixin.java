package org.cloudandx.cubic_bigint.mixin.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.SetWorldSpawnCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelData;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /setworldspawn feedback with rebased world coordinates. */
@Mixin(SetWorldSpawnCommand.class)
public abstract class SetWorldSpawnCommandMixin {
	@Inject(
		method = "setSpawn",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealWorldSpawnCoords(
		CommandSourceStack source,
		BlockPos pos,
		Coordinates rotation,
		CallbackInfoReturnable<Integer> cir
	) {
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		if (origin.isZero()) {
			return;
		}
		LevelData.RespawnData respawnData = level.getRespawnData();
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		source.sendSuccess(
			() -> Component.translatable(
				"commands.setworldspawn.success",
				real[0],
				real[1],
				real[2],
				respawnData.yaw(),
				respawnData.pitch(),
				level.dimension().identifier().toString()
			),
			true
		);
		cir.setReturnValue(1);
	}
}
