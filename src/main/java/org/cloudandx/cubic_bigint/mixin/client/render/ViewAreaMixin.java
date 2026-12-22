package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.RotatingSectionStorage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reports ViewArea minY and maxY from the sliding vertical window of RotatingSectionStorage. */
@Mixin(ViewArea.class)
public abstract class ViewAreaMixin {
	@Shadow
	@Final
	private RotatingSectionStorage<SectionRenderDispatcher.RenderSection> sections;

	@Inject(method = "minY", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$dynamicMinY(CallbackInfoReturnable<Integer> cir) {
		cir.setReturnValue(SectionPos.sectionToBlockCoord(this.sections.minY()));
	}

	@Inject(method = "maxY", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$dynamicMaxY(CallbackInfoReturnable<Integer> cir) {
		cir.setReturnValue(SectionPos.sectionToBlockCoord(this.sections.maxY() + 1) - 1);
	}
}
