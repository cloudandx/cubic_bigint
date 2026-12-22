package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.world.item.PlaceOnFluidBlockItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Bypasses the vanilla max-Y check when placing blocks on fluids in PlaceOnFluidBlockItem. */
@Mixin(PlaceOnFluidBlockItem.class)
public abstract class PlaceOnFluidBlockItemMixin {
	@Redirect(
		method = "use",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMaxY()I")
	)
	private int cubicBigInt$unboundedMaxYOnFluidPlacement(Level level) {
		return Integer.MAX_VALUE;
	}
}
