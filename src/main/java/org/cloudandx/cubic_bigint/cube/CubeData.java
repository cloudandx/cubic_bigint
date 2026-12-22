package org.cloudandx.cubic_bigint.cube;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.nbt.CompoundTag;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;

/**
 * 16x16x16 cube holding blocks, 4x4x4 biomes, block/sky light (defaulting to 0), and block entity tags.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class CubeData<B, M> {
	public static final int BIOME_SIDE = 4;
	public static final int BIOME_VOLUME = BIOME_SIDE * BIOME_SIDE * BIOME_SIDE;

	private final CubePos pos;
	private final B emptyBlock;
	private final PalettedStorage<B> blocks;
	private final PalettedStorage<M> biomes;
	private final NibbleCube blockLight;
	private final NibbleCube skyLight;
	private final Map<Integer, CompoundTag> blockEntities;

	private CubeStatus status;
	private long inhabitedTime;
	private int nonEmptyBlockCount;
	private boolean dirty;

	public CubeData(CubePos pos, B emptyBlock, M defaultBiome) {
		this(
			pos,
			emptyBlock,
			new PalettedStorage<>(BigMath.CUBE_VOLUME, emptyBlock),
			new PalettedStorage<>(BIOME_VOLUME, defaultBiome),
			new NibbleCube(0),
			new NibbleCube(0),
			new HashMap<>(),
			CubeStatus.EMPTY,
			0L,
			0,
			false
		);
	}

	CubeData(
		CubePos pos,
		B emptyBlock,
		PalettedStorage<B> blocks,
		PalettedStorage<M> biomes,
		NibbleCube blockLight,
		NibbleCube skyLight,
		Map<Integer, CompoundTag> blockEntities,
		CubeStatus status,
		long inhabitedTime,
		int nonEmptyBlockCount,
		boolean dirty
	) {
		this.pos = Objects.requireNonNull(pos, "pos");
		this.emptyBlock = Objects.requireNonNull(emptyBlock, "emptyBlock");
		this.blocks = Objects.requireNonNull(blocks, "blocks");
		this.biomes = Objects.requireNonNull(biomes, "biomes");
		this.blockLight = Objects.requireNonNull(blockLight, "blockLight");
		this.skyLight = Objects.requireNonNull(skyLight, "skyLight");
		this.blockEntities = Objects.requireNonNull(blockEntities, "blockEntities");
		this.status = Objects.requireNonNull(status, "status");
		this.inhabitedTime = inhabitedTime;
		this.nonEmptyBlockCount = nonEmptyBlockCount;
		this.dirty = dirty;
	}

	public CubePos pos() {
		return pos;
	}

	public B emptyBlock() {
		return emptyBlock;
	}

	public CubeStatus status() {
		return status;
	}

	public void setStatus(CubeStatus status) {
		Objects.requireNonNull(status, "status");
		if (this.status != status) {
			this.status = status;
			this.dirty = true;
		}
	}

	public long inhabitedTime() {
		return inhabitedTime;
	}

	public void setInhabitedTime(long inhabitedTime) {
		if (this.inhabitedTime != inhabitedTime) {
			this.inhabitedTime = inhabitedTime;
			this.dirty = true;
		}
	}

	public int nonEmptyBlockCount() {
		return nonEmptyBlockCount;
	}

	public boolean isEmpty() {
		return nonEmptyBlockCount == 0;
	}

	public boolean isDirty() {
		return dirty;
	}

	public void markDirty() {
		this.dirty = true;
	}

	public void clearDirty() {
		this.dirty = false;
	}

	public B getBlock(int localX, int localY, int localZ) {
		return blocks.get(BigMath.localIndex(localX, localY, localZ));
	}

	public B getBlockByIndex(int localIndex) {
		return blocks.get(localIndex);
	}

	public B setBlock(int localX, int localY, int localZ, B state) {
		return setBlockByIndex(BigMath.localIndex(localX, localY, localZ), state);
	}

	public B setBlockByIndex(int localIndex, B state) {
		Objects.requireNonNull(state, "state");
		B previous = blocks.set(localIndex, state);
		if (!previous.equals(state)) {
			boolean wasEmpty = previous.equals(emptyBlock);
			boolean nowEmpty = state.equals(emptyBlock);
			if (wasEmpty && !nowEmpty) {
				nonEmptyBlockCount++;
			} else if (!wasEmpty && nowEmpty) {
				nonEmptyBlockCount--;
			}
			dirty = true;
		}
		return previous;
	}

	/**
	 * Fills all 4096 blocks with state and clears all block entity tags.
	 */
	public void fillBlocks(B state) {
		Objects.requireNonNull(state, "state");
		blocks.fill(state);
		blockEntities.clear();
		nonEmptyBlockCount = state.equals(emptyBlock) ? 0 : BigMath.CUBE_VOLUME;
		dirty = true;
	}

	public M getBiome(int biomeX, int biomeY, int biomeZ) {
		return biomes.get(biomeIndex(biomeX, biomeY, biomeZ));
	}

	public M getBiomeAtBlock(int localX, int localY, int localZ) {
		BigMath.localIndex(localX, localY, localZ);
		return biomes.get(biomeIndex(localX >>> 2, localY >>> 2, localZ >>> 2));
	}

	public M setBiome(int biomeX, int biomeY, int biomeZ, M biome) {
		Objects.requireNonNull(biome, "biome");
		M previous = biomes.set(biomeIndex(biomeX, biomeY, biomeZ), biome);
		if (!previous.equals(biome)) {
			dirty = true;
		}
		return previous;
	}

	public void fillBiomes(M biome) {
		Objects.requireNonNull(biome, "biome");
		biomes.fill(biome);
		dirty = true;
	}

	public int getBlockLight(int localX, int localY, int localZ) {
		return blockLight.get(localX, localY, localZ);
	}

	public int setBlockLight(int localX, int localY, int localZ, int level) {
		int previous = blockLight.set(localX, localY, localZ, level);
		if (previous != level) {
			dirty = true;
		}
		return previous;
	}

	public int getSkyLight(int localX, int localY, int localZ) {
		return skyLight.get(localX, localY, localZ);
	}

	public int setSkyLight(int localX, int localY, int localZ, int level) {
		int previous = skyLight.set(localX, localY, localZ, level);
		if (previous != level) {
			dirty = true;
		}
		return previous;
	}

	public PalettedStorage<B> blockStorage() {
		return blocks;
	}

	public PalettedStorage<M> biomeStorage() {
		return biomes;
	}

	public NibbleCube blockLightStorage() {
		return blockLight;
	}

	public NibbleCube skyLightStorage() {
		return skyLight;
	}

	public Optional<CompoundTag> getBlockEntityTag(int localX, int localY, int localZ) {
		CompoundTag tag = blockEntities.get(BigMath.localIndex(localX, localY, localZ));
		return tag == null ? Optional.empty() : Optional.of(tag.copy());
	}

	public void setBlockEntityTag(int localX, int localY, int localZ, CompoundTag tag) {
		Objects.requireNonNull(tag, "tag");
		blockEntities.put(BigMath.localIndex(localX, localY, localZ), tag.copy());
		dirty = true;
	}

	public boolean removeBlockEntityTag(int localX, int localY, int localZ) {
		boolean removed = blockEntities.remove(BigMath.localIndex(localX, localY, localZ)) != null;
		if (removed) {
			dirty = true;
		}
		return removed;
	}

	public Map<Integer, CompoundTag> blockEntitiesView() {
		return Collections.unmodifiableMap(blockEntities);
	}

	public void compact() {
		blocks.compact();
		biomes.compact();
		blockLight.compact();
		skyLight.compact();
	}

	public int recalculateNonEmptyBlockCount() {
		if (blocks.isUniform()) {
			nonEmptyBlockCount = blocks.get(0).equals(emptyBlock) ? 0 : BigMath.CUBE_VOLUME;
			return nonEmptyBlockCount;
		}
		int count = 0;
		for (int i = 0; i < BigMath.CUBE_VOLUME; i++) {
			if (!blocks.get(i).equals(emptyBlock)) {
				count++;
			}
		}
		nonEmptyBlockCount = count;
		return count;
	}

	public static int biomeIndex(int biomeX, int biomeY, int biomeZ) {
		if (((biomeX | biomeY | biomeZ) & ~3) != 0) {
			throw new IllegalArgumentException(
				"Biome coordinates out of range [0, 3]: (" + biomeX + ", " + biomeY + ", " + biomeZ + ")"
			);
		}
		return (biomeY << 4) | (biomeZ << 2) | biomeX;
	}
}
