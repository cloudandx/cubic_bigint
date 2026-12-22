package org.cloudandx.cubic_bigint.mixin.client.worldgen;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raises the vanilla Create New World seed EditBox character limit from 32 to 4096 and keeps it
 * synced when Custom Cubic Studio updates the world seed.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.CreateWorldScreen$WorldTab")
public abstract class CreateWorldScreenWorldTabMixin {
	@Shadow
	@Final
	private EditBox seedEdit;

	@Unique
	private boolean cubicBigInt$syncingSeed;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$enableBigIntSeedInput(CreateWorldScreen outer, CallbackInfo ci) {
		this.seedEdit.setMaxLength(4096);
		WorldCreationUiState uiState = outer.getUiState();
		// Replace vanilla responder with a re-entrancy-guarded wrapper before syncing values.
		this.seedEdit.setResponder(value -> {
			if (!this.cubicBigInt$syncingSeed) {
				uiState.setSeed(this.seedEdit.getValue());
			}
		});
		String initialSeed = uiState.getSeed() == null ? "" : uiState.getSeed();
		if (!initialSeed.equals(this.seedEdit.getValue())) {
			this.cubicBigInt$syncingSeed = true;
			try {
				this.seedEdit.setValue(initialSeed);
			} finally {
				this.cubicBigInt$syncingSeed = false;
			}
		}
		uiState.addListener(data -> {
			if (this.cubicBigInt$syncingSeed) {
				return;
			}
			String target = data.getSeed() == null ? "" : data.getSeed();
			if (!target.equals(this.seedEdit.getValue())) {
				this.cubicBigInt$syncingSeed = true;
				try {
					this.seedEdit.setValue(target);
				} finally {
					this.cubicBigInt$syncingSeed = false;
				}
			}
		});
	}
}
