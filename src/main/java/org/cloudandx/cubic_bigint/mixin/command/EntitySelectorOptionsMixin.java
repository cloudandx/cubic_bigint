package org.cloudandx.cubic_bigint.mixin.command;

import java.util.function.Predicate;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.commands.arguments.selector.options.EntitySelectorOptions;
import net.minecraft.network.chat.Component;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.command.BigCoordParser;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.mc.CubicEntitySelectorParserAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Parses math expressions and SparseBigDecimal coordinates for entity selector x, y, and z options. */
@Mixin(EntitySelectorOptions.class)
public abstract class EntitySelectorOptionsMixin {
	@Shadow
	private static void register(
		String name,
		EntitySelectorOptions.Modifier modifier,
		Predicate<EntitySelectorParser> predicate,
		Component description
	) {
		throw new AssertionError();
	}

	@Inject(method = "bootStrap", at = @At("TAIL"))
	private static void cubicBigInt$upgradeCoordinateSelectorOptions(CallbackInfo ci) {
		register(
			"x",
			parser -> {
				parser.setWorldLimited();
				SparseBigDecimal parsed = cubicBigInt$parseSelectorCoordinate(parser.getReader());
				CubicEntitySelectorParserAccess.of(parser).cubicBigInt$setSparseX(parsed);
				double d = parsed.doubleValue();
				parser.setX(Double.isFinite(d) ? d : 0.0);
			},
			s -> s.getX() == null,
			Component.translatable("argument.entity.options.x.description")
		);
		register(
			"y",
			parser -> {
				parser.setWorldLimited();
				SparseBigDecimal parsed = cubicBigInt$parseSelectorCoordinate(parser.getReader());
				CubicEntitySelectorParserAccess.of(parser).cubicBigInt$setSparseY(parsed);
				double d = parsed.doubleValue();
				parser.setY(Double.isFinite(d) ? d : 0.0);
			},
			s -> s.getY() == null,
			Component.translatable("argument.entity.options.y.description")
		);
		register(
			"z",
			parser -> {
				parser.setWorldLimited();
				SparseBigDecimal parsed = cubicBigInt$parseSelectorCoordinate(parser.getReader());
				CubicEntitySelectorParserAccess.of(parser).cubicBigInt$setSparseZ(parsed);
				double d = parsed.doubleValue();
				parser.setZ(Double.isFinite(d) ? d : 0.0);
			},
			s -> s.getZ() == null,
			Component.translatable("argument.entity.options.z.description")
		);
	}

	@Unique
	private static SparseBigDecimal cubicBigInt$parseSelectorCoordinate(StringReader reader) throws CommandSyntaxException {
		int start = reader.getCursor();
		int end = BigCommandCoordinates.scanSelectorExpressionEnd(reader.getString(), start);
		String raw = reader.getString().substring(start, end).trim();
		if (raw.isEmpty()) {
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedDouble().createWithContext(reader);
		}
		reader.setCursor(end);
		try {
			return BigCoordParser.parseSparseExpression(raw);
		} catch (IllegalArgumentException ex) {
			reader.setCursor(start);
			String msg = ex.getMessage();
			if (msg != null && !msg.isEmpty()) {
				throw new SimpleCommandExceptionType(Component.literal(msg)).createWithContext(reader);
			}
			throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerInvalidDouble().createWithContext(reader, raw);
		}
	}
}
