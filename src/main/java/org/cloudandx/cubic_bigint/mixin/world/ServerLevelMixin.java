package org.cloudandx.cubic_bigint.mixin.world;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.api.worldgen.CubicGeneratorContext;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenBridge;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenerator;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicChunkMapAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.mc.CubicEntityManagerAccess;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerChunkCacheAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.mc.CubicStructureCheckAccess;
import org.cloudandx.cubic_bigint.mc.VanillaBlockLightProperties;
import org.cloudandx.cubic_bigint.mc.VanillaCubeValueCodecs;
import org.cloudandx.cubic_bigint.mc.VanillaWorldGenBootstrap;
import org.cloudandx.cubic_bigint.network.CubicNetworking;
import org.cloudandx.cubic_bigint.storage.BigCubeStorage;
import org.cloudandx.cubic_bigint.storage.TypedCubeStorage;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.CubeViewDistance;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Attaches CubicWorldManager and BigOriginAnchor to ServerLevel and hooks tick, save, close, and origin rebasing. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin implements CubicServerLevelAccess {
	@Unique
	private static final int MAX_CUBE_LOADS_PER_TICK = 4;
	@Unique
	private static final int MAX_CUBE_UNLOADS_PER_TICK = 16;
	@Unique
	private static final int MAX_LIGHT_STEPS_PER_TICK = 2048;
	@Unique
	private static final CubeViewDistance LIVE_CUBE_TRACKING_DISTANCE = new CubeViewDistance(2, 2);

	@Shadow
	public abstract long getSeed();

	@Shadow
	public abstract List<ServerPlayer> players();

	@Shadow
	public abstract ServerChunkCache getChunkSource();

	@Shadow
	@Final
	private PersistentEntitySectionManager<Entity> entityManager;

	@Shadow
	@Final
	private StructureCheck structureCheck;

	@Unique
	private CubicWorldManager<BlockState, ResourceKey<Biome>> cubicBigInt$worldManager;

	@Unique
	private final Set<UUID> cubicBigInt$trackedPlayers = new HashSet<>();

	@Unique
	private BigOriginAnchor cubicBigInt$origin = BigOriginAnchor.ZERO;

	@Unique
	private Path cubicBigInt$originFile;

	@Unique
	private ResourceKey<Level> cubicBigInt$dimension;

	@Unique
	private boolean cubicBigInt$rebasing;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubicBigInt$onInit(
		MinecraftServer server,
		Executor dispatcher,
		LevelStorageSource.LevelStorageAccess levelStorageAccess,
		ServerLevelData serverLevelData,
		ResourceKey<Level> dimension,
		LevelStem levelStem,
		List<CustomSpawner> customSpawners,
		boolean tickTime,
		CallbackInfo ci
	) {
		this.cubicBigInt$dimension = dimension;
		Path storageDir = levelStorageAccess.getDimensionPath(dimension).resolve("cubic_bigint");
		this.cubicBigInt$originFile = storageDir.resolve("origin.dat");
		Identifier dimensionId = dimension.identifier();
		CubicWorldGenBridge<BlockState, ResourceKey<Biome>> bridge = VanillaWorldGenBootstrap.bootstrap();
		CubicGeneratorContext context = bridge.createContext(getSeed(), dimensionId);
		CubicWorldGenerator<BlockState, ResourceKey<Biome>> generator = bridge.createGenerator(context);

		try {
			this.cubicBigInt$origin = BigOriginAnchor.load(this.cubicBigInt$originFile);
			BigOriginManager.setServerOrigin(dimension, this.cubicBigInt$origin);
			CubicLevelLightEngine initLight = CubicLevelLightAccess.of(this.getChunkSource().getLightEngine());
			if (initLight != null) {
				initLight.setSkyOccludedAboveFrame(VerticalFramePolicy.isSkyOccludedAboveFrame(dimension, this.cubicBigInt$origin));
			}

			BigCubeStorage rawStorage = new BigCubeStorage(storageDir);
			TypedCubeStorage<BlockState, ResourceKey<Biome>> typedStorage = new TypedCubeStorage<>(
				rawStorage,
				VanillaCubeValueCodecs.createCubeCodec()
			);
			this.cubicBigInt$worldManager = new CubicWorldManager<>(
				typedStorage,
				generator,
				context,
				VanillaBlockLightProperties.INSTANCE,
				Blocks.AIR.defaultBlockState(),
				Biomes.PLAINS
			);
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to initialize CubicWorldManager for " + dimensionId, ex);
		}
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void cubicBigInt$onTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
		if (this.cubicBigInt$worldManager == null) {
			return;
		}
		List<ServerPlayer> currentPlayers = new ArrayList<>(this.players());
		Set<UUID> presentPlayers = new HashSet<>();
		for (ServerPlayer player : currentPlayers) {
			UUID playerId = player.getUUID();
			presentPlayers.add(playerId);
			boolean newlyEntered = this.cubicBigInt$trackedPlayers.add(playerId);
			if (newlyEntered && this.cubicBigInt$dimension != null) {
				CubicNetworking.sendOrigin(player, this.cubicBigInt$dimension, this.cubicBigInt$origin);
			}
			if (!this.cubicBigInt$rebasing
				&& this.cubicBigInt$origin.needsWalkRebase(player.getX(), player.getY(), player.getZ())) {
				SparseVec3 realPos = this.cubicBigInt$origin.toSparseWorldPos(player.position());
				this.cubicBigInt$teleportPlayerToSparsePos(player, realPos, player.getYRot(), player.getXRot());
			}
			SparseVec3 playerSparse = CubicEntityAccess.of(player).cubicBigInt$getSparsePosition();
			if (this.cubicBigInt$dimension != null) {
				ChunkDiagnosticTracker.recordPlayerSparsePosition(
					player.getPlainTextName(),
					this.cubicBigInt$dimension,
					playerSparse,
					player.getX(),
					player.getY(),
					player.getZ(),
					this.cubicBigInt$origin
				);
			}
			if (!this.cubicBigInt$origin.isSparseOnly() && playerSparse.fitsInBigVec3()) {
				CubePos anchor = playerSparse.toBigVec3().toCubePos();
				this.cubicBigInt$worldManager.updateAnchor(playerId, anchor, LIVE_CUBE_TRACKING_DISTANCE);
			}
		}

		this.cubicBigInt$trackedPlayers.removeIf(playerId -> {
			if (!presentPlayers.contains(playerId)) {
				this.cubicBigInt$worldManager.removeAnchor(playerId);
				return true;
			}
			return false;
		});

		try {
			this.cubicBigInt$worldManager.tick(
				MAX_CUBE_LOADS_PER_TICK,
				MAX_CUBE_UNLOADS_PER_TICK,
				MAX_LIGHT_STEPS_PER_TICK
			);
		} catch (IOException ex) {
			CubicBigInt.LOGGER.error("Failed while ticking CubicWorldManager", ex);
		}
	}

	@Inject(method = "save", at = @At("TAIL"))
	private void cubicBigInt$onSave(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
		if (skipSave || this.cubicBigInt$worldManager == null) {
			return;
		}
		try {
			this.cubicBigInt$worldManager.saveDirtyCubes();
			cubicBigInt$persistOrigin();
		} catch (IOException ex) {
			CubicBigInt.LOGGER.error("Failed to save dirty cubes", ex);
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void cubicBigInt$onClose(CallbackInfo ci) {
		if (this.cubicBigInt$dimension != null) {
			BigOriginManager.removeServerOrigin(this.cubicBigInt$dimension);
		}
		if (this.cubicBigInt$worldManager == null) {
			return;
		}
		try {
			cubicBigInt$persistOrigin();
			this.cubicBigInt$worldManager.close();
		} catch (IOException ex) {
			CubicBigInt.LOGGER.error("Failed to close CubicWorldManager", ex);
		}
	}

	@Override
	public CubicWorldManager<BlockState, ResourceKey<Biome>> cubicBigInt$worldManager() {
		return this.cubicBigInt$worldManager;
	}

	@Override
	public BigOriginAnchor cubicBigInt$origin() {
		return this.cubicBigInt$origin;
	}

	@Override
	public BigOriginAnchor cubicBigInt$rebaseOriginIfNeeded(
		BigVec3 targetWorldPos,
		@Nullable ServerPlayer primaryPlayer
	) {
		return this.cubicBigInt$rebaseOriginIfNeeded(SparseVec3.of(targetWorldPos), primaryPlayer);
	}

	@Override
	public BigOriginAnchor cubicBigInt$rebaseOriginIfNeeded(
		SparseVec3 targetWorldPos,
		@Nullable ServerPlayer primaryPlayer
	) {
		if (this.cubicBigInt$rebasing) {
			return this.cubicBigInt$origin;
		}
		if (!this.cubicBigInt$origin.shouldRebaseForSparseTarget(targetWorldPos)) {
			return this.cubicBigInt$origin;
		}
		BigOriginAnchor targetOrigin = BigOriginAnchor.forTargetSparseWorldPosition(targetWorldPos);
		if (targetOrigin.equals(this.cubicBigInt$origin)) {
			return this.cubicBigInt$origin;
		}

		this.cubicBigInt$rebasing = true;
		try {
			BigOriginAnchor oldOrigin = this.cubicBigInt$origin;
			List<ServerPlayer> levelPlayers = new ArrayList<>(this.players());
			Map<UUID, SparseVec3> playerWorldTargets = new HashMap<>();
			for (ServerPlayer p : levelPlayers) {
				if (p.isPassenger()) {
					p.stopRiding();
				}
				if (primaryPlayer != null && p.getUUID().equals(primaryPlayer.getUUID())) {
					playerWorldTargets.put(p.getUUID(), targetWorldPos);
				} else {
					playerWorldTargets.put(p.getUUID(), oldOrigin.toSparseWorldPos(p.position()));
				}
			}

			if (this.cubicBigInt$worldManager != null) {
				try {
					this.cubicBigInt$worldManager.flushAndEvictAllForOriginRebase();
				} catch (IOException ex) {
					CubicBigInt.LOGGER.error("Failed flushing and evicting cubes before origin rebase", ex);
				}
			}

			ServerChunkCache chunkSource = this.getChunkSource();
			CubicChunkMapAccess chunkMapAccess = CubicChunkMapAccess.of(chunkSource.chunkMap);
			chunkMapAccess.cubicBigInt$prepareOriginRebase();
			CubicEntityManagerAccess.of(this.entityManager).cubicBigInt$unloadForOriginRebase();
			chunkMapAccess.cubicBigInt$clearNonPlayerTrackedEntities(levelPlayers);
			CubicStructureCheckAccess.clearForOriginRebase(this.structureCheck);
			CubicServerChunkCacheAccess.of(chunkSource).cubicBigInt$clearCache();

			this.cubicBigInt$origin = targetOrigin;
			if (this.cubicBigInt$dimension != null) {
				BigOriginManager.setServerOrigin(this.cubicBigInt$dimension, targetOrigin);
			}
			CubicLevelLightEngine rebasedLight = CubicLevelLightAccess.of(chunkSource.getLightEngine());
			if (rebasedLight != null) {
				rebasedLight.setSkyOccludedAboveFrame(
					VerticalFramePolicy.isSkyOccludedAboveFrame(this.cubicBigInt$dimension, targetOrigin)
				);
			}
			try {
				cubicBigInt$persistOrigin();
			} catch (IOException ex) {
				CubicBigInt.LOGGER.error("Failed persisting rebased origin anchor", ex);
			}

			for (ServerPlayer p : levelPlayers) {
				if (this.cubicBigInt$dimension != null) {
					CubicNetworking.sendOrigin(p, this.cubicBigInt$dimension, targetOrigin);
				}
				SparseVec3 destWorld = playerWorldTargets.getOrDefault(p.getUUID(), targetWorldPos);
				CubicEntityAccess.of(p).cubicBigInt$setSparsePosition(destWorld);
			}

			chunkMapAccess.cubicBigInt$reattachPlayersAfterRebase(levelPlayers);

			for (ServerPlayer p : levelPlayers) {
				if (primaryPlayer == null || !p.getUUID().equals(primaryPlayer.getUUID())) {
					Vec3 local = targetOrigin.toLocalVec3(playerWorldTargets.getOrDefault(p.getUUID(), targetWorldPos));
					p.connection.teleport(local.x, local.y, local.z, p.getYRot(), p.getXRot());
					chunkSource.move(p);
				}
			}

			ChunkDiagnosticTracker.recordEvent(
				"REBASE dim=" + (this.cubicBigInt$dimension != null ? this.cubicBigInt$dimension.identifier() : "unknown")
					+ " from=" + oldOrigin.toCompactString()
					+ " to=" + targetOrigin.toCompactString()
					+ " target=" + targetWorldPos.toCompactString()
			);
			CubicBigInt.LOGGER.info(
				"Rebased {} floating origin from {} to {}",
				this.cubicBigInt$dimension != null ? this.cubicBigInt$dimension.identifier() : "unknown",
				oldOrigin.toCompactString(),
				targetOrigin.toCompactString()
			);
			return targetOrigin;
		} finally {
			this.cubicBigInt$rebasing = false;
		}
	}

	@Override
	public void cubicBigInt$teleportPlayerToBigPos(
		ServerPlayer player,
		BigVec3 targetWorldPos,
		float yRot,
		float xRot
	) {
		this.cubicBigInt$teleportPlayerToSparsePos(player, SparseVec3.of(targetWorldPos), yRot, xRot);
	}

	@Override
	public void cubicBigInt$teleportPlayerToSparsePos(
		ServerPlayer player,
		SparseVec3 targetWorldPos,
		float yRot,
		float xRot
	) {
		BigOriginAnchor activeOrigin = this.cubicBigInt$rebaseOriginIfNeeded(targetWorldPos, player);
		Vec3 localTarget = activeOrigin.toLocalVec3(targetWorldPos);
		CubicEntityAccess entityAccess = CubicEntityAccess.of(player);
		entityAccess.cubicBigInt$setSparsePosition(targetWorldPos);
		player.connection.teleport(localTarget.x, localTarget.y, localTarget.z, yRot, xRot);
		entityAccess.cubicBigInt$setSparsePosition(targetWorldPos);
		this.getChunkSource().move(player);
		if (this.cubicBigInt$worldManager != null && !activeOrigin.isSparseOnly() && targetWorldPos.fitsInBigVec3()) {
			this.cubicBigInt$worldManager.updateAnchor(
				player.getUUID(),
				targetWorldPos.toBigVec3().toCubePos(),
				LIVE_CUBE_TRACKING_DISTANCE
			);
		}
	}

	@Unique
	private void cubicBigInt$persistOrigin() throws IOException {
		if (this.cubicBigInt$originFile != null) {
			this.cubicBigInt$origin.save(this.cubicBigInt$originFile);
		}
	}
}
