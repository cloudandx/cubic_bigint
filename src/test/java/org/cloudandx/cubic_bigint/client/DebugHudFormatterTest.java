package org.cloudandx.cubic_bigint.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;

import org.cloudandx.cubic_bigint.coord.BigBlockPos;
import org.cloudandx.cubic_bigint.coord.BigVec3;
import org.junit.jupiter.api.Test;

class DebugHudFormatterTest {
	@Test
	void formatsNormalAndExtremeCoordinatesReadably() {
		BigVec3 normal = BigVec3.of(new BigDecimal("123.45678"), new BigDecimal("-64.123456"), BigDecimal.ZERO);
		assertEquals("123.457 / -64.12346 / 0", DebugHudFormatter.formatBigXYZ(normal));

		BigInteger huge = BigInteger.TEN.pow(100);
		String formattedHuge = DebugHudFormatter.formatInteger(huge, DebugHudFormatter.DEFAULT_MAX_PLAIN_DIGITS);
		assertTrue(formattedHuge.contains("101d"));
		assertTrue(formattedHuge.length() < 24);
	}

	@Test
	void formatsCubeAndLightTelemetryLines() {
		BigBlockPos pos = BigBlockPos.of(-1, 65, 32);
		assertEquals("-1 4 2 [local 15 1 0]", DebugHudFormatter.formatCubeLine(pos));

		assertEquals(
			"15 (15 sky, 0 block, top=64)",
			DebugHudFormatter.formatLightLine(15, 15, 0, Optional.of(BigInteger.valueOf(64)))
		);
		assertEquals(
			"14 (0 sky, 14 block, top=open)",
			DebugHudFormatter.formatLightLine(14, 0, 14, Optional.empty())
		);
	}
}
