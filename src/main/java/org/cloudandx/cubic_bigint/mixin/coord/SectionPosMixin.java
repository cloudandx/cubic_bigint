package org.cloudandx.cubic_bigint.mixin.coord;

import java.math.BigInteger;

import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.core.SectionPos;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.coord.PackedCoordRegistry;
import org.cloudandx.cubic_bigint.mc.BigChunkPosAccess;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.jspecify.annotations.NonNull;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes SectionPos long packing through PackedCoordRegistry, extends STREAM_CODEC, and propagates BigInteger coords. */
@Mixin(SectionPos.class)
public abstract class SectionPosMixin {
	@Shadow
	@Final
	@Mutable
	public static StreamCodec<ByteBuf, SectionPos> STREAM_CODEC;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$replaceStreamCodec(CallbackInfo ci) {
		STREAM_CODEC = new StreamCodec<>() {
			@Override
			public @NonNull SectionPos decode(@NonNull ByteBuf input) {
				byte mode = input.readByte();
				if (mode == 0) {
					return SectionPos.of(VarInt.read(input), VarInt.read(input), VarInt.read(input));
				}
				return BigVec3iAccess.createSectionPos(
					BigCoordCodecs.readBigInteger(input),
					BigCoordCodecs.readBigInteger(input),
					BigCoordCodecs.readBigInteger(input)
				);
			}

			@Override
			public void encode(@NonNull ByteBuf output, @NonNull SectionPos value) {
				BigVec3iAccess access = BigVec3iAccess.of(value);
				if (access.cubicBigInt$hasBigCoords()) {
					output.writeByte(1);
					BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigX());
					BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigY());
					BigCoordCodecs.writeBigInteger(output, access.cubicBigInt$getBigZ());
				} else {
					output.writeByte(0);
					VarInt.write(output, value.getX());
					VarInt.write(output, value.getY());
					VarInt.write(output, value.getZ());
				}
			}
		};
	}

	@Inject(method = "asLong(III)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$packUnboundedSection(int x, int y, int z, CallbackInfoReturnable<Long> cir) {
		cir.setReturnValue(PackedCoordRegistry.packSection(x, y, z));
	}

	@Inject(method = "asLong()J", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$packInstanceSection(CallbackInfoReturnable<Long> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (self.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(PackedCoordRegistry.packSectionBig(
				self.cubicBigInt$getBigX(),
				self.cubicBigInt$getBigY(),
				self.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "asLong(Lnet/minecraft/core/BlockPos;)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$packFromBlockPos(BlockPos pos, CallbackInfoReturnable<Long> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(PackedCoordRegistry.packSectionBig(
				BigMath.floorDiv16(access.cubicBigInt$getBigX()),
				BigMath.floorDiv16(access.cubicBigInt$getBigY()),
				BigMath.floorDiv16(access.cubicBigInt$getBigZ())
			));
		}
	}

	@Inject(method = "x(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackX(long sectionNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedSection(sectionNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackSectionX(sectionNode));
		}
	}

	@Inject(method = "y(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackY(long sectionNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedSection(sectionNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackSectionY(sectionNode));
		}
	}

	@Inject(method = "z(J)I", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$unpackZ(long sectionNode, CallbackInfoReturnable<Integer> cir) {
		if (PackedCoordRegistry.isTaggedSection(sectionNode)) {
			cir.setReturnValue(PackedCoordRegistry.unpackSectionZ(sectionNode));
		}
	}

	@Inject(method = "getZeroNode(J)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$zeroNode(long sectionNode, CallbackInfoReturnable<Long> cir) {
		if (PackedCoordRegistry.isTaggedSection(sectionNode)) {
			cir.setReturnValue(PackedCoordRegistry.sectionZeroNode(sectionNode));
		}
	}

	@Inject(method = "blockToSection(J)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$blockToSection(long blockNode, CallbackInfoReturnable<Long> cir) {
		if (PackedCoordRegistry.isTaggedBlock(blockNode)) {
			cir.setReturnValue(PackedCoordRegistry.blockNodeToSectionNode(blockNode));
		}
	}

	@Inject(method = "of(J)Lnet/minecraft/core/SectionPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofLong(long sectionNode, CallbackInfoReturnable<SectionPos> cir) {
		if (PackedCoordRegistry.isBigSection(sectionNode)) {
			CubePos cube = PackedCoordRegistry.unpackSectionBig(sectionNode);
			cir.setReturnValue(BigVec3iAccess.createSectionPos(cube));
		}
	}

	@Inject(method = "offset(JIII)J", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$offsetLong(long sectionNode, int stepX, int stepY, int stepZ, CallbackInfoReturnable<Long> cir) {
		if (PackedCoordRegistry.isTaggedSection(sectionNode)) {
			cir.setReturnValue(PackedCoordRegistry.offsetSection(sectionNode, stepX, stepY, stepZ));
		}
	}

	@Inject(method = "of(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/SectionPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofBigBlockPos(BlockPos pos, CallbackInfoReturnable<SectionPos> cir) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3iAccess.createSectionPos(
				BigMath.floorDiv16(access.cubicBigInt$getBigX()),
				BigMath.floorDiv16(access.cubicBigInt$getBigY()),
				BigMath.floorDiv16(access.cubicBigInt$getBigZ())
			));
		}
	}

	@Inject(method = "of(Lnet/minecraft/world/level/ChunkPos;I)Lnet/minecraft/core/SectionPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofBigChunkPos(ChunkPos pos, int sectionY, CallbackInfoReturnable<SectionPos> cir) {
		BigChunkPosAccess access = BigChunkPosAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3iAccess.createSectionPos(
				access.cubicBigInt$getBigX(),
				BigInteger.valueOf(sectionY),
				access.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "of(Lnet/minecraft/core/Position;)Lnet/minecraft/core/SectionPos;", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$ofBigPosition(Position pos, CallbackInfoReturnable<SectionPos> cir) {
		if (pos instanceof BigVec3Access bigVec && bigVec.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3iAccess.createSectionPos(bigVec.cubicBigInt$toBigVec3().toCubePos()));
		}
	}

	@Inject(method = "origin()Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$bigOrigin(CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		SectionPos sp = (SectionPos) (Object) this;
		boolean shiftsOverflow = Math.abs((long) sp.x()) > 134_217_727L
			|| Math.abs((long) sp.y()) > 134_217_727L
			|| Math.abs((long) sp.z()) > 134_217_727L;
		if (self.cubicBigInt$hasBigCoords() || shiftsOverflow) {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(
				self.cubicBigInt$getBigX().shiftLeft(4),
				self.cubicBigInt$getBigY().shiftLeft(4),
				self.cubicBigInt$getBigZ().shiftLeft(4)
			));
		}
	}

	@Inject(method = "chunk()Lnet/minecraft/world/level/ChunkPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$bigChunk(CallbackInfoReturnable<ChunkPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (self.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigChunkPosAccess.createChunkPos(
				self.cubicBigInt$getBigX(),
				self.cubicBigInt$getBigZ()
			));
		}
	}

	@Inject(method = "offset(III)Lnet/minecraft/core/SectionPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$bigOffsetInstance(int dx, int dy, int dz, CallbackInfoReturnable<SectionPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (!self.cubicBigInt$hasBigCoords()) {
			return;
		}
		if (dx == 0 && dy == 0 && dz == 0) {
			cir.setReturnValue((SectionPos) (Object) this);
			return;
		}
		cir.setReturnValue(BigVec3iAccess.createSectionPos(
			self.cubicBigInt$getBigX().add(BigInteger.valueOf(dx)),
			self.cubicBigInt$getBigY().add(BigInteger.valueOf(dy)),
			self.cubicBigInt$getBigZ().add(BigInteger.valueOf(dz))
		));
	}

	@Inject(method = "relativeToBlockPos(S)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$bigRelativeToBlockPos(short relative, CallbackInfoReturnable<BlockPos> cir) {
		BigVec3iAccess self = (BigVec3iAccess) this;
		if (self.cubicBigInt$hasBigCoords()) {
			cir.setReturnValue(BigVec3iAccess.createBlockPos(
				self.cubicBigInt$getBigX().shiftLeft(4).add(BigInteger.valueOf(SectionPos.sectionRelativeX(relative))),
				self.cubicBigInt$getBigY().shiftLeft(4).add(BigInteger.valueOf(SectionPos.sectionRelativeY(relative))),
				self.cubicBigInt$getBigZ().shiftLeft(4).add(BigInteger.valueOf(SectionPos.sectionRelativeZ(relative)))
			));
		}
	}

	@Inject(
		method = "aroundAndAtBlockPos(Lnet/minecraft/core/BlockPos;Lit/unimi/dsi/fastutil/longs/LongConsumer;)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$aroundAndAtBigBlockPos(BlockPos pos, LongConsumer consumer, CallbackInfo ci) {
		BigVec3iAccess access = BigVec3iAccess.of(pos);
		if (access.cubicBigInt$hasBigCoords()) {
			cubicBigInt$visitSectionsAround(
				access.cubicBigInt$getBigX(),
				access.cubicBigInt$getBigY(),
				access.cubicBigInt$getBigZ(),
				consumer
			);
			ci.cancel();
		}
	}

	@Inject(
		method = "aroundAndAtBlockPos(JLit/unimi/dsi/fastutil/longs/LongConsumer;)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void cubicBigInt$aroundAndAtBigBlockLong(long blockPos, LongConsumer consumer, CallbackInfo ci) {
		if (PackedCoordRegistry.isBigBlock(blockPos)) {
			BigBlockPos bigPos = PackedCoordRegistry.unpackBlockBig(blockPos);
			cubicBigInt$visitSectionsAround(bigPos.x(), bigPos.y(), bigPos.z(), consumer);
			ci.cancel();
		}
	}

	@Unique
	private static void cubicBigInt$visitSectionsAround(
		BigInteger blockX,
		BigInteger blockY,
		BigInteger blockZ,
		LongConsumer consumer
	) {
		BigInteger minX = BigMath.floorDiv16(blockX.subtract(BigInteger.ONE));
		BigInteger maxX = BigMath.floorDiv16(blockX.add(BigInteger.ONE));
		BigInteger minY = BigMath.floorDiv16(blockY.subtract(BigInteger.ONE));
		BigInteger maxY = BigMath.floorDiv16(blockY.add(BigInteger.ONE));
		BigInteger minZ = BigMath.floorDiv16(blockZ.subtract(BigInteger.ONE));
		BigInteger maxZ = BigMath.floorDiv16(blockZ.add(BigInteger.ONE));

		for (BigInteger sx = minX; sx.compareTo(maxX) <= 0; sx = sx.add(BigInteger.ONE)) {
			for (BigInteger sy = minY; sy.compareTo(maxY) <= 0; sy = sy.add(BigInteger.ONE)) {
				for (BigInteger sz = minZ; sz.compareTo(maxZ) <= 0; sz = sz.add(BigInteger.ONE)) {
					consumer.accept(PackedCoordRegistry.packSectionBig(sx, sy, sz));
				}
			}
		}
	}
}
