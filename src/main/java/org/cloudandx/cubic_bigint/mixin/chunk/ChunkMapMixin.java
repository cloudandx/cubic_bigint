package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkGenerationTask;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.mc.CubicChunkMapAccess;
import org.cloudandx.cubic_bigint.mc.CubicDistanceManagerAccess;
import org.cloudandx.cubic_bigint.mc.CubicIOWorkerAccess;
import org.cloudandx.cubic_bigint.mc.CubicSectionStorageAccess;
import org.cloudandx.cubic_bigint.mc.CubicThreadedLightAccess;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Flush, unload, and player reattach hooks on ChunkMap for origin rebases, plus step diagnostics. */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin extends SimpleRegionStorage implements CubicChunkMapAccess {
	@Unique
	private static final int REBASE_MAX_IN_FLIGHT_WRITES = 16;
	@Unique
	private static final long REBASE_SAVE_SYNC_TOTAL_BUDGET_NS = 1_500_000_000L;

	@Shadow
	@Final
	private Long2ObjectLinkedOpenHashMap<ChunkHolder> updatingChunkMap;

	@Shadow
	private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

	@Shadow
	@Final
	private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

	@Shadow
	@Final
	private List<ChunkGenerationTask> pendingGenerationTasks;

	@Shadow
	@Final
	private ServerLevel level;

	@Shadow
	@Final
	private ThreadedLevelLightEngine lightEngine;

	@Shadow
	@Final
	private TicketStorage ticketStorage;

	@Shadow
	@Final
	private PoiManager poiManager;

	@Shadow
	@Final
	private LongSet toDrop;

	@Shadow
	private boolean modified;

	@Shadow
	@Final
	private Long2ByteMap chunkTypeCache;

	@Shadow
	@Final
	private Long2LongMap nextChunkSaveTime;

	@Shadow
	@Final
	private LongSet chunksToEagerlySave;

	@Shadow
	@Final
	private Queue<Runnable> unloadQueue;

	@Shadow
	@Final
	private AtomicInteger activeChunkWrites;

	@Shadow
	public abstract DistanceManager getDistanceManager();

	@Shadow
	private boolean save(ChunkAccess chunk) {
		throw new AssertionError();
	}

	@Shadow
	protected abstract boolean promoteChunkMap();

	@Shadow
	private void updatePlayerStatus(ServerPlayer player, boolean added) {
		throw new AssertionError();
	}

	@Shadow
	protected abstract void removeEntity(Entity entity);

	@Shadow
	public abstract void forEachEntityTrackedBy(ServerPlayer player, Consumer<Entity> consumer);

	@Unique
	private static final ThreadLocal<Long> CUBIC_BIGINT_ACTIVE_STEP_ID = new ThreadLocal<>();

	private ChunkMapMixin() {
		super(null, null, null, false, null);
	}

	@Inject(method = "applyStep", at = @At("HEAD"))
	private void cubicBigInt$onApplyStepStart(
		GenerationChunkHolder chunkHolder,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> cache,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		BigOriginManager.pushWorldgenOrigin(BigOriginManager.getServerOrigin(this.level.dimension()));
		long opId = ChunkDiagnosticTracker.beginChunkStep(
			this.level.dimension(),
			chunkHolder.getPos(),
			step.targetStatus(),
			chunkHolder.getLatestChunk()
		);
		CUBIC_BIGINT_ACTIVE_STEP_ID.set(opId);
	}

	@Inject(
		method = "applyStep",
		at = @At(value = "NEW", target = "net/minecraft/ReportedException")
	)
	private void cubicBigInt$onApplyStepFailed(
		GenerationChunkHolder chunkHolder,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> cache,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		Long opId = CUBIC_BIGINT_ACTIVE_STEP_ID.get();
		CUBIC_BIGINT_ACTIVE_STEP_ID.remove();
		BigOriginManager.popWorldgenOrigin();
		if (opId != null) {
			ChunkDiagnosticTracker.endChunkStep(
				opId,
				chunkHolder.getLatestChunk(),
				new IllegalStateException("applyStep threw during " + step.targetStatus().getName() + " at " + chunkHolder.getPos())
			);
		}
	}

	@Inject(method = "applyStep", at = @At("RETURN"))
	private void cubicBigInt$onApplyStepReturn(
		GenerationChunkHolder chunkHolder,
		ChunkStep step,
		StaticCache2D<GenerationChunkHolder> cache,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		Long opId = CUBIC_BIGINT_ACTIVE_STEP_ID.get();
		CUBIC_BIGINT_ACTIVE_STEP_ID.remove();
		BigOriginManager.popWorldgenOrigin();
		if (opId == null) {
			return;
		}
		CompletableFuture<ChunkAccess> future = cir.getReturnValue();
		if (future != null) {
			long capturedId = opId;
			future.whenComplete((chunk, ex) -> ChunkDiagnosticTracker.endChunkStep(capturedId, chunk, ex));
		} else {
			ChunkDiagnosticTracker.endChunkStep(opId, null, null);
		}
	}

	@Override
	public void cubicBigInt$prepareOriginRebase() {
		ChunkMap self = (ChunkMap) (Object) this;
		List<ServerPlayer> currentPlayers = new ArrayList<>(this.level.players());
		for (ServerPlayer player : currentPlayers) {
			this.updatePlayerStatus(player, false);
		}
		this.ticketStorage.removeTicketIf((ticket, chunkPos) -> true, null);

		// Cancel pending generation under the old origin before saving.
		this.getDistanceManager().runAllUpdates(self);
		for (ChunkGenerationTask task : this.pendingGenerationTasks) {
			task.markForCancellation();
		}
		this.pendingGenerationTasks.clear();
		this.promoteChunkMap();

		// Deduplicate holders and throttle writes so IOWorker drains instead of piling up serialized NBT in heap.
		Long2ObjectLinkedOpenHashMap<ChunkHolder> holdersToDrain = new Long2ObjectLinkedOpenHashMap<>(
			this.visibleChunkMap.size() + this.updatingChunkMap.size() + this.pendingUnloads.size()
		);
		holdersToDrain.putAll(this.visibleChunkMap);
		holdersToDrain.putAll(this.updatingChunkMap);
		holdersToDrain.putAll(this.pendingUnloads);

		long syncDeadline = System.nanoTime() + REBASE_SAVE_SYNC_TOTAL_BUDGET_NS;
		int processed = 0;
		for (ChunkHolder holder : holdersToDrain.values()) {
			if ((processed & 15) == 0) {
				ChunkDiagnosticTracker.recordServerTickHeartbeat(Thread.currentThread());
			}
			processed++;

			LevelChunk levelChunk = cubicBigInt$extractLevelChunk(holder.getLatestChunk());
			if (levelChunk == null) {
				continue;
			}
			while (!holder.isReadyForSaving() && System.nanoTime() < syncDeadline) {
				if (!this.level.getChunkSource().pollTask()) {
					Thread.yield();
				}
			}
			holder.refreshAccessibility();
			levelChunk.setLoaded(false);
			if (levelChunk.isUnsaved()) {
				this.save(levelChunk);
				if (this.activeChunkWrites.get() >= REBASE_MAX_IN_FLIGHT_WRITES) {
					this.synchronize(false).join();
					ChunkDiagnosticTracker.recordServerTickHeartbeat(Thread.currentThread());
				}
			}
			this.level.unload(levelChunk);
		}
		holdersToDrain.clear();

		// Flush all pending writes for the old origin before switching coordinates.
		this.synchronize(true).join();
		// Drain deferred main-thread chunk tasks and clear any tickets re-added during save.
		for (int i = 0; i < 4096 && this.level.getChunkSource().pollTask(); i++) {
			// drain queued callbacks
		}
		this.ticketStorage.removeTicketIf((ticket, chunkPos) -> true, null);
		DistanceManager distanceManager = this.getDistanceManager();
		for (int i = 0; i < 8 && distanceManager.runAllUpdates(self); i++) {
			// converge distance trackers before clearing holders
		}
		CubicDistanceManagerAccess.of(distanceManager).cubicBigInt$resetForOriginRebase();
		CubicIOWorkerAccess.resetForOriginRebase(this);
		CubicSectionStorageAccess.flushAndClearForOriginRebase(this.poiManager);

		this.updatingChunkMap.clear();
		this.visibleChunkMap = new Long2ObjectLinkedOpenHashMap<>();
		this.pendingUnloads.clear();
		this.toDrop.clear();
		this.chunkTypeCache.clear();
		this.nextChunkSaveTime.clear();
		this.chunksToEagerlySave.clear();
		this.unloadQueue.clear();
		this.modified = false;

		CubicThreadedLightAccess.drainAndClearForOriginRebase(this.lightEngine);
		ChunkDiagnosticTracker.clearInFlightForDimension(this.level.dimension());
		ChunkDiagnosticTracker.recordServerTickHeartbeat(Thread.currentThread());
	}

	@Unique
	private static LevelChunk cubicBigInt$extractLevelChunk(ChunkAccess chunk) {
		if (chunk instanceof LevelChunk levelChunk) {
			return levelChunk;
		}
		if (chunk instanceof ImposterProtoChunk imposter) {
			return imposter.getWrapped();
		}
		return null;
	}

	@Override
	public void cubicBigInt$clearNonPlayerTrackedEntities(List<ServerPlayer> players) {
		Set<Entity> stray = new HashSet<>();
		for (ServerPlayer player : players) {
			this.forEachEntityTrackedBy(player, entity -> {
				if (!(entity instanceof Player)) {
					stray.add(entity);
				}
			});
		}
		for (Entity entity : stray) {
			this.removeEntity(entity);
		}
	}

	@Override
	public void cubicBigInt$reattachPlayersAfterRebase(List<ServerPlayer> players) {
		for (ServerPlayer player : players) {
			this.updatePlayerStatus(player, true);
		}
		this.getDistanceManager().runAllUpdates((ChunkMap) (Object) this);
		this.promoteChunkMap();
	}
}
