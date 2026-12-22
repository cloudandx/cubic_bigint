package org.cloudandx.cubic_bigint.mixin.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.mc.BigChunkPosAccess;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Encodes BlockPos and ChunkPos in FriendlyByteBuf with VarInt/int or BigInteger wire payloads. */
@Mixin(FriendlyByteBuf.class)
public abstract class FriendlyByteBufMixin {
	@Inject(method = "writeBlockPos(Lio/netty/buffer/ByteBuf;Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$writeUnboundedBlockPos(ByteBuf output, BlockPos pos, CallbackInfo ci) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			output.writeByte(1);
			BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigX());
			BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigY());
			BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigZ());
		} else {
			output.writeByte(0);
			VarInt.write(output, pos.getX());
			VarInt.write(output, pos.getY());
			VarInt.write(output, pos.getZ());
		}
		ci.cancel();
	}

	@Inject(method = "readBlockPos(Lio/netty/buffer/ByteBuf;)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$readUnboundedBlockPos(ByteBuf input, CallbackInfoReturnable<BlockPos> cir) {
		byte mode = input.readByte();
		if (mode == 0) {
			cir.setReturnValue(new BlockPos(VarInt.read(input), VarInt.read(input), VarInt.read(input)));
		} else {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(
				BigCoordCodecs.readBigInteger(input),
				BigCoordCodecs.readBigInteger(input),
				BigCoordCodecs.readBigInteger(input)
			));
		}
	}

	@Inject(method = "writeChunkPos(Lio/netty/buffer/ByteBuf;Lnet/minecraft/world/level/ChunkPos;)V", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$writeStaticChunkPos(ByteBuf output, ChunkPos chunkPos, CallbackInfo ci) {
		cubicBigInt$encodeChunkPos(output, chunkPos);
		ci.cancel();
	}

	@Inject(method = "readChunkPos(Lio/netty/buffer/ByteBuf;)Lnet/minecraft/world/level/ChunkPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$readStaticChunkPos(ByteBuf input, CallbackInfoReturnable<ChunkPos> cir) {
		cir.setReturnValue(cubicBigInt$decodeChunkPos(input));
	}

	@Inject(method = "writeChunkPos(Lnet/minecraft/world/level/ChunkPos;)Lnet/minecraft/network/FriendlyByteBuf;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$writeInstanceChunkPos(ChunkPos pos, CallbackInfoReturnable<FriendlyByteBuf> cir) {
		FriendlyByteBuf self = (FriendlyByteBuf) (Object) this;
		cubicBigInt$encodeChunkPos(self, pos);
		cir.setReturnValue(self);
	}

	@Inject(method = "readChunkPos()Lnet/minecraft/world/level/ChunkPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$readInstanceChunkPos(CallbackInfoReturnable<ChunkPos> cir) {
		FriendlyByteBuf self = (FriendlyByteBuf) (Object) this;
		cir.setReturnValue(cubicBigInt$decodeChunkPos(self));
	}

	private static void cubicBigInt$encodeChunkPos(ByteBuf output, ChunkPos pos) {
		BigChunkPosAccess access = BigChunkPosAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			output.writeByte(1);
			BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigX());
			BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigZ());
		} else {
			output.writeByte(0);
			output.writeInt(pos.x());
			output.writeInt(pos.z());
		}
	}

	private static ChunkPos cubicBigInt$decodeChunkPos(ByteBuf input) {
		byte mode = input.readByte();
		if (mode == 0) {
			return new ChunkPos(input.readInt(), input.readInt());
		}
		return BigChunkPosAccess.createChunkPos(
			BigCoordCodecs.readBigInteger(input),
			BigCoordCodecs.readBigInteger(input)
		);
	}
}
