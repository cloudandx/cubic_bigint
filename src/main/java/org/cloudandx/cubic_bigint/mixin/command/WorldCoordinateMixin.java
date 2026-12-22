package org.cloudandx.cubic_bigint.mixin.command;

import java.math.BigDecimal;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.network.chat.Component;
import org.cloudandx.cubic_bigint.command.BigCoordParser;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Parses math expressions and SparseBigDecimal values in WorldCoordinate.parseDouble and parseInt. */
@Mixin(WorldCoordinate.class)
public abstract class WorldCoordinateMixin implements BigWorldCoordinateAccess {
	@Shadow
	@Final
	private double value;

	@Unique
	private @Nullable BigDecimal cubicBigInt$bigValue;

	@Unique
	private @Nullable SparseBigDecimal cubicBigInt$sparseValue;

	@Override
	public boolean cubicBigInt$hasBigValue() {
		return this.cubicBigInt$sparseValue != null || this.cubicBigInt$bigValue != null;
	}

	@Override
	public BigDecimal cubicBigInt$getBigValue() {
		if (this.cubicBigInt$bigValue != null) {
			return this.cubicBigInt$bigValue;
		}
		if (this.cubicBigInt$sparseValue != null && this.cubicBigInt$sparseValue.fitsInBigDecimal()) {
			return this.cubicBigInt$sparseValue.toBigDecimal();
		}
		return Double.isFinite(this.value) ? BigMath.finiteDecimal(this.value) : BigDecimal.ZERO;
	}

	@Override
	public void cubicBigInt$setBigValue(BigDecimal value) {
		BigDecimal canonical = BigMath.canonicalize(value);
		this.cubicBigInt$bigValue = canonical;
		this.cubicBigInt$sparseValue = SparseBigDecimal.of(canonical);
	}

	@Override
	public SparseBigDecimal cubicBigInt$getSparseValue() {
		if (this.cubicBigInt$sparseValue != null) {
			return this.cubicBigInt$sparseValue;
		}
		if (this.cubicBigInt$bigValue != null) {
			return SparseBigDecimal.of(this.cubicBigInt$bigValue);
		}
		return SparseBigDecimal.of(Double.isFinite(this.value) ? this.value : 0.0);
	}

	@Override
	public void cubicBigInt$setSparseValue(SparseBigDecimal value) {
		this.cubicBigInt$sparseValue = value;
		this.cubicBigInt$bigValue = value.fitsInBigDecimal() ? value.toBigDecimal() : null;
	}

	@Inject(method = "parseDouble", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$parseDoubleExpression(
		StringReader reader,
		boolean center,
		CallbackInfoReturnable<WorldCoordinate> cir
	) throws CommandSyntaxException {
		if (reader.canRead() && reader.peek() == '^') {
			throw WorldCoordinates.ERROR_MIXED_TYPE.createWithContext(reader);
		}
		if (!reader.canRead()) {
			throw WorldCoordinate.ERROR_EXPECTED_DOUBLE.createWithContext(reader);
		}

		int tokenStart = reader.getCursor();
		boolean relative = WorldCoordinate.isRelative(reader);
		int numStart = reader.getCursor();
		int endCursor = BigCoordParser.scanCoordinateExpressionEnd(reader.getString(), numStart);
		reader.setCursor(endCursor);
		String raw = reader.getString().substring(numStart, endCursor);
		if (relative && raw.isEmpty()) {
			cir.setReturnValue(new WorldCoordinate(true, 0.0));
			return;
		}
		if (raw.isEmpty()) {
			reader.setCursor(tokenStart);
			throw WorldCoordinate.ERROR_EXPECTED_DOUBLE.createWithContext(reader);
		}

		SparseBigDecimal parsed;
		try {
			parsed = BigCoordParser.parseSparseExpression(raw);
		} catch (IllegalArgumentException ex) {
			reader.setCursor(numStart);
			throw cubicBigInt$coordinateParseError(reader, raw, ex, true);
		}

		if (!raw.contains(".") && !BigCoordParser.containsExpressionSyntax(raw) && !relative && center) {
			parsed = parsed.add(SparseBigDecimal.HALF);
		}
		cir.setReturnValue(BigWorldCoordinateAccess.create(relative, parsed));
	}

	@Inject(method = "parseInt", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$parseIntExpression(
		StringReader reader,
		CallbackInfoReturnable<WorldCoordinate> cir
	) throws CommandSyntaxException {
		if (reader.canRead() && reader.peek() == '^') {
			throw WorldCoordinates.ERROR_MIXED_TYPE.createWithContext(reader);
		}
		if (!reader.canRead()) {
			throw WorldCoordinate.ERROR_EXPECTED_INT.createWithContext(reader);
		}

		int tokenStart = reader.getCursor();
		boolean relative = WorldCoordinate.isRelative(reader);
		int numStart = reader.getCursor();
		int endCursor = BigCoordParser.scanCoordinateExpressionEnd(reader.getString(), numStart);
		reader.setCursor(endCursor);
		String raw = reader.getString().substring(numStart, endCursor);
		if (relative && raw.isEmpty()) {
			cir.setReturnValue(new WorldCoordinate(true, 0.0));
			return;
		}
		if (raw.isEmpty()) {
			reader.setCursor(tokenStart);
			throw WorldCoordinate.ERROR_EXPECTED_INT.createWithContext(reader);
		}

		SparseBigDecimal parsed;
		try {
			parsed = BigCoordParser.parseSparseExpression(raw);
		} catch (IllegalArgumentException ex) {
			reader.setCursor(numStart);
			throw cubicBigInt$coordinateParseError(reader, raw, ex, false);
		}

		// Match vanilla BlockPosArgument: absolute integer coordinates must evaluate to whole integers.
		if (!relative && !parsed.isInteger()) {
			reader.setCursor(numStart);
			throw WorldCoordinate.ERROR_EXPECTED_INT.createWithContext(reader);
		}
		cir.setReturnValue(BigWorldCoordinateAccess.create(relative, parsed));
	}

	@Unique
	private static CommandSyntaxException cubicBigInt$coordinateParseError(
		StringReader reader,
		String raw,
		IllegalArgumentException ex,
		boolean expectDouble
	) {
		String message = ex.getMessage();
		if (message != null
			&& !message.startsWith("Unknown coordinate constant")
			&& !raw.isEmpty()
			&& (Character.isDigit(raw.charAt(0)) || raw.charAt(0) == '-' || raw.charAt(0) == '+' || raw.charAt(0) == '(')) {
			return new SimpleCommandExceptionType(Component.literal(message)).createWithContext(reader);
		}
		return (expectDouble ? WorldCoordinate.ERROR_EXPECTED_DOUBLE : WorldCoordinate.ERROR_EXPECTED_INT)
			.createWithContext(reader);
	}
}
