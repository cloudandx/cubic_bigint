package org.cloudandx.cubic_bigint.mixin.world;

import java.util.function.BooleanSupplier;

import net.minecraft.server.MinecraftServer;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.diagnostic.CubicWatchdog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Raises MinecraftServer.getAbsoluteMaxWorldSize to Integer.MAX_VALUE and records server tick heartbeats. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Inject(method = "getAbsoluteMaxWorldSize", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$unboundedMaxWorldSize(CallbackInfoReturnable<Integer> cir) {
		cir.setReturnValue(Integer.MAX_VALUE);
	}

	@Inject(method = "tickServer", at = @At("HEAD"))
	private void cubicBigInt$onTickStart(BooleanSupplier haveTime, CallbackInfo ci) {
		CubicWatchdog.startIfNeeded();
		ChunkDiagnosticTracker.recordServerTickHeartbeat(Thread.currentThread());
	}

	@Inject(method = "tickServer", at = @At("TAIL"))
	private void cubicBigInt$onTickEnd(BooleanSupplier haveTime, CallbackInfo ci) {
		ChunkDiagnosticTracker.recordServerTickHeartbeat(Thread.currentThread());
	}

	@Inject(method = "waitUntilNextTick", at = @At("HEAD"))
	private void cubicBigInt$onWaitUntilNextTick(CallbackInfo ci) {
		MinecraftServer self = (MinecraftServer) (Object) this;
		if (self.isPaused()) {
			ChunkDiagnosticTracker.setServerPaused(true);
		}
	}

	@Inject(method = "stopServer", at = @At("HEAD"))
	private void cubicBigInt$onStopServer(CallbackInfo ci) {
		ChunkDiagnosticTracker.markServerRunning(false, null);
	}
}
