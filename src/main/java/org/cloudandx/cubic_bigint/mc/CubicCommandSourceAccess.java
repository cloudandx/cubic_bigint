package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.commands.CommandSourceStack;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;

/** Duck interface for accessing SparseVec3 world positions on CommandSourceStack. */
public interface CubicCommandSourceAccess {
	@Nullable SparseVec3 cubicBigInt$getRawSparseWorldPos();

	void cubicBigInt$setSparseWorldPos(@Nullable SparseVec3 pos);

	SparseVec3 cubicBigInt$getSparseWorldPosition();

	static CubicCommandSourceAccess of(CommandSourceStack source) {
		Objects.requireNonNull(source, "source");
		return (CubicCommandSourceAccess) (Object) source;
	}

	static SparseVec3 getSparseWorldPosition(CommandSourceStack source) {
		Objects.requireNonNull(source, "source");
		if ((Object) source instanceof CubicCommandSourceAccess access) {
			return access.cubicBigInt$getSparseWorldPosition();
		}
		return BigOriginManager.getOrigin(source.getLevel()).toSparseWorldPos(source.getPosition());
	}
}
