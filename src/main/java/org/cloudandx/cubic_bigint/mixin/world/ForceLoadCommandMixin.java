package org.cloudandx.cubic_bigint.mixin.world;

import com.google.common.base.Joiner;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.ForceLoadCommand;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.cloudandx.cubic_bigint.command.BigCommandCoordinates;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Raises ForceLoadCommand coordinate limits and formats /forceload output with real chunk coordinates. */
@Mixin(ForceLoadCommand.class)
public abstract class ForceLoadCommandMixin {
	@Unique
	private static final int LOCAL_FRAME_LIMIT = 2_000_000_000;

	@Shadow
	@Final
	private static Dynamic2CommandExceptionType ERROR_TOO_MANY_CHUNKS;

	@Shadow
	@Final
	private static Dynamic2CommandExceptionType ERROR_NOT_TICKING;

	@Shadow
	@Final
	private static SimpleCommandExceptionType ERROR_ALL_ADDED;

	@Shadow
	@Final
	private static SimpleCommandExceptionType ERROR_NONE_REMOVED;

	@ModifyConstant(method = "changeForceLoad", constant = @Constant(intValue = -30000000))
	private static int cubicBigInt$unboundedMinForceLoad(int original) {
		return -LOCAL_FRAME_LIMIT;
	}

	@ModifyConstant(method = "changeForceLoad", constant = @Constant(intValue = 30000000))
	private static int cubicBigInt$unboundedMaxForceLoad(int original) {
		return LOCAL_FRAME_LIMIT;
	}

	@Inject(method = "queryForceLoad", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$queryRealForceLoad(
		CommandSourceStack source,
		ColumnPos pos,
		CallbackInfoReturnable<Integer> cir
	) throws CommandSyntaxException {
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		if (origin.isZero()) {
			return;
		}
		if (Math.abs(pos.x()) >= LOCAL_FRAME_LIMIT || Math.abs(pos.z()) >= LOCAL_FRAME_LIMIT) {
			throw BlockPosArgument.ERROR_OUT_OF_WORLD.create();
		}
		ChunkPos chunkPos = pos.toChunkPos();
		ResourceKey<Level> dimension = level.dimension();
		String realChunk = BigCommandCoordinates.formatRealChunkCoords(chunkPos, origin);
		if (level.getForceLoadedChunks().contains(chunkPos.pack())) {
			source.sendSuccess(
				() -> Component.translatable(
					"commands.forceload.query.success",
					realChunk,
					Component.translationArg(dimension.identifier())
				),
				false
			);
			cir.setReturnValue(1);
		} else {
			throw ERROR_NOT_TICKING.create(realChunk, dimension.identifier());
		}
	}

	@Inject(method = "listForceLoad", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$listRealForceLoad(
		CommandSourceStack source,
		CallbackInfoReturnable<Integer> cir
	) {
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		if (origin.isZero()) {
			return;
		}
		ResourceKey<Level> dimension = level.dimension();
		LongSet forcedChunks = level.getForceLoadedChunks();
		int chunkCount = forcedChunks.size();
		if (chunkCount > 0) {
			String chunkList = Joiner.on(", ").join(
				forcedChunks.longStream()
					.sorted()
					.mapToObj(ChunkPos::unpack)
					.map(cp -> BigCommandCoordinates.formatRealChunkCoords(cp, origin))
					.iterator()
			);
			if (chunkCount == 1) {
				source.sendSuccess(
					() -> Component.translatable(
						"commands.forceload.list.single",
						Component.translationArg(dimension.identifier()),
						chunkList
					),
					false
				);
			} else {
				source.sendSuccess(
					() -> Component.translatable(
						"commands.forceload.list.multiple",
						chunkCount,
						Component.translationArg(dimension.identifier()),
						chunkList
					),
					false
				);
			}
		} else {
			source.sendFailure(
				Component.translatable("commands.forceload.added.none", Component.translationArg(dimension.identifier()))
			);
		}
		cir.setReturnValue(chunkCount);
	}

	@Inject(method = "changeForceLoad", at = @At("HEAD"), cancellable = true)
	private static void cubicBigInt$changeRealForceLoad(
		CommandSourceStack source,
		ColumnPos from,
		ColumnPos to,
		boolean add,
		CallbackInfoReturnable<Integer> cir
	) throws CommandSyntaxException {
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		if (origin.isZero()) {
			return;
		}
		int minX = Math.min(from.x(), to.x());
		int minZ = Math.min(from.z(), to.z());
		int maxX = Math.max(from.x(), to.x());
		int maxZ = Math.max(from.z(), to.z());
		if (minX < -LOCAL_FRAME_LIMIT || minZ < -LOCAL_FRAME_LIMIT || maxX >= LOCAL_FRAME_LIMIT || maxZ >= LOCAL_FRAME_LIMIT) {
			throw BlockPosArgument.ERROR_OUT_OF_WORLD.create();
		}

		int minChunkX = SectionPos.blockToSectionCoord(minX);
		int minChunkZ = SectionPos.blockToSectionCoord(minZ);
		int maxChunkX = SectionPos.blockToSectionCoord(maxX);
		int maxChunkZ = SectionPos.blockToSectionCoord(maxZ);
		long chunkCount = (maxChunkX - minChunkX + 1L) * (maxChunkZ - minChunkZ + 1L);
		if (chunkCount > 256L) {
			throw ERROR_TOO_MANY_CHUNKS.create(256, chunkCount);
		}

		ResourceKey<Level> dimension = level.dimension();
		int changedCount = 0;
		ChunkPos singleChanged = null;
		for (int x = minChunkX; x <= maxChunkX; x++) {
			for (int z = minChunkZ; z <= maxChunkZ; z++) {
				if (level.setChunkForced(x, z, add)) {
					changedCount++;
					if (singleChanged == null) {
						singleChanged = new ChunkPos(x, z);
					}
				}
			}
		}

		if (changedCount == 0) {
			throw (add ? ERROR_ALL_ADDED : ERROR_NONE_REMOVED).create();
		}
		String verb = add ? "added" : "removed";
		if (changedCount == 1 && singleChanged != null) {
			String realChunk = BigCommandCoordinates.formatRealChunkCoords(singleChanged, origin);
			source.sendSuccess(
				() -> Component.translatable(
					"commands.forceload." + verb + ".single",
					realChunk,
					Component.translationArg(dimension.identifier())
				),
				true
			);
		} else {
			int totalChanged = changedCount;
			String realMin = BigCommandCoordinates.formatRealChunkCoords(new ChunkPos(minChunkX, minChunkZ), origin);
			String realMax = BigCommandCoordinates.formatRealChunkCoords(new ChunkPos(maxChunkX, maxChunkZ), origin);
			source.sendSuccess(
				() -> Component.translatable(
					"commands.forceload." + verb + ".multiple",
					totalChanged,
					Component.translationArg(dimension.identifier()),
					realMin,
					realMax
				),
				true
			);
		}
		cir.setReturnValue(changedCount);
	}
}
