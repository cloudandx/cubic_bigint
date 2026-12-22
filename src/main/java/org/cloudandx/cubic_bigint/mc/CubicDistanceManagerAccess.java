package org.cloudandx.cubic_bigint.mc;

import net.minecraft.server.level.DistanceManager;

/** Duck interface for DistanceManager rebase and loading-ticket hooks. */
public interface CubicDistanceManagerAccess {
	void cubicBigInt$resetForOriginRebase();

	/** Schedules a chunk-holder update for chunkKey if missing, releasing, or coarser than ticketLevel. */
	void cubicBigInt$ensureLoadingHolderScheduled(long chunkKey, int ticketLevel);

	static CubicDistanceManagerAccess of(DistanceManager distanceManager) {
		return (CubicDistanceManagerAccess) (Object) distanceManager;
	}
}
