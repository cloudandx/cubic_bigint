package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Collection;
import java.util.Set;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.LookAt;
import net.minecraft.server.commands.TeleportCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.cloudandx.cubic_bigint.mc.CubicCommandSourceAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Handles SparseBigDecimal coordinates in /tp and rebases the target dimension's origin anchor before teleporting. */
@Mixin(TeleportCommand.class)
public abstract class TeleportCommandMixin {
	@Unique
	private static final int MAX_PLAIN_FEEDBACK_DIGITS = 64;

	@Inject(method = "teleportToPos", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$teleportToBigWorldCoordinates(
		CommandSourceStack source,
		Collection<? extends Entity> entities,
		ServerLevel level,
		Coordinates destination,
		@Nullable Coordinates rotation,
		@Nullable LookAt lookAt,
		CallbackInfoReturnable<Integer> cir
	) {
		if (!(destination instanceof WorldCoordinates wc) || entities.isEmpty()) {
			return;
		}
		SparseVec3 sourceWorldPos = CubicCommandSourceAccess.getSparseWorldPosition(source);
		SparseBigDecimal worldX = wc.x().isRelative()
			? sourceWorldPos.x().add(BigWorldCoordinateAccess.getSparseValue(wc.x()))
			: BigWorldCoordinateAccess.getSparseValue(wc.x());
		SparseBigDecimal worldY = wc.y().isRelative()
			? sourceWorldPos.y().add(BigWorldCoordinateAccess.getSparseValue(wc.y()))
			: BigWorldCoordinateAccess.getSparseValue(wc.y());
		SparseBigDecimal worldZ = wc.z().isRelative()
			? sourceWorldPos.z().add(BigWorldCoordinateAccess.getSparseValue(wc.z()))
			: BigWorldCoordinateAccess.getSparseValue(wc.z());
		SparseVec3 targetWorldPos = new SparseVec3(worldX, worldY, worldZ);

		CubicServerLevelAccess levelAccess = CubicServerLevelAccess.access(level);
		BigOriginAnchor targetDimOrigin = levelAccess.cubicBigInt$origin();
		boolean needsBigFlow = !targetDimOrigin.isZero()
			|| targetDimOrigin.shouldRebaseForSparseTarget(targetWorldPos)
			|| !targetDimOrigin.isSparseWorldPosWithinSafeLocal(targetWorldPos);
		if (!needsBigFlow) {
			return;
		}

		Vec2 rot = rotation == null ? null : rotation.getRotation(source);
		Entity singleTarget = null;
		int count = 0;
		for (Entity victim : entities) {
			float yRot = rot == null ? victim.getYRot() : rot.y;
			float xRot = rot == null ? victim.getXRot() : rot.x;
			cubicBigInt$executeSparseTeleport(source, victim, level, levelAccess, targetWorldPos, yRot, xRot, lookAt);
			singleTarget = victim;
			count++;
		}

		String formatted = cubicBigInt$formatSparseVec3(targetWorldPos);
		if (count == 1 && singleTarget != null) {
			String name = singleTarget.getName().getString();
			source.sendSuccess(() -> Component.literal("Teleported " + name + " to " + formatted), true);
		} else {
			int total = count;
			source.sendSuccess(() -> Component.literal("Teleported " + total + " entities to " + formatted), true);
		}
		cir.setReturnValue(count);
	}

	@Inject(method = "performTeleport", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$rebaseOnExtremeTeleport(
		CommandSourceStack source,
		Entity victim,
		ServerLevel level,
		double x,
		double y,
		double z,
		Set<Relative> relatives,
		float yRot,
		float xRot,
		@Nullable LookAt lookAt,
		CallbackInfo ci
	) {
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
			return;
		}
		CubicServerLevelAccess levelAccess = CubicServerLevelAccess.access(level);
		BigOriginAnchor targetDimOrigin = levelAccess.cubicBigInt$origin();
		SparseVec3 sourceWorld = CubicCommandSourceAccess.getSparseWorldPosition(source);

		SparseBigDecimal worldX = relatives.contains(Relative.X)
			? sourceWorld.x().add(SparseBigDecimal.of(x))
			: SparseBigDecimal.of(x);
		SparseBigDecimal worldY = relatives.contains(Relative.Y)
			? sourceWorld.y().add(SparseBigDecimal.of(y))
			: SparseBigDecimal.of(y);
		SparseBigDecimal worldZ = relatives.contains(Relative.Z)
			? sourceWorld.z().add(SparseBigDecimal.of(z))
			: SparseBigDecimal.of(z);
		SparseVec3 targetWorldPos = new SparseVec3(worldX, worldY, worldZ);

		boolean needsCustomFlow = !targetDimOrigin.isZero()
			|| targetDimOrigin.shouldRebaseForSparseTarget(targetWorldPos)
			|| !targetDimOrigin.isSparseWorldPosWithinSafeLocal(targetWorldPos);
		if (!needsCustomFlow) {
			return;
		}

		cubicBigInt$executeSparseTeleport(source, victim, level, levelAccess, targetWorldPos, yRot, xRot, lookAt);
		ci.cancel();
	}

	@Unique
	private static void cubicBigInt$executeSparseTeleport(
		CommandSourceStack source,
		Entity victim,
		ServerLevel level,
		CubicServerLevelAccess levelAccess,
		SparseVec3 targetWorldPos,
		float yRot,
		float xRot,
		@Nullable LookAt lookAt
	) {
		float wrappedYRot = Mth.wrapDegrees(yRot);
		float wrappedXRot = Mth.wrapDegrees(xRot);

		if (victim instanceof ServerPlayer serverPlayer && victim.level() == level) {
			ChunkDiagnosticTracker.recordEvent(
				"TP player=" + serverPlayer.getPlainTextName()
					+ " dim=" + level.dimension().identifier()
					+ " targetWorld=" + targetWorldPos.toCompactString()
			);
			levelAccess.cubicBigInt$teleportPlayerToSparsePos(serverPlayer, targetWorldPos, wrappedYRot, wrappedXRot);
			if (lookAt != null) {
				lookAt.perform(source, victim);
			}
			if (!serverPlayer.isFallFlying()) {
				serverPlayer.setDeltaMovement(serverPlayer.getDeltaMovement().multiply(1.0, 0.0, 1.0));
				serverPlayer.setOnGround(true);
			}
			return;
		}

		BigOriginAnchor activeOrigin = levelAccess.cubicBigInt$rebaseOriginIfNeeded(
			targetWorldPos,
			victim instanceof ServerPlayer sp ? sp : null
		);
		Vec3 localTarget = activeOrigin.toLocalVec3(targetWorldPos);
		if (victim.teleportTo(level, localTarget.x, localTarget.y, localTarget.z, Set.of(), wrappedYRot, wrappedXRot, true)) {
			CubicEntityAccess.of(victim).cubicBigInt$setSparsePosition(targetWorldPos);
			if (lookAt != null) {
				lookAt.perform(source, victim);
			}
			if (!(victim instanceof LivingEntity living && living.isFallFlying())) {
				victim.setDeltaMovement(victim.getDeltaMovement().multiply(1.0, 0.0, 1.0));
				victim.setOnGround(true);
			}
			if (victim instanceof PathfinderMob mob) {
				mob.getNavigation().stop();
			}
		}
	}

	@Unique
	private static String cubicBigInt$formatSparseVec3(SparseVec3 vec) {
		return vec.x().toCompactString(MAX_PLAIN_FEEDBACK_DIGITS)
			+ ", " + vec.y().toCompactString(MAX_PLAIN_FEEDBACK_DIGITS)
			+ ", " + vec.z().toCompactString(MAX_PLAIN_FEEDBACK_DIGITS);
	}
}
