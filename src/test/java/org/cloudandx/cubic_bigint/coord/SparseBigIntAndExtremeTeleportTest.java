package org.cloudandx.cubic_bigint.coord;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Random;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.cloudandx.cubic_bigint.client.DebugHudFormatter;
import org.cloudandx.cubic_bigint.command.BigCoordParser;
import org.cloudandx.cubic_bigint.diagnostic.ChunkDiagnosticTracker;
import org.cloudandx.cubic_bigint.network.SyncWorldOriginPayload;
import org.cloudandx.cubic_bigint.storage.BigRegionFileNaming;
import org.cloudandx.cubic_bigint.storage.ChunkNbtRebaser;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.world.VerticalFramePolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SparseBigIntAndExtremeTeleportTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@AfterEach
	void cleanup() {
		BigOriginManager.removeServerOrigin(Level.OVERWORLD);
		ChunkDiagnosticTracker.resetForTesting();
	}

	@Test
	void sparseBigIntMatchesBigIntegerAcrossFuzzAndRunBoundaries() throws IOException {
		BigInteger[] edgeValues = new BigInteger[]{
			BigInteger.ZERO,
			BigInteger.ONE,
			BigInteger.ONE.negate(),
			BigInteger.valueOf(2),
			BigInteger.valueOf(-2),
			BigInteger.valueOf(Long.MAX_VALUE),
			BigInteger.valueOf(Long.MIN_VALUE),
			BigInteger.ONE.shiftLeft(127),
			BigInteger.ONE.shiftLeft(127).subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(128),
			BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(128).negate(),
			BigInteger.ONE.shiftLeft(128).negate().subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE),
			BigInteger.ONE.shiftLeft(256).add(BigInteger.valueOf(17)),
			BigInteger.ONE.shiftLeft(300).add(BigInteger.ONE.shiftLeft(150)).subtract(BigInteger.valueOf(7)),
			BigInteger.ONE.shiftLeft(400).negate().add(BigInteger.valueOf(12345)),
			BigInteger.TEN.pow(100),
			BigInteger.TEN.pow(100).negate()
		};

		for (BigInteger a : edgeValues) {
			SparseBigInt sa = SparseBigInt.of(a);
			assertEquals(a, sa.toBigInteger(), "Roundtrip mismatch for " + a);
			assertEquals(a.signum(), sa.signum());
			assertEquals(a.bitLength(), sa.bitLength());
			assertEquals(a.longValue(), sa.longValue());
			assertEquals(a.negate(), sa.negate().toBigInteger());
			assertEquals(a.not(), sa.not().toBigInteger());
			assertEquals(a.abs(), sa.abs().toBigInteger());
			assertEquals(a.shiftLeft(137), sa.shiftLeft(137).toBigInteger());
			assertEquals(a.shiftRight(5), sa.shiftRight(5).toBigInteger());
			assertEquals(a.shiftRight(130), sa.shiftRight(130).toBigInteger());

			// Canonical bytes roundtrip
			SparseBigInt decoded = SparseBigInt.fromCanonicalBytes(sa.toCanonicalBytes());
			assertEquals(sa, decoded);
			assertEquals(sa.hashCode(), decoded.hashCode());

			for (BigInteger b : edgeValues) {
				SparseBigInt sb = SparseBigInt.of(b);
				assertEquals(a.add(b), sa.add(sb).toBigInteger(), "add mismatch: " + a + " + " + b);
				assertEquals(a.subtract(b), sa.subtract(sb).toBigInteger(), "sub mismatch: " + a + " - " + b);
				assertEquals(a.multiply(b), sa.multiply(sb).toBigInteger(), "mul mismatch: " + a + " * " + b);
				assertEquals(Integer.signum(a.compareTo(b)), Integer.signum(sa.compareTo(sb)));
				assertEquals(a.equals(b), sa.equals(sb));
			}
		}

		// Randomized fuzz across mixed dense/run bit patterns up to 512 bits.
		Random rng = new Random(0xC0B1C_B161L);
		for (int i = 0; i < 120; i++) {
			int bitsA = 1 + rng.nextInt(420);
			int bitsB = 1 + rng.nextInt(420);
			BigInteger a = new BigInteger(bitsA, rng);
			if (rng.nextBoolean()) {
				a = a.negate();
			}
			BigInteger b = new BigInteger(bitsB, rng);
			if (rng.nextBoolean()) {
				b = b.negate();
			}
			if (i % 3 == 0) {
				// Inject long zero/one runs by shifting and perturbing.
				a = a.shiftLeft(140).add(BigInteger.valueOf(rng.nextInt(255) - 127));
				b = b.shiftLeft(140).subtract(BigInteger.valueOf(rng.nextInt(255) - 127));
			}
			SparseBigInt sa = SparseBigInt.of(a);
			SparseBigInt sb = SparseBigInt.of(b);
			assertEquals(a.add(b), sa.add(sb).toBigInteger());
			assertEquals(a.subtract(b), sa.subtract(sb).toBigInteger());
			assertEquals(a.multiply(b), sa.multiply(sb).toBigInteger());
			assertEquals(a.shiftLeft(19), sa.shiftLeft(19).toBigInteger());
			assertEquals(a.shiftRight(19), sa.shiftRight(19).toBigInteger());
			assertEquals(Integer.signum(a.compareTo(b)), Integer.signum(sa.compareTo(sb)));
		}
	}

	@Test
	void supportsTwoToIntMaxExactlyInConstantMemory() throws IOException {
		SparseBigInt huge = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);
		assertFalse(huge.fitsInBigInteger());
		assertEquals(Integer.MAX_VALUE + 1L, huge.bitLength());
		assertEquals(1, huge.signum());
		assertEquals(2, huge.segmentCount());

		SparseBigInt minusOne = huge.subtract(SparseBigInt.ONE);
		assertEquals(1, minusOne.segmentCount());
		assertEquals(Integer.MAX_VALUE, minusOne.bitLength());
		assertEquals(huge, minusOne.add(SparseBigInt.ONE));
		assertEquals(huge.hashCode(), minusOne.add(SparseBigInt.ONE).hashCode());

		SparseBigInt negHuge = huge.negate();
		assertEquals(SparseBigInt.ZERO, huge.add(negHuge));
		assertEquals(SparseBigInt.of(512), huge.add(512).subtract(huge));
		assertEquals(512, huge.add(512).subtract(huge).intValueExact());
		assertEquals(SparseBigInt.powerOfTwo(2L * Integer.MAX_VALUE), SparseBigInt.of(4).pow(Integer.MAX_VALUE));

		// Compact scientific format at 2^2147483647: 8.8081e+646456992 (646456993d).
		String compact = huge.toCompactString();
		assertTrue(compact.startsWith("8.8081e+646456992"), "Unexpected compact format: " + compact);
		assertTrue(compact.contains("646456993d"), "Unexpected digit count: " + compact);

		// Compact binary serialization (< 64 bytes for 646 million decimal digits!).
		byte[] wire = huge.toCanonicalBytes();
		assertTrue(wire.length < 64, "Wire representation too large: " + wire.length);
		assertEquals(huge, SparseBigInt.fromCanonicalBytes(wire));
		assertEquals(minusOne, SparseBigInt.fromCanonicalBytes(minusOne.toCanonicalBytes()));
		assertEquals(negHuge, SparseBigInt.fromCanonicalBytes(negHuge.toCanonicalBytes()));

		// Netty ByteBuf roundtrip
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		huge.writeTo(buf);
		assertTrue(buf.readableBytes() < 64);
		assertEquals(huge, SparseBigInt.readFrom(buf));
	}

	@Test
	void parserEvaluatesExtremeSparseExpressionsAndRejectsDenseExplosions() {
		SparseBigInt twoPowIntMax = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);

		assertEquals(SparseBigDecimal.of(twoPowIntMax), BigCoordParser.parseSparseExpression("2^2147483647"));
		assertEquals(SparseBigDecimal.of(twoPowIntMax), BigCoordParser.parseSparseExpression("2^Integer.MAX_VALUE"));
		assertEquals(SparseBigDecimal.of(twoPowIntMax), BigCoordParser.parseSparseExpression("2**INT_MAX"));
		assertEquals(SparseBigDecimal.of(twoPowIntMax), BigCoordParser.parseSparseExpression("2^(2^31 - 1)"));
		assertEquals(SparseBigDecimal.of(twoPowIntMax), BigCoordParser.parseSparseExpression("0.5^(-2147483647)"));
		assertEquals(
			SparseBigDecimal.of(twoPowIntMax.subtract(SparseBigInt.ONE)),
			BigCoordParser.parseSparseExpression("2^2147483647 - 1")
		);
		assertEquals(
			SparseBigDecimal.of(twoPowIntMax, new BigDecimal("0.5")),
			BigCoordParser.parseSparseExpression("2^2147483647 + 0.5")
		);
		assertEquals(
			SparseBigDecimal.of(twoPowIntMax.negate()),
			BigCoordParser.parseSparseExpression("-2^2147483647")
		);
		assertEquals(
			SparseBigDecimal.of(SparseBigInt.powerOfTwo(2L * Integer.MAX_VALUE)),
			BigCoordParser.parseSparseExpression("4^2147483647")
		);
		assertEquals(
			SparseBigDecimal.of(SparseBigInt.of(3).shiftLeft(Integer.MAX_VALUE - 1L)),
			BigCoordParser.parseSparseExpression("1.5 * 2^2147483647")
		);
		assertEquals(
			SparseBigDecimal.of(SparseBigInt.powerOfTwo(Integer.MAX_VALUE - 4L)),
			BigCoordParser.parseSparseExpression("(2^2147483647) / 16")
		);

		// Relative tilde offset at 2^2147483647 preserves sub-block decimals cleanly.
		SparseBigDecimal anchor = SparseBigDecimal.of(twoPowIntMax, new BigDecimal("0.25"));
		assertEquals(
			SparseBigDecimal.of(twoPowIntMax.add(50), new BigDecimal("0.25")),
			BigCoordParser.parseSparseAxis("~50", anchor)
		);

		// Expression scanner separates trailing space and adjacent coordinates cleanly.
		String cmd = "2^2147483647 ~ ~";
		assertEquals("2^2147483647", cmd.substring(0, BigCoordParser.scanCoordinateExpressionEnd(cmd, 0)));
		String spacedSub = "2^2147483647 - 1 ~ ~";
		assertEquals("2^2147483647 - 1", spacedSub.substring(0, BigCoordParser.scanCoordinateExpressionEnd(spacedSub, 0)));

		// Non-power-of-two dense explosions fail fast without OOM.
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseSparseExpression("10^2147483647"));
		assertThrows(IllegalArgumentException.class, () -> BigCoordParser.parseSparseExpression("3^2147483647"));
	}

	@Test
	void originAnchorPayloadRegionNamingNbtAndDiagnosticsWorkAtTwoToIntMax(@TempDir Path tempDir) throws IOException {
		SparseBigInt twoPowIntMax = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);
		SparseVec3 target = new SparseVec3(
			SparseBigDecimal.of(twoPowIntMax.add(123), new BigDecimal("0.5")),
			SparseBigDecimal.of(96.25),
			SparseBigDecimal.of(twoPowIntMax.negate().subtract(SparseBigInt.of(46)), new BigDecimal("0.25"))
		);

		BigOriginAnchor origin = BigOriginAnchor.forTargetSparseWorldPosition(target);
		assertTrue(origin.isSparseOnly());
		assertFalse(origin.isZero());
		assertFalse(origin.shouldRebaseForSparseTarget(target));
		assertTrue(origin.isSparseWorldPosWithinSafeLocal(target));

		Vec3 local = origin.toLocalVec3(target);
		assertEquals(123.5, local.x, 1e-6);
		assertEquals(96.25, local.y, 1e-6);
		assertEquals(512.0 - 45.75, local.z, 1e-6);

		// Round-trip local -> real sparse world position is exact!
		SparseVec3 reconstructed = origin.toSparseWorldPos(local);
		assertEquals(target, reconstructed);

		// origin.dat v2 persistence roundtrip (< 128 bytes on disk)
		Path originFile = tempDir.resolve("origin.dat");
		origin.save(originFile);
		assertTrue(originFile.toFile().length() < 128, "origin.dat too large: " + originFile.toFile().length());
		BigOriginAnchor reloaded = BigOriginAnchor.load(originFile);
		assertEquals(origin, reloaded);

		// SyncWorldOriginPayload Netty roundtrip (< 256 bytes << 1 MiB limit)
		SyncWorldOriginPayload payload = SyncWorldOriginPayload.of(Level.OVERWORLD, origin);
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		SyncWorldOriginPayload.STREAM_CODEC.encode(buf, payload);
		assertTrue(buf.readableBytes() < 256, "Payload exceeded expected compact size: " + buf.readableBytes());
		SyncWorldOriginPayload decodedPayload = SyncWorldOriginPayload.STREAM_CODEC.decode(buf);
		assertEquals(origin, decodedPayload.toAnchor());

		// Region path naming uses compact SHA-256 hashed paths
		Path regionA = BigRegionFileNaming.resolveRegionPath(
			tempDir,
			origin.toWorldSparseRegionX(0),
			origin.sparseOriginRegionY(),
			origin.toWorldSparseRegionZ(0)
		);
		Path regionB = BigRegionFileNaming.resolveRegionPath(
			tempDir,
			origin.toWorldSparseRegionX(1),
			origin.sparseOriginRegionY(),
			origin.toWorldSparseRegionZ(0)
		);
		assertNotEquals(regionA, regionB);
		assertTrue(regionA.getFileName().toString().startsWith("r.h."));
		assertTrue(regionA.getFileName().toString().endsWith(".mca"));
		assertTrue(regionA.getFileName().toString().length() < 80);

		// ChunkNbtRebaser shifts chunks cleanly between two 2^2147483647-scale origins!
		BigOriginAnchor originShifted = BigOriginAnchor.ofSparseChunkOrigin(
			origin.sparseOriginChunkX().add(32),
			origin.sparseOriginChunkY(),
			origin.sparseOriginChunkZ()
		);
		CompoundTag chunkTag = new CompoundTag();
		chunkTag.putInt("xPos", 40);
		chunkTag.putInt("zPos", 5);
		ListTag blockEntities = new ListTag();
		CompoundTag chest = new CompoundTag();
		chest.putInt("x", 645);
		chest.putInt("z", 82);
		blockEntities.add(chest);
		chunkTag.put("block_entities", blockEntities);
		ListTag entities = new ListTag();
		CompoundTag pig = new CompoundTag();
		ListTag pigPos = new ListTag();
		pigPos.add(DoubleTag.valueOf(648.5));
		pigPos.add(DoubleTag.valueOf(70.0));
		pigPos.add(DoubleTag.valueOf(84.25));
		pig.put("Pos", pigPos);
		entities.add(pig);
		chunkTag.put("entities", entities);

		ChunkNbtRebaser.tagOnWrite(chunkTag, new ChunkPos(40, 5), origin);
		assertTrue(chunkTag.getByteArray(ChunkNbtRebaser.ORIGIN_X_SPARSE_TAG).isPresent());
		ChunkNbtRebaser.rebaseOnRead(chunkTag, new ChunkPos(8, 5), originShifted);
		assertEquals(8, chunkTag.getIntOr("xPos", -1));
		assertEquals(5, chunkTag.getIntOr("zPos", -1));
		assertEquals(645 - 512, chunkTag.getListOrEmpty("block_entities").getCompound(0).orElseThrow().getIntOr("x", 0));
		ListTag shiftedPos = chunkTag.getListOrEmpty("entities").getCompound(0).orElseThrow().getListOrEmpty("Pos");
		assertEquals(648.5 - 512.0, ((DoubleTag) shiftedPos.get(0)).doubleValue(), 1e-9);

		// VerticalFramePolicy handles Y = ±2^2147483647 cleanly
		BigOriginAnchor highSky = BigOriginAnchor.forTargetSparseWorldPosition(
			new SparseVec3(SparseBigDecimal.ZERO, SparseBigDecimal.of(twoPowIntMax), SparseBigDecimal.ZERO)
		);
		BigOriginAnchor deepVoid = BigOriginAnchor.forTargetSparseWorldPosition(
			new SparseVec3(SparseBigDecimal.ZERO, SparseBigDecimal.of(twoPowIntMax.negate()), SparseBigDecimal.ZERO)
		);
		assertEquals(VerticalFramePolicy.VerticalBand.HIGH_SKY, VerticalFramePolicy.classify(highSky));
		assertFalse(VerticalFramePolicy.shouldRenderClouds(highSky, 192.0F, 0.0));
		assertFalse(VerticalFramePolicy.shouldRenderWeather(highSky, 0.0));
		assertFalse(VerticalFramePolicy.isSkyOccludedAboveFrame(Level.OVERWORLD, highSky));
		assertFalse(VerticalFramePolicy.isCameraBelowMinY(highSky, -1000.0, -64));

		assertEquals(VerticalFramePolicy.VerticalBand.DEEP_UNDERGROUND, VerticalFramePolicy.classify(deepVoid));
		assertFalse(VerticalFramePolicy.shouldRenderClouds(deepVoid, 192.0F, 0.0));
		assertTrue(VerticalFramePolicy.isSkyOccludedAboveFrame(Level.OVERWORLD, deepVoid));
		assertTrue(VerticalFramePolicy.isCameraBelowMinY(deepVoid, 1000.0, -64));

		// Diagnostics & F3 HUD formatting stay fast & compact at 2^2147483647
		BigOriginManager.setServerOrigin(Level.OVERWORLD, origin);
		ChunkDiagnosticTracker.markServerRunning(true, Thread.currentThread());
		ChunkDiagnosticTracker.recordPlayerSparsePosition("Steve", Level.OVERWORLD, target, local.x, local.y, local.z, origin);
		long opId = ChunkDiagnosticTracker.beginChunkStep(Level.OVERWORLD, new ChunkPos(7, 29), ChunkStatus.FULL, null);
		String report = ChunkDiagnosticTracker.buildDiagnosticReport("EXTREME_2_POW_INT_MAX", 10);
		ChunkDiagnosticTracker.endChunkStep(opId, null, null);
		assertTrue(report.length() < 2048, "Diagnostic report unexpectedly large: " + report.length());
		assertTrue(report.contains("8.8081e+646456992"));
		assertTrue(DebugHudFormatter.formatSparseXYZ(target).contains("8.8081e+646456992"));
		assertTrue(DebugHudFormatter.formatSparseCubeLine(target).contains("[local 11 0 2]"));
		assertTrue(
			DebugHudFormatter.formatSparseLightLine(15, 15, 0, Optional.of(twoPowIntMax), false)
				.contains("8.8081e+646456992")
		);
	}
}
