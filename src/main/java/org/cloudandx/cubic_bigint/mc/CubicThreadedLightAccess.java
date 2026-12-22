package org.cloudandx.cubic_bigint.mc;

import net.minecraft.server.level.ThreadedLevelLightEngine;

/** Duck interface for draining lighting tasks and resetting cubic light state on ThreadedLevelLightEngine. */
public interface CubicThreadedLightAccess {
	void cubicBigInt$drainAndClearForOriginRebase();

	static void drainAndClearForOriginRebase(ThreadedLevelLightEngine engine) {
		if ((Object) engine instanceof CubicThreadedLightAccess access) {
			access.cubicBigInt$drainAndClearForOriginRebase();
		}
	}
}
