package org.cloudandx.cubic_bigint;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.cloudandx.cubic_bigint.command.CubicCommands;
import org.cloudandx.cubic_bigint.diagnostic.CubicWatchdog;
import org.cloudandx.cubic_bigint.mc.VanillaWorldGenBootstrap;
import org.cloudandx.cubic_bigint.network.CubicNetworking;
import org.cloudandx.cubic_bigint.worldgen.CubicWorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main Fabric mod entrypoint for Cubic BigInt.
 */
public class CubicBigInt implements ModInitializer {
	public static final String MOD_ID = "cubic_bigint";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		VanillaWorldGenBootstrap.bootstrap();
		CubicWorldPresets.register();
		CubicNetworking.registerCommon();
		CubicCommands.register();
		CubicWatchdog.startIfNeeded();
		LOGGER.info("Cubic BigInt initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
