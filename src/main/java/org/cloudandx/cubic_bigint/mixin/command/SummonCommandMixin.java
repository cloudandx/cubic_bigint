package org.cloudandx.cubic_bigint.mixin.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rejects out-of-frame sentinel coordinates in SummonCommand.createEntity as invalid positions. */
@Mixin(SummonCommand.class)
public abstract class SummonCommandMixin {
	@Shadow
	@Final
	private static SimpleCommandExceptionType INVALID_POSITION;

	@Inject(method = "createEntity", at = @At("HEAD"))
	private static void cubicBigInt$rejectOutOfFrameSummon(
		CommandSourceStack source,
		Holder.Reference<EntityType<?>> type,
		Vec3 pos,
		CompoundTag nbt,
		boolean finalize,
		CallbackInfoReturnable<Entity> cir
	) throws CommandSyntaxException {
		if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)
			|| Math.abs(pos.x) > 2_000_000_000.0 || Math.abs(pos.y) > 2_000_000_000.0 || Math.abs(pos.z) > 2_000_000_000.0) {
			throw INVALID_POSITION.create();
		}
	}
}
