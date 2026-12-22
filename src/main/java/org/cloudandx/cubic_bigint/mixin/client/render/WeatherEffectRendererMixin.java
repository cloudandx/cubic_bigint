package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skips rain and snow rendering when the camera is vertically outside the atmosphere frame. */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
	@Inject(
		method = "extractRenderState(Lnet/minecraft/client/multiplayer/ClientLevel;FLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$skipWeatherOutsideAtmosphere(
		ClientLevel level,
		float partialTicks,
		Vec3 cameraPos,
		WeatherRenderState renderState,
		CallbackInfo ci
	) {
		BigOriginAnchor origin = BigOriginManager.getClientOrigin(level.dimension());
		if (!VerticalFramePolicy.shouldRenderWeather(origin, cameraPos.y)) {
			renderState.reset();
			ci.cancel();
		}
	}
}
