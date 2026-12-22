package org.cloudandx.cubic_bigint.mixin.client.render;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.client.RenderOriginAnchor;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.mc.CubicCameraAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks BigVec3 camera coordinates on Camera from the watched entity position and local camera offset. */
@Mixin(Camera.class)
public abstract class CameraMixin implements CubicCameraAccess {
	@Shadow
	private Entity entity;

	@Shadow
	private Vec3 position;

	@Unique
	private final RenderOriginAnchor cubicBigInt$renderOrigin = new RenderOriginAnchor();

	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void cubicBigInt$syncBigCameraPosition(float partialTick, CallbackInfo ci) {
		if (this.entity == null || this.position == null) {
			return;
		}
		Vec3 vanillaEntityPos = this.entity.getPosition(partialTick);
		Vec3 localOffset = this.position.subtract(vanillaEntityPos);
		BigVec3 bigEntityPos = CubicEntityAccess.of(this.entity).cubicBigInt$getInterpolatedBigPosition(partialTick);

		if (Double.isFinite(localOffset.x) && Double.isFinite(localOffset.y) && Double.isFinite(localOffset.z)) {
			this.cubicBigInt$renderOrigin.update(
				bigEntityPos.add(localOffset.x, localOffset.y, localOffset.z).roundDefault()
			);
		} else {
			this.cubicBigInt$renderOrigin.update(bigEntityPos);
		}
	}

	@Override
	public BigVec3 cubicBigInt$getBigPosition() {
		return this.cubicBigInt$renderOrigin.cameraPosition();
	}

	@Override
	public RenderOriginAnchor cubicBigInt$renderOrigin() {
		return this.cubicBigInt$renderOrigin;
	}
}
