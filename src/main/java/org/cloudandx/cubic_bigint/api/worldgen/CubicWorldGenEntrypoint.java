package org.cloudandx.cubic_bigint.api.worldgen;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Fabric entrypoint for worldgen addons, declared under "cubic_bigint:worldgen" in fabric.mod.json.
 */
@FunctionalInterface
public interface CubicWorldGenEntrypoint {
	String ENTRYPOINT_KEY = "cubic_bigint:worldgen";

	/**
	 * Registers cube generators and noise configs with the bridge.
	 */
	void registerWorldGen(CubicWorldGenBridge<BlockState, ResourceKey<Biome>> bridge);
}
