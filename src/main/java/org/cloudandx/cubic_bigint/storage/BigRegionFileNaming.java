package org.cloudandx.cubic_bigint.storage;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;

/**
 * Maps 3D region coordinates to on-disk .mca paths, using r.X.Z.mca for Y=0 and
 * y.Y/r.X.Z.mca for non-zero vertical layers. Coordinates exceeding plain path length
 * limits fall back to fixed-length SHA-256 paths under big/HH/r.h.HASH.mca.
 */
public final class BigRegionFileNaming {
	public static final int MAX_PLAIN_FILENAME_LENGTH = 100;
	public static final int MAX_PLAIN_Y_DIR_LENGTH = 60;
	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private BigRegionFileNaming() {
	}

	public static Path resolveRegionPath(Path regionFolder, BigInteger realRx, BigInteger realRz) {
		return resolveRegionPath(regionFolder, realRx, BigInteger.ZERO, realRz);
	}

	public static Path resolveRegionPath(
		Path regionFolder,
		BigInteger realRx,
		BigInteger realRy,
		BigInteger realRz
	) {
		Objects.requireNonNull(regionFolder, "regionFolder");
		Objects.requireNonNull(realRx, "realRx");
		Objects.requireNonNull(realRy, "realRy");
		Objects.requireNonNull(realRz, "realRz");

		String plainFile = "r." + realRx + "." + realRz + ".mca";
		if (realRy.signum() == 0) {
			if (plainFile.length() <= MAX_PLAIN_FILENAME_LENGTH) {
				return regionFolder.resolve(plainFile);
			}
			return hashedRegionPath(regionFolder, realRx + "," + realRz);
		}

		String yDir = "y." + realRy;
		if (yDir.length() <= MAX_PLAIN_Y_DIR_LENGTH && plainFile.length() <= MAX_PLAIN_FILENAME_LENGTH) {
			return regionFolder.resolve(yDir).resolve(plainFile);
		}
		return hashedRegionPath(regionFolder, realRx + "," + realRy + "," + realRz);
	}

	/** Delegates to the BigInteger overload when all axes fit; otherwise hashes canonical sparse bytes. */
	public static Path resolveRegionPath(
		Path regionFolder,
		SparseBigInt realRx,
		SparseBigInt realRy,
		SparseBigInt realRz
	) {
		Objects.requireNonNull(regionFolder, "regionFolder");
		Objects.requireNonNull(realRx, "realRx");
		Objects.requireNonNull(realRy, "realRy");
		Objects.requireNonNull(realRz, "realRz");
		if (realRx.fitsInBigInteger() && realRy.fitsInBigInteger() && realRz.fitsInBigInteger()) {
			return resolveRegionPath(regionFolder, realRx.toBigInteger(), realRy.toBigInteger(), realRz.toBigInteger());
		}
		String hash = sha256HexSparse(realRx, realRy, realRz);
		String bucket = hash.substring(0, 2);
		return regionFolder.resolve("big").resolve(bucket).resolve("r.h." + hash + ".mca");
	}

	/** 3D sparse region cache key without decimal stringification. */
	public record SparseRegionKey(SparseBigInt x, SparseBigInt y, SparseBigInt z) {
		public SparseRegionKey {
			Objects.requireNonNull(x, "x");
			Objects.requireNonNull(y, "y");
			Objects.requireNonNull(z, "z");
		}
	}

	public static SparseRegionKey sparseRegionKey(SparseBigInt realRx, SparseBigInt realRy, SparseBigInt realRz) {
		return new SparseRegionKey(realRx, realRy, realRz);
	}

	/** 3D region cache key avoiding BigInteger.toString() on lookups. */
	public record RegionKey(BigInteger x, BigInteger y, BigInteger z) {
		public RegionKey {
			Objects.requireNonNull(x, "x");
			Objects.requireNonNull(y, "y");
			Objects.requireNonNull(z, "z");
		}

		@Override
		public int hashCode() {
			return BigMath.mixHash3D(this.x, this.y, this.z);
		}
	}

	public static RegionKey regionKey(BigInteger realRx, BigInteger realRy, BigInteger realRz) {
		return new RegionKey(realRx, realRy, realRz);
	}

	public static String cacheKey(BigInteger realRx, BigInteger realRz) {
		return cacheKey(realRx, BigInteger.ZERO, realRz);
	}

	public static String cacheKey(BigInteger realRx, BigInteger realRy, BigInteger realRz) {
		Objects.requireNonNull(realRx, "realRx");
		Objects.requireNonNull(realRy, "realRy");
		Objects.requireNonNull(realRz, "realRz");
		if (realRy.signum() == 0) {
			return realRx + "," + realRz;
		}
		return realRx + "," + realRy + "," + realRz;
	}

	private static Path hashedRegionPath(Path regionFolder, String key) {
		String hash = sha256Hex(key);
		String bucket = hash.substring(0, 2);
		return regionFolder.resolve("big").resolve(bucket).resolve("r.h." + hash + ".mca");
	}

	private static String sha256Hex(String text) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return toHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	}

	private static String sha256HexSparse(SparseBigInt x, SparseBigInt y, SparseBigInt z) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update("sparse:".getBytes(StandardCharsets.UTF_8));
			byte[] xb = x.toCanonicalBytes();
			byte[] yb = y.toCanonicalBytes();
			byte[] zb = z.toCanonicalBytes();
			updateLengthPrefixed(digest, xb);
			updateLengthPrefixed(digest, yb);
			updateLengthPrefixed(digest, zb);
			return toHex(digest.digest());
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	}

	private static void updateLengthPrefixed(MessageDigest digest, byte[] data) {
		int len = data.length;
		digest.update((byte) (len >>> 24));
		digest.update((byte) (len >>> 16));
		digest.update((byte) (len >>> 8));
		digest.update((byte) len);
		digest.update(data);
	}

	private static String toHex(byte[] bytes) {
		char[] out = new char[bytes.length * 2];
		for (int i = 0; i < bytes.length; i++) {
			int v = bytes[i] & 0xFF;
			out[i * 2] = HEX[v >>> 4];
			out[i * 2 + 1] = HEX[v & 0x0F];
		}
		return new String(out);
	}
}
