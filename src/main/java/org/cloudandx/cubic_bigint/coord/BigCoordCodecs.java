package org.cloudandx.cubic_bigint.coord;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;

/**
 * Codecs, stream codecs, and NBT helpers for BigInteger and BigDecimal coordinate types.
 */
public final class BigCoordCodecs {
	/**
	 * Max byte length for network-decoded BigInteger values (~39,000 decimal digits).
	 */
	public static final int MAX_NETWORK_BIG_INT_BYTES = 16_384;

	public static final Codec<BigInteger> BIG_INTEGER_CODEC = Codec.STRING.comapFlatMap(
		BigCoordCodecs::parseBigInteger,
		BigInteger::toString
	);

	public static final Codec<BigDecimal> BIG_DECIMAL_CODEC = Codec.STRING.comapFlatMap(
		BigCoordCodecs::parseBigDecimal,
		value -> BigMath.canonicalize(value).toString()
	);

	public static final Codec<CubePos> CUBE_POS_CODEC = RecordCodecBuilder.create(instance -> instance.group(
		BIG_INTEGER_CODEC.fieldOf("x").forGetter(CubePos::x),
		BIG_INTEGER_CODEC.fieldOf("y").forGetter(CubePos::y),
		BIG_INTEGER_CODEC.fieldOf("z").forGetter(CubePos::z)
	).apply(instance, CubePos::new));

	public static final Codec<BigBlockPos> BIG_BLOCK_POS_CODEC = RecordCodecBuilder.create(instance -> instance.group(
		BIG_INTEGER_CODEC.fieldOf("x").forGetter(BigBlockPos::x),
		BIG_INTEGER_CODEC.fieldOf("y").forGetter(BigBlockPos::y),
		BIG_INTEGER_CODEC.fieldOf("z").forGetter(BigBlockPos::z)
	).apply(instance, BigBlockPos::new));

	public static final Codec<BigVec3> BIG_VEC3_CODEC = RecordCodecBuilder.create(instance -> instance.group(
		BIG_DECIMAL_CODEC.fieldOf("x").forGetter(BigVec3::x),
		BIG_DECIMAL_CODEC.fieldOf("y").forGetter(BigVec3::y),
		BIG_DECIMAL_CODEC.fieldOf("z").forGetter(BigVec3::z)
	).apply(instance, BigVec3::new));

	public static final Codec<BigAABB> BIG_AABB_CODEC = RecordCodecBuilder.create(instance -> instance.group(
		BIG_DECIMAL_CODEC.fieldOf("min_x").forGetter(BigAABB::minX),
		BIG_DECIMAL_CODEC.fieldOf("min_y").forGetter(BigAABB::minY),
		BIG_DECIMAL_CODEC.fieldOf("min_z").forGetter(BigAABB::minZ),
		BIG_DECIMAL_CODEC.fieldOf("max_x").forGetter(BigAABB::maxX),
		BIG_DECIMAL_CODEC.fieldOf("max_y").forGetter(BigAABB::maxY),
		BIG_DECIMAL_CODEC.fieldOf("max_z").forGetter(BigAABB::maxZ)
	).apply(instance, BigAABB::new));

	public static final StreamCodec<ByteBuf, BigInteger> BIG_INTEGER_STREAM_CODEC = StreamCodec.of(
		BigCoordCodecs::writeBigInteger,
		BigCoordCodecs::readBigInteger
	);

	public static final StreamCodec<ByteBuf, BigDecimal> BIG_DECIMAL_STREAM_CODEC = StreamCodec.of(
		BigCoordCodecs::writeBigDecimal,
		BigCoordCodecs::readBigDecimal
	);

	public static final StreamCodec<ByteBuf, CubePos> CUBE_POS_STREAM_CODEC = StreamCodec.composite(
		BIG_INTEGER_STREAM_CODEC, CubePos::x,
		BIG_INTEGER_STREAM_CODEC, CubePos::y,
		BIG_INTEGER_STREAM_CODEC, CubePos::z,
		CubePos::new
	);

	public static final StreamCodec<ByteBuf, BigBlockPos> BIG_BLOCK_POS_STREAM_CODEC = StreamCodec.composite(
		BIG_INTEGER_STREAM_CODEC, BigBlockPos::x,
		BIG_INTEGER_STREAM_CODEC, BigBlockPos::y,
		BIG_INTEGER_STREAM_CODEC, BigBlockPos::z,
		BigBlockPos::new
	);

	public static final StreamCodec<ByteBuf, BigVec3> BIG_VEC3_STREAM_CODEC = StreamCodec.composite(
		BIG_DECIMAL_STREAM_CODEC, BigVec3::x,
		BIG_DECIMAL_STREAM_CODEC, BigVec3::y,
		BIG_DECIMAL_STREAM_CODEC, BigVec3::z,
		BigVec3::new
	);

	public static final StreamCodec<ByteBuf, BigAABB> BIG_AABB_STREAM_CODEC = StreamCodec.composite(
		BIG_DECIMAL_STREAM_CODEC, BigAABB::minX,
		BIG_DECIMAL_STREAM_CODEC, BigAABB::minY,
		BIG_DECIMAL_STREAM_CODEC, BigAABB::minZ,
		BIG_DECIMAL_STREAM_CODEC, BigAABB::maxX,
		BIG_DECIMAL_STREAM_CODEC, BigAABB::maxY,
		BIG_DECIMAL_STREAM_CODEC, BigAABB::maxZ,
		BigAABB::new
	);

	private BigCoordCodecs() {
	}

	private static DataResult<BigInteger> parseBigInteger(String text) {
		try {
			return DataResult.success(new BigInteger(text));
		} catch (NumberFormatException ex) {
			return DataResult.error(() -> "Invalid BigInteger coordinate: " + text);
		}
	}

	private static DataResult<BigDecimal> parseBigDecimal(String text) {
		try {
			return DataResult.success(BigMath.canonicalize(new BigDecimal(text)));
		} catch (NumberFormatException ex) {
			return DataResult.error(() -> "Invalid BigDecimal coordinate: " + text);
		}
	}

	public static void writeBigInteger(ByteBuf buf, BigInteger value) {
		Objects.requireNonNull(buf, "buf");
		Objects.requireNonNull(value, "value");
		byte[] bytes = value.toByteArray();
		if (bytes.length > MAX_NETWORK_BIG_INT_BYTES) {
			throw new IllegalArgumentException(
				"BigInteger byte length " + bytes.length + " exceeds limit " + MAX_NETWORK_BIG_INT_BYTES
			);
		}
		VarInt.write(buf, bytes.length);
		buf.writeBytes(bytes);
	}

	public static BigInteger readBigInteger(ByteBuf buf) {
		Objects.requireNonNull(buf, "buf");
		int len = VarInt.read(buf);
		if (len <= 0 || len > MAX_NETWORK_BIG_INT_BYTES) {
			throw new DecoderException("Invalid BigInteger byte length: " + len);
		}
		if (buf.readableBytes() < len) {
			throw new DecoderException("Truncated BigInteger payload: expected " + len + " bytes");
		}
		byte[] bytes = new byte[len];
		buf.readBytes(bytes);
		return new BigInteger(bytes);
	}

	public static void writeBigDecimal(ByteBuf buf, BigDecimal value) {
		BigDecimal canonical = BigMath.canonicalize(value);
		buf.writeInt(canonical.scale());
		writeBigInteger(buf, canonical.unscaledValue());
	}

	public static BigDecimal readBigDecimal(ByteBuf buf) {
		int scale = buf.readInt();
		BigInteger unscaled = readBigInteger(buf);
		return BigMath.canonicalize(new BigDecimal(unscaled, scale));
	}

	public static void writeBigInteger(DataOutput out, BigInteger value) throws IOException {
		Objects.requireNonNull(out, "out");
		Objects.requireNonNull(value, "value");
		byte[] bytes = value.toByteArray();
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	public static BigInteger readBigInteger(DataInput in) throws IOException {
		Objects.requireNonNull(in, "in");
		int len = in.readInt();
		if (len <= 0 || len > MAX_NETWORK_BIG_INT_BYTES) {
			throw new IOException("Invalid BigInteger byte length: " + len);
		}
		byte[] bytes = new byte[len];
		in.readFully(bytes);
		return new BigInteger(bytes);
	}

	public static void writeCubePos(DataOutput out, CubePos pos) throws IOException {
		Objects.requireNonNull(pos, "pos");
		writeBigInteger(out, pos.x());
		writeBigInteger(out, pos.y());
		writeBigInteger(out, pos.z());
	}

	public static CubePos readCubePos(DataInput in) throws IOException {
		return new CubePos(readBigInteger(in), readBigInteger(in), readBigInteger(in));
	}

	public static void putBigInteger(CompoundTag tag, String key, BigInteger value) {
		Objects.requireNonNull(tag, "tag");
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(value, "value");
		tag.putByteArray(key, value.toByteArray());
	}

	public static Optional<BigInteger> getBigInteger(CompoundTag tag, String key) {
		Objects.requireNonNull(tag, "tag");
		Objects.requireNonNull(key, "key");
		return tag.getByteArray(key)
			.filter(bytes -> bytes.length > 0)
			.map(BigInteger::new);
	}

	public static void putBigDecimal(CompoundTag tag, String key, BigDecimal value) {
		Objects.requireNonNull(tag, "tag");
		Objects.requireNonNull(key, "key");
		BigDecimal canonical = BigMath.canonicalize(value);
		CompoundTag entry = new CompoundTag();
		entry.putInt("s", canonical.scale());
		entry.putByteArray("u", canonical.unscaledValue().toByteArray());
		tag.put(key, entry);
	}

	public static Optional<BigDecimal> getBigDecimal(CompoundTag tag, String key) {
		Objects.requireNonNull(tag, "tag");
		Objects.requireNonNull(key, "key");
		return tag.getCompound(key).flatMap(entry -> {
			Optional<Integer> scale = entry.getInt("s");
			Optional<byte[]> unscaled = entry.getByteArray("u").filter(bytes -> bytes.length > 0);
			if (scale.isEmpty() || unscaled.isEmpty()) {
				return Optional.empty();
			}
			return Optional.of(BigMath.canonicalize(new BigDecimal(new BigInteger(unscaled.get()), scale.get())));
		});
	}

	public static CompoundTag writeCubePosTag(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		CompoundTag tag = new CompoundTag();
		putBigInteger(tag, "x", pos.x());
		putBigInteger(tag, "y", pos.y());
		putBigInteger(tag, "z", pos.z());
		return tag;
	}

	public static Optional<CubePos> readCubePosTag(CompoundTag tag) {
		Objects.requireNonNull(tag, "tag");
		Optional<BigInteger> x = getBigInteger(tag, "x");
		Optional<BigInteger> y = getBigInteger(tag, "y");
		Optional<BigInteger> z = getBigInteger(tag, "z");
		if (x.isEmpty() || y.isEmpty() || z.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new CubePos(x.get(), y.get(), z.get()));
	}

	public static CompoundTag writeBigBlockPosTag(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		CompoundTag tag = new CompoundTag();
		putBigInteger(tag, "x", pos.x());
		putBigInteger(tag, "y", pos.y());
		putBigInteger(tag, "z", pos.z());
		return tag;
	}

	public static Optional<BigBlockPos> readBigBlockPosTag(CompoundTag tag) {
		Objects.requireNonNull(tag, "tag");
		Optional<BigInteger> x = getBigInteger(tag, "x");
		Optional<BigInteger> y = getBigInteger(tag, "y");
		Optional<BigInteger> z = getBigInteger(tag, "z");
		if (x.isEmpty() || y.isEmpty() || z.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new BigBlockPos(x.get(), y.get(), z.get()));
	}

	public static CompoundTag writeBigVec3Tag(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		CompoundTag tag = new CompoundTag();
		putBigDecimal(tag, "x", vec.x());
		putBigDecimal(tag, "y", vec.y());
		putBigDecimal(tag, "z", vec.z());
		return tag;
	}

	public static Optional<BigVec3> readBigVec3Tag(CompoundTag tag) {
		Objects.requireNonNull(tag, "tag");
		Optional<BigDecimal> x = getBigDecimal(tag, "x");
		Optional<BigDecimal> y = getBigDecimal(tag, "y");
		Optional<BigDecimal> z = getBigDecimal(tag, "z");
		if (x.isEmpty() || y.isEmpty() || z.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new BigVec3(x.get(), y.get(), z.get()));
	}

	public static CompoundTag writeBigAABBTag(BigAABB box) {
		Objects.requireNonNull(box, "box");
		CompoundTag tag = new CompoundTag();
		putBigDecimal(tag, "min_x", box.minX());
		putBigDecimal(tag, "min_y", box.minY());
		putBigDecimal(tag, "min_z", box.minZ());
		putBigDecimal(tag, "max_x", box.maxX());
		putBigDecimal(tag, "max_y", box.maxY());
		putBigDecimal(tag, "max_z", box.maxZ());
		return tag;
	}

	public static Optional<BigAABB> readBigAABBTag(CompoundTag tag) {
		Objects.requireNonNull(tag, "tag");
		Optional<BigDecimal> minX = getBigDecimal(tag, "min_x");
		Optional<BigDecimal> minY = getBigDecimal(tag, "min_y");
		Optional<BigDecimal> minZ = getBigDecimal(tag, "min_z");
		Optional<BigDecimal> maxX = getBigDecimal(tag, "max_x");
		Optional<BigDecimal> maxY = getBigDecimal(tag, "max_y");
		Optional<BigDecimal> maxZ = getBigDecimal(tag, "max_z");
		if (minX.isEmpty() || minY.isEmpty() || minZ.isEmpty()
			|| maxX.isEmpty() || maxY.isEmpty() || maxZ.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new BigAABB(minX.get(), minY.get(), minZ.get(), maxX.get(), maxY.get(), maxZ.get()));
	}
}
