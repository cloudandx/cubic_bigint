package org.cloudandx.cubic_bigint.mixin.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.cloudandx.cubic_bigint.mc.CubicEntityManagerAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityStorageAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Saves and unloads non-player entities before switching a dimension's floating origin. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class PersistentEntitySectionManagerMixin<T extends EntityAccess> implements CubicEntityManagerAccess {
	@Shadow
	@Final
	private Set<UUID> knownUuids;

	@Shadow
	@Final
	private EntityPersistentStorage<T> permanentStorage;

	@Shadow
	@Final
	private EntityLookup<T> visibleEntityStorage;

	@Shadow
	@Final
	private EntitySectionStorage<T> sectionStorage;

	@Shadow
	@Final
	private Long2ObjectMap<Visibility> chunkVisibility;

	@Shadow
	@Final
	private Long2ObjectMap<?> chunkLoadStatuses;

	@Shadow
	@Final
	private LongSet chunksToUnload;

	@Shadow
	@Final
	private Queue<ChunkEntities<T>> loadingInbox;

	@Shadow
	public abstract void updateChunkStatus(ChunkPos pos, Visibility chunkStatus);

	@Shadow
	public abstract void saveAll();

	@Override
	public void cubicBigInt$unloadForOriginRebase() {
		LongOpenHashSet allChunks = new LongOpenHashSet();
		allChunks.addAll(this.sectionStorage.getAllChunksWithExistingSections());
		allChunks.addAll(this.chunkVisibility.keySet());
		allChunks.addAll(this.chunkLoadStatuses.keySet());
		allChunks.addAll(this.chunksToUnload);

		// Demote chunks to HIDDEN so non-player entities stop ticking while players stay attached.
		LongIterator chunkIt = allChunks.iterator();
		while (chunkIt.hasNext()) {
			this.updateChunkStatus(ChunkPos.unpack(chunkIt.nextLong()), Visibility.HIDDEN);
		}

		// Save and unload persistent entities under the old origin.
		this.saveAll();

		// Drop queued async loads from the old origin.
		this.loadingInbox.clear();

		// Remove leftover unsaved non-player entities.
		List<T> remainingNonPlayers = new ArrayList<>();
		LongSet remainingChunks = this.sectionStorage.getAllChunksWithExistingSections();
		LongIterator remIt = remainingChunks.iterator();
		while (remIt.hasNext()) {
			long chunkKey = remIt.nextLong();
			this.sectionStorage.getExistingSectionsInChunk(chunkKey).forEach(section ->
				section.getEntities().forEach(entity -> {
					if (!(entity instanceof Player)) {
						remainingNonPlayers.add(entity);
					}
				})
			);
		}
		for (T entity : this.visibleEntityStorage.getAllEntities()) {
			if (!(entity instanceof Player) && !remainingNonPlayers.contains(entity)) {
				remainingNonPlayers.add(entity);
			}
		}
		for (T entity : remainingNonPlayers) {
			entity.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
			entity.setLevelCallback(EntityInLevelCallback.NULL);
			this.knownUuids.remove(entity.getUUID());
		}

		this.chunksToUnload.clear();
		this.chunkVisibility.clear();
		this.chunkLoadStatuses.clear();
		CubicEntityStorageAccess.clearCacheForOriginRebase(this.permanentStorage);
	}
}
