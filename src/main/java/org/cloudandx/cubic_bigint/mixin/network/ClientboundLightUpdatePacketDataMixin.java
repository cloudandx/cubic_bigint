package org.cloudandx.cubic_bigint.mixin.network;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.SectionPos;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.mc.CubicLightPacketAccess;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Appends extra vertical sky and block light sections to ClientboundLightUpdatePacketData. */
@Mixin(ClientboundLightUpdatePacketData.class)
public abstract class ClientboundLightUpdatePacketDataMixin implements CubicLightPacketAccess {
	@Shadow
	@Final
	@Mutable
	public static StreamCodec<ByteBuf, ClientboundLightUpdatePacketData> STREAM_CODEC;

	@Unique
	private @Nullable List<ExtraLightEntry> cubicBigInt$extraSky;

	@Unique
	private @Nullable List<ExtraLightEntry> cubicBigInt$extraBlock;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$wrapLightPacketCodec(CallbackInfo ci) {
		StreamCodec<ByteBuf, ClientboundLightUpdatePacketData> vanillaCodec = STREAM_CODEC;
		STREAM_CODEC = new StreamCodec<>() {
			@Override
			public @NonNull ClientboundLightUpdatePacketData decode(@NonNull ByteBuf input) {
				ClientboundLightUpdatePacketData base = vanillaCodec.decode(input);
				List<ExtraLightEntry> sky = cubicBigInt$readExtraList(input);
				List<ExtraLightEntry> block = cubicBigInt$readExtraList(input);
				if (!sky.isEmpty() || !block.isEmpty()) {
					CubicLightPacketAccess.of(base).cubicBigInt$setExtraSections(sky, block);
				}
				return base;
			}

			@Override
			public void encode(@NonNull ByteBuf output, @NonNull ClientboundLightUpdatePacketData value) {
				vanillaCodec.encode(output, value);
				CubicLightPacketAccess access = CubicLightPacketAccess.of(value);
				cubicBigInt$writeExtraList(output, access.cubicBigInt$extraSkySections());
				cubicBigInt$writeExtraList(output, access.cubicBigInt$extraBlockSections());
			}
		};
	}

	@Inject(
		method = "<init>(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/lighting/LevelLightEngine;Ljava/util/BitSet;Ljava/util/BitSet;)V",
		at = @At("TAIL")
	)
	private void cubicBigInt$collectExtraLightSections(
		ChunkPos chunkPos,
		LevelLightEngine lightEngine,
		@Nullable BitSet skyFilter,
		@Nullable BitSet blockFilter,
		CallbackInfo ci
	) {
		CubicLevelLightEngine engine = CubicLevelLightAccess.of(lightEngine);
		if (engine == null) {
			return;
		}
		ExtraFilterContext.PendingFilter pending = ExtraFilterContext.current();
		IntSet skyYs = pending != null
			? pending.extraSkyYs()
			: (skyFilter == null ? engine.getExtraSectionYs(chunkPos, LightLayer.SKY, lightEngine.getMinLightSection(), lightEngine.getMaxLightSection()) : null);
		IntSet blockYs = pending != null
			? pending.extraBlockYs()
			: (blockFilter == null ? engine.getExtraSectionYs(chunkPos, LightLayer.BLOCK, lightEngine.getMinLightSection(), lightEngine.getMaxLightSection()) : null);

		List<ExtraLightEntry> skyEntries = cubicBigInt$extractEntries(chunkPos, engine, LightLayer.SKY, skyYs);
		List<ExtraLightEntry> blockEntries = cubicBigInt$extractEntries(chunkPos, engine, LightLayer.BLOCK, blockYs);
		if (!skyEntries.isEmpty() || !blockEntries.isEmpty()) {
			this.cubicBigInt$extraSky = skyEntries;
			this.cubicBigInt$extraBlock = blockEntries;
		}
	}

	@Override
	public List<ExtraLightEntry> cubicBigInt$extraSkySections() {
		return this.cubicBigInt$extraSky != null ? this.cubicBigInt$extraSky : List.of();
	}

	@Override
	public List<ExtraLightEntry> cubicBigInt$extraBlockSections() {
		return this.cubicBigInt$extraBlock != null ? this.cubicBigInt$extraBlock : List.of();
	}

	@Override
	public void cubicBigInt$setExtraSections(List<ExtraLightEntry> sky, List<ExtraLightEntry> block) {
		this.cubicBigInt$extraSky = sky == null ? List.of() : sky;
		this.cubicBigInt$extraBlock = block == null ? List.of() : block;
	}

	@Unique
	private static List<ExtraLightEntry> cubicBigInt$extractEntries(
		ChunkPos chunkPos,
		CubicLevelLightEngine engine,
		LightLayer layer,
		@Nullable IntSet sectionYs
	) {
		if (sectionYs == null || sectionYs.isEmpty()) {
			return List.of();
		}
		List<ExtraLightEntry> list = new ArrayList<>(sectionYs.size());
		IntIterator it = sectionYs.iterator();
		while (it.hasNext()) {
			int sectionY = it.nextInt();
			DataLayer data = engine.getDataLayerData(layer, SectionPos.of(chunkPos, sectionY));
			if (data != null) {
				list.add(new ExtraLightEntry(sectionY, data.isEmpty() ? null : data.copy().getData()));
			}
		}
		return list;
	}

	@Unique
	private static void cubicBigInt$writeExtraList(ByteBuf output, @Nullable List<ExtraLightEntry> entries) {
		if (entries == null || entries.isEmpty()) {
			VarInt.write(output, 0);
			return;
		}
		VarInt.write(output, entries.size());
		for (ExtraLightEntry entry : entries) {
			output.writeInt(entry.sectionY());
			byte[] data = entry.data();
			if (data == null) {
				output.writeByte(0);
			} else {
				output.writeByte(1);
				output.writeBytes(data, 0, DataLayer.SIZE);
			}
		}
	}

	@Unique
	private static List<ExtraLightEntry> cubicBigInt$readExtraList(ByteBuf input) {
		int count = VarInt.read(input);
		if (count <= 0) {
			return List.of();
		}
		List<ExtraLightEntry> list = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			int sectionY = input.readInt();
			byte hasData = input.readByte();
			if (hasData == 0) {
				list.add(new ExtraLightEntry(sectionY, null));
			} else {
				byte[] bytes = new byte[DataLayer.SIZE];
				input.readBytes(bytes);
				list.add(new ExtraLightEntry(sectionY, bytes));
			}
		}
		return list;
	}
}
