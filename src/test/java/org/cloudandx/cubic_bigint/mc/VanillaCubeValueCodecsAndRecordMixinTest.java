package org.cloudandx.cubic_bigint.mc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeCodec;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.CubeStatus;
import org.cloudandx.cubic_bigint.mixin.chunk.SerializableChunkDataMixin;
import org.cloudandx.cubic_bigint.mixin.network.ClientboundLightUpdatePacketDataMixin;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VanillaCubeValueCodecsAndRecordMixinTest {
	@BeforeAll
	static void bootstrapMinecraftRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void blockStateCodecRoundTripsBothStringTagAndCompoundTagStates() throws Exception {
		BlockState statelessStone = Blocks.STONE.defaultBlockState();
		BlockState statelessAir = Blocks.AIR.defaultBlockState();
		BlockState statefulFurnace = Blocks.FURNACE.defaultBlockState()
			.setValue(FurnaceBlock.FACING, Direction.EAST)
			.setValue(FurnaceBlock.LIT, true);

		Tag stoneTag = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, statelessStone).getOrThrow();
		Tag furnaceTag = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, statefulFurnace).getOrThrow();
		assertTrue(stoneTag instanceof StringTag, "Expected StringTag for stateless block in 26.4.1, got " + stoneTag.getClass());
		assertTrue(furnaceTag instanceof CompoundTag, "Expected CompoundTag for stateful block, got " + furnaceTag.getClass());

		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(outBytes)) {
			VanillaCubeValueCodecs.BLOCK_STATE_CODEC.write(out, statelessAir);
			VanillaCubeValueCodecs.BLOCK_STATE_CODEC.write(out, statelessStone);
			VanillaCubeValueCodecs.BLOCK_STATE_CODEC.write(out, statefulFurnace);
		}

		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(outBytes.toByteArray()))) {
			assertEquals(statelessAir, VanillaCubeValueCodecs.BLOCK_STATE_CODEC.read(in));
			assertEquals(statelessStone, VanillaCubeValueCodecs.BLOCK_STATE_CODEC.read(in));
			assertEquals(statefulFurnace, VanillaCubeValueCodecs.BLOCK_STATE_CODEC.read(in));
		}
	}

	@Test
	void fullVanillaCubeCodecRoundTripsStatelessAndStatefulBlocksWithBiomes() throws Exception {
		CubeCodec<BlockState, ResourceKey<Biome>> codec = VanillaCubeValueCodecs.createCubeCodec();
		ResourceKey<Biome> plains = ResourceKey.create(Registries.BIOME, Identifier.withDefaultNamespace("plains"));
		CubeData<BlockState, ResourceKey<Biome>> cube = new CubeData<>(
			CubePos.of(123456789L, 30L, -987654321L),
			Blocks.AIR.defaultBlockState(),
			plains
		);
		cube.setStatus(CubeStatus.FULL);
		cube.setBlock(0, 0, 0, Blocks.STONE.defaultBlockState());
		cube.setBlock(1, 2, 3, Blocks.TORCH.defaultBlockState());
		BlockState litFurnace = Blocks.FURNACE.defaultBlockState()
			.setValue(FurnaceBlock.FACING, Direction.SOUTH)
			.setValue(FurnaceBlock.LIT, true);
		cube.setBlock(4, 5, 6, litFurnace);

		byte[] encoded = codec.encodeToBytes(cube);
		CubeData<BlockState, ResourceKey<Biome>> decoded = codec.decodeFromBytes(encoded);

		assertEquals(cube.pos(), decoded.pos());
		assertEquals(CubeStatus.FULL, decoded.status());
		assertEquals(Blocks.STONE.defaultBlockState(), decoded.getBlock(0, 0, 0));
		assertEquals(Blocks.TORCH.defaultBlockState(), decoded.getBlock(1, 2, 3));
		assertEquals(litFurnace, decoded.getBlock(4, 5, 6));
		assertEquals(Blocks.AIR.defaultBlockState(), decoded.getBlock(15, 15, 15));
		assertEquals(plains, decoded.getBiome(0, 0, 0));
	}

	@Test
	@SuppressWarnings("unchecked")
	void lightPacketExtraListCodecHandlesNullEmptyAndPopulatedLists() throws Exception {
		Method writeMethod = ClientboundLightUpdatePacketDataMixin.class.getDeclaredMethod(
			"cubicBigInt$writeExtraList",
			ByteBuf.class,
			List.class
		);
		Method readMethod = ClientboundLightUpdatePacketDataMixin.class.getDeclaredMethod(
			"cubicBigInt$readExtraList",
			ByteBuf.class
		);
		writeMethod.setAccessible(true);
		readMethod.setAccessible(true);

		ByteBuf buf = Unpooled.buffer();
		try {
			// Null list (uninitialized record @Unique field) must encode cleanly as 0 entries.
			writeMethod.invoke(null, buf, null);
			List<CubicLightPacketAccess.ExtraLightEntry> fromNull =
				(List<CubicLightPacketAccess.ExtraLightEntry>) readMethod.invoke(null, buf);
			assertTrue(fromNull.isEmpty());

			// Populated list with both null-data (all-zero) and full 2048-byte DataLayer entries.
			byte[] sample = new byte[DataLayer.SIZE];
			sample[0] = (byte) 0xF0;
			sample[DataLayer.SIZE - 1] = (byte) 0x0E;
			List<CubicLightPacketAccess.ExtraLightEntry> entries = List.of(
				new CubicLightPacketAccess.ExtraLightEntry(-10, null),
				new CubicLightPacketAccess.ExtraLightEntry(30, sample)
			);
			writeMethod.invoke(null, buf, entries);
			List<CubicLightPacketAccess.ExtraLightEntry> decoded =
				(List<CubicLightPacketAccess.ExtraLightEntry>) readMethod.invoke(null, buf);

			assertEquals(2, decoded.size());
			assertEquals(-10, decoded.get(0).sectionY());
			assertNull(decoded.get(0).data());
			assertEquals(30, decoded.get(1).sectionY());
			assertNotNull(decoded.get(1).data());
			assertArrayEquals(sample, decoded.get(1).data());
			assertEquals(0, buf.readableBytes());
		} finally {
			buf.release();
		}
	}

	@Test
	void recordMixinsKeepInstanceFieldsNullableSafe() {
		for (Class<?> mixinClass : new Class<?>[]{
			ClientboundLightUpdatePacketDataMixin.class,
			SerializableChunkDataMixin.class
		}) {
			for (Field field : mixinClass.getDeclaredFields()) {
				if (Modifier.isStatic(field.getModifiers())) {
					continue;
				}
				if (field.getName().startsWith("cubicBigInt$")) {
					assertTrue(
						!Modifier.isFinal(field.getModifiers()),
						"Record mixin field should not rely on final inline initializer: " + mixinClass.getSimpleName() + "." + field.getName()
					);
				}
			}
		}
	}
}
