package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.cloudandx.cubic_bigint.CubicBigInt;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicChannelDensityFunction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class CubicWorldGenMixinAndPresetAuditTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void worldPresetKeysAndCodecsAreInitialized() {
		assertEquals(CubicBigInt.id("custom_cubic"), CubicWorldPresets.CUSTOM_CUBIC.identifier());
		assertEquals(CubicBigInt.id("flat_cubic"), CubicWorldPresets.FLAT_CUBIC.identifier());
		assertNotNull(CustomCubicChunkGenerator.CODEC);
		assertNotNull(FlatCubicChunkGenerator.CODEC);
		assertNotNull(CubicChannelDensityFunction.CODEC);

		// Constructing CustomCubicChunkGenerator with an unbound NoiseGeneratorSettings holder must not throw.
		var unboundHolder = net.minecraft.core.Holder.Reference.createStandAlone(
			null,
			net.minecraft.world.level.levelgen.NoiseGeneratorSettings.OVERWORLD
		);
		var dummyBiome = net.minecraft.core.Holder.Reference.createStandAlone(
			null,
			net.minecraft.world.level.biome.Biomes.PLAINS
		);
		CustomCubicChunkGenerator gen = new CustomCubicChunkGenerator(
			new net.minecraft.world.level.biome.FixedBiomeSource(dummyBiome),
			unboundHolder,
			org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings.defaults()
		);
		assertEquals(384, gen.getGenDepth());
		assertEquals(-64, gen.getMinY());

		// Regression test: NoiseColumn.setSolid/setFluid expect world blockY (minY..maxY), not 0-based index.
		var heightAccessor = net.minecraft.world.level.LevelHeightAccessor.create(-64, 384);
		FlatCubicChunkGenerator flatGen = new FlatCubicChunkGenerator(
			new net.minecraft.world.level.biome.FixedBiomeSource(dummyBiome),
			org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings.defaults()
		);
		var flatCol = flatGen.getBaseColumn(0, 0, heightAccessor, null);
		assertTrue(flatCol.isSolid(-64));
		assertTrue(flatCol.isSolid(63));
		assertTrue(flatCol.isEmpty(64));
		assertTrue(flatCol.isEmpty(319));
	}

	@Test
	void worldPresetJsonAndNormalTagAreValid() throws Exception {
		ClassLoader cl = getClass().getClassLoader();

		JsonObject customJson = readJson(cl, "data/cubic_bigint/worldgen/world_preset/custom_cubic.json");
		assertEquals(
			"cubic_bigint:custom_cubic",
			customJson.getAsJsonObject("dimensions")
				.getAsJsonObject("minecraft:overworld")
				.getAsJsonObject("generator")
				.get("type").getAsString()
		);

		JsonObject flatJson = readJson(cl, "data/cubic_bigint/worldgen/world_preset/flat_cubic.json");
		assertEquals(
			"cubic_bigint:flat_cubic",
			flatJson.getAsJsonObject("dimensions")
				.getAsJsonObject("minecraft:overworld")
				.getAsJsonObject("generator")
				.get("type").getAsString()
		);

		JsonObject tagJson = readJson(cl, "data/minecraft/tags/worldgen/world_preset/normal.json");
		assertFalse(tagJson.get("replace").getAsBoolean());
		List<String> values = new ArrayList<>();
		for (JsonElement elem : tagJson.getAsJsonArray("values")) {
			values.add(elem.getAsString());
		}
		assertTrue(values.contains("cubic_bigint:custom_cubic"));
		assertTrue(values.contains("cubic_bigint:flat_cubic"));
	}

	@Test
	void worldGenMixinsAreRegisteredAndMatchRealMinecraft264Bytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		JsonObject mixinConfig = readJson(cl, "cubic_bigint.mixins.json");
		String pkg = mixinConfig.get("package").getAsString();

		List<String> allRegistered = new ArrayList<>();
		for (JsonElement elem : mixinConfig.getAsJsonArray("mixins")) {
			allRegistered.add(elem.getAsString());
		}
		JsonArray client = mixinConfig.getAsJsonArray("client");
		for (JsonElement elem : client) {
			allRegistered.add(elem.getAsString());
		}

		List<String> toAudit = List.of(
			"client.worldgen.WorldCreationUiStateMixin",
			"world.RandomStateMixin",
			"chunk.ChunkStatusTasksMixin"
		);

		List<String> failures = new ArrayList<>();
		for (String rel : toAudit) {
			assertTrue(allRegistered.contains(rel), "Missing mixin in cubic_bigint.mixins.json: " + rel);
			ClassNode mixinNode = readClassNode(cl, (pkg + "." + rel).replace('.', '/') + ".class");
			List<String> targets = extractTargets(mixinNode);
			assertFalse(targets.isEmpty());
			for (String target : targets) {
				ClassNode targetNode = readClassNode(cl, target + ".class");
				for (FieldNode fn : mixinNode.fields) {
					if (hasAnn(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.fields.stream().anyMatch(f -> f.name.equals(fn.name) && f.desc.equals(fn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow field " + fn.name + ":" + fn.desc + " on " + target);
						}
					}
				}
				for (MethodNode mn : mixinNode.methods) {
					if (hasAnn(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.methods.stream().anyMatch(m -> m.name.equals(mn.name) && m.desc.equals(mn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow method " + mn.name + mn.desc + " on " + target);
						}
					}
					for (String spec : extractInjectMethods(mn)) {
						boolean ok = matchesMethod(targetNode, spec);
						if (!ok) {
							failures.add(rel + "#" + mn.name + ": missing @Inject target " + spec + " on " + target);
						}
					}
				}
			}
		}
		assertTrue(failures.isEmpty(), "WorldGen mixin audit failures:\n" + String.join("\n", failures));
	}

	private static JsonObject readJson(ClassLoader cl, String path) throws Exception {
		try (InputStream in = cl.getResourceAsStream(path)) {
			assertNotNull(in, "Missing resource: " + path);
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static ClassNode readClassNode(ClassLoader cl, String path) throws Exception {
		try (InputStream in = cl.getResourceAsStream(path)) {
			assertNotNull(in, "Missing class: " + path);
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return node;
		}
	}

	private static List<String> extractTargets(ClassNode node) {
		List<String> out = new ArrayList<>();
		if (node.invisibleAnnotations == null) {
			return out;
		}
		for (AnnotationNode ann : node.invisibleAnnotations) {
			if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("value".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof Type t) {
							out.add(t.getInternalName());
						}
					}
				}
			}
		}
		return out;
	}

	private static boolean hasAnn(List<AnnotationNode> vis, List<AnnotationNode> invis, String desc) {
		if (vis != null && vis.stream().anyMatch(a -> desc.equals(a.desc))) {
			return true;
		}
		return invis != null && invis.stream().anyMatch(a -> desc.equals(a.desc));
	}

	private static List<String> extractInjectMethods(MethodNode mn) {
		List<String> out = new ArrayList<>();
		List<AnnotationNode> all = new ArrayList<>();
		if (mn.visibleAnnotations != null) {
			all.addAll(mn.visibleAnnotations);
		}
		if (mn.invisibleAnnotations != null) {
			all.addAll(mn.invisibleAnnotations);
		}
		for (AnnotationNode ann : all) {
			if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("method".equals(ann.values.get(i))) {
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
			}
		}
		return out;
	}

	private static boolean matchesMethod(ClassNode cls, String spec) {
		int paren = spec.indexOf('(');
		if (paren >= 0) {
			String name = spec.substring(0, paren);
			String desc = spec.substring(paren);
			return cls.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
		}
		return cls.methods.stream().anyMatch(m -> m.name.equals(spec));
	}
}
