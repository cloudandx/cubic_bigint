package org.cloudandx.cubic_bigint.mixin.chunk;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.blending.BlendingData;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds sparse vertical section storage and post-processing lists beyond vanilla's sections array. */
@Mixin(ChunkAccess.class)
public abstract class ChunkAccessMixin implements CubicChunkAccess, LevelHeightAccessor {
	@Shadow
	@Final
	protected LevelChunkSection[] sections;

	@Unique
	private PalettedContainerFactory cubicBigInt$containerFactory;

	@Unique
	private final Int2ObjectMap<LevelChunkSection> cubicBigInt$extraSections = new Int2ObjectOpenHashMap<>();

	@Unique
	private final Int2ObjectMap<ShortList> cubicBigInt$extraPostProcessing = new Int2ObjectOpenHashMap<>();

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$captureContainerFactory(
		ChunkPos chunkPos,
		UpgradeData upgradeData,
		LevelHeightAccessor levelHeightAccessor,
		PalettedContainerFactory containerFactory,
		long inhabitedTime,
		LevelChunkSection @Nullable [] sections,
		@Nullable BlendingData blendingData,
		CallbackInfo ci
	) {
		this.cubicBigInt$containerFactory = containerFactory;
	}

	@Override
	public @Nullable LevelChunkSection cubicBigInt$getSectionOrNull(int sectionIndex) {
		if (sectionIndex >= 0 && sectionIndex < this.sections.length) {
			return this.sections[sectionIndex];
		}
		return this.cubicBigInt$extraSections.get(sectionIndex);
	}

	@Override
	public LevelChunkSection cubicBigInt$getOrCreateSection(int sectionIndex) {
		if (sectionIndex >= 0 && sectionIndex < this.sections.length) {
			return this.sections[sectionIndex];
		}
		LevelChunkSection existing = this.cubicBigInt$extraSections.get(sectionIndex);
		if (existing != null) {
			return existing;
		}
		LevelChunkSection created = new LevelChunkSection(this.cubicBigInt$containerFactory);
		this.cubicBigInt$extraSections.put(sectionIndex, created);
		return created;
	}

	@Override
	public void cubicBigInt$putExtraSection(int sectionIndex, LevelChunkSection section) {
		if (sectionIndex >= 0 && sectionIndex < this.sections.length) {
			this.sections[sectionIndex] = section;
		} else {
			this.cubicBigInt$extraSections.put(sectionIndex, section);
		}
	}

	@Override
	public void cubicBigInt$clearExtraSections() {
		this.cubicBigInt$extraSections.clear();
	}

	@Override
	public Int2ObjectMap<LevelChunkSection> cubicBigInt$extraSectionsView() {
		return Int2ObjectMaps.unmodifiable(this.cubicBigInt$extraSections);
	}

	@Override
	public ShortList cubicBigInt$getOrCreateExtraPostProcessing(int sectionIndex) {
		return this.cubicBigInt$extraPostProcessing.computeIfAbsent(sectionIndex, k -> new ShortArrayList());
	}

	@Inject(method = "getSection", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getUnboundedSection(int sectionIndex, CallbackInfoReturnable<LevelChunkSection> cir) {
		if (sectionIndex < 0 || sectionIndex >= this.sections.length) {
			cir.setReturnValue(this.cubicBigInt$getOrCreateSection(sectionIndex));
		}
	}

	@Inject(method = "getHighestFilledSectionIndex", at = @At("RETURN"), cancellable = true)
	private void cubicBigInt$includeExtraFilledSections(CallbackInfoReturnable<Integer> cir) {
		if (this.cubicBigInt$extraSections.isEmpty()) {
			return;
		}
		int highest = cir.getReturnValue();
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : this.cubicBigInt$extraSections.int2ObjectEntrySet()) {
			int idx = entry.getIntKey();
			if (idx > highest && !entry.getValue().hasOnlyAir()) {
				highest = idx;
			}
		}
		cir.setReturnValue(highest);
	}

	@Inject(method = "isYSpaceEmpty", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$checkUnboundedYSpaceEmpty(int yStartInclusive, int yEndInclusive, CallbackInfoReturnable<Boolean> cir) {
		if (yStartInclusive >= this.getMinY() && yEndInclusive <= this.getMaxY()) {
			return;
		}
		if (yStartInclusive > yEndInclusive) {
			cir.setReturnValue(true);
			return;
		}
		int minSecY = SectionPos.blockToSectionCoord(yStartInclusive);
		int maxSecY = SectionPos.blockToSectionCoord(yEndInclusive);
		for (int secY = minSecY; secY <= maxSecY; secY++) {
			LevelChunkSection section = this.cubicBigInt$getSectionOrNull(this.getSectionIndexFromSectionY(secY));
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(false);
				return;
			}
		}
		cir.setReturnValue(true);
	}
}
