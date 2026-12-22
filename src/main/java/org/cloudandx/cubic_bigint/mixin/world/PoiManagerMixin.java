package org.cloudandx.cubic_bigint.mixin.world;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import org.cloudandx.cubic_bigint.mc.CubicSectionStorageAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Resets PoiManager's loaded chunk set and village distance tracker after an origin rebase clears sections. */
@Mixin(PoiManager.class)
public abstract class PoiManagerMixin implements CubicSectionStorageAccess.PostClearHook {
	@Shadow
	@Final
	private LongSet loadedChunks;

	@Shadow
	protected abstract void onSectionLoad(PoiSection poiSection, long sectionPos);

	@Shadow
	public abstract int sectionsToVillage(SectionPos sectionPos);

	@Override
	public void cubicBigInt$onSectionsClearedForOriginRebase(long[] clearedSectionKeys) {
		this.loadedChunks.clear();
		for (long sectionKey : clearedSectionKeys) {
			this.onSectionLoad(null, sectionKey);
		}
		if (clearedSectionKeys.length > 0) {
			this.sectionsToVillage(SectionPos.of(0, 0, 0));
		}
	}
}
