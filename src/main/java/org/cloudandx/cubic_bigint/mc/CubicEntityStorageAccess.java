package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.entity.EntityPersistentStorage;

/** Duck interface for clearing EntityStorage caches on origin rebase. */
public interface CubicEntityStorageAccess {
	void cubicBigInt$clearCacheForOriginRebase();

	static void clearCacheForOriginRebase(EntityPersistentStorage<?> storage) {
		if (storage instanceof CubicEntityStorageAccess access) {
			access.cubicBigInt$clearCacheForOriginRebase();
		}
	}
}
