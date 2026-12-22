package org.cloudandx.cubic_bigint.mixin.entity;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.cloudandx.cubic_bigint.mc.CubicEntityStorageAccess;
import org.cloudandx.cubic_bigint.mc.CubicIOWorkerAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Clears EntityStorage empty-chunk and region caches on origin rebase. */
@Mixin(EntityStorage.class)
public abstract class EntityStorageMixin implements CubicEntityStorageAccess {
	@Shadow
	@Final
	private SimpleRegionStorage simpleRegionStorage;

	@Shadow
	@Final
	private LongSet emptyChunks;

	@Override
	public void cubicBigInt$clearCacheForOriginRebase() {
		this.emptyChunks.clear();
		CubicIOWorkerAccess.resetForOriginRebase(this.simpleRegionStorage);
	}
}
