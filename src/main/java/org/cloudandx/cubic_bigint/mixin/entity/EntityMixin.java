package org.cloudandx.cubic_bigint.mixin.entity;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

import com.mojang.serialization.Codec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.coord.BigAABB;
import org.cloudandx.cubic_bigint.coord.BigCoordCodecs;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.CubicEntityAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks SparseVec3/BigVec3 world coordinates on Entity, disables void kill and clamping, and saves big positions. */
@Mixin(Entity.class)
public abstract class EntityMixin implements CubicEntityAccess {
	@Unique
	private static final String BIG_POS_KEY = "cubic_bigint_pos";

	@Unique
	private static final String SPARSE_POS_KEY = "cubic_bigint_sparse_pos";

	@Unique
	private static final BigDecimal VANILLA_SHADOW_LIMIT = new BigDecimal("1000000000000");

	@Shadow
	public abstract Vec3 position();

	@Shadow
	public abstract AABB getBoundingBox();

	@Shadow
	public abstract void setBoundingBox(AABB bb);

	@Shadow
	protected abstract AABB makeBoundingBox();

	@Shadow
	public abstract void setPosRaw(double x, double y, double z);

	@Shadow
	public abstract Level level();

	@Unique
	private @Nullable BigVec3 cubicBigInt$bigPosition;

	@Unique
	private @Nullable BigVec3 cubicBigInt$prevBigPosition;

	@Unique
	private @Nullable SparseVec3 cubicBigInt$sparsePosition;

	@Unique
	private Vec3 cubicBigInt$lastVanillaPosition = Vec3.ZERO;

	@Unique
	private @Nullable BigOriginAnchor cubicBigInt$lastOrigin;

	@Unique
	private boolean cubicBigInt$internalSync;

	@Inject(method = "setPosRaw", at = @At("TAIL"))
	private void cubicBigInt$onSetPosRaw(double x, double y, double z, CallbackInfo ci) {
		if (this.cubicBigInt$internalSync) {
			return;
		}
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
			return;
		}

		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level());
		Vec3 currentVanilla = new Vec3(x, y, z);

		if (origin.isSparseOnly()) {
			if (this.cubicBigInt$sparsePosition == null || !origin.equals(this.cubicBigInt$lastOrigin)) {
				this.cubicBigInt$sparsePosition = origin.toSparseWorldPos(x, y, z);
				this.cubicBigInt$bigPosition = null;
				this.cubicBigInt$lastVanillaPosition = currentVanilla;
				this.cubicBigInt$lastOrigin = origin;
				return;
			}
			double dx = x - this.cubicBigInt$lastVanillaPosition.x;
			double dy = y - this.cubicBigInt$lastVanillaPosition.y;
			double dz = z - this.cubicBigInt$lastVanillaPosition.z;
			if (Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)
				&& (dx != 0.0 || dy != 0.0 || dz != 0.0)) {
				this.cubicBigInt$sparsePosition = origin.toSparseWorldPos(x, y, z);
				this.cubicBigInt$bigPosition = null;
			}
			this.cubicBigInt$lastVanillaPosition = currentVanilla;
			return;
		}

		if (this.cubicBigInt$bigPosition == null || !origin.equals(this.cubicBigInt$lastOrigin)) {
			BigVec3 anchored = origin.toWorldPos(x, y, z);
			this.cubicBigInt$prevBigPosition = this.cubicBigInt$bigPosition != null ? this.cubicBigInt$bigPosition : anchored;
			this.cubicBigInt$bigPosition = anchored;
			this.cubicBigInt$sparsePosition = null;
			this.cubicBigInt$lastVanillaPosition = currentVanilla;
			this.cubicBigInt$lastOrigin = origin;
			return;
		}

		double dx = x - this.cubicBigInt$lastVanillaPosition.x;
		double dy = y - this.cubicBigInt$lastVanillaPosition.y;
		double dz = z - this.cubicBigInt$lastVanillaPosition.z;
		if (Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)
			&& (dx != 0.0 || dy != 0.0 || dz != 0.0)) {
			this.cubicBigInt$prevBigPosition = this.cubicBigInt$bigPosition;
			this.cubicBigInt$bigPosition = origin.toWorldPos(x, y, z);
			this.cubicBigInt$sparsePosition = null;
		}
		this.cubicBigInt$lastVanillaPosition = currentVanilla;
	}

	@Inject(method = "checkBelowWorld", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$disableVanillaVoidKill(CallbackInfo ci) {
		// No void floor; negative Y is unbounded.
		ci.cancel();
	}

	@Redirect(
		method = "absSnapTo(DDD)V",
		at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(DDD)D")
	)
	private double cubicBigInt$unclampAbsSnapTo(double value, double min, double max) {
		return Double.isFinite(value) ? value : 0.0;
	}

	@Redirect(
		method = "load(Lnet/minecraft/world/level/storage/ValueInput;)V",
		at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(DDD)D")
	)
	private double cubicBigInt$unclampEntityLoad(double value, double min, double max) {
		return Double.isFinite(value) ? value : 0.0;
	}

	@Inject(method = "saveWithoutId", at = @At("TAIL"))
	private void cubicBigInt$onSave(ValueOutput output, CallbackInfo ci) {
		SparseVec3 sparse = this.cubicBigInt$getSparsePosition();
		if (sparse.fitsInBigVec3()) {
			output.store(BIG_POS_KEY, BigCoordCodecs.BIG_VEC3_CODEC, sparse.toBigVec3());
		} else {
			String encoded = Base64.getEncoder().encodeToString(sparse.toCanonicalBytes());
			output.store(SPARSE_POS_KEY, Codec.STRING, encoded);
		}
	}

	@Inject(method = "load", at = @At("TAIL"))
	private void cubicBigInt$onLoad(ValueInput input, CallbackInfo ci) {
		Optional<String> sparseEncoded = input.read(SPARSE_POS_KEY, Codec.STRING);
		if (sparseEncoded.isPresent() && !sparseEncoded.get().isEmpty()) {
			try {
				byte[] raw = Base64.getDecoder().decode(sparseEncoded.get());
				SparseVec3 loaded = SparseVec3.fromCanonicalBytes(raw);
				this.cubicBigInt$setSparsePosition(loaded);
				return;
			} catch (IllegalArgumentException | IOException ex) {
				CubicBigInt.LOGGER.warn("Failed decoding sparse entity position", ex);
			}
		}
		input.read(BIG_POS_KEY, BigCoordCodecs.BIG_VEC3_CODEC)
			.ifPresent(this::cubicBigInt$setBigPosition);
	}

	@Override
	public BigVec3 cubicBigInt$getBigPosition() {
		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level());
		if (origin.isSparseOnly()) {
			Vec3 local = this.position();
			return BigVec3.of(
				Double.isFinite(local.x) ? local.x : 0.0,
				Double.isFinite(local.y) ? local.y : 0.0,
				Double.isFinite(local.z) ? local.z : 0.0
			);
		}
		if (this.cubicBigInt$bigPosition == null || !origin.equals(this.cubicBigInt$lastOrigin)) {
			Vec3 pos = this.position();
			BigVec3 computed = origin.toWorldPos(pos);
			this.cubicBigInt$prevBigPosition = this.cubicBigInt$bigPosition != null ? this.cubicBigInt$bigPosition : computed;
			this.cubicBigInt$bigPosition = computed;
			this.cubicBigInt$sparsePosition = null;
			this.cubicBigInt$lastVanillaPosition = pos;
			this.cubicBigInt$lastOrigin = origin;
		}
		return this.cubicBigInt$bigPosition;
	}

	@Override
	public BigVec3 cubicBigInt$getPrevBigPosition() {
		BigVec3 current = this.cubicBigInt$getBigPosition();
		return this.cubicBigInt$prevBigPosition != null ? this.cubicBigInt$prevBigPosition : current;
	}

	@Override
	public BigVec3 cubicBigInt$getInterpolatedBigPosition(float partialTick) {
		BigVec3 prev = this.cubicBigInt$getPrevBigPosition();
		BigVec3 cur = this.cubicBigInt$getBigPosition();
		if (prev.equals(cur)) {
			return cur;
		}
		double clamped = Math.max(0.0, Math.min(1.0, partialTick));
		return prev.lerp(cur, BigMath.finiteDecimal(clamped)).roundDefault();
	}

	@Override
	public void cubicBigInt$setBigPosition(BigVec3 position) {
		Objects.requireNonNull(position, "position");
		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level());
		this.cubicBigInt$prevBigPosition = this.cubicBigInt$bigPosition != null ? this.cubicBigInt$bigPosition : position;
		this.cubicBigInt$bigPosition = position;
		this.cubicBigInt$sparsePosition = null;
		this.cubicBigInt$lastOrigin = origin;

		Vec3 local = origin.toLocalVec3(position);
		double shadowX;
		double shadowY;
		double shadowZ;
		if (origin.isLocalWithinSafeRange(local.x, local.y, local.z)) {
			shadowX = local.x;
			shadowY = local.y;
			shadowZ = local.z;
		} else {
			shadowX = toSafeVanillaShadow(position.x());
			shadowY = toSafeVanillaShadow(position.y());
			shadowZ = toSafeVanillaShadow(position.z());
		}

		this.cubicBigInt$internalSync = true;
		try {
			this.setPosRaw(shadowX, shadowY, shadowZ);
			this.setBoundingBox(this.makeBoundingBox());
			this.cubicBigInt$lastVanillaPosition = new Vec3(shadowX, shadowY, shadowZ);
		} finally {
			this.cubicBigInt$internalSync = false;
		}
	}

	@Override
	public SparseVec3 cubicBigInt$getSparsePosition() {
		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level());
		if (origin.equals(this.cubicBigInt$lastOrigin)) {
			if (this.cubicBigInt$sparsePosition != null) {
				return this.cubicBigInt$sparsePosition;
			}
			if (this.cubicBigInt$bigPosition != null) {
				SparseVec3 converted = SparseVec3.of(this.cubicBigInt$bigPosition);
				this.cubicBigInt$sparsePosition = converted;
				return converted;
			}
		}
		Vec3 pos = this.position();
		SparseVec3 computed = origin.toSparseWorldPos(pos);
		this.cubicBigInt$sparsePosition = computed;
		this.cubicBigInt$bigPosition = !origin.isSparseOnly() && computed.fitsInBigVec3() ? computed.toBigVec3() : null;
		this.cubicBigInt$lastVanillaPosition = pos;
		this.cubicBigInt$lastOrigin = origin;
		return computed;
	}

	@Override
	public void cubicBigInt$setSparsePosition(SparseVec3 position) {
		Objects.requireNonNull(position, "position");
		BigOriginAnchor origin = BigOriginManager.getOrigin(this.level());
		if (!origin.isSparseOnly() && position.fitsInBigVec3()) {
			this.cubicBigInt$setBigPosition(position.toBigVec3());
			this.cubicBigInt$sparsePosition = position;
			return;
		}
		this.cubicBigInt$sparsePosition = position;
		this.cubicBigInt$bigPosition = null;
		this.cubicBigInt$lastOrigin = origin;

		Vec3 local = origin.toLocalVec3(position);
		double shadowX;
		double shadowY;
		double shadowZ;
		if (origin.isLocalWithinSafeRange(local.x, local.y, local.z)) {
			shadowX = local.x;
			shadowY = local.y;
			shadowZ = local.z;
		} else {
			shadowX = toSafeSparseShadow(position.x());
			shadowY = toSafeSparseShadow(position.y());
			shadowZ = toSafeSparseShadow(position.z());
		}

		this.cubicBigInt$internalSync = true;
		try {
			this.setPosRaw(shadowX, shadowY, shadowZ);
			this.setBoundingBox(this.makeBoundingBox());
			this.cubicBigInt$lastVanillaPosition = new Vec3(shadowX, shadowY, shadowZ);
		} finally {
			this.cubicBigInt$internalSync = false;
		}
	}

	@Override
	public BigAABB cubicBigInt$getBigBoundingBox() {
		AABB local = this.getBoundingBox();
		Vec3 vanillaPos = this.position();
		BigVec3 bigPos = this.cubicBigInt$getBigPosition();
		return new BigAABB(
			bigPos.x().add(BigMath.finiteDecimal(local.minX - vanillaPos.x)),
			bigPos.y().add(BigMath.finiteDecimal(local.minY - vanillaPos.y)),
			bigPos.z().add(BigMath.finiteDecimal(local.minZ - vanillaPos.z)),
			bigPos.x().add(BigMath.finiteDecimal(local.maxX - vanillaPos.x)),
			bigPos.y().add(BigMath.finiteDecimal(local.maxY - vanillaPos.y)),
			bigPos.z().add(BigMath.finiteDecimal(local.maxZ - vanillaPos.z))
		);
	}

	@Unique
	private static double toSafeVanillaShadow(BigDecimal value) {
		if (value.abs().compareTo(VANILLA_SHADOW_LIMIT) <= 0) {
			double d = value.doubleValue();
			return Double.isFinite(d) ? d : 0.0;
		}
		BigDecimal fractional = value.subtract(new BigDecimal(BigMath.floorToBigInt(value)));
		int localCubeBlock = BigMath.floorMod16(BigMath.floorToBigInt(value));
		return localCubeBlock + fractional.doubleValue();
	}

	@Unique
	private static double toSafeSparseShadow(SparseBigDecimal value) {
		int localCubeBlock = (int) (value.floor().longValue() & 15L);
		return localCubeBlock + value.frac().doubleValue();
	}
}
