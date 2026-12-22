package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.RotatingSectionStorage;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Slides RotatingSectionStorage vertically around the center section Y as a 3D ring buffer. */
@Mixin(RotatingSectionStorage.class)
public abstract class RotatingSectionStorageMixin {
	@Shadow
	@Final
	@Mutable
	private int minY;

	@Shadow
	@Final
	@Mutable
	private int maxY;

	@Shadow
	@Final
	private int sectionGridSizeY;

	@Shadow
	private SectionPos centerSectionPos;

	@Shadow
	private int getSectionIndex(int x, int y, int z) {
		throw new AssertionError();
	}

	@Inject(method = "repositionCenter", at = @At("HEAD"))
	private void cubicBigInt$slideVerticalWindow(SectionPos newCenterSectionPos, CallbackInfoReturnable<Boolean> cir) {
		if (newCenterSectionPos.equals(this.centerSectionPos)) {
			return;
		}
		int centerY = newCenterSectionPos.y();
		int halfGrid = this.sectionGridSizeY / 2;
		int surfaceBiasedTopMin = 12 - (this.sectionGridSizeY / 3);
		int lowestY;
		if (centerY >= -2 && centerY <= 12) {
			lowestY = Math.max(-4, centerY - (this.sectionGridSizeY / 3));
		} else if (centerY > 12) {
			lowestY = Math.max(centerY - halfGrid, surfaceBiasedTopMin);
		} else {
			lowestY = centerY - halfGrid;
		}
		this.minY = lowestY;
		this.maxY = lowestY + this.sectionGridSizeY - 1;
	}

	@Redirect(
		method = "repositionCenter",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/core/SectionPos;asLong(III)J")
	)
	private long cubicBigInt$mapRingSectionY(int sectionX, int vanillaSectionY, int sectionZ) {
		int gridY = vanillaSectionY - this.minY;
		int ringSectionY = this.minY + Math.floorMod(gridY - this.minY, this.sectionGridSizeY);
		return SectionPos.asLong(sectionX, ringSectionY, sectionZ);
	}

	@Redirect(
		method = "getValue(III)Lnet/minecraft/client/RotatingSectionStorage$Value;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/RotatingSectionStorage;getSectionIndex(III)I")
	)
	private int cubicBigInt$lookupRingSectionY(RotatingSectionStorage<?> instance, int x, int offsetY, int z) {
		int sectionY = offsetY + this.minY;
		int ringY = Math.floorMod(sectionY, this.sectionGridSizeY);
		return this.getSectionIndex(x, ringY, z);
	}
}
