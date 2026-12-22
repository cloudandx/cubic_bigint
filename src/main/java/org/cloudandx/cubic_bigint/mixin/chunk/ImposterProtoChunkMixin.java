package org.cloudandx.cubic_bigint.mixin.chunk;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Delegates extra vertical section access on ImposterProtoChunk to its wrapped LevelChunk. */
@Mixin(ImposterProtoChunk.class)
public abstract class ImposterProtoChunkMixin implements CubicChunkAccess {
	@Shadow
	@Final
	private LevelChunk wrapped;

	@Inject(method = "getSection", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$delegateGetSection(int sectionIndex, CallbackInfoReturnable<LevelChunkSection> cir) {
		cir.setReturnValue(this.wrapped.getSection(sectionIndex));
	}

	@Override
	public @Nullable LevelChunkSection cubicBigInt$getSectionOrNull(int sectionIndex) {
		return CubicChunkAccess.of(this.wrapped).cubicBigInt$getSectionOrNull(sectionIndex);
	}

	@Override
	public LevelChunkSection cubicBigInt$getOrCreateSection(int sectionIndex) {
		return CubicChunkAccess.of(this.wrapped).cubicBigInt$getOrCreateSection(sectionIndex);
	}

	@Override
	public void cubicBigInt$putExtraSection(int sectionIndex, LevelChunkSection section) {
		CubicChunkAccess.of(this.wrapped).cubicBigInt$putExtraSection(sectionIndex, section);
	}

	@Override
	public void cubicBigInt$clearExtraSections() {
		CubicChunkAccess.of(this.wrapped).cubicBigInt$clearExtraSections();
	}

	@Override
	public Int2ObjectMap<LevelChunkSection> cubicBigInt$extraSectionsView() {
		return CubicChunkAccess.of(this.wrapped).cubicBigInt$extraSectionsView();
	}

	@Override
	public ShortList cubicBigInt$getOrCreateExtraPostProcessing(int sectionIndex) {
		return CubicChunkAccess.of(this.wrapped).cubicBigInt$getOrCreateExtraPostProcessing(sectionIndex);
	}
}
