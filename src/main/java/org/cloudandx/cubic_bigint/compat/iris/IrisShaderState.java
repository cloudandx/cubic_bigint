package org.cloudandx.cubic_bigint.compat.iris;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;

import net.minecraft.world.level.material.FogType;
import org.jspecify.annotations.Nullable;

/** Reflectively queries Iris shaderpack status via MethodHandles. */
public final class IrisShaderState {
	private static volatile boolean resolved;
	private static volatile @Nullable MethodHandle getCurrentPackHandle;

	private IrisShaderState() {
	}

	/** Returns true if Iris is loaded and has a shaderpack selected. */
	public static boolean hasSelectedShaderPack() {
		MethodHandle handle = resolveHandle();
		if (handle == null) {
			return false;
		}
		try {
			Optional<?> result = (Optional<?>) handle.invokeExact();
			return result != null && result.isPresent();
		} catch (Throwable ignored) {
			return false;
		}
	}

	/**
	 * Returns true when Iris skips clearing the improvedFog offscreen sky target, so it must be
	 * pre-cleared to fogColor to avoid stale above-water frames bleeding into fog.
	 */
	public static boolean shouldPreClearSkyTarget(
		boolean irisPackSelected,
		@Nullable FogType fogType,
		boolean doesMobEffectBlockSky,
		boolean bossFog
	) {
		if (irisPackSelected) {
			return false;
		}
		return (fogType != null && fogType != FogType.NONE) || doesMobEffectBlockSky || bossFog;
	}

	private static @Nullable MethodHandle resolveHandle() {
		if (!resolved) {
			synchronized (IrisShaderState.class) {
				if (!resolved) {
					try {
						Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
						getCurrentPackHandle = MethodHandles.publicLookup().findStatic(
							irisClass,
							"getCurrentPack",
							MethodType.methodType(Optional.class)
						);
					} catch (Throwable ignored) {
						getCurrentPackHandle = null;
					}
					resolved = true;
				}
			}
		}
		return getCurrentPackHandle;
	}
}
