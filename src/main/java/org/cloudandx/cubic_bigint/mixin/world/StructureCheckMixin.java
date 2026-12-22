package org.cloudandx.cubic_bigint.mixin.world;

import java.util.Map;

import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import org.cloudandx.cubic_bigint.mc.CubicStructureCheckAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Clears StructureCheck's chunk-keyed caches during an origin rebase. */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin implements CubicStructureCheckAccess {
	@Shadow
	@Final
	private Long2ObjectMap<Object2IntMap<Structure>> loadedChunks;

	@Shadow
	@Final
	private Map<Structure, Long2BooleanMap> featureChecks;

	@Shadow
	@Final
	private LongSet chunksWithoutStartsInStorage;

	@Override
	public void cubicBigInt$clearForOriginRebase() {
		this.loadedChunks.clear();
		this.featureChecks.clear();
		this.chunksWithoutStartsInStorage.clear();
	}
}
