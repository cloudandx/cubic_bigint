package org.cloudandx.cubic_bigint.world;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.cloudandx.cubic_bigint.api.worldgen.CubicGeneratorContext;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenerator;
import org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.cube.CubeStatus;
import org.cloudandx.cubic_bigint.light.BlockLightProperties;
import org.cloudandx.cubic_bigint.light.CubeLightAccess;
import org.cloudandx.cubic_bigint.light.CubicLightEngine;
import org.cloudandx.cubic_bigint.storage.TypedCubeStorage;

/**
 * Manages 3D cube loading, generation, lighting, block edits, ticketed unloading, and dirty-cube saves for a dimension.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class CubicWorldManager<B, M> implements CubeLightAccess<B, M>, AutoCloseable {
	public record TickStats(int cubesLoaded, int cubesUnloaded, int lightStepsProcessed) {
	}

	private final TypedCubeStorage<B, M> storage;
	private final CubicWorldGenerator<B, M> generator;
	private final B emptyBlock;
	private final M defaultBiome;
	private final CubicLightEngine<B, M> lightEngine;
	private final CubeTicketManager ticketManager = new CubeTicketManager();

	private final Map<CubePos, CubeData<B, M>> loadedCubes = new HashMap<>();
	private final ArrayDeque<CubePos> pendingLoads = new ArrayDeque<>();
	private final Set<CubePos> pendingLoadSet = new HashSet<>();
	private final ArrayDeque<CubePos> pendingUnloads = new ArrayDeque<>();
	private final Set<CubePos> pendingUnloadSet = new HashSet<>();

	private volatile CubicGeneratorContext generatorContext;
	private boolean closed;

	public CubicWorldManager(
		TypedCubeStorage<B, M> storage,
		CubicWorldGenerator<B, M> generator,
		CubicGeneratorContext generatorContext,
		BlockLightProperties<B> lightProperties,
		B emptyBlock,
		M defaultBiome
	) {
		this.storage = Objects.requireNonNull(storage, "storage");
		this.generator = Objects.requireNonNull(generator, "generator");
		this.generatorContext = Objects.requireNonNull(generatorContext, "generatorContext");
		this.emptyBlock = Objects.requireNonNull(emptyBlock, "emptyBlock");
		this.defaultBiome = Objects.requireNonNull(defaultBiome, "defaultBiome");
		Objects.requireNonNull(lightProperties, "lightProperties");

		this.lightEngine = new CubicLightEngine<>(
			this,
			lightProperties,
			(x, z) -> generator.skyOcclusionProvider(this.generatorContext).estimatedSkyOccluderY(x, z)
		);
	}

	public CubicWorldGenerator<B, M> generator() {
		return generator;
	}

	public CubicGeneratorContext generatorContext() {
		return generatorContext;
	}

	public void updateNoiseConfig(NoiseControlConfig updatedConfig) {
		Objects.requireNonNull(updatedConfig, "updatedConfig");
		this.generatorContext = this.generatorContext.withNoiseConfig(updatedConfig);
	}

	public CubicLightEngine<B, M> lightEngine() {
		return lightEngine;
	}

	public CubeTicketManager ticketManager() {
		return ticketManager;
	}

	@Override
	public CubeData<B, M> getLoadedCube(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		return loadedCubes.get(pos);
	}

	public int loadedCubeCount() {
		return loadedCubes.size();
	}

	public int pendingLoadCount() {
		return pendingLoadSet.size();
	}

	public int pendingUnloadCount() {
		return pendingUnloadSet.size();
	}

	public Set<CubePos> loadedCubePositionsView() {
		return Collections.unmodifiableSet(loadedCubes.keySet());
	}

	/**
	 * Returns a loaded cube, loads it from disk, or generates and lights a new one.
	 */
	public CubeData<B, M> getOrLoadCube(CubePos pos) throws IOException {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");

		CubeData<B, M> existing = loadedCubes.get(pos);
		if (existing != null) {
			cancelPendingUnload(pos);
			return existing;
		}

		Optional<CubeData<B, M>> fromDisk = storage.loadCube(pos);
		boolean generatedFresh = fromDisk.isEmpty();
		CubeData<B, M> cube;
		if (fromDisk.isPresent()) {
			cube = fromDisk.get();
		} else {
			cube = new CubeData<>(pos, emptyBlock, defaultBiome);
			CubicGeneratorContext ctx = this.generatorContext;
			generator.generateTerrain(cube, ctx);
			cube.setStatus(CubeStatus.TERRAIN);
			generator.decorateFeatures(cube, ctx);
			cube.setStatus(CubeStatus.FEATURES);
		}

		loadedCubes.put(pos, cube);
		pendingLoadSet.remove(pos);
		cancelPendingUnload(pos);

		lightEngine.onCubeLoaded(cube);
		if (cube.status() == CubeStatus.LIT) {
			cube.setStatus(CubeStatus.FULL);
		}
		if (generatedFresh) {
			// Avoid saving untouched generated cubes unless modified later.
			cube.clearDirty();
		}
		return cube;
	}

	/**
	 * Returns the block at pos if its cube is loaded, or emptyBlock otherwise.
	 */
	public B getBlockIfLoaded(BigBlockPos pos) {
		Objects.requireNonNull(pos, "pos");
		CubeData<B, M> cube = loadedCubes.get(pos.toCubePos());
		return cube == null ? emptyBlock : cube.getBlock(pos.localX(), pos.localY(), pos.localZ());
	}

	/**
	 * Returns the block at pos, loading or generating its cube if needed.
	 */
	public B getBlock(BigBlockPos pos) throws IOException {
		Objects.requireNonNull(pos, "pos");
		CubeData<B, M> cube = getOrLoadCube(pos.toCubePos());
		return cube.getBlock(pos.localX(), pos.localY(), pos.localZ());
	}

	/**
	 * Sets the block at pos, loading its cube if needed and notifying the light engine.
	 */
	public B setBlock(BigBlockPos pos, B state) throws IOException {
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(state, "state");
		CubeData<B, M> cube = getOrLoadCube(pos.toCubePos());
		B previous = cube.setBlock(pos.localX(), pos.localY(), pos.localZ(), state);
		if (!previous.equals(state)) {
			lightEngine.onBlockChanged(pos, previous, state);
		}
		return previous;
	}

	/**
	 * Sets the block at pos only if its cube is already loaded, returning empty otherwise.
	 */
	public Optional<B> setBlockIfLoaded(BigBlockPos pos, B state) {
		ensureOpen();
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(state, "state");
		CubeData<B, M> cube = loadedCubes.get(pos.toCubePos());
		if (cube == null) {
			return Optional.empty();
		}
		B previous = cube.setBlock(pos.localX(), pos.localY(), pos.localZ(), state);
		if (!previous.equals(state)) {
			lightEngine.onBlockChanged(pos, previous, state);
		}
		return Optional.of(previous);
	}

	public int getBlockLight(BigBlockPos pos) {
		return lightEngine.getBlockLight(pos);
	}

	public int getSkyLight(BigBlockPos pos) {
		return lightEngine.getSkyLight(pos);
	}

	public int getCombinedLight(BigBlockPos pos) {
		return lightEngine.getCombinedLight(pos);
	}

	/**
	 * Updates an anchor's ticket and queues resulting cube loads and unloads.
	 */
	public void updateAnchor(Object owner, CubePos center, CubeViewDistance viewDistance) {
		ensureOpen();
		CubeTicketManager.TicketDiff diff = ticketManager.updateTicket(owner, center, viewDistance);
		for (CubePos pos : diff.added()) {
			cancelPendingUnload(pos);
			if (!loadedCubes.containsKey(pos) && pendingLoadSet.add(pos)) {
				pendingLoads.add(pos);
			}
		}
		for (CubePos pos : diff.removed()) {
			cancelPendingLoad(pos);
			if (loadedCubes.containsKey(pos) && pendingUnloadSet.add(pos)) {
				pendingUnloads.add(pos);
			}
		}
	}

	public void removeAnchor(Object owner) {
		ensureOpen();
		Set<CubePos> removed = ticketManager.removeTicket(owner);
		for (CubePos pos : removed) {
			cancelPendingLoad(pos);
			if (loadedCubes.containsKey(pos) && pendingUnloadSet.add(pos)) {
				pendingUnloads.add(pos);
			}
		}
	}

	/**
	 * Processes budgeted cube loads, unloads (saving dirty cubes), and lighting steps.
	 */
	public TickStats tick(int maxLoads, int maxUnloads, int maxLightSteps) throws IOException {
		ensureOpen();
		if (maxLoads < 0 || maxUnloads < 0 || maxLightSteps < 0) {
			throw new IllegalArgumentException("Tick budgets must be >= 0");
		}

		int loaded = 0;
		while (loaded < maxLoads && !pendingLoads.isEmpty()) {
			CubePos pos = pendingLoads.poll();
			if (!pendingLoadSet.remove(pos)) {
				continue;
			}
			if (!ticketManager.isRequired(pos) || loadedCubes.containsKey(pos)) {
				continue;
			}
			getOrLoadCube(pos);
			loaded++;
		}

		int unloaded = 0;
		List<CubeData<B, M>> dirtyEvictions = new ArrayList<>();
		while (unloaded < maxUnloads && !pendingUnloads.isEmpty()) {
			CubePos pos = pendingUnloads.poll();
			if (!pendingUnloadSet.remove(pos)) {
				continue;
			}
			if (ticketManager.isRequired(pos)) {
				continue;
			}
			CubeData<B, M> cube = loadedCubes.remove(pos);
			if (cube != null) {
				lightEngine.onCubeUnloaded(pos);
				if (cube.isDirty()) {
					dirtyEvictions.add(cube);
				}
				unloaded++;
			}
		}
		if (!dirtyEvictions.isEmpty()) {
			storage.saveCubes(dirtyEvictions);
		}

		int lightSteps = maxLightSteps > 0 ? lightEngine.runUpdates(maxLightSteps) : 0;
		return new TickStats(loaded, unloaded, lightSteps);
	}

	/**
	 * Saves all dirty loaded cubes to disk in batches and returns the count written.
	 */
	public int saveDirtyCubes() throws IOException {
		ensureOpen();
		final int batchSize = 64;
		int savedTotal = 0;
		List<CubeData<B, M>> batch = new ArrayList<>(batchSize);
		for (CubeData<B, M> cube : loadedCubes.values()) {
			if (cube.isDirty()) {
				batch.add(cube);
				if (batch.size() >= batchSize) {
					storage.saveCubes(batch);
					savedTotal += batch.size();
					batch.clear();
				}
			}
		}
		if (!batch.isEmpty()) {
			storage.saveCubes(batch);
			savedTotal += batch.size();
		}
		return savedTotal;
	}

	/**
	 * Saves dirty cubes and clears all loaded cubes, tickets, queues, and light state before an origin rebase.
	 */
	public int flushAndEvictAllForOriginRebase() throws IOException {
		ensureOpen();
		int saved = saveDirtyCubes();
		ticketManager.clear();
		loadedCubes.clear();
		pendingLoads.clear();
		pendingLoadSet.clear();
		pendingUnloads.clear();
		pendingUnloadSet.clear();
		lightEngine.clearAll();
		return saved;
	}

	@Override
	public void close() throws IOException {
		if (closed) {
			return;
		}
		try {
			saveDirtyCubes();
		} finally {
			closed = true;
			loadedCubes.clear();
			pendingLoads.clear();
			pendingLoadSet.clear();
			pendingUnloads.clear();
			pendingUnloadSet.clear();
			storage.close();
		}
	}

	/**
	 * Calls saveDirtyCubes(), wrapping IOException in UncheckedIOException.
	 */
	public void saveDirtyCubesUnchecked() {
		try {
			saveDirtyCubes();
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to save dirty cubes", ex);
		}
	}

	private void cancelPendingLoad(CubePos pos) {
		pendingLoadSet.remove(pos);
	}

	private void cancelPendingUnload(CubePos pos) {
		pendingUnloadSet.remove(pos);
	}

	private void ensureOpen() {
		if (closed) {
			throw new IllegalStateException("CubicWorldManager is closed");
		}
	}
}
