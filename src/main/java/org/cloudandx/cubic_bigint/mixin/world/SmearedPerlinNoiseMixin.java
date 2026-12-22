package org.cloudandx.cubic_bigint.mixin.world;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.cloudandx.cubic_bigint.world.BigOriginManager;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Shifts SmearedPerlinNoise.addToVolume sample coordinates by the active origin offset using the
 * cached X/Z/Y gradient loop, fudge-Y smearing, and active FarLandsMode wrapping.
 */
@SuppressWarnings("deprecation")
@Mixin(SmearedPerlinNoise.class)
public abstract class SmearedPerlinNoiseMixin extends PerlinNoise {
	@Shadow
	private double computeFudgeY(double y, double fy) {
		throw new AssertionError();
	}

	protected SmearedPerlinNoiseMixin(RandomSource random) {
		super(random);
	}

	@Inject(method = "addToVolume", at = @At("HEAD"), cancellable = true)
	private void cubicBigInt$addToVolumeWithOrigin(
		DensityBuffer buffer,
		DensityVolume volume,
		double xzScale,
		double yScale,
		float amplitude,
		CallbackInfo ci
	) {
		BigOriginAnchor origin = BigOriginManager.currentVolumeNoiseOrigin();
		FarLandsMode mode = BigOriginManager.currentFarLandsMode();
		boolean hasOrigin = origin != null && !origin.isZero();
		if (!hasOrigin && mode != FarLandsMode.BETA_1_8) {
			return;
		}
		if (hasOrigin && (BigOriginManager.isVolumeNoiseForceExtreme()
			|| BigOriginManager.needsExtremeVolumePath(origin, volume, xzScale, yScale, mode))) {
			cubicBigInt$addToVolumeExtreme(buffer, volume, origin, xzScale, yScale, amplitude, mode);
			ci.cancel();
			return;
		}

		double ox = hasOrigin ? origin.noiseOffsetX() : 0.0;
		double oy = hasOrigin ? origin.noiseOffsetY() : 0.0;
		double oz = hasOrigin ? origin.noiseOffsetZ() : 0.0;

		float xz000 = 0.0F, xz100 = 0.0F, xz010 = 0.0F, xz110 = 0.0F;
		float xz001 = 0.0F, xz101 = 0.0F, xz011 = 0.0F, xz111 = 0.0F;
		float y000 = 0.0F, y100 = 0.0F, y010 = 0.0F, y110 = 0.0F;
		float y001 = 0.0F, y101 = 0.0F, y011 = 0.0F, y111 = 0.0F;

		int sizeX = volume.sizeX();
		int sizeY = volume.sizeY();
		int sizeZ = volume.sizeZ();
		int index = 0;

		for (int indexX = 0; indexX < sizeX; indexX++) {
			double x = BigOriginManager.wrapGradientCoordinate((volume.blockX(indexX) + ox) * xzScale, mode) + this.offsetX;
			int floorX = Mth.floor(x);
			float fx = (float) (x - (double) floorX);
			int p0 = this.permute(floorX);
			int p1 = this.permute(floorX + 1);
			float smoothX = Mth.smoothstep(fx);

			for (int indexZ = 0; indexZ < sizeZ; indexZ++) {
				double z = BigOriginManager.wrapGradientCoordinate((volume.blockZ(indexZ) + oz) * xzScale, mode) + this.offsetZ;
				int floorZ = Mth.floor(z);
				float fz = (float) (z - (double) floorZ);
				float smoothZ = Mth.smoothstep(fz);

				boolean hasCachedY = false;
				int lastFloorY = 0;
				for (int indexY = 0; indexY < sizeY; indexY++) {
					double rawY = (volume.blockY(indexY) + oy) * yScale;
					double y = BigOriginManager.wrapGradientCoordinateY(rawY, mode) + this.offsetY;
					int floorY = Mth.floor(y);
					double fracY = y - (double) floorY;
					float smoothY = Mth.smoothstep((float) fracY);

					if (!hasCachedY || lastFloorY != floorY) {
						int p00 = this.permute(p0 + floorY);
						int p01 = this.permute(p0 + floorY + 1);
						int p10 = this.permute(p1 + floorY);
						int p11 = this.permute(p1 + floorY + 1);

						GradientNoise.Gradient g000 = this.permuteToGrad(p00 + floorZ);
						xz000 = g000.dotXz(fx, fz);
						y000 = (float) g000.y();

						GradientNoise.Gradient g100 = this.permuteToGrad(p10 + floorZ);
						xz100 = g100.dotXz(fx - 1.0F, fz);
						y100 = (float) g100.y();

						GradientNoise.Gradient g010 = this.permuteToGrad(p01 + floorZ);
						xz010 = g010.dotXz(fx, fz);
						y010 = (float) g010.y();

						GradientNoise.Gradient g110 = this.permuteToGrad(p11 + floorZ);
						xz110 = g110.dotXz(fx - 1.0F, fz);
						y110 = (float) g110.y();

						GradientNoise.Gradient g001 = this.permuteToGrad(p00 + floorZ + 1);
						xz001 = g001.dotXz(fx, fz - 1.0F);
						y001 = (float) g001.y();

						GradientNoise.Gradient g101 = this.permuteToGrad(p10 + floorZ + 1);
						xz101 = g101.dotXz(fx - 1.0F, fz - 1.0F);
						y101 = (float) g101.y();

						GradientNoise.Gradient g011 = this.permuteToGrad(p01 + floorZ + 1);
						xz011 = g011.dotXz(fx, fz - 1.0F);
						y011 = (float) g011.y();

						GradientNoise.Gradient g111 = this.permuteToGrad(p11 + floorZ + 1);
						xz111 = g111.dotXz(fx - 1.0F, fz - 1.0F);
						y111 = (float) g111.y();

						lastFloorY = floorY;
						hasCachedY = true;
					}

					float fyFudged = (float) (fracY - this.computeFudgeY(rawY, fracY));
					float fyFudgedMinus1 = fyFudged - 1.0F;
					buffer.addTo(index, amplitude * Mth.lerp3(
						smoothX,
						smoothY,
						smoothZ,
						xz000 + y000 * fyFudged,
						xz100 + y100 * fyFudged,
						xz010 + y010 * fyFudgedMinus1,
						xz110 + y110 * fyFudgedMinus1,
						xz001 + y001 * fyFudged,
						xz101 + y101 * fyFudged,
						xz011 + y011 * fyFudgedMinus1,
						xz111 + y111 * fyFudgedMinus1
					));
					index++;
				}
			}
		}
		ci.cancel();
	}

	@Unique
	private void cubicBigInt$addToVolumeExtreme(
		DensityBuffer buffer,
		DensityVolume volume,
		BigOriginAnchor origin,
		double xzScale,
		double yScale,
		float amplitude,
		FarLandsMode mode
	) {
		SparseBigInt ox = origin.sparseOriginBlockX();
		SparseBigInt oy = origin.sparseOriginBlockY();
		SparseBigInt oz = origin.sparseOriginBlockZ();
		long axisExpShift = BigOriginManager.computeAxisExpShift(origin, mode);
		Long stackRefExp = BigOriginManager.currentVolumeNoiseRefExp();
		long originRefExp = stackRefExp != null
			? stackRefExp
			: BigOriginManager.computeOriginRefExp(origin, mode, axisExpShift);

		int sizeX = volume.sizeX();
		int sizeY = volume.sizeY();
		int sizeZ = volume.sizeZ();
		int index = 0;

		GradientNoise.Gradient g000 = null, g100 = null, g010 = null, g110 = null;
		GradientNoise.Gradient g001 = null, g101 = null, g011 = null, g111 = null;

		for (int indexX = 0; indexX < sizeX; indexX++) {
			BigOriginManager.ScaledAxisState ax = BigOriginManager.evaluateScaledAxis(
				ox, volume.blockX(indexX), xzScale, this.offsetX, mode, false, axisExpShift
			);
			int p0 = this.permute(ax.floor());
			int p1 = this.permute(ax.floor() + 1);

			for (int indexZ = 0; indexZ < sizeZ; indexZ++) {
				BigOriginManager.ScaledAxisState az = BigOriginManager.evaluateScaledAxis(
					oz, volume.blockZ(indexZ), xzScale, this.offsetZ, mode, false, axisExpShift
				);
				int floorZ = az.floor();
				boolean hasCachedY = false;
				int lastFloorY = 0;

				for (int indexY = 0; indexY < sizeY; indexY++) {
					BigOriginManager.ScaledAxisState ay = BigOriginManager.evaluateScaledAxis(
						oy, volume.blockY(indexY), yScale, this.offsetY, mode, true, axisExpShift
					);
					int floorY = ay.floor();
					if (!hasCachedY || lastFloorY != floorY) {
						int p00 = this.permute(p0 + floorY);
						int p01 = this.permute(p0 + floorY + 1);
						int p10 = this.permute(p1 + floorY);
						int p11 = this.permute(p1 + floorY + 1);

						g000 = this.permuteToGrad(p00 + floorZ);
						g100 = this.permuteToGrad(p10 + floorZ);
						g010 = this.permuteToGrad(p01 + floorZ);
						g110 = this.permuteToGrad(p11 + floorZ);
						g001 = this.permuteToGrad(p00 + floorZ + 1);
						g101 = this.permuteToGrad(p10 + floorZ + 1);
						g011 = this.permuteToGrad(p01 + floorZ + 1);
						g111 = this.permuteToGrad(p11 + floorZ + 1);

						lastFloorY = floorY;
						hasCachedY = true;
					}

					double fyM = ay.fM();
					long fyE = ay.fE();
					double fy1M = ay.f1M();
					long fy1E = ay.f1E();
					if (Double.isFinite(ay.rawFracY()) && Double.isFinite(ay.rawScaledCoord())) {
						double fyFudged = ay.rawFracY() - this.computeFudgeY(ay.rawScaledCoord(), ay.rawFracY());
						SparseBigInt.ScaledDouble fySd = SparseBigInt.ScaledDouble.fromDouble(fyFudged);
						SparseBigInt.ScaledDouble fy1Sd = SparseBigInt.ScaledDouble.fromDouble(fyFudged - 1.0);
						fyM = fySd.mantissa();
						fyE = fySd.exp2();
						fy1M = fy1Sd.mantissa();
						fy1E = fy1Sd.exp2();
					}

					long gE = Math.max(
						0L,
						Math.max(
							Math.max(ax.fE(), ax.f1E()),
							Math.max(Math.max(fyE, fy1E), Math.max(az.fE(), az.f1E()))
						)
					);
					double sx0 = BigOriginManager.scaleToExp(ax.fM(), ax.fE(), gE);
					double sx1 = BigOriginManager.scaleToExp(ax.f1M(), ax.f1E(), gE);
					double sy0 = BigOriginManager.scaleToExp(fyM, fyE, gE);
					double sy1 = BigOriginManager.scaleToExp(fy1M, fy1E, gE);
					double sz0 = BigOriginManager.scaleToExp(az.fM(), az.fE(), gE);
					double sz1 = BigOriginManager.scaleToExp(az.f1M(), az.f1E(), gE);

					SparseBigInt.ScaledDouble val = BigOriginManager.scaledLerp3(
						ax.smoothM(), ax.smoothE(),
						ay.smoothM(), ay.smoothE(),
						az.smoothM(), az.smoothE(),
						gE,
						g000.dot(sx0, sy0, sz0),
						g100.dot(sx1, sy0, sz0),
						g010.dot(sx0, sy1, sz0),
						g110.dot(sx1, sy1, sz0),
						g001.dot(sx0, sy0, sz1),
						g101.dot(sx1, sy0, sz1),
						g011.dot(sx0, sy1, sz1),
						g111.dot(sx1, sy1, sz1)
					);

					buffer.addTo(index, BigOriginManager.scaleVolumeNoiseToFloat(val, amplitude, originRefExp));
					index++;
				}
			}
		}
	}
}
