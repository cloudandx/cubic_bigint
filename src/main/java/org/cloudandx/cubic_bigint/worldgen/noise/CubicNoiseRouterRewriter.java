package org.cloudandx.cubic_bigint.worldgen.noise;

import java.util.Objects;

import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;

/**
 * Rewrites Minecraft 26.4.1 NoiseRouter channels with CustomCubicSettings scale, factor, and offset overrides.
 */
public final class CubicNoiseRouterRewriter {
	private CubicNoiseRouterRewriter() {
	}

	public static NoiseRouter rewrite(NoiseRouter base, CustomCubicSettings settings) {
		Objects.requireNonNull(base, "base");
		Objects.requireNonNull(settings, "settings");

		NoiseRouterConfig cfg = settings.noiseRouter;
		float biomeScale = (float) Math.pow(2.0, 4 - settings.biomeSize);
		float riverScale = (float) Math.pow(2.0, 4 - settings.riverSize);

		if (cfg.isAllIdentityChannels() && settings.biomeSize == 4 && settings.riverSize == 4) {
			return base;
		}

		return new NoiseRouter(
			wrapChannel(base.temperature(), cfg.temperature(), biomeScale),
			wrapChannel(base.vegetation(), cfg.vegetation(), biomeScale),
			wrapChannel(base.continents(), cfg.continents(), biomeScale),
			wrapChannel(base.erosion(), cfg.erosion(), biomeScale),
			wrapChannel(base.depth(), cfg.depth(), 1.0F),
			wrapChannel(base.ridges(), cfg.ridges(), riverScale),
			wrapChannel(base.chunkSurfaceLevel(), cfg.chunkSurfaceLevel(), 1.0F),
			wrapChannel(base.finalDensity(), cfg.finalDensity(), 1.0F)
		);
	}

	private static DensityFunction wrapChannel(
		DensityFunction original,
		NoiseRouterConfig.Channel channel,
		float extraHorizontalScale
	) {
		float sx = channel.scaleX() * extraHorizontalScale;
		float sy = channel.scaleY();
		float sz = channel.scaleZ() * extraHorizontalScale;
		CubicChannelDensityFunction wrapped = new CubicChannelDensityFunction(
			original,
			channel.enabled(),
			sx,
			sy,
			sz,
			channel.factor(),
			channel.offset()
		);
		return wrapped.isIdentity() ? original : wrapped;
	}
}
