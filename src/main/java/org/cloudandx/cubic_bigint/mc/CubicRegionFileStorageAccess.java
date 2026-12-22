package org.cloudandx.cubic_bigint.mc;

import java.io.IOException;

import net.minecraft.world.level.chunk.storage.RegionFileStorage;

/** Duck interface for flushing and closing cached region files on RegionFileStorage during an origin rebase. */
public interface CubicRegionFileStorageAccess {
	void cubicBigInt$closeAndClearCaches() throws IOException;

	static void closeAndClearCaches(RegionFileStorage storage) throws IOException {
		if ((Object) storage instanceof CubicRegionFileStorageAccess access) {
			access.cubicBigInt$closeAndClearCaches();
		}
	}
}
