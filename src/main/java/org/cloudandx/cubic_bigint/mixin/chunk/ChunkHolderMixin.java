package org.cloudandx.cubic_bigint.mixin.chunk;

import java.util.BitSet;
import java.util.List;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicLightPacketAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracks and broadcasts block and light updates in extra sections outside vanilla's fixed vertical range. */
@Mixin(ChunkHolder.class)
public abstract class ChunkHolderMixin extends GenerationChunkHolder {
	@Unique
	private static final BitSet EMPTY_VANILLA_LIGHT_MASK = new BitSet();

	@Shadow
	@Final
	private LevelHeightAccessor levelHeightAccessor;

	@Shadow
	@Final
	private LevelLightEngine lightEngine;

	@Shadow
	private boolean hasChangedSections;

	@Shadow
	@Final
	private @Nullable ShortSet[] changedBlocksPerSection;

	@Shadow
	@Final
	private ChunkHolder.PlayerProvider playerProvider;

	@Shadow
	public abstract @Nullable LevelChunk getTickingChunk();

	@Shadow
	private void broadcast(List<ServerPlayer> players, Packet<?> packet) {
		throw new AssertionError();
	}

	@Shadow
	private void broadcastBlockEntityIfNeeded(List<ServerPlayer> players, Level level, BlockPos pos, BlockState state) {
		throw new AssertionError();
	}

	@Unique
	private final Int2ObjectMap<ShortSet> cubicBigInt$extraChangedBlocks = new Int2ObjectOpenHashMap<>();

	@Unique
	private final IntSet cubicBigInt$extraSkyLightSections = new IntOpenHashSet();

	@Unique
	private final IntSet cubicBigInt$extraBlockLightSections = new IntOpenHashSet();

	protected ChunkHolderMixin(ChunkPos pos) {
		super(pos);
	}

	@Inject(method = "blockChanged", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$recordExtraSectionChange(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		int sectionIndex = this.levelHeightAccessor.getSectionIndex(pos.getY());
		if (sectionIndex >= 0 && sectionIndex < this.changedBlocksPerSection.length) {
			return;
		}
		LevelChunk chunk = this.getTickingChunk();
		if (chunk == null) {
			cir.setReturnValue(false);
			return;
		}
		boolean hadChangedSections = this.hasChangedSections;
		ShortSet set = this.cubicBigInt$extraChangedBlocks.get(sectionIndex);
		if (set == null) {
			this.hasChangedSections = true;
			set = new ShortOpenHashSet();
			this.cubicBigInt$extraChangedBlocks.put(sectionIndex, set);
		}
		set.add(SectionPos.sectionRelativePos(pos));
		cir.setReturnValue(!hadChangedSections);
	}

	@Inject(method = "sectionLightChanged", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$recordExtraLightSectionChange(
		LightLayer layer,
		int chunkY,
		CallbackInfoReturnable<Boolean> cir
	) {
		int minLightSection = this.lightEngine.getMinLightSection();
		int maxLightSection = this.lightEngine.getMaxLightSection();
		if (chunkY >= minLightSection && chunkY < maxLightSection) {
			return;
		}
		ChunkAccess chunk = this.getChunkIfPresent(ChunkStatus.INITIALIZE_LIGHT);
		if (chunk == null) {
			cir.setReturnValue(false);
			return;
		}
		chunk.markUnsaved();
		if (this.getTickingChunk() == null) {
			cir.setReturnValue(false);
			return;
		}
		IntSet target = layer == LightLayer.SKY
			? this.cubicBigInt$extraSkyLightSections
			: this.cubicBigInt$extraBlockLightSections;
		cir.setReturnValue(target.add(chunkY));
	}

	@Inject(method = "hasChangesToBroadcast", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$includeExtraChanges(CallbackInfoReturnable<Boolean> cir) {
		if (!this.cubicBigInt$extraChangedBlocks.isEmpty()
			|| !this.cubicBigInt$extraSkyLightSections.isEmpty()
			|| !this.cubicBigInt$extraBlockLightSections.isEmpty()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "broadcastChanges", at = @At("TAIL"))
	private void cubicBigInt$broadcastExtraSectionChanges(LevelChunk chunk, CallbackInfo ci) {
		if (!this.cubicBigInt$extraSkyLightSections.isEmpty() || !this.cubicBigInt$extraBlockLightSections.isEmpty()) {
			List<ServerPlayer> borderPlayers = this.playerProvider.getPlayers(this.pos, true);
			if (!borderPlayers.isEmpty()) {
				CubicLightPacketAccess.ExtraFilterContext.push(
					this.cubicBigInt$extraSkyLightSections,
					this.cubicBigInt$extraBlockLightSections
				);
				try {
					ClientboundLightUpdatePacket packet = new ClientboundLightUpdatePacket(
						chunk.getPos(),
						this.lightEngine,
						EMPTY_VANILLA_LIGHT_MASK,
						EMPTY_VANILLA_LIGHT_MASK
					);
					this.broadcast(borderPlayers, packet);
				} finally {
					CubicLightPacketAccess.ExtraFilterContext.clear();
				}
			}
			this.cubicBigInt$extraSkyLightSections.clear();
			this.cubicBigInt$extraBlockLightSections.clear();
		}

		if (this.cubicBigInt$extraChangedBlocks.isEmpty()) {
			return;
		}
		List<ServerPlayer> players = this.playerProvider.getPlayers(this.pos, false);
		Level level = chunk.getLevel();
		if (!players.isEmpty()) {
			for (Int2ObjectMap.Entry<ShortSet> entry : this.cubicBigInt$extraChangedBlocks.int2ObjectEntrySet()) {
				int sectionIndex = entry.getIntKey();
				ShortSet changedBlocks = entry.getValue();
				if (changedBlocks == null || changedBlocks.isEmpty()) {
					continue;
				}
				int sectionY = this.levelHeightAccessor.getSectionYFromSectionIndex(sectionIndex);
				SectionPos sectionPos = SectionPos.of(chunk.getPos(), sectionY);
				if (changedBlocks.size() == 1) {
					BlockPos pos = sectionPos.relativeToBlockPos(changedBlocks.iterator().nextShort());
					BlockState state = level.getBlockState(pos);
					this.broadcast(players, new ClientboundBlockUpdatePacket(pos, state));
					this.broadcastBlockEntityIfNeeded(players, level, pos, state);
				} else {
					LevelChunkSection section = chunk.getSection(sectionIndex);
					ClientboundSectionBlocksUpdatePacket packet = new ClientboundSectionBlocksUpdatePacket(sectionPos, changedBlocks, section);
					this.broadcast(players, packet);
					packet.runUpdates((pos, state) -> this.broadcastBlockEntityIfNeeded(players, level, pos, state));
				}
			}
		}
		this.cubicBigInt$extraChangedBlocks.clear();
		this.hasChangedSections = false;
	}
}
