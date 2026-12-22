package org.cloudandx.cubic_bigint.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.mc.CubicServerLevelAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;

/** Registers Cubic BigInt network payloads and syncs the world origin on player join. */
public final class CubicNetworking {
	private static volatile boolean registered;

	private CubicNetworking() {
	}

	public static void registerCommon() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.clientboundPlay().register(
			SyncWorldOriginPayload.TYPE,
			SyncWorldOriginPayload.STREAM_CODEC
		);

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;
			ServerLevel level = player.level();
			BigOriginAnchor origin = BigOriginManager.getServerOrigin(level.dimension());
			BigVec3 savedBig = CubicEntityAccess.of(player).cubicBigInt$getBigPosition();
			if (!origin.isWorldPosWithinSafeLocal(savedBig)) {
				CubicServerLevelAccess.access(level).cubicBigInt$teleportPlayerToBigPos(
					player,
					savedBig,
					player.getYRot(),
					player.getXRot()
				);
			} else {
				sendOrigin(player, level.dimension(), origin);
			}
		});
	}

	public static void sendOrigin(ServerPlayer player, ResourceKey<Level> dimension, BigOriginAnchor origin) {
		if (ServerPlayNetworking.canSend(player, SyncWorldOriginPayload.TYPE)) {
			ServerPlayNetworking.send(player, SyncWorldOriginPayload.of(dimension, origin));
		}
	}
}
