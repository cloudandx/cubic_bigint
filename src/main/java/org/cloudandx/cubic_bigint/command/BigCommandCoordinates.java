package org.cloudandx.cubic_bigint.command;

import java.util.Objects;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigCoordFormat;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.mc.BigVec3Access;
import org.cloudandx.cubic_bigint.mc.BigWorldCoordinateAccess;
import org.cloudandx.cubic_bigint.mc.CubicCommandSourceAccess;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.jspecify.annotations.Nullable;

/** Coordinate resolution and formatting helpers for vanilla commands under BigOriginAnchor frames. */
public final class BigCommandCoordinates {
	/** Maximum local block delta allowed inside a 32-bit Minecraft coordinate frame. */
	public static final long MAX_FRAME_LOCAL_DELTA = Integer.MAX_VALUE - 4096L;

	/**
	 * Out-of-bounds local coordinate used for targets outside the active frame so loaded checks
	 * fail instead of colliding with local (0, 0, 0).
	 */
	public static final double OUT_OF_FRAME_SENTINEL = -2_147_480_000.0;

	private static final SparseBigInt MAX_FRAME_LOCAL_SPARSE = SparseBigInt.of(MAX_FRAME_LOCAL_DELTA);

	public record LocalResolution(Vec3 localVec, SparseVec3 worldPos, boolean withinLocalFrame) {
	}

	private BigCommandCoordinates() {
	}

	public static SparseVec3 resolveWorldPosition(WorldCoordinates wc, CommandSourceStack sender) {
		Objects.requireNonNull(wc, "wc");
		Objects.requireNonNull(sender, "sender");
		SparseVec3 anchor = CubicCommandSourceAccess.getSparseWorldPosition(sender);
		return resolveWorldPosition(wc, anchor);
	}

	public static SparseVec3 resolveWorldPosition(WorldCoordinates wc, SparseVec3 anchor) {
		Objects.requireNonNull(wc, "wc");
		Objects.requireNonNull(anchor, "anchor");
		SparseBigDecimal xVal = BigWorldCoordinateAccess.getSparseValue(wc.x());
		SparseBigDecimal yVal = BigWorldCoordinateAccess.getSparseValue(wc.y());
		SparseBigDecimal zVal = BigWorldCoordinateAccess.getSparseValue(wc.z());
		SparseBigDecimal wx = wc.x().isRelative() ? anchor.x().add(xVal) : xVal;
		SparseBigDecimal wy = wc.y() == WorldCoordinates.UNUSED
			? SparseBigDecimal.ZERO
			: (wc.y().isRelative() ? anchor.y().add(yVal) : yVal);
		SparseBigDecimal wz = wc.z().isRelative() ? anchor.z().add(zVal) : zVal;
		return new SparseVec3(wx, wy, wz);
	}

	/**
	 * Projects worldPos into local coordinates relative to origin, substituting OUT_OF_FRAME_SENTINEL
	 * on any axis outside the active 32-bit frame.
	 */
	public static LocalResolution toFrameLocal(
		SparseVec3 worldPos,
		BigOriginAnchor origin,
		boolean ignoreY
	) {
		Objects.requireNonNull(worldPos, "worldPos");
		Objects.requireNonNull(origin, "origin");

		SparseBigInt dx = worldPos.floorX().subtract(origin.sparseOriginBlockX());
		SparseBigInt dz = worldPos.floorZ().subtract(origin.sparseOriginBlockZ());
		boolean inX = dx.abs().compareTo(MAX_FRAME_LOCAL_SPARSE) <= 0;
		boolean inZ = dz.abs().compareTo(MAX_FRAME_LOCAL_SPARSE) <= 0;
		boolean inY;
		if (ignoreY) {
			inY = true;
		} else {
			SparseBigInt dy = worldPos.floorY().subtract(origin.sparseOriginBlockY());
			inY = dy.abs().compareTo(MAX_FRAME_LOCAL_SPARSE) <= 0;
		}

		if (inX && inY && inZ) {
			double lx = worldPos.x().relativeToDouble(origin.sparseOriginBlockX());
			double ly = ignoreY ? 0.0 : worldPos.y().relativeToDouble(origin.sparseOriginBlockY());
			double lz = worldPos.z().relativeToDouble(origin.sparseOriginBlockZ());
			Vec3 localVec;
			if (origin.isZero() && worldPos.fitsInBigVec3() && needsBigVec(lx, ly, lz)) {
				localVec = BigVec3Access.createVec3(worldPos.toBigVec3());
			} else {
				localVec = new Vec3(lx, ly, lz);
			}
			BigVec3Access.withSparseWorldPos(localVec, worldPos);
			return new LocalResolution(localVec, worldPos, true);
		}

		double sx = inX ? worldPos.x().relativeToDouble(origin.sparseOriginBlockX()) : OUT_OF_FRAME_SENTINEL;
		double sy = ignoreY ? 0.0 : (inY ? worldPos.y().relativeToDouble(origin.sparseOriginBlockY()) : OUT_OF_FRAME_SENTINEL);
		double sz = inZ ? worldPos.z().relativeToDouble(origin.sparseOriginBlockZ()) : OUT_OF_FRAME_SENTINEL;
		Vec3 sentinel = BigVec3Access.withSparseWorldPos(new Vec3(sx, sy, sz), worldPos);
		return new LocalResolution(sentinel, worldPos, false);
	}

	public static String[] formatRealBlockCoords(BlockPos localPos, BigOriginAnchor origin) {
		SparseBigInt rx = origin.sparseOriginBlockX().add(localPos.getX());
		SparseBigInt ry = origin.sparseOriginBlockY().add(localPos.getY());
		SparseBigInt rz = origin.sparseOriginBlockZ().add(localPos.getZ());
		return new String[]{
			rx.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS),
			ry.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS),
			rz.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS)
		};
	}

	public static String formatRealChunkCoords(ChunkPos localChunk, BigOriginAnchor origin) {
		SparseBigInt cx = origin.toWorldSparseChunkX(localChunk.x());
		SparseBigInt cz = origin.toWorldSparseChunkZ(localChunk.z());
		return "["
			+ cx.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS)
			+ ", "
			+ cz.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS)
			+ "]";
	}

	public static String formatRealDoubleCoord(double localCoord, SparseBigInt originBlock) {
		double rounded = Double.isFinite(localCoord) ? Math.rint(localCoord * 100.0) / 100.0 : 0.0;
		SparseBigDecimal real = SparseBigDecimal.of(originBlock).add(SparseBigDecimal.of(rounded));
		return real.toCompactString(BigCoordFormat.DEFAULT_MAX_PLAIN_DIGITS);
	}

	/** Builds a /tp @s command string using sparse expressions (using ~ when y is null). */
	public static String buildClickableTpCommand(SparseBigInt x, @Nullable SparseBigInt y, SparseBigInt z) {
		String xs = x.toCommandExpression();
		String ys = y == null ? "~" : y.toCommandExpression();
		String zs = z.toCommandExpression();
		return "/tp @s " + xs + " " + ys + " " + zs;
	}

	/** Scans a coordinate expression inside an entity selector option, stopping at ',', ']', or an unmatched ')'. */
	public static int scanSelectorExpressionEnd(String input, int start) {
		int len = input.length();
		int pos = start;
		int parenDepth = 0;
		while (pos < len) {
			char c = input.charAt(pos);
			if (c == '(') {
				parenDepth++;
			} else if (c == ')') {
				if (parenDepth == 0) {
					break;
				}
				parenDepth--;
			} else if (parenDepth == 0 && (c == ']' || c == ',')) {
				if (c == ',') {
					break;
				}
				break;
			}
			pos++;
		}
		return pos;
	}

	private static boolean needsBigVec(double x, double y, double z) {
		double bound = (double) (1L << 50);
		return !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
			|| Math.abs(x) > bound || Math.abs(y) > bound || Math.abs(z) > bound;
	}
}
