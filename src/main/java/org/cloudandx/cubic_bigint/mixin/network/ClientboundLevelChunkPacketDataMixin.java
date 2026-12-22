package org.cloudandx.cubic_bigint.mixin.network;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Appends non-empty extra vertical sections to ClientboundLevelChunkPacketData for chunk load sync. */
@Mixin(ClientboundLevelChunkPacketData.class)
public abstract class ClientboundLevelChunkPacketDataMixin {
	@Inject(method = "calculateChunkSize", at = @At("RETURN"), cancellable = true)
	private static void cubicBigInt$addExtraSectionsSize(LevelChunk chunk, CallbackInfoReturnable<Integer> cir) {
		Int2ObjectMap<LevelChunkSection> extraSections = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		int count = 0;
		int payloadBytes = 0;
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extraSections.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				count++;
				payloadBytes += Integer.BYTES + section.getSerializedSize();
			}
		}
		int extraTotal = VarInt.getByteSize(count) + payloadBytes;
		cir.setReturnValue(cir.getReturnValue() + extraTotal);
	}

	@Inject(
		method = "extractChunkData",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/network/FriendlyByteBuf;writerIndex()I", ordinal = 0)
	)
	private static void cubicBigInt$writeExtraSections(FriendlyByteBuf buffer, LevelChunk chunk, CallbackInfo ci) {
		Int2ObjectMap<LevelChunkSection> extraSections = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		int count = 0;
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extraSections.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				count++;
			}
		}
		VarInt.write(buffer, count);
		if (count == 0) {
			return;
		}
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extraSections.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				buffer.writeInt(entry.getIntKey());
				section.write(buffer);
			}
		}
	}
}
