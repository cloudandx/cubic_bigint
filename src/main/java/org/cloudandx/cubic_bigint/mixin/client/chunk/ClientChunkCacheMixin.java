package org.cloudandx.cubic_bigint.mixin.client.chunk;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.cloudandx.cubic_bigint.client.ClientCubeCache;
import org.cloudandx.cubic_bigint.light.ColumnPos;
import org.cloudandx.cubic_bigint.mc.BigChunkPosAccess;
import org.cloudandx.cubic_bigint.mc.CubicChunkAccess;
import org.cloudandx.cubic_bigint.mc.CubicClientChunkCacheAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tracks BigInteger chunk entries and notifies the renderer when synced extra vertical sections load.
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin implements CubicClientChunkCacheAccess {
	@Shadow
	public abstract void onSectionEmptinessChanged(int sectionX, int sectionY, int sectionZ, boolean empty);

	@Shadow
	public abstract void drop(ChunkPos pos);

	@Unique
	private final ClientCubeCache<BlockState, ResourceKey<Biome>> cubicBigInt$cubeCache = new ClientCubeCache<>();

	@Unique
	private final Map<ColumnPos, LevelChunk> cubicBigInt$bigChunks = new ConcurrentHashMap<>();

	@Override
	public ClientCubeCache<BlockState, ResourceKey<Biome>> cubicBigInt$cubeCache() {
		return this.cubicBigInt$cubeCache;
	}

	@Override
	public @Nullable LevelChunk cubicBigInt$getBigChunk(BigInteger chunkX, BigInteger chunkZ) {
		return this.cubicBigInt$bigChunks.get(new ColumnPos(chunkX, chunkZ));
	}

	@Override
	public void cubicBigInt$clearForOriginRebase() {
		List<LevelChunk> snapshot = new ArrayList<>(this.cubicBigInt$bigChunks.values());
		for (LevelChunk chunk : snapshot) {
			ChunkPos pos = chunk.getPos();
			Int2ObjectMap<LevelChunkSection> extra = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
			for (Int2ObjectMap.Entry<LevelChunkSection> entry : extra.int2ObjectEntrySet()) {
				int sectionY = chunk.getSectionYFromSectionIndex(entry.getIntKey());
				this.onSectionEmptinessChanged(pos.x(), sectionY, pos.z(), true);
			}
			this.drop(pos);
		}
		this.cubicBigInt$bigChunks.clear();
		this.cubicBigInt$cubeCache.clear();
	}

	@Inject(method = "replaceWithPacketData", at = @At("RETURN"))
	private void cubicBigInt$onPacketChunkLoaded(
		int chunkX,
		int chunkZ,
		ClientboundLevelChunkPacketData chunkData,
		CallbackInfoReturnable<@Nullable LevelChunk> cir
	) {
		LevelChunk chunk = cir.getReturnValue();
		if (chunk == null) {
			return;
		}
		BigChunkPosAccess posAccess = BigChunkPosAccess.of(chunk.getPos());
		this.cubicBigInt$bigChunks.put(new ColumnPos(posAccess.cubicBigInt$getBigX(), posAccess.cubicBigInt$getBigZ()), chunk);

		Int2ObjectMap<LevelChunkSection> extraSections = CubicChunkAccess.of(chunk).cubicBigInt$extraSectionsView();
		for (Int2ObjectMap.Entry<LevelChunkSection> entry : extraSections.int2ObjectEntrySet()) {
			LevelChunkSection section = entry.getValue();
			if (section != null) {
				int sectionY = chunk.getSectionYFromSectionIndex(entry.getIntKey());
				this.onSectionEmptinessChanged(chunkX, sectionY, chunkZ, section.hasOnlyAir());
			}
		}
	}

	@Inject(method = "drop", at = @At("TAIL"))
	private void cubicBigInt$onChunkDropped(ChunkPos pos, CallbackInfo ci) {
		BigChunkPosAccess posAccess = BigChunkPosAccess.of(pos);
		this.cubicBigInt$bigChunks.remove(new ColumnPos(posAccess.cubicBigInt$getBigX(), posAccess.cubicBigInt$getBigZ()));
	}
}
