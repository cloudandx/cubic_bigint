package org.cloudandx.cubic_bigint.mixin.compat.sodium;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkUpdateTypes;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionInfo;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.storage.SectionStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.tree.RemovableMultiForest;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.compat.sodium.CubicSodiumExtraSectionTracker;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Registers, rebuilds, and removes Sodium RenderSection entries for sparse vertical sections outside vanilla bounds. */
@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerMixin {
	@Unique
	private static final int MAX_VERTICAL_BRIDGE_SECTIONS = 32;

	@Shadow
	@Final
	private ClientLevel level;

	@Shadow
	@Final
	private SectionStorage renderSections;

	@Shadow
	@Final
	public RenderRegionManager regions;

	@Shadow
	@Final
	private RemovableMultiForest renderableSectionTree;

	@Shadow
	@Final
	private ClonedChunkSectionCache sectionCache;

	@Shadow
	private long lastFrameAtTime;

	@Shadow
	public abstract void onSectionAdded(int x, int y, int z);

	@Shadow
	public abstract void onSectionRemoved(int x, int y, int z);

	@Shadow
	public abstract void scheduleRebuild(int x, int y, int z, boolean important);

	@Shadow
	private int updateSectionInfo(RenderSection render, BuiltSectionInfo info) {
		throw new AssertionError();
	}

	@Shadow
	private void connectNeighborNodes(RenderSection render) {
		throw new AssertionError();
	}

	@Shadow
	public abstract void markGraphDirty();

	@Unique
	private final Long2ObjectMap<IntOpenHashSet> cubicBigInt$extraSectionsByChunk = new Long2ObjectOpenHashMap<>();

	@Inject(method = "onSectionAdded(III)V", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$onExtraSectionAdded(int x, int y, int z, CallbackInfo ci) {
		if (y >= this.level.getMinSectionY() && y <= this.level.getMaxSectionY()) {
			return;
		}
		long key = SectionPos.asLong(x, y, z);
		LevelChunk chunk = this.level.getChunk(x, z);
		int sectionIndex = this.level.getSectionIndexFromSectionY(y);
		LevelChunkSection section = chunk != null
			? CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex)
			: null;
		boolean nonEmpty = section != null && !section.hasOnlyAir();

		if (this.renderSections.hasSectionConsistent(key)) {
			if (nonEmpty) {
				RenderSection existing = this.renderSections.getConsistent(key);
				if (existing != null) {
					this.renderableSectionTree.add(existing);
				}
				CubicSodiumExtraSectionTracker.register(this.level, x, y, z);
				this.sectionCache.invalidate(key);
				if (existing != null && !existing.isBuilt()) {
					existing.setPendingUpdate(ChunkUpdateTypes.INITIAL_BUILD, this.lastFrameAtTime);
					this.markGraphDirty();
				} else {
					this.scheduleRebuild(x, y, z, false);
				}
				cubicBigInt$invalidateAndRebuildExistingNeighbors(x, y, z);
			}
			ci.cancel();
			return;
		}
		RenderRegion region = this.regions.createForChunk(x, y, z);
		RenderSection renderSection = new RenderSection(region, x, y, z);
		region.addSection(renderSection);
		this.renderSections.queuePut(key, renderSection);

		if (!nonEmpty) {
			this.updateSectionInfo(renderSection, BuiltSectionInfo.EMPTY);
		} else {
			this.renderableSectionTree.add(renderSection);
			renderSection.setPendingUpdate(ChunkUpdateTypes.INITIAL_BUILD, this.lastFrameAtTime);
		}
		this.connectNeighborNodes(renderSection);
		this.markGraphDirty();
		this.sectionCache.invalidate(key);
		if (nonEmpty) {
			cubicBigInt$invalidateAndRebuildExistingNeighbors(x, y, z);
		}
		ci.cancel();
	}

	@Inject(method = "onChunkAdded(II)V", at = @At("TAIL"))
	private void cubicBigInt$addChunkExtraSections(int x, int z, CallbackInfo ci) {
		LevelChunk chunk = this.level.getChunk(x, z);
		if (chunk == null) {
			return;
		}
		Int2ObjectMap<LevelChunkSection> extras = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		if (extras.isEmpty()) {
			return;
		}
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extras.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null && !section.hasOnlyAir()) {
				int sectionY = this.level.getSectionYFromSectionIndex(entry.getIntKey());
				cubicBigInt$ensureExtraSection(x, sectionY, z);
			}
		}
	}

	@Inject(method = "scheduleRebuild(IIIZ)V", at = @At("HEAD"))
	private void cubicBigInt$ensureExtraSectionOnRebuild(int x, int y, int z, boolean important, CallbackInfo ci) {
		if (y >= this.level.getMinSectionY() && y <= this.level.getMaxSectionY()) {
			return;
		}
		if (!this.level.hasChunk(x, z)) {
			return;
		}
		long key = SectionPos.asLong(x, y, z);
		if (this.renderSections.hasSectionConsistent(key)) {
			LevelChunk chunk = this.level.getChunk(x, z);
			int sectionIndex = this.level.getSectionIndexFromSectionY(y);
			LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
			if (section != null && !section.hasOnlyAir()) {
				RenderSection existing = this.renderSections.getConsistent(key);
				if (existing != null) {
					this.renderableSectionTree.add(existing);
					if (!existing.isBuilt()) {
						existing.setPendingUpdate(ChunkUpdateTypes.INITIAL_BUILD, this.lastFrameAtTime);
						this.markGraphDirty();
					}
				}
				CubicSodiumExtraSectionTracker.register(this.level, x, y, z);
			}
			return;
		}
		LevelChunk chunk = this.level.getChunk(x, z);
		int sectionIndex = this.level.getSectionIndexFromSectionY(y);
		LevelChunkSection section = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
		if (section != null && !section.hasOnlyAir()) {
			cubicBigInt$ensureExtraSection(x, y, z);
		}
	}

	@Inject(method = "onChunkRemoved(II)V", at = @At("TAIL"))
	private void cubicBigInt$removeChunkExtraSections(int x, int z, CallbackInfo ci) {
		IntOpenHashSet tracked = this.cubicBigInt$extraSectionsByChunk.remove(ChunkPos.pack(x, z));
		if (tracked == null || tracked.isEmpty()) {
			return;
		}
		IntIterator it = tracked.iterator();
		while (it.hasNext()) {
			int sectionY = it.nextInt();
			CubicSodiumExtraSectionTracker.unregister(this.level, x, sectionY, z);
			this.onSectionRemoved(x, sectionY, z);
		}
	}

	@Inject(method = "destroy()V", at = @At("HEAD"))
	private void cubicBigInt$clearExtraSectionTracking(CallbackInfo ci) {
		this.cubicBigInt$extraSectionsByChunk.clear();
		CubicSodiumExtraSectionTracker.clear(this.level);
	}

	@Unique
	private void cubicBigInt$ensureExtraSection(int x, int y, int z) {
		int minSec = this.level.getMinSectionY();
		int maxSec = this.level.getMaxSectionY();
		if (y >= minSec && y <= maxSec) {
			return;
		}
		long chunkKey = ChunkPos.pack(x, z);
		IntOpenHashSet tracked = this.cubicBigInt$extraSectionsByChunk.computeIfAbsent(chunkKey, k -> new IntOpenHashSet());
		// Fill small vertical gaps to vanilla range so occlusion BFS crosses the boundary.
		if (y > maxSec && y - maxSec <= MAX_VERTICAL_BRIDGE_SECTIONS) {
			for (int sy = maxSec + 1; sy < y; sy++) {
				if (tracked.add(sy)) {
					this.onSectionAdded(x, sy, z);
				}
			}
		} else if (y < minSec && minSec - y <= MAX_VERTICAL_BRIDGE_SECTIONS) {
			for (int sy = minSec - 1; sy > y; sy--) {
				if (tracked.add(sy)) {
					this.onSectionAdded(x, sy, z);
				}
			}
		}
		tracked.add(y);
		CubicSodiumExtraSectionTracker.register(this.level, x, y, z);
		this.onSectionAdded(x, y, z);
	}

	@Unique
	private void cubicBigInt$invalidateAndRebuildExistingNeighbors(int x, int y, int z) {
		cubicBigInt$invalidateAndRebuildNeighbor(x - 1, y, z);
		cubicBigInt$invalidateAndRebuildNeighbor(x + 1, y, z);
		cubicBigInt$invalidateAndRebuildNeighbor(x, y - 1, z);
		cubicBigInt$invalidateAndRebuildNeighbor(x, y + 1, z);
		cubicBigInt$invalidateAndRebuildNeighbor(x, y, z - 1);
		cubicBigInt$invalidateAndRebuildNeighbor(x, y, z + 1);
	}

	@Unique
	private void cubicBigInt$invalidateAndRebuildNeighbor(int nx, int ny, int nz) {
		long nKey = SectionPos.asLong(nx, ny, nz);
		if (this.renderSections.hasSectionConsistent(nKey)) {
			this.sectionCache.invalidate(nKey);
			this.scheduleRebuild(nx, ny, nz, false);
		}
	}
}
