package org.cloudandx.cubic_bigint.storage;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;

/** 8x8x8 cluster coordinate grouping cubes into fixed-length SHA-256 bucket paths. */
public record ClusterPos(BigInteger x, BigInteger y, BigInteger z) {
	public static final int CLUSTER_BITS = 3;
	public static final int CLUSTER_SIZE = 1 << CLUSTER_BITS;

	private static final HexFormat LOWER_HEX = HexFormat.of();

	public ClusterPos {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
	}

	public static ClusterPos fromCube(CubePos cubePos) {
		Objects.requireNonNull(cubePos, "cubePos");
		return new ClusterPos(
			cubePos.x().shiftRight(CLUSTER_BITS),
			cubePos.y().shiftRight(CLUSTER_BITS),
			cubePos.z().shiftRight(CLUSTER_BITS)
		);
	}

	/** Returns a 32-character lowercase hex SHA-256 prefix of the length-prefixed (x, y, z) bytes. */
	public String bucketId() {
		MessageDigest digest = sha256();
		updateWithBigInt(digest, x);
		updateWithBigInt(digest, y);
		updateWithBigInt(digest, z);
		byte[] hash = digest.digest();
		return LOWER_HEX.formatHex(hash, 0, 16);
	}

	public String relativeBucketPath() {
		String id = bucketId();
		return "buckets/" + id.substring(0, 2) + "/" + id.substring(2, 4) + "/" + id + ".cbib";
	}

	@Override
	public int hashCode() {
		return BigMath.mixHash3D(x, y, z);
	}

	private static void updateWithBigInt(MessageDigest digest, BigInteger value) {
		byte[] bytes = value.toByteArray();
		byte[] lenBytes = ByteBuffer.allocate(4).putInt(bytes.length).array();
		digest.update(lenBytes);
		digest.update(bytes);
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable in JVM", ex);
		}
	}
}
