package org.cloudandx.cubic_bigint.mixin.compat.sodium;

import java.util.List;

import net.caffeinemc.mods.sodium.client.services.PlatformLevelRenderHooks;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prepares Sodium LevelSlice snapshots for sparse vertical sections outside the vanilla section array. */
@Mixin(value = LevelSlice.class, remap = false)
public abstract class LevelSliceMixin {
	@Shadow
	@Final
	private static int NEIGHBOR_CHUNK_RADIUS;

	@Shadow
	@Final
	private static int SECTION_ARRAY_SIZE;

	@Inject(
		method = "prepare(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/SectionPos;Lnet/caffeinemc/mods/sodium/client/world/cloned/ClonedChunkSectionCache;)Lnet/caffeinemc/mods/sodium/client/world/cloned/ChunkRenderContext;",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$prepareExtraSection(
		Level level,
		SectionPos sectionPos,
		ClonedChunkSectionCache sectionCache,
		CallbackInfoReturnable<ChunkRenderContext> cir
	) {
		int sectionIndex = level.getSectionIndexFromSectionY(sectionPos.getY());
		if (sectionIndex >= 0 && sectionIndex < level.getSectionsCount()) {
			return;
		}
		LevelChunk chunk = level.getChunk(sectionPos.getX(), sectionPos.getZ());
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
		if (section == null || section.hasOnlyAir()) {
			cir.setReturnValue(null);
			return;
		}
		BoundingBox volume = new BoundingBox(
			sectionPos.minBlockX() - 2,
			sectionPos.minBlockY() - 2,
			sectionPos.minBlockZ() - 2,
			sectionPos.maxBlockX() + 2,
			sectionPos.maxBlockY() + 2,
			sectionPos.maxBlockZ() + 2
		);
		int minX = sectionPos.getX() - NEIGHBOR_CHUNK_RADIUS;
		int minY = sectionPos.getY() - NEIGHBOR_CHUNK_RADIUS;
		int minZ = sectionPos.getZ() - NEIGHBOR_CHUNK_RADIUS;
		int maxX = sectionPos.getX() + NEIGHBOR_CHUNK_RADIUS;
		int maxY = sectionPos.getY() + NEIGHBOR_CHUNK_RADIUS;
		int maxZ = sectionPos.getZ() + NEIGHBOR_CHUNK_RADIUS;

		ClonedChunkSection[] sections = new ClonedChunkSection[SECTION_ARRAY_SIZE];
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				for (int y = minY; y <= maxY; y++) {
					sections[LevelSlice.getLocalSectionIndex(x - minX, y - minY, z - minZ)] = sectionCache.acquire(x, y, z);
				}
			}
		}
		List<?> renderers = PlatformLevelRenderHooks.getInstance()
			.retrieveChunkMeshAppenders(level, sectionPos.origin());
		cir.setReturnValue(new ChunkRenderContext(sectionPos, sections, volume, renderers));
	}
}
