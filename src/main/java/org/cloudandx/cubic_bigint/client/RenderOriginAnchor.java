package org.cloudandx.cubic_bigint.client;

import java.util.Objects;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.joml.Vector3f;

/** Subtracts the camera's BigVec3 position in BigDecimal before narrowing render coordinates to float or double. */
public final class RenderOriginAnchor {
	private BigVec3 cameraPosition;
	private CubePos cameraCube;

	public RenderOriginAnchor() {
		this(BigVec3.ZERO);
	}

	public RenderOriginAnchor(BigVec3 initialCameraPosition) {
		update(initialCameraPosition);
	}

	public void update(BigVec3 cameraPosition) {
		this.cameraPosition = Objects.requireNonNull(cameraPosition, "cameraPosition");
		this.cameraCube = cameraPosition.toCubePos();
	}

	public BigVec3 cameraPosition() {
		return cameraPosition;
	}

	public CubePos cameraCube() {
		return cameraCube;
	}

	public Vector3f cubeRenderOffset(CubePos cubePos) {
		Objects.requireNonNull(cubePos, "cubePos");
		return cubePos.minBlockPos().toMinCornerVec().relativeToFloat(cameraPosition);
	}

	public Vector3f pointRenderOffset(BigVec3 worldPoint) {
		Objects.requireNonNull(worldPoint, "worldPoint");
		return worldPoint.relativeToFloat(cameraPosition);
	}

	public Vec3 blockRenderOffsetDouble(BigBlockPos blockPos) {
		Objects.requireNonNull(blockPos, "blockPos");
		return blockPos.toMinCornerVec().relativeToDouble(cameraPosition);
	}

	public AABB boundingBoxRenderOffset(BigAABB worldBox) {
		Objects.requireNonNull(worldBox, "worldBox");
		return worldBox.toRelativeVanilla(cameraPosition);
	}

	public static boolean isFinite(Vector3f vec) {
		return Float.isFinite(vec.x) && Float.isFinite(vec.y) && Float.isFinite(vec.z);
	}
}
