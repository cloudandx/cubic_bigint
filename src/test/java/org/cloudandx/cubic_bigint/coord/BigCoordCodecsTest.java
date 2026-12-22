package org.cloudandx.cubic_bigint.coord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.VarInt;
import org.junit.jupiter.api.Test;

class BigCoordCodecsTest {
	@Test
	void streamCodecsRoundTripExtremeCoordinates() {
		BigInteger huge = BigInteger.TEN.pow(300).add(BigInteger.valueOf(123456789L));
		BigDecimal hugeDec = new BigDecimal(huge).add(new BigDecimal("0.000000123456"));

		CubePos cube = CubePos.of(huge, huge.negate(), BigInteger.ZERO);
		BigBlockPos block = BigBlockPos.of(huge.negate(), BigInteger.valueOf(-1), huge);
		BigVec3 vec = BigVec3.of(hugeDec, hugeDec.negate(), new BigDecimal("0.5"));
		BigAABB box = BigAABB.ofSize(vec, new BigDecimal("0.6"), new BigDecimal("1.8"), new BigDecimal("0.6"));

		ByteBuf buf = Unpooled.buffer();
		try {
			BigCoordCodecs.CUBE_POS_STREAM_CODEC.encode(buf, cube);
			BigCoordCodecs.BIG_BLOCK_POS_STREAM_CODEC.encode(buf, block);
			BigCoordCodecs.BIG_VEC3_STREAM_CODEC.encode(buf, vec);
			BigCoordCodecs.BIG_AABB_STREAM_CODEC.encode(buf, box);

			assertEquals(cube, BigCoordCodecs.CUBE_POS_STREAM_CODEC.decode(buf));
			assertEquals(block, BigCoordCodecs.BIG_BLOCK_POS_STREAM_CODEC.decode(buf));
			assertEquals(vec, BigCoordCodecs.BIG_VEC3_STREAM_CODEC.decode(buf));
			assertEquals(box, BigCoordCodecs.BIG_AABB_STREAM_CODEC.decode(buf));
			assertEquals(0, buf.readableBytes());
		} finally {
			buf.release();
		}
	}

	@Test
	void streamCodecRejectsOversizedOrZeroLengthPayload() {
		ByteBuf zeroLen = Unpooled.buffer();
		try {
			VarInt.write(zeroLen, 0);
			assertThrows(DecoderException.class, () -> BigCoordCodecs.readBigInteger(zeroLen));
		} finally {
			zeroLen.release();
		}

		ByteBuf tooLarge = Unpooled.buffer();
		try {
			VarInt.write(tooLarge, BigCoordCodecs.MAX_NETWORK_BIG_INT_BYTES + 1);
			assertThrows(DecoderException.class, () -> BigCoordCodecs.readBigInteger(tooLarge));
		} finally {
			tooLarge.release();
		}
	}

	@Test
	void dfuCodecsRoundTripViaJsonAndNbt() {
		BigInteger huge = BigInteger.TEN.pow(150).negate();
		CubePos cube = CubePos.of(huge, BigInteger.valueOf(42), huge.negate());
		BigVec3 vec = BigVec3.of(new BigDecimal(huge).add(new BigDecimal("0.25")), BigDecimal.ZERO, new BigDecimal("12.5"));
		BigAABB box = BigAABB.fromCorners(vec, vec.add(1.0, 2.0, 3.0));

		var cubeJson = BigCoordCodecs.CUBE_POS_CODEC.encodeStart(JsonOps.INSTANCE, cube).getOrThrow();
		assertEquals(cube, BigCoordCodecs.CUBE_POS_CODEC.parse(JsonOps.INSTANCE, cubeJson).getOrThrow());

		var vecNbt = BigCoordCodecs.BIG_VEC3_CODEC.encodeStart(NbtOps.INSTANCE, vec).getOrThrow();
		assertEquals(vec, BigCoordCodecs.BIG_VEC3_CODEC.parse(NbtOps.INSTANCE, vecNbt).getOrThrow());

		var boxJson = BigCoordCodecs.BIG_AABB_CODEC.encodeStart(JsonOps.INSTANCE, box).getOrThrow();
		assertEquals(box, BigCoordCodecs.BIG_AABB_CODEC.parse(JsonOps.INSTANCE, boxJson).getOrThrow());

		assertTrue(BigCoordCodecs.BIG_INTEGER_CODEC.parse(JsonOps.INSTANCE, JsonOps.INSTANCE.createString("not_a_number")).isError());
	}

	@Test
	void nbtTagAndDataStreamHelpersRoundTrip() throws IOException {
		BigInteger huge = BigInteger.TEN.pow(200);
		CubePos cube = CubePos.of(huge, huge.negate(), BigInteger.ONE);
		BigBlockPos block = BigBlockPos.of(huge.negate(), BigInteger.ZERO, huge);
		BigVec3 vec = BigVec3.of(new BigDecimal(huge).add(new BigDecimal("0.125")), new BigDecimal("-99.75"), BigDecimal.ZERO);
		BigAABB box = BigAABB.unitCube(block);

		CompoundTag cubeTag = BigCoordCodecs.writeCubePosTag(cube);
		assertEquals(cube, BigCoordCodecs.readCubePosTag(cubeTag).orElseThrow());

		CompoundTag blockTag = BigCoordCodecs.writeBigBlockPosTag(block);
		assertEquals(block, BigCoordCodecs.readBigBlockPosTag(blockTag).orElseThrow());

		CompoundTag vecTag = BigCoordCodecs.writeBigVec3Tag(vec);
		assertEquals(vec, BigCoordCodecs.readBigVec3Tag(vecTag).orElseThrow());

		CompoundTag boxTag = BigCoordCodecs.writeBigAABBTag(box);
		assertEquals(box, BigCoordCodecs.readBigAABBTag(boxTag).orElseThrow());

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			BigCoordCodecs.writeCubePos(dos, cube);
		}
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
			assertEquals(cube, BigCoordCodecs.readCubePos(dis));
		}
	}
}
