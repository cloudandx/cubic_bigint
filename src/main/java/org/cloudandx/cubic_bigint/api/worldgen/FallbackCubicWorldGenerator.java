package org.cloudandx.cubic_bigint.api.worldgen;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.resources.Identifier;
import org.cloudandx.cubic_bigint.coord.BigMath;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.light.SkyOcclusionProvider;

/**
 * Default 3D cube generator producing rolling surface terrain with deep stone below and open sky above.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class FallbackCubicWorldGenerator<B, M> implements CubicWorldGenerator<B, M> {
	public static final Identifier DEFAULT_ID = Identifier.fromNamespaceAndPath("cubic_bigint", "fallback");

	private static final double BASE_FREQUENCY = 1.0 / 96.0;
	private static final int FARLANDS_OVERFLOW_MASK = 0xFFFFFF;

	private final Identifier id;
	private final B airBlock;
	private final B surfaceBlock;
	private final B subsurfaceBlock;
	private final B stoneBlock;
	private final B deepStoneBlock;
	private final M defaultBiome;

	public FallbackCubicWorldGenerator(
		B airBlock,
		B surfaceBlock,
		B subsurfaceBlock,
		B stoneBlock,
		B deepStoneBlock,
		M defaultBiome
	) {
		this(DEFAULT_ID, airBlock, surfaceBlock, subsurfaceBlock, stoneBlock, deepStoneBlock, defaultBiome);
	}

	public FallbackCubicWorldGenerator(
		Identifier id,
		B airBlock,
		B surfaceBlock,
		B subsurfaceBlock,
		B stoneBlock,
		B deepStoneBlock,
		M defaultBiome
	) {
		this.id = Objects.requireNonNull(id, "id");
		this.airBlock = Objects.requireNonNull(airBlock, "airBlock");
		this.surfaceBlock = Objects.requireNonNull(surfaceBlock, "surfaceBlock");
		this.subsurfaceBlock = Objects.requireNonNull(subsurfaceBlock, "subsurfaceBlock");
		this.stoneBlock = Objects.requireNonNull(stoneBlock, "stoneBlock");
		this.deepStoneBlock = Objects.requireNonNull(deepStoneBlock, "deepStoneBlock");
		this.defaultBiome = Objects.requireNonNull(defaultBiome, "defaultBiome");
	}

	@Override
	public Identifier id() {
		return id;
	}

	@Override
	public void generateTerrain(CubeData<B, M> cube, CubicGeneratorContext context) {
		Objects.requireNonNull(cube, "cube");
		Objects.requireNonNull(context, "context");

		cube.fillBiomes(defaultBiome);

		CubePos cubePos = cube.pos();
		BigInteger minX = cubePos.minBlockX();
		BigInteger minY = cubePos.minBlockY();
		BigInteger maxY = cubePos.maxBlockY();
		BigInteger minZ = cubePos.minBlockZ();

		NoiseControlConfig config = context.noiseConfig();
		long maxPossibleSurface = config.baseSurfaceY() + (long) Math.ceil(config.heightAmplitude()) + 2L;
		long minPossibleSurface = config.baseSurfaceY() - (long) Math.ceil(config.heightAmplitude()) - 6L;

		// Skip noise sampling when the entire cube is above or below terrain bounds.
		if (minY.compareTo(BigInteger.valueOf(maxPossibleSurface)) > 0) {
			cube.fillBlocks(airBlock);
			return;
		}
		if (maxY.compareTo(BigInteger.valueOf(minPossibleSurface)) < 0) {
			cube.fillBlocks(maxY.signum() < 0 ? deepStoneBlock : stoneBlock);
			return;
		}

		long[] surfaceYs = computeCubeSurfaceYs(minX, minZ, context);
		long minYLong = minY.longValue();
		for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
			for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
				long surfaceY = surfaceYs[(lz << 4) | lx];
				for (int ly = 0; ly < BigMath.CUBE_SIZE; ly++) {
					long worldY = minYLong + ly;
					B state;
					if (worldY > surfaceY) {
						state = airBlock;
					} else if (worldY == surfaceY) {
						state = surfaceBlock;
					} else {
						long depth = surfaceY - worldY;
						if (depth <= 3L) {
							state = subsurfaceBlock;
						} else if (worldY < 0L) {
							state = deepStoneBlock;
						} else {
							state = stoneBlock;
						}
					}
					cube.setBlock(lx, ly, lz, state);
				}
			}
		}
	}

	private static long[] computeCubeSurfaceYs(BigInteger minX, BigInteger minZ, CubicGeneratorContext context) {
		NoiseControlConfig config = context.noiseConfig();
		long[] out = new long[256];
		if (config.allowFarLands()) {
			for (int lz = 0; lz < BigMath.CUBE_SIZE; lz++) {
				BigInteger worldZ = minZ.add(BigInteger.valueOf(lz));
				for (int lx = 0; lx < BigMath.CUBE_SIZE; lx++) {
					BigInteger worldX = minX.add(BigInteger.valueOf(lx));
					double sample = sampleTerrainNoise(worldX, worldZ, context.worldSeed(), config);
					double clamped = Math.max(-1.0, Math.min(1.0, sample));
					out[(lz << 4) | lx] = config.baseSurfaceY() + Math.round(clamped * config.heightAmplitude());
				}
			}
			return out;
		}

		// Run BigInteger floor-div once per octave per axis instead of per column.
		double[] sums = new double[256];
		double amplitude = 1.0;
		double maxAmplitude = 0.0;
		double frequency = BASE_FREQUENCY * config.horizontalScale();
		long worldSeed = context.worldSeed();

		for (int octave = 0; octave < config.octaves(); octave++) {
			long octaveSeed = mix64(worldSeed + octave * 0x9E3779B97F4A7C15L);
			long cellSize = Math.max(1L, Math.round(1.0 / frequency));
			BigInteger cellStep = BigInteger.valueOf(cellSize);

			BigInteger[] baseX = floorDivMod(minX, cellStep);
			BigInteger[] baseZ = floorDivMod(minZ, cellStep);
			BigInteger baseCx = baseX[0];
			BigInteger baseCz = baseZ[0];
			long baseRemX = baseX[1].longValue();
			long baseRemZ = baseZ[1].longValue();

			int maxQx = (int) ((baseRemX + 15L) / cellSize);
			int maxQz = (int) ((baseRemZ + 15L) / cellSize);
			long[] hx = new long[maxQx + 2];
			long[] hz = new long[maxQz + 2];
			for (int q = 0; q <= maxQx + 1; q++) {
				BigInteger cx = q == 0 ? baseCx : baseCx.add(BigInteger.valueOf(q));
				hx[q] = hashBigInt(cx, octaveSeed);
			}
			long zSeed = octaveSeed ^ 0xBF58476D1CE4E5B9L;
			for (int q = 0; q <= maxQz + 1; q++) {
				BigInteger cz = q == 0 ? baseCz : baseCz.add(BigInteger.valueOf(q));
				hz[q] = hashBigInt(cz, zSeed);
			}

			int[] qxForLx = new int[16];
			double[] fxForLx = new double[16];
			for (int lx = 0; lx < 16; lx++) {
				long rx = baseRemX + lx;
				int qx = (int) (rx / cellSize);
				qxForLx[lx] = qx;
				fxForLx[lx] = (double) (rx - qx * cellSize) / (double) cellSize;
			}

			for (int lz = 0; lz < 16; lz++) {
				long rz = baseRemZ + lz;
				int qz = (int) (rz / cellSize);
				double fz = (double) (rz - qz * cellSize) / (double) cellSize;
				long hz0 = hz[qz];
				long hz1 = hz[qz + 1];
				int rowOffset = lz << 4;
				for (int lx = 0; lx < 16; lx++) {
					int qx = qxForLx[lx];
					long hx0 = hx[qx];
					long hx1 = hx[qx + 1];
					double n = bilerpNoise(
						combineHashes(hx0, hz0),
						combineHashes(hx1, hz0),
						combineHashes(hx0, hz1),
						combineHashes(hx1, hz1),
						fxForLx[lx],
						fz
					);
					sums[rowOffset | lx] += n * amplitude;
				}
			}

			maxAmplitude += amplitude;
			amplitude *= 0.5;
			frequency *= 2.0;
		}

		for (int i = 0; i < 256; i++) {
			double sample = maxAmplitude > 0.0 ? sums[i] / maxAmplitude : 0.0;
			double clamped = Math.max(-1.0, Math.min(1.0, sample));
			out[i] = config.baseSurfaceY() + Math.round(clamped * config.heightAmplitude());
		}
		return out;
	}

	@Override
	public SkyOcclusionProvider skyOcclusionProvider(CubicGeneratorContext context) {
		Objects.requireNonNull(context, "context");
		return (blockX, blockZ) -> Optional.of(computeSurfaceY(blockX, blockZ, context));
	}

	/**
	 * Computes the surface Y coordinate for column (blockX, blockZ).
	 */
	public BigInteger computeSurfaceY(BigInteger blockX, BigInteger blockZ, CubicGeneratorContext context) {
		NoiseControlConfig config = context.noiseConfig();
		double sample = sampleTerrainNoise(blockX, blockZ, context.worldSeed(), config);
		double clamped = Math.max(-1.0, Math.min(1.0, sample));
		long offset = Math.round(clamped * config.heightAmplitude());
		return BigInteger.valueOf(config.baseSurfaceY() + offset);
	}

	private static double sampleTerrainNoise(
		BigInteger blockX,
		BigInteger blockZ,
		long seed,
		NoiseControlConfig config
	) {
		double sum = 0.0;
		double amplitude = 1.0;
		double maxAmplitude = 0.0;
		double frequency = BASE_FREQUENCY * config.horizontalScale();

		for (int octave = 0; octave < config.octaves(); octave++) {
			long octaveSeed = mix64(seed + octave * 0x9E3779B97F4A7C15L);
			double n = config.allowFarLands()
				? sampleFarLandsRaw2D(blockX, blockZ, frequency, octaveSeed)
				: sampleExactBigInt2D(blockX, blockZ, frequency, octaveSeed);
			sum += n * amplitude;
			maxAmplitude += amplitude;
			amplitude *= 0.5;
			frequency *= 2.0;
		}
		return maxAmplitude > 0.0 ? sum / maxAmplitude : 0.0;
	}

	// Raw double sampling so extreme coordinates exhibit FarLands overflow.
	private static double sampleFarLandsRaw2D(
		BigInteger blockX,
		BigInteger blockZ,
		double frequency,
		long seed
	) {
		double sx = blockX.doubleValue() * frequency;
		double sz = blockZ.doubleValue() * frequency;

		int ix = (int) Math.floor(sx);
		int iz = (int) Math.floor(sz);
		double fx = clampUnit(sx - Math.floor(sx));
		double fz = clampUnit(sz - Math.floor(sz));

		return bilerpNoise(
			hash2D(ix & FARLANDS_OVERFLOW_MASK, iz & FARLANDS_OVERFLOW_MASK, seed),
			hash2D((ix + 1) & FARLANDS_OVERFLOW_MASK, iz & FARLANDS_OVERFLOW_MASK, seed),
			hash2D(ix & FARLANDS_OVERFLOW_MASK, (iz + 1) & FARLANDS_OVERFLOW_MASK, seed),
			hash2D((ix + 1) & FARLANDS_OVERFLOW_MASK, (iz + 1) & FARLANDS_OVERFLOW_MASK, seed),
			fx,
			fz
		);
	}

	// Exact value noise over BigInteger lattice cells.
	private static double sampleExactBigInt2D(
		BigInteger blockX,
		BigInteger blockZ,
		double frequency,
		long seed
	) {
		long cellSize = Math.max(1L, Math.round(1.0 / frequency));
		BigInteger cellStep = BigInteger.valueOf(cellSize);

		BigInteger[] divX = floorDivMod(blockX, cellStep);
		BigInteger[] divZ = floorDivMod(blockZ, cellStep);
		BigInteger cx = divX[0];
		BigInteger cz = divZ[0];
		double fx = divX[1].doubleValue() / (double) cellSize;
		double fz = divZ[1].doubleValue() / (double) cellSize;

		return bilerpNoise(
			hashBig2D(cx, cz, seed),
			hashBig2D(cx.add(BigInteger.ONE), cz, seed),
			hashBig2D(cx, cz.add(BigInteger.ONE), seed),
			hashBig2D(cx.add(BigInteger.ONE), cz.add(BigInteger.ONE), seed),
			fx,
			fz
		);
	}

	private static BigInteger[] floorDivMod(BigInteger value, BigInteger divisor) {
		BigInteger[] qr = value.divideAndRemainder(divisor);
		if (qr[1].signum() < 0) {
			qr[0] = qr[0].subtract(BigInteger.ONE);
			qr[1] = qr[1].add(divisor);
		}
		return qr;
	}

	private static double bilerpNoise(double c00, double c10, double c01, double c11, double fx, double fz) {
		double u = smoothstep(fx);
		double v = smoothstep(fz);
		double x0 = c00 + (c10 - c00) * u;
		double x1 = c01 + (c11 - c01) * u;
		return x0 + (x1 - x0) * v;
	}

	private static double smoothstep(double t) {
		return t * t * (3.0 - 2.0 * t);
	}

	private static double clampUnit(double t) {
		return Math.max(0.0, Math.min(1.0, t));
	}

	private static double hash2D(int x, int z, long seed) {
		long h = mix64(seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xBF58476D1CE4E5B9L));
		return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
	}

	private static double hashBig2D(BigInteger x, BigInteger z, long seed) {
		long hx = hashBigInt(x, seed);
		long hz = hashBigInt(z, seed ^ 0xBF58476D1CE4E5B9L);
		return combineHashes(hx, hz);
	}

	private static double combineHashes(long hx, long hz) {
		long h = mix64(hx ^ Long.rotateLeft(hz, 27));
		return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
	}

	private static long hashBigInt(BigInteger value, long seed) {
		int bits = value.bitLength();
		long lo = value.longValue();
		long h = mix64(seed ^ lo ^ ((long) bits << 32) ^ (value.signum() * 0x9E3779B97F4A7C15L));
		if (bits > 63) {
			h = mix64(h ^ value.shiftRight(64).longValue());
			if (bits > 128) {
				h = mix64(h ^ value.shiftRight(bits - 64).longValue());
			}
		}
		return h;
	}

	private static long mix64(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
