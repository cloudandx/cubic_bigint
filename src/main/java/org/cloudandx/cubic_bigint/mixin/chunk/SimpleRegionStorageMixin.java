package org.cloudandx.cubic_bigint.mixin.chunk;

import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.cloudandx.cubic_bigint.mc.CubicIOWorkerAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Forwards origin-rebase cache resets from SimpleRegionStorage to its IOWorker. */
@Mixin(SimpleRegionStorage.class)
public abstract class SimpleRegionStorageMixin implements CubicIOWorkerAccess {
	@Shadow
	@Final
	private IOWorker worker;

	@Override
	public void cubicBigInt$clearBlenderCache() {
		CubicIOWorkerAccess.clearBlenderCache(this.worker);
	}

	@Override
	public void cubicBigInt$resetForOriginRebase() {
		CubicIOWorkerAccess.resetForOriginRebase(this.worker);
	}
}
