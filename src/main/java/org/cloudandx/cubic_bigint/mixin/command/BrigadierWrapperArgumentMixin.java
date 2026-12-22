package org.cloudandx.cubic_bigint.mixin.command;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.BrigadierWrapperArgument;
import org.cloudandx.cubic_bigint.command.BigNumericArgumentParser;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Parses math expressions for numeric BrigadierWrapperArgument types. */
@Mixin(BrigadierWrapperArgument.class)
public abstract class BrigadierWrapperArgumentMixin<T, A extends ArgumentType<T>> {
	@Shadow
	@Final
	private A original;

	@SuppressWarnings("unchecked")
	@Inject(method = "parse(Lcom/mojang/brigadier/StringReader;)Ljava/lang/Object;", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$parseNumericExpression(StringReader reader, CallbackInfoReturnable<T> cir)
		throws CommandSyntaxException {
		Object parsed = BigNumericArgumentParser.tryParseExpression(reader, this.original);
		if (parsed != null) {
			cir.setReturnValue((T) parsed);
		}
	}
}
