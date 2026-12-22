package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.Optional;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.cloudandx.cubic_bigint.mc.CubicIOWorkerAccess;
import org.cloudandx.cubic_bigint.mc.CubicSectionStorageAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes vertical range checks in SectionStorage and flushes/clears cached sections on origin rebase. */
@Mixin(SectionStorage.class)
public abstract class SectionStorageMixin<R, P> implements CubicSectionStorageAccess {
	@Shadow
	@Final
	private SimpleRegionStorage simpleRegionStorage;

	@Shadow
	@Final
	private Long2ObjectMap<Optional<R>> storage;

	@Shadow
	@Final
	private LongLinkedOpenHashSet dirtyChunks;

	@Shadow
	@Final
	private LongSet loadedChunks;

	@Shadow
	@Final
	private Long2ObjectMap<?> pendingLoads;

	@Shadow
	@Final
	private Object loadLock;

	@Shadow
	public abstract void flushAll();

	@Inject(method = "outsideStoredRange", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$allowAllVerticalSections(long sectionPos, CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}

	@Override
	public void cubicBigInt$flushAndClearForOriginRebase() {
		this.flushAll();
		this.simpleRegionStorage.synchronize(true).join();

		long[] clearedSections = this.storage.keySet().toLongArray();
		this.storage.clear();
		this.dirtyChunks.clear();
		this.loadedChunks.clear();
		synchronized (this.loadLock) {
			this.pendingLoads.clear();
		}
		CubicIOWorkerAccess.resetForOriginRebase(this.simpleRegionStorage);

		if ((Object) this instanceof CubicSectionStorageAccess.PostClearHook hook) {
			hook.cubicBigInt$onSectionsClearedForOriginRebase(clearedSections);
		}
	}
}
