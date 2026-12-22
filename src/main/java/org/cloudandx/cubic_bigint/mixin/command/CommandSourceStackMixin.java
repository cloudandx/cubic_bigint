package org.cloudandx.cubic_bigint.mixin.command;

import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSigningContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.util.TaskChainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.CubicCommandSourceAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserves SparseVec3 world coordinates across CommandSourceStack position and dimension transforms. */
@Mixin(CommandSourceStack.class)
public abstract class CommandSourceStackMixin implements CubicCommandSourceAccess {
	@Shadow
	@Final
	private CommandSource source;

	@Shadow
	@Final
	private Vec3 worldPosition;

	@Shadow
	@Final
	private Vec2 rotation;

	@Shadow
	@Final
	private ServerLevel level;

	@Shadow
	@Final
	private PermissionSet permissions;

	@Shadow
	@Final
	private CommandSourceStack.NamesProvider namesProvider;

	@Shadow
	@Final
	private MinecraftServer server;

	@Shadow
	@Final
	private @Nullable Entity entity;

	@Shadow
	@Final
	private boolean silent;

	@Shadow
	@Final
	private CommandResultCallback resultCallback;

	@Shadow
	@Final
	private EntityAnchorArgument.Anchor anchor;

	@Shadow
	@Final
	private CommandSigningContext signingContext;

	@Shadow
	@Final
	private TaskChainer chatMessageChainer;

	@Unique
	private @Nullable SparseVec3 cubicBigInt$sparseWorldPos;

	@Invoker("<init>")
	private static CommandSourceStack cubicBigInt$newStack(
		CommandSource source,
		Vec3 position,
		Vec2 rotation,
		ServerLevel level,
		PermissionSet permissions,
		CommandSourceStack.NamesProvider namesProvider,
		MinecraftServer server,
		@Nullable Entity entity,
		boolean silent,
		CommandResultCallback resultCallback,
		EntityAnchorArgument.Anchor anchor,
		CommandSigningContext signingContext,
		TaskChainer chatMessageChainer
	) {
		throw new AssertionError();
	}

	@Override
	public @Nullable SparseVec3 cubicBigInt$getRawSparseWorldPos() {
		return this.cubicBigInt$sparseWorldPos;
	}

	@Override
	public void cubicBigInt$setSparseWorldPos(@Nullable SparseVec3 pos) {
		this.cubicBigInt$sparseWorldPos = pos;
	}

	@Override
	public SparseVec3 cubicBigInt$getSparseWorldPosition() {
		if (this.cubicBigInt$sparseWorldPos != null) {
			return this.cubicBigInt$sparseWorldPos;
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level);
		return origin.toSparseWorldPos(this.worldPosition);
	}

	@Inject(method = "withPosition", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$attachSparsePosition(Vec3 pos, CallbackInfoReturnable<CommandSourceStack> cir) {
		SparseVec3 attached = BigVec3Access.of(pos).cubicBigInt$getSparseWorldPos();
		if (attached == null) {
			return;
		}
		if (attached.equals(this.cubicBigInt$sparseWorldPos) && this.worldPosition.equals(pos)) {
			cir.setReturnValue((CommandSourceStack) (Object) this);
			return;
		}
		CommandSourceStack next = cubicBigInt$newStack(
			this.source,
			pos,
			this.rotation,
			this.level,
			this.permissions,
			this.namesProvider,
			this.server,
			this.entity,
			this.silent,
			this.resultCallback,
			this.anchor,
			this.signingContext,
			this.chatMessageChainer
		);
		CubicCommandSourceAccess.of(next).cubicBigInt$setSparseWorldPos(attached);
		cir.setReturnValue(next);
	}

	@Inject(method = "withLevel", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$scaleSparsePositionAcrossDimensions(
		ServerLevel nextLevel,
		CallbackInfoReturnable<CommandSourceStack> cir
	) {
		if (nextLevel == this.level) {
			return;
		}
		BigOriginAnchor oldOrigin = BigOriginManager.getOrigin(this.level);
		BigOriginAnchor nextOrigin = BigOriginManager.getOrigin(nextLevel);
		if (this.cubicBigInt$sparseWorldPos == null && oldOrigin.isZero() && nextOrigin.isZero()) {
			return;
		}
		SparseVec3 oldWorld = this.cubicBigInt$getSparseWorldPosition();
		double scale = DimensionType.getTeleportationScale(this.level.dimensionType(), nextLevel.dimensionType());
		SparseVec3 scaled;
		if (scale == 1.0) {
			scaled = oldWorld;
		} else {
			SparseBigDecimal factor = SparseBigDecimal.of(scale);
			scaled = new SparseVec3(
				oldWorld.x().multiply(factor),
				oldWorld.y(),
				oldWorld.z().multiply(factor)
			);
		}
		BigCommandCoordinates.LocalResolution nextLocal = BigCommandCoordinates.toFrameLocal(scaled, nextOrigin, false);
		CommandSourceStack result = cubicBigInt$newStack(
			this.source,
			nextLocal.localVec(),
			this.rotation,
			nextLevel,
			this.permissions,
			this.namesProvider,
			this.server,
			this.entity,
			this.silent,
			this.resultCallback,
			this.anchor,
			this.signingContext,
			this.chatMessageChainer
		);
		CubicCommandSourceAccess.of(result).cubicBigInt$setSparseWorldPos(scaled);
		cir.setReturnValue(result);
	}

	@Inject(
		method = {
			"withSource",
			"withEntity",
			"withRotation",
			"withCallback(Lnet/minecraft/commands/CommandResultCallback;)Lnet/minecraft/commands/CommandSourceStack;",
			"withSuppressedOutput",
			"withPermission",
			"withAnchor",
			"withSigningContext"
		},
		at = @At("RETURN")
	)
	private void cubicBigInt$preserveSparsePos(CallbackInfoReturnable<CommandSourceStack> cir) {
		CommandSourceStack result = cir.getReturnValue();
		if (result != null && result != (Object) this && this.cubicBigInt$sparseWorldPos != null) {
			CubicCommandSourceAccess.of(result).cubicBigInt$setSparseWorldPos(this.cubicBigInt$sparseWorldPos);
		}
	}
}
