package org.cloudandx.cubic_bigint.mixin.chunk;

import java.io.IOException;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.mc.BigVec3iAccess;
import org.cloudandx.cubic_bigint.mc.CubicDistanceManagerAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerChunkCacheAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.CubicWorldManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks ServerChunkCache ticket scheduling, big-coord blockChanged guards, and dirty cube saves. */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin implements CubicServerChunkCacheAccess {
	@Shadow
	@Final
	private ServerLevel level;

	@Shadow
	@Final
	private DistanceManager distanceManager;

	@Shadow
	@Final
	private TicketStorage ticketStorage;

	@Shadow
	private void clearCache() {
		throw new AssertionError();
	}

	@Override
	public CubicWorldManager<BlockState, ResourceKey<Biome>> cubicBigInt$worldManager() {
		return CubicServerLevelAccess.of(this.level);
	}

	@Override
	public CubeData<BlockState, ResourceKey<Biome>> cubicBigInt$getOrLoadCube(CubePos pos) throws IOException {
		return this.cubicBigInt$worldManager().getOrLoadCube(pos);
	}

	@Override
	public void cubicBigInt$clearCache() {
		this.clearCache();
	}

	@Inject(method = "addTicket", at = @At("TAIL"))
	private void cubicBigInt$ensureLoadingHolderAfterAddTicket(Ticket ticket, ChunkPos pos, CallbackInfo ci) {
		if (ticket.getType().doesLoad()) {
			long key = pos.pack();
			int ticketLevel = this.ticketStorage.getTicketLevelAt(key, false);
			CubicDistanceManagerAccess.of(this.distanceManager).cubicBigInt$ensureLoadingHolderScheduled(key, ticketLevel);
		}
	}

	@Inject(method = "addTicketWithRadius", at = @At("TAIL"))
	private void cubicBigInt$ensureLoadingHolderAfterAddTicketWithRadius(
		TicketType type,
		ChunkPos pos,
		int radius,
		CallbackInfo ci
	) {
		if (type.doesLoad()) {
			long key = pos.pack();
			int ticketLevel = this.ticketStorage.getTicketLevelAt(key, false);
			CubicDistanceManagerAccess.of(this.distanceManager).cubicBigInt$ensureLoadingHolderScheduled(key, ticketLevel);
		}
	}

	@Inject(method = "blockChanged", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$guardBigBlockChanged(BlockPos pos, CallbackInfo ci) {
		if (BigVec3iAccess.of(pos).cubicBigInt$hasBigCoords()) {
			// Avoid wrapping big coords onto a 32-bit ChunkHolder.
			ci.cancel();
		}
	}

	@Inject(method = "save", at = @At("TAIL"))
	private void cubicBigInt$saveDirtyCubes(boolean flush, CallbackInfo ci) {
		CubicWorldManager<BlockState, ResourceKey<Biome>> world = CubicServerLevelAccess.of(this.level);
		if (world == null) {
			return;
		}
		try {
			world.saveDirtyCubes();
		} catch (IOException ex) {
			CubicBigInt.LOGGER.error("Failed to save dirty cubes during ServerChunkCache.save", ex);
		}
	}
}
