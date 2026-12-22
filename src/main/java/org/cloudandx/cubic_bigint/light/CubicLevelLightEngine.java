package org.cloudandx.cubic_bigint.light;

import java.util.Arrays;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LightEngine;
import org.cloudandx.cubic_bigint.coord.PackedCoordRegistry;
import org.cloudandx.cubic_bigint.cube.NibbleCube;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.jspecify.annotations.Nullable;

/**
 * 3D cubic light engine for Minecraft server and client dimensions using PackedCoordRegistry keys,
 * per-cube skylight masks, and two-phase removal-then-refill BFS.
 * Publishes lock-free DataLayer snapshots for concurrent render-thread reads.
 */
public final class CubicLevelLightEngine {
	public static final int NO_OCCLUDER = Integer.MIN_VALUE;
	private static final int MAX_STEPS_PER_UPDATE = 65_536;
	private static final int MIN_STEPS_BEFORE_TIME_CAP = 4_096;
	private static final long MAX_NANOS_PER_UPDATE = 4_000_000L;
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final Direction[] HORIZONTAL_DIRECTIONS = {
		Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
	};

	/**
	 * Block property and chunk lookup interface used by the light engine.
	 */
	public interface BlockSource {
		boolean hasChunk(int chunkX, int chunkZ);

		IntList nonEmptySectionYs(int chunkX, int chunkZ);

		boolean isSectionEmpty(int chunkX, int sectionY, int chunkZ);

		int getEmission(int blockX, int blockY, int blockZ);

		int getSimpleOpacity(int blockX, int blockY, int blockZ);

		boolean blocksDirectSkyLight(int blockX, int blockY, int blockZ);

		int getDirectionalDampening(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, Direction dir);

		default boolean usesShapeForLightOcclusion(int blockX, int blockY, int blockZ) {
			return true;
		}

		default int getDirectionalDampening(
			int fromX,
			int fromY,
			int fromZ,
			boolean fromUsesShape,
			int toX,
			int toY,
			int toZ,
			Direction dir
		) {
			return getDirectionalDampening(fromX, fromY, fromZ, toX, toY, toZ, dir);
		}

		void onLightUpdate(LightLayer layer, SectionPos sectionPos);

		default void clearCache() {
		}
	}

	private final BlockSource blockSource;
	private final boolean hasBlockLight;
	private final boolean hasSkyLight;

	// Engine-thread state (guarded by this lock).
	private final Long2ObjectOpenHashMap<SectionLightState> sections = new Long2ObjectOpenHashMap<>();
	private final Long2ObjectOpenHashMap<ColumnLightState> columns = new Long2ObjectOpenHashMap<>();
	private final LongArrayFIFOQueue blockDecreaseQueue = new LongArrayFIFOQueue();
	private final LongArrayFIFOQueue blockIncreaseQueue = new LongArrayFIFOQueue();
	private final LongArrayFIFOQueue skyDecreaseQueue = new LongArrayFIFOQueue();
	private final LongArrayFIFOQueue skyIncreaseQueue = new LongArrayFIFOQueue();
	private final LongOpenHashSet dirtySkySections = new LongOpenHashSet();
	private final LongOpenHashSet dirtyBlockSections = new LongOpenHashSet();
	private final LongOpenHashSet affectedSkySections = new LongOpenHashSet();
	private final LongOpenHashSet affectedBlockSections = new LongOpenHashSet();

	// Lock-free snapshots for render threads and game-thread reads.
	private final ConcurrentHashMap<Long, DataLayer> visibleSkyLayers = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, DataLayer> visibleBlockLayers = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, int[]> visibleColumnTops = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, Boolean> visibleEnabledColumns = new ConcurrentHashMap<>();

	private final LayerLightEventListener blockListener;
	private final LayerLightEventListener skyListener;
	private volatile boolean skyOccludedAboveFrame;

	public CubicLevelLightEngine(BlockSource blockSource, boolean hasBlockLight, boolean hasSkyLight) {
		this.blockSource = blockSource;
		this.hasBlockLight = hasBlockLight;
		this.hasSkyLight = hasSkyLight;
		this.blockListener = hasBlockLight
			? new LayerListener(LightLayer.BLOCK)
			: LayerLightEventListener.DummyLightLayerEventListener.INSTANCE;
		this.skyListener = hasSkyLight
			? new LayerListener(LightLayer.SKY)
			: LayerLightEventListener.DummyLightLayerEventListener.INSTANCE;
	}

	public static CubicLevelLightEngine forChunkGetter(
		LightChunkGetter chunkSource,
		boolean hasBlockLight,
		boolean hasSkyLight
	) {
		return new CubicLevelLightEngine(new VanillaBlockSource(chunkSource), hasBlockLight, hasSkyLight);
	}

	public LayerLightEventListener getLayerListener(LightLayer layer) {
		return layer == LightLayer.BLOCK ? this.blockListener : this.skyListener;
	}

	public boolean lightOnInColumn(long sectionZeroNode) {
		return Boolean.TRUE.equals(this.visibleEnabledColumns.get(sectionZeroNode));
	}

	public int getBlockLight(BlockPos pos) {
		if (!this.hasBlockLight) {
			return 0;
		}
		int x = pos.getX();
		int y = pos.getY();
		int z = pos.getZ();
		long secNode = PackedCoordRegistry.packSection(x >> 4, y >> 4, z >> 4);
		DataLayer layer = this.visibleBlockLayers.get(secNode);
		return layer == null ? 0 : layer.get(x & 15, y & 15, z & 15);
	}

	public boolean isSkyOccludedAboveFrame() {
		return this.skyOccludedAboveFrame;
	}

	/**
	 * Marks whether solid terrain above the active vertical origin frame blocks direct skylight.
	 */
	public synchronized void setSkyOccludedAboveFrame(boolean occluded) {
		this.skyOccludedAboveFrame = occluded;
	}

	public int getSkyLight(BlockPos pos) {
		if (!this.hasSkyLight || this.skyOccludedAboveFrame) {
			return 0;
		}
		int x = pos.getX();
		int y = pos.getY();
		int z = pos.getZ();
		long secNode = PackedCoordRegistry.packSection(x >> 4, y >> 4, z >> 4);
		DataLayer layer = this.visibleSkyLayers.get(secNode);
		if (layer != null) {
			return layer.get(x & 15, y & 15, z & 15);
		}
		long zeroNode = PackedCoordRegistry.packSection(x >> 4, 0, z >> 4);
		if (!Boolean.TRUE.equals(this.visibleEnabledColumns.get(zeroNode))) {
			return 0;
		}
		int[] tops = this.visibleColumnTops.get(zeroNode);
		if (tops == null) {
			return NibbleCube.MAX_LIGHT;
		}
		int topY = tops[((z & 15) << 4) | (x & 15)];
		return isExposedToDirectSky(y, topY) ? NibbleCube.MAX_LIGHT : 0;
	}

	public int getRawBrightness(BlockPos pos, int skyDampen) {
		int sky = this.hasSkyLight ? getSkyLight(pos) - skyDampen : 0;
		int block = this.hasBlockLight ? getBlockLight(pos) : 0;
		return Math.max(block, sky);
	}

	public OptionalInt getHighestOccluderY(int blockX, int blockZ) {
		long zeroNode = PackedCoordRegistry.packSection(blockX >> 4, 0, blockZ >> 4);
		int[] tops = this.visibleColumnTops.get(zeroNode);
		if (tops == null) {
			return OptionalInt.empty();
		}
		int topY = tops[((blockZ & 15) << 4) | (blockX & 15)];
		return topY == NO_OCCLUDER ? OptionalInt.empty() : OptionalInt.of(topY);
	}

	public @Nullable DataLayer getDataLayerData(LightLayer layer, SectionPos pos) {
		if (layer == LightLayer.BLOCK) {
			if (!this.hasBlockLight) {
				return null;
			}
			return this.visibleBlockLayers.get(PackedCoordRegistry.packSection(pos.x(), pos.y(), pos.z()));
		}
		if (!this.hasSkyLight) {
			return null;
		}
		return this.visibleSkyLayers.get(PackedCoordRegistry.packSection(pos.x(), pos.y(), pos.z()));
	}

	/**
	 * Returns active section Ys in pos outside vanilla's [minLightSection, maxLightSection) packet range.
	 */
	public synchronized IntSet getExtraSectionYs(ChunkPos pos, LightLayer layer, int minLightSection, int maxLightSection) {
		if ((layer == LightLayer.SKY && !this.hasSkyLight) || (layer == LightLayer.BLOCK && !this.hasBlockLight)) {
			return IntSet.of();
		}
		long zeroNode = PackedCoordRegistry.packSection(pos.x(), 0, pos.z());
		ColumnLightState col = this.columns.get(zeroNode);
		if (col == null || col.loadedSectionYs.isEmpty()) {
			return IntSet.of();
		}
		IntSet extra = new IntOpenHashSet();
		IntIterator it = col.loadedSectionYs.iterator();
		while (it.hasNext()) {
			int secY = it.nextInt();
			if (secY < minLightSection || secY >= maxLightSection) {
				long secNode = PackedCoordRegistry.packSection(pos.x(), secY, pos.z());
				DataLayer data = layer == LightLayer.SKY
					? this.visibleSkyLayers.get(secNode)
					: this.visibleBlockLayers.get(secNode);
				if (data != null) {
					extra.add(secY);
				}
			}
		}
		return extra;
	}

	public String getDebugData(LightLayer layer, SectionPos pos) {
		return getDebugSectionType(layer, pos).display();
	}

	public synchronized LayerLightSectionStorage.SectionType getDebugSectionType(LightLayer layer, SectionPos pos) {
		long secNode = PackedCoordRegistry.packSection(pos.x(), pos.y(), pos.z());
		SectionLightState state = this.sections.get(secNode);
		if (state == null) {
			return LayerLightSectionStorage.SectionType.EMPTY;
		}
		return state.nonEmptyBlocks
			? LayerLightSectionStorage.SectionType.LIGHT_AND_DATA
			: LayerLightSectionStorage.SectionType.LIGHT_ONLY;
	}

	public synchronized boolean hasLightWork() {
		return !this.blockDecreaseQueue.isEmpty()
			|| !this.blockIncreaseQueue.isEmpty()
			|| !this.skyDecreaseQueue.isEmpty()
			|| !this.skyIncreaseQueue.isEmpty()
			|| !this.dirtySkySections.isEmpty()
			|| !this.dirtyBlockSections.isEmpty()
			|| !this.affectedSkySections.isEmpty()
			|| !this.affectedBlockSections.isEmpty();
	}

	/**
	 * Clears all cached sections, columns, queues, and visible snapshots.
	 */
	public synchronized void clearAll() {
		this.sections.clear();
		this.columns.clear();
		this.blockDecreaseQueue.clear();
		this.blockIncreaseQueue.clear();
		this.skyDecreaseQueue.clear();
		this.skyIncreaseQueue.clear();
		this.dirtySkySections.clear();
		this.dirtyBlockSections.clear();
		this.affectedSkySections.clear();
		this.affectedBlockSections.clear();
		this.visibleSkyLayers.clear();
		this.visibleBlockLayers.clear();
		this.visibleColumnTops.clear();
		this.visibleEnabledColumns.clear();
		this.blockSource.clearCache();
	}

	public synchronized void retainData(ChunkPos pos, boolean retain) {
		long zeroNode = PackedCoordRegistry.packSection(pos.x(), 0, pos.z());
		ColumnLightState col = retain ? getOrCreateColumn(zeroNode) : this.columns.get(zeroNode);
		if (col != null) {
			col.retained = retain;
			if (!retain && !col.enabled) {
				evictColumn(pos.x(), pos.z(), zeroNode, col);
			}
		}
	}

	public synchronized void setLightEnabled(ChunkPos pos, boolean enable) {
		long zeroNode = PackedCoordRegistry.packSection(pos.x(), 0, pos.z());
		if (enable) {
			ColumnLightState col = getOrCreateColumn(zeroNode);
			col.enabled = true;
			this.visibleEnabledColumns.put(zeroNode, Boolean.TRUE);
			if (this.hasSkyLight && col.sectionOcclusionMasks.isEmpty() && this.blockSource.hasChunk(pos.x(), pos.z())) {
				IntList nonEmptyYs = this.blockSource.nonEmptySectionYs(pos.x(), pos.z());
				for (int i = 0; i < nonEmptyYs.size(); i++) {
					int sy = nonEmptyYs.getInt(i);
					long secNode = PackedCoordRegistry.packSection(pos.x(), sy, pos.z());
					SectionLightState sec = getOrCreateSection(col, pos.x(), sy, pos.z(), secNode, true);
					sec.nonEmptyBlocks = true;
					scanSectionOcclusionNoReconcile(col, pos.x(), sy, pos.z());
				}
				recomputeColumnTopsRaw(col);
			}
			// Initialize loaded sections not pre-populated via queueSectionData.
			boolean initializedAny = false;
			IntIterator it = col.loadedSectionYs.iterator();
			while (it.hasNext()) {
				int sy = it.nextInt();
				long secNode = PackedCoordRegistry.packSection(pos.x(), sy, pos.z());
				SectionLightState sec = this.sections.get(secNode);
				if (sec == null) {
					continue;
				}
				if (this.hasSkyLight && !sec.skyInitialized && !sec.queuedSky) {
					initializeSectionSkyLight(col, sec, pos.x(), sy, pos.z(), secNode);
					initializedAny = true;
				}
				if (this.hasBlockLight && !sec.blockInitialized && !sec.queuedBlock) {
					initializeSectionBlockLight(sec, pos.x(), sy, pos.z(), secNode);
					initializedAny = true;
				}
			}
			if (initializedAny) {
				IntIterator stitchIt = col.loadedSectionYs.iterator();
				while (stitchIt.hasNext()) {
					int sy = stitchIt.nextInt();
					SectionLightState sec = this.sections.get(PackedCoordRegistry.packSection(pos.x(), sy, pos.z()));
					if (sec != null) {
						stitchSectionWithNeighbors(sec, pos.x(), sy, pos.z());
					}
				}
			}
			publishColumnTops(zeroNode, col);
		} else {
			this.visibleEnabledColumns.remove(zeroNode);
			ColumnLightState col = this.columns.get(zeroNode);
			if (col != null) {
				col.enabled = false;
				if (!col.retained) {
					evictColumn(pos.x(), pos.z(), zeroNode, col);
				}
			}
		}
	}

	public synchronized void queueSectionData(LightLayer layer, SectionPos pos, @Nullable DataLayer data) {
		long secNode = PackedCoordRegistry.packSection(pos.x(), pos.y(), pos.z());
		long zeroNode = PackedCoordRegistry.packSection(pos.x(), 0, pos.z());

		if (data == null) {
			if (layer == LightLayer.SKY) {
				this.visibleSkyLayers.remove(secNode);
			} else {
				this.visibleBlockLayers.remove(secNode);
			}
			SectionLightState existing = this.sections.get(secNode);
			if (existing != null) {
				if (layer == LightLayer.SKY) {
					existing.queuedSky = false;
					existing.skyInitialized = false;
					existing.skyLight.fill(0);
				} else {
					existing.queuedBlock = false;
					existing.blockInitialized = false;
					existing.blockLight.fill(0);
				}
			}
			return;
		}

		ColumnLightState col = getOrCreateColumn(zeroNode);
		SectionLightState state = getOrCreateSection(col, pos.x(), pos.y(), pos.z(), secNode, false);
		NibbleCube nibble = fromDataLayer(data);
		if (layer == LightLayer.SKY && this.hasSkyLight) {
			state.skyLight = nibble;
			state.queuedSky = true;
			state.skyInitialized = true;
			this.visibleSkyLayers.put(secNode, toDataLayer(state.skyLight));
		} else if (layer == LightLayer.BLOCK && this.hasBlockLight) {
			state.blockLight = nibble;
			state.queuedBlock = true;
			state.blockInitialized = true;
			this.visibleBlockLayers.put(secNode, toDataLayer(state.blockLight));
		}
	}

	public synchronized void updateSectionStatus(SectionPos pos, boolean sectionEmpty) {
		int cx = pos.x();
		int sy = pos.y();
		int cz = pos.z();
		long zeroNode = PackedCoordRegistry.packSection(cx, 0, cz);
		long secNode = PackedCoordRegistry.packSection(cx, sy, cz);

		if (sectionEmpty) {
			ColumnLightState col = this.columns.get(zeroNode);
			if (col == null) {
				return;
			}
			SectionLightState state = this.sections.get(secNode);
			if (state != null) {
				state.nonEmptyBlocks = false;
			}
			if (this.hasSkyLight && col.sectionOcclusionMasks.remove(sy) != null) {
				recomputeAllColumnTopsAndReconcile(col, cx, cz);
			}
			return;
		}

		ColumnLightState col = getOrCreateColumn(zeroNode);
		SectionLightState state = getOrCreateSection(col, cx, sy, cz, secNode, true);
		state.nonEmptyBlocks = true;

		// Keep +/-1 vertical air buffer sections around non-empty sections.
		getOrCreateSection(col, cx, sy - 1, cz, PackedCoordRegistry.packSection(cx, sy - 1, cz), false);
		getOrCreateSection(col, cx, sy + 1, cz, PackedCoordRegistry.packSection(cx, sy + 1, cz), false);

		if (this.hasSkyLight) {
			scanSectionOcclusion(col, cx, sy, cz, col.enabled && !state.queuedSky);
			publishColumnTops(zeroNode, col);
		}
	}

	public synchronized void propagateLightSources(ChunkPos pos) {
		int cx = pos.x();
		int cz = pos.z();
		long zeroNode = PackedCoordRegistry.packSection(cx, 0, cz);
		ColumnLightState col = getOrCreateColumn(zeroNode);
		col.enabled = true;
		this.visibleEnabledColumns.put(zeroNode, Boolean.TRUE);

		if (!this.blockSource.hasChunk(cx, cz)) {
			publishColumnTops(zeroNode, col);
			return;
		}

		IntList nonEmptyYs = this.blockSource.nonEmptySectionYs(cx, cz);
		col.sectionOcclusionMasks.clear();
		Arrays.fill(col.highestOccluderY, NO_OCCLUDER);

		// Register non-empty sections with +/-1 vertical buffers and build sky-occlusion masks.
		for (int i = 0; i < nonEmptyYs.size(); i++) {
			int sy = nonEmptyYs.getInt(i);
			long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
			SectionLightState sec = getOrCreateSection(col, cx, sy, cz, secNode, true);
			sec.nonEmptyBlocks = true;
			getOrCreateSection(col, cx, sy - 1, cz, PackedCoordRegistry.packSection(cx, sy - 1, cz), false);
			getOrCreateSection(col, cx, sy + 1, cz, PackedCoordRegistry.packSection(cx, sy + 1, cz), false);
			if (this.hasSkyLight) {
				scanSectionOcclusionNoReconcile(col, cx, sy, cz);
			}
		}

		if (this.hasSkyLight) {
			recomputeColumnTopsRaw(col);
			publishColumnTops(zeroNode, col);
		}

		// Initialize skylight and seed block emitters across loaded sections.
		IntIterator it = col.loadedSectionYs.iterator();
		while (it.hasNext()) {
			int sy = it.nextInt();
			long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
			SectionLightState sec = this.sections.get(secNode);
			if (sec == null) {
				continue;
			}
			if (this.hasSkyLight && !sec.queuedSky) {
				initializeSectionSkyLight(col, sec, cx, sy, cz, secNode);
			}
			if (this.hasBlockLight && !sec.queuedBlock) {
				initializeSectionBlockLight(sec, cx, sy, cz, secNode);
			}
		}

		// Stitch all 6 faces with already-enabled neighbor sections.
		IntIterator stitchIt = col.loadedSectionYs.iterator();
		while (stitchIt.hasNext()) {
			int sy = stitchIt.nextInt();
			long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
			SectionLightState sec = this.sections.get(secNode);
			if (sec != null) {
				stitchSectionWithNeighbors(sec, cx, sy, cz);
			}
		}
	}

	public synchronized void checkBlock(BlockPos pos) {
		int x = pos.getX();
		int y = pos.getY();
		int z = pos.getZ();
		int sx = x >> 4;
		int sy = y >> 4;
		int sz = z >> 4;
		long zeroNode = PackedCoordRegistry.packSection(sx, 0, sz);
		long secNode = PackedCoordRegistry.packSection(sx, sy, sz);

		ColumnLightState col = this.columns.get(zeroNode);
		if (col == null || !col.enabled) {
			return;
		}

		boolean emptyNow = this.blockSource.isSectionEmpty(sx, sy, sz);
		SectionLightState sec = getOrCreateSection(col, sx, sy, sz, secNode, !emptyNow);
		sec.nonEmptyBlocks = !emptyNow;
		if (this.hasSkyLight && !sec.skyInitialized && !sec.queuedSky) {
			initializeSectionSkyLight(col, sec, sx, sy, sz, secNode);
		}

		// Ensure face-neighbor sections exist in enabled columns so light crosses boundaries.
		for (Direction dir : DIRECTIONS) {
			int nsx = sx + dir.getStepX();
			int nsy = sy + dir.getStepY();
			int nsz = sz + dir.getStepZ();
			long nZero = PackedCoordRegistry.packSection(nsx, 0, nsz);
			ColumnLightState nCol = this.columns.get(nZero);
			if (nCol != null && nCol.enabled) {
				getOrCreateSection(nCol, nsx, nsy, nsz, PackedCoordRegistry.packSection(nsx, nsy, nsz), false);
			}
		}

		int lx = x & 15;
		int ly = y & 15;
		int lz = z & 15;
		long blockNode = PackedCoordRegistry.packBlock(x, y, z);

		if (this.hasSkyLight && !this.skyOccludedAboveFrame) {
			boolean blocksSky = this.blockSource.blocksDirectSkyLight(x, y, z);
			int colIdx = (lz << 4) | lx;
			int oldTop = col.highestOccluderY[colIdx];
			int newTop = updateColumnMaskSingleBlock(col, sy, lx, ly, lz, blocksSky);
			if (oldTop != newTop) {
				publishColumnTops(zeroNode, col);
				reconcileSkyColumn(col, sx, sz, lx, lz, oldTop, newTop);
			}

			int curSky = sec.skyLight.get(lx, ly, lz);
			boolean directSky = isDirectSkyLit(x, y, z, col);
			if (directSky) {
				if (curSky < NibbleCube.MAX_LIGHT) {
					sec.skyLight.set(lx, ly, lz, NibbleCube.MAX_LIGHT);
					markSkyBlockDirty(secNode, x, y, z);
				}
				this.skyIncreaseQueue.enqueue(blockNode);
			} else {
				if (curSky > 0) {
					sec.skyLight.set(lx, ly, lz, 0);
					markSkyBlockDirty(secNode, x, y, z);
					this.skyDecreaseQueue.enqueue(blockNode);
					this.skyDecreaseQueue.enqueue(curSky);
				}
				enqueueLoadedSkyNeighbors(x, y, z);
			}
		}

		if (this.hasBlockLight) {
			int curBlock = sec.blockLight.get(lx, ly, lz);
			int newEmit = clampLight(this.blockSource.getEmission(x, y, z));
			int opacity = clampLight(this.blockSource.getSimpleOpacity(x, y, z));

			if (curBlock > 0 && newEmit < curBlock) {
				sec.blockLight.set(lx, ly, lz, 0);
				markBlockBlockDirty(secNode, x, y, z);
				this.blockDecreaseQueue.enqueue(blockNode);
				this.blockDecreaseQueue.enqueue(curBlock);
				if (newEmit > 0) {
					this.blockIncreaseQueue.enqueue(blockNode);
				}
			} else if (newEmit > curBlock) {
				sec.blockLight.set(lx, ly, lz, newEmit);
				markBlockBlockDirty(secNode, x, y, z);
				this.blockIncreaseQueue.enqueue(blockNode);
			}

			if (opacity < NibbleCube.MAX_LIGHT) {
				enqueueLoadedBlockNeighbors(x, y, z);
			}
		}
	}

	public synchronized int runLightUpdates() {
		int steps = 0;
		long deadlineNanos = System.nanoTime() + MAX_NANOS_PER_UPDATE;
		while (steps < MAX_STEPS_PER_UPDATE) {
			if (steps >= MIN_STEPS_BEFORE_TIME_CAP && (steps & 255) == 0 && System.nanoTime() >= deadlineNanos) {
				break;
			}
			if (!this.blockDecreaseQueue.isEmpty()) {
				long node = this.blockDecreaseQueue.dequeueLong();
				int oldLight = (int) this.blockDecreaseQueue.dequeueLong();
				processBlockDecrease(node, oldLight);
			} else if (!this.blockIncreaseQueue.isEmpty()) {
				processBlockIncrease(this.blockIncreaseQueue.dequeueLong());
			} else if (!this.skyDecreaseQueue.isEmpty()) {
				long node = this.skyDecreaseQueue.dequeueLong();
				int oldLight = (int) this.skyDecreaseQueue.dequeueLong();
				processSkyDecrease(node, oldLight);
			} else if (!this.skyIncreaseQueue.isEmpty()) {
				processSkyIncrease(this.skyIncreaseQueue.dequeueLong());
			} else {
				break;
			}
			steps++;
		}

		publishDirtySections();
		this.blockSource.clearCache();
		return steps;
	}

	private void initializeSectionSkyLight(
		ColumnLightState col,
		SectionLightState sec,
		int cx,
		int sy,
		int cz,
		long secNode
	) {
		sec.skyLight.fill(0);
		sec.skyInitialized = true;
		if (this.skyOccludedAboveFrame) {
			markSkyDirty(secNode);
			return;
		}

		int minX = cx << 4;
		int minY = sy << 4;
		int maxY = minY + 15;
		int minZ = cz << 4;

		boolean allExposed = !sec.nonEmptyBlocks;
		boolean allUnder = true;
		for (int i = 0; i < 256; i++) {
			int top = col.highestOccluderY[i];
			if (top == NO_OCCLUDER) {
				allUnder = false;
			} else {
				if (minY <= top) {
					allExposed = false;
				}
				if (maxY > top) {
					allUnder = false;
				}
			}
		}

		if (allExposed) {
			sec.skyLight.fill(NibbleCube.MAX_LIGHT);
			markSkyDirty(secNode);
			return;
		}
		if (allUnder) {
			markSkyDirty(secNode);
			return;
		}

		for (int lz = 0; lz < 16; lz++) {
			int wz = minZ + lz;
			for (int lx = 0; lx < 16; lx++) {
				int wx = minX + lx;
				int top = col.highestOccluderY[(lz << 4) | lx];
				if (top != NO_OCCLUDER && maxY <= top) {
					continue;
				}
				int startLy = top == NO_OCCLUDER ? 0 : Math.max(0, (top - minY) + 1);
				for (int ly = startLy; ly < 16; ly++) {
					int wy = minY + ly;
					if (!sec.nonEmptyBlocks
						|| (this.blockSource.getSimpleOpacity(wx, wy, wz) == 0 && !this.blockSource.blocksDirectSkyLight(wx, wy, wz))) {
						sec.skyLight.set(lx, ly, lz, NibbleCube.MAX_LIGHT);
					}
				}
			}
		}

		// Seed sky propagation at direct-sky boundary voxels.
		for (int ly = 0; ly < 16; ly++) {
			int wy = minY + ly;
			for (int lz = 0; lz < 16; lz++) {
				int wz = minZ + lz;
				for (int lx = 0; lx < 16; lx++) {
					if (sec.skyLight.get(lx, ly, lz) != NibbleCube.MAX_LIGHT) {
						continue;
					}
					int wx = minX + lx;
					if (hasSkyPropagationTarget(sec, lx, ly, lz, wx, wy, wz)) {
						this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, wy, wz));
					}
				}
			}
		}
		markSkyDirty(secNode);
	}

	private boolean hasSkyPropagationTarget(SectionLightState sec, int lx, int ly, int lz, int wx, int wy, int wz) {
		for (Direction dir : DIRECTIONS) {
			int nlx = lx + dir.getStepX();
			int nly = ly + dir.getStepY();
			int nlz = lz + dir.getStepZ();
			if (((nlx | nly | nlz) & ~15) == 0) {
				if (sec.skyLight.get(nlx, nly, nlz) < NibbleCube.MAX_LIGHT
					&& this.blockSource.getSimpleOpacity(wx + dir.getStepX(), wy + dir.getStepY(), wz + dir.getStepZ()) < NibbleCube.MAX_LIGHT) {
					return true;
				}
			} else if (dir == Direction.DOWN) {
				int nwx = wx;
				int nwy = wy - 1;
				int nwz = wz;
				if (this.blockSource.getSimpleOpacity(nwx, nwy, nwz) < NibbleCube.MAX_LIGHT) {
					SectionLightState below = this.sections.get(PackedCoordRegistry.packSection(nwx >> 4, nwy >> 4, nwz >> 4));
					if (below != null && below.skyLight.get(nwx & 15, 15, nwz & 15) < NibbleCube.MAX_LIGHT) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private void initializeSectionBlockLight(SectionLightState sec, int cx, int sy, int cz, long secNode) {
		sec.blockLight.fill(0);
		sec.blockInitialized = true;
		if (!sec.nonEmptyBlocks) {
			markBlockDirty(secNode);
			return;
		}
		int minX = cx << 4;
		int minY = sy << 4;
		int minZ = cz << 4;
		boolean foundEmitter = false;

		for (int ly = 0; ly < 16; ly++) {
			int wy = minY + ly;
			for (int lz = 0; lz < 16; lz++) {
				int wz = minZ + lz;
				for (int lx = 0; lx < 16; lx++) {
					int wx = minX + lx;
					int emit = clampLight(this.blockSource.getEmission(wx, wy, wz));
					if (emit > 0) {
						sec.blockLight.set(lx, ly, lz, emit);
						this.blockIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, wy, wz));
						foundEmitter = true;
					}
				}
			}
		}
		if (foundEmitter || this.visibleBlockLayers.containsKey(secNode)) {
			markBlockDirty(secNode);
		}
	}

	private void stitchSectionWithNeighbors(SectionLightState sec, int cx, int sy, int cz) {
		for (Direction dir : DIRECTIONS) {
			int ncx = cx + dir.getStepX();
			int nsy = sy + dir.getStepY();
			int ncz = cz + dir.getStepZ();
			long nZero = PackedCoordRegistry.packSection(ncx, 0, ncz);
			ColumnLightState nCol = this.columns.get(nZero);
			if (nCol == null || !nCol.enabled) {
				continue;
			}
			SectionLightState neighbor = this.sections.get(PackedCoordRegistry.packSection(ncx, nsy, ncz));
			if (neighbor == null) {
				continue;
			}
			stitchFace(sec, cx, sy, cz, neighbor, ncx, nsy, ncz, dir);
		}
	}

	private void stitchFace(
		SectionLightState sec,
		int cx,
		int sy,
		int cz,
		SectionLightState neighbor,
		int ncx,
		int nsy,
		int ncz,
		Direction dir
	) {
		boolean skipBlock = !this.hasBlockLight
			|| (sec.blockLight.isUniform() && neighbor.blockLight.isUniform()
				&& sec.blockLight.uniformValue() == neighbor.blockLight.uniformValue());
		boolean skipSky = !this.hasSkyLight
			|| (sec.skyLight.isUniform() && neighbor.skyLight.isUniform()
				&& sec.skyLight.uniformValue() == neighbor.skyLight.uniformValue());
		if (skipBlock && skipSky) {
			return;
		}

		int minX = cx << 4;
		int minY = sy << 4;
		int minZ = cz << 4;
		int nMinX = ncx << 4;
		int nMinY = nsy << 4;
		int nMinZ = ncz << 4;

		for (int a = 0; a < 16; a++) {
			for (int b = 0; b < 16; b++) {
				int lx, ly, lz, nlx, nly, nlz;
				switch (dir) {
					case EAST -> { lx = 15; ly = a; lz = b; nlx = 0; nly = a; nlz = b; }
					case WEST -> { lx = 0; ly = a; lz = b; nlx = 15; nly = a; nlz = b; }
					case UP -> { lx = a; ly = 15; lz = b; nlx = a; nly = 0; nlz = b; }
					case DOWN -> { lx = a; ly = 0; lz = b; nlx = a; nly = 15; nlz = b; }
					case SOUTH -> { lx = a; ly = b; lz = 15; nlx = a; nly = b; nlz = 0; }
					case NORTH -> { lx = a; ly = b; lz = 0; nlx = a; nly = b; nlz = 15; }
					default -> throw new IllegalStateException();
				}

				int wx = minX + lx;
				int wy = minY + ly;
				int wz = minZ + lz;
				int nwx = nMinX + nlx;
				int nwy = nMinY + nly;
				int nwz = nMinZ + nlz;

				if (!skipBlock) {
					int cB = sec.blockLight.get(lx, ly, lz);
					int nB = neighbor.blockLight.get(nlx, nly, nlz);
					if (cB > nB + 1) {
						int targetOp = neighbor.nonEmptyBlocks ? clampLight(this.blockSource.getSimpleOpacity(nwx, nwy, nwz)) : 0;
						if (targetOp < NibbleCube.MAX_LIGHT && cB - Math.max(1, targetOp) > nB) {
							this.blockIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, wy, wz));
						}
					} else if (nB > cB + 1) {
						int targetOp = sec.nonEmptyBlocks ? clampLight(this.blockSource.getSimpleOpacity(wx, wy, wz)) : 0;
						if (targetOp < NibbleCube.MAX_LIGHT && nB - Math.max(1, targetOp) > cB) {
							this.blockIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nwx, nwy, nwz));
						}
					}
				}

				if (!skipSky) {
					int cS = sec.skyLight.get(lx, ly, lz);
					int nS = neighbor.skyLight.get(nlx, nly, nlz);
					boolean downwardFromSec = dir == Direction.DOWN && cS == NibbleCube.MAX_LIGHT && nS < NibbleCube.MAX_LIGHT;
					boolean downwardFromNeighbor = dir == Direction.UP && nS == NibbleCube.MAX_LIGHT && cS < NibbleCube.MAX_LIGHT;
					if (cS > nS + 1 || downwardFromSec) {
						int targetOp = neighbor.nonEmptyBlocks ? clampLight(this.blockSource.getSimpleOpacity(nwx, nwy, nwz)) : 0;
						if (targetOp < NibbleCube.MAX_LIGHT) {
							boolean canStep = (downwardFromSec && targetOp == 0 && !this.blockSource.blocksDirectSkyLight(nwx, nwy, nwz))
								|| (cS - Math.max(1, targetOp) > nS);
							if (canStep) {
								this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, wy, wz));
							}
						}
					} else if (nS > cS + 1 || downwardFromNeighbor) {
						int targetOp = sec.nonEmptyBlocks ? clampLight(this.blockSource.getSimpleOpacity(wx, wy, wz)) : 0;
						if (targetOp < NibbleCube.MAX_LIGHT) {
							boolean canStep = (downwardFromNeighbor && targetOp == 0 && !this.blockSource.blocksDirectSkyLight(wx, wy, wz))
								|| (nS - Math.max(1, targetOp) > cS);
							if (canStep) {
								this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nwx, nwy, nwz));
							}
						}
					}
				}
			}
		}
	}

	private void processBlockDecrease(long blockNode, int oldLight) {
		int x = PackedCoordRegistry.unpackBlockX(blockNode);
		int y = PackedCoordRegistry.unpackBlockY(blockNode);
		int z = PackedCoordRegistry.unpackBlockZ(blockNode);

		int selfEmit = clampLight(this.blockSource.getEmission(x, y, z));
		if (selfEmit > 0) {
			this.blockIncreaseQueue.enqueue(blockNode);
		}

		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			long nSecNode = PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4);
			SectionLightState nSec = this.sections.get(nSecNode);
			if (nSec == null) {
				continue;
			}
			int nlx = nx & 15;
			int nly = ny & 15;
			int nlz = nz & 15;
			int nLight = nSec.blockLight.get(nlx, nly, nlz);
			if (nLight == 0) {
				continue;
			}

			long neighborNode = PackedCoordRegistry.packBlock(nx, ny, nz);
			if (nLight < oldLight) {
				nSec.blockLight.set(nlx, nly, nlz, 0);
				markBlockBlockDirty(nSecNode, nx, ny, nz);
				this.blockDecreaseQueue.enqueue(neighborNode);
				this.blockDecreaseQueue.enqueue(nLight);
				if (clampLight(this.blockSource.getEmission(nx, ny, nz)) > 0) {
					this.blockIncreaseQueue.enqueue(neighborNode);
				}
			} else {
				this.blockIncreaseQueue.enqueue(neighborNode);
			}
		}
	}

	private void processBlockIncrease(long blockNode) {
		int x = PackedCoordRegistry.unpackBlockX(blockNode);
		int y = PackedCoordRegistry.unpackBlockY(blockNode);
		int z = PackedCoordRegistry.unpackBlockZ(blockNode);
		long secNode = PackedCoordRegistry.packSection(x >> 4, y >> 4, z >> 4);
		SectionLightState sec = this.sections.get(secNode);
		if (sec == null) {
			return;
		}
		int lx = x & 15;
		int ly = y & 15;
		int lz = z & 15;
		int currentLight = sec.blockLight.get(lx, ly, lz);
		int emit = clampLight(this.blockSource.getEmission(x, y, z));
		if (emit > currentLight) {
			currentLight = emit;
			sec.blockLight.set(lx, ly, lz, currentLight);
			markBlockBlockDirty(secNode, x, y, z);
		}
		if (currentLight <= 1) {
			return;
		}

		boolean fromUsesShape = this.blockSource.usesShapeForLightOcclusion(x, y, z);
		int maxPossible = currentLight - 1;
		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			long nSecNode = PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4);
			SectionLightState existingSec = this.sections.get(nSecNode);
			int nlx = nx & 15;
			int nly = ny & 15;
			int nlz = nz & 15;
			if (existingSec != null && existingSec.blockLight.get(nlx, nly, nlz) >= maxPossible) {
				continue;
			}
			int dampening = this.blockSource.getDirectionalDampening(x, y, z, fromUsesShape, nx, ny, nz, dir);
			int propagated = currentLight - Math.max(1, dampening);
			if (propagated <= 0) {
				continue;
			}
			SectionLightState nSec = existingSec != null
				? existingSec
				: getOrLazilyCreateLoadedSection(nx >> 4, ny >> 4, nz >> 4, nSecNode);
			if (nSec == null) {
				continue;
			}
			if (propagated > nSec.blockLight.get(nlx, nly, nlz)) {
				nSec.blockLight.set(nlx, nly, nlz, propagated);
				markBlockBlockDirty(nSecNode, nx, ny, nz);
				this.blockIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nx, ny, nz));
			}
		}
	}

	private void processSkyDecrease(long blockNode, int oldLight) {
		int x = PackedCoordRegistry.unpackBlockX(blockNode);
		int y = PackedCoordRegistry.unpackBlockY(blockNode);
		int z = PackedCoordRegistry.unpackBlockZ(blockNode);
		long zeroNode = PackedCoordRegistry.packSection(x >> 4, 0, z >> 4);
		ColumnLightState col = this.columns.get(zeroNode);
		if (col != null && isDirectSkyLit(x, y, z, col)) {
			this.skyIncreaseQueue.enqueue(blockNode);
		}

		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			long nSecNode = PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4);
			SectionLightState nSec = this.sections.get(nSecNode);
			if (nSec == null) {
				continue;
			}
			int nlx = nx & 15;
			int nly = ny & 15;
			int nlz = nz & 15;
			int nLight = nSec.skyLight.get(nlx, nly, nlz);
			if (nLight == 0) {
				continue;
			}

			long neighborNode = PackedCoordRegistry.packBlock(nx, ny, nz);
			ColumnLightState nCol = ((nx >> 4) == (x >> 4) && (nz >> 4) == (z >> 4))
				? col
				: this.columns.get(PackedCoordRegistry.packSection(nx >> 4, 0, nz >> 4));
			if (nCol != null && isDirectSkyLit(nx, ny, nz, nCol)) {
				this.skyIncreaseQueue.enqueue(neighborNode);
				continue;
			}

			boolean downwardFullBeam = dir == Direction.DOWN
				&& oldLight == NibbleCube.MAX_LIGHT
				&& nLight == NibbleCube.MAX_LIGHT;
			if (downwardFullBeam || nLight < oldLight) {
				nSec.skyLight.set(nlx, nly, nlz, 0);
				markSkyBlockDirty(nSecNode, nx, ny, nz);
				this.skyDecreaseQueue.enqueue(neighborNode);
				this.skyDecreaseQueue.enqueue(nLight);
			} else {
				this.skyIncreaseQueue.enqueue(neighborNode);
			}
		}
	}

	private void processSkyIncrease(long blockNode) {
		int x = PackedCoordRegistry.unpackBlockX(blockNode);
		int y = PackedCoordRegistry.unpackBlockY(blockNode);
		int z = PackedCoordRegistry.unpackBlockZ(blockNode);
		long secNode = PackedCoordRegistry.packSection(x >> 4, y >> 4, z >> 4);
		SectionLightState sec = this.sections.get(secNode);
		if (sec == null) {
			return;
		}
		int lx = x & 15;
		int ly = y & 15;
		int lz = z & 15;
		int currentLight = sec.skyLight.get(lx, ly, lz);
		ColumnLightState col = this.columns.get(PackedCoordRegistry.packSection(x >> 4, 0, z >> 4));
		if (col != null && isDirectSkyLit(x, y, z, col) && currentLight < NibbleCube.MAX_LIGHT) {
			currentLight = NibbleCube.MAX_LIGHT;
			sec.skyLight.set(lx, ly, lz, NibbleCube.MAX_LIGHT);
			markSkyBlockDirty(secNode, x, y, z);
		}
		if (currentLight <= 1) {
			return;
		}

		boolean fromUsesShape = this.blockSource.usesShapeForLightOcclusion(x, y, z);
		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			long nSecNode = PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4);
			// Only propagate skylight into active sections so floating blocks above void don't allocate empty air downward.
			SectionLightState nSec = this.sections.get(nSecNode);
			if (nSec == null) {
				continue;
			}
			int nlx = nx & 15;
			int nly = ny & 15;
			int nlz = nz & 15;
			int existingLight = nSec.skyLight.get(nlx, nly, nlz);
			boolean mayBeamDown = dir == Direction.DOWN && currentLight == NibbleCube.MAX_LIGHT;
			int maxPossible = mayBeamDown ? NibbleCube.MAX_LIGHT : currentLight - 1;
			if (existingLight >= maxPossible) {
				continue;
			}
			int dampening = this.blockSource.getDirectionalDampening(x, y, z, fromUsesShape, nx, ny, nz, dir);
			int propagated;
			if (mayBeamDown && dampening == 0 && !this.blockSource.blocksDirectSkyLight(nx, ny, nz)) {
				propagated = NibbleCube.MAX_LIGHT;
			} else {
				propagated = currentLight - Math.max(1, dampening);
			}
			if (propagated > existingLight) {
				nSec.skyLight.set(nlx, nly, nlz, propagated);
				markSkyBlockDirty(nSecNode, nx, ny, nz);
				this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nx, ny, nz));
			}
		}
	}

	private void scanSectionOcclusion(ColumnLightState col, int cx, int sy, int cz, boolean reconcile) {
		int[] prevTops = reconcile ? col.highestOccluderY.clone() : null;
		scanSectionOcclusionNoReconcile(col, cx, sy, cz);
		recomputeColumnTopsRaw(col);
		if (reconcile && prevTops != null) {
			for (int lz = 0; lz < 16; lz++) {
				for (int lx = 0; lx < 16; lx++) {
					int idx = (lz << 4) | lx;
					if (prevTops[idx] != col.highestOccluderY[idx]) {
						reconcileSkyColumn(col, cx, cz, lx, lz, prevTops[idx], col.highestOccluderY[idx]);
					}
				}
			}
		}
	}

	private void scanSectionOcclusionNoReconcile(ColumnLightState col, int cx, int sy, int cz) {
		if (this.blockSource.isSectionEmpty(cx, sy, cz)) {
			col.sectionOcclusionMasks.remove(sy);
			return;
		}
		int minX = cx << 4;
		int minY = sy << 4;
		int minZ = cz << 4;
		short[] masks = null;
		for (int lz = 0; lz < 16; lz++) {
			int wz = minZ + lz;
			for (int lx = 0; lx < 16; lx++) {
				int wx = minX + lx;
				int bits = 0;
				for (int ly = 0; ly < 16; ly++) {
					if (this.blockSource.blocksDirectSkyLight(wx, minY + ly, wz)) {
						bits |= (1 << ly);
					}
				}
				if (bits != 0) {
					if (masks == null) {
						masks = new short[256];
					}
					masks[(lz << 4) | lx] = (short) bits;
				}
			}
		}
		if (masks != null) {
			col.sectionOcclusionMasks.put(sy, masks);
		} else {
			col.sectionOcclusionMasks.remove(sy);
		}
	}

	private int updateColumnMaskSingleBlock(ColumnLightState col, int sy, int lx, int ly, int lz, boolean blocksSky) {
		int colIdx = (lz << 4) | lx;
		int bit = 1 << ly;
		short[] masks = col.sectionOcclusionMasks.get(sy);
		if (blocksSky) {
			if (masks == null) {
				masks = new short[256];
				col.sectionOcclusionMasks.put(sy, masks);
			}
			masks[colIdx] = (short) ((masks[colIdx] & 0xFFFF) | bit);
			int worldY = (sy << 4) | ly;
			if (col.highestOccluderY[colIdx] == NO_OCCLUDER || worldY > col.highestOccluderY[colIdx]) {
				col.highestOccluderY[colIdx] = worldY;
			}
			return col.highestOccluderY[colIdx];
		}

		if (masks != null) {
			int updated = (masks[colIdx] & 0xFFFF) & ~bit;
			masks[colIdx] = (short) updated;
			if (updated == 0 && isAllZero(masks)) {
				col.sectionOcclusionMasks.remove(sy);
			}
		}
		int worldY = (sy << 4) | ly;
		if (col.highestOccluderY[colIdx] == worldY) {
			col.highestOccluderY[colIdx] = recomputeSingleColumnTop(col, colIdx);
		}
		return col.highestOccluderY[colIdx];
	}

	private void recomputeColumnTopsRaw(ColumnLightState col) {
		Arrays.fill(col.highestOccluderY, NO_OCCLUDER);
		for (Int2ObjectMap.Entry<short[]> entry : col.sectionOcclusionMasks.int2ObjectEntrySet()) {
			int baseY = entry.getIntKey() << 4;
			short[] masks = entry.getValue();
			for (int i = 0; i < 256; i++) {
				int mask = masks[i] & 0xFFFF;
				if (mask != 0) {
					int highestBit = 31 - Integer.numberOfLeadingZeros(mask);
					int candidate = baseY + highestBit;
					if (col.highestOccluderY[i] == NO_OCCLUDER || candidate > col.highestOccluderY[i]) {
						col.highestOccluderY[i] = candidate;
					}
				}
			}
		}
	}

	private void recomputeAllColumnTopsAndReconcile(ColumnLightState col, int cx, int cz) {
		int[] prev = col.highestOccluderY.clone();
		recomputeColumnTopsRaw(col);
		publishColumnTops(PackedCoordRegistry.packSection(cx, 0, cz), col);
		if (!col.enabled) {
			return;
		}
		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				int idx = (lz << 4) | lx;
				if (prev[idx] != col.highestOccluderY[idx]) {
					reconcileSkyColumn(col, cx, cz, lx, lz, prev[idx], col.highestOccluderY[idx]);
				}
			}
		}
	}

	private int recomputeSingleColumnTop(ColumnLightState col, int colIdx) {
		int best = NO_OCCLUDER;
		for (Int2ObjectMap.Entry<short[]> entry : col.sectionOcclusionMasks.int2ObjectEntrySet()) {
			int mask = entry.getValue()[colIdx] & 0xFFFF;
			if (mask != 0) {
				int candidate = (entry.getIntKey() << 4) + (31 - Integer.numberOfLeadingZeros(mask));
				if (best == NO_OCCLUDER || candidate > best) {
					best = candidate;
				}
			}
		}
		return best;
	}

	private void reconcileSkyColumn(ColumnLightState col, int cx, int cz, int lx, int lz, int oldTop, int newTop) {
		if (this.skyOccludedAboveFrame || oldTop == newTop || col.loadedSectionYs.isEmpty()) {
			return;
		}
		int wx = (cx << 4) | lx;
		int wz = (cz << 4) | lz;
		boolean shadowedMore = isHigherTop(newTop, oldTop);

		IntIterator it = col.loadedSectionYs.iterator();
		while (it.hasNext()) {
			int sy = it.nextInt();
			int secMinY = sy << 4;
			int secMaxY = secMinY + 15;
			if (shadowedMore) {
				// Direct sky lost on Y in (oldTop, newTop].
				if (secMinY > newTop || (oldTop != NO_OCCLUDER && secMaxY <= oldTop)) {
					continue;
				}
				long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
				SectionLightState sec = this.sections.get(secNode);
				if (sec == null) {
					continue;
				}
				int fromLy = oldTop == NO_OCCLUDER ? 0 : Math.max(0, (oldTop + 1) - secMinY);
				int toLy = Math.min(15, newTop - secMinY);
				for (int ly = fromLy; ly <= toLy; ly++) {
					int prev = sec.skyLight.get(lx, ly, lz);
					if (prev > 0) {
						sec.skyLight.set(lx, ly, lz, 0);
						markSkyBlockDirty(secNode, wx, secMinY + ly, wz);
						this.skyDecreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, secMinY + ly, wz));
						this.skyDecreaseQueue.enqueue(prev);
					}
				}
			} else {
				// Direct sky gained on Y in (newTop, oldTop].
				if (secMinY > oldTop || (newTop != NO_OCCLUDER && secMaxY <= newTop)) {
					continue;
				}
				long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
				SectionLightState sec = this.sections.get(secNode);
				if (sec == null) {
					continue;
				}
				int fromLy = newTop == NO_OCCLUDER ? 0 : Math.max(0, (newTop + 1) - secMinY);
				int toLy = Math.min(15, oldTop - secMinY);
				for (int ly = fromLy; ly <= toLy; ly++) {
					int wy = secMinY + ly;
					if (this.blockSource.getSimpleOpacity(wx, wy, wz) == 0 && !this.blockSource.blocksDirectSkyLight(wx, wy, wz)) {
						if (sec.skyLight.get(lx, ly, lz) < NibbleCube.MAX_LIGHT) {
							sec.skyLight.set(lx, ly, lz, NibbleCube.MAX_LIGHT);
							markSkyBlockDirty(secNode, wx, wy, wz);
						}
						this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(wx, wy, wz));
					}
				}
			}
		}
	}

	private boolean isDirectSkyLit(int x, int y, int z, ColumnLightState col) {
		if (!this.hasSkyLight || this.skyOccludedAboveFrame) {
			return false;
		}
		int top = col.highestOccluderY[((z & 15) << 4) | (x & 15)];
		return isExposedToDirectSky(y, top)
			&& this.blockSource.getSimpleOpacity(x, y, z) == 0
			&& !this.blockSource.blocksDirectSkyLight(x, y, z);
	}

	private static boolean isExposedToDirectSky(int y, int topOccluderY) {
		return topOccluderY == NO_OCCLUDER || y > topOccluderY;
	}

	private static boolean isHigherTop(int candidate, int reference) {
		if (candidate == NO_OCCLUDER) {
			return false;
		}
		if (reference == NO_OCCLUDER) {
			return true;
		}
		return candidate > reference;
	}

	private void enqueueLoadedSkyNeighbors(int x, int y, int z) {
		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			SectionLightState nSec = this.sections.get(PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4));
			if (nSec != null && nSec.skyLight.get(nx & 15, ny & 15, nz & 15) > 1) {
				this.skyIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nx, ny, nz));
			}
		}
	}

	private void enqueueLoadedBlockNeighbors(int x, int y, int z) {
		for (Direction dir : DIRECTIONS) {
			int nx = x + dir.getStepX();
			int ny = y + dir.getStepY();
			int nz = z + dir.getStepZ();
			SectionLightState nSec = this.sections.get(PackedCoordRegistry.packSection(nx >> 4, ny >> 4, nz >> 4));
			if (nSec != null && nSec.blockLight.get(nx & 15, ny & 15, nz & 15) > 1) {
				this.blockIncreaseQueue.enqueue(PackedCoordRegistry.packBlock(nx, ny, nz));
			}
		}
	}

	private ColumnLightState getOrCreateColumn(long zeroNode) {
		ColumnLightState col = this.columns.get(zeroNode);
		if (col == null) {
			col = new ColumnLightState();
			this.columns.put(zeroNode, col);
		}
		return col;
	}

	private SectionLightState getOrCreateSection(
		ColumnLightState col,
		int cx,
		int sy,
		int cz,
		long secNode,
		boolean nonEmpty
	) {
		SectionLightState sec = this.sections.get(secNode);
		if (sec != null) {
			return sec;
		}
		sec = new SectionLightState(nonEmpty);
		this.sections.put(secNode, sec);
		col.loadedSectionYs.add(sy);
		if (this.hasSkyLight && col.enabled && !nonEmpty) {
			initializeSectionSkyLight(col, sec, cx, sy, cz, secNode);
		}
		return sec;
	}

	private @Nullable SectionLightState getOrLazilyCreateLoadedSection(int sx, int sy, int sz, long secNode) {
		SectionLightState existing = this.sections.get(secNode);
		if (existing != null) {
			return existing;
		}
		ColumnLightState col = this.columns.get(PackedCoordRegistry.packSection(sx, 0, sz));
		if (col == null || !col.enabled) {
			return null;
		}
		boolean nonEmpty = !this.blockSource.isSectionEmpty(sx, sy, sz);
		SectionLightState created = getOrCreateSection(col, sx, sy, sz, secNode, nonEmpty);
		if (this.hasSkyLight && !created.skyInitialized) {
			initializeSectionSkyLight(col, created, sx, sy, sz, secNode);
		}
		return created;
	}

	private void evictColumn(int cx, int cz, long zeroNode, ColumnLightState col) {
		IntIterator it = col.loadedSectionYs.iterator();
		while (it.hasNext()) {
			int sy = it.nextInt();
			long secNode = PackedCoordRegistry.packSection(cx, sy, cz);
			this.sections.remove(secNode);
			this.visibleSkyLayers.remove(secNode);
			this.visibleBlockLayers.remove(secNode);
			this.dirtySkySections.remove(secNode);
			this.dirtyBlockSections.remove(secNode);
			this.affectedSkySections.remove(secNode);
			this.affectedBlockSections.remove(secNode);
		}
		this.columns.remove(zeroNode);
		this.visibleColumnTops.remove(zeroNode);
		this.visibleEnabledColumns.remove(zeroNode);
	}

	private void markSkyDirty(long secNode) {
		this.dirtySkySections.add(secNode);
		this.affectedSkySections.add(secNode);
	}

	private void markBlockDirty(long secNode) {
		this.dirtyBlockSections.add(secNode);
		this.affectedBlockSections.add(secNode);
	}

	private void markSkyBlockDirty(long secNode, int blockX, int blockY, int blockZ) {
		this.dirtySkySections.add(secNode);
		addAffectedSections(this.affectedSkySections, blockX, blockY, blockZ);
	}

	private void markBlockBlockDirty(long secNode, int blockX, int blockY, int blockZ) {
		this.dirtyBlockSections.add(secNode);
		addAffectedSections(this.affectedBlockSections, blockX, blockY, blockZ);
	}

	private static void addAffectedSections(LongOpenHashSet target, int blockX, int blockY, int blockZ) {
		int minSx = (blockX - 1) >> 4;
		int maxSx = (blockX + 1) >> 4;
		int minSy = (blockY - 1) >> 4;
		int maxSy = (blockY + 1) >> 4;
		int minSz = (blockZ - 1) >> 4;
		int maxSz = (blockZ + 1) >> 4;
		if (minSx == maxSx && minSy == maxSy && minSz == maxSz) {
			target.add(PackedCoordRegistry.packSection(minSx, minSy, minSz));
			return;
		}
		for (int sx = minSx; sx <= maxSx; sx++) {
			for (int sy = minSy; sy <= maxSy; sy++) {
				for (int sz = minSz; sz <= maxSz; sz++) {
					target.add(PackedCoordRegistry.packSection(sx, sy, sz));
				}
			}
		}
	}

	private void publishColumnTops(long zeroNode, ColumnLightState col) {
		this.visibleColumnTops.put(zeroNode, col.highestOccluderY.clone());
	}

	private void publishDirtySections() {
		if (!this.dirtySkySections.isEmpty()) {
			LongIterator it = this.dirtySkySections.iterator();
			while (it.hasNext()) {
				long secNode = it.nextLong();
				SectionLightState sec = this.sections.get(secNode);
				if (sec != null) {
					sec.skyLight.compact();
					this.visibleSkyLayers.put(secNode, toDataLayer(sec.skyLight));
				}
			}
			this.dirtySkySections.clear();
		}
		if (!this.affectedSkySections.isEmpty()) {
			LongIterator it = this.affectedSkySections.iterator();
			while (it.hasNext()) {
				long node = it.nextLong();
				this.blockSource.onLightUpdate(
					LightLayer.SKY,
					SectionPos.of(
						PackedCoordRegistry.unpackSectionX(node),
						PackedCoordRegistry.unpackSectionY(node),
						PackedCoordRegistry.unpackSectionZ(node)
					)
				);
			}
			this.affectedSkySections.clear();
		}
		if (!this.dirtyBlockSections.isEmpty()) {
			LongIterator it = this.dirtyBlockSections.iterator();
			while (it.hasNext()) {
				long secNode = it.nextLong();
				SectionLightState sec = this.sections.get(secNode);
				if (sec != null) {
					sec.blockLight.compact();
					this.visibleBlockLayers.put(secNode, toDataLayer(sec.blockLight));
				}
			}
			this.dirtyBlockSections.clear();
		}
		if (!this.affectedBlockSections.isEmpty()) {
			LongIterator it = this.affectedBlockSections.iterator();
			while (it.hasNext()) {
				long node = it.nextLong();
				this.blockSource.onLightUpdate(
					LightLayer.BLOCK,
					SectionPos.of(
						PackedCoordRegistry.unpackSectionX(node),
						PackedCoordRegistry.unpackSectionY(node),
						PackedCoordRegistry.unpackSectionZ(node)
					)
				);
			}
			this.affectedBlockSections.clear();
		}
	}

	private static DataLayer toDataLayer(NibbleCube cube) {
		if (cube.isUniform()) {
			return new DataLayer(cube.uniformValue());
		}
		return new DataLayer(cube.copyRawBytes());
	}

	private static NibbleCube fromDataLayer(DataLayer layer) {
		if (layer.isDefinitelyHomogenous()) {
			return new NibbleCube(layer.get(0, 0, 0));
		}
		return NibbleCube.fromRawBytes(layer.getData());
	}

	private static boolean isAllZero(short[] array) {
		for (short s : array) {
			if (s != 0) {
				return false;
			}
		}
		return true;
	}

	private static int clampLight(int value) {
		if (value <= 0) {
			return 0;
		}
		return Math.min(value, NibbleCube.MAX_LIGHT);
	}

	private static final class SectionLightState {
		NibbleCube skyLight = new NibbleCube(0);
		NibbleCube blockLight = new NibbleCube(0);
		boolean nonEmptyBlocks;
		boolean skyInitialized;
		boolean blockInitialized;
		boolean queuedSky;
		boolean queuedBlock;

		SectionLightState(boolean nonEmptyBlocks) {
			this.nonEmptyBlocks = nonEmptyBlocks;
		}
	}

	private static final class ColumnLightState {
		final Int2ObjectOpenHashMap<short[]> sectionOcclusionMasks = new Int2ObjectOpenHashMap<>();
		final int[] highestOccluderY = new int[256];
		final IntOpenHashSet loadedSectionYs = new IntOpenHashSet();
		boolean enabled;
		boolean retained;

		ColumnLightState() {
			Arrays.fill(this.highestOccluderY, NO_OCCLUDER);
		}
	}

	private final class LayerListener implements LayerLightEventListener {
		private final LightLayer layer;

		LayerListener(LightLayer layer) {
			this.layer = layer;
		}

		@Override
		public @Nullable DataLayer getDataLayerData(SectionPos pos) {
			return CubicLevelLightEngine.this.getDataLayerData(this.layer, pos);
		}

		@Override
		public int getLightValue(BlockPos pos) {
			return this.layer == LightLayer.SKY
				? CubicLevelLightEngine.this.getSkyLight(pos)
				: CubicLevelLightEngine.this.getBlockLight(pos);
		}

		@Override
		public void checkBlock(BlockPos pos) {
			CubicLevelLightEngine.this.checkBlock(pos);
		}

		@Override
		public boolean hasLightWork() {
			return CubicLevelLightEngine.this.hasLightWork();
		}

		@Override
		public int runLightUpdates() {
			return CubicLevelLightEngine.this.runLightUpdates();
		}

		@Override
		public void updateSectionStatus(SectionPos pos, boolean sectionEmpty) {
			CubicLevelLightEngine.this.updateSectionStatus(pos, sectionEmpty);
		}

		@Override
		public void setLightEnabled(ChunkPos pos, boolean enable) {
			CubicLevelLightEngine.this.setLightEnabled(pos, enable);
		}

		@Override
		public void propagateLightSources(ChunkPos pos) {
			CubicLevelLightEngine.this.propagateLightSources(pos);
		}
	}

	// BlockSource backed by LightChunkGetter and sparse CubicChunkAccess sections.
	private static final class VanillaBlockSource implements BlockSource {
		private final LightChunkGetter chunkSource;
		private final long[] cachedChunkPos = {ChunkPos.INVALID_CHUNK_POS, ChunkPos.INVALID_CHUNK_POS};
		private final @Nullable LightChunk[] cachedChunks = new LightChunk[2];
		private boolean hasCachedSection;
		private long cachedSectionKey;
		private @Nullable LevelChunkSection cachedSection;
		private final BlockPos.MutableBlockPos fallbackPos = new BlockPos.MutableBlockPos();

		VanillaBlockSource(LightChunkGetter chunkSource) {
			this.chunkSource = chunkSource;
		}

		@Override
		public boolean hasChunk(int chunkX, int chunkZ) {
			return getChunk(chunkX, chunkZ) != null;
		}

		@Override
		public IntList nonEmptySectionYs(int chunkX, int chunkZ) {
			LightChunk lightChunk = getChunk(chunkX, chunkZ);
			if (!(lightChunk instanceof ChunkAccess chunk)) {
				return IntList.of();
			}
			IntArrayList result = new IntArrayList();
			LevelChunkSection[] vanilla = chunk.getSections();
			for (int i = 0; i < vanilla.length; i++) {
				LevelChunkSection sec = vanilla[i];
				if (sec != null && !sec.hasOnlyAir()) {
					result.add(chunk.getSectionYFromSectionIndex(i));
				}
			}
			Int2ObjectMap<LevelChunkSection> extra = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
			if (!extra.isEmpty()) {
				for (Int2ObjectMap.Entry<LevelChunkSection> entry : extra.int2ObjectEntrySet()) {
					LevelChunkSection sec = entry.getValue();
					if (sec != null && !sec.hasOnlyAir()) {
						result.add(chunk.getSectionYFromSectionIndex(entry.getIntKey()));
					}
				}
			}
			return result;
		}

		@Override
		public boolean isSectionEmpty(int chunkX, int sectionY, int chunkZ) {
			LevelChunkSection sec = getSection(chunkX, sectionY, chunkZ);
			return sec == null || sec.hasOnlyAir();
		}

		@Override
		public int getEmission(int blockX, int blockY, int blockZ) {
			return getBlockState(blockX, blockY, blockZ).getLightEmission();
		}

		@Override
		public int getSimpleOpacity(int blockX, int blockY, int blockZ) {
			return getBlockState(blockX, blockY, blockZ).getLightDampening();
		}

		@Override
		public boolean blocksDirectSkyLight(int blockX, int blockY, int blockZ) {
			BlockState state = getBlockState(blockX, blockY, blockZ);
			return !state.propagatesSkylightDown() || state.getLightDampening() > 0;
		}

		@Override
		public boolean usesShapeForLightOcclusion(int blockX, int blockY, int blockZ) {
			return getBlockState(blockX, blockY, blockZ).useShapeForLightOcclusion();
		}

		@Override
		public int getDirectionalDampening(
			int fromX,
			int fromY,
			int fromZ,
			boolean fromUsesShape,
			int toX,
			int toY,
			int toZ,
			Direction dir
		) {
			BlockState toState = getBlockState(toX, toY, toZ);
			int simple = toState.getLightDampening();
			if (!fromUsesShape && !toState.useShapeForLightOcclusion()) {
				return simple;
			}
			BlockState fromState = getBlockState(fromX, fromY, fromZ);
			return LightEngine.getLightDampeningInto(fromState, toState, dir, simple);
		}

		@Override
		public int getDirectionalDampening(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, Direction dir) {
			BlockState toState = getBlockState(toX, toY, toZ);
			int simple = toState.getLightDampening();
			if (!toState.useShapeForLightOcclusion()) {
				BlockState fromState = getBlockState(fromX, fromY, fromZ);
				if (!fromState.useShapeForLightOcclusion()) {
					return simple;
				}
				return LightEngine.getLightDampeningInto(fromState, toState, dir, simple);
			}
			BlockState fromState = getBlockState(fromX, fromY, fromZ);
			return LightEngine.getLightDampeningInto(fromState, toState, dir, simple);
		}

		@Override
		public void onLightUpdate(LightLayer layer, SectionPos sectionPos) {
			this.chunkSource.onLightUpdate(layer, sectionPos);
		}

		@Override
		public void clearCache() {
			this.cachedChunkPos[0] = ChunkPos.INVALID_CHUNK_POS;
			this.cachedChunkPos[1] = ChunkPos.INVALID_CHUNK_POS;
			this.cachedChunks[0] = null;
			this.cachedChunks[1] = null;
			this.hasCachedSection = false;
			this.cachedSection = null;
		}

		private BlockState getBlockState(int blockX, int blockY, int blockZ) {
			int cx = blockX >> 4;
			int sy = blockY >> 4;
			int cz = blockZ >> 4;
			LevelChunkSection sec = getSection(cx, sy, cz);
			if (sec != null) {
				return sec.hasOnlyAir() ? Blocks.AIR.defaultBlockState() : sec.getBlockState(blockX & 15, blockY & 15, blockZ & 15);
			}
			LightChunk lightChunk = getChunk(cx, cz);
			if (lightChunk == null) {
				return Blocks.BEDROCK.defaultBlockState();
			}
			if (lightChunk instanceof ChunkAccess) {
				// Loaded chunk with no section at this vertical slice means empty air.
				return Blocks.AIR.defaultBlockState();
			}
			return lightChunk.getBlockState(this.fallbackPos.set(blockX, blockY, blockZ));
		}

		private @Nullable LevelChunkSection getSection(int chunkX, int sectionY, int chunkZ) {
			long secKey = SectionPos.asLong(chunkX, sectionY, chunkZ);
			if (this.hasCachedSection && secKey == this.cachedSectionKey) {
				return this.cachedSection;
			}
			LightChunk lightChunk = getChunk(chunkX, chunkZ);
			if (!(lightChunk instanceof ChunkAccess chunk)) {
				return null;
			}
			int sectionIndex = chunk.getSectionIndexFromSectionY(sectionY);
			LevelChunkSection sec = CubicChunkAccess.of(chunk).cubicBigInt$getSectionOrNull(sectionIndex);
			if (sec != null) {
				this.hasCachedSection = true;
				this.cachedSectionKey = secKey;
				this.cachedSection = sec;
			}
			return sec;
		}

		private @Nullable LightChunk getChunk(int chunkX, int chunkZ) {
			long key = ChunkPos.pack(chunkX, chunkZ);
			if (key == this.cachedChunkPos[0]) {
				return this.cachedChunks[0];
			}
			if (key == this.cachedChunkPos[1]) {
				return this.cachedChunks[1];
			}
			LightChunk chunk = this.chunkSource.getChunkForLighting(chunkX, chunkZ);
			this.cachedChunkPos[1] = this.cachedChunkPos[0];
			this.cachedChunks[1] = this.cachedChunks[0];
			this.cachedChunkPos[0] = key;
			this.cachedChunks[0] = chunk;
			return chunk;
		}
	}
}
