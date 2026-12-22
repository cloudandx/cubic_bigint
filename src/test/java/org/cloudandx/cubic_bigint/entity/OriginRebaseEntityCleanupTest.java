package org.cloudandx.cubic_bigint.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.LevelCallback;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OriginRebaseEntityCleanupTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void hidingAndSavingChunksUnloadsNonPlayersToStorageWhileKeepingAlwaysTickingPlayer() {
		InMemoryStorage storage = new InMemoryStorage();
		RecordingCallbacks callbacks = new RecordingCallbacks();
		PersistentEntitySectionManager<StubEntity> manager =
			new PersistentEntitySectionManager<>(StubEntity.class, callbacks, storage);

		ChunkPos chunk = new ChunkPos(3, 6);
		manager.updateChunkStatus(chunk, Visibility.TICKING);
		manager.processPendingLoads();

		StubEntity villager = new StubEntity(10, UUID.randomUUID(), new BlockPos(53, 107, 100), false, true);
		StubEntity cow = new StubEntity(11, UUID.randomUUID(), new BlockPos(54, 107, 101), false, true);
		StubEntity player = new StubEntity(1, UUID.randomUUID(), new BlockPos(53, 107, 100), true, false);

		assertTrue(manager.addNewEntity(villager));
		assertTrue(manager.addNewEntity(cow));
		assertTrue(manager.addNewEntity(player));
		assertEquals(3, manager.count());
		assertTrue(callbacks.ticking.contains(villager));
		assertTrue(callbacks.ticking.contains(player));

		// Mirrors PersistentEntitySectionManagerMixin.cubicBigInt$unloadForOriginRebase():
		manager.updateChunkStatus(chunk, Visibility.HIDDEN);
		manager.saveAll();

		// Mobs stopped ticking, stopped tracking, saved to outgoing origin storage, and unloaded.
		assertFalse(callbacks.ticking.contains(villager));
		assertFalse(callbacks.ticking.contains(cow));
		assertFalse(callbacks.tracked.contains(villager));
		assertFalse(callbacks.tracked.contains(cow));
		assertEquals(Entity.RemovalReason.UNLOADED_TO_CHUNK, villager.removedReason);
		assertEquals(Entity.RemovalReason.UNLOADED_TO_CHUNK, cow.removedReason);
		assertFalse(manager.isLoaded(villager.getUUID()));
		assertFalse(manager.isLoaded(cow.getUUID()));

		// Outgoing storage received the two persistent mobs, never the player.
		List<StubEntity> saved = storage.stored.get(chunk);
		assertEquals(2, saved.size());
		assertTrue(saved.contains(villager));
		assertTrue(saved.contains(cow));
		assertTrue(storage.flushedSync);

		// Always-ticking player remains tracked, ticking, and loaded.
		assertTrue(callbacks.ticking.contains(player));
		assertTrue(callbacks.tracked.contains(player));
		assertTrue(manager.isLoaded(player.getUUID()));
		assertEquals(1, manager.count());
	}

	private static final class InMemoryStorage implements EntityPersistentStorage<StubEntity> {
		final Map<ChunkPos, List<StubEntity>> stored = new HashMap<>();
		boolean flushedSync;

		@Override
		public CompletableFuture<ChunkEntities<StubEntity>> loadEntities(ChunkPos pos) {
			return CompletableFuture.completedFuture(new ChunkEntities<>(pos, List.of()));
		}

		@Override
		public void storeEntities(ChunkEntities<StubEntity> entities) {
			this.stored.put(entities.getPos(), entities.getEntities().toList());
		}

		@Override
		public void flush(boolean flushStorage) {
			if (flushStorage) {
				this.flushedSync = true;
			}
		}
	}

	private static final class RecordingCallbacks implements LevelCallback<StubEntity> {
		final List<StubEntity> ticking = new ArrayList<>();
		final List<StubEntity> tracked = new ArrayList<>();

		@Override
		public void onCreated(StubEntity entity) {
		}

		@Override
		public void onDestroyed(StubEntity entity) {
		}

		@Override
		public void onTickingStart(StubEntity entity) {
			this.ticking.add(entity);
		}

		@Override
		public void onTickingEnd(StubEntity entity) {
			this.ticking.remove(entity);
		}

		@Override
		public void onTrackingStart(StubEntity entity) {
			this.tracked.add(entity);
		}

		@Override
		public void onTrackingEnd(StubEntity entity) {
			this.tracked.remove(entity);
		}

		@Override
		public void onSectionChange(StubEntity entity) {
		}
	}

	private static final class StubEntity implements EntityAccess {
		private final int id;
		private final UUID uuid;
		private final BlockPos pos;
		private final boolean alwaysTicking;
		private final boolean saveable;
		private EntityInLevelCallback callback = EntityInLevelCallback.NULL;
		Entity.RemovalReason removedReason;

		StubEntity(int id, UUID uuid, BlockPos pos, boolean alwaysTicking, boolean saveable) {
			this.id = id;
			this.uuid = uuid;
			this.pos = pos;
			this.alwaysTicking = alwaysTicking;
			this.saveable = saveable;
		}

		@Override
		public int getId() {
			return this.id;
		}

		@Override
		public UUID getUUID() {
			return this.uuid;
		}

		@Override
		public BlockPos blockPosition() {
			return this.pos;
		}

		@Override
		public AABB getBoundingBox() {
			return new AABB(this.pos);
		}

		@Override
		public void setLevelCallback(EntityInLevelCallback callback) {
			this.callback = callback;
		}

		@Override
		public Stream<? extends EntityAccess> getSelfAndPassengers() {
			return Stream.of(this);
		}

		@Override
		public Stream<? extends EntityAccess> getPassengersAndSelf() {
			return Stream.of(this);
		}

		@Override
		public void setRemoved(Entity.RemovalReason reason) {
			this.removedReason = reason;
			this.callback.onRemove(reason);
		}

		@Override
		public boolean shouldBeSaved() {
			return this.saveable;
		}

		@Override
		public boolean isAlwaysTicking() {
			return this.alwaysTicking;
		}

		@Override
		public boolean isRemoved() {
			return this.removedReason != null;
		}
	}
}
