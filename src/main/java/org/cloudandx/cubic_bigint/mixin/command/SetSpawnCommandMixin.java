package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Collection;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.SetSpawnCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec2;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /spawnpoint feedback with rebased world coordinates. */
@Mixin(SetSpawnCommand.class)
public abstract class SetSpawnCommandMixin {
	@Inject(method = "setSpawn", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$setSpawnWithRealFeedback(
		CommandSourceStack source,
		Collection<ServerPlayer> targets,
		BlockPos pos,
		Coordinates rotation,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		ResourceKey<Level> dimension = source.getLevel().dimension();
		Vec2 rotationVector = rotation.getRotation(source);
		float yaw = Mth.wrapDegrees(rotationVector.y);
		float pitch = Math.clamp(rotationVector.x, -90.0F, 90.0F);
		LevelData.RespawnData respawnData = LevelData.RespawnData.of(dimension, pos, yaw, pitch);
		ServerPlayer.RespawnConfig respawnConfig = new ServerPlayer.RespawnConfig(respawnData, true);

		for (ServerPlayer target : targets) {
			target.setRespawnPosition(respawnConfig, false);
		}

		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		if (targets.size() == 1) {
			ServerPlayer single = targets.iterator().next();
			source.sendSuccess(
				() -> Component.translatable(
					"commands.spawnpoint.success.single",
					real[0],
					real[1],
					real[2],
					respawnData.yaw(),
					respawnData.pitch(),
					Component.translationArg(dimension.identifier()),
					single.getDisplayName()
				),
				true
			);
		} else if (!targets.isEmpty()) {
			int count = targets.size();
			source.sendSuccess(
				() -> Component.translatable(
					"commands.spawnpoint.success.multiple",
					real[0],
					real[1],
					real[2],
					respawnData.yaw(),
					respawnData.pitch(),
					Component.translationArg(dimension.identifier()),
					count
				),
				true
			);
		}
		cir.setReturnValue(targets.size());
	}
}
