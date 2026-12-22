package org.cloudandx.cubic_bigint.mixin.light;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.*;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Replaces vanilla's block and sky light engines on LevelLightEngine with CubicLevelLightEngine. */
@Mixin(LevelLightEngine.class)
public abstract class LevelLightEngineMixin implements CubicLevelLightAccess {
	@Shadow
	@Final
	@Mutable
	private @Nullable LightEngine<?, ?> blockEngine;

	@Shadow
	@Final
	@Mutable
	private @Nullable LightEngine<?, ?> skyEngine;

	@Unique
	private @Nullable CubicLevelLightEngine cubicBigInt$cubicLight;

	@Inject(
		method = "<init>(Lnet/minecraft/world/level/chunk/LightChunkGetter;ZZ)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$attachCubicLightEngine(
		LightChunkGetter chunkSource,
		boolean hasBlockLight,
		boolean hasSkyLight,
		CallbackInfo ci
	) {
		this.cubicBigInt$cubicLight = CubicLevelLightEngine.forChunkGetter(chunkSource, hasBlockLight, hasSkyLight);
		this.blockEngine = null;
		this.skyEngine = null;
	}

	@Override
	public @Nullable CubicLevelLightEngine cubicBigInt$cubicLightEngine() {
		return this.cubicBigInt$cubicLight;
	}

	@Inject(method = "checkBlock", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$checkBlock(BlockPos pos, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.checkBlock(pos);
			ci.cancel();
		}
	}

	@Inject(method = "hasLightWork", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$hasLightWork(CallbackInfoReturnable<Boolean> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.hasLightWork());
		}
	}

	@Inject(method = "runLightUpdates", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$runLightUpdates(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.runLightUpdates());
		}
	}

	@Inject(method = "updateSectionStatus", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$updateSectionStatus(SectionPos pos, boolean sectionEmpty, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.updateSectionStatus(pos, sectionEmpty);
			ci.cancel();
		}
	}

	@Inject(method = "setLightEnabled", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$setLightEnabled(ChunkPos pos, boolean enable, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.setLightEnabled(pos, enable);
			ci.cancel();
		}
	}

	@Inject(method = "propagateLightSources", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$propagateLightSources(ChunkPos pos, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.propagateLightSources(pos);
			ci.cancel();
		}
	}

	@Inject(method = "getLayerListener", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getLayerListener(LightLayer layer, CallbackInfoReturnable<LayerLightEventListener> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.getLayerListener(layer));
		}
	}

	@Inject(method = "getDebugData", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getDebugData(LightLayer layer, SectionPos pos, CallbackInfoReturnable<String> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.getDebugData(layer, pos));
		}
	}

	@Inject(method = "getDebugSectionType", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getDebugSectionType(
		LightLayer layer,
		SectionPos pos,
		CallbackInfoReturnable<LayerLightSectionStorage.SectionType> cir
	) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.getDebugSectionType(layer, pos));
		}
	}

	@Inject(method = "queueSectionData", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$queueSectionData(LightLayer layer, SectionPos pos, @Nullable DataLayer data, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.queueSectionData(layer, pos, data);
			ci.cancel();
		}
	}

	@Inject(method = "retainData", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$retainData(ChunkPos pos, boolean retain, CallbackInfo ci) {
		if (this.cubicBigInt$cubicLight != null) {
			this.cubicBigInt$cubicLight.retainData(pos, retain);
			ci.cancel();
		}
	}

	@Inject(method = "getRawBrightness", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getRawBrightness(BlockPos pos, int skyDampen, CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.getRawBrightness(pos, skyDampen));
		}
	}

	@Inject(method = "lightOnInColumn", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$lightOnInColumn(long sectionZeroNode, CallbackInfoReturnable<Boolean> cir) {
		if (this.cubicBigInt$cubicLight != null) {
			cir.setReturnValue(this.cubicBigInt$cubicLight.lightOnInColumn(sectionZeroNode));
		}
	}
}
