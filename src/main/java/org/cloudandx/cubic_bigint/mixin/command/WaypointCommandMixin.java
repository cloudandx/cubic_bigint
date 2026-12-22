package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Set;
import java.util.function.Function;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.commands.WaypointCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.waypoints.WaypointTransmitter;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats clickable /tp links in /waypoint list using rebased world coordinates. */
@Mixin(WaypointCommand.class)
public abstract class WaypointCommandMixin {
	@Inject(method = "listWaypoints", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$listWaypointsWithRealCoords(
		CommandSourceStack source,
		CallbackInfoReturnable<Integer> cir
	) {
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		if (origin.isZero()) {
			return;
		}
		Set<WaypointTransmitter> waypoints = level.getWaypointManager().transmitters();
		String dimension = level.dimension().identifier().toString();
		if (waypoints.isEmpty()) {
			source.sendSuccess(() -> Component.translatable("commands.waypoint.list.empty", dimension), false);
			cir.setReturnValue(0);
			return;
		}
		Component waypointNames = ComponentUtils.formatList(
			waypoints.stream()
				.map(transmitter -> {
					if (transmitter instanceof LivingEntity livingEntity) {
						BlockPos pos = livingEntity.blockPosition();
						SparseBigInt rx = origin.sparseOriginBlockX().add(pos.getX());
						SparseBigInt ry = origin.sparseOriginBlockY().add(pos.getY());
						SparseBigInt rz = origin.sparseOriginBlockZ().add(pos.getZ());
						String cmd = "/execute in " + dimension + " run tp @s "
							+ rx.toCommandExpression() + " "
							+ ry.toCommandExpression() + " "
							+ rz.toCommandExpression();
						return livingEntity.getFeedbackDisplayName()
							.copy()
							.withStyle(
								style -> style.withClickEvent(new ClickEvent.SuggestCommand(cmd))
									.withHoverEvent(new HoverEvent.ShowText(Component.translatable("chat.coordinates.tooltip")))
									.withColor(transmitter.waypointIcon().color.orElse(-1))
							);
					}
					return Component.literal(transmitter.toString());
				})
				.toList(),
			Function.identity()
		);
		source.sendSuccess(
			() -> Component.translatable("commands.waypoint.list.success", waypoints.size(), dimension, waypointNames),
			false
		);
		cir.setReturnValue(waypoints.size());
	}
}
