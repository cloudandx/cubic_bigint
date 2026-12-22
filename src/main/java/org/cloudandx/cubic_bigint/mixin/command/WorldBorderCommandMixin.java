package org.cloudandx.cubic_bigint.mixin.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.WorldBorderCommand;
import net.minecraft.world.phys.Vec2;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lifts vanilla 30M/60M world border limits in WorldBorderCommand and formats center feedback with rebased coordinates. */
@Mixin(WorldBorderCommand.class)
public abstract class WorldBorderCommandMixin {
	@ModifyConstant(method = "register", constant = @Constant(doubleValue = -5.9999968E7D))
	private static double cubicBigInt$unboundedMinBorderArg(double original) {
		return -Double.MAX_VALUE;
	}

	@ModifyConstant(method = "register", constant = @Constant(doubleValue = 5.9999968E7D))
	private static double cubicBigInt$unboundedMaxBorderArg(double original) {
		return Double.MAX_VALUE;
	}

	@ModifyConstant(method = "setSize", constant = @Constant(doubleValue = 5.9999968E7D))
	private static double cubicBigInt$unboundedMaxBorderSize(double original) {
		return Double.MAX_VALUE;
	}

	@ModifyConstant(method = "setCenter", constant = @Constant(doubleValue = 2.9999984E7D))
	private static double cubicBigInt$expandedLocalBorderCenterLimit(double original) {
		return 2_000_000_000.0D;
	}

	@Inject(
		method = "setCenter",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"
		),
		cancellable = true
	)
	private static void cubicBigInt$reportRealBorderCenter(
		CommandSourceStack source,
		Vec2 center,
		CallbackInfoReturnable<Integer> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String realX = BigCommandCoordinates.formatRealDoubleCoord(center.x, origin.sparseOriginBlockX());
		String realZ = BigCommandCoordinates.formatRealDoubleCoord(center.y, origin.sparseOriginBlockZ());
		source.sendSuccess(
			() -> Component.translatable("commands.worldborder.center.success", realX, realZ),
			true
		);
		cir.setReturnValue(0);
	}
}
