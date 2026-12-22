package org.cloudandx.cubic_bigint.network;

import java.math.BigInteger;
import java.util.Objects;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.jspecify.annotations.NonNull;

/** Clientbound payload syncing a dimension's active BigOriginAnchor using SparseBigInt coordinates. */
public record SyncWorldOriginPayload(
	ResourceKey<Level> dimension,
	SparseBigInt originChunkX,
	SparseBigInt originChunkY,
	SparseBigInt originChunkZ
) implements CustomPacketPayload {
	public static final Type<SyncWorldOriginPayload> TYPE = new Type<>(CubicBigInt.id("sync_world_origin"));

	public static final StreamCodec<FriendlyByteBuf, SyncWorldOriginPayload> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public @NonNull SyncWorldOriginPayload decode(@NonNull FriendlyByteBuf buf) {
			Identifier dimId = buf.readIdentifier();
			ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimId);
			SparseBigInt cx = SparseBigInt.readFrom(buf);
			SparseBigInt cy = SparseBigInt.readFrom(buf);
			SparseBigInt cz = SparseBigInt.readFrom(buf);
			return new SyncWorldOriginPayload(dimension, cx, cy, cz);
		}

		@Override
		public void encode(@NonNull FriendlyByteBuf buf, @NonNull SyncWorldOriginPayload value) {
			buf.writeIdentifier(value.dimension.identifier());
			value.originChunkX.writeTo(buf);
			value.originChunkY.writeTo(buf);
			value.originChunkZ.writeTo(buf);
		}
	};

	public SyncWorldOriginPayload {
		Objects.requireNonNull(dimension, "dimension");
		Objects.requireNonNull(originChunkX, "originChunkX");
		Objects.requireNonNull(originChunkY, "originChunkY");
		Objects.requireNonNull(originChunkZ, "originChunkZ");
	}

	public SyncWorldOriginPayload(
		ResourceKey<Level> dimension,
		BigInteger originChunkX,
		BigInteger originChunkY,
		BigInteger originChunkZ
	) {
		this(
			dimension,
			SparseBigInt.of(originChunkX),
			SparseBigInt.of(originChunkY),
			SparseBigInt.of(originChunkZ)
		);
	}

	public static SyncWorldOriginPayload of(ResourceKey<Level> dimension, BigOriginAnchor origin) {
		return new SyncWorldOriginPayload(
			dimension,
			origin.sparseOriginChunkX(),
			origin.sparseOriginChunkY(),
			origin.sparseOriginChunkZ()
		);
	}

	public BigOriginAnchor toAnchor() {
		return BigOriginAnchor.ofSparseChunkOrigin(this.originChunkX, this.originChunkY, this.originChunkZ);
	}

	@Override
	public @NonNull Type<SyncWorldOriginPayload> type() {
		return TYPE;
	}
}
