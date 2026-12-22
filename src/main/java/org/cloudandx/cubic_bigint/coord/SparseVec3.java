package org.cloudandx.cubic_bigint.coord;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Objects;

/**
 * 3D world-space coordinate backed by SparseBigDecimal on each axis.
 */
public record SparseVec3(SparseBigDecimal x, SparseBigDecimal y, SparseBigDecimal z) {
	public static final SparseVec3 ZERO = new SparseVec3(
		SparseBigDecimal.ZERO,
		SparseBigDecimal.ZERO,
		SparseBigDecimal.ZERO
	);

	public SparseVec3 {
		Objects.requireNonNull(x, "x");
		Objects.requireNonNull(y, "y");
		Objects.requireNonNull(z, "z");
	}

	public static SparseVec3 of(BigVec3 vec) {
		Objects.requireNonNull(vec, "vec");
		return new SparseVec3(
			SparseBigDecimal.of(vec.x()),
			SparseBigDecimal.of(vec.y()),
			SparseBigDecimal.of(vec.z())
		);
	}

	public static SparseVec3 of(double x, double y, double z) {
		return new SparseVec3(
			SparseBigDecimal.of(x),
			SparseBigDecimal.of(y),
			SparseBigDecimal.of(z)
		);
	}

	public SparseBigInt floorX() {
		return this.x.floor();
	}

	public SparseBigInt floorY() {
		return this.y.floor();
	}

	public SparseBigInt floorZ() {
		return this.z.floor();
	}

	public SparseBigInt cubeX() {
		return this.x.floor().shiftRight(BigMath.CUBE_BITS);
	}

	public SparseBigInt cubeY() {
		return this.y.floor().shiftRight(BigMath.CUBE_BITS);
	}

	public SparseBigInt cubeZ() {
		return this.z.floor().shiftRight(BigMath.CUBE_BITS);
	}

	public boolean fitsInBigVec3() {
		return this.x.fitsInBigDecimal() && this.y.fitsInBigDecimal() && this.z.fitsInBigDecimal();
	}

	public BigVec3 toBigVec3() {
		return new BigVec3(this.x.toBigDecimal(), this.y.toBigDecimal(), this.z.toBigDecimal());
	}

	public String toCompactString() {
		return "BigVec3["
			+ this.x.toCompactString() + ", "
			+ this.y.toCompactString() + ", "
			+ this.z.toCompactString() + "]";
	}

	public byte[] toCanonicalBytes() {
		ByteArrayOutputStream baos = new ByteArrayOutputStream(96);
		try (DataOutputStream dos = new DataOutputStream(baos)) {
			writeTo(dos);
		} catch (IOException ex) {
			throw new IllegalStateException("Unexpected ByteArrayOutputStream error", ex);
		}
		return baos.toByteArray();
	}

	public static SparseVec3 fromCanonicalBytes(byte[] bytes) throws IOException {
		try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes))) {
			return readFrom(dis);
		}
	}

	public void writeTo(DataOutput out) throws IOException {
		this.x.writeTo(out);
		this.y.writeTo(out);
		this.z.writeTo(out);
	}

	public static SparseVec3 readFrom(DataInput in) throws IOException {
		return new SparseVec3(
			SparseBigDecimal.readFrom(in),
			SparseBigDecimal.readFrom(in),
			SparseBigDecimal.readFrom(in)
		);
	}
}
