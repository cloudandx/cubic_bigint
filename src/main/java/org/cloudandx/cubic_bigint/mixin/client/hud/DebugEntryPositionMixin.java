package org.cloudandx.cubic_bigint.mixin.client.hud;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugEntryPosition;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.cloudandx.cubic_bigint.client.DebugHudFormatter;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Displays rebased world coordinates, region paths, and cubic light entries in the F3 debug HUD. */
@Mixin(DebugEntryPosition.class)
public abstract class DebugEntryPositionMixin {
	@Inject(method = "display", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$displayRealRebasedPosition(
		DebugScreenDisplayer displayer,
		@Nullable Level serverOrClientLevel,
		@Nullable LevelChunk clientChunk,
		@Nullable LevelChunk serverChunk,
		CallbackInfo ci
	) {
		Minecraft minecraft = Minecraft.getInstance();
		Entity entity = minecraft.getCameraEntity();
		if (entity == null || minecraft.level == null) {
			return;
		}
		Level lightLevel = serverOrClientLevel != null ? serverOrClientLevel : minecraft.level;
		BigOriginAnchor origin = BigOriginManager.getOrigin(lightLevel);
		if (origin.isZero()) {
			return;
		}

		SparseVec3 sparsePos = origin.toSparseWorldPos(entity.position());
		SparseBigInt bx = sparsePos.floorX();
		SparseBigInt by = sparsePos.floorY();
		SparseBigInt bz = sparsePos.floorZ();
		SparseBigInt cx = sparsePos.cubeX();
		SparseBigInt cy = sparsePos.cubeY();
		SparseBigInt cz = sparsePos.cubeZ();
		SparseBigInt realRegionX = cx.shiftRight(5);
		SparseBigInt realRegionY = origin.sparseOriginRegionY();
		SparseBigInt realRegionZ = cz.shiftRight(5);
		int regionLocalX = (int) (cx.longValue() & 31L);
		int regionLocalZ = (int) (cz.longValue() & 31L);
		String regionPrefix = realRegionY.isZero()
			? " in r."
			: " in y." + DebugHudFormatter.formatSparseInteger(realRegionY, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS) + "/r.";

		Direction direction = entity.getDirection();
		String faceString = switch (direction) {
			case NORTH -> "Towards negative Z";
			case SOUTH -> "Towards positive Z";
			case WEST -> "Towards negative X";
			case EAST -> "Towards positive X";
			default -> "Invalid";
		};
		LongSet forcedChunks = serverOrClientLevel instanceof ServerLevel serverLevel
			? serverLevel.getForceLoadedChunks()
			: LongSets.EMPTY_SET;

		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"XYZ",
			fact -> fact.value(cubicBigInt$formatAxisDecimal(sparsePos.x(), 3))
				.text(" / ")
				.value(cubicBigInt$formatAxisDecimal(sparsePos.y(), 5))
				.text(" / ")
				.value(cubicBigInt$formatAxisDecimal(sparsePos.z(), 3))
		);
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"Block",
			fact -> fact.value(DebugHudFormatter.formatSparseInteger(bx, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(" ")
				.value(DebugHudFormatter.formatSparseInteger(by, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(" ")
				.value(DebugHudFormatter.formatSparseInteger(bz, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
		);
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"Chunk",
			fact -> fact.value(DebugHudFormatter.formatSparseInteger(cx, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(" ")
				.value(DebugHudFormatter.formatSparseInteger(cy, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(" ")
				.value(DebugHudFormatter.formatSparseInteger(cz, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(" [")
				.value(regionLocalX)
				.text(" ")
				.value(regionLocalZ)
				.text(regionPrefix)
				.value(DebugHudFormatter.formatSparseInteger(realRegionX, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(".")
				.value(DebugHudFormatter.formatSparseInteger(realRegionZ, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS))
				.text(".mca]")
		);
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"Facing",
			fact -> fact.value(direction.toString())
				.text(" (")
				.value(faceString)
				.text(") (")
				.formattedValue("%.1f", Mth.wrapDegrees(entity.getYRot()))
				.text(" / ")
				.formattedValue("%.1f", Mth.wrapDegrees(entity.getXRot()))
				.text(")")
		);
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"Dimension",
			fact -> fact.value(minecraft.level.dimension().identifier().toString())
		);
		if (!forcedChunks.isEmpty()) {
			displayer.addFactToGroup(DebugGroups.POSITION, "Forced Chunks", fact -> fact.value(forcedChunks.size()));
		}

		cubicBigInt$appendCubicFacts(displayer, serverOrClientLevel, lightLevel, entity, origin, sparsePos);
		ci.cancel();
	}

	@Inject(method = "display", at = @At("TAIL"))
	private void cubicBigInt$appendBigPositionFacts(
		DebugScreenDisplayer displayer,
		@Nullable Level serverOrClientLevel,
		@Nullable LevelChunk clientChunk,
		@Nullable LevelChunk serverChunk,
		CallbackInfo ci
	) {
		Minecraft minecraft = Minecraft.getInstance();
		Entity cameraEntity = minecraft.getCameraEntity();
		if (cameraEntity == null) {
			return;
		}
		Level lightLevel = serverOrClientLevel != null ? serverOrClientLevel : minecraft.level;
		BigOriginAnchor origin = BigOriginManager.getOrigin(lightLevel);
		SparseVec3 sparsePos = CubicEntityAccess.of(cameraEntity).cubicBigInt$getSparsePosition();
		cubicBigInt$appendCubicFacts(displayer, serverOrClientLevel, lightLevel, cameraEntity, origin, sparsePos);
	}

	@Unique
	private static void cubicBigInt$appendCubicFacts(
		DebugScreenDisplayer displayer,
		@Nullable Level serverOrClientLevel,
		@Nullable Level lightLevel,
		Entity cameraEntity,
		BigOriginAnchor origin,
		SparseVec3 sparsePos
	) {
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"BigXYZ",
			fact -> fact.value(DebugHudFormatter.formatSparseXYZ(sparsePos))
		);
		displayer.addFactToGroup(
			DebugGroups.POSITION,
			"Cube",
			fact -> fact.value(DebugHudFormatter.formatSparseCubeLine(sparsePos))
		);
		if (!origin.isZero()) {
			String compactOrigin = "OriginChunk["
				+ DebugHudFormatter.formatSparseInteger(origin.sparseOriginChunkX(), DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS) + ", "
				+ DebugHudFormatter.formatSparseInteger(origin.sparseOriginChunkY(), DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS) + ", "
				+ DebugHudFormatter.formatSparseInteger(origin.sparseOriginChunkZ(), DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS) + "]";
			String frameInfo = String.format(
				Locale.ROOT,
				"%s (local %.1f / %.1f / %.1f)",
				compactOrigin,
				cameraEntity.getX(),
				cameraEntity.getY(),
				cameraEntity.getZ()
			);
			displayer.addFactToGroup(
				DebugGroups.POSITION,
				"Origin Frame",
				fact -> fact.value(frameInfo)
			);
		}

		if (lightLevel != null) {
			CubicLevelLightEngine liveLight = CubicLevelLightAccess.of(lightLevel.getLightEngine());
			if (liveLight != null) {
				BlockPos localPos = cameraEntity.blockPosition();
				int sky = liveLight.getSkyLight(localPos);
				int block = liveLight.getBlockLight(localPos);
				int combined = Math.max(sky, block);
				OptionalInt topOpt = liveLight.getHighestOccluderY(localPos.getX(), localPos.getZ());
				Optional<SparseBigInt> occluder = topOpt.isPresent()
					? Optional.of(origin.sparseOriginBlockY().add(topOpt.getAsInt()))
					: Optional.empty();
				displayer.addFactToGroup(
					DebugGroups.POSITION,
					"Cubic Light",
					fact -> fact.value(
						DebugHudFormatter.formatSparseLightLine(
							combined,
							sky,
							block,
							occluder,
							liveLight.isSkyOccludedAboveFrame()
						)
					)
				);
				return;
			}
		}

		if (serverOrClientLevel instanceof ServerLevel serverLevel
			&& !origin.isSparseOnly()
			&& sparsePos.fitsInBigVec3()) {
			BigBlockPos blockPos = sparsePos.toBigVec3().toBlockPos();
			CubicWorldManager<BlockState, ResourceKey<Biome>> world = CubicServerLevelAccess.of(serverLevel);
			int sky = world.getSkyLight(blockPos);
			int block = world.getBlockLight(blockPos);
			int combined = Math.max(sky, block);
			Optional<BigInteger> occluder = world.lightEngine().opacityIndex().effectiveHighestOccluderY(blockPos.x(), blockPos.z());
			displayer.addFactToGroup(
				DebugGroups.POSITION,
				"Cubic Light",
				fact -> fact.value(DebugHudFormatter.formatLightLine(combined, sky, block, occluder))
			);
		}
	}

	@Unique
	private static String cubicBigInt$formatAxisDecimal(SparseBigDecimal value, int scale) {
		if (value.floor().abs().bitLength() > 79L) {
			return value.toCompactString(DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS);
		}
		BigDecimal dense = value.toBigDecimal();
		BigDecimal stripped = dense.stripTrailingZeros();
		int intDigits = stripped.signum() == 0 ? 1 : Math.max(1, stripped.precision() - stripped.scale());
		if (intDigits > DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS) {
			return DebugHudFormatter.formatDecimal(dense, scale, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS);
		}
		return dense.setScale(scale, RoundingMode.HALF_UP).toPlainString();
	}
}
