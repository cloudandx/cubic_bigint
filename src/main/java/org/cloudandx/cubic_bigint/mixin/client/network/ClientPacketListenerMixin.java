package org.cloudandx.cubic_bigint.mixin.client.network;

import java.util.List;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.mc.CubicLightPacketAccess;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies synced extra vertical light sections and updates light status for loaded sparse sections.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Shadow
	private ClientLevel level;

	@Inject(method = "enableChunkLight", at = @At("HEAD"))
	private void cubicBigInt$syncVerticalSkyOcclusion(LevelChunk chunk, int x, int z, CallbackInfo ci) {
		if (this.level == null) {
			return;
		}
		CubicLevelLightEngine cubicLight = CubicLevelLightAccess.of(this.level.getChunkSource().getLightEngine());
		if (cubicLight != null) {
			cubicLight.setSkyOccludedAboveFrame(
				VerticalFramePolicy.isSkyOccludedAboveFrame(
					this.level.dimension(),
					BigOriginManager.getClientOrigin(this.level.dimension())
				)
			);
		}
	}

	@Inject(method = "enableChunkLight", at = @At("TAIL"))
	private void cubicBigInt$enableExtraSectionLight(LevelChunk chunk, int x, int z, CallbackInfo ci) {
		Int2ObjectMap<LevelChunkSection> extra = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		if (extra.isEmpty()) {
			return;
		}
		LevelLightEngine lightEngine = this.level.getChunkSource().getLightEngine();
		ChunkPos chunkPos = chunk.getPos();
		IntOpenHashSet dirtySectionYs = new IntOpenHashSet(extra.size() * 2 + 2);
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extra.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null) {
				int sectionY = chunk.getSectionYFromSectionIndex(entry.getIntKey());
				lightEngine.updateSectionStatus(SectionPos.of(chunkPos, sectionY), section.hasOnlyAir());
				cubicBigInt$markDirtyWithVerticalNeighbors(dirtySectionYs, sectionY);
			}
		}
		cubicBigInt$flushDirtySections(x, z, dirtySectionYs);
	}

	@Inject(method = "applyLightData", at = @At("TAIL"))
	private void cubicBigInt$applyExtraLightData(
		int x,
		int z,
		ClientboundLightUpdatePacketData lightData,
		boolean scheduleRebuild,
		CallbackInfo ci
	) {
		CubicLightPacketAccess access = CubicLightPacketAccess.of(lightData);
		List<CubicLightPacketAccess.ExtraLightEntry> extraSky = access.cubicBigInt$extraSkySections();
		List<CubicLightPacketAccess.ExtraLightEntry> extraBlock = access.cubicBigInt$extraBlockSections();
		if (extraSky.isEmpty() && extraBlock.isEmpty()) {
			return;
		}
		LevelLightEngine lightEngine = this.level.getChunkSource().getLightEngine();
		IntOpenHashSet dirtySectionYs = scheduleRebuild
			? new IntOpenHashSet((extraSky.size() + extraBlock.size()) * 2 + 2)
			: null;
		cubicBigInt$applyExtraLayer(x, z, lightEngine, LightLayer.SKY, extraSky, dirtySectionYs);
		cubicBigInt$applyExtraLayer(x, z, lightEngine, LightLayer.BLOCK, extraBlock, dirtySectionYs);
		if (dirtySectionYs != null) {
			cubicBigInt$flushDirtySections(x, z, dirtySectionYs);
		}
	}

	@Unique
	private void cubicBigInt$applyExtraLayer(
		int chunkX,
		int chunkZ,
		LevelLightEngine lightEngine,
		LightLayer layer,
		List<CubicLightPacketAccess.ExtraLightEntry> entries,
		IntOpenHashSet dirtySectionYs
	) {
		for (CubicLightPacketAccess.ExtraLightEntry entry : entries) {
			int sectionY = entry.sectionY();
			byte[] raw = entry.data();
			DataLayer dataLayer = raw != null ? new DataLayer(raw.clone()) : new DataLayer();
			lightEngine.queueSectionData(layer, SectionPos.of(chunkX, sectionY, chunkZ), dataLayer);
			if (dirtySectionYs != null) {
				cubicBigInt$markDirtyWithVerticalNeighbors(dirtySectionYs, sectionY);
			}
		}
	}

	@Unique
	private static void cubicBigInt$markDirtyWithVerticalNeighbors(IntOpenHashSet dirtySectionYs, int sectionY) {
		dirtySectionYs.add(sectionY - 1);
		dirtySectionYs.add(sectionY);
		dirtySectionYs.add(sectionY + 1);
	}

	@Unique
	private void cubicBigInt$flushDirtySections(int chunkX, int chunkZ, IntOpenHashSet dirtySectionYs) {
		if (dirtySectionYs.isEmpty()) {
			return;
		}
		IntIterator it = dirtySectionYs.iterator();
		while (it.hasNext()) {
			int sectionY = it.nextInt();
			this.level.setSectionRangeDirty(chunkX, sectionY, chunkZ, chunkX, sectionY, chunkZ);
		}
	}
}
