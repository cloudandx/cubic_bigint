package org.cloudandx.cubic_bigint.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.cloudandx.cubic_bigint.network.SyncWorldOriginPayload;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BigOriginAnchorAndNoiseTest {
	@BeforeAll
	static void bootstrapRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void nativeZoneDoesNotRebaseUntilPastSafeLocalLimit() {
		assertEquals(BigOriginAnchor.ZERO, BigOriginAnchor.forTargetWorldPosition(BigVec3.of(0.0, 64.0, 0.0)));
		assertEquals(BigOriginAnchor.ZERO, BigOriginAnchor.forTargetWorldPosition(BigVec3.of(65_536.0, 100.0, -65_536.0)));
		assertEquals(BigOriginAnchor.ZERO, BigOriginAnchor.forTargetWorldPosition(BigVec3.of(-65_536.0, 384.0, 65_536.0)));
		assertEquals(BigOriginAnchor.ZERO, BigOriginAnchor.forTargetWorldPosition(BigVec3.of(0.0, -128.0, 0.0)));

		// Crossing ±65,536 horizontal or [-128..384] vertical triggers a clean floating-origin rebase.
		assertFalse(BigOriginAnchor.forTargetWorldPosition(BigVec3.of(100_000.0, 64.0, 0.0)).isZero());
		assertFalse(BigOriginAnchor.forTargetWorldPosition(BigVec3.of(33_554_432.5, 100.0, -500.0)).isZero());
		assertFalse(BigOriginAnchor.forTargetWorldPosition(BigVec3.of(0.0, 450.0, 0.0)).isZero());
		assertFalse(BigOriginAnchor.forTargetWorldPosition(BigVec3.of(0.0, -200.0, 0.0)).isZero());
	}

	@Test
	void verticalRebasingCentersHighAndExtremeYTargetsInsidePlayableLocalBand() {
		long[] verticalTargets = { 450L, 10_000L, 25_101_648L, -25_101_648L, -10_000L };
		for (long wy : verticalTargets) {
			BigVec3 target = BigVec3.of(12.25, wy + 0.5, -7.75);
			BigOriginAnchor origin = BigOriginAnchor.forTargetWorldPosition(target);
			assertFalse(origin.isZero(), "Expected vertical rebase at Y=" + wy);
			assertEquals(BigInteger.ZERO, origin.originChunkY().mod(BigInteger.valueOf(16L)),
				"Vertical origin must snap to 16-chunk (256-block) band at Y=" + wy);

			Vec3 local = origin.toLocalVec3(target);
			assertTrue(local.y >= 0.0 && local.y < 256.0,
				"Vertically rebased local Y must stay inside [0, 256) at Y=" + wy + ", got " + local.y);
			assertTrue(origin.isLocalWithinSafeRange(local.x, local.y, local.z));

			BigVec3 recovered = origin.toWorldPos(local);
			assertEquals(0, recovered.x().compareTo(target.x()));
			assertEquals(0, recovered.y().compareTo(target.y()));
			assertEquals(0, recovered.z().compareTo(target.z()));
		}
	}

	@Test
	void extremeHorizontalAndSparseTwoPowIntMaxCoordinatesStayWithinSafeLocalRange() {
		BigInteger[] bigTargets = {
			BigInteger.valueOf(12_550_824L),
			BigInteger.valueOf(1_000_000_000L),
			BigInteger.valueOf(10_000_000_000L),
			BigInteger.TEN.pow(48)
		};
		for (BigInteger wx : bigTargets) {
			BigVec3 target = new BigVec3(
				new BigDecimal(wx).add(new BigDecimal("0.5")),
				new BigDecimal("80.0"),
				new BigDecimal(wx.negate()).add(new BigDecimal("0.25"))
			);
			BigOriginAnchor origin = BigOriginAnchor.forTargetWorldPosition(target);
			assertFalse(origin.isZero());
			Vec3 local = origin.toLocalVec3(target);
			assertTrue(Math.abs(local.x) <= BigOriginAnchor.WALK_REBASE_TRIGGER && Math.abs(local.z) <= BigOriginAnchor.WALK_REBASE_TRIGGER,
				"Local X/Z must stay crisp within ±69,632 at X=" + wx + ", got (" + local.x + ", " + local.z + ")");
			assertTrue(local.x >= 0.0 && local.x < 512.0);
			assertTrue(local.z >= 0.0 && local.z < 512.0);
			assertEquals(0, origin.toWorldPos(local).x().compareTo(target.x()));
			assertEquals(0, origin.toWorldPos(local).z().compareTo(target.z()));
		}

		// SparseVec3 at 2^2147483647 (SparseBigInt magnitude beyond BigInteger)
		org.cloudandx.cubic_bigint.coord.SparseBigInt twoPowIntMax =
			org.cloudandx.cubic_bigint.coord.SparseBigInt.ONE.shiftLeft(Integer.MAX_VALUE);
		org.cloudandx.cubic_bigint.coord.SparseVec3 sparseTarget = new org.cloudandx.cubic_bigint.coord.SparseVec3(
			org.cloudandx.cubic_bigint.coord.SparseBigDecimal.of(twoPowIntMax, new BigDecimal("0.75")),
			org.cloudandx.cubic_bigint.coord.SparseBigDecimal.of(64.5),
			org.cloudandx.cubic_bigint.coord.SparseBigDecimal.of(twoPowIntMax.negate(), new BigDecimal("0.25"))
		);
		BigOriginAnchor sparseOrigin = BigOriginAnchor.forTargetSparseWorldPosition(sparseTarget);
		assertFalse(sparseOrigin.isZero());
		Vec3 sparseLocal = sparseOrigin.toLocalVec3(sparseTarget);
		assertTrue(Math.abs(sparseLocal.x) <= BigOriginAnchor.WALK_REBASE_TRIGGER
			&& Math.abs(sparseLocal.z) <= BigOriginAnchor.WALK_REBASE_TRIGGER,
			"Sparse 2^2147483647 local coords must stay within ±69,632, got " + sparseLocal);
		assertEquals(sparseTarget, sparseOrigin.toSparseWorldPos(sparseLocal));
	}

	@Test
	void rebasesCleanlyAtIntegerMaxValueAndCrossesTwoToTheThirtyOneWithoutOverflow() {
		BigVec3 userTarget = new BigVec3(
			new BigDecimal("2147483647.5"),
			new BigDecimal("96.88829"),
			new BigDecimal("-16.849744")
		);
		BigOriginAnchor origin = BigOriginAnchor.forTargetWorldPosition(userTarget);
		assertFalse(origin.isZero());
		assertEquals(BigInteger.valueOf(134_217_696L), origin.originChunkX());
		assertEquals(BigInteger.ZERO, origin.originChunkY());
		assertEquals(BigInteger.valueOf(-32L), origin.originChunkZ());

		Vec3 local = origin.toLocalVec3(userTarget);
		assertEquals(511.5, local.x, 1.0E-9);
		assertEquals(96.88829, local.y, 1.0E-9);
		assertEquals(495.150256, local.z, 1.0E-9);
		assertTrue(origin.isLocalWithinSafeRange(local.x, local.y, local.z));

		// Stepping across 2^31 - 1 -> 2^31 stays inside small local coordinates with exact world recovery.
		BigVec3 steppedAcross = origin.toWorldPos(local.x + 1.0, local.y, local.z);
		assertEquals(0, steppedAcross.x().compareTo(new BigDecimal("2147483648.5")));
		assertEquals(BigInteger.valueOf(134_217_728L), origin.toWorldChunkX(32));
		assertEquals(BigInteger.valueOf(4_194_303L), origin.toWorldRegionX(0));
		assertEquals(BigInteger.valueOf(4_194_304L), origin.toWorldRegionX(1));
	}

	@Test
	void supportsExtremeBigIntegerCoordinatesBeyondDoubleMaxValue(@TempDir Path tempDir) throws Exception {
		BigInteger tenTo500 = BigInteger.TEN.pow(500);
		BigInteger negTenTo100 = BigInteger.TEN.pow(100).negate();
		BigVec3 extreme = new BigVec3(
			new BigDecimal(tenTo500).add(new BigDecimal("12.75")),
			new BigDecimal("1000000000000.25"),
			new BigDecimal(negTenTo100).subtract(new BigDecimal("3.5"))
		);

		BigOriginAnchor origin = BigOriginAnchor.forTargetWorldPosition(extreme);
		Vec3 local = origin.toLocalVec3(extreme);
		assertTrue(origin.isLocalWithinSafeRange(local.x, local.y, local.z));
		assertTrue(local.x >= 0.0 && local.x < 512.0);
		assertTrue(local.y >= 0.0 && local.y < 512.0);
		assertTrue(local.z >= 0.0 && local.z < 512.0);
		assertTrue(Double.isInfinite(origin.noiseOffsetX()) && origin.noiseOffsetX() > 0.0,
			"Beyond Double.MAX_VALUE, noiseOffsetX should pass raw +Infinity untouched for companion WorldGen control");
		assertTrue(Double.isFinite(origin.noiseOffsetY()));
		assertTrue(Double.isFinite(origin.noiseOffsetZ()));

		BigVec3 recovered = origin.toWorldPos(local);
		assertEquals(0, recovered.x().compareTo(extreme.x()));
		assertEquals(0, recovered.y().compareTo(extreme.y()));
		assertEquals(0, recovered.z().compareTo(extreme.z()));

		// Persistence round-trip.
		Path originFile = tempDir.resolve("origin.dat");
		origin.save(originFile);
		assertEquals(origin, BigOriginAnchor.load(originFile));

		// Network payload round-trip.
		SyncWorldOriginPayload payload = SyncWorldOriginPayload.of(Level.OVERWORLD, origin);
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			SyncWorldOriginPayload.STREAM_CODEC.encode(buf, payload);
			SyncWorldOriginPayload decoded = SyncWorldOriginPayload.STREAM_CODEC.decode(buf);
			assertEquals(Level.OVERWORLD, decoded.dimension());
			assertEquals(origin, decoded.toAnchor());
			assertEquals(0, buf.readableBytes());
		} finally {
			buf.release();
		}
	}

	@Test
	void originShiftedNoiseMatchesDirectWorldCoordinateEvaluationAndPropagatesRawDoubleBeyondMaxValue() {
		PerlinNoise raw = new PerlinNoise(new LegacyRandomSource(42L));
		BigOriginAnchor origin = BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(134_217_696L),
			BigInteger.ZERO,
			BigInteger.valueOf(-32L)
		);
		Noise shifted = new OriginShiftedNoise(raw, () -> origin);

		double xzScale = 0.0125;
		double yScale = 0.025;
		int localX = 511; // real block X = 2,147,483,647
		int localY = 72;
		int localZ = 495; // real block Z = -17

		DensityVolume vol = new DensityVolume(1, 1, 1, localX, localY, localZ);
		DensityBuffer buf = DensityBuffer.createUnpooled(vol.size());
		buf.fill(0.0F);
		shifted.addToVolume(buf, vol, xzScale, yScale, 1.0F);

		float direct = raw.get(2_147_483_647.0 * xzScale, 72.0 * yScale, -17.0 * xzScale);
		assertEquals(direct, buf.get(0), 1.0E-6F);

		// Beyond Double.MAX_VALUE (10^500), raw PerlinNoise at +/-Infinity still returns NaN,
		// while OriginShiftedNoise guards non-finite offsets/outputs into finite values so climate/biome/volume lookups never receive NaN.
		BigOriginAnchor googolOrigin = BigOriginAnchor.ofChunkOrigin(
			BigInteger.TEN.pow(500),
			BigInteger.ZERO,
			BigInteger.TEN.pow(500).negate()
		);
		assertEquals(Double.POSITIVE_INFINITY, googolOrigin.noiseOffsetX());
		assertEquals(Double.NEGATIVE_INFINITY, googolOrigin.noiseOffsetZ());
		assertTrue(Float.isNaN(raw.get(Double.POSITIVE_INFINITY, 72.0 * yScale, Double.NEGATIVE_INFINITY)),
			"Raw vanilla PerlinNoise at +/-Infinity still produces NaN");

		Noise extremeShifted = new OriginShiftedNoise(raw, () -> googolOrigin);
		DensityVolume multiBlockVol = new DensityVolume(4, 1, 1, localX, localY, localZ);
		DensityBuffer extremeBuf = DensityBuffer.createUnpooled(multiBlockVol.size());
		extremeBuf.fill(0.0F);
		extremeShifted.addToVolume(extremeBuf, multiBlockVol, xzScale, yScale, 1.0F);
		assertTrue(Float.isFinite(extremeBuf.get(0)),
			"OriginShiftedNoise beyond Double.MAX_VALUE must guard non-finite offsets into finite floats");
		assertTrue(Float.isFinite(extremeShifted.get(localX, localY, localZ)),
			"OriginShiftedNoise.get beyond Double.MAX_VALUE must stay finite");
		assertFalse(org.cloudandx.cubic_bigint.api.worldgen.NoiseControlConfig.DEFAULT.allowFarLands(),
			"FarLands should be disabled by default in core mod (deferred to CubicBigInt WorldGen)");
	}

	@Test
	void terracottaBandFloorModIndexStaysInBoundsForExtremeNegativeYAndNoiseOffsets() {
		int bandLen = 192;
		long[] extremeYs = {0L, -64L, -190L, -191L, -10_000L, Integer.MIN_VALUE, Integer.MAX_VALUE};
		long[] extremeOffsets = {0L, -190L, -1_000_000L, Integer.MIN_VALUE, Integer.MAX_VALUE};
		for (long y : extremeYs) {
			for (long off : extremeOffsets) {
				int idx = Math.floorMod(y + off, bandLen);
				assertTrue(idx >= 0 && idx < bandLen, "Index out of bounds: " + idx);
			}
		}
	}
}
