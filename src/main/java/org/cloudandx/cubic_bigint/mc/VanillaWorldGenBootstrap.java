package org.cloudandx.cubic_bigint.mc;

import java.util.List;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenBridge;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenEntrypoint;
import org.cloudandx.cubic_bigint.api.worldgen.FallbackCubicWorldGenerator;

/** Initializes CubicWorldGenBridge with the fallback generator and loads CubicWorldGenEntrypoint implementations. */
public final class VanillaWorldGenBootstrap {
	private static volatile boolean bootstrapped;

	private VanillaWorldGenBootstrap() {
	}

	public static synchronized CubicWorldGenBridge<BlockState, ResourceKey<Biome>> bootstrap() {
		CubicWorldGenBridge<BlockState, ResourceKey<Biome>> bridge = CubicWorldGenBridge.initializeVanilla(
			FallbackCubicWorldGenerator.DEFAULT_ID,
			ctx -> new FallbackCubicWorldGenerator<>(
				Blocks.AIR.defaultBlockState(),
				Blocks.GRASS_BLOCK.defaultBlockState(),
				Blocks.DIRT.defaultBlockState(),
				Blocks.STONE.defaultBlockState(),
				Blocks.DEEPSLATE.defaultBlockState(),
				Biomes.PLAINS
			)
		);

		if (!bootstrapped) {
			bootstrapped = true;
			List<CubicWorldGenEntrypoint> entrypoints = FabricLoader.getInstance().getEntrypoints(
				CubicWorldGenEntrypoint.ENTRYPOINT_KEY,
				CubicWorldGenEntrypoint.class
			);
			for (CubicWorldGenEntrypoint entrypoint : entrypoints) {
				entrypoint.registerWorldGen(bridge);
			}
			CubicBigInt.LOGGER.info(
				"CubicWorldGenBridge initialized with {} external entrypoint(s); active default generator: {}",
				entrypoints.size(),
				bridge.activeDefaultId()
			);
		}
		return bridge;
	}
}
