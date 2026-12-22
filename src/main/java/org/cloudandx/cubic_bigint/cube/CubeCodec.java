package org.cloudandx.cubic_bigint.cube;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;

/**
 * Versioned binary codec for CubeData used for disk storage and network packets.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class CubeCodec<B, M> {
	public static final int MAGIC = 0x43424344; // "CBCD"
	public static final int FORMAT_VERSION = 1;

	private final B emptyBlock;
	private final PalettedStorage.ValueCodec<B> blockCodec;
	private final PalettedStorage.ValueCodec<M> biomeCodec;

	public CubeCodec(
		B emptyBlock,
		PalettedStorage.ValueCodec<B> blockCodec,
		PalettedStorage.ValueCodec<M> biomeCodec
	) {
		this.emptyBlock = Objects.requireNonNull(emptyBlock, "emptyBlock");
		this.blockCodec = Objects.requireNonNull(blockCodec, "blockCodec");
		this.biomeCodec = Objects.requireNonNull(biomeCodec, "biomeCodec");
	}

	public void write(DataOutput out, CubeData<B, M> cube) throws IOException {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(cube, "cube");

		out.writeInt(MAGIC);
		out.writeShort(FORMAT_VERSION);
		BigCoordCodecs.writeCubePos(out, cube.pos());
		out.writeByte(cube.status().id());
		out.writeLong(cube.inhabitedTime());

		cube.blockStorage().write(out, blockCodec);
		cube.biomeStorage().write(out, biomeCodec);
		cube.blockLightStorage().write(out);
		cube.skyLightStorage().write(out);

		Map<Integer, CompoundTag> blockEntities = cube.blockEntitiesView();
		out.writeInt(blockEntities.size());
		for (Map.Entry<Integer, CompoundTag> entry : blockEntities.entrySet()) {
			out.writeShort(entry.getKey());
			NbtIo.write(entry.getValue(), out);
		}
	}

	public CubeData<B, M> read(DataInput in) throws IOException {
		Objects.requireNonNull(in, "in");

		int magic = in.readInt();
		if (magic != MAGIC) {
			throw new IOException(String.format("Invalid cube payload magic: 0x%08X", magic));
		}
		int version = in.readUnsignedShort();
		if (version != FORMAT_VERSION) {
			throw new IOException("Unsupported cube format version: " + version);
		}

		CubePos pos = BigCoordCodecs.readCubePos(in);
		int statusId = in.readUnsignedByte();
		CubeStatus status;
		try {
			status = CubeStatus.byId(statusId);
		} catch (IllegalArgumentException ex) {
			throw new IOException("Invalid cube status id: " + statusId, ex);
		}
		long inhabitedTime = in.readLong();

		PalettedStorage<B> blocks = PalettedStorage.read(in, BigMath.CUBE_VOLUME, blockCodec);
		PalettedStorage<M> biomes = PalettedStorage.read(in, CubeData.BIOME_VOLUME, biomeCodec);
		NibbleCube blockLight = NibbleCube.read(in);
		NibbleCube skyLight = NibbleCube.read(in);

		int entityCount = in.readInt();
		if (entityCount < 0 || entityCount > BigMath.CUBE_VOLUME) {
			throw new IOException("Invalid block entity count: " + entityCount);
		}
		Map<Integer, CompoundTag> blockEntities = new HashMap<>(entityCount);
		for (int i = 0; i < entityCount; i++) {
			int localIndex = in.readUnsignedShort();
			if (localIndex >= BigMath.CUBE_VOLUME) {
				throw new IOException("Block entity index out of bounds: " + localIndex);
			}
			CompoundTag tag = NbtIo.read(in, NbtAccounter.defaultQuota());
			blockEntities.put(localIndex, tag);
		}

		CubeData<B, M> cube = new CubeData<>(
			pos,
			emptyBlock,
			blocks,
			biomes,
			blockLight,
			skyLight,
			blockEntities,
			status,
			inhabitedTime,
			0,
			false
		);
		cube.recalculateNonEmptyBlockCount();
		return cube;
	}

	public byte[] encodeToBytes(CubeData<B, M> cube) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			write(dos, cube);
		}
		return baos.toByteArray();
	}

	public CubeData<B, M> decodeFromBytes(byte[] bytes) throws IOException {
		Objects.requireNonNull(bytes, "bytes");
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
			return read(dis);
		}
	}

	public void writeToByteBuf(ByteBuf buf, CubeData<B, M> cube) {
		Objects.requireNonNull(buf, "buf");
		try (ByteBufOutputStream out = new ByteBufOutputStream(buf)) {
			write(out, cube);
		} catch (IOException ex) {
			throw new EncoderException("Failed to encode CubeData for " + cube.pos(), ex);
		}
	}

	public CubeData<B, M> readFromByteBuf(ByteBuf buf) {
		Objects.requireNonNull(buf, "buf");
		try (ByteBufInputStream in = new ByteBufInputStream(buf)) {
			return read(in);
		} catch (IOException ex) {
			throw new DecoderException("Failed to decode CubeData", ex);
		}
	}
}
