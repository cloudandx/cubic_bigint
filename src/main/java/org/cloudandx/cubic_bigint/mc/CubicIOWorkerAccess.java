package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;

/** Duck interface for cache reset hooks on IOWorker and SimpleRegionStorage. */
public interface CubicIOWorkerAccess {
	void cubicBigInt$clearBlenderCache();

	default void cubicBigInt$resetForOriginRebase() {
		this.cubicBigInt$clearBlenderCache();
	}

	static void clearBlenderCache(Object storageOrWorker) {
		if (storageOrWorker instanceof CubicIOWorkerAccess access) {
			access.cubicBigInt$clearBlenderCache();
		}
	}

	static void resetForOriginRebase(Object storageOrWorker) {
		if (storageOrWorker instanceof CubicIOWorkerAccess access) {
			access.cubicBigInt$resetForOriginRebase();
		}
	}
}
