package org.cloudandx.cubic_bigint.mixin.entity;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import it.unimi.dsi.fastutil.longs.LongSortedSets;
import net.minecraft.core.SectionPos;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Indexes EntitySectionStorage sections by packed ChunkPos to avoid bit-order subSet queries and overflow past 33M. */
@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionStorageMixin<T extends EntityAccess> {
	@Unique
	private static final long DIRECT_LOOKUP_SECTION_LIMIT = 128L;

	@Shadow
	@Final
	private Long2ObjectMap<EntitySection<T>> sections;

	@Unique
	private final Long2ObjectMap<LongAVLTreeSet> cubicBigInt$sectionsByChunk = new Long2ObjectOpenHashMap<>();

	@Inject(method = "createSection", at = @At("TAIL"))
	private void cubicBigInt$indexCreatedSection(long sectionPos, CallbackInfoReturnable<EntitySection<T>> cir) {
		long chunkKey = ChunkPos.pack(SectionPos.x(sectionPos), SectionPos.z(sectionPos));
		LongAVLTreeSet bucket = this.cubicBigInt$sectionsByChunk.get(chunkKey);
		if (bucket == null) {
			bucket = new LongAVLTreeSet();
			this.cubicBigInt$sectionsByChunk.put(chunkKey, bucket);
		}
		bucket.add(sectionPos);
	}

	@Inject(method = "remove", at = @At("TAIL"))
	private void cubicBigInt$unindexRemovedSection(long sectionKey, CallbackInfo ci) {
		long chunkKey = ChunkPos.pack(SectionPos.x(sectionKey), SectionPos.z(sectionKey));
		LongAVLTreeSet bucket = this.cubicBigInt$sectionsByChunk.get(chunkKey);
		if (bucket != null) {
			bucket.remove(sectionKey);
			if (bucket.isEmpty()) {
				this.cubicBigInt$sectionsByChunk.remove(chunkKey);
			}
		}
	}

	@Inject(method = "forEachAccessibleNonEmptySection", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safeForEachAccessibleSection(
		AABB bb,
		AbortableIterationConsumer<EntitySection<T>> output,
		CallbackInfo ci
	) {
		int xMin = SectionPos.posToSectionCoord(bb.minX - 2.0);
		int yMin = SectionPos.posToSectionCoord(bb.minY - 4.0);
		int zMin = SectionPos.posToSectionCoord(bb.minZ - 2.0);
		int xMax = SectionPos.posToSectionCoord(bb.maxX + 2.0);
		int yMax = SectionPos.posToSectionCoord(bb.maxY + 0.0);
		int zMax = SectionPos.posToSectionCoord(bb.maxZ + 2.0);

		long spanX = (long) xMax - (long) xMin + 1L;
		long spanY = (long) yMax - (long) yMin + 1L;
		long spanZ = (long) zMax - (long) zMin + 1L;
		if (spanX <= 0L || spanY <= 0L || spanZ <= 0L) {
			ci.cancel();
			return;
		}

		// Fast path for normal entity/raycast AABBs: direct O(1) section probes.
		if (spanX <= DIRECT_LOOKUP_SECTION_LIMIT
			&& spanY <= DIRECT_LOOKUP_SECTION_LIMIT
			&& spanZ <= DIRECT_LOOKUP_SECTION_LIMIT
			&& spanX * spanY * spanZ <= DIRECT_LOOKUP_SECTION_LIMIT) {
			for (int x = xMin; x <= xMax; x++) {
				for (int z = zMin; z <= zMax; z++) {
					for (int y = yMin; y <= yMax; y++) {
						EntitySection<T> section = this.sections.get(SectionPos.asLong(x, y, z));
						if (section != null
							&& !section.isEmpty()
							&& section.getStatus().isAccessible()
							&& output.accept(section).shouldAbort()) {
							ci.cancel();
							return;
						}
					}
				}
			}
			ci.cancel();
			return;
		}

		// Large AABB path: probe indexed chunks without assuming bit-sorted SectionPos keys.
		long columnCount = spanX <= Integer.MAX_VALUE && spanZ <= Integer.MAX_VALUE ? spanX * spanZ : Long.MAX_VALUE;
		if (columnCount <= this.cubicBigInt$sectionsByChunk.size()) {
			for (int x = xMin; x <= xMax; x++) {
				for (int z = zMin; z <= zMax; z++) {
					LongAVLTreeSet bucket = this.cubicBigInt$sectionsByChunk.get(ChunkPos.pack(x, z));
					if (bucket != null && cubicBigInt$visitBucket(bucket, yMin, yMax, output)) {
						ci.cancel();
						return;
					}
				}
			}
		} else {
			for (Long2ObjectMap.Entry<LongAVLTreeSet> entry : this.cubicBigInt$sectionsByChunk.long2ObjectEntrySet()) {
				long chunkKey = entry.getLongKey();
				int cx = ChunkPos.getX(chunkKey);
				int cz = ChunkPos.getZ(chunkKey);
				if (cx >= xMin && cx <= xMax && cz >= zMin && cz <= zMax
					&& cubicBigInt$visitBucket(entry.getValue(), yMin, yMax, output)) {
					ci.cancel();
					return;
				}
			}
		}
		ci.cancel();
	}

	@Inject(method = "getChunkSections", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$safeGetChunkSections(int x, int z, CallbackInfoReturnable<LongSortedSet> cir) {
		LongAVLTreeSet bucket = this.cubicBigInt$sectionsByChunk.get(ChunkPos.pack(x, z));
		if (bucket == null || bucket.isEmpty()) {
			cir.setReturnValue(LongSortedSets.EMPTY_SET);
		} else {
			cir.setReturnValue(new LongAVLTreeSet(bucket));
		}
	}

	@Unique
	private boolean cubicBigInt$visitBucket(
		LongAVLTreeSet bucket,
		int yMin,
		int yMax,
		AbortableIterationConsumer<EntitySection<T>> output
	) {
		LongIterator it = bucket.iterator();
		while (it.hasNext()) {
			long sectionKey = it.nextLong();
			int y = SectionPos.y(sectionKey);
			if (y >= yMin && y <= yMax) {
				EntitySection<T> section = this.sections.get(sectionKey);
				if (section != null
					&& !section.isEmpty()
					&& section.getStatus().isAccessible()
					&& output.accept(section).shouldAbort()) {
					return true;
				}
			}
		}
		return false;
	}
}
