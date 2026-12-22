package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Uses Math.floorMod in MaterialSystem.getBand to avoid negative band indices at large negative Y values. */
@Mixin(MaterialSystem.class)
public abstract class MaterialSystemMixin {
	@Shadow
	@Final
	private BlockState[] clayBands;

	@Shadow
	@Final
	private Noise clayBandsOffsetNoise;

	@Inject(method = "getBand", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$getBandSafeFloorMod(
		int worldX,
		int y,
		int worldZ,
		CallbackInfoReturnable<BlockState> cir
	) {
		float raw = this.clayBandsOffsetNoise.get(worldX, 0.0, worldZ);
		long offset = Math.round((double) raw * 4.0);
		int index = Math.floorMod((long) y + offset, this.clayBands.length);
		cir.setReturnValue(this.clayBands[index]);
	}
}
