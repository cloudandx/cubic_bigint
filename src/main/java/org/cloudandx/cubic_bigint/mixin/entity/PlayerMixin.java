package org.cloudandx.cubic_bigint.mixin.entity;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Removes the 30M horizontal position clamp in Player.tick while still guarding non-finite values. */
@Mixin(Player.class)
public abstract class PlayerMixin {
	@Redirect(
		method = "tick",
		at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(DDD)D")
	)
	private double cubicBigInt$disableHorizontalTickClamp(double value, double min, double max) {
		return Double.isFinite(value) ? value : 0.0;
	}
}
