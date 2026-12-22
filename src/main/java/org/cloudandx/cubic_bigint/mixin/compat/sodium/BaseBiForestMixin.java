package org.cloudandx.cubic_bigint.mixin.compat.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.tree.BaseBiForest;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Disables Sodium's 64-section BaseBiForest so MultiForest handles unbounded section heights. */
@Mixin(value = BaseBiForest.class, remap = false)
public abstract class BaseBiForestMixin {
	@Inject(method = "checkApplicable(FLnet/minecraft/world/level/Level;)Z", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$preferMultiForestForUnboundedHeight(
		float buildDistance,
		Level level,
		CallbackInfoReturnable<Boolean> cir
	) {
		cir.setReturnValue(false);
	}
}
