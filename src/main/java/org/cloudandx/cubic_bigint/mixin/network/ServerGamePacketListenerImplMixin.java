package org.cloudandx.cubic_bigint.mixin.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lifts 30M movement clamps, range kicks, and build-height limits on incoming player packets while rejecting non-finite values. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
	@Inject(method = "clampHorizontal", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unclampHorizontal(double value, CallbackInfoReturnable<Double> cir) {
		cir.setReturnValue(Double.isFinite(value) ? value : 0.0);
	}

	@Inject(method = "clampVertical", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unclampVertical(double value, CallbackInfoReturnable<Double> cir) {
		cir.setReturnValue(Double.isFinite(value) ? value : 0.0);
	}

	@Inject(method = "containsInvalidValues", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$allowLargeFiniteValues(
		double x,
		double y,
		double z,
		float yRot,
		float xRot,
		CallbackInfoReturnable<Boolean> cir
	) {
		boolean invalid = !Double.isFinite(x)
			|| !Double.isFinite(y)
			|| !Double.isFinite(z)
			|| !Float.isFinite(yRot)
			|| !Float.isFinite(xRot);
		cir.setReturnValue(invalid);
	}

	@Redirect(
		method = "handleUseItemOn",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxY()I")
	)
	private int cubicBigInt$allowBuildAboveMaxY(ServerLevel level) {
		return Integer.MAX_VALUE;
	}

	@Redirect(
		method = "handleUseItemOn",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMinY()I")
	)
	private int cubicBigInt$allowBuildBelowMinY(ServerLevel level) {
		return Integer.MIN_VALUE;
	}

	@Redirect(
		method = "handlePlayerAction",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxY()I")
	)
	private int cubicBigInt$allowBreakAboveMaxY(ServerLevel level) {
		return Integer.MAX_VALUE;
	}
}
