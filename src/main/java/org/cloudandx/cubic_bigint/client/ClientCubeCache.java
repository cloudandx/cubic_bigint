package org.cloudandx.cubic_bigint.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import net.minecraft.core.Direction;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.world.CubeViewDistance;
import org.joml.Vector3f;

/** Client-side cache of 16x16x16 cubes with neighbor mesh invalidation and camera-relative offsets. */
public final class ClientCubeCache<B, M> {
	private static final Direction[] DIRECTIONS = Direction.values();

	public record RenderCubeEntry<B, M>(CubeData<B, M> cube, Vector3f cameraRelativeOffset) {
	}

	private final RenderOriginAnchor originAnchor = new RenderOriginAnchor();
	private final Map<CubePos, CubeData<B, M>> cubes = new HashMap<>();
	private final Set<CubePos> dirtyMeshes = new HashSet<>();

	public RenderOriginAnchor originAnchor() {
		return originAnchor;
	}

	public void updateCamera(BigVec3 cameraPosition) {
		originAnchor.update(cameraPosition);
	}

	public void putCube(CubeData<B, M> cube) {
		Objects.requireNonNull(cube, "cube");
		CubePos pos = cube.pos();
		cubes.put(pos, cube);
		dirtyMeshes.add(pos);
		markLoadedNeighborsDirty(pos);
	}

	public CubeData<B, M> removeCube(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		CubeData<B, M> removed = cubes.remove(pos);
		dirtyMeshes.remove(pos);
		if (removed != null) {
			markLoadedNeighborsDirty(pos);
		}
		return removed;
	}

	public CubeData<B, M> getCube(CubePos pos) {
		Objects.requireNonNull(pos, "pos");
		return cubes.get(pos);
	}

	/** Updates a block in the cache and marks adjacent cubes dirty if the block sits on a face (0 or 15). */
	public boolean setBlock(BigBlockPos pos, B state) {
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(state, "state");
		CubePos cubePos = pos.toCubePos();
		CubeData<B, M> cube = cubes.get(cubePos);
		if (cube == null) {
			return false;
		}
		int lx = pos.localX();
		int ly = pos.localY();
		int lz = pos.localZ();
		B previous = cube.setBlock(lx, ly, lz, state);
		if (previous.equals(state)) {
			return false;
		}

		dirtyMeshes.add(cubePos);
		if (lx == 0) {
			markDirtyIfLoaded(cubePos.relative(Direction.WEST));
		} else if (lx == 15) {
			markDirtyIfLoaded(cubePos.relative(Direction.EAST));
		}
		if (ly == 0) {
			markDirtyIfLoaded(cubePos.relative(Direction.DOWN));
		} else if (ly == 15) {
			markDirtyIfLoaded(cubePos.relative(Direction.UP));
		}
		if (lz == 0) {
			markDirtyIfLoaded(cubePos.relative(Direction.NORTH));
		} else if (lz == 15) {
			markDirtyIfLoaded(cubePos.relative(Direction.SOUTH));
		}
		return true;
	}

	public int loadedCubeCount() {
		return cubes.size();
	}

	public int dirtyMeshCount() {
		return dirtyMeshes.size();
	}

	public boolean isMeshDirty(CubePos pos) {
		return dirtyMeshes.contains(pos);
	}

	/** Drains up to maxCount dirty cube positions ordered nearest-first to the camera cube. */
	public List<CubePos> drainDirtyMeshes(int maxCount) {
		if (maxCount <= 0 || dirtyMeshes.isEmpty()) {
			return List.of();
		}
		CubePos cameraCube = originAnchor.cameraCube();
		List<CubePos> ordered = new ArrayList<>(dirtyMeshes);
		ordered.sort(Comparator.comparing(pos -> pos.distanceSquared(cameraCube)));

		int count = Math.min(maxCount, ordered.size());
		List<CubePos> batch = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			CubePos pos = ordered.get(i);
			dirtyMeshes.remove(pos);
			batch.add(pos);
		}
		return batch;
	}

	/** Returns non-empty loaded cubes within renderDistance of the camera, sorted nearest-first. */
	public List<RenderCubeEntry<B, M>> collectVisibleCubes(CubeViewDistance renderDistance) {
		Objects.requireNonNull(renderDistance, "renderDistance");
		CubePos cameraCube = originAnchor.cameraCube();
		List<CubeData<B, M>> visible = new ArrayList<>();

		for (CubeData<B, M> cube : cubes.values()) {
			if (!cube.isEmpty() && renderDistance.contains(cameraCube, cube.pos())) {
				visible.add(cube);
			}
		}
		visible.sort(Comparator.comparing(c -> c.pos().distanceSquared(cameraCube)));

		List<RenderCubeEntry<B, M>> entries = new ArrayList<>(visible.size());
		for (CubeData<B, M> cube : visible) {
			Vector3f offset = originAnchor.cubeRenderOffset(cube.pos());
			if (RenderOriginAnchor.isFinite(offset)) {
				entries.add(new RenderCubeEntry<>(cube, offset));
			}
		}
		return entries;
	}

	public void clear() {
		cubes.clear();
		dirtyMeshes.clear();
	}

	private void markLoadedNeighborsDirty(CubePos pos) {
		for (Direction dir : DIRECTIONS) {
			markDirtyIfLoaded(pos.relative(dir));
		}
	}

	private void markDirtyIfLoaded(CubePos neighbor) {
		if (cubes.containsKey(neighbor)) {
			dirtyMeshes.add(neighbor);
		}
	}
}
