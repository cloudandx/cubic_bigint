package org.cloudandx.cubic_bigint.mixin.world;

import com.mojang.serialization.Codec;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Expands DimensionType vertical limit constants and codec ranges past vanilla Y bounds. */
@Mixin(DimensionType.class)
public abstract class DimensionTypeMixin {
	@Shadow
	@Final
	@Mutable
	public static int Y_SIZE;

	@Shadow
	@Final
	@Mutable
	public static int MAX_Y;

	@Shadow
	@Final
	@Mutable
	public static int MIN_Y;

	@Shadow
	@Final
	@Mutable
	public static int WAY_ABOVE_MAX_Y;

	@Shadow
	@Final
	@Mutable
	public static int WAY_BELOW_MIN_Y;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubicBigInt$expandVerticalConstants(CallbackInfo ci) {
		Y_SIZE = Integer.MAX_VALUE / 2;
		MAX_Y = Integer.MAX_VALUE / 4;
		MIN_Y = Integer.MIN_VALUE / 4;
		WAY_ABOVE_MAX_Y = Integer.MAX_VALUE;
		WAY_BELOW_MIN_Y = Integer.MIN_VALUE;
	}

	@Redirect(
		method = "lambda$createDirectCodec$0",
		at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;intRange(II)Lcom/mojang/serialization/Codec;")
	)
	private static Codec<Integer> cubicBigInt$unboundedIntRange(int min, int max) {
		return Codec.INT;
	}

	@Redirect(
		method = "lambda$createDirectCodec$0",
		at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;doubleRange(DD)Lcom/mojang/serialization/Codec;")
	)
	private static Codec<Double> cubicBigInt$unboundedDoubleRange(double min, double max) {
		return Codec.DOUBLE;
	}
}
