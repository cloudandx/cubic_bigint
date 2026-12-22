package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.renderer.Octree;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Centers Octree vertically on the camera section Y and rejects sections outside the root bounds. */
@Mixin(Octree.class)
public abstract class OctreeMixin {
	@Unique
	private BoundingBox cubicBigInt$rootBounds;

	@ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private static int cubicBigInt$forceCameraCenteredY(int sectionsPerChunk) {
		// Prevent Octree.<init> from pinning minY to fixed vanilla minBlockY when render diameter >= 24.
		return Integer.MAX_VALUE;
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$captureRootBounds(
		SectionPos cameraSection,
		int renderDistance,
		int sectionsPerChunk,
		int minBlockY,
		CallbackInfo ci
	) {
		int diameter = renderDistance * 2 + 1;
		int sizeInSections = Mth.smallestEncompassingPowerOfTwo(diameter);
		int halfBlocks = renderDistance * 16;
		BlockPos origin = cameraSection.origin();
		int minX = origin.getX() - halfBlocks;
		int minY = origin.getY() - halfBlocks;
		int minZ = origin.getZ() - halfBlocks;
		int span = sizeInSections * 16 - 1;
		this.cubicBigInt$rootBounds = new BoundingBox(minX, minY, minZ, minX + span, minY + span, minZ + span);
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$rejectOutOfBoundsSection(
		SectionRenderDispatcher.RenderSection section,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (this.cubicBigInt$rootBounds == null) {
			return;
		}
		long sectionNode = section.getSectionNode();
		int sx = SectionPos.sectionToBlockCoord(SectionPos.x(sectionNode));
		int sy = SectionPos.sectionToBlockCoord(SectionPos.y(sectionNode));
		int sz = SectionPos.sectionToBlockCoord(SectionPos.z(sectionNode));
		if (!this.cubicBigInt$rootBounds.isInside(sx, sy, sz)) {
			cir.setReturnValue(false);
		}
	}
}
