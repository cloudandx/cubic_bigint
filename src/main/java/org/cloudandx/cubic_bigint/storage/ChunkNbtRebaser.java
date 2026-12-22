package org.cloudandx.cubic_bigint.storage;

import java.io.IOException;
import java.math.BigInteger;
import java.util.Optional;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;

/**
 * Rewrites local chunk-relative NBT coordinates (xPos/zPos, structures, block entities, ticks,
 * and entities) when a chunk or entity section is loaded under a different BigOriginAnchor.
 */
public final class ChunkNbtRebaser {
	public static final String REAL_X_TAG = "cubic_bigint_real_x";
	public static final String REAL_Z_TAG = "cubic_bigint_real_z";
	public static final String ORIGIN_X_TAG = "cubic_bigint_origin_x";
	public static final String ORIGIN_Y_TAG = "cubic_bigint_origin_y";
	public static final String ORIGIN_Z_TAG = "cubic_bigint_origin_z";
	public static final String REAL_X_BYTES_TAG = "cubic_bigint_real_x_bytes";
	public static final String REAL_Z_BYTES_TAG = "cubic_bigint_real_z_bytes";
	public static final String ORIGIN_X_BYTES_TAG = "cubic_bigint_origin_x_bytes";
	public static final String ORIGIN_Y_BYTES_TAG = "cubic_bigint_origin_y_bytes";
	public static final String ORIGIN_Z_BYTES_TAG = "cubic_bigint_origin_z_bytes";
	public static final String REAL_X_SPARSE_TAG = "cubic_bigint_real_x_sparse";
	public static final String REAL_Z_SPARSE_TAG = "cubic_bigint_real_z_sparse";
	public static final String ORIGIN_X_SPARSE_TAG = "cubic_bigint_origin_x_sparse";
	public static final String ORIGIN_Y_SPARSE_TAG = "cubic_bigint_origin_y_sparse";
	public static final String ORIGIN_Z_SPARSE_TAG = "cubic_bigint_origin_z_sparse";

	// DataOutput.writeUTF caps strings at 65,535 bytes (~199,000 bits -> ~60,000 decimal digits).
	private static final int MAX_UTF_SAFE_BITS = 190_000;

	private ChunkNbtRebaser() {
	}

	public static void tagOnWrite(CompoundTag tag, ChunkPos localPos, BigOriginAnchor origin) {
		if (origin.isZero()) {
			return;
		}
		if (origin.isSparseOnly()) {
			putSparseCoord(tag, REAL_X_TAG, REAL_X_BYTES_TAG, REAL_X_SPARSE_TAG, origin.toWorldSparseChunkX(localPos.x()));
			putSparseCoord(tag, REAL_Z_TAG, REAL_Z_BYTES_TAG, REAL_Z_SPARSE_TAG, origin.toWorldSparseChunkZ(localPos.z()));
			putSparseCoord(tag, ORIGIN_X_TAG, ORIGIN_X_BYTES_TAG, ORIGIN_X_SPARSE_TAG, origin.sparseOriginChunkX());
			if (!origin.sparseOriginChunkY().isZero()) {
				putSparseCoord(tag, ORIGIN_Y_TAG, ORIGIN_Y_BYTES_TAG, ORIGIN_Y_SPARSE_TAG, origin.sparseOriginChunkY());
			} else {
				tag.remove(ORIGIN_Y_TAG);
				tag.remove(ORIGIN_Y_BYTES_TAG);
				tag.remove(ORIGIN_Y_SPARSE_TAG);
			}
			putSparseCoord(tag, ORIGIN_Z_TAG, ORIGIN_Z_BYTES_TAG, ORIGIN_Z_SPARSE_TAG, origin.sparseOriginChunkZ());
			return;
		}
		tag.remove(REAL_X_SPARSE_TAG);
		tag.remove(REAL_Z_SPARSE_TAG);
		tag.remove(ORIGIN_X_SPARSE_TAG);
		tag.remove(ORIGIN_Y_SPARSE_TAG);
		tag.remove(ORIGIN_Z_SPARSE_TAG);
		BigInteger realX = origin.toWorldChunkX(localPos.x());
		BigInteger realZ = origin.toWorldChunkZ(localPos.z());
		putBigCoord(tag, REAL_X_TAG, REAL_X_BYTES_TAG, realX, null);
		putBigCoord(tag, REAL_Z_TAG, REAL_Z_BYTES_TAG, realZ, null);
		putBigCoord(tag, ORIGIN_X_TAG, ORIGIN_X_BYTES_TAG, origin.originChunkX(), origin.originChunkX().bitLength() <= MAX_UTF_SAFE_BITS ? origin.originChunkXString() : null);
		if (origin.originChunkY().signum() != 0) {
			putBigCoord(tag, ORIGIN_Y_TAG, ORIGIN_Y_BYTES_TAG, origin.originChunkY(), origin.originChunkY().bitLength() <= MAX_UTF_SAFE_BITS ? origin.originChunkYString() : null);
		} else {
			tag.remove(ORIGIN_Y_TAG);
			tag.remove(ORIGIN_Y_BYTES_TAG);
		}
		putBigCoord(tag, ORIGIN_Z_TAG, ORIGIN_Z_BYTES_TAG, origin.originChunkZ(), origin.originChunkZ().bitLength() <= MAX_UTF_SAFE_BITS ? origin.originChunkZString() : null);
	}

	private static void putSparseCoord(
		CompoundTag tag,
		String stringKey,
		String bytesKey,
		String sparseKey,
		SparseBigInt value
	) {
		tag.remove(stringKey);
		tag.remove(bytesKey);
		tag.putByteArray(sparseKey, value.toCanonicalBytes());
	}

	private static void putBigCoord(
		CompoundTag tag,
		String stringKey,
		String bytesKey,
		BigInteger value,
		String precomputedDecimal
	) {
		if (value.bitLength() > MAX_UTF_SAFE_BITS) {
			tag.remove(stringKey);
			tag.putByteArray(bytesKey, value.toByteArray());
		} else {
			tag.remove(bytesKey);
			tag.putString(stringKey, precomputedDecimal != null ? precomputedDecimal : value.toString());
		}
	}

	private static Optional<SparseBigInt> readSparseCoord(
		CompoundTag tag,
		String stringKey,
		String bytesKey,
		String sparseKey
	) throws IOException {
		Optional<byte[]> sparseBytes = tag.getByteArray(sparseKey);
		if (sparseBytes.isPresent() && sparseBytes.get().length > 0) {
			return Optional.of(SparseBigInt.fromCanonicalBytes(sparseBytes.get()));
		}
		Optional<byte[]> bytes = tag.getByteArray(bytesKey);
		if (bytes.isPresent() && bytes.get().length > 0) {
			return Optional.of(SparseBigInt.of(new BigInteger(bytes.get())));
		}
		Optional<String> text = tag.getString(stringKey);
		if (text.isPresent()) {
			return Optional.of(SparseBigInt.of(new BigInteger(text.get())));
		}
		return Optional.empty();
	}

	/**
	 * Returns true if the saved vertical origin band in {@code tag} matches {@code currentOrigin}
	 * (treating an absent origin-Y tag as 0, matching {@link #tagOnWrite}).
	 */
	public static boolean matchesVerticalOrigin(CompoundTag tag, BigOriginAnchor currentOrigin) {
		Optional<SparseBigInt> savedOriginYOpt;
		try {
			savedOriginYOpt = readSparseCoord(tag, ORIGIN_Y_TAG, ORIGIN_Y_BYTES_TAG, ORIGIN_Y_SPARSE_TAG);
		} catch (NumberFormatException | IOException ex) {
			CubicBigInt.LOGGER.warn("Unable to parse saved chunk vertical origin", ex);
			return false;
		}
		SparseBigInt savedOriginY = savedOriginYOpt.orElse(SparseBigInt.ZERO);
		return savedOriginY.equals(currentOrigin.sparseOriginChunkY());
	}

	/**
	 * Shifts local coordinates in tag to match targetLocalPos under currentOrigin for chunk and
	 * entity NBT. Returns {@code false} without mutating coordinates if the saved vertical origin
	 * band does not match {@code currentOrigin}.
	 */
	public static boolean rebaseOnRead(CompoundTag tag, ChunkPos targetLocalPos, BigOriginAnchor currentOrigin) {
		if (!matchesVerticalOrigin(tag, currentOrigin)) {
			CubicBigInt.LOGGER.warn(
				"Rejecting chunk NBT for {} due to vertical origin mismatch (expected chunkY={})",
				targetLocalPos,
				currentOrigin.originChunkYString()
			);
			return false;
		}

		int deltaChunkX = 0;
		int deltaChunkZ = 0;

		Optional<SparseBigInt> savedOriginXOpt;
		Optional<SparseBigInt> savedOriginZOpt;
		try {
			savedOriginXOpt = readSparseCoord(tag, ORIGIN_X_TAG, ORIGIN_X_BYTES_TAG, ORIGIN_X_SPARSE_TAG);
			savedOriginZOpt = readSparseCoord(tag, ORIGIN_Z_TAG, ORIGIN_Z_BYTES_TAG, ORIGIN_Z_SPARSE_TAG);
		} catch (NumberFormatException | IOException ex) {
			CubicBigInt.LOGGER.warn("Unable to parse saved chunk origin for {}", targetLocalPos, ex);
			return true;
		}
		if (savedOriginXOpt.isPresent() && savedOriginZOpt.isPresent()) {
			try {
				SparseBigInt savedOriginX = savedOriginXOpt.get();
				SparseBigInt savedOriginZ = savedOriginZOpt.get();
				SparseBigInt dx = savedOriginX.subtract(currentOrigin.sparseOriginChunkX());
				SparseBigInt dz = savedOriginZ.subtract(currentOrigin.sparseOriginChunkZ());
				if (!dx.isZero() || !dz.isZero()) {
					deltaChunkX = dx.intValueExact();
					deltaChunkZ = dz.intValueExact();
				}
			} catch (ArithmeticException ex) {
				CubicBigInt.LOGGER.warn("Unable to compute chunk origin delta for {}", targetLocalPos, ex);
				return true;
			}
		} else if (!currentOrigin.isZero()) {
			// Legacy/native chunk saved under origin (0, 0, 0) now loaded under a rebased origin.
			if (tag.getInt("xPos").isPresent() && tag.getInt("zPos").isPresent()) {
				deltaChunkX = targetLocalPos.x() - tag.getIntOr("xPos", targetLocalPos.x());
				deltaChunkZ = targetLocalPos.z() - tag.getIntOr("zPos", targetLocalPos.z());
			} else if (tag.getIntArray("Position").isPresent()) {
				int[] entityPos = tag.getIntArray("Position").get();
				if (entityPos.length == 2) {
					deltaChunkX = targetLocalPos.x() - entityPos[0];
					deltaChunkZ = targetLocalPos.z() - entityPos[1];
				}
			}
		}

		if (tag.getInt("xPos").isPresent() && tag.getInt("zPos").isPresent()) {
			tag.putInt("xPos", targetLocalPos.x());
			tag.putInt("zPos", targetLocalPos.z());
		}
		if (tag.getIntArray("Position").isPresent()) {
			int[] posArr = tag.getIntArray("Position").get();
			if (posArr.length == 2) {
				tag.putIntArray("Position", new int[]{targetLocalPos.x(), targetLocalPos.z()});
			}
		}

		if (deltaChunkX == 0 && deltaChunkZ == 0) {
			return true;
		}

		int deltaBlockX = deltaChunkX << 4;
		int deltaBlockZ = deltaChunkZ << 4;

		shiftStructures(tag, deltaChunkX, deltaChunkZ, deltaBlockX, deltaBlockZ);
		shiftBlockEntities(tag, deltaBlockX, deltaBlockZ);
		shiftTicks(tag.getListOrEmpty("block_ticks"), deltaBlockX, deltaBlockZ);
		shiftTicks(tag.getListOrEmpty("fluid_ticks"), deltaBlockX, deltaBlockZ);
		shiftEntitiesList(tag.getListOrEmpty("entities"), deltaBlockX, deltaBlockZ);
		shiftEntitiesList(tag.getListOrEmpty("Entities"), deltaBlockX, deltaBlockZ);
		return true;
	}

	private static void shiftStructures(
		CompoundTag chunkTag,
		int deltaChunkX,
		int deltaChunkZ,
		int deltaBlockX,
		int deltaBlockZ
	) {
		Optional<CompoundTag> maybeStructures = chunkTag.getCompound("structures");
		if (maybeStructures.isEmpty()) {
			return;
		}
		CompoundTag structures = maybeStructures.get();

		Optional<CompoundTag> maybeRefs = structures.getCompound("References");
		if (maybeRefs.isPresent()) {
			CompoundTag refs = maybeRefs.get();
			for (String key : refs.keySet()) {
				Optional<long[]> maybeLongs = refs.getLongArray(key);
				if (maybeLongs.isEmpty()) {
					continue;
				}
				long[] oldArr = maybeLongs.get();
				long[] shifted = new long[oldArr.length];
				for (int i = 0; i < oldArr.length; i++) {
					int rx = ChunkPos.getX(oldArr[i]) + deltaChunkX;
					int rz = ChunkPos.getZ(oldArr[i]) + deltaChunkZ;
					shifted[i] = ChunkPos.pack(rx, rz);
				}
				refs.putLongArray(key, shifted);
			}
		}

		Optional<CompoundTag> maybeStarts = structures.getCompound("starts");
		if (maybeStarts.isPresent()) {
			CompoundTag starts = maybeStarts.get();
			for (String key : starts.keySet()) {
				Optional<CompoundTag> maybeStart = starts.getCompound(key);
				if (maybeStart.isEmpty()) {
					continue;
				}
				CompoundTag start = maybeStart.get();
				if (start.getInt("ChunkX").isPresent() && start.getInt("ChunkZ").isPresent()) {
					start.putInt("ChunkX", start.getIntOr("ChunkX", 0) + deltaChunkX);
					start.putInt("ChunkZ", start.getIntOr("ChunkZ", 0) + deltaChunkZ);
				}
				ListTag children = start.getListOrEmpty("Children");
				for (int i = 0; i < children.size(); i++) {
					Optional<CompoundTag> maybeChild = children.getCompound(i);
					if (maybeChild.isEmpty()) {
						continue;
					}
					CompoundTag child = maybeChild.get();
					Optional<int[]> maybeBb = child.getIntArray("BB");
					if (maybeBb.isPresent() && maybeBb.get().length == 6) {
						int[] bb = maybeBb.get().clone();
						bb[0] += deltaBlockX;
						bb[2] += deltaBlockZ;
						bb[3] += deltaBlockX;
						bb[5] += deltaBlockZ;
						child.putIntArray("BB", bb);
					}
					if (child.getInt("PosX").isPresent() && child.getInt("PosZ").isPresent()) {
						child.putInt("PosX", child.getIntOr("PosX", 0) + deltaBlockX);
						child.putInt("PosZ", child.getIntOr("PosZ", 0) + deltaBlockZ);
					}
					if (child.getInt("TPX").isPresent() && child.getInt("TPZ").isPresent()) {
						child.putInt("TPX", child.getIntOr("TPX", 0) + deltaBlockX);
						child.putInt("TPZ", child.getIntOr("TPZ", 0) + deltaBlockZ);
					}
				}
			}
		}
	}

	private static void shiftBlockEntities(CompoundTag chunkTag, int deltaX, int deltaZ) {
		ListTag blockEntities = chunkTag.getListOrEmpty("block_entities");
		for (int i = 0; i < blockEntities.size(); i++) {
			Optional<CompoundTag> maybeBe = blockEntities.getCompound(i);
			if (maybeBe.isPresent()) {
				CompoundTag be = maybeBe.get();
				if (be.getInt("x").isPresent() && be.getInt("z").isPresent()) {
					be.putInt("x", be.getIntOr("x", 0) + deltaX);
					be.putInt("z", be.getIntOr("z", 0) + deltaZ);
				}
			}
		}
	}

	private static void shiftTicks(ListTag ticks, int deltaX, int deltaZ) {
		for (int i = 0; i < ticks.size(); i++) {
			Optional<CompoundTag> maybeTick = ticks.getCompound(i);
			if (maybeTick.isPresent()) {
				CompoundTag tick = maybeTick.get();
				if (tick.getInt("x").isPresent() && tick.getInt("z").isPresent()) {
					tick.putInt("x", tick.getIntOr("x", 0) + deltaX);
					tick.putInt("z", tick.getIntOr("z", 0) + deltaZ);
				}
			}
		}
	}

	private static void shiftEntitiesList(ListTag entities, int deltaX, int deltaZ) {
		for (int i = 0; i < entities.size(); i++) {
			Optional<CompoundTag> maybeEntity = entities.getCompound(i);
			if (maybeEntity.isEmpty()) {
				continue;
			}
			CompoundTag entity = maybeEntity.get();
			ListTag pos = entity.getListOrEmpty("Pos");
			if (pos.size() == 3) {
				Optional<Double> x = asDouble(pos.get(0));
				Optional<Double> y = asDouble(pos.get(1));
				Optional<Double> z = asDouble(pos.get(2));
				if (x.isPresent() && y.isPresent() && z.isPresent()) {
					ListTag shifted = new ListTag();
					shifted.add(DoubleTag.valueOf(x.get() + deltaX));
					shifted.add(DoubleTag.valueOf(y.get()));
					shifted.add(DoubleTag.valueOf(z.get() + deltaZ));
					entity.put("Pos", shifted);
				}
			}
		}
	}

	private static Optional<Double> asDouble(Tag tag) {
		return tag instanceof DoubleTag dt ? Optional.of(dt.doubleValue()) : Optional.empty();
	}
}
