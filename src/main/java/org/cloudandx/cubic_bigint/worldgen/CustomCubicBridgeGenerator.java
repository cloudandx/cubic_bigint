package org.cloudandx.cubic_bigint.worldgen;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.api.worldgen.CubicGeneratorContext;
import org.cloudandx.cubic_bigint.api.worldgen.CubicWorldGenerator;
import org.cloudandx.cubic_bigint.coord.CubePos;
import org.cloudandx.cubic_bigint.cube.CubeData;
import org.cloudandx.cubic_bigint.light.SkyOcclusionProvider;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;

/**
 * CubicWorldGenerator adapter that populates 16x16x16 CubeData instances using CustomCubicSettings.
 */
public final class CustomCubicBridgeGenerator implements CubicWorldGenerator<BlockState, ResourceKey<Biome>> {
	public static final Identifier ID = CubicBigInt.id("custom_cubic");

	private final CustomCubicSettings settings;

	public CustomCubicBridgeGenerator(CustomCubicSettings settings) {
		this.settings = Objects.requireNonNull(settings, "settings");
	}

	@Override
	public Identifier id() {
		return ID;
	}

	@Override
	public SkyOcclusionProvider skyOcclusionProvider(CubicGeneratorContext context) {
		long approxSurface = Math.round(this.settings.heightOffset);
		return (blockX, blockZ) -> Optional.of(BigInteger.valueOf(approxSurface));
	}

	@Override
	public void generateTerrain(CubeData<BlockState, ResourceKey<Biome>> cube, CubicGeneratorContext context) {
		cube.fillBiomes(Biomes.PLAINS);
		CubicTerrainSampler sampler = new CubicTerrainSampler(
			this.settings.resolveBigSeed(context.worldSeed()),
			this.settings
		);
		CubePos pos = cube.pos();
		BigInteger minX = pos.minBlockX();
		BigInteger minY = pos.minBlockY();
		BigInteger minZ = pos.minBlockZ();

		double[] base = new double[25];
		double[] var = new double[25];
		for (int i = 0; i < 25; i++) {
			base[i] = 0.125;
			var[i] = 0.2;
		}
		double[] lattice = sampler.sampleChunkLattice(minX, minY, minZ, 16, base, var);
		int sizeY = 3; // 16 / 8 + 1
		BlockState fluid = this.settings.lavaOceans ? Blocks.LAVA.defaultBlockState() : this.settings.noiseRouter.defaultFluid();
		BigInteger waterY = BigInteger.valueOf((long) Math.floor(this.settings.waterLevel));

		for (int cellY = 0; cellY < 2; cellY++) {
			for (int subY = 0; subY < 8; subY++) {
				int ly = (cellY << 3) + subY;
				double ty = subY * 0.125;
				BigInteger wy = minY.add(BigInteger.valueOf(ly));
				boolean belowWater = wy.compareTo(waterY) <= 0;
				boolean belowZero = wy.signum() < 0;

				for (int cellX = 0; cellX < 4; cellX++) {
					for (int cellZ = 0; cellZ < 4; cellZ++) {
						int i00 = (cellX * 5 + cellZ) * sizeY + cellY;
						int i10 = ((cellX + 1) * 5 + cellZ) * sizeY + cellY;
						int i01 = (cellX * 5 + (cellZ + 1)) * sizeY + cellY;
						int i11 = ((cellX + 1) * 5 + (cellZ + 1)) * sizeY + cellY;

						double d00 = lattice[i00] + (lattice[i00 + 1] - lattice[i00]) * ty;
						double d10 = lattice[i10] + (lattice[i10 + 1] - lattice[i10]) * ty;
						double d01 = lattice[i01] + (lattice[i01 + 1] - lattice[i01]) * ty;
						double d11 = lattice[i11] + (lattice[i11 + 1] - lattice[i11]) * ty;

						for (int subX = 0; subX < 4; subX++) {
							double tx = subX * 0.25;
							double dx0 = d00 + (d10 - d00) * tx;
							double dx1 = d01 + (d11 - d01) * tx;
							int lx = (cellX << 2) + subX;
							for (int subZ = 0; subZ < 4; subZ++) {
								double density = dx0 + (dx1 - dx0) * (subZ * 0.25);
								int lz = (cellZ << 2) + subZ;
								BlockState state;
								if (density > 0.0) {
									state = belowZero ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState();
								} else {
									state = belowWater ? fluid : Blocks.AIR.defaultBlockState();
								}
								cube.setBlock(lx, ly, lz, state);
							}
						}
					}
				}
			}
		}
	}
}
