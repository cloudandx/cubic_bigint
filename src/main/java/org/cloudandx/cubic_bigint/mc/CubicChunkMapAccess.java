package org.cloudandx.cubic_bigint.mc;

import java.util.List;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;

/** Duck interface for origin rebase hooks on ChunkMap. */
public interface CubicChunkMapAccess {
	void cubicBigInt$prepareOriginRebase();

	void cubicBigInt$clearNonPlayerTrackedEntities(List<ServerPlayer> players);

	void cubicBigInt$reattachPlayersAfterRebase(List<ServerPlayer> players);

	static CubicChunkMapAccess of(ChunkMap chunkMap) {
		return (CubicChunkMapAccess) chunkMap;
	}
}
