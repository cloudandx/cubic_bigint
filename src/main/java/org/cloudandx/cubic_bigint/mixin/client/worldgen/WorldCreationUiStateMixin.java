package org.cloudandx.cubic_bigint.mixin.client.worldgen;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.cloudandx.cubic_bigint.client.gui.worldgen.CustomCubicCustomizeScreen;
import org.cloudandx.cubic_bigint.client.gui.worldgen.FlatCubicCustomizeScreen;
import org.cloudandx.cubic_bigint.worldgen.CubicWorldPresets;
import org.cloudandx.cubic_bigint.worldgen.CustomCubicChunkGenerator;
import org.cloudandx.cubic_bigint.worldgen.FlatCubicChunkGenerator;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Supplies Customize screen editors and bidirectional BigInteger seed sync for Custom Cubic and
 * Flat Cubic world presets without static state leaks.
 */
@Mixin(WorldCreationUiState.class)
public abstract class WorldCreationUiStateMixin {
	@Shadow
	private String seed;

	@Shadow
	private WorldCreationContext settings;

	@Shadow
	public abstract WorldCreationUiState.WorldTypeEntry getWorldType();

	@Shadow
	public abstract WorldCreationContext getSettings();

	@Shadow
	public abstract String getSeed();

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$resetOrSyncOnCreate(
		Path savesFolder,
		WorldCreationContext settings,
		Optional<ResourceKey<WorldPreset>> preset,
		OptionalLong seed,
		CallbackInfo ci
	) {
		WorldCreationContext context = this.getSettings();
		if (context != null && context.selectedDimensions().overworld() instanceof CustomCubicChunkGenerator custom) {
			if (custom.settings().worldSeed != null && !custom.settings().worldSeed.isBlank()) {
				this.seed = custom.settings().worldSeed;
			} else if (this.seed != null && !this.seed.isBlank()) {
				this.cubicBigInt$propagateUiSeedToCustomGenerator(this.seed);
			}
		}
		this.cubicBigInt$syncActiveSettingsFromDimensions();
	}

	@Inject(method = "setWorldType", at = @At("TAIL"))
	private void cubicBigInt$resetOrSyncOnWorldTypeChanged(
		WorldCreationUiState.WorldTypeEntry worldType,
		CallbackInfo ci
	) {
		WorldCreationContext context = this.getSettings();
		if (context != null && context.selectedDimensions().overworld() instanceof CustomCubicChunkGenerator custom) {
			if (custom.settings().worldSeed.isBlank() && this.seed != null && !this.seed.isBlank()) {
				this.cubicBigInt$propagateUiSeedToCustomGenerator(this.seed);
			}
		}
		this.cubicBigInt$syncActiveSettingsFromDimensions();
	}

	@Inject(method = "setSeed", at = @At("TAIL"))
	private void cubicBigInt$syncBigSeedOnSeedEdited(String seed, CallbackInfo ci) {
		this.cubicBigInt$propagateUiSeedToCustomGenerator(seed);
	}

	@Inject(method = "getPresetEditor", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$provideCubicPresetEditor(CallbackInfoReturnable<@Nullable PresetEditor> cir) {
		Holder<WorldPreset> preset = this.getWorldType().preset();
		if (preset == null) {
			return;
		}
		Optional<ResourceKey<WorldPreset>> keyOpt = preset.unwrapKey();
		if (keyOpt.isEmpty()) {
			return;
		}
		ResourceKey<WorldPreset> key = keyOpt.get();
		if (CubicWorldPresets.CUSTOM_CUBIC.equals(key)) {
			cir.setReturnValue((createScreen, context) -> {
				ChunkGenerator overworld = context.selectedDimensions().overworld();
				CustomCubicSettings current = overworld instanceof CustomCubicChunkGenerator custom
					? custom.settings().copy()
					: CustomCubicSettings.defaults();
				if (current.worldSeed.isBlank()) {
					String uiSeed = this.getSeed();
					if (uiSeed != null && !uiSeed.isBlank()) {
						current.worldSeed = uiSeed.trim();
					}
				}
				return new CustomCubicCustomizeScreen(createScreen, context, current);
			});
		} else if (CubicWorldPresets.FLAT_CUBIC.equals(key)) {
			cir.setReturnValue((createScreen, context) -> {
				ChunkGenerator overworld = context.selectedDimensions().overworld();
				FlatCubicSettings current = overworld instanceof FlatCubicChunkGenerator flat
					? flat.settings().copy()
					: FlatCubicSettings.defaults();
				return new FlatCubicCustomizeScreen(createScreen, context, current);
			});
		}
	}

	@Unique
	private void cubicBigInt$propagateUiSeedToCustomGenerator(@Nullable String rawSeed) {
		WorldCreationContext context = this.settings;
		if (context == null) {
			return;
		}
		ChunkGenerator overworld = context.selectedDimensions().overworld();
		if (!(overworld instanceof CustomCubicChunkGenerator custom)) {
			return;
		}
		String trimmed = rawSeed == null ? "" : rawSeed.trim();
		if (!trimmed.isEmpty()) {
			SettingsValidation.ValidationResult<BigSeed> validated = BigSeed.validate(trimmed);
			if (!validated.valid() || validated.value() == null) {
				return;
			}
			long vanillaLong = validated.value().toVanillaLong();
			if (this.settings.options().seed() != vanillaLong) {
				this.settings = this.settings.withOptions(opts -> opts.withSeed(OptionalLong.of(vanillaLong)));
			}
		}
		if (!Objects.equals(custom.settings().worldSeed, trimmed)) {
			CustomCubicSettings updated = custom.settings().copy();
			updated.worldSeed = trimmed;
			this.settings = this.settings.withDimensions(
				(registries, existing) -> CubicWorldPresets.applyCustomCubicSettings(registries, existing, updated)
			);
		} else {
			CubicWorldPresets.setActiveCustomSettings(custom.settings().copy());
		}
	}

	@Unique
	private void cubicBigInt$syncActiveSettingsFromDimensions() {
		WorldCreationContext context = this.getSettings();
		if (context == null) {
			CubicWorldPresets.resetActiveCustomSettings();
			return;
		}
		ChunkGenerator overworld = context.selectedDimensions().overworld();
		if (overworld instanceof CustomCubicChunkGenerator custom) {
			CubicWorldPresets.setActiveCustomSettings(custom.settings().copy());
		} else {
			CubicWorldPresets.resetActiveCustomSettings();
		}
	}
}
