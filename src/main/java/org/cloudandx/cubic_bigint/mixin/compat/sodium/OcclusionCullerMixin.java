package org.cloudandx.cubic_bigint.mixin.compat.sodium;

import java.util.Collection;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.chunk.storage.SectionStorage;
import net.caffeinemc.mods.sodium.client.util.collections.WriteQueue;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import org.cloudandx.cubic_bigint.compat.sodium.CubicSodiumExtraSectionTracker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Seeds Sodium's OcclusionCuller with sparse vertical sections outside vanilla section bounds. */
@Mixin(value = OcclusionCuller.class, remap = false)
public abstract class OcclusionCullerMixin {
	@Shadow
	@Final
	private SectionStorage sections;

	@Shadow
	@Final
	private Level level;

	@Shadow
	private SectionPos origin;

	@Shadow
	private float searchDistanceRegular;

	@Shadow
	private void initWithinWorld(WriteQueue<RenderSection> queue) {
		throw new AssertionError();
	}

	@Shadow
	private void tryInitNode(WriteQueue<RenderSection> queue, int x, int y, int z, int direction) {
		throw new AssertionError();
	}

	@Inject(
		method = "init(Lnet/caffeinemc/mods/sodium/client/util/collections/WriteQueue;)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$seedExtraVerticalSections(WriteQueue<RenderSection> queue, CallbackInfo ci) {
		int originY = this.origin.getY();
		if (originY < this.level.getMinSectionY() || originY > this.level.getMaxSectionY()) {
			if (this.sections.getCurrent(this.origin) != null) {
				this.initWithinWorld(queue);
			}
		}

		Collection<SectionPos> extras = CubicSodiumExtraSectionTracker.view(this.level);
		if (extras.isEmpty()) {
			return;
		}
		int maxSectionDist = (int) Math.ceil(this.searchDistanceRegular / 16.0F) + 2;
		int ox = this.origin.getX();
		int oz = this.origin.getZ();
		for (SectionPos pos : extras) {
			if (pos.getX() == ox && pos.getY() == originY && pos.getZ() == oz) {
				continue;
			}
			int dx = pos.getX() - ox;
			int dy = pos.getY() - originY;
			int dz = pos.getZ() - oz;
			if (Math.abs(dx) <= maxSectionDist && Math.abs(dy) <= maxSectionDist && Math.abs(dz) <= maxSectionDist) {
				int mask = CubicSodiumExtraSectionTracker.computeSeedDirectionMask(dx, dy, dz);
				while (mask != 0) {
					int dir = Integer.numberOfTrailingZeros(mask);
					mask &= mask - 1;
					this.tryInitNode(queue, pos.getX(), pos.getY(), pos.getZ(), dir);
				}
			}
		}
	}
}
