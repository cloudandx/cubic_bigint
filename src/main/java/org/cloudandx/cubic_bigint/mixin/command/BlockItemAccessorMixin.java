package org.cloudandx.cubic_bigint.mixin.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic3CommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.CommandResponseTracker;
import net.minecraft.server.commands.item.BlockItemAccessor;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Formats /item block feedback and errors in BlockItemAccessor with rebased world coordinates. */
@Mixin(BlockItemAccessor.class)
public abstract class BlockItemAccessorMixin {
	@Shadow
	@Final
	private BlockPos pos;

	@Inject(method = "getContainer", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$getContainerRealError(
		CommandSourceStack source,
		BlockPos pos,
		Dynamic3CommandExceptionType exceptionType,
		CallbackInfoReturnable<Container> cir
	) throws CommandSyntaxException {
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		if (source.getLevel().getBlockEntity(pos) instanceof Container container) {
			cir.setReturnValue(container);
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(pos, origin);
		throw exceptionType.create(real[0], real[1], real[2]);
	}

	@Inject(method = "getReplaceSuccess", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$replaceSuccessRealCoords(
		CommandSourceStack source,
		CommandResponseTracker<BlockPos> tracker,
		@Nullable ItemStack knownItem,
		CallbackInfoReturnable<Integer> cir
	) {
		int slotCount = tracker.totalValue();
		if (slotCount <= 0) {
			return;
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(this.pos, origin);
		if (knownItem != null) {
			source.sendSuccess(
				() -> Component.translatable(
					"commands.item.block.replace.success.known_item",
					slotCount,
					real[0],
					real[1],
					real[2],
					knownItem.getDisplayName()
				),
				true
			);
		} else {
			source.sendSuccess(
				() -> Component.translatable(
					"commands.item.block.replace.success",
					slotCount,
					real[0],
					real[1],
					real[2]
				),
				true
			);
		}
		cir.setReturnValue(slotCount);
	}

	@Inject(method = "getModifySuccess", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$modifySuccessRealCoords(
		CommandSourceStack source,
		CommandResponseTracker<BlockPos> tracker,
		CallbackInfoReturnable<Integer> cir
	) {
		int slotCount = tracker.totalValue();
		if (slotCount <= 0) {
			return;
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		if (origin.isZero()) {
			return;
		}
		String[] real = BigCommandCoordinates.formatRealBlockCoords(this.pos, origin);
		source.sendSuccess(
			() -> Component.translatable(
				"commands.item.block.modify.success",
				slotCount,
				real[0],
				real[1],
				real[2]
			),
			true
		);
		cir.setReturnValue(slotCount);
	}
}
