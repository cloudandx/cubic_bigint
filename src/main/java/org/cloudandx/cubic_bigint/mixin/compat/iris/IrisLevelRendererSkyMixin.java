package org.cloudandx.cubic_bigint.mixin.compat.iris;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.cloudandx.cubic_bigint.compat.iris.IrisShaderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clears the sky target to the fog color before Iris skips the sky pass while submersed with shaders off. */
@Mixin(LevelRenderer.class)
public abstract class IrisLevelRendererSkyMixin {
	@Shadow
	@Final
	private LevelRenderState levelRenderState;

	@Shadow
	@Final
	private LevelTargetBundle targets;

	@Inject(
		method = "lambda$addSkyPass$0",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFog(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"
		)
	)
	private void cubicBigInt$clearSkyTargetBeforeIrisCancel(GpuBufferSlice fogBuffer, CallbackInfo ci) {
		if (this.targets.sky == null) {
			return;
		}
		CameraRenderState cameraState = this.levelRenderState.cameraRenderState;
		boolean shouldPreClear = IrisShaderState.shouldPreClearSkyTarget(
			IrisShaderState.hasSelectedShaderPack(),
			cameraState.fogType,
			cameraState.entityRenderState.doesMobEffectBlockSky,
			cameraState.fogData.shouldCreateBossFog
		);
		if (!shouldPreClear) {
			return;
		}
		RenderTarget skyTarget = this.targets.sky.get();
		if (skyTarget != null) {
			RenderSystem.getDevice()
				.createCommandEncoder()
				.clearColorTexture(skyTarget.getColorTexture(), cameraState.fogData.color);
		}
	}
}
