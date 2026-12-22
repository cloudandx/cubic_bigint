package org.cloudandx.cubic_bigint.client;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.cloudandx.cubic_bigint.light.CubicLevelLightEngine;
import org.cloudandx.cubic_bigint.mc.CubicClientChunkCacheAccess;
import org.cloudandx.cubic_bigint.mc.CubicLevelLightAccess;
import org.cloudandx.cubic_bigint.network.SyncWorldOriginPayload;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.jspecify.annotations.Nullable;

/** Client entrypoint that applies world origin sync packets and clears stale client caches on rebase. */
@Environment(EnvType.CLIENT)
public final class CubicBigIntClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(SyncWorldOriginPayload.TYPE, (payload, context) -> {
			BigOriginAnchor nextOrigin = payload.toAnchor();
			Minecraft client = context.client();
			if (client.isSameThread()) {
				applyClientOrigin(client, payload.dimension(), nextOrigin);
			} else {
				client.execute(() -> applyClientOrigin(client, payload.dimension(), nextOrigin));
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> BigOriginManager.resetClientOrigin());
	}

	private static void applyClientOrigin(
		Minecraft client,
		ResourceKey<Level> dimension,
		BigOriginAnchor nextOrigin
	) {
		BigOriginAnchor previous = BigOriginManager.getClientOrigin(dimension);
		BigOriginManager.setClientOrigin(dimension, nextOrigin);

		ClientLevel level = client.level;
		if (level != null && level.dimension().equals(dimension)) {
			CubicLevelLightEngine light = CubicLevelLightAccess.of(level.getLightEngine());
			boolean skyOccluded = VerticalFramePolicy.isSkyOccludedAboveFrame(dimension, nextOrigin);
			if (!previous.equals(nextOrigin)) {
				clearNonPlayerEntities(level, client.player);
				client.particleEngine.clearParticles();
				CubicClientChunkCacheAccess.of(level.getChunkSource()).cubicBigInt$clearForOriginRebase();
				if (light != null) {
					light.clearAll();
					light.setSkyOccludedAboveFrame(skyOccluded);
				}
				client.levelRenderer.clearVisibleSections();
				client.levelExtractor.allChanged();
			} else if (light != null) {
				light.setSkyOccludedAboveFrame(skyOccluded);
			}
		}
	}

	private static void clearNonPlayerEntities(ClientLevel level, @Nullable LocalPlayer localPlayer) {
		if (localPlayer != null && localPlayer.isPassenger()) {
			localPlayer.stopRiding();
		}
		int localPlayerId = localPlayer != null ? localPlayer.getId() : Integer.MIN_VALUE;
		IntArrayList toRemove = new IntArrayList();
		for (Entity entity : level.entitiesForRendering()) {
			if (entity != null && entity.getId() != localPlayerId) {
				toRemove.add(entity.getId());
			}
		}
		for (int i = 0; i < toRemove.size(); i++) {
			level.removeEntity(toRemove.getInt(i), Entity.RemovalReason.DISCARDED);
		}
	}
}
