package org.cloudandx.cubic_bigint.command;

import java.math.BigInteger;
import java.util.Optional;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.CubeViewDistance;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;
import org.cloudandx.cubic_bigint.worldgen.CustomCubicChunkGenerator;
import org.cloudandx.cubic_bigint.worldgen.FlatCubicChunkGenerator;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;

/** Registers the /bigtp, /bigpos, /biglight, /cubicinfo, and /cubicworldgen commands. */
public final class CubicCommands {
	private static final PermissionCheck GAMEMASTER_CHECK = new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);

	private CubicCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			registerCommands(dispatcher)
		);
	}

	private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("bigtp")
			.requires(Commands.hasPermission(GAMEMASTER_CHECK))
			.then(Commands.argument("location", Vec3Argument.vec3(false))
				.executes(ctx -> executeBigTp(
					ctx,
					ctx.getSource().getEntityOrException(),
					Vec3Argument.getCoordinates(ctx, "location")
				)))
			.then(Commands.argument("target", EntityArgument.entity())
				.then(Commands.argument("location", Vec3Argument.vec3(false))
					.executes(ctx -> executeBigTp(
						ctx,
						EntityArgument.getEntity(ctx, "target"),
						Vec3Argument.getCoordinates(ctx, "location")
					))))
		);

		dispatcher.register(Commands.literal("bigpos")
			.executes(ctx -> executeBigPos(ctx, ctx.getSource().getEntityOrException()))
			.then(Commands.argument("target", EntityArgument.entity())
				.executes(ctx -> executeBigPos(ctx, EntityArgument.getEntity(ctx, "target"))))
		);

		dispatcher.register(Commands.literal("biglight")
			.executes(ctx -> executeBigLightAtEntity(ctx))
			.then(Commands.argument("pos", BlockPosArgument.blockPos())
				.executes(ctx -> executeBigLightAtCoords(ctx, Vec3Argument.getCoordinates(ctx, "pos"))))
		);

		dispatcher.register(Commands.literal("cubicinfo")
			.executes(CubicCommands::executeCubicInfo)
		);

		var farLandsNode = Commands.literal("farlands").requires(Commands.hasPermission(GAMEMASTER_CHECK));
		for (FarLandsMode mode : FarLandsMode.values()) {
			if (!mode.isNoisePortReady()) {
				continue;
			}
			farLandsNode.then(Commands.literal(mode.name().toLowerCase(java.util.Locale.ROOT))
				.executes(ctx -> executeSetFarLandsMode(ctx, mode)));
		}
		var genModeNode = Commands.literal("mode").requires(Commands.hasPermission(GAMEMASTER_CHECK));
		for (GeneratorMode mode : GeneratorMode.values()) {
			genModeNode.then(Commands.literal(mode.name().toLowerCase(java.util.Locale.ROOT))
				.executes(ctx -> executeSetGeneratorMode(ctx, mode)));
		}
		dispatcher.register(Commands.literal("cubicworldgen")
			.executes(CubicCommands::executeWorldGenInfo)
			.then(Commands.literal("info").executes(CubicCommands::executeWorldGenInfo))
			.then(farLandsNode)
			.then(genModeNode)
		);
	}

	private static int executeBigTp(
		CommandContext<CommandSourceStack> ctx,
		Entity target,
		Coordinates coordinates
	) {
		CubicEntityAccess entityAccess = CubicEntityAccess.of(target);
		SparseVec3 anchor = entityAccess.cubicBigInt$getSparsePosition();
		SparseVec3 destination = resolveSparseVec3(coordinates, ctx.getSource(), anchor);

		ServerLevel level = ctx.getSource().getLevel();
		if (target instanceof ServerPlayer serverPlayer) {
			CubicServerLevelAccess.access(level).cubicBigInt$teleportPlayerToSparsePos(
				serverPlayer,
				destination,
				serverPlayer.getYRot(),
				serverPlayer.getXRot()
			);
		} else {
			BigOriginAnchor activeOrigin = CubicServerLevelAccess.access(level).cubicBigInt$rebaseOriginIfNeeded(destination, null);
			var local = activeOrigin.toLocalVec3(destination);
			entityAccess.cubicBigInt$setSparsePosition(destination);
			target.snapTo(local.x, local.y, local.z, target.getYRot(), target.getXRot());
			entityAccess.cubicBigInt$setSparsePosition(destination);
			if (destination.fitsInBigVec3()) {
				BigVec3 denseDest = destination.toBigVec3();
				CubicWorldManager<BlockState, ResourceKey<Biome>> world = CubicServerLevelAccess.of(level);
				world.updateAnchor(target.getUUID(), denseDest.toCubePos(), CubeViewDistance.DEFAULT);
			}
		}

		ctx.getSource().sendSuccess(
			() -> Component.literal("Teleported " + target.getName().getString() + " to " + destination.toCompactString()),
			true
		);
		return 1;
	}

	private static SparseVec3 resolveSparseVec3(
		Coordinates coordinates,
		CommandSourceStack source,
		SparseVec3 relativeAnchor
	) {
		if (coordinates instanceof WorldCoordinates wc) {
			SparseBigDecimal sx = wc.x().isRelative()
				? relativeAnchor.x().add(BigWorldCoordinateAccess.getSparseValue(wc.x()))
				: BigWorldCoordinateAccess.getSparseValue(wc.x());
			SparseBigDecimal sy = wc.y().isRelative()
				? relativeAnchor.y().add(BigWorldCoordinateAccess.getSparseValue(wc.y()))
				: BigWorldCoordinateAccess.getSparseValue(wc.y());
			SparseBigDecimal sz = wc.z().isRelative()
				? relativeAnchor.z().add(BigWorldCoordinateAccess.getSparseValue(wc.z()))
				: BigWorldCoordinateAccess.getSparseValue(wc.z());
			return new SparseVec3(sx, sy, sz);
		}
		BigOriginAnchor origin = BigOriginManager.getOrigin(source.getLevel());
		return origin.toSparseWorldPos(coordinates.getPosition(source));
	}

	private static int executeBigPos(CommandContext<CommandSourceStack> ctx, Entity target) {
		SparseVec3 pos = CubicEntityAccess.of(target).cubicBigInt$getSparsePosition();
		SparseBigInt bx = pos.floorX();
		SparseBigInt by = pos.floorY();
		SparseBigInt bz = pos.floorZ();
		SparseBigInt cx = pos.cubeX();
		SparseBigInt cy = pos.cubeY();
		SparseBigInt cz = pos.cubeZ();
		int lx = (int) (bx.longValue() & 15L);
		int ly = (int) (by.longValue() & 15L);
		int lz = (int) (bz.longValue() & 15L);

		ctx.getSource().sendSuccess(
			() -> Component.literal(
				"Position: " + pos.toCompactString()
					+ " | Block: [" + bx.toCompactString() + ", " + by.toCompactString() + ", " + bz.toCompactString() + "]"
					+ " | Cube: [" + cx.toCompactString() + ", " + cy.toCompactString() + ", " + cz.toCompactString() + "]"
					+ " [local " + lx + ", " + ly + ", " + lz + "]"
			),
			false
		);
		return 1;
	}

	private static int executeBigLightAtEntity(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		Entity entity = ctx.getSource().getEntityOrException();
		SparseVec3 pos = CubicEntityAccess.of(entity).cubicBigInt$getSparsePosition();
		return reportSparseLight(ctx.getSource(), pos);
	}

	private static int executeBigLightAtCoords(CommandContext<CommandSourceStack> ctx, Coordinates coordinates) {
		Entity entity = ctx.getSource().getEntity();
		SparseVec3 anchor = entity != null
			? CubicEntityAccess.of(entity).cubicBigInt$getSparsePosition()
			: BigOriginManager.getOrigin(ctx.getSource().getLevel()).toSparseWorldPos(ctx.getSource().getPosition());
		SparseVec3 pos = resolveSparseVec3(coordinates, ctx.getSource(), anchor);
		return reportSparseLight(ctx.getSource(), pos);
	}

	private static int reportSparseLight(CommandSourceStack source, SparseVec3 sparsePos) {
		if (sparsePos.fitsInBigVec3() && !BigOriginManager.getOrigin(source.getLevel()).isSparseOnly()) {
			return reportLight(source, sparsePos.toBigVec3().toBlockPos());
		}
		ServerLevel level = source.getLevel();
		BigOriginAnchor origin = BigOriginManager.getOrigin(level);
		var local = origin.toLocalVec3(sparsePos);
		BlockPos localBlock = BlockPos.containing(local.x, local.y, local.z);
		int sky = level.getBrightness(LightLayer.SKY, localBlock);
		int block = level.getBrightness(LightLayer.BLOCK, localBlock);
		int combined = Math.max(sky, block);
		String posStr = "[" + sparsePos.floorX().toCompactString()
			+ ", " + sparsePos.floorY().toCompactString()
			+ ", " + sparsePos.floorZ().toCompactString() + "]";

		source.sendSuccess(
			() -> Component.literal(
				"Light at " + posStr
					+ " -> combined=" + combined
					+ " (sky=" + sky + ", block=" + block + ")"
			),
			false
		);
		return combined;
	}

	private static int reportLight(CommandSourceStack source, BigBlockPos pos) {
		CubicWorldManager<BlockState, ResourceKey<Biome>> world = CubicServerLevelAccess.of(source.getLevel());
		int sky = world.getSkyLight(pos);
		int block = world.getBlockLight(pos);
		int combined = Math.max(sky, block);
		Optional<BigInteger> occluder = world.lightEngine().opacityIndex().effectiveHighestOccluderY(pos.x(), pos.z());
		String occluderText = occluder.map(BigInteger::toString).orElse("none (open void)");

		source.sendSuccess(
			() -> Component.literal(
				"Light at " + pos
					+ " -> combined=" + combined
					+ " (sky=" + sky + ", block=" + block + ")"
					+ " | skyOccluderY=" + occluderText
			),
			false
		);
		return combined;
	}

	private static int executeCubicInfo(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getLevel();
		CubicServerLevelAccess levelAccess = CubicServerLevelAccess.access(level);
		CubicWorldManager<BlockState, ResourceKey<Biome>> world = levelAccess.cubicBigInt$worldManager();
		NoiseControlConfig noise = world.generatorContext().noiseConfig();

		ctx.getSource().sendSuccess(
			() -> Component.literal(
				"Cubic BigInt [" + world.generatorContext().dimensionId() + "]"
					+ " | origin=" + levelAccess.cubicBigInt$origin().toCompactString()
					+ " | generator=" + world.generator().id()
					+ " | farLands=" + noise.allowFarLands()
					+ " | loadedCubes=" + world.loadedCubeCount()
					+ " (pending +" + world.pendingLoadCount() + "/-" + world.pendingUnloadCount() + ")"
					+ " | trackedSkyColumns=" + world.lightEngine().opacityIndex().trackedColumnCount()
			),
			false
		);
		return 1;
	}

	private static int executeWorldGenInfo(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getLevel();
		var generator = level.getChunkSource().getGenerator();
		if (generator instanceof CustomCubicChunkGenerator custom) {
			CustomCubicSettings s = custom.settings();
			ctx.getSource().sendSuccess(
				() -> Component.literal(
					"Custom Cubic | mode=" + s.generatorMode.displayName()
						+ " | farLands=" + s.farLandsMode.displayName()
						+ " | waterLevel=" + s.waterLevel
						+ " | ores=" + s.ores.size()
						+ " | lakes=" + s.lakes.size()
						+ " | aquifers=" + s.noiseRouter.aquifers()
				),
				false
			);
			return 1;
		}
		if (generator instanceof FlatCubicChunkGenerator flat) {
			ctx.getSource().sendSuccess(
				() -> Component.literal(
					"Flat Cubic | biome=" + flat.settings().biome
						+ " | layers=" + flat.settings().layers.size()
						+ " | structures=" + flat.settings().generateStructures
				),
				false
			);
			return 1;
		}
		ctx.getSource().sendSuccess(
			() -> Component.literal("Active dimension uses vanilla chunk generator (untouched by Cubic WorldGen)."),
			false
		);
		return 1;
	}

	private static int executeSetFarLandsMode(CommandContext<CommandSourceStack> ctx, FarLandsMode mode) {
		ServerLevel level = ctx.getSource().getLevel();
		var generator = level.getChunkSource().getGenerator();
		if (!(generator instanceof CustomCubicChunkGenerator custom)) {
			ctx.getSource().sendFailure(Component.literal("FarLands mode applies only to Custom Cubic dimensions."));
			return 0;
		}
		custom.settings().selectFarLandsEra(mode);
		BigOriginManager.setServerFarLandsMode(level.dimension(), mode);
		ctx.getSource().sendSuccess(
			() -> Component.literal("Custom Cubic FarLands mode set to: " + mode.displayName()),
			true
		);
		return 1;
	}

	private static int executeSetGeneratorMode(CommandContext<CommandSourceStack> ctx, GeneratorMode mode) {
		ServerLevel level = ctx.getSource().getLevel();
		var generator = level.getChunkSource().getGenerator();
		if (!(generator instanceof CustomCubicChunkGenerator custom)) {
			ctx.getSource().sendFailure(Component.literal("Generator mode applies only to Custom Cubic dimensions."));
			return 0;
		}
		custom.settings().generatorMode = mode;
		ctx.getSource().sendSuccess(
			() -> Component.literal("Custom Cubic generator mode set to: " + mode.displayName()),
			true
		);
		return 1;
	}
}
