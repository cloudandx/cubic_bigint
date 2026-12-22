package org.cloudandx.cubic_bigint.mixin.command;

import java.util.function.Predicate;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockInput;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.SetBlockCommand;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /setblock feedback with rebased world coordinates. */
@Mixin(SetBlockCommand.class)
public abstract class SetBlockCommandMixin {
	@Inject(
		method = "setBlock",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealSetBlockCoords(
		CommandSourceStack source,
		BlockPos pos,
		BlockInput block,
		SetBlockCommand.Mode mode,
		@Nullable Predicate<BlockInWorld> predicate,
		boolean strict,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		source.sendSuccess(
			() -> Component.translatable("commands.setblock.success", real[0], real[1], real[2]),
			true
		);
		cir.setReturnValue(1);
	}
}
