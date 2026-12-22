package org.cloudandx.cubic_bigint.mc;

import java.util.Objects;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;
import org.jspecify.annotations.Nullable;

/** Duck interface for CubicWorldManager, origin rebase, and big-coordinate teleports on ServerLevel. */
public interface CubicServerLevelAccess {
	CubicWorldManager<BlockState, ResourceKey<Biome>> cubicBigInt$worldManager();

	BigOriginAnchor cubicBigInt$origin();

	BigOriginAnchor cubicBigInt$rebaseOriginIfNeeded(BigVec3 targetWorldPos, @Nullable ServerPlayer primaryPlayer);

	BigOriginAnchor cubicBigInt$rebaseOriginIfNeeded(SparseVec3 targetWorldPos, @Nullable ServerPlayer primaryPlayer);

	void cubicBigInt$teleportPlayerToBigPos(ServerPlayer player, BigVec3 targetWorldPos, float yRot, float xRot);

	void cubicBigInt$teleportPlayerToSparsePos(ServerPlayer player, SparseVec3 targetWorldPos, float yRot, float xRot);

	static CubicServerLevelAccess access(ServerLevel level) {
		Objects.requireNonNull(level, "level");
		return (CubicServerLevelAccess) level;
	}

	static CubicWorldManager<BlockState, ResourceKey<Biome>> of(ServerLevel level) {
		return access(level).cubicBigInt$worldManager();
	}
}
