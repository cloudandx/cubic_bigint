package org.cloudandx.cubic_bigint.mixin.compat.sodium;

import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clones sparse vertical sections outside the vanilla section array in Sodium's chunk section cache. */
@Mixin(value = ClonedChunkSectionCache.class, remap = false)
public abstract class ClonedChunkSectionCacheMixin {
	@Shadow
	@Final
	private Level level;

	@Inject(
		method = "clone(III)Lnet/caffeinemc/mods/sodium/client/world/cloned/ClonedChunkSection;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$cloneExtraSection(int x, int y, int z, CallbackInfoReturnable<ClonedChunkSection> cir) {
		int sectionIndex = this.level.getSectionIndexFromSectionY(y);
		if (sectionIndex >= 0 && sectionIndex < this.level.getSectionsCount()) {
			return;
		}
		LevelChunk chunk = this.level.getChunk(x, z);
		if (chunk == null) {
			throw new RuntimeException("Chunk is null for section " + SectionPos.of(x, y, z));
		}
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
		cir.setReturnValue(new ClonedChunkSection(this.level, chunk, section, SectionPos.of(x, y, z)));
	}
}
