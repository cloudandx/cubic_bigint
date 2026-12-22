package org.cloudandx.cubic_bigint.compat.lithium;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies Lithium compatibility mixins only when Lithium is loaded. */
public class LithiumCompatMixinPlugin implements IMixinConfigPlugin {
	private final BooleanSupplier lithiumLoaded;

	public LithiumCompatMixinPlugin() {
		this(() -> FabricLoader.getInstance().isModLoaded("lithium"));
	}

	LithiumCompatMixinPlugin(BooleanSupplier lithiumLoaded) {
		this.lithiumLoaded = lithiumLoaded;
	}

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return this.lithiumLoaded.getAsBoolean();
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
