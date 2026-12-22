package org.cloudandx.cubic_bigint.mixin.command;

import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.mc.CubicEntitySelectorAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntitySelectorParserAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Stores parsed SparseBigDecimal selector coordinates on EntitySelectorParser and forwards them to EntitySelector. */
@Mixin(EntitySelectorParser.class)
public abstract class EntitySelectorParserMixin implements CubicEntitySelectorParserAccess {
	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseX;

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseY;

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseZ;

	@Override
	public @Nullable SparseBigDecimal cubicBigInt$getSparseX() {
		return this.cubicBigInt$sparseX;
	}

	@Override
	public @Nullable SparseBigDecimal cubicBigInt$getSparseY() {
		return this.cubicBigInt$sparseY;
	}

	@Override
	public @Nullable SparseBigDecimal cubicBigInt$getSparseZ() {
		return this.cubicBigInt$sparseZ;
	}

	@Override
	public void cubicBigInt$setSparseX(SparseBigDecimal x) {
		this.cubicBigInt$sparseX = x;
	}

	@Override
	public void cubicBigInt$setSparseY(SparseBigDecimal y) {
		this.cubicBigInt$sparseY = y;
	}

	@Override
	public void cubicBigInt$setSparseZ(SparseBigDecimal z) {
		this.cubicBigInt$sparseZ = z;
	}

	@Inject(method = "getSelector", at = @At("RETURN"))
	private void cubicBigInt$attachSparseCoords(CallbackInfoReturnable<EntitySelector> cir) {
		if (this.cubicBigInt$sparseX != null || this.cubicBigInt$sparseY != null || this.cubicBigInt$sparseZ != null) {
			EntitySelector selector = cir.getReturnValue();
			if (selector != null) {
				CubicEntitySelectorAccess.of(selector).cubicBigInt$setSparseCoords(
					this.cubicBigInt$sparseX,
					this.cubicBigInt$sparseY,
					this.cubicBigInt$sparseZ
				);
			}
		}
	}
}
