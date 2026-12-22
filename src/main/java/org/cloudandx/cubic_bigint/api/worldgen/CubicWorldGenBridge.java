package org.cloudandx.cubic_bigint.api.worldgen;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Thread-safe registry mapping dimensions and defaults to CubicWorldGeneratorFactory instances and NoiseControlConfig presets.
 *
 * @param <B> block state type
 * @param <M> biome type
 */
public final class CubicWorldGenBridge<B, M> {
	private static volatile CubicWorldGenBridge<BlockState, ResourceKey<Biome>> vanillaBridge;

	private final Map<Identifier, CubicWorldGeneratorFactory<B, M>> factories = new ConcurrentHashMap<>();
	private final Map<Identifier, Identifier> dimensionBindings = new ConcurrentHashMap<>();
	private final Map<Identifier, NoiseControlConfig> dimensionNoiseConfigs = new ConcurrentHashMap<>();

	private final Identifier fallbackId;
	private volatile Identifier activeDefaultId;
	private volatile NoiseControlConfig globalNoiseConfig = NoiseControlConfig.DEFAULT;

	public CubicWorldGenBridge(Identifier fallbackId, CubicWorldGeneratorFactory<B, M> fallbackFactory) {
		this.fallbackId = Objects.requireNonNull(fallbackId, "fallbackId");
		Objects.requireNonNull(fallbackFactory, "fallbackFactory");
		this.factories.put(fallbackId, fallbackFactory);
		this.activeDefaultId = fallbackId;
	}

	/**
	 * Returns the global bridge for Minecraft ServerLevel worlds, throwing if not initialized.
	 */
	public static CubicWorldGenBridge<BlockState, ResourceKey<Biome>> vanilla() {
		CubicWorldGenBridge<BlockState, ResourceKey<Biome>> current = vanillaBridge;
		if (current == null) {
			throw new IllegalStateException("Vanilla CubicWorldGenBridge has not been initialized yet");
		}
		return current;
	}

	public static synchronized CubicWorldGenBridge<BlockState, ResourceKey<Biome>> initializeVanilla(
		Identifier fallbackId,
		CubicWorldGeneratorFactory<BlockState, ResourceKey<Biome>> fallbackFactory
	) {
		if (vanillaBridge == null) {
			vanillaBridge = new CubicWorldGenBridge<>(fallbackId, fallbackFactory);
		}
		return vanillaBridge;
	}

	public void register(Identifier id, CubicWorldGeneratorFactory<B, M> factory) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(factory, "factory");
		factories.put(id, factory);
	}

	/**
	 * Unregisters a generator; throws if called with the fallback id.
	 */
	public boolean unregister(Identifier id) {
		Objects.requireNonNull(id, "id");
		if (id.equals(fallbackId)) {
			throw new IllegalArgumentException("Cannot unregister fallback generator: " + fallbackId);
		}
		boolean removed = factories.remove(id) != null;
		if (removed) {
			if (id.equals(activeDefaultId)) {
				activeDefaultId = fallbackId;
			}
			dimensionBindings.entrySet().removeIf(entry -> entry.getValue().equals(id));
		}
		return removed;
	}

	public Set<Identifier> registeredIds() {
		return Collections.unmodifiableSet(factories.keySet());
	}

	public Identifier fallbackId() {
		return fallbackId;
	}

	public Identifier activeDefaultId() {
		return activeDefaultId;
	}

	public void setActiveDefault(Identifier id) {
		Objects.requireNonNull(id, "id");
		if (!factories.containsKey(id)) {
			throw new IllegalArgumentException("Generator is not registered: " + id);
		}
		this.activeDefaultId = id;
	}

	public void bindDimension(Identifier dimensionId, Identifier generatorId) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		Objects.requireNonNull(generatorId, "generatorId");
		if (!factories.containsKey(generatorId)) {
			throw new IllegalArgumentException("Generator is not registered: " + generatorId);
		}
		dimensionBindings.put(dimensionId, generatorId);
	}

	public void unbindDimension(Identifier dimensionId) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		dimensionBindings.remove(dimensionId);
	}

	public Optional<Identifier> dimensionBinding(Identifier dimensionId) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		return Optional.ofNullable(dimensionBindings.get(dimensionId));
	}

	public NoiseControlConfig globalNoiseConfig() {
		return globalNoiseConfig;
	}

	public void setGlobalNoiseConfig(NoiseControlConfig config) {
		this.globalNoiseConfig = Objects.requireNonNull(config, "config");
	}

	public void setDimensionNoiseConfig(Identifier dimensionId, NoiseControlConfig config) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		Objects.requireNonNull(config, "config");
		dimensionNoiseConfigs.put(dimensionId, config);
	}

	public void clearDimensionNoiseConfig(Identifier dimensionId) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		dimensionNoiseConfigs.remove(dimensionId);
	}

	public NoiseControlConfig resolveNoiseConfig(Identifier dimensionId) {
		Objects.requireNonNull(dimensionId, "dimensionId");
		return dimensionNoiseConfigs.getOrDefault(dimensionId, globalNoiseConfig);
	}

	public CubicGeneratorContext createContext(long worldSeed, Identifier dimensionId) {
		return new CubicGeneratorContext(worldSeed, dimensionId, resolveNoiseConfig(dimensionId));
	}

	/**
	 * Creates the generator for context.dimensionId(), falling back to activeDefaultId and then fallbackId.
	 */
	public CubicWorldGenerator<B, M> createGenerator(CubicGeneratorContext context) {
		Objects.requireNonNull(context, "context");
		Identifier selectedId = dimensionBindings.getOrDefault(context.dimensionId(), activeDefaultId);
		CubicWorldGeneratorFactory<B, M> factory = factories.get(selectedId);
		if (factory == null) {
			factory = factories.get(fallbackId);
		}
		return Objects.requireNonNull(factory.create(context), "Generator factory returned null for " + selectedId);
	}
}
