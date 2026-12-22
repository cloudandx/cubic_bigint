package org.cloudandx.cubic_bigint.mc;

import java.util.List;

import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import org.jspecify.annotations.Nullable;

/** Duck interface for extra out-of-range vertical sections on SerializableChunkData. */
public interface CubicSerializableChunkAccess {
	record ExtraSectionEntry(
		int sectionY,
		LevelChunkSection section,
		byte @Nullable [] skyLight,
		byte @Nullable [] blockLight
	) {
	}

	List<ExtraSectionEntry> cubicBigInt$getExtraSections();

	void cubicBigInt$setExtraSections(List<ExtraSectionEntry> sections);

	static CubicSerializableChunkAccess of(SerializableChunkData data) {
		return (CubicSerializableChunkAccess) (Object) data;
	}
}
