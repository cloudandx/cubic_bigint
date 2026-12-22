package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Culls clouds based on true world altitude instead of local floating-origin Y. */
@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {
	@Shadow
	private boolean needsRebuild;

	@Shadow
	private int quadCount;

	@Inject(
		method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$cullCloudsByTrueWorldAltitude(
		int color,
		CloudStatus cloudStatus,
		float bottomY,
		int range,
		Vec3 cameraPosition,
		long gameTime,
		float partialTicks,
		CallbackInfo ci
	) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return;
		}
		BigOriginAnchor origin = BigOriginManager.getClientOrigin(level.dimension());
		if (!VerticalFramePolicy.shouldRenderClouds(origin, bottomY, cameraPosition.y)) {
			this.quadCount = 0;
			this.needsRebuild = true;
			ci.cancel();
		}
	}
}
