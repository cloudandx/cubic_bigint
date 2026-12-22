package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.jspecify.annotations.Nullable;

/** Duck interface for accessing CubicLevelLightEngine on LevelLightEngine. */
public interface CubicLevelLightAccess {
	@Nullable CubicLevelLightEngine cubicBigInt$cubicLightEngine();

	static @Nullable CubicLevelLightEngine of(@Nullable LevelLightEngine engine) {
		if (engine == null) {
			return null;
		}
		return ((CubicLevelLightAccess) engine).cubicBigInt$cubicLightEngine();
	}
}
