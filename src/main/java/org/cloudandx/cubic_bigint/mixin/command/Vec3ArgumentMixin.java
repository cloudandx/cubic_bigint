package org.cloudandx.cubic_bigint.mixin.command;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps raw spread deltas in /particle so floating-origin rebasing does not shift particle extents. */
@Mixin(Vec3Argument.class)
public abstract class Vec3ArgumentMixin {
	@Inject(method = "getVec3", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$preserveParticleSpreadDelta(
		CommandContext<CommandSourceStack> context,
		String name,
		CallbackInfoReturnable<Vec3> cir
	) {
		if (!"delta".equals(name)) {
			return;
		}
		var nodes = context.getNodes();
		if (nodes.isEmpty() || !"particle".equals(nodes.getFirst().getNode().getName())) {
			return;
		}
		Coordinates coords = context.getArgument(name, Coordinates.class);
		if (coords instanceof WorldCoordinates wc) {
			Vec3 senderPos = context.getSource().getPosition();
			double dx = wc.x().isRelative()
				? senderPos.x + BigWorldCoordinateAccess.getSparseValue(wc.x()).doubleValue()
				: BigWorldCoordinateAccess.getSparseValue(wc.x()).doubleValue();
			double dy = wc.y().isRelative()
				? senderPos.y + BigWorldCoordinateAccess.getSparseValue(wc.y()).doubleValue()
				: BigWorldCoordinateAccess.getSparseValue(wc.y()).doubleValue();
			double dz = wc.z().isRelative()
				? senderPos.z + BigWorldCoordinateAccess.getSparseValue(wc.z()).doubleValue()
				: BigWorldCoordinateAccess.getSparseValue(wc.z()).doubleValue();
			cir.setReturnValue(new Vec3(
				Double.isFinite(dx) ? dx : 0.0,
				Double.isFinite(dy) ? dy : 0.0,
				Double.isFinite(dz) ? dz : 0.0
			));
		}
	}
}
