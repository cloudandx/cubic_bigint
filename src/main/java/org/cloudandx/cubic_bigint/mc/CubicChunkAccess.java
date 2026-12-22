package org.cloudandx.cubic_bigint.mc;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jspecify.annotations.Nullable;

/** Duck interface for sparse extra vertical sections and post-processing lists on ChunkAccess. */
public interface CubicChunkAccess {
	@Nullable LevelChunkSection cubicBigInt$getSectionOrNull(int sectionIndex);

	LevelChunkSection cubicBigInt$getOrCreateSection(int sectionIndex);

	void cubicBigInt$putExtraSection(int sectionIndex, LevelChunkSection section);

	void cubicBigInt$clearExtraSections();

	Int2ObjectMap<LevelChunkSection> cubicBigInt$extraSectionsView();

	ShortList cubicBigInt$getOrCreateExtraPostProcessing(int sectionIndex);

	static CubicChunkAccess of(ChunkAccess chunk) {
		return (CubicChunkAccess) chunk;
	}
}
