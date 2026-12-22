package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.Set;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.LoadingChunkTracker;
import net.minecraft.server.level.SimulationChunkTracker;
import net.minecraft.world.level.TicketStorage;
import org.cloudandx.cubic_bigint.mc.CubicDistanceManagerAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Resets distance trackers on origin rebase and guards missing chunk holders during ticket release. */
@Mixin(DistanceManager.class)
public abstract class DistanceManagerMixin implements CubicDistanceManagerAccess {
	@Shadow
	@Final
	private LoadingChunkTracker loadingChunkTracker;

	@Shadow
	@Final
	private SimulationChunkTracker simulationChunkTracker;

	@Shadow
	@Final
	private TicketStorage ticketStorage;

	@Shadow
	@Final
	protected Set<ChunkHolder> chunksToUpdateFutures;

	@Shadow
	@Final
	private LongSet ticketsToRelease;

	@Shadow
	protected abstract boolean isChunkToRemove(long node);

	@Shadow
	protected abstract @Nullable ChunkHolder getChunk(long node);

	@Override
	public void cubicBigInt$resetForOriginRebase() {
		this.chunksToUpdateFutures.clear();
		this.ticketsToRelease.clear();
		this.loadingChunkTracker.removeIf(node -> true);
		this.simulationChunkTracker.removeIf(node -> true);
	}

	@Override
	public void cubicBigInt$ensureLoadingHolderScheduled(long chunkKey, int ticketLevel) {
		if (!ChunkLevel.isLoaded(ticketLevel)) {
			return;
		}
		ChunkHolder holder = this.getChunk(chunkKey);
		if (holder == null || this.isChunkToRemove(chunkKey) || holder.getTicketLevel() > ticketLevel) {
			this.loadingChunkTracker.update(chunkKey, ticketLevel, true);
		}
	}

	@Inject(method = "releaseTickets", at = @At("HEAD"))
	private void cubicBigInt$guardMissingHoldersBeforeRelease(ChunkMap scheduler, CallbackInfo ci) {
		if (this.ticketsToRelease.isEmpty()) {
			return;
		}
		LongIterator iterator = this.ticketsToRelease.iterator();
		while (iterator.hasNext()) {
			long pos = iterator.nextLong();
			if (this.getChunk(pos) == null) {
				int level = this.ticketStorage.getTicketLevelAt(pos, false);
				if (ChunkLevel.isLoaded(level)) {
					this.loadingChunkTracker.update(pos, level, true);
				}
				iterator.remove();
			}
		}
	}
}
