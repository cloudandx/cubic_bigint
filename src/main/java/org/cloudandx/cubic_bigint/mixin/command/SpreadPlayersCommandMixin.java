package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Collection;
import java.util.function.Supplier;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.commands.SpreadPlayersCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rejects out-of-frame /spreadplayers centers and formats center coordinates in chat feedback with rebased coordinates. */
@Mixin(SpreadPlayersCommand.class)
public abstract class SpreadPlayersCommandMixin {
	@Inject(method = "spreadPlayers", at = @At("HEAD"))
	private static void cubicBigInt$rejectOutOfFrameCenter(
		CommandSourceStack source,
		Vec2 center,
		float spreadDistance,
		float maxRange,
		int maxHeight,
		boolean respectTeams,
		Collection<? extends Entity> entities,
		CallbackInfoReturnable<Integer> cir
	) throws CommandSyntaxException {
		if (!Float.isFinite(center.x) || !Float.isFinite(center.y)
			|| Math.abs(center.x) > 2_000_000_000.0F || Math.abs(center.y) > 2_000_000_000.0F) {
			throw BlockPosArgument.ERROR_NOT_LOADED.create();
		}
	}

	@Redirect(
		method = "spreadPlayers",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		)
	)
	private static void cubicBigInt$sendRealSpreadSuccess(
		CommandSourceStack source,
		Supplier<Component> supplier,
		boolean broadcast
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			source.sendSuccess(supplier, broadcast);
			return;
		}
		source.sendSuccess(() -> {
			Component raw = supplier.get();
			if (raw.getContents() instanceof TranslatableContents tc) {
				Object[] args = tc.getArgs();
				if (args.length == 4 && args[1] instanceof Number cx && args[2] instanceof Number cz) {
					return Component.translatable(
						tc.getKey(),
						args[0],
						BigCommandCoordinates.formatRealDoubleCoord(cx.doubleValue(), origin.sparseOriginBlockX()),
						BigCommandCoordinates.formatRealDoubleCoord(cz.doubleValue(), origin.sparseOriginBlockZ()),
						args[3]
					);
				}
			}
			return raw;
		}, broadcast);
	}
}
