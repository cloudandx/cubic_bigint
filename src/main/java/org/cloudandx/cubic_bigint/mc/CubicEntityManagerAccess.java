package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.entity.PersistentEntitySectionManager;

/** Duck interface for unloading non-player entities on PersistentEntitySectionManager during an origin rebase. */
public interface CubicEntityManagerAccess {
	void cubicBigInt$unloadForOriginRebase();

	static CubicEntityManagerAccess of(PersistentEntitySectionManager<?> manager) {
		return (CubicEntityManagerAccess) manager;
	}
}
