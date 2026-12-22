package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.mc.CubicSerializableChunkAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Saves and restores extra vertical sections and their light data in SerializableChunkData. */
@Mixin(SerializableChunkData.class)
public abstract class SerializableChunkDataMixin implements CubicSerializableChunkAccess {
	@Unique
	private static final String EXTRA_SECTIONS_TAG = "cubic_bigint_extra_sections";

	@Shadow
	@Final
	private PalettedContainerFactory containerFactory;

	@Unique
	private @Nullable List<ExtraSectionEntry> cubicBigInt$extraSections;

	@Override
	public List<ExtraSectionEntry> cubicBigInt$getExtraSections() {
		return this.cubicBigInt$extraSections != null ? this.cubicBigInt$extraSections : List.of();
	}

	@Override
	public void cubicBigInt$setExtraSections(List<ExtraSectionEntry> sections) {
		this.cubicBigInt$extraSections = sections == null ? List.of() : sections;
	}

	@Inject(method = "copyOf", at = @At("RETURN"))
	private static void cubicBigInt$copyExtraSections(
		ServerLevel level,
		ChunkAccess chunk,
		CallbackInfoReturnable<SerializableChunkData> cir
	) {
		SerializableChunkData data = cir.getReturnValue();
		if (data == null) {
			return;
		}
		Int2ObjectMap<LevelChunkSection> extraMap = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		if (extraMap.isEmpty()) {
			return;
		}
		LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
		ChunkPos chunkPos = chunk.getPos();
		List<ExtraSectionEntry> copied = new ArrayList<>();
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extraMap.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				int sectionY = chunk.getSectionYFromSectionIndex(entry.getIntKey());
				SectionPos secPos = SectionPos.of(chunkPos, sectionY);
				DataLayer skyLayer = lightEngine.getLayerListener(LightLayer.SKY).getDataLayerData(secPos);
				DataLayer blockLayer = lightEngine.getLayerListener(LightLayer.BLOCK).getDataLayerData(secPos);
				byte[] skyBytes = skyLayer != null && !skyLayer.isEmpty() ? skyLayer.copy().getData() : null;
				byte[] blockBytes = blockLayer != null && !blockLayer.isEmpty() ? blockLayer.copy().getData() : null;
				copied.add(new ExtraSectionEntry(sectionY, section.copy(), skyBytes, blockBytes));
			}
		}
		if (!copied.isEmpty()) {
			CubicSerializableChunkAccess.of(data).cubicBigInt$setExtraSections(copied);
		}
	}

	@Inject(method = "write", at = @At("RETURN"))
	private void cubicBigInt$writeExtraSections(CallbackInfoReturnable<CompoundTag> cir) {
		if (this.cubicBigInt$extraSections == null || this.cubicBigInt$extraSections.isEmpty()) {
			return;
		}
		CompoundTag root = cir.getReturnValue();
		Codec<PalettedContainer<BlockState>> blockCodec = this.containerFactory.blockStatesContainerCodec();
		Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec = this.containerFactory.biomeContainerCodec();

		ListTag list = new ListTag();
		for (ExtraSectionEntry entry : this.cubicBigInt$extraSections) {
			CompoundTag sectionTag = new CompoundTag();
			sectionTag.putInt("y", entry.sectionY());
			sectionTag.store("block_states", blockCodec, entry.section().getStates());
			sectionTag.store("biomes", biomeCodec, entry.section().getBiomes());
			if (entry.skyLight() != null) {
				sectionTag.putByteArray("sky_light", entry.skyLight());
			}
			if (entry.blockLight() != null) {
				sectionTag.putByteArray("block_light", entry.blockLight());
			}
			list.add(sectionTag);
		}
		root.put(EXTRA_SECTIONS_TAG, list);
	}

	@Inject(method = "parse", at = @At("RETURN"))
	private static void cubicBigInt$parseExtraSections(
		LevelHeightAccessor levelHeight,
		PalettedContainerFactory containerFactory,
		CompoundTag chunkData,
		CallbackInfoReturnable<SerializableChunkData> cir
	) {
		SerializableChunkData parsed = cir.getReturnValue();
		if (parsed == null) {
			return;
		}
		ListTag extraList = chunkData.getListOrEmpty(EXTRA_SECTIONS_TAG);
		if (extraList.isEmpty()) {
			return;
		}
		Codec<PalettedContainer<BlockState>> blockCodec = containerFactory.blockStatesContainerCodec();
		Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec = containerFactory.biomeContainerCodec();
		List<ExtraSectionEntry> decoded = new ArrayList<>(extraList.size());

		for (int i = 0; i < extraList.size(); i++) {
			Optional<CompoundTag> maybeTag = extraList.getCompound(i);
			if (maybeTag.isEmpty()) {
				continue;
			}
			CompoundTag sectionTag = maybeTag.get();
			int sectionY = sectionTag.getIntOr("y", 0);
			PalettedContainer<BlockState> blocks = sectionTag.read("block_states", blockCodec)
				.orElseGet(containerFactory::createForBlockStates);
			PalettedContainerRO<Holder<Biome>> biomes = sectionTag.read("biomes", biomeCodec)
				.orElseGet(containerFactory::createForBiomes);
			byte[] skyLight = sectionTag.getByteArray("sky_light")
				.filter(arr -> arr.length == DataLayer.SIZE)
				.orElse(null);
			byte[] blockLight = sectionTag.getByteArray("block_light")
				.filter(arr -> arr.length == DataLayer.SIZE)
				.orElse(null);
			decoded.add(new ExtraSectionEntry(sectionY, new LevelChunkSection(blocks, biomes), skyLight, blockLight));
		}

		if (!decoded.isEmpty()) {
			CubicSerializableChunkAccess.of(parsed).cubicBigInt$setExtraSections(decoded);
		}
	}

	@Inject(method = "read", at = @At("RETURN"))
	private void cubicBigInt$restoreExtraSections(
		ServerLevel level,
		PoiManager poiManager,
		RegionStorageInfo regionInfo,
		ChunkPos pos,
		CallbackInfoReturnable<ProtoChunk> cir
	) {
		if (this.cubicBigInt$extraSections == null || this.cubicBigInt$extraSections.isEmpty()) {
			return;
		}
		ProtoChunk chunk = cir.getReturnValue();
		if (chunk == null) {
			return;
		}
		CubicChunkAccess access = CubicChunkAccess.of(chunk);
		LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
		for (ExtraSectionEntry entry : this.cubicBigInt$extraSections) {
			int sectionIndex = level.getSectionIndexFromSectionY(entry.sectionY());
			access.cubicBigInt$putExtraSection(sectionIndex, entry.section());
			SectionPos secPos = SectionPos.of(pos, entry.sectionY());
			if (entry.skyLight() != null) {
				lightEngine.queueSectionData(LightLayer.SKY, secPos, new DataLayer(entry.skyLight().clone()));
			}
			if (entry.blockLight() != null) {
				lightEngine.queueSectionData(LightLayer.BLOCK, secPos, new DataLayer(entry.blockLight().clone()));
			}
		}
	}
}
