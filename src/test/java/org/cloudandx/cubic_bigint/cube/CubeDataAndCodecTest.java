package org.cloudandx.cubic_bigint.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigInteger;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.junit.jupiter.api.Test;

class CubeDataAndCodecTest {
	private static final PalettedStorage.ValueCodec<String> UTF_CODEC = new PalettedStorage.ValueCodec<>() {
		@Override
		public void write(DataOutput out, String value) throws IOException {
			out.writeUTF(value);
		}

		@Override
		public String read(DataInput in) throws IOException {
			return in.readUTF();
		}
	};

	private static final CubeCodec<String, String> CUBE_CODEC = new CubeCodec<>("minecraft:air", UTF_CODEC, UTF_CODEC);

	@Test
	void defaultsAreEmptyDarkAndTrackBlockCountsAccurately() {
		CubeData<String, String> cube = new CubeData<>(CubePos.ZERO, "minecraft:air", "minecraft:plains");
		assertTrue(cube.isEmpty());
		assertEquals(0, cube.nonEmptyBlockCount());
		assertEquals(0, cube.getBlockLight(8, 8, 8));
		assertEquals(0, cube.getSkyLight(8, 8, 8));
		assertFalse(cube.isDirty());

		cube.setBlock(1, 2, 3, "minecraft:stone");
		assertEquals(1, cube.nonEmptyBlockCount());
		assertFalse(cube.isEmpty());
		assertTrue(cube.isDirty());

		cube.setBlock(1, 2, 3, "minecraft:deepslate");
		assertEquals(1, cube.nonEmptyBlockCount());

		cube.setBlock(1, 2, 3, "minecraft:air");
		assertEquals(0, cube.nonEmptyBlockCount());
		assertTrue(cube.isEmpty());

		cube.setBiome(3, 2, 1, "minecraft:deep_dark");
		assertEquals("minecraft:deep_dark", cube.getBiomeAtBlock(15, 11, 7));
		assertEquals("minecraft:plains", cube.getBiomeAtBlock(0, 0, 0));
	}

	@Test
	void codecRoundTripsViaBytesAndByteBufAtExtremeCoordinates() throws IOException {
		BigInteger huge = BigInteger.TEN.pow(300);
		CubePos pos = CubePos.of(huge, huge.negate(), BigInteger.valueOf(-42));
		CubeData<String, String> cube = new CubeData<>(pos, "minecraft:air", "minecraft:plains");
		cube.setStatus(CubeStatus.FULL);
		cube.setInhabitedTime(987654321L);
		cube.setBlock(0, 0, 0, "minecraft:bedrock");
		cube.setBlock(5, 6, 7, "minecraft:chest");
		cube.setBlock(15, 15, 15, "minecraft:glowstone");
		cube.setBiome(1, 2, 3, "minecraft:lush_caves");
		cube.setBlockLight(15, 15, 15, 15);
		cube.setSkyLight(8, 15, 8, 12);

		CompoundTag chestTag = new CompoundTag();
		chestTag.putString("id", "minecraft:chest");
		chestTag.putInt("Items", 4);
		cube.setBlockEntityTag(5, 6, 7, chestTag);
		// Mutating original tag after insertion must not leak into cube state.
		chestTag.putInt("Items", 999);

		byte[] bytes = CUBE_CODEC.encodeToBytes(cube);
		CubeData<String, String> decodedBytes = CUBE_CODEC.decodeFromBytes(bytes);
		assertCubeMatches(cube, decodedBytes);

		ByteBuf buf = Unpooled.buffer();
		try {
			CUBE_CODEC.writeToByteBuf(buf, cube);
			CubeData<String, String> decodedNet = CUBE_CODEC.readFromByteBuf(buf);
			assertEquals(0, buf.readableBytes());
			assertCubeMatches(cube, decodedNet);
		} finally {
			buf.release();
		}
	}

	@Test
	void corruptPayloadMagicThrowsIOException() {
		byte[] garbage = {0x00, 0x01, 0x02, 0x03, 0x04, 0x05};
		assertThrows(IOException.class, () -> CUBE_CODEC.decodeFromBytes(garbage));
	}

	private static void assertCubeMatches(CubeData<String, String> expected, CubeData<String, String> actual) {
		assertEquals(expected.pos(), actual.pos());
		assertEquals(expected.status(), actual.status());
		assertEquals(expected.inhabitedTime(), actual.inhabitedTime());
		assertEquals(expected.nonEmptyBlockCount(), actual.nonEmptyBlockCount());
		assertEquals("minecraft:bedrock", actual.getBlock(0, 0, 0));
		assertEquals("minecraft:chest", actual.getBlock(5, 6, 7));
		assertEquals("minecraft:glowstone", actual.getBlock(15, 15, 15));
		assertEquals("minecraft:air", actual.getBlock(8, 8, 8));
		assertEquals("minecraft:lush_caves", actual.getBiome(1, 2, 3));
		assertEquals(15, actual.getBlockLight(15, 15, 15));
		assertEquals(12, actual.getSkyLight(8, 15, 8));
		assertEquals(0, actual.getSkyLight(0, 0, 0));

		CompoundTag decodedChest = actual.getBlockEntityTag(5, 6, 7).orElseThrow();
		assertEquals("minecraft:chest", decodedChest.getString("id").orElseThrow());
		assertEquals(4, decodedChest.getInt("Items").orElseThrow());
	}
}
