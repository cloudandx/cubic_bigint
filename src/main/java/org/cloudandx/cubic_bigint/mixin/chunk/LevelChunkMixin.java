package org.cloudandx.cubic_bigint.mixin.chunk;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reads extra vertical sections on LevelChunk, unpacks them from chunk packets, and mirrors edits to CubicWorldManager. */
@Mixin(value = LevelChunk.class, priority = 1100)
public abstract class LevelChunkMixin {
	@Shadow
	@Final
	private Level level;

	@Unique
	private FriendlyByteBuf cubicBigInt$activePacketBuffer;

	@Inject(
		method = "<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$copyExtraSectionsFromProtoChunk(
		ServerLevel serverLevel,
		ProtoChunk protoChunk,
		LevelChunk.@Nullable PostLoadProcessor postLoad,
		CallbackInfo ci
	) {
		Int2ObjectMap<LevelChunkSection> extra = CubicChunkAccess.of(protoChunk).cubicBigInt$extraSectionsView();
		if (extra.isEmpty()) {
			return;
		}
		CubicChunkAccess dest = CubicChunkAccess.of((ChunkAccess) (Object) this);
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extra.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				dest.cubicBigInt$putExtraSection(entry.getIntKey(), section);
			}
		}
	}

	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getExtraSectionBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		int sectionIndex = self.getSectionIndex(pos.getY());
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			LevelChunkSection section = CubicChunkAccess.of(self).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
			} else {
				cir.setReturnValue(Blocks.AIR.defaultBlockState());
			}
		}
	}

	@Inject(method = "getFluidState(III)Lnet/minecraft/world/level/material/FluidState;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getExtraSectionFluidState(int x, int y, int z, CallbackInfoReturnable<FluidState> cir) {
		ChunkAccess self = (ChunkAccess) (Object) this;
		int sectionIndex = self.getSectionIndex(y);
		if (sectionIndex < 0 || sectionIndex >= self.getSections().length) {
			LevelChunkSection section = CubicChunkAccess.of(self).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				cir.setReturnValue(section.getFluidState(x & 15, y & 15, z & 15));
			} else {
				cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
			}
		}
	}

	@Redirect(
		method = "replaceWithPacketData",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/game/ClientboundLevelChunkPacketData;getReadBuffer()Lnet/minecraft/network/FriendlyByteBuf;"
		)
	)
	private FriendlyByteBuf cubicBigInt$captureReadBuffer(ClientboundLevelChunkPacketData packetData) {
		FriendlyByteBuf buf = packetData.getReadBuffer();
		this.cubicBigInt$activePacketBuffer = buf;
		return buf;
	}

	@Inject(method = "replaceWithPacketData", at = @At("TAIL"))
	private void cubicBigInt$readExtraSectionsFromPacket(
		int chunkX,
		int chunkZ,
		ClientboundLevelChunkPacketData chunkData,
		CallbackInfo ci
	) {
		FriendlyByteBuf buf = this.cubicBigInt$activePacketBuffer;
		this.cubicBigInt$activePacketBuffer = null;

		CubicChunkAccess access = CubicChunkAccess.of((ChunkAccess) (Object) this);
		access.cubicBigInt$clearExtraSections();
		if (buf == null || buf.readableBytes() <= 0) {
			return;
		}
		int extraCount = VarInt.read(buf);
		for (int i = 0; i < extraCount; i++) {
			int sectionIndex = buf.readInt();
			LevelChunkSection section = access.cubicBigInt$getOrCreateSection(sectionIndex);
			section.read(buf);
		}
	}

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void cubicBigInt$mirrorSetBlockToCubicWorld(
		BlockPos pos,
		BlockState state,
		@Block.UpdateFlags int flags,
		CallbackInfoReturnable<BlockState> cir
	) {
		if (cir.getReturnValue() != null && this.level instanceof ServerLevel serverLevel) {
			var world = CubicServerLevelAccess.of(serverLevel);
			if (world == null) {
				return;
			}
			BigOriginAnchor origin = BigOriginManager.getServerOrigin(serverLevel.dimension());
			if (origin.isSparseOnly()) {
				return;
			}
			BigBlockPos bigPos = origin.isZero()
				? BigVec3iAccess.of(pos).cubicBigInt$toBigBlockPos()
				: origin.toWorldBlockPos(pos.getX(), pos.getY(), pos.getZ());
			world.setBlockIfLoaded(bigPos, state);
		}
	}
}
