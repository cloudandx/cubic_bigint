package org.cloudandx.cubic_bigint.light;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.CubeStatus;
import org.cloudandx.cubic_bigint.cube.NibbleCube;

/**
 * 3D block-light and sky-light engine for BigInteger-addressed 16x16x16 cubes using two-phase removal-then-refill BFS.
 * Uses ColumnOpacityIndex so unvisited underground cubes start dark (0) and open-sky cubes start bright (15), deferring updates into unloaded cubes.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class CubicLightEngine<B, M> {
	private static final Direction[] DIRECTIONS = Direction.values();

	private record LightRemovalNode(BigBlockPos pos, int previousLight) {
	}

	private final CubeLightAccess<B, M> world;
	private final BlockLightProperties<B> properties;
	private final ColumnOpacityIndex opacityIndex;

	// Loaded cube Ys per (cubeX, cubeZ) column so sky-ceiling changes reach all loaded cubes below.
	private final Map<ColumnPos, TreeSet<BigInteger>> loadedCubeYsByCubeColumn = new HashMap<>();

	private final ArrayDeque<LightRemovalNode> blockDecreaseQueue = new ArrayDeque<>();
	private final ArrayDeque<BigBlockPos> blockIncreaseQueue = new ArrayDeque<>();
	private final ArrayDeque<LightRemovalNode> skyDecreaseQueue = new ArrayDeque<>();
	private final ArrayDeque<BigBlockPos> skyIncreaseQueue = new ArrayDeque<>();

	private final Map<CubePos, Set<BigBlockPos>> deferredBlockChecks = new HashMap<>();
	private final Map<CubePos, Set<BigBlockPos>> deferredSkyChecks = new HashMap<>();

	public CubicLightEngine(
		CubeLightAccess<B, M> world,
		BlockLightProperties<B> properties,
		SkyOcclusionProvider skyOcclusionProvider
	) {
		this.world = Objects.requireNonNull(world, "world");
		this.properties = Objects.requireNonNull(properties, "properties");
		this.opacityIndex = new ColumnOpacityIndex(Objects.requireNonNull(skyOcclusionProvider, "skyOcclusionProvider"));
	}

	public ColumnOpacityIndex opacityIndex() {
		return opacityIndex;
	}

	/**
	 * Registers a loaded cube, initializes lighting if needed, reconciles sky columns, stitches neighbors, and drains deferred checks.
	 */
	public void onCubeLoaded(CubeData<B, M> cube) {
		Objects.requireNonNull(cube, "cube");
		CubePos cubePos = cube.pos();

		ColumnPos cubeCol = new ColumnPos(cubePos.x(), cubePos.z());
		loadedCubeYsByCubeColumn.computeIfAbsent(cubeCol, k -> new TreeSet<>()).add(cubePos.y());

		Map<ColumnPos, ColumnOpacityIndex.OccluderChange> occluderChanges = opacityIndex.registerCube(cube, properties);

		if (!cube.status().isAtLeast(CubeStatus.LIT)) {
			initializeFreshCubeLight(cube);
			cube.setStatus(CubeStatus.LIT);
		}

		for (Map.Entry<ColumnPos, ColumnOpacityIndex.OccluderChange> entry : occluderChanges.entrySet()) {
			ColumnPos col = entry.getKey();
			ColumnOpacityIndex.OccluderChange change = entry.getValue();
			reconcileSkyColumn(col.x(), col.z(), change.previousTop(), change.currentTop());
		}

		stitchWithLoadedNeighbors(cube);
		drainDeferredChecks(cube);
	}

	/**
	 * Removes a cube from the loaded-column index while retaining its observed opacity masks.
	 */
	public void onCubeUnloaded(CubePos cubePos) {
		Objects.requireNonNull(cubePos, "cubePos");
		ColumnPos cubeCol = new ColumnPos(cubePos.x(), cubePos.z());
		TreeSet<BigInteger> ys = loadedCubeYsByCubeColumn.get(cubeCol);
		if (ys != null) {
			ys.remove(cubePos.y());
			if (ys.isEmpty()) {
				loadedCubeYsByCubeColumn.remove(cubeCol);
			}
		}
		deferredBlockChecks.remove(cubePos);
		deferredSkyChecks.remove(cubePos);
	}

	/**
	 * Clears all queues, deferred checks, loaded column indices, and tracked sky occluders.
	 */
	public void clearAll() {
		loadedCubeYsByCubeColumn.clear();
		blockDecreaseQueue.clear();
		blockIncreaseQueue.clear();
		skyDecreaseQueue.clear();
		skyIncreaseQueue.clear();
		deferredBlockChecks.clear();
		deferredSkyChecks.clear();
		opacityIndex.clear();
	}

	/**
	 * Queues light updates after a block change; callers must update cube block storage first.
	 */
	public void onBlockChanged(BigBlockPos pos, B oldState, B newState) {
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(oldState, "oldState");
		Objects.requireNonNull(newState, "newState");

		int oldEmit = clampLight(properties.emission(oldState));
		int newEmit = clampLight(properties.emission(newState));
		int oldOp = clampLight(properties.opacity(oldState));
		int newOp = clampLight(properties.opacity(newState));

		ColumnOpacityIndex.OccluderChange skyChange = opacityIndex.updateBlock(
			pos,
			properties.blocksDirectSkyLight(newState)
		);

		CubeData<B, M> cube = world.getLoadedCube(pos.toCubePos());
		if (cube == null) {
			if (skyChange.changed()) {
				reconcileSkyColumn(pos.x(), pos.z(), skyChange.previousTop(), skyChange.currentTop());
			}
			return;
		}

		int lx = pos.localX();
		int ly = pos.localY();
		int lz = pos.localZ();

		updateBlockLightOnChange(cube, pos, lx, ly, lz, oldEmit, newEmit, oldOp, newOp);
		updateSkyLightOnChange(cube, pos, lx, ly, lz, newState, oldOp, newOp, skyChange);
	}

	/**
	 * Processes up to maxSteps queued light updates, draining removals before refills, and returns the step count.
	 */
	public int runUpdates(int maxSteps) {
		if (maxSteps <= 0) {
			throw new IllegalArgumentException("maxSteps must be > 0: " + maxSteps);
		}
		int steps = 0;
		while (steps < maxSteps && hasPendingWork()) {
			if (!blockDecreaseQueue.isEmpty()) {
				processBlockDecrease(blockDecreaseQueue.poll());
			} else if (!blockIncreaseQueue.isEmpty()) {
				processBlockIncrease(blockIncreaseQueue.poll());
			} else if (!skyDecreaseQueue.isEmpty()) {
				processSkyDecrease(skyDecreaseQueue.poll());
			} else if (!skyIncreaseQueue.isEmpty()) {
				processSkyIncrease(skyIncreaseQueue.poll());
			}
			steps++;
		}
		return steps;
	}

	/**
	 * Processes all queued light updates until empty and returns the total step count.
	 */
	public int flushAll() {
		int total = 0;
		while (hasPendingWork()) {
			total += runUpdates(65_536);
		}
		return total;
	}

	public boolean hasPendingWork() {
		return !blockDecreaseQueue.isEmpty()
			|| !blockIncreaseQueue.isEmpty()
			|| !skyDecreaseQueue.isEmpty()
			|| !skyIncreaseQueue.isEmpty();
	}

	public int pendingDeferredCubeCount() {
		Set<CubePos> cubes = new HashSet<>(deferredBlockChecks.keySet());
		cubes.addAll(deferredSkyChecks.keySet());
		return cubes.size();
	}

	public int getBlockLight(BigBlockPos pos) {
		CubeData<B, M> cube = world.getLoadedCube(pos.toCubePos());
		return cube == null ? 0 : cube.getBlockLight(pos.localX(), pos.localY(), pos.localZ());
	}

	public int getSkyLight(BigBlockPos pos) {
		CubeData<B, M> cube = world.getLoadedCube(pos.toCubePos());
		if (cube != null) {
			return cube.getSkyLight(pos.localX(), pos.localY(), pos.localZ());
		}
		return opacityIndex.isExposedToSky(pos) ? NibbleCube.MAX_LIGHT : 0;
	}

	public int getCombinedLight(BigBlockPos pos) {
		return Math.max(getBlockLight(pos), getSkyLight(pos));
	}

	private void initializeFreshCubeLight(CubeData<B, M> cube) {
		CubePos cubePos = cube.pos();
		BigInteger minX = cubePos.minBlockX();
		BigInteger minY = cubePos.minBlockY();
		BigInteger maxY = cubePos.maxBlockY();
		BigInteger minZ = cubePos.minBlockZ();

		cube.blockLightStorage().fill(0);
		cube.skyLightStorage().fill(0);

		boolean uniformBlocks = cube.blockStorage().isUniform();
		B uniformState = uniformBlocks ? cube.getBlock(0, 0, 0) : null;
		int uniformOpacity = uniformBlocks ? clampLight(properties.opacity(uniformState)) : -1;
		int uniformEmission = uniformBlocks ? clampLight(properties.emission(uniformState)) : -1;

		// Fast path for uniform sky-exposed or fully shadowed cubes.
		boolean allExposedSky = uniformBlocks && uniformOpacity == 0;
		boolean allUnderSky = true;
		BigInteger[] columnTops = new BigInteger[256];

		for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
			BigInteger worldZ = minZ.add(BigInteger.valueOf(lz));
			for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
				BigInteger worldX = minX.add(BigInteger.valueOf(lx));
				Optional<BigInteger> topOpt = opacityIndex.effectiveHighestOccluderY(worldX, worldZ);
				BigInteger top = topOpt.orElse(null);
				columnTops[(lz << 4) | lx] = top;
				if (top != null) {
					if (minY.compareTo(top) <= 0) {
						allExposedSky = false;
					}
					if (maxY.compareTo(top) > 0) {
						allUnderSky = false;
					}
				} else {
					allUnderSky = false;
				}
			}
		}

		if (allExposedSky) {
			cube.skyLightStorage().fill(NibbleCube.MAX_LIGHT);
		} else if (!allUnderSky) {
			for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
				for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
					BigInteger top = columnTops[(lz << 4) | lx];
					for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
						B state = uniformBlocks ? uniformState : cube.getBlock(lx, ly, lz);
						if (clampLight(properties.opacity(state)) == 0) {
							BigInteger worldY = minY.add(BigInteger.valueOf(ly));
							if (top == null || worldY.compareTo(top) > 0) {
								cube.setSkyLight(lx, ly, lz, NibbleCube.MAX_LIGHT);
							}
						}
					}
				}
			}

			// Seed sky propagation where direct sky borders a darker block inside the cube.
			for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
				for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
					for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
						if (cube.getSkyLight(lx, ly, lz) == NibbleCube.MAX_LIGHT
							&& hasDarkerInternalNeighbor(cube, lx, ly, lz)) {
							skyIncreaseQueue.add(cubePos.blockAt(lx, ly, lz));
						}
					}
				}
			}
		}

		if (uniformBlocks) {
			if (uniformEmission > 0) {
				cube.blockLightStorage().fill(uniformEmission);
			}
		} else {
			for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
				for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
					for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
						int emit = clampLight(properties.emission(cube.getBlock(lx, ly, lz)));
						if (emit > 0) {
							cube.setBlockLight(lx, ly, lz, emit);
							blockIncreaseQueue.add(cubePos.blockAt(lx, ly, lz));
						}
					}
				}
			}
		}
	}

	private boolean hasDarkerInternalNeighbor(CubeData<B, M> cube, int lx, int ly, int lz) {
		for (Direction dir : DIRECTIONS) {
			int nx = lx + dir.getStepX();
			int ny = ly + dir.getStepY();
			int nz = lz + dir.getStepZ();
			if (((nx | ny | nz) & ~BigMath.CUBE_MASK) == 0) {
				if (cube.getSkyLight(nx, ny, nz) < NibbleCube.MAX_LIGHT
					&& clampLight(properties.opacity(cube.getBlock(nx, ny, nz))) < NibbleCube.MAX_LIGHT) {
					return true;
				}
			}
		}
		return false;
	}

	private void stitchWithLoadedNeighbors(CubeData<B, M> cube) {
		CubePos pos = cube.pos();
		for (Direction dir : DIRECTIONS) {
			CubePos neighborPos = pos.relative(dir);
			CubeData<B, M> neighbor = world.getLoadedCube(neighborPos);
			if (neighbor == null) {
				continue;
			}
			stitchFace(cube, neighbor, dir);
		}
	}

	private void stitchFace(CubeData<B, M> cube, CubeData<B, M> neighbor, Direction dirToNeighbor) {
		// Skip faces where both cubes have identical uniform light.
		boolean skipBlock = cube.blockLightStorage().isUniform()
			&& neighbor.blockLightStorage().isUniform()
			&& cube.blockLightStorage().uniformValue() == neighbor.blockLightStorage().uniformValue();
		boolean skipSky = cube.skyLightStorage().isUniform()
			&& neighbor.skyLightStorage().isUniform()
			&& cube.skyLightStorage().uniformValue() == neighbor.skyLightStorage().uniformValue();
		if (skipBlock && skipSky) {
			return;
		}

		CubePos cubePos = cube.pos();
		CubePos neighborPos = neighbor.pos();

		for (int a = 0; a < BigMath.CUBE_SIZE; a++) {
			for (int b = 0; b < BigMath.CUBE_SIZE; b++) {
				int cx, cy, cz, nx, ny, nz;
				switch (dirToNeighbor) {
					case EAST -> { cx = 15; cy = a; cz = b; nx = 0; ny = a; nz = b; }
					case WEST -> { cx = 0; cy = a; cz = b; nx = 15; ny = a; nz = b; }
					case UP -> { cx = a; cy = 15; cz = b; nx = a; ny = 0; nz = b; }
					case DOWN -> { cx = a; cy = 0; cz = b; nx = a; ny = 15; nz = b; }
					case SOUTH -> { cx = a; cy = b; cz = 15; nx = a; ny = b; nz = 0; }
					case NORTH -> { cx = a; cy = b; cz = 0; nx = a; ny = b; nz = 15; }
					default -> throw new IllegalStateException();
				}

				if (!skipBlock) {
					int cBlock = cube.getBlockLight(cx, cy, cz);
					int nBlock = neighbor.getBlockLight(nx, ny, nz);
					if (cBlock > nBlock + 1) {
						blockIncreaseQueue.add(cubePos.blockAt(cx, cy, cz));
					} else if (nBlock > cBlock + 1) {
						blockIncreaseQueue.add(neighborPos.blockAt(nx, ny, nz));
					}
				}

				if (!skipSky) {
					int cSky = cube.getSkyLight(cx, cy, cz);
					int nSky = neighbor.getSkyLight(nx, ny, nz);
					if (cSky > nSky + 1 || (dirToNeighbor == Direction.DOWN && cSky == NibbleCube.MAX_LIGHT && nSky < NibbleCube.MAX_LIGHT)) {
						skyIncreaseQueue.add(cubePos.blockAt(cx, cy, cz));
					}
					if (nSky > cSky + 1 || (dirToNeighbor == Direction.UP && nSky == NibbleCube.MAX_LIGHT && cSky < NibbleCube.MAX_LIGHT)) {
						skyIncreaseQueue.add(neighborPos.blockAt(nx, ny, nz));
					}
				}
			}
		}
	}

	private void drainDeferredChecks(CubeData<B, M> cube) {
		Set<BigBlockPos> blockPending = deferredBlockChecks.remove(cube.pos());
		if (blockPending != null) {
			for (BigBlockPos pos : blockPending) {
				int current = cube.getBlockLight(pos.localX(), pos.localY(), pos.localZ());
				if (current > 0) {
					cube.setBlockLight(pos.localX(), pos.localY(), pos.localZ(), 0);
					blockDecreaseQueue.add(new LightRemovalNode(pos, current));
				}
				if (clampLight(properties.emission(cube.getBlock(pos.localX(), pos.localY(), pos.localZ()))) > 0) {
					blockIncreaseQueue.add(pos);
				}
				enqueueLoadedNeighbors(pos, blockIncreaseQueue);
			}
		}

		Set<BigBlockPos> skyPending = deferredSkyChecks.remove(cube.pos());
		if (skyPending != null) {
			for (BigBlockPos pos : skyPending) {
				int current = cube.getSkyLight(pos.localX(), pos.localY(), pos.localZ());
				if (current > 0) {
					cube.setSkyLight(pos.localX(), pos.localY(), pos.localZ(), 0);
					skyDecreaseQueue.add(new LightRemovalNode(pos, current));
				}
				if (isDirectSkyLit(pos, cube.getBlock(pos.localX(), pos.localY(), pos.localZ()))) {
					skyIncreaseQueue.add(pos);
				}
				enqueueLoadedNeighbors(pos, skyIncreaseQueue);
			}
		}
	}

	private void updateBlockLightOnChange(
		CubeData<B, M> cube,
		BigBlockPos pos,
		int lx,
		int ly,
		int lz,
		int oldEmit,
		int newEmit,
		int oldOp,
		int newOp
	) {
		int currentLight = cube.getBlockLight(lx, ly, lz);

		if (newEmit < oldEmit || newOp > oldOp) {
			if (currentLight > 0) {
				cube.setBlockLight(lx, ly, lz, 0);
				blockDecreaseQueue.add(new LightRemovalNode(pos, currentLight));
			}
			if (newEmit > 0) {
				blockIncreaseQueue.add(pos);
			}
			if (newOp < NibbleCube.MAX_LIGHT) {
				enqueueLoadedNeighbors(pos, blockIncreaseQueue);
			}
		}

		if (newEmit > oldEmit) {
			if (newEmit > cube.getBlockLight(lx, ly, lz)) {
				cube.setBlockLight(lx, ly, lz, newEmit);
			}
			blockIncreaseQueue.add(pos);
		}

		if (newOp < oldOp) {
			enqueueLoadedNeighbors(pos, blockIncreaseQueue);
		}
	}

	private void updateSkyLightOnChange(
		CubeData<B, M> cube,
		BigBlockPos pos,
		int lx,
		int ly,
		int lz,
		B newState,
		int oldOp,
		int newOp,
		ColumnOpacityIndex.OccluderChange skyChange
	) {
		if (skyChange.changed()) {
			reconcileSkyColumn(pos.x(), pos.z(), skyChange.previousTop(), skyChange.currentTop());
		}

		if (newOp > oldOp) {
			int currentSky = cube.getSkyLight(lx, ly, lz);
			if (currentSky > 0) {
				cube.setSkyLight(lx, ly, lz, 0);
				skyDecreaseQueue.add(new LightRemovalNode(pos, currentSky));
			}
			if (newOp < NibbleCube.MAX_LIGHT) {
				enqueueLoadedNeighbors(pos, skyIncreaseQueue);
			}
		} else if (newOp < oldOp) {
			if (isDirectSkyLit(pos, newState)) {
				cube.setSkyLight(lx, ly, lz, NibbleCube.MAX_LIGHT);
				skyIncreaseQueue.add(pos);
			}
			enqueueLoadedNeighbors(pos, skyIncreaseQueue);
		}
	}

	private void reconcileSkyColumn(
		BigInteger blockX,
		BigInteger blockZ,
		Optional<BigInteger> oldTop,
		Optional<BigInteger> newTop
	) {
		if (oldTop.equals(newTop)) {
			return;
		}
		ColumnPos cubeCol = new ColumnPos(BigMath.floorDiv16(blockX), BigMath.floorDiv16(blockZ));
		TreeSet<BigInteger> loadedYs = loadedCubeYsByCubeColumn.get(cubeCol);
		if (loadedYs == null || loadedYs.isEmpty()) {
			return;
		}

		int lx = BigMath.floorMod16(blockX);
		int lz = BigMath.floorMod16(blockZ);
		BigInteger cubeX = cubeCol.x();
		BigInteger cubeZ = cubeCol.z();

		boolean shadowedMore = isHigherOccluder(newTop, oldTop);
		if (shadowedMore) {
			// Direct sky lost on Y in (oldTop, newTop].
			BigInteger highY = newTop.orElseThrow();
			BigInteger highCubeY = BigMath.floorDiv16(highY);
			NavigableSet<BigInteger> slice = oldTop.isPresent()
				? loadedYs.subSet(BigMath.floorDiv16(oldTop.get()), true, highCubeY, true)
				: loadedYs.headSet(highCubeY, true);

			for (BigInteger cubeY : slice) {
				CubeData<B, M> cube = world.getLoadedCube(new CubePos(cubeX, cubeY, cubeZ));
				if (cube == null) {
					continue;
				}
				BigInteger minY = BigMath.cubeToMinBlock(cubeY);
				for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
					BigInteger worldY = minY.add(BigInteger.valueOf(ly));
					if (worldY.compareTo(highY) <= 0 && (oldTop.isEmpty() || worldY.compareTo(oldTop.get()) > 0)) {
						int prev = cube.getSkyLight(lx, ly, lz);
						if (prev > 0) {
							cube.setSkyLight(lx, ly, lz, 0);
							skyDecreaseQueue.add(new LightRemovalNode(new BigBlockPos(blockX, worldY, blockZ), prev));
						}
					}
				}
			}
		} else {
			// Direct sky gained on Y in (newTop, oldTop].
			BigInteger highY = oldTop.orElseThrow();
			BigInteger highCubeY = BigMath.floorDiv16(highY);
			NavigableSet<BigInteger> slice = newTop.isPresent()
				? loadedYs.subSet(BigMath.floorDiv16(newTop.get()), true, highCubeY, true)
				: loadedYs.headSet(highCubeY, true);

			for (BigInteger cubeY : slice) {
				CubeData<B, M> cube = world.getLoadedCube(new CubePos(cubeX, cubeY, cubeZ));
				if (cube == null) {
					continue;
				}
				BigInteger minY = BigMath.cubeToMinBlock(cubeY);
				for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
					BigInteger worldY = minY.add(BigInteger.valueOf(ly));
					if (worldY.compareTo(highY) <= 0 && (newTop.isEmpty() || worldY.compareTo(newTop.get()) > 0)) {
						if (clampLight(properties.opacity(cube.getBlock(lx, ly, lz))) == 0) {
							cube.setSkyLight(lx, ly, lz, NibbleCube.MAX_LIGHT);
							skyIncreaseQueue.add(new BigBlockPos(blockX, worldY, blockZ));
						}
					}
				}
			}
		}
	}

	private static boolean isHigherOccluder(Optional<BigInteger> candidate, Optional<BigInteger> reference) {
		if (candidate.isEmpty()) {
			return false;
		}
		if (reference.isEmpty()) {
			return true;
		}
		return candidate.get().compareTo(reference.get()) > 0;
	}

	private void processBlockDecrease(LightRemovalNode node) {
		BigBlockPos pos = node.pos();
		int oldLight = node.previousLight();

		CubeData<B, M> curCube = world.getLoadedCube(pos.toCubePos());
		if (curCube != null) {
			int emit = clampLight(properties.emission(curCube.getBlock(pos.localX(), pos.localY(), pos.localZ())));
			if (emit > 0) {
				blockIncreaseQueue.add(pos);
			}
		}

		for (Direction dir : DIRECTIONS) {
			BigBlockPos neighborPos = pos.relative(dir);
			CubePos neighborCubePos = neighborPos.toCubePos();
			CubeData<B, M> neighborCube = world.getLoadedCube(neighborCubePos);
			if (neighborCube == null) {
				deferCheck(deferredBlockChecks, neighborCubePos, neighborPos);
				continue;
			}

			int nlx = neighborPos.localX();
			int nly = neighborPos.localY();
			int nlz = neighborPos.localZ();
			int neighborLight = neighborCube.getBlockLight(nlx, nly, nlz);
			if (neighborLight == 0) {
				continue;
			}

			if (neighborLight < oldLight) {
				neighborCube.setBlockLight(nlx, nly, nlz, 0);
				blockDecreaseQueue.add(new LightRemovalNode(neighborPos, neighborLight));
				if (clampLight(properties.emission(neighborCube.getBlock(nlx, nly, nlz))) > 0) {
					blockIncreaseQueue.add(neighborPos);
				}
			} else {
				blockIncreaseQueue.add(neighborPos);
			}
		}
	}

	private void processBlockIncrease(BigBlockPos pos) {
		CubeData<B, M> cube = world.getLoadedCube(pos.toCubePos());
		if (cube == null) {
			return;
		}

		int lx = pos.localX();
		int ly = pos.localY();
		int lz = pos.localZ();
		int currentLight = cube.getBlockLight(lx, ly, lz);
		int emit = clampLight(properties.emission(cube.getBlock(lx, ly, lz)));
		if (emit > currentLight) {
			currentLight = emit;
			cube.setBlockLight(lx, ly, lz, currentLight);
		}
		if (currentLight <= 1) {
			return;
		}

		for (Direction dir : DIRECTIONS) {
			BigBlockPos neighborPos = pos.relative(dir);
			CubePos neighborCubePos = neighborPos.toCubePos();
			CubeData<B, M> neighborCube = world.getLoadedCube(neighborCubePos);
			if (neighborCube == null) {
				deferCheck(deferredBlockChecks, neighborCubePos, neighborPos);
				continue;
			}

			int nlx = neighborPos.localX();
			int nly = neighborPos.localY();
			int nlz = neighborPos.localZ();
			int opacity = clampLight(properties.opacity(neighborCube.getBlock(nlx, nly, nlz)));
			int propagated = currentLight - Math.max(1, opacity);
			if (propagated > neighborCube.getBlockLight(nlx, nly, nlz)) {
				neighborCube.setBlockLight(nlx, nly, nlz, propagated);
				blockIncreaseQueue.add(neighborPos);
			}
		}
	}

	private void processSkyDecrease(LightRemovalNode node) {
		BigBlockPos pos = node.pos();
		int oldLight = node.previousLight();

		CubeData<B, M> curCube = world.getLoadedCube(pos.toCubePos());
		if (curCube != null && isDirectSkyLit(pos, curCube.getBlock(pos.localX(), pos.localY(), pos.localZ()))) {
			skyIncreaseQueue.add(pos);
		}

		for (Direction dir : DIRECTIONS) {
			BigBlockPos neighborPos = pos.relative(dir);
			CubePos neighborCubePos = neighborPos.toCubePos();
			CubeData<B, M> neighborCube = world.getLoadedCube(neighborCubePos);
			if (neighborCube == null) {
				deferCheck(deferredSkyChecks, neighborCubePos, neighborPos);
				continue;
			}

			int nlx = neighborPos.localX();
			int nly = neighborPos.localY();
			int nlz = neighborPos.localZ();
			int neighborLight = neighborCube.getSkyLight(nlx, nly, nlz);
			if (neighborLight == 0) {
				continue;
			}

			B neighborState = neighborCube.getBlock(nlx, nly, nlz);
			if (isDirectSkyLit(neighborPos, neighborState)) {
				skyIncreaseQueue.add(neighborPos);
				continue;
			}

			boolean downwardFullBeam = dir == Direction.DOWN
				&& oldLight == NibbleCube.MAX_LIGHT
				&& neighborLight == NibbleCube.MAX_LIGHT;
			if (downwardFullBeam || neighborLight < oldLight) {
				neighborCube.setSkyLight(nlx, nly, nlz, 0);
				skyDecreaseQueue.add(new LightRemovalNode(neighborPos, neighborLight));
			} else {
				skyIncreaseQueue.add(neighborPos);
			}
		}
	}

	private void processSkyIncrease(BigBlockPos pos) {
		CubeData<B, M> cube = world.getLoadedCube(pos.toCubePos());
		if (cube == null) {
			return;
		}

		int lx = pos.localX();
		int ly = pos.localY();
		int lz = pos.localZ();
		B state = cube.getBlock(lx, ly, lz);
		int currentLight = cube.getSkyLight(lx, ly, lz);
		if (isDirectSkyLit(pos, state) && currentLight < NibbleCube.MAX_LIGHT) {
			currentLight = NibbleCube.MAX_LIGHT;
			cube.setSkyLight(lx, ly, lz, currentLight);
		}
		if (currentLight <= 1) {
			return;
		}

		for (Direction dir : DIRECTIONS) {
			BigBlockPos neighborPos = pos.relative(dir);
			CubePos neighborCubePos = neighborPos.toCubePos();
			CubeData<B, M> neighborCube = world.getLoadedCube(neighborCubePos);
			if (neighborCube == null) {
				deferCheck(deferredSkyChecks, neighborCubePos, neighborPos);
				continue;
			}

			int nlx = neighborPos.localX();
			int nly = neighborPos.localY();
			int nlz = neighborPos.localZ();
			int opacity = clampLight(properties.opacity(neighborCube.getBlock(nlx, nly, nlz)));
			int propagated;
			if (dir == Direction.DOWN && currentLight == NibbleCube.MAX_LIGHT && opacity == 0) {
				propagated = NibbleCube.MAX_LIGHT;
			} else {
				propagated = currentLight - Math.max(1, opacity);
			}

			if (propagated > neighborCube.getSkyLight(nlx, nly, nlz)) {
				neighborCube.setSkyLight(nlx, nly, nlz, propagated);
				skyIncreaseQueue.add(neighborPos);
			}
		}
	}

	private boolean isDirectSkyLit(BigBlockPos pos, B state) {
		return clampLight(properties.opacity(state)) == 0 && opacityIndex.isExposedToSky(pos);
	}

	private void enqueueLoadedNeighbors(BigBlockPos pos, ArrayDeque<BigBlockPos> queue) {
		for (Direction dir : DIRECTIONS) {
			BigBlockPos neighborPos = pos.relative(dir);
			if (world.isCubeLoaded(neighborPos.toCubePos())) {
				queue.add(neighborPos);
			}
		}
	}

	private static void deferCheck(Map<CubePos, Set<BigBlockPos>> deferredMap, CubePos cubePos, BigBlockPos pos) {
		deferredMap.computeIfAbsent(cubePos, k -> new HashSet<>()).add(pos);
	}

	private static int clampLight(int value) {
		if (value <= 0) {
			return 0;
		}
		return Math.min(value, NibbleCube.MAX_LIGHT);
	}
}
