package org.cloudandx.cubic_bigint.chunk;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class RebaseAndBorderMixinAuditTest {
	private static final List<String> AUDITED_MIXINS = List.of(
		"chunk.DistanceManagerMixin",
		"chunk.ChunkMapMixin",
		"chunk.ServerChunkCacheMixin",
		"world.WorldBorderMixin",
		"command.BrigadierWrapperArgumentMixin"
	);

	@Test
	void rebaseAndBorderMixinsAreRegisteredAndMatchRealMinecraftBytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		List<String> registered = new ArrayList<>();
		String pkg;

		try (InputStream stream = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(stream, "Missing cubic_bigint.mixins.json");
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			pkg = root.get("package").getAsString();
			JsonArray mixins = root.getAsJsonArray("mixins");
			for (JsonElement elem : mixins) {
				registered.add(elem.getAsString());
			}
		}

		List<String> failures = new ArrayList<>();
		for (String rel : AUDITED_MIXINS) {
			assertTrue(registered.contains(rel), "Mixin missing from cubic_bigint.mixins.json: " + rel);
			String mixinClassName = pkg + "." + rel;
			ClassNode mixinNode = readClassNode(cl, mixinClassName.replace('.', '/') + ".class");
			List<String> targets = extractMixinTargets(mixinNode);
			assertFalse(targets.isEmpty(), "Missing @Mixin target on " + mixinClassName);

			for (String targetInternal : targets) {
				List<ClassNode> hierarchy = loadHierarchy(cl, targetInternal);
				auditShadows(mixinClassName, mixinNode, targetInternal, hierarchy, failures);
				auditInjectors(mixinClassName, mixinNode, targetInternal, hierarchy.get(0), failures);
			}
		}

		assertTrue(failures.isEmpty(), "Mixin bytecode audit failures:\n" + String.join("\n", failures));
	}

	private static void auditShadows(
		String mixinName,
		ClassNode mixinNode,
		String targetInternal,
		List<ClassNode> hierarchy,
		List<String> failures
	) {
		for (FieldNode fn : mixinNode.fields) {
			if (!hasAnnotation(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
				continue;
			}
			boolean found = hierarchy.stream().anyMatch(cls -> hasField(cls, fn.name, fn.desc));
			if (!found) {
				failures.add(mixinName + ": @Shadow field " + fn.name + ":" + fn.desc + " missing on " + targetInternal);
			}
		}
		for (MethodNode mn : mixinNode.methods) {
			if (!hasAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
				continue;
			}
			boolean found = hierarchy.stream().anyMatch(cls -> hasMethod(cls, mn.name, mn.desc));
			if (!found) {
				failures.add(mixinName + ": @Shadow method " + mn.name + mn.desc + " missing on " + targetInternal);
			}
		}
	}

	private static void auditInjectors(
		String mixinName,
		ClassNode mixinNode,
		String targetInternal,
		ClassNode targetNode,
		List<String> failures
	) {
		for (MethodNode mn : mixinNode.methods) {
			List<AnnotationNode> all = new ArrayList<>();
			if (mn.visibleAnnotations != null) {
				all.addAll(mn.visibleAnnotations);
			}
			if (mn.invisibleAnnotations != null) {
				all.addAll(mn.invisibleAnnotations);
			}
			for (AnnotationNode ann : all) {
				boolean isInjector = "Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc)
					|| "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;".equals(ann.desc)
					|| "Lorg/spongepowered/asm/mixin/injection/Redirect;".equals(ann.desc)
					|| "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;".equals(ann.desc);
				if (!isInjector) {
					continue;
				}
				for (String spec : getStringList(ann, "method")) {
					if (!matchesMethod(targetNode, spec)) {
						failures.add(mixinName + "#" + mn.name + ": target method '" + spec + "' missing on " + targetInternal);
					}
				}
			}
		}
	}

	private static List<ClassNode> loadHierarchy(ClassLoader cl, String internalName) throws Exception {
		List<ClassNode> chain = new ArrayList<>();
		String current = internalName;
		while (current != null && !"java/lang/Object".equals(current)) {
			ClassNode node = readClassNode(cl, current + ".class");
			chain.add(node);
			current = node.superName;
		}
		return chain;
	}

	private static boolean hasField(ClassNode cls, String name, String desc) {
		for (FieldNode f : cls.fields) {
			if (name.equals(f.name) && desc.equals(f.desc)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasMethod(ClassNode cls, String name, String desc) {
		for (MethodNode m : cls.methods) {
			if (name.equals(m.name) && desc.equals(m.desc)) {
				return true;
			}
		}
		return false;
	}

	private static boolean matchesMethod(ClassNode cls, String spec) {
		int paren = spec.indexOf('(');
		if (paren >= 0) {
			return hasMethod(cls, spec.substring(0, paren), spec.substring(paren));
		}
		for (MethodNode m : cls.methods) {
			if (spec.equals(m.name)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasAnnotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
		if (visible != null) {
			for (AnnotationNode ann : visible) {
				if (desc.equals(ann.desc)) {
					return true;
				}
			}
		}
		if (invisible != null) {
			for (AnnotationNode ann : invisible) {
				if (desc.equals(ann.desc)) {
					return true;
				}
			}
		}
		return false;
	}

	private static List<String> getStringList(AnnotationNode ann, String key) {
		List<String> out = new ArrayList<>();
		if (ann.values == null) {
			return out;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if (!key.equals(ann.values.get(i))) {
				continue;
			}
			Object val = ann.values.get(i + 1);
			if (val instanceof List<?> list) {
				for (Object item : list) {
					if (item instanceof String s) {
						out.add(s);
					}
				}
			} else if (val instanceof String s) {
				out.add(s);
			}
		}
		return out;
	}

	private static ClassNode readClassNode(ClassLoader cl, String resource) throws Exception {
		try (InputStream in = cl.getResourceAsStream(resource)) {
			assertNotNull(in, "Missing class resource: " + resource);
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return node;
		}
	}

	private static List<String> extractMixinTargets(ClassNode mixinNode) {
		List<String> targets = new ArrayList<>();
		if (mixinNode.invisibleAnnotations == null) {
			return targets;
		}
		for (AnnotationNode ann : mixinNode.invisibleAnnotations) {
			if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				String key = (String) ann.values.get(i);
				Object val = ann.values.get(i + 1);
				if ("value".equals(key) && val instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof Type t) {
							targets.add(t.getInternalName());
						}
					}
				} else if ("targets".equals(key) && val instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof String s) {
							targets.add(s.replace('.', '/'));
						}
					}
				}
			}
		}
		return targets;
	}
}
