package org.cloudandx.cubic_bigint.mixin.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.cloudandx.cubic_bigint.mc.CubicCommandSourceAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Resolves WorldCoordinates.getPosition through SparseVec3 and projects it into the active dimension's local frame. */
@Mixin(WorldCoordinates.class)
public abstract class WorldCoordinatesMixin {
	@Shadow
	@Final
	private WorldCoordinate x;

	@Shadow
	@Final
	private WorldCoordinate y;

	@Shadow
	@Final
	private WorldCoordinate z;

	@Inject(method = "getPosition", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getBigPosition(CommandSourceStack sender, CallbackInfoReturnable<Vec3> cir) {
		BigOriginAnchor origin = BigOriginManager.getOrigin(sender.getLevel());
		boolean hasSparseSource = CubicCommandSourceAccess.of(sender).cubicBigInt$getRawSparseWorldPos() != null;
		if (origin.isZero()
			&& !hasSparseSource
			&& !BigWorldCoordinateAccess.hasBigValue(this.x)
			&& !BigWorldCoordinateAccess.hasBigValue(this.y)
			&& !BigWorldCoordinateAccess.hasBigValue(this.z)) {
			return;
		}
		WorldCoordinates self = (WorldCoordinates) (Object) this;
		SparseVec3 targetWorld = BigCommandCoordinates.resolveWorldPosition(self, sender);
		boolean ignoreY = this.y == WorldCoordinates.UNUSED;
		BigCommandCoordinates.LocalResolution resolved = BigCommandCoordinates.toFrameLocal(targetWorld, origin, ignoreY);
		cir.setReturnValue(resolved.localVec());
	}
}
