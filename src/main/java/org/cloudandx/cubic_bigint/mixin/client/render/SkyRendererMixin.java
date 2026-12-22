package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Evaluates SkyRenderer.isBelowMinY against true world altitude instead of local floating-origin Y. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
	@Inject(
		method = "isBelowMinY(FLnet/minecraft/client/multiplayer/ClientLevel;)Z",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$checkTrueWorldBelowMinY(
		float deltaPartialTick,
		ClientLevel level,
		CallbackInfoReturnable<Boolean> cir
	) {
		BigOriginAnchor origin = BigOriginManager.getClientOrigin(level.dimension());
		if (origin.sparseOriginChunkY().signum() != 0) {
			var player = Minecraft.getInstance().player;
			double eyeY = player != null ? player.getEyePosition(deltaPartialTick).y : 0.0;
			cir.setReturnValue(VerticalFramePolicy.isCameraBelowMinY(origin, eyeY, level.getMinY()));
		}
	}
}
