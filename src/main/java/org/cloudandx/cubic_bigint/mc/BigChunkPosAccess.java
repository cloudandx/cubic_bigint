package org.cloudandx.cubic_bigint.mc;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.world.level.ChunkPos;

/** Duck interface for accessing BigInteger coordinates on ChunkPos. */
public interface BigChunkPosAccess {
	boolean cubicBigInt$hasBigCoords();

	BigInteger cubicBigInt$getBigX();

	BigInteger cubicBigInt$getBigZ();

	void cubicBigInt$setBigCoords(BigInteger x, BigInteger z);

	static BigChunkPosAccess of(ChunkPos pos) {
		Objects.requireNonNull(pos, "pos");
		return (BigChunkPosAccess) (Object) pos;
	}

	static ChunkPos createChunkPos(BigInteger x, BigInteger z) {
		ChunkPos pos = new ChunkPos(x.intValue(), z.intValue());
		((BigChunkPosAccess) (Object) pos).cubicBigInt$setBigCoords(x, z);
		return pos;
	}
}
