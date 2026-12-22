package org.cloudandx.cubic_bigint.mc;

import java.io.IOException;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;

/** Duck interface for accessing CubicWorldManager on ServerChunkCache. */
public interface CubicServerChunkCacheAccess {
	CubicWorldManager<BlockState, ResourceKey<Biome>> cubicBigInt$worldManager();

	CubeData<BlockState, ResourceKey<Biome>> cubicBigInt$getOrLoadCube(CubePos pos) throws IOException;

	void cubicBigInt$clearCache();

	static CubicServerChunkCacheAccess of(ServerChunkCache cache) {
		return (CubicServerChunkCacheAccess) cache;
	}
}
