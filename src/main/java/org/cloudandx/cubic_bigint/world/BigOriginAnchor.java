package org.cloudandx.cubic_bigint.world;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.jspecify.annotations.Nullable;

/**
 * Floating-origin anchor mapping a local 32-bit Minecraft frame to SparseBigInt or BigInteger world coordinates.
 * Horizontal origin chunk coordinates snap to 32-chunk (512-block) Anvil region boundaries, while vertical origin
 * chunk coordinates snap to 16-chunk (256-block) vertical bands so local Y stays centered inside [-64..319].
 */
public final class BigOriginAnchor {
	/**
	 * Max horizontal local block coordinate before teleport rebasing, keeping float precision crisp.
	 */
	public static final int SAFE_LOCAL_BLOCK_LIMIT = 65_536;

	/**
	 * Horizontal walk rebase trigger with hysteresis above SAFE_LOCAL_BLOCK_LIMIT.
	 */
	public static final int WALK_REBASE_TRIGGER = 69_632;

	/**
	 * Horizontal local block radius kept around non-zero rebased origins before rebasing again.
	 */
	public static final int REBASED_COMFORT_BLOCK_LIMIT = 32_768;

	/**
	 * Horizontal walk rebase trigger with hysteresis inside a non-zero rebased frame.
	 */
	public static final int REBASED_WALK_TRIGGER = 36_864;

	/**
	 * Native surface-band minimum Y kept at originChunkY == 0 before vertical rebasing downward.
	 */
	public static final int NATIVE_MIN_Y = -128;

	/**
	 * Native surface-band downward walk rebase trigger with 32-block hysteresis below NATIVE_MIN_Y.
	 */
	public static final int NATIVE_WALK_MIN_Y = -160;

	/**
	 * Native surface-band maximum Y kept at originChunkY == 0 before vertical rebasing upward.
	 */
	public static final int SAFE_LOCAL_Y_LIMIT = 384;

	/**
	 * Upward walk rebase trigger with 32-block hysteresis above SAFE_LOCAL_Y_LIMIT.
	 */
	public static final int WALK_REBASE_Y_TRIGGER = 416;

	/**
	 * Vertical local block ceiling kept inside a non-zero vertical band (centered on [0..255]).
	 */
	public static final int REBASED_COMFORT_Y_LIMIT = 256;

	/**
	 * Upward walk rebase trigger inside a vertically rebased frame, below vanilla's Y=319 cap.
	 */
	public static final int REBASED_WALK_Y_TRIGGER = 288;

	/**
	 * Downward comfort and walk rebase floor inside a vertically rebased frame, above vanilla's Y=-64 floor.
	 */
	public static final int REBASED_MIN_Y_LIMIT = -32;

	private static final BigDecimal SAFE_LOCAL_DECIMAL = BigDecimal.valueOf(SAFE_LOCAL_BLOCK_LIMIT);
	private static final BigDecimal REBASED_COMFORT_DECIMAL = BigDecimal.valueOf(REBASED_COMFORT_BLOCK_LIMIT);
	private static final BigDecimal NATIVE_MIN_Y_DECIMAL = BigDecimal.valueOf(NATIVE_MIN_Y);
	private static final BigDecimal SAFE_LOCAL_Y_DECIMAL = BigDecimal.valueOf(SAFE_LOCAL_Y_LIMIT);
	private static final BigDecimal REBASED_MIN_Y_DECIMAL = BigDecimal.valueOf(REBASED_MIN_Y_LIMIT);
	private static final BigDecimal REBASED_COMFORT_Y_DECIMAL = BigDecimal.valueOf(REBASED_COMFORT_Y_LIMIT);
	private static final SparseBigDecimal SAFE_LOCAL_SPARSE = SparseBigDecimal.of(SAFE_LOCAL_BLOCK_LIMIT);
	private static final SparseBigDecimal REBASED_COMFORT_SPARSE = SparseBigDecimal.of(REBASED_COMFORT_BLOCK_LIMIT);
	private static final SparseBigDecimal NATIVE_MIN_Y_SPARSE = SparseBigDecimal.of(NATIVE_MIN_Y);
	private static final SparseBigDecimal SAFE_LOCAL_Y_SPARSE = SparseBigDecimal.of(SAFE_LOCAL_Y_LIMIT);
	private static final SparseBigDecimal REBASED_MIN_Y_SPARSE = SparseBigDecimal.of(REBASED_MIN_Y_LIMIT);
	private static final SparseBigDecimal REBASED_COMFORT_Y_SPARSE = SparseBigDecimal.of(REBASED_COMFORT_Y_LIMIT);
	private static final int ORIGIN_FILE_MAGIC = 0x43424F52; // "CBOR"
	private static final int ORIGIN_FILE_VERSION = 1;
	private static final int ORIGIN_FILE_VERSION_SPARSE = 2;

	public static final BigOriginAnchor ZERO = new BigOriginAnchor(
		SparseBigInt.ZERO,
		SparseBigInt.ZERO,
		SparseBigInt.ZERO
	);

	private final SparseBigInt sparseOriginChunkX;
	private final SparseBigInt sparseOriginChunkY;
	private final SparseBigInt sparseOriginChunkZ;
	private final SparseBigInt sparseOriginBlockX;
	private final SparseBigInt sparseOriginBlockY;
	private final SparseBigInt sparseOriginBlockZ;
	private final SparseBigInt sparseOriginRegionX;
	private final SparseBigInt sparseOriginRegionY;
	private final SparseBigInt sparseOriginRegionZ;
	private final boolean sparseOnly;

	private final @Nullable BigInteger originChunkX;
	private final @Nullable BigInteger originChunkY;
	private final @Nullable BigInteger originChunkZ;
	private final @Nullable BigInteger originBlockX;
	private final @Nullable BigInteger originBlockY;
	private final @Nullable BigInteger originBlockZ;
	private final @Nullable BigDecimal originBlockXDec;
	private final @Nullable BigDecimal originBlockYDec;
	private final @Nullable BigDecimal originBlockZDec;
	private final @Nullable BigInteger originRegionX;
	private final @Nullable BigInteger originRegionY;
	private final @Nullable BigInteger originRegionZ;

	private final double noiseOffsetX;
	private final double noiseOffsetY;
	private final double noiseOffsetZ;
	private final boolean zero;
	private volatile @Nullable String cachedChunkXString;
	private volatile @Nullable String cachedChunkYString;
	private volatile @Nullable String cachedChunkZString;
	private volatile @Nullable String cachedCompactString;

	private BigOriginAnchor(SparseBigInt originChunkX, SparseBigInt originChunkY, SparseBigInt originChunkZ) {
		this.sparseOriginChunkX = alignToRegion(Objects.requireNonNull(originChunkX, "originChunkX"));
		this.sparseOriginChunkY = alignToVerticalBand(Objects.requireNonNull(originChunkY, "originChunkY"));
		this.sparseOriginChunkZ = alignToRegion(Objects.requireNonNull(originChunkZ, "originChunkZ"));
		this.sparseOriginBlockX = this.sparseOriginChunkX.shiftLeft(4);
		this.sparseOriginBlockY = this.sparseOriginChunkY.shiftLeft(4);
		this.sparseOriginBlockZ = this.sparseOriginChunkZ.shiftLeft(4);
		this.sparseOriginRegionX = this.sparseOriginChunkX.shiftRight(5);
		this.sparseOriginRegionY = this.sparseOriginChunkY.shiftRight(4);
		this.sparseOriginRegionZ = this.sparseOriginChunkZ.shiftRight(5);

		this.zero = this.sparseOriginChunkX.isZero()
			&& this.sparseOriginChunkY.isZero()
			&& this.sparseOriginChunkZ.isZero();
		this.sparseOnly = !this.sparseOriginBlockX.fitsInBigInteger()
			|| !this.sparseOriginBlockY.fitsInBigInteger()
			|| !this.sparseOriginBlockZ.fitsInBigInteger();

		if (!this.sparseOnly) {
			this.originChunkX = this.sparseOriginChunkX.toBigInteger();
			this.originChunkY = this.sparseOriginChunkY.toBigInteger();
			this.originChunkZ = this.sparseOriginChunkZ.toBigInteger();
			this.originBlockX = this.sparseOriginBlockX.toBigInteger();
			this.originBlockY = this.sparseOriginBlockY.toBigInteger();
			this.originBlockZ = this.sparseOriginBlockZ.toBigInteger();
			this.originBlockXDec = new BigDecimal(this.originBlockX);
			this.originBlockYDec = new BigDecimal(this.originBlockY);
			this.originBlockZDec = new BigDecimal(this.originBlockZ);
			this.originRegionX = this.sparseOriginRegionX.toBigInteger();
			this.originRegionY = this.sparseOriginRegionY.toBigInteger();
			this.originRegionZ = this.sparseOriginRegionZ.toBigInteger();
		} else {
			this.originChunkX = null;
			this.originChunkY = null;
			this.originChunkZ = null;
			this.originBlockX = null;
			this.originBlockY = null;
			this.originBlockZ = null;
			this.originBlockXDec = null;
			this.originBlockYDec = null;
			this.originBlockZDec = null;
			this.originRegionX = null;
			this.originRegionY = null;
			this.originRegionZ = null;
		}

		this.noiseOffsetX = this.sparseOriginBlockX.doubleValue();
		this.noiseOffsetY = this.sparseOriginBlockY.doubleValue();
		this.noiseOffsetZ = this.sparseOriginBlockZ.doubleValue();
	}

	public static BigOriginAnchor ofChunkOrigin(BigInteger chunkX, BigInteger chunkY, BigInteger chunkZ) {
		Objects.requireNonNull(chunkX, "chunkX");
		Objects.requireNonNull(chunkY, "chunkY");
		Objects.requireNonNull(chunkZ, "chunkZ");
		if (chunkX.signum() == 0 && chunkY.signum() == 0 && chunkZ.signum() == 0) {
			return ZERO;
		}
		return new BigOriginAnchor(
			SparseBigInt.of(chunkX),
			SparseBigInt.of(chunkY),
			SparseBigInt.of(chunkZ)
		);
	}

	public static BigOriginAnchor ofSparseChunkOrigin(
		SparseBigInt chunkX,
		SparseBigInt chunkY,
		SparseBigInt chunkZ
	) {
		Objects.requireNonNull(chunkX, "chunkX");
		Objects.requireNonNull(chunkY, "chunkY");
		Objects.requireNonNull(chunkZ, "chunkZ");
		if (chunkX.isZero() && chunkY.isZero() && chunkZ.isZero()) {
			return ZERO;
		}
		return new BigOriginAnchor(chunkX, chunkY, chunkZ);
	}

	/**
	 * Returns ZERO if worldPos fits in the native local range (|X|,|Z| <= 65,536 and Y in [-128..384]),
	 * or an anchor aligned to 32-chunk horizontal regions and 16-chunk vertical bands otherwise.
	 */
	public static BigOriginAnchor forTargetWorldPosition(BigVec3 worldPos) {
		Objects.requireNonNull(worldPos, "worldPos");
		boolean xExceeds = worldPos.x().abs().compareTo(SAFE_LOCAL_DECIMAL) > 0;
		boolean yExceeds = worldPos.y().compareTo(NATIVE_MIN_Y_DECIMAL) < 0
			|| worldPos.y().compareTo(SAFE_LOCAL_Y_DECIMAL) > 0;
		boolean zExceeds = worldPos.z().abs().compareTo(SAFE_LOCAL_DECIMAL) > 0;
		if (!xExceeds && !yExceeds && !zExceeds) {
			return ZERO;
		}
		CubePos cube = worldPos.toCubePos();
		BigInteger cx = (xExceeds || zExceeds) ? alignToRegion(cube.x()) : BigInteger.ZERO;
		BigInteger cy = yExceeds ? alignToVerticalBand(cube.y()) : BigInteger.ZERO;
		BigInteger cz = (xExceeds || zExceeds) ? alignToRegion(cube.z()) : BigInteger.ZERO;
		return ofChunkOrigin(cx, cy, cz);
	}

	/**
	 * SparseVec3 equivalent of forTargetWorldPosition for coordinates beyond dense BigInteger range.
	 */
	public static BigOriginAnchor forTargetSparseWorldPosition(SparseVec3 worldPos) {
		Objects.requireNonNull(worldPos, "worldPos");
		boolean xExceeds = worldPos.x().abs().compareTo(SAFE_LOCAL_SPARSE) > 0;
		boolean yExceeds = worldPos.y().compareTo(NATIVE_MIN_Y_SPARSE) < 0
			|| worldPos.y().compareTo(SAFE_LOCAL_Y_SPARSE) > 0;
		boolean zExceeds = worldPos.z().abs().compareTo(SAFE_LOCAL_SPARSE) > 0;
		if (!xExceeds && !yExceeds && !zExceeds) {
			return ZERO;
		}
		SparseBigInt cx = (xExceeds || zExceeds) ? alignToRegion(worldPos.cubeX()) : SparseBigInt.ZERO;
		SparseBigInt cy = yExceeds ? alignToVerticalBand(worldPos.cubeY()) : SparseBigInt.ZERO;
		SparseBigInt cz = (xExceeds || zExceeds) ? alignToRegion(worldPos.cubeZ()) : SparseBigInt.ZERO;
		return ofSparseChunkOrigin(cx, cy, cz);
	}

	public boolean isZero() {
		return this.zero;
	}

	/**
	 * Returns true if any axis exceeds dense BigInteger limits and requires the sparseOrigin* methods.
	 */
	public boolean isSparseOnly() {
		return this.sparseOnly;
	}

	public SparseBigInt sparseOriginChunkX() {
		return this.sparseOriginChunkX;
	}

	public SparseBigInt sparseOriginChunkY() {
		return this.sparseOriginChunkY;
	}

	public SparseBigInt sparseOriginChunkZ() {
		return this.sparseOriginChunkZ;
	}

	public SparseBigInt sparseOriginBlockX() {
		return this.sparseOriginBlockX;
	}

	public SparseBigInt sparseOriginBlockY() {
		return this.sparseOriginBlockY;
	}

	public SparseBigInt sparseOriginBlockZ() {
		return this.sparseOriginBlockZ;
	}

	public SparseBigInt sparseOriginRegionX() {
		return this.sparseOriginRegionX;
	}

	public SparseBigInt sparseOriginRegionY() {
		return this.sparseOriginRegionY;
	}

	public SparseBigInt sparseOriginRegionZ() {
		return this.sparseOriginRegionZ;
	}

	public BigInteger originChunkX() {
		return requireDense(this.originChunkX, "originChunkX");
	}

	public BigInteger originChunkY() {
		return requireDense(this.originChunkY, "originChunkY");
	}

	public BigInteger originChunkZ() {
		return requireDense(this.originChunkZ, "originChunkZ");
	}

	/**
	 * Cached string form of originChunkX() to avoid repeated large-integer formatting.
	 */
	public String originChunkXString() {
		String cached = this.cachedChunkXString;
		if (cached == null) {
			cached = this.sparseOnly ? this.sparseOriginChunkX.toCompactString() : originChunkX().toString();
			this.cachedChunkXString = cached;
		}
		return cached;
	}

	public String originChunkYString() {
		String cached = this.cachedChunkYString;
		if (cached == null) {
			cached = this.sparseOnly ? this.sparseOriginChunkY.toCompactString() : originChunkY().toString();
			this.cachedChunkYString = cached;
		}
		return cached;
	}

	public String originChunkZString() {
		String cached = this.cachedChunkZString;
		if (cached == null) {
			cached = this.sparseOnly ? this.sparseOriginChunkZ.toCompactString() : originChunkZ().toString();
			this.cachedChunkZString = cached;
		}
		return cached;
	}

	public String toCompactString() {
		String cached = this.cachedCompactString;
		if (cached == null) {
			cached = BigCoordFormat.formatOrigin(this);
			this.cachedCompactString = cached;
		}
		return cached;
	}

	public BigInteger originBlockX() {
		return requireDense(this.originBlockX, "originBlockX");
	}

	public BigInteger originBlockY() {
		return requireDense(this.originBlockY, "originBlockY");
	}

	public BigInteger originBlockZ() {
		return requireDense(this.originBlockZ, "originBlockZ");
	}

	public BigInteger originRegionX() {
		return requireDense(this.originRegionX, "originRegionX");
	}

	public BigInteger originRegionY() {
		return requireDense(this.originRegionY, "originRegionY");
	}

	public BigInteger originRegionZ() {
		return requireDense(this.originRegionZ, "originRegionZ");
	}

	public double noiseOffsetX() {
		return this.noiseOffsetX;
	}

	public double noiseOffsetY() {
		return this.noiseOffsetY;
	}

	public double noiseOffsetZ() {
		return this.noiseOffsetZ;
	}

	public boolean isLocalWithinSafeRange(double localX, double localY, double localZ) {
		return Double.isFinite(localX)
			&& Double.isFinite(localY)
			&& Double.isFinite(localZ)
			&& Math.abs(localX) <= SAFE_LOCAL_BLOCK_LIMIT
			&& localY >= NATIVE_MIN_Y
			&& localY <= SAFE_LOCAL_Y_LIMIT
			&& Math.abs(localZ) <= SAFE_LOCAL_BLOCK_LIMIT;
	}

	public boolean needsWalkRebase(double localX, double localY, double localZ) {
		boolean horizontalZero = this.sparseOriginChunkX.isZero() && this.sparseOriginChunkZ.isZero();
		boolean verticalZero = this.sparseOriginChunkY.isZero();
		double hLimit = horizontalZero ? WALK_REBASE_TRIGGER : REBASED_WALK_TRIGGER;
		double minY = verticalZero ? NATIVE_WALK_MIN_Y : REBASED_MIN_Y_LIMIT;
		double maxY = verticalZero ? WALK_REBASE_Y_TRIGGER : REBASED_WALK_Y_TRIGGER;
		return !Double.isFinite(localX)
			|| !Double.isFinite(localY)
			|| !Double.isFinite(localZ)
			|| Math.abs(localX) > hLimit
			|| Math.abs(localZ) > hLimit
			|| localY < minY
			|| localY > maxY;
	}

	public boolean isWorldPosWithinSafeLocal(BigVec3 worldPos) {
		if (this.sparseOnly) {
			return isSparseWorldPosWithinSafeLocal(SparseVec3.of(worldPos));
		}
		BigDecimal lx = worldPos.x().subtract(requireDense(this.originBlockXDec, "originBlockXDec"));
		BigDecimal ly = worldPos.y().subtract(requireDense(this.originBlockYDec, "originBlockYDec"));
		BigDecimal lz = worldPos.z().subtract(requireDense(this.originBlockZDec, "originBlockZDec"));
		return lx.abs().compareTo(SAFE_LOCAL_DECIMAL) <= 0
			&& ly.compareTo(NATIVE_MIN_Y_DECIMAL) >= 0
			&& ly.compareTo(SAFE_LOCAL_Y_DECIMAL) <= 0
			&& lz.abs().compareTo(SAFE_LOCAL_DECIMAL) <= 0;
	}

	public boolean isWorldPosWithinRebasedComfort(BigVec3 worldPos) {
		if (this.sparseOnly) {
			return isSparseWorldPosWithinRebasedComfort(SparseVec3.of(worldPos));
		}
		boolean horizontalZero = this.sparseOriginChunkX.isZero() && this.sparseOriginChunkZ.isZero();
		boolean verticalZero = this.sparseOriginChunkY.isZero();
		BigDecimal hLimit = horizontalZero ? SAFE_LOCAL_DECIMAL : REBASED_COMFORT_DECIMAL;
		BigDecimal minY = verticalZero ? NATIVE_MIN_Y_DECIMAL : REBASED_MIN_Y_DECIMAL;
		BigDecimal maxY = verticalZero ? SAFE_LOCAL_Y_DECIMAL : REBASED_COMFORT_Y_DECIMAL;
		BigDecimal lx = worldPos.x().subtract(requireDense(this.originBlockXDec, "originBlockXDec"));
		BigDecimal ly = worldPos.y().subtract(requireDense(this.originBlockYDec, "originBlockYDec"));
		BigDecimal lz = worldPos.z().subtract(requireDense(this.originBlockZDec, "originBlockZDec"));
		return lx.abs().compareTo(hLimit) <= 0
			&& ly.compareTo(minY) >= 0
			&& ly.compareTo(maxY) <= 0
			&& lz.abs().compareTo(hLimit) <= 0;
	}

	public boolean isSparseWorldPosWithinSafeLocal(SparseVec3 worldPos) {
		SparseBigDecimal lx = worldPos.x().subtract(SparseBigDecimal.of(this.sparseOriginBlockX));
		SparseBigDecimal ly = worldPos.y().subtract(SparseBigDecimal.of(this.sparseOriginBlockY));
		SparseBigDecimal lz = worldPos.z().subtract(SparseBigDecimal.of(this.sparseOriginBlockZ));
		return lx.abs().compareTo(SAFE_LOCAL_SPARSE) <= 0
			&& ly.compareTo(NATIVE_MIN_Y_SPARSE) >= 0
			&& ly.compareTo(SAFE_LOCAL_Y_SPARSE) <= 0
			&& lz.abs().compareTo(SAFE_LOCAL_SPARSE) <= 0;
	}

	public boolean isSparseWorldPosWithinRebasedComfort(SparseVec3 worldPos) {
		boolean horizontalZero = this.sparseOriginChunkX.isZero() && this.sparseOriginChunkZ.isZero();
		boolean verticalZero = this.sparseOriginChunkY.isZero();
		SparseBigDecimal hLimit = horizontalZero ? SAFE_LOCAL_SPARSE : REBASED_COMFORT_SPARSE;
		SparseBigDecimal minY = verticalZero ? NATIVE_MIN_Y_SPARSE : REBASED_MIN_Y_SPARSE;
		SparseBigDecimal maxY = verticalZero ? SAFE_LOCAL_Y_SPARSE : REBASED_COMFORT_Y_SPARSE;
		SparseBigDecimal lx = worldPos.x().subtract(SparseBigDecimal.of(this.sparseOriginBlockX));
		SparseBigDecimal ly = worldPos.y().subtract(SparseBigDecimal.of(this.sparseOriginBlockY));
		SparseBigDecimal lz = worldPos.z().subtract(SparseBigDecimal.of(this.sparseOriginBlockZ));
		return lx.abs().compareTo(hLimit) <= 0
			&& ly.compareTo(minY) >= 0
			&& ly.compareTo(maxY) <= 0
			&& lz.abs().compareTo(hLimit) <= 0;
	}

	/**
	 * Returns true if moving to targetWorldPos requires rebasing (past SAFE_LOCAL_BLOCK_LIMIT from ZERO,
	 * returning to ZERO, or past REBASED_COMFORT_BLOCK_LIMIT).
	 */
	public boolean shouldRebaseForTarget(BigVec3 targetWorldPos) {
		BigOriginAnchor ideal = forTargetWorldPosition(targetWorldPos);
		if (this.zero) {
			return !ideal.isZero();
		}
		if (ideal.isZero()) {
			return true;
		}
		return !isWorldPosWithinRebasedComfort(targetWorldPos);
	}

	public boolean shouldRebaseForSparseTarget(SparseVec3 targetWorldPos) {
		BigOriginAnchor ideal = forTargetSparseWorldPosition(targetWorldPos);
		if (this.zero) {
			return !ideal.isZero();
		}
		if (ideal.isZero()) {
			return true;
		}
		return !isSparseWorldPosWithinRebasedComfort(targetWorldPos);
	}

	public BigVec3 toWorldPos(double localX, double localY, double localZ) {
		BigDecimal dx = BigMath.finiteDecimal(Double.isFinite(localX) ? localX : 0.0);
		BigDecimal dy = BigMath.finiteDecimal(Double.isFinite(localY) ? localY : 0.0);
		BigDecimal dz = BigMath.finiteDecimal(Double.isFinite(localZ) ? localZ : 0.0);
		if (this.zero) {
			return new BigVec3(dx, dy, dz);
		}
		return new BigVec3(
			requireDense(this.originBlockXDec, "originBlockXDec").add(dx),
			requireDense(this.originBlockYDec, "originBlockYDec").add(dy),
			requireDense(this.originBlockZDec, "originBlockZDec").add(dz)
		);
	}

	public BigVec3 toWorldPos(Vec3 local) {
		return toWorldPos(local.x, local.y, local.z);
	}

	public SparseVec3 toSparseWorldPos(double localX, double localY, double localZ) {
		SparseBigDecimal dx = SparseBigDecimal.of(Double.isFinite(localX) ? localX : 0.0);
		SparseBigDecimal dy = SparseBigDecimal.of(Double.isFinite(localY) ? localY : 0.0);
		SparseBigDecimal dz = SparseBigDecimal.of(Double.isFinite(localZ) ? localZ : 0.0);
		if (this.zero) {
			return new SparseVec3(dx, dy, dz);
		}
		return new SparseVec3(
			SparseBigDecimal.of(this.sparseOriginBlockX).add(dx),
			SparseBigDecimal.of(this.sparseOriginBlockY).add(dy),
			SparseBigDecimal.of(this.sparseOriginBlockZ).add(dz)
		);
	}

	public SparseVec3 toSparseWorldPos(Vec3 local) {
		return toSparseWorldPos(local.x, local.y, local.z);
	}

	public Vec3 toLocalVec3(BigVec3 worldPos) {
		if (this.zero) {
			return new Vec3(
				safeDouble(worldPos.x()),
				safeDouble(worldPos.y()),
				safeDouble(worldPos.z())
			);
		}
		if (this.sparseOnly) {
			return toLocalVec3(SparseVec3.of(worldPos));
		}
		return new Vec3(
			safeDouble(worldPos.x().subtract(requireDense(this.originBlockXDec, "originBlockXDec"))),
			safeDouble(worldPos.y().subtract(requireDense(this.originBlockYDec, "originBlockYDec"))),
			safeDouble(worldPos.z().subtract(requireDense(this.originBlockZDec, "originBlockZDec")))
		);
	}

	public Vec3 toLocalVec3(SparseVec3 worldPos) {
		return new Vec3(
			worldPos.x().relativeToDouble(this.sparseOriginBlockX),
			worldPos.y().relativeToDouble(this.sparseOriginBlockY),
			worldPos.z().relativeToDouble(this.sparseOriginBlockZ)
		);
	}

	public BigBlockPos toWorldBlockPos(int localX, int localY, int localZ) {
		if (this.zero) {
			return BigBlockPos.of(localX, localY, localZ);
		}
		return new BigBlockPos(
			originBlockX().add(BigInteger.valueOf(localX)),
			originBlockY().add(BigInteger.valueOf(localY)),
			originBlockZ().add(BigInteger.valueOf(localZ))
		);
	}

	public BigInteger toWorldChunkX(int localChunkX) {
		return this.zero ? BigInteger.valueOf(localChunkX) : originChunkX().add(BigInteger.valueOf(localChunkX));
	}

	public BigInteger toWorldChunkY(int localChunkY) {
		return this.zero ? BigInteger.valueOf(localChunkY) : originChunkY().add(BigInteger.valueOf(localChunkY));
	}

	public BigInteger toWorldChunkZ(int localChunkZ) {
		return this.zero ? BigInteger.valueOf(localChunkZ) : originChunkZ().add(BigInteger.valueOf(localChunkZ));
	}

	public BigInteger toWorldRegionX(int localRegionX) {
		return this.zero ? BigInteger.valueOf(localRegionX) : originRegionX().add(BigInteger.valueOf(localRegionX));
	}

	public BigInteger toWorldRegionZ(int localRegionZ) {
		return this.zero ? BigInteger.valueOf(localRegionZ) : originRegionZ().add(BigInteger.valueOf(localRegionZ));
	}

	public SparseBigInt toWorldSparseChunkX(int localChunkX) {
		return this.zero ? SparseBigInt.of(localChunkX) : this.sparseOriginChunkX.add(localChunkX);
	}

	public SparseBigInt toWorldSparseChunkY(int localChunkY) {
		return this.zero ? SparseBigInt.of(localChunkY) : this.sparseOriginChunkY.add(localChunkY);
	}

	public SparseBigInt toWorldSparseChunkZ(int localChunkZ) {
		return this.zero ? SparseBigInt.of(localChunkZ) : this.sparseOriginChunkZ.add(localChunkZ);
	}

	public SparseBigInt toWorldSparseRegionX(int localRegionX) {
		return this.zero ? SparseBigInt.of(localRegionX) : this.sparseOriginRegionX.add(localRegionX);
	}

	public SparseBigInt toWorldSparseRegionZ(int localRegionZ) {
		return this.zero ? SparseBigInt.of(localRegionZ) : this.sparseOriginRegionZ.add(localRegionZ);
	}

	public void save(Path path) throws IOException {
		Path parent = path.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(path))) {
			out.writeInt(ORIGIN_FILE_MAGIC);
			if (this.sparseOnly) {
				out.writeInt(ORIGIN_FILE_VERSION_SPARSE);
				this.sparseOriginChunkX.writeTo(out);
				this.sparseOriginChunkY.writeTo(out);
				this.sparseOriginChunkZ.writeTo(out);
			} else {
				out.writeInt(ORIGIN_FILE_VERSION);
				writeBigInt(out, originChunkX());
				writeBigInt(out, originChunkY());
				writeBigInt(out, originChunkZ());
			}
		}
	}

	public static BigOriginAnchor load(Path path) throws IOException {
		if (!Files.isRegularFile(path)) {
			return ZERO;
		}
		try (DataInputStream in = new DataInputStream(Files.newInputStream(path))) {
			int magic = in.readInt();
			int version = in.readInt();
			if (magic != ORIGIN_FILE_MAGIC) {
				return ZERO;
			}
			if (version == ORIGIN_FILE_VERSION) {
				BigInteger cx = readBigInt(in);
				BigInteger cy = readBigInt(in);
				BigInteger cz = readBigInt(in);
				return ofChunkOrigin(cx, cy, cz);
			}
			if (version == ORIGIN_FILE_VERSION_SPARSE) {
				SparseBigInt cx = SparseBigInt.readFrom(in);
				SparseBigInt cy = SparseBigInt.readFrom(in);
				SparseBigInt cz = SparseBigInt.readFrom(in);
				return ofSparseChunkOrigin(cx, cy, cz);
			}
			return ZERO;
		}
	}

	private static BigInteger alignToRegion(BigInteger chunkCoord) {
		// Align down to a 32-chunk (512-block) Anvil region boundary.
		return chunkCoord.shiftRight(5).shiftLeft(5);
	}

	private static SparseBigInt alignToRegion(SparseBigInt chunkCoord) {
		return chunkCoord.shiftRight(5).shiftLeft(5);
	}

	private static BigInteger alignToVerticalBand(BigInteger chunkCoord) {
		// Align down to a 16-chunk (256-block) vertical band so local Y lands in [0..255].
		return chunkCoord.shiftRight(4).shiftLeft(4);
	}

	private static SparseBigInt alignToVerticalBand(SparseBigInt chunkCoord) {
		return chunkCoord.shiftRight(4).shiftLeft(4);
	}

	private static <T> T requireDense(@Nullable T value, String name) {
		if (value == null) {
			throw new IllegalStateException(
				"Origin coordinate '" + name + "' exceeds dense BigInteger range; use sparseOrigin*() API"
			);
		}
		return value;
	}

	private static double safeDouble(BigDecimal val) {
		double d = val.doubleValue();
		return Double.isFinite(d) ? d : 0.0;
	}

	private static void writeBigInt(DataOutputStream out, BigInteger value) throws IOException {
		byte[] bytes = value.toByteArray();
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	private static BigInteger readBigInt(DataInputStream in) throws IOException {
		int len = in.readInt();
		if (len <= 0 || len > 1_048_576) {
			throw new IOException("Invalid BigInteger byte length: " + len);
		}
		byte[] bytes = in.readNBytes(len);
		if (bytes.length != len) {
			throw new IOException("Truncated BigInteger in origin file");
		}
		return new BigInteger(bytes);
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof BigOriginAnchor other)) {
			return false;
		}
		return this.sparseOriginChunkX.equals(other.sparseOriginChunkX)
			&& this.sparseOriginChunkY.equals(other.sparseOriginChunkY)
			&& this.sparseOriginChunkZ.equals(other.sparseOriginChunkZ);
	}

	@Override
	public int hashCode() {
		int h = 17;
		h = 31 * h + this.sparseOriginChunkX.hashCode();
		h = 31 * h + this.sparseOriginChunkY.hashCode();
		h = 31 * h + this.sparseOriginChunkZ.hashCode();
		return h;
	}

	@Override
	public String toString() {
		if (this.sparseOnly) {
			return toCompactString();
		}
		return "OriginChunk[" + this.originChunkX + ", " + this.originChunkY + ", " + this.originChunkZ + "]";
	}
}
