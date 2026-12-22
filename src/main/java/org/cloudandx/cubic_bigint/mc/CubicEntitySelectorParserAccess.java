package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.jspecify.annotations.Nullable;

/** Duck interface for accessing parsed SparseBigDecimal x/y/z filters on EntitySelectorParser. */
public interface CubicEntitySelectorParserAccess {
	@Nullable SparseBigDecimal cubicBigInt$getSparseX();

	@Nullable SparseBigDecimal cubicBigInt$getSparseY();

	@Nullable SparseBigDecimal cubicBigInt$getSparseZ();

	void cubicBigInt$setSparseX(SparseBigDecimal x);

	void cubicBigInt$setSparseY(SparseBigDecimal y);

	void cubicBigInt$setSparseZ(SparseBigDecimal z);

	static CubicEntitySelectorParserAccess of(EntitySelectorParser parser) {
		Objects.requireNonNull(parser, "parser");
		return (CubicEntitySelectorParserAccess) (Object) parser;
	}
}
