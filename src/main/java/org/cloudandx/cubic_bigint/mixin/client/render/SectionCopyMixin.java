package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Loads sparse vertical sections outside vanilla height bounds into SectionCopy for chunk meshing. */
@Mixin(SectionCopy.class)
public abstract class SectionCopyMixin {
	@Shadow
	@Final
	@Mutable
	private @Nullable PalettedContainer<BlockState> section;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$loadExtraSectionCopy(LevelChunk levelChunk, int sectionIndex, CallbackInfo ci) {
		if (this.section != null || levelChunk instanceof EmptyLevelChunk) {
			return;
		}
		LevelChunkSection[] vanillaSections = levelChunk.getSections();
		if (sectionIndex >= 0 && sectionIndex < vanillaSections.length) {
			return;
		}
		LevelChunkSection extra = CubicChunkAccess.of(levelChunk).cubicBigInt$getSectionOrNull(sectionIndex);
		if (extra != null && !extra.hasOnlyAir()) {
			this.section = extra.getStates().copy();
		}
	}
}
