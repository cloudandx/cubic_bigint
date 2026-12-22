package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.commands.arguments.selector.EntitySelector;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.jspecify.annotations.Nullable;

/** Duck interface for setting SparseBigDecimal coordinate filters on EntitySelector. */
public interface CubicEntitySelectorAccess {
	void cubicBigInt$setSparseCoords(
		@Nullable SparseBigDecimal x,
		@Nullable SparseBigDecimal y,
		@Nullable SparseBigDecimal z
	);

	static CubicEntitySelectorAccess of(EntitySelector selector) {
		Objects.requireNonNull(selector, "selector");
		return (CubicEntitySelectorAccess) (Object) selector;
	}
}
