package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.BitSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.util.Unit;
import net.minecraft.util.thread.PriorityConsecutiveExecutor;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.mc.CubicIOWorkerAccess;
import org.cloudandx.cubic_bigint.mc.CubicRegionFileStorageAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Clears the blender region cache and closes cached RegionFileStorage handles on origin rebase. */
@Mixin(IOWorker.class)
public abstract class IOWorkerMixin implements CubicIOWorkerAccess {
	@Shadow
	@Final
	private AtomicBoolean shutdownRequested;

	@Shadow
	@Final
	private PriorityConsecutiveExecutor consecutiveExecutor;

	@Shadow
	@Final
	private RegionFileStorage storage;

	@Shadow
	@Final
	private Long2ObjectLinkedOpenHashMap<CompletableFuture<BitSet>> regionCacheForBlender;

	@Override
	public void cubicBigInt$clearBlenderCache() {
		synchronized (this.regionCacheForBlender) {
			this.regionCacheForBlender.clear();
		}
	}

	@Override
	public void cubicBigInt$resetForOriginRebase() {
		this.cubicBigInt$clearBlenderCache();
		if (this.shutdownRequested.get()) {
			return;
		}
		this.consecutiveExecutor.<Unit>scheduleWithResult(0, future -> {
			try {
				if (!this.shutdownRequested.get()) {
					CubicRegionFileStorageAccess.closeAndClearCaches(this.storage);
				}
				future.complete(Unit.INSTANCE);
			} catch (Exception ex) {
				CubicBigInt.LOGGER.warn("Failed closing cached region handles during origin rebase", ex);
				future.complete(Unit.INSTANCE);
			}
		}).join();
	}
}
