package org.cloudandx.cubic_bigint.mc;

import java.math.BigInteger;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.cloudandx.cubic_bigint.client.ClientCubeCache;
import org.jspecify.annotations.Nullable;

/** Duck interface for ClientCubeCache access and rebase clearing on ClientChunkCache. */
public interface CubicClientChunkCacheAccess {
	ClientCubeCache<BlockState, ResourceKey<Biome>> cubicBigInt$cubeCache();

	@Nullable LevelChunk cubicBigInt$getBigChunk(BigInteger chunkX, BigInteger chunkZ);

	void cubicBigInt$clearForOriginRebase();

	static CubicClientChunkCacheAccess of(ClientChunkCache cache) {
		return (CubicClientChunkCacheAccess) cache;
	}
}
