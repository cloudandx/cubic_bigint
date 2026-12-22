package org.cloudandx.cubic_bigint.mc;

import net.minecraft.world.level.levelgen.structure.StructureCheck;

/** Duck interface for clearing StructureCheck caches on origin rebase. */
public interface CubicStructureCheckAccess {
	void cubicBigInt$clearForOriginRebase();

	static void clearForOriginRebase(StructureCheck check) {
		if (check instanceof CubicStructureCheckAccess access) {
			access.cubicBigInt$clearForOriginRebase();
		}
	}
}
