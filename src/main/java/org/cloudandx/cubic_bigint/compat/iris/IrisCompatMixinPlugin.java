package org.cloudandx.cubic_bigint.compat.iris;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies Iris compatibility mixins only when Iris is loaded. */
public class IrisCompatMixinPlugin implements IMixinConfigPlugin {
	private final BooleanSupplier irisLoaded;

	public IrisCompatMixinPlugin() {
		this(() -> FabricLoader.getInstance().isModLoaded("iris"));
	}

	IrisCompatMixinPlugin(BooleanSupplier irisLoaded) {
		this.irisLoaded = irisLoaded;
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
		return this.irisLoaded.getAsBoolean();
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
