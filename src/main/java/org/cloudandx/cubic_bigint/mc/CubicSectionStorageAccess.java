package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.chunk.storage.SectionStorage;

/** Duck interface for flushing and clearing SectionStorage caches on origin rebase. */
public interface CubicSectionStorageAccess {
	void cubicBigInt$flushAndClearForOriginRebase();

	/** Optional callback for SectionStorage subclasses (e.g. PoiManager) to clear secondary trackers after rebase. */
	interface PostClearHook {
		void cubicBigInt$onSectionsClearedForOriginRebase(long[] clearedSectionKeys);
	}

	static void flushAndClearForOriginRebase(SectionStorage<?, ?> storage) {
		if (storage instanceof CubicSectionStorageAccess access) {
			access.cubicBigInt$flushAndClearForOriginRebase();
		}
	}
}
