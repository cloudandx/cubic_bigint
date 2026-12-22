package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.client.Camera;
import org.cloudandx.cubic_bigint.client.RenderOriginAnchor;
import org.cloudandx.cubic_bigint.coord.BigVec3;

/** Duck interface for accessing BigVec3 position and RenderOriginAnchor on Camera. */
public interface CubicCameraAccess {
	BigVec3 cubicBigInt$getBigPosition();

	RenderOriginAnchor cubicBigInt$renderOrigin();

	static CubicCameraAccess of(Camera camera) {
		Objects.requireNonNull(camera, "camera");
		return (CubicCameraAccess) camera;
	}
}
