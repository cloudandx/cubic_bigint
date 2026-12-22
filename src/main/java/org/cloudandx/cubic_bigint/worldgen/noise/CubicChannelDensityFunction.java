package org.cloudandx.cubic_bigint.worldgen.noise;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * DensityFunction wrapper that rescales input coordinates and applies factor/offset to a NoiseRouter channel.
 */
public record CubicChannelDensityFunction(
	DensityFunction input,
	boolean enabled,
	float scaleX,
	float scaleY,
	float scaleZ,
	float factor,
	float offset
) implements DensityFunction {
	public static final MapCodec<CubicChannelDensityFunction> CODEC = RecordCodecBuilder.mapCodec(instance ->
		instance.group(
			DensityFunction.CODEC.fieldOf("input").forGetter(CubicChannelDensityFunction::input),
			Codec.BOOL.optionalFieldOf("enabled", true).forGetter(CubicChannelDensityFunction::enabled),
			Codec.FLOAT.optionalFieldOf("scale_x", 1.0F).forGetter(CubicChannelDensityFunction::scaleX),
			Codec.FLOAT.optionalFieldOf("scale_y", 1.0F).forGetter(CubicChannelDensityFunction::scaleY),
			Codec.FLOAT.optionalFieldOf("scale_z", 1.0F).forGetter(CubicChannelDensityFunction::scaleZ),
			Codec.FLOAT.optionalFieldOf("factor", 1.0F).forGetter(CubicChannelDensityFunction::factor),
			Codec.FLOAT.optionalFieldOf("offset", 0.0F).forGetter(CubicChannelDensityFunction::offset)
		).apply(instance, CubicChannelDensityFunction::new)
	);

	public boolean isIdentity() {
		return this.enabled
			&& Math.abs(this.scaleX - 1.0F) < 1.0e-6F
			&& Math.abs(this.scaleY - 1.0F) < 1.0e-6F
			&& Math.abs(this.scaleZ - 1.0F) < 1.0e-6F
			&& Math.abs(this.factor - 1.0F) < 1.0e-6F
			&& Math.abs(this.offset) < 1.0e-6F;
	}

	@Override
	public DensitySampler compileSampler(CompileContext context) {
		if (!this.enabled) {
			float constant = this.offset;
			return new DensitySampler() {
				@Override
				public void sampleVolume(SamplerContext samplerContext, DensityBuffer buffer, DensityVolume volume) {
					buffer.fill(constant);
				}

				@Override
				public float sampleValue(SamplerContext samplerContext, int x, int y, int z) {
					return constant;
				}
			};
		}

		DensitySampler child = this.input.compileSampler(context);
		boolean identityScale = Math.abs(this.scaleX - 1.0F) < 1.0e-6F
			&& Math.abs(this.scaleY - 1.0F) < 1.0e-6F
			&& Math.abs(this.scaleZ - 1.0F) < 1.0e-6F;
		float sx = this.scaleX;
		float sy = this.scaleY;
		float sz = this.scaleZ;
		float fac = this.factor;
		float off = this.offset;

		return new DensitySampler() {
			@Override
			public void sampleVolume(SamplerContext samplerContext, DensityBuffer buffer, DensityVolume volume) {
				if (identityScale) {
					child.sampleVolume(samplerContext, buffer, volume);
					float[] values = buffer.asArrayUnsafe();
					int count = volume.size();
					for (int i = 0; i < count; i++) {
						values[i] = values[i] * fac + off;
					}
					return;
				}
				int index = 0;
				for (int ix = 0; ix < volume.sizeX(); ix++) {
					int bx = Math.round(volume.blockX(ix) * sx);
					for (int iz = 0; iz < volume.sizeZ(); iz++) {
						int bz = Math.round(volume.blockZ(iz) * sz);
						for (int iy = 0; iy < volume.sizeY(); iy++) {
							int by = Math.round(volume.blockY(iy) * sy);
							buffer.set(index, child.sampleValue(samplerContext, bx, by, bz) * fac + off);
							index++;
						}
					}
				}
			}

			@Override
			public float sampleValue(SamplerContext samplerContext, int x, int y, int z) {
				int bx = identityScale ? x : Math.round(x * sx);
				int by = identityScale ? y : Math.round(y * sy);
				int bz = identityScale ? z : Math.round(z * sz);
				return child.sampleValue(samplerContext, bx, by, bz) * fac + off;
			}
		};
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		DensityFunction rewritten = rule.rewrite(this.input);
		if (rewritten == this.input) {
			return this;
		}
		return new CubicChannelDensityFunction(
			rewritten,
			this.enabled,
			this.scaleX,
			this.scaleY,
			this.scaleZ,
			this.factor,
			this.offset
		);
	}

	@Override
	public Interval range() {
		if (!this.enabled) {
			return Interval.ofExact(this.offset);
		}
		Interval base = this.input.range();
		return Interval.add(Interval.mul(base, Interval.ofExact(this.factor)), Interval.ofExact(this.offset));
	}

	@Override
	public int domainAxes() {
		return this.enabled ? this.input.domainAxes() : DensityFunction.NO_AXES;
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		return CODEC;
	}
}
