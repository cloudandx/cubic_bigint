package org.cloudandx.cubic_bigint.world;

import java.util.Objects;
import java.util.function.Supplier;

import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Interval;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.cloudandx.cubic_bigint.mc.CubicOriginAwareVolumeNoise;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;

/**
 * Wraps a vanilla Noise sampler to offset evaluations by the dimension's active BigOriginAnchor.
 */
public final class OriginShiftedNoise implements Noise {
	private static final boolean VOLUME_MIXIN_ACTIVE =
		CubicOriginAwareVolumeNoise.class.isAssignableFrom(PerlinNoise.class);

	private final Noise delegate;
	private final Supplier<BigOriginAnchor> originSupplier;

	public OriginShiftedNoise(Noise delegate, Supplier<BigOriginAnchor> originSupplier) {
		this.delegate = Objects.requireNonNull(delegate, "delegate");
		this.originSupplier = Objects.requireNonNull(originSupplier, "originSupplier");
	}

	public static Noise wrap(Noise delegate, ResourceKey<Level> dimension) {
		if (delegate instanceof OriginShiftedNoise) {
			return delegate;
		}
		return new OriginShiftedNoise(delegate, () -> BigOriginManager.getServerOrigin(dimension));
	}

	public Noise delegate() {
		return this.delegate;
	}

	public BigOriginAnchor currentOrigin() {
		return this.originSupplier.get();
	}

	@Override
	public Interval range() {
		return this.delegate.range();
	}

	@Override
	public float get(double x, double y) {
		BigOriginAnchor origin = this.originSupplier.get();
		if (origin.isZero()) {
			return this.delegate.get(x, y);
		}
		double ox = origin.noiseOffsetX();
		double oz = origin.noiseOffsetZ();
		if (Double.isFinite(ox) && Double.isFinite(oz)) {
			double sx = x + ox;
			double sz = y + oz;
			if (Double.isFinite(sx) && Double.isFinite(sz)) {
				float val = this.delegate.get(sx, sz);
				if (Float.isFinite(val)) {
					return val;
				}
			}
		}
		FarLandsMode mode = BigOriginManager.currentFarLandsMode();
		double safeX = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockX(), x, 1.0, mode, false);
		double safeZ = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockZ(), y, 1.0, mode, false);
		float fallback = this.delegate.get(safeX, safeZ);
		return Float.isFinite(fallback) ? fallback : 0.0F;
	}

	@Override
	public float get(double x, double y, double z) {
		BigOriginAnchor origin = this.originSupplier.get();
		if (origin.isZero()) {
			return this.delegate.get(x, y, z);
		}
		double ox = origin.noiseOffsetX();
		double oy = origin.noiseOffsetY();
		double oz = origin.noiseOffsetZ();
		if (Double.isFinite(ox) && Double.isFinite(oy) && Double.isFinite(oz)) {
			double sx = x + ox;
			double sy = y + oy;
			double sz = z + oz;
			if (Double.isFinite(sx) && Double.isFinite(sy) && Double.isFinite(sz)) {
				float val = this.delegate.get(sx, sy, sz);
				if (Float.isFinite(val)) {
					return val;
				}
			}
		}
		FarLandsMode mode = BigOriginManager.currentFarLandsMode();
		double safeX = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockX(), x, 1.0, mode, false);
		double safeY = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockY(), y, 1.0, mode, true);
		double safeZ = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockZ(), z, 1.0, mode, false);
		float fallback = this.delegate.get(safeX, safeY, safeZ);
		return Float.isFinite(fallback) ? fallback : 0.0F;
	}

	@Override
	public void addToVolume(
		DensityBuffer buffer,
		DensityVolume volume,
		double xzScale,
		double yScale,
		float amplitude
	) {
		BigOriginAnchor origin = this.originSupplier.get();
		if (origin.isZero()) {
			this.delegate.addToVolume(buffer, volume, xzScale, yScale, amplitude);
			return;
		}
		if (VOLUME_MIXIN_ACTIVE && (this.delegate instanceof NoiseStack || this.delegate instanceof PerlinNoise)) {
			FarLandsMode mode = BigOriginManager.currentFarLandsMode();
			boolean forceExtreme = BigOriginManager.needsExtremeVolumePath(origin, volume, xzScale, yScale, mode);
			long stackRefExp = forceExtreme
				? BigOriginManager.computeStackVolumeRefExp(origin, volume, xzScale, yScale, mode)
				: 0L;
			BigOriginManager.VolumeNoiseState previous = BigOriginManager.pushVolumeNoiseState(origin, forceExtreme, stackRefExp);
			try {
				this.delegate.addToVolume(buffer, volume, xzScale, yScale, amplitude);
			} finally {
				BigOriginManager.restoreVolumeNoiseState(previous);
			}
			return;
		}
		double ox = origin.noiseOffsetX();
		double oy = origin.noiseOffsetY();
		double oz = origin.noiseOffsetZ();
		boolean finiteOffsets = Double.isFinite(ox) && Double.isFinite(oy) && Double.isFinite(oz);
		FarLandsMode mode = BigOriginManager.currentFarLandsMode();
		int index = 0;
		for (int indexX = 0; indexX < volume.sizeX(); indexX++) {
			int bx = volume.blockX(indexX);
			double x = finiteOffsets ? (bx + ox) * xzScale : Double.NaN;
			for (int indexZ = 0; indexZ < volume.sizeZ(); indexZ++) {
				int bz = volume.blockZ(indexZ);
				double z = finiteOffsets ? (bz + oz) * xzScale : Double.NaN;
				for (int indexY = 0; indexY < volume.sizeY(); indexY++) {
					int by = volume.blockY(indexY);
					double y = finiteOffsets ? (by + oy) * yScale : Double.NaN;
					float sample = (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z))
						? this.delegate.get(x, y, z)
						: Float.NaN;
					if (!Float.isFinite(sample)) {
						double sx = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockX(), bx, xzScale, mode, false);
						double sy = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockY(), by, yScale, mode, true);
						double sz = BigOriginManager.safeSingleSampleCoord(origin.sparseOriginBlockZ(), bz, xzScale, mode, false);
						sample = this.delegate.get(sx, sy, sz);
					}
					if (Float.isFinite(sample)) {
						buffer.addTo(index, amplitude * sample);
					}
					index++;
				}
			}
		}
	}
}
