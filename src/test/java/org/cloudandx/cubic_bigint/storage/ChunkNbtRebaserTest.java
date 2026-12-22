package org.cloudandx.cubic_bigint.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.junit.jupiter.api.Test;

class ChunkNbtRebaserTest {
	@Test
	void shiftsStructureReferencesStartsBlockEntitiesTicksAndEntitiesAcrossOrigins() {
		// Saved chunk at local (25, 44) under originA = (134217696, 0, -32) -> world (134217721, 12)
		// referencing a mineshaft at local (27, 40) (chessboard distance 4 <= 8).
		BigOriginAnchor originA = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(134_217_696L),
			BigInteger.ZERO,
			BigInteger.valueOf(-32L)
		);
		// Reloaded under originB = (134217664, 0, 0) -> same world chunk is now local (57, 12)!
		BigOriginAnchor originB = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(134_217_664L),
			BigInteger.ZERO,
			BigInteger.ZERO
		);

		CompoundTag chunkTag = new CompoundTag();
		chunkTag.putInt("xPos", 25);
		chunkTag.putInt("zPos", 44);
		ChunkNbtRebaser.tagOnWrite(chunkTag, new ChunkPos(25, 44), originA);

		// Structure References + Starts (reproducing the exact Mineshaft warning scenario).
		CompoundTag structures = new CompoundTag();
		CompoundTag refs = new CompoundTag();
		refs.putLongArray("minecraft:mineshaft", new long[]{ChunkPos.pack(27, 40)});
		structures.put("References", refs);

		CompoundTag starts = new CompoundTag();
		CompoundTag mineshaftStart = new CompoundTag();
		mineshaftStart.putInt("ChunkX", 25);
		mineshaftStart.putInt("ChunkZ", 44);
		ListTag children = new ListTag();
		CompoundTag piece = new CompoundTag();
		piece.putIntArray("BB", new int[]{400, 20, 704, 415, 30, 719});
		children.add(piece);
		mineshaftStart.put("Children", children);
		starts.put("minecraft:mineshaft", mineshaftStart);
		structures.put("starts", starts);
		chunkTag.put("structures", structures);

		// Block entity, tick, and entity.
		ListTag blockEntities = new ListTag();
		CompoundTag chest = new CompoundTag();
		chest.putInt("x", 405);
		chest.putInt("y", 64);
		chest.putInt("z", 710);
		blockEntities.add(chest);
		chunkTag.put("block_entities", blockEntities);

		ListTag blockTicks = new ListTag();
		CompoundTag tick = new CompoundTag();
		tick.putInt("x", 401);
		tick.putInt("y", 65);
		tick.putInt("z", 705);
		blockTicks.add(tick);
		chunkTag.put("block_ticks", blockTicks);

		ListTag entities = new ListTag();
		CompoundTag pig = new CompoundTag();
		ListTag posList = new ListTag();
		posList.add(DoubleTag.valueOf(402.5));
		posList.add(DoubleTag.valueOf(66.0));
		posList.add(DoubleTag.valueOf(706.25));
		pig.put("Pos", posList);
		entities.add(pig);
		chunkTag.put("entities", entities);

		// Rebase on read under originB at target local pos (57, 12).
		ChunkPos newLocalPos = new ChunkPos(57, 12);
		ChunkNbtRebaser.rebaseOnRead(chunkTag, newLocalPos, originB);

		assertEquals(57, chunkTag.getIntOr("xPos", -1));
		assertEquals(12, chunkTag.getIntOr("zPos", -1));

		// Mineshaft reference shifted from (27, 40) by (+32, -32) -> (59, 8), distance to (57, 12) = 4 <= 8!
		long[] shiftedRefs = chunkTag.getCompoundOrEmpty("structures")
			.getCompoundOrEmpty("References")
			.getLongArray("minecraft:mineshaft")
			.orElseThrow();
		ChunkPos refPos = ChunkPos.unpack(shiftedRefs[0]);
		assertEquals(new ChunkPos(59, 8), refPos);
		assertTrue(refPos.getChessboardDistance(newLocalPos) <= 8);

		// Structure start ChunkX/ChunkZ and piece BB shifted by (+32, -32) chunks / (+512, -512) blocks.
		CompoundTag shiftedStart = chunkTag.getCompoundOrEmpty("structures")
			.getCompoundOrEmpty("starts")
			.getCompoundOrEmpty("minecraft:mineshaft");
		assertEquals(57, shiftedStart.getIntOr("ChunkX", -1));
		assertEquals(12, shiftedStart.getIntOr("ChunkZ", -1));
		int[] shiftedBb = shiftedStart.getListOrEmpty("Children").getCompound(0).orElseThrow()
			.getIntArray("BB").orElseThrow();
		assertArrayEquals(new int[]{912, 20, 192, 927, 30, 207}, shiftedBb);

		// Block entity, tick, and entity shifted by (+512, -512).
		CompoundTag shiftedChest = chunkTag.getListOrEmpty("block_entities").getCompound(0).orElseThrow();
		assertEquals(917, shiftedChest.getIntOr("x", -1));
		assertEquals(198, shiftedChest.getIntOr("z", -1));

		CompoundTag shiftedTick = chunkTag.getListOrEmpty("block_ticks").getCompound(0).orElseThrow();
		assertEquals(913, shiftedTick.getIntOr("x", -1));
		assertEquals(193, shiftedTick.getIntOr("z", -1));

		ListTag shiftedPigPos = chunkTag.getListOrEmpty("entities").getCompound(0).orElseThrow()
			.getListOrEmpty("Pos");
		assertEquals(914.5, ((DoubleTag) shiftedPigPos.get(0)).doubleValue(), 1.0E-9);
		assertEquals(66.0, ((DoubleTag) shiftedPigPos.get(1)).doubleValue(), 1.0E-9);
		assertEquals(194.25, ((DoubleTag) shiftedPigPos.get(2)).doubleValue(), 1.0E-9);
	}
}
