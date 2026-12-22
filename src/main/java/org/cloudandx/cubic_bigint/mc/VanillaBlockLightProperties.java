package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.light.BlockLightProperties;

/** Adapts Minecraft BlockState light emission and dampening to BlockLightProperties. */
public final class VanillaBlockLightProperties implements BlockLightProperties<BlockState> {
	public static final VanillaBlockLightProperties INSTANCE = new VanillaBlockLightProperties();

	private VanillaBlockLightProperties() {
	}

	@Override
	public int emission(BlockState state) {
		Objects.requireNonNull(state, "state");
		return state.getLightEmission();
	}

	@Override
	public int opacity(BlockState state) {
		Objects.requireNonNull(state, "state");
		return state.getLightDampening();
	}

	@Override
	public boolean blocksDirectSkyLight(BlockState state) {
		Objects.requireNonNull(state, "state");
		return !state.propagatesSkylightDown() || state.getLightDampening() > 0;
	}
}
