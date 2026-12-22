package org.cloudandx.cubic_bigint.mc;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Objects;

import com.mojang.serialization.DataResult;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.PalettedStorage;

/** Palette codecs for serializing BlockState and biome ResourceKeys in CubeCodec. */
public final class VanillaCubeValueCodecs {
	public static final PalettedStorage.ValueCodec<BlockState> BLOCK_STATE_CODEC = new PalettedStorage.ValueCodec<>() {
		@Override
		public void write(DataOutput out, BlockState value) throws IOException {
			Objects.requireNonNull(value, "value");
			DataResult<Tag> encoded = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, value);
			Tag tag = encoded.getOrThrow(msg -> new IOException("Failed to encode BlockState: " + msg));
			// In Minecraft 26.4.1, BlockState.CODEC emits StringTag for stateless blocks and CompoundTag for stateful ones.
			NbtIo.writeAnyTag(tag, out);
		}

		@Override
		public BlockState read(DataInput in) throws IOException {
			Tag tag = NbtIo.readAnyTag(in, NbtAccounter.defaultQuota());
			DataResult<BlockState> decoded = BlockState.CODEC.parse(NbtOps.INSTANCE, tag);
			return decoded.getOrThrow(msg -> new IOException("Failed to decode BlockState: " + msg));
		}
	};

	public static final PalettedStorage.ValueCodec<ResourceKey<Biome>> BIOME_KEY_CODEC = new PalettedStorage.ValueCodec<>() {
		@Override
		public void write(DataOutput out, ResourceKey<Biome> value) throws IOException {
			Objects.requireNonNull(value, "value");
			out.writeUTF(value.identifier().toString());
		}

		@Override
		public ResourceKey<Biome> read(DataInput in) throws IOException {
			String raw = in.readUTF();
			Identifier id = Identifier.tryParse(raw);
			if (id == null) {
				throw new IOException("Invalid biome identifier: " + raw);
			}
			return ResourceKey.create(Registries.BIOME, id);
		}
	};

	private VanillaCubeValueCodecs() {
	}

	public static CubeCodec<BlockState, ResourceKey<Biome>> createCubeCodec() {
		return new CubeCodec<>(Blocks.AIR.defaultBlockState(), BLOCK_STATE_CODEC, BIOME_KEY_CODEC);
	}
}
