package org.cloudandx.cubic_bigint.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BigRegionFileNamingTest {
	@Test
	void keepsStandardRegionFilenamesWithinSafeLengthAndHashesExtremeCoordinates(@TempDir Path tempDir) throws Exception {
		Path normal = BigRegionFileNaming.resolveRegionPath(tempDir, BigInteger.valueOf(4_194_304L), BigInteger.valueOf(-1L));
		assertEquals(tempDir.resolve("r.4194304.-1.mca"), normal);

		// Reproduces X = +10^500, Z = -10^500 region coordinates that exceeded Windows 255-char filename limits.
		BigInteger rx500 = BigInteger.TEN.pow(500).shiftRight(9);
		BigInteger rz500 = BigInteger.TEN.pow(500).negate().shiftRight(9);
		Path hashed500 = BigRegionFileNaming.resolveRegionPath(tempDir, rx500, rz500);
		Path hashed500Neighbor = BigRegionFileNaming.resolveRegionPath(tempDir, rx500.add(BigInteger.ONE), rz500);

		assertNotEquals(hashed500, hashed500Neighbor);
		assertTrue(hashed500.getFileName().toString().length() <= 80,
			"Hashed filename must remain well below 255-char OS limits: " + hashed500.getFileName());

		// Verify real OS filesystem creation & round-trip at 10^500 and 10^5000.
		Files.createDirectories(hashed500.getParent());
		Files.writeString(hashed500, "ok-500");
		assertEquals("ok-500", Files.readString(hashed500));

		BigInteger rx5000 = BigInteger.TEN.pow(5000).shiftRight(9);
		Path hashed5000 = BigRegionFileNaming.resolveRegionPath(tempDir, rx5000, rx5000.negate());
		assertTrue(hashed5000.getFileName().toString().length() <= 80);
		Files.createDirectories(hashed5000.getParent());
		Files.writeString(hashed5000, "ok-5000");
		assertEquals("ok-5000", Files.readString(hashed5000));
	}

	@Test
	void partitionsNonZeroVerticalRegionLayersAwayFromSurface(@TempDir Path tempDir) throws Exception {
		BigInteger rx = BigInteger.valueOf(4_194_304L);
		BigInteger rz = BigInteger.valueOf(4_194_303L);
		BigInteger highRy = BigInteger.valueOf(4_194_303L);
		BigInteger deepRy = BigInteger.valueOf(-4_194_304L);

		Path surface = BigRegionFileNaming.resolveRegionPath(tempDir, rx, BigInteger.ZERO, rz);
		Path highSky = BigRegionFileNaming.resolveRegionPath(tempDir, rx, highRy, rz);
		Path deepUnderground = BigRegionFileNaming.resolveRegionPath(tempDir, rx, deepRy, rz);

		assertEquals(tempDir.resolve("r.4194304.4194303.mca"), surface);
		assertEquals(tempDir.resolve("y.4194303").resolve("r.4194304.4194303.mca"), highSky);
		assertEquals(tempDir.resolve("y.-4194304").resolve("r.4194304.4194303.mca"), deepUnderground);
		assertNotEquals(surface, highSky);
		assertNotEquals(surface, deepUnderground);
		assertNotEquals(highSky, deepUnderground);

		assertNotEquals(BigRegionFileNaming.cacheKey(rx, BigInteger.ZERO, rz), BigRegionFileNaming.cacheKey(rx, highRy, rz));
		assertNotEquals(BigRegionFileNaming.cacheKey(rx, highRy, rz), BigRegionFileNaming.cacheKey(rx, deepRy, rz));

		// Extreme vertical Y = ±10^500 hashes safely under big/<bucket>/r.h.<64-hex>.mca with no collisions.
		BigInteger ry500 = BigInteger.TEN.pow(500).shiftRight(9);
		Path extremeHighY = BigRegionFileNaming.resolveRegionPath(tempDir, BigInteger.ZERO, ry500, BigInteger.ZERO);
		Path extremeDeepY = BigRegionFileNaming.resolveRegionPath(tempDir, BigInteger.ZERO, ry500.negate(), BigInteger.ZERO);
		Path extremeSurface = BigRegionFileNaming.resolveRegionPath(tempDir, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);

		assertNotEquals(extremeHighY, extremeDeepY);
		assertNotEquals(extremeHighY, extremeSurface);
		assertTrue(extremeHighY.getFileName().toString().length() <= 80);
		assertTrue(extremeDeepY.getFileName().toString().length() <= 80);

		Files.createDirectories(extremeHighY.getParent());
		Files.writeString(extremeHighY, "sky-500");
		assertEquals("sky-500", Files.readString(extremeHighY));
	}
}
