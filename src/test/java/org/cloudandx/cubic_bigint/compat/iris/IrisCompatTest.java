package org.cloudandx.cubic_bigint.compat.iris;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.level.material.FogType;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class IrisCompatTest {
	@Test
	void mixinPluginAppliesOnlyWhenIrisIsLoaded() {
		IrisCompatMixinPlugin loadedPlugin = new IrisCompatMixinPlugin(() -> true);
		IrisCompatMixinPlugin absentPlugin = new IrisCompatMixinPlugin(() -> false);

		assertTrue(
			loadedPlugin.shouldApplyMixin(
				"net.minecraft.client.renderer.LevelRenderer",
				"org.cloudandx.cubic_bigint.mixin.compat.iris.IrisLevelRendererSkyMixin"
			)
		);
		assertFalse(
			absentPlugin.shouldApplyMixin(
				"net.minecraft.client.renderer.LevelRenderer",
				"org.cloudandx.cubic_bigint.mixin.compat.iris.IrisLevelRendererSkyMixin"
			)
		);
	}

	@Test
	void hasSelectedShaderPackReturnsFalseSafelyWhenIrisIsAbsent() {
		assertFalse(IrisShaderState.hasSelectedShaderPack());
	}

	@Test
	void shouldPreClearSkyTargetMatchesSubmersedOrBlockedNoShaderConditions() {
		// Active shaderpack: Iris controls sky/fog targets itself.
		assertFalse(IrisShaderState.shouldPreClearSkyTarget(true, FogType.WATER, false, false));
		assertFalse(IrisShaderState.shouldPreClearSkyTarget(true, FogType.LAVA, true, true));

		// No shaderpack and normal air sky: vanilla sky pass runs normally.
		assertFalse(IrisShaderState.shouldPreClearSkyTarget(false, FogType.NONE, false, false));
		assertFalse(IrisShaderState.shouldPreClearSkyTarget(false, null, false, false));

		// No shaderpack and submersed/blocked sky: Iris cancels before targets.sky is cleared.
		assertTrue(IrisShaderState.shouldPreClearSkyTarget(false, FogType.WATER, false, false));
		assertTrue(IrisShaderState.shouldPreClearSkyTarget(false, FogType.LAVA, false, false));
		assertTrue(IrisShaderState.shouldPreClearSkyTarget(false, FogType.POWDER_SNOW, false, false));
		assertTrue(IrisShaderState.shouldPreClearSkyTarget(false, FogType.NONE, true, false));
		assertTrue(IrisShaderState.shouldPreClearSkyTarget(false, FogType.NONE, false, true));
	}

	@Test
	void irisCompatConfigAndSkyMixinMatchRealMinecraftBytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();

		try (InputStream stream = cl.getResourceAsStream("cubic_bigint.compat.iris.mixins.json")) {
			assertNotNull(stream, "Missing cubic_bigint.compat.iris.mixins.json");
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			assertFalse(root.get("required").getAsBoolean(), "Optional Iris compat config must not be required");
			assertEquals(
				"org.cloudandx.cubic_bigint.compat.iris.IrisCompatMixinPlugin",
				root.get("plugin").getAsString()
			);
			JsonArray clientMixins = root.getAsJsonArray("client");
			assertNotNull(clientMixins);
			assertEquals(1, clientMixins.size());
			assertEquals("IrisLevelRendererSkyMixin", clientMixins.get(0).getAsString());
		}

		ClassNode levelRenderer = readClassNode(cl, "net/minecraft/client/renderer/LevelRenderer.class", false);
		ClassNode skyMixin = readClassNode(
			cl,
			"org/cloudandx/cubic_bigint/mixin/compat/iris/IrisLevelRendererSkyMixin.class",
			true
		);

		// Verify @Shadow fields exist on real LevelRenderer.
		assertFieldExists(levelRenderer, "levelRenderState", "Lnet/minecraft/client/renderer/state/level/LevelRenderState;");
		assertFieldExists(levelRenderer, "targets", "Lnet/minecraft/client/renderer/LevelTargetBundle;");

		// Verify lambda$addSkyPass$0 exists and calls setShaderFog before SkyRenderer.prepare.
		MethodNode lambda = levelRenderer.methods.stream()
			.filter(m -> "lambda$addSkyPass$0".equals(m.name))
			.findFirst()
			.orElse(null);
		assertNotNull(lambda, "Missing LevelRenderer#lambda$addSkyPass$0");

		int setShaderFogIndex = -1;
		int skyPrepareIndex = -1;
		int idx = 0;
		for (AbstractInsnNode insn = lambda.instructions.getFirst(); insn != null; insn = insn.getNext(), idx++) {
			if (insn instanceof MethodInsnNode mi) {
				if ("com/mojang/blaze3d/systems/RenderSystem".equals(mi.owner)
					&& "setShaderFog".equals(mi.name)
					&& "(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V".equals(mi.desc)) {
					setShaderFogIndex = idx;
				} else if ("net/minecraft/client/renderer/SkyRenderer".equals(mi.owner)
					&& "prepare".equals(mi.name)) {
					skyPrepareIndex = idx;
				}
			}
		}
		assertTrue(setShaderFogIndex >= 0, "Expected RenderSystem.setShaderFog in LevelRenderer#lambda$addSkyPass$0");
		assertTrue(
			skyPrepareIndex < 0 || setShaderFogIndex < skyPrepareIndex,
			"RenderSystem.setShaderFog must execute before SkyRenderer.prepare where Iris cancels"
		);

		// Verify IrisLevelRendererSkyMixin's @Inject targets lambda$addSkyPass$0 + setShaderFog.
		MethodNode injectMethod = skyMixin.methods.stream()
			.filter(m -> "cubicBigInt$clearSkyTargetBeforeIrisCancel".equals(m.name))
			.findFirst()
			.orElse(null);
		assertNotNull(injectMethod);
		AnnotationNode injectAnn = findAnnotation(
			injectMethod.visibleAnnotations,
			injectMethod.invisibleAnnotations,
			"Lorg/spongepowered/asm/mixin/injection/Inject;"
		);
		assertNotNull(injectAnn);
		assertTrue(annotationHasString(injectAnn, "method", "lambda$addSkyPass$0"));
	}

	private static void assertFieldExists(ClassNode classNode, String name, String desc) {
		boolean found = false;
		for (FieldNode field : classNode.fields) {
			if (name.equals(field.name) && desc.equals(field.desc)) {
				found = true;
				break;
			}
		}
		assertTrue(found, "Expected field " + name + ":" + desc + " on " + classNode.name);
	}

	private static AnnotationNode findAnnotation(
		List<AnnotationNode> visible,
		List<AnnotationNode> invisible,
		String desc
	) {
		if (visible != null) {
			for (AnnotationNode ann : visible) {
				if (desc.equals(ann.desc)) {
					return ann;
				}
			}
		}
		if (invisible != null) {
			for (AnnotationNode ann : invisible) {
				if (desc.equals(ann.desc)) {
					return ann;
				}
			}
		}
		return null;
	}

	private static boolean annotationHasString(AnnotationNode ann, String key, String expected) {
		if (ann.values == null) {
			return false;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if (!key.equals(ann.values.get(i))) {
				continue;
			}
			Object value = ann.values.get(i + 1);
			if (expected.equals(value)) {
				return true;
			}
			if (value instanceof List<?> list && list.contains(expected)) {
				return true;
			}
		}
		return false;
	}

	private static ClassNode readClassNode(ClassLoader cl, String resource, boolean skipCode) throws Exception {
		try (InputStream in = cl.getResourceAsStream(resource)) {
			assertNotNull(in, "Missing class resource: " + resource);
			ClassNode node = new ClassNode();
			int flags = skipCode ? (ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES)
				: (ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			new ClassReader(in).accept(node, flags);
			return node;
		}
	}
}
