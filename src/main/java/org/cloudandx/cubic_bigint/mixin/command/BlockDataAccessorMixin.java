package org.cloudandx.cubic_bigint.mixin.command;

import java.util.Locale;

import net.minecraft.commands.arguments.NbtPathArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.data.BlockDataAccessor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /data block feedback in BlockDataAccessor with rebased world coordinates. */
@Mixin(BlockDataAccessor.class)
public abstract class BlockDataAccessorMixin {
	@Shadow
	@Final
	private BlockEntity entity;

	@Shadow
	@Final
	private BlockPos pos;

	@Inject(method = "getModifiedSuccess", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$realModifiedSuccess(CallbackInfoReturnable<Component> cir) {
		BigOriginAnchor origin = cubicBigInt$activeOrigin();
		if (origin == null) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(this.pos, origin);
		cir.setReturnValue(Component.translatable("commands.data.block.modified", real[0], real[1], real[2]));
	}

	@Inject(
		method = "getPrintSuccess(Lnet/minecraft/nbt/Tag;)Lnet/minecraft/network/chat/Component;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$realPrintTagSuccess(Tag data, CallbackInfoReturnable<Component> cir) {
		BigOriginAnchor origin = cubicBigInt$activeOrigin();
		if (origin == null) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(this.pos, origin);
		cir.setReturnValue(
			Component.translatable(
				"commands.data.block.query",
				real[0],
				real[1],
				real[2],
				NbtUtils.toPrettyComponent(data)
			)
		);
	}

	@Inject(
		method = "getPrintSuccess(Lnet/minecraft/commands/arguments/NbtPathArgument$NbtPath;DI)Lnet/minecraft/network/chat/Component;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubicBigInt$realPrintPathSuccess(
		NbtPathArgument.NbtPath path,
		double scale,
		int value,
		CallbackInfoReturnable<Component> cir
	) {
		BigOriginAnchor origin = cubicBigInt$activeOrigin();
		if (origin == null) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(this.pos, origin);
		cir.setReturnValue(
			Component.translatable(
				"commands.data.block.get",
				path.asString(),
				real[0],
				real[1],
				real[2],
				String.format(Locale.ROOT, "%.2f", scale),
				value
			)
		);
	}

	@Unique
	private @Nullable BigOriginAnchor cubicBigInt$activeOrigin() {
		Level level = this.entity.getLevel();
		if (level == null) {
			return null;
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		return origin.isZero() ? null : origin;
	}
}
