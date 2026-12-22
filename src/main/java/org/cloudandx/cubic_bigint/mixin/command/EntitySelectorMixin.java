package org.cloudandx.cubic_bigint.mixin.command;

import java.util.function.Function;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.CubicEntitySelectorAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Projects SparseBigDecimal x/y/z selector coordinates into the active origin frame during entity lookups. */
@Mixin(EntitySelector.class)
public abstract class EntitySelectorMixin implements CubicEntitySelectorAccess {
	@Unique
	private static final ThreadLocal<BigOriginAnchor> ACTIVE_ORIGIN = new ThreadLocal<>();

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseX;

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseY;

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseZ;

	@Override
	public void cubicBigInt$setSparseCoords(
		@Nullable SparseBigDecimal x,
		@Nullable SparseBigDecimal y,
		@Nullable SparseBigDecimal z
	) {
		this.cubicBigInt$sparseX = x;
		this.cubicBigInt$sparseY = y;
		this.cubicBigInt$sparseZ = z;
	}

	@Inject(
		method = {
			"findEntities(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;",
			"findPlayers(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;"
		},
		at = @At("HEAD")
	)
	private void cubicBigInt$bindOrigin(CommandSourceStack sender, CallbackInfoReturnable<?> cir) {
		if (this.cubicBigInt$sparseX != null || this.cubicBigInt$sparseY != null || this.cubicBigInt$sparseZ != null) {
			ACTIVE_ORIGIN.set(BigOriginManager.getOrigin(sender.getLevel()));
		}
	}

	@Inject(
		method = {
			"findEntities(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;",
			"findPlayers(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;"
		},
		at = @At("RETURN")
	)
	private void cubicBigInt$unbindOrigin(CommandSourceStack sender, CallbackInfoReturnable<?> cir) {
		ACTIVE_ORIGIN.remove();
	}

	@Redirect(
		method = {
			"findEntities(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;",
			"findPlayers(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;"
		},
		at = @At(value = "INVOKE", target = "Ljava/util/function/Function;apply(Ljava/lang/Object;)Ljava/lang/Object;")
	)
	private Object cubicBigInt$projectSparseSelectorOrigin(Function<Vec3, Vec3> fn, Object input) {
		if (this.cubicBigInt$sparseX == null && this.cubicBigInt$sparseY == null && this.cubicBigInt$sparseZ == null) {
			return fn.apply((Vec3) input);
		}
		BigOriginAnchor origin = ACTIVE_ORIGIN.get();
		if (origin == null) {
			return fn.apply((Vec3) input);
		}
		try {
			Vec3 localBase = (Vec3) input;
			SparseVec3 attached = BigVec3Access.getSparseWorldPos(localBase);
			SparseVec3 baseWorld = attached != null ? attached : origin.toSparseWorldPos(localBase);
			SparseVec3 targetWorld = new SparseVec3(
				this.cubicBigInt$sparseX != null ? this.cubicBigInt$sparseX : baseWorld.x(),
				this.cubicBigInt$sparseY != null ? this.cubicBigInt$sparseY : baseWorld.y(),
				this.cubicBigInt$sparseZ != null ? this.cubicBigInt$sparseZ : baseWorld.z()
			);
			return BigCommandCoordinates.toFrameLocal(targetWorld, origin, false).localVec();
		} finally {
			ACTIVE_ORIGIN.remove();
		}
	}
}
