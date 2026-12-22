package org.cloudandx.cubic_bigint.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;

import net.minecraft.core.SectionPos;
import org.cloudandx.cubic_bigint.compat.lithium.LithiumCompatMixinPlugin;
import org.cloudandx.cubic_bigint.compat.sodium.CubicSodiumExtraSectionTracker;
import org.cloudandx.cubic_bigint.compat.sodium.SodiumCompatMixinPlugin;
import org.junit.jupiter.api.Test;

class CompatPluginsAndTrackerTest {
	@Test
	void sodiumCompatPluginAppliesOnlyWhenSodiumIsLoaded() throws Exception {
		Constructor<SodiumCompatMixinPlugin> ctor = SodiumCompatMixinPlugin.class
			.getDeclaredConstructor(java.util.function.BooleanSupplier.class);
		ctor.setAccessible(true);

		SodiumCompatMixinPlugin loaded = ctor.newInstance((java.util.function.BooleanSupplier) () -> true);
		SodiumCompatMixinPlugin absent = ctor.newInstance((java.util.function.BooleanSupplier) () -> false);

		assertTrue(loaded.shouldApplyMixin(
			"net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache",
			"org.cloudandx.cubic_bigint.mixin.compat.sodium.ClonedChunkSectionCacheMixin"
		));
		assertFalse(absent.shouldApplyMixin(
			"net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache",
			"org.cloudandx.cubic_bigint.mixin.compat.sodium.ClonedChunkSectionCacheMixin"
		));
	}

	@Test
	void lithiumCompatPluginAppliesOnlyWhenLithiumIsLoaded() throws Exception {
		Constructor<LithiumCompatMixinPlugin> ctor = LithiumCompatMixinPlugin.class
			.getDeclaredConstructor(java.util.function.BooleanSupplier.class);
		ctor.setAccessible(true);

		LithiumCompatMixinPlugin loaded = ctor.newInstance((java.util.function.BooleanSupplier) () -> true);
		LithiumCompatMixinPlugin absent = ctor.newInstance((java.util.function.BooleanSupplier) () -> false);

		assertTrue(loaded.shouldApplyMixin(
			"net.caffeinemc.mods.lithium.common.world.BlockHitFactory",
			"org.cloudandx.cubic_bigint.mixin.compat.lithium.BlockHitFactoryMixin"
		));
		assertFalse(absent.shouldApplyMixin(
			"net.caffeinemc.mods.lithium.common.world.BlockHitFactory",
			"org.cloudandx.cubic_bigint.mixin.compat.lithium.BlockHitFactoryMixin"
		));
	}

	@Test
	void sodiumExtraSectionTrackerTracksAndClearsPerLevelCleanly() {
		CubicSodiumExtraSectionTracker.register(null, 0, 20, 0);
		CubicSodiumExtraSectionTracker.unregister(null, 0, 20, 0);
		CubicSodiumExtraSectionTracker.clear(null);
		assertTrue(CubicSodiumExtraSectionTracker.view(null).isEmpty());

		Object overworldKey = new Object();
		Object netherKey = new Object();
		try {
			CubicSodiumExtraSectionTracker.registerKey(overworldKey, 1, 20, -2);
			CubicSodiumExtraSectionTracker.registerKey(overworldKey, 1, -5, -2);
			CubicSodiumExtraSectionTracker.registerKey(netherKey, 0, 16, 0);

			assertEquals(2, CubicSodiumExtraSectionTracker.viewKey(overworldKey).size());
			assertTrue(CubicSodiumExtraSectionTracker.viewKey(overworldKey).contains(SectionPos.of(1, 20, -2)));
			assertTrue(CubicSodiumExtraSectionTracker.viewKey(overworldKey).contains(SectionPos.of(1, -5, -2)));
			assertEquals(1, CubicSodiumExtraSectionTracker.viewKey(netherKey).size());

			CubicSodiumExtraSectionTracker.unregisterKey(overworldKey, 1, 20, -2);
			assertEquals(1, CubicSodiumExtraSectionTracker.viewKey(overworldKey).size());
			CubicSodiumExtraSectionTracker.unregisterKey(overworldKey, 1, -5, -2);
			assertTrue(CubicSodiumExtraSectionTracker.viewKey(overworldKey).isEmpty());

			CubicSodiumExtraSectionTracker.clearKey(netherKey);
			assertTrue(CubicSodiumExtraSectionTracker.viewKey(netherKey).isEmpty());
		} finally {
			CubicSodiumExtraSectionTracker.clearKey(overworldKey);
			CubicSodiumExtraSectionTracker.clearKey(netherKey);
		}
	}
}
