package org.cloudandx.cubic_bigint.command;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import net.minecraft.CrashReport;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.server.commands.TeleportCommand;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.densityfunction.generator.ShiftNoiseFunction;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.AABB;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import java.util.BitSet;
import org.cloudandx.cubic_bigint.mixin.world.LevelReaderMixin;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class CommandArgumentAndMixinRegistryTest {
	@Test
	void commandArgumentsSatisfy2641SerializableArgumentContract() {
		assertNotNull(SerializableArgument.castOrThrow(StringArgument.word()));
		assertNotNull(SerializableArgument.castOrThrow(EntityArgument.entity()));
		assertNotNull(SerializableArgument.castOrThrow(Vec3Argument.vec3(false)));
		assertNotNull(SerializableArgument.castOrThrow(BlockPosArgument.blockPos()));
	}

	@Test
	void allDeclaredMixinsInConfigResolveOnClasspath() throws Exception {
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(stream, "cubic_bigint.mixins.json must exist on test classpath");
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			String pkg = root.get("package").getAsString();

			int total = 0;
			for (String section : new String[]{"mixins", "client"}) {
				JsonArray arr = root.getAsJsonArray(section);
				if (arr == null) {
					continue;
				}
				for (JsonElement elem : arr) {
					String className = pkg + "." + elem.getAsString();
					assertDoesNotThrow(
						() -> Class.forName(className, false, getClass().getClassLoader()),
						"Mixin class missing: " + className
					);
					total++;
				}
			}
			assertTrue(total >= 77, "Expected at least 77 registered core mixins, found " + total);
		}
	}

	@Test
	void levelReaderEntityAndLevelTargetsMatchMinecraft2641Signatures() throws Exception {
		assertTrue(LevelReaderMixin.class.isInterface(), "Mixin targeting LevelReader interface must be an interface");
		assertNotNull(LevelReader.class.getMethod("getMaxLocalRawBrightness", BlockPos.class, int.class));
		assertNotNull(LevelReader.class.getMethod("hasChunksAt", int.class, int.class, int.class, int.class, int.class, int.class));
		assertNotNull(Level.class.getMethod("getHeight", Heightmap.Types.class, int.class, int.class));
		assertNotNull(Entity.class.getMethod("absSnapTo", double.class, double.class, double.class));
		assertNotNull(Entity.class.getMethod("load", ValueInput.class));
		assertEquals(int.class, LevelReader.class.getMethod("getMaxLocalRawBrightness", BlockPos.class, int.class).getReturnType());

		// SectionPos and BlockPos packed-long hooks.
		assertNotNull(SectionPos.class.getMethod("asLong", int.class, int.class, int.class));
		assertNotNull(SectionPos.class.getMethod("asLong", BlockPos.class));
		assertNotNull(SectionPos.class.getMethod("asLong"));
		assertNotNull(SectionPos.class.getMethod("x", long.class));
		assertNotNull(SectionPos.class.getMethod("y", long.class));
		assertNotNull(SectionPos.class.getMethod("z", long.class));
		assertNotNull(SectionPos.class.getMethod("getZeroNode", long.class));
		assertNotNull(SectionPos.class.getMethod("blockToSection", long.class));
		assertNotNull(SectionPos.class.getMethod("of", long.class));
		assertNotNull(SectionPos.class.getMethod("offset", long.class, int.class, int.class, int.class));
		assertNotNull(SectionPos.class.getMethod("aroundAndAtBlockPos", BlockPos.class, LongConsumer.class));
		assertNotNull(SectionPos.class.getMethod("aroundAndAtBlockPos", long.class, LongConsumer.class));

		assertNotNull(BlockPos.class.getMethod("asLong", int.class, int.class, int.class));
		assertNotNull(BlockPos.class.getMethod("asLong"));
		assertNotNull(BlockPos.class.getMethod("getX", long.class));
		assertNotNull(BlockPos.class.getMethod("getY", long.class));
		assertNotNull(BlockPos.class.getMethod("getZ", long.class));
		assertNotNull(BlockPos.class.getMethod("of", long.class));
		assertNotNull(BlockPos.class.getMethod("offset", long.class, int.class, int.class, int.class));
		assertNotNull(ChunkPos.class.getField("INVALID_CHUNK_POS"));

		// Lighting engine & extra-height light packet hooks.
		assertNotNull(LevelLightEngine.class.getConstructor(LightChunkGetter.class, boolean.class, boolean.class));
		assertNotNull(LevelLightEngine.class.getMethod("lightOnInColumn", long.class));
		assertNotNull(ThreadedLevelLightEngine.class.getMethod("initializeLight", ChunkAccess.class, boolean.class));
		assertNotNull(ChunkHolder.class.getMethod("sectionLightChanged", LightLayer.class, int.class));
		assertNotNull(ClientboundLightUpdatePacketData.class.getConstructor(ChunkPos.class, LevelLightEngine.class, BitSet.class, BitSet.class));

		// Floating-origin rebase, BigInteger region storage, teleport, and noise hooks.
		assertNotNull(ChunkMap.class.getDeclaredField("updatingChunkMap"));
		assertNotNull(RegionFileStorage.class.getDeclaredMethod("getRegionFile", ChunkPos.class, boolean.class));
		assertNotNull(IOWorker.class.getDeclaredField("regionCacheForBlender"));
		assertNotNull(SimpleRegionStorage.class.getDeclaredField("worker"));
		assertNotNull(TeleportCommand.class.getDeclaredMethods());
		assertNotNull(RandomState.class.getMethod("createForGenerator", net.minecraft.core.HolderGetter.class, long.class, ChunkGenerator.class, LevelHeightAccessor.class));
		assertNotNull(BlendedNoise.class.getMethod("compileSampler", net.minecraft.util.RandomSource.class));
		assertNotNull(NoiseFunction.Sampler.class.getMethod("sampleValue", net.minecraft.world.level.levelgen.densityfunction.SamplerContext.class, int.class, int.class, int.class));
		assertNotNull(net.minecraft.world.level.levelgen.synth.PerlinNoise.class.getMethod(
			"addToVolume",
			net.minecraft.world.level.levelgen.densityfunction.DensityBuffer.class,
			net.minecraft.world.level.levelgen.densityfunction.DensityVolume.class,
			double.class,
			double.class,
			float.class
		));
		assertNotNull(net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise.class.getMethod(
			"addToVolume",
			net.minecraft.world.level.levelgen.densityfunction.DensityBuffer.class,
			net.minecraft.world.level.levelgen.densityfunction.DensityVolume.class,
			double.class,
			double.class,
			float.class
		));
		assertNotNull(WorldgenRandom.class.getMethod("setDecorationSeed", long.class, int.class, int.class));
		assertNotNull(WorldgenRandom.class.getMethod("setLargeFeatureSeed", long.class, int.class, int.class));
		assertNotNull(WorldgenRandom.class.getMethod("setLargeFeatureWithSalt", long.class, int.class, int.class, int.class));
		assertNotNull(ShiftNoiseFunction.ShiftB.class.getMethod("compileSampler", net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext.class));
		assertNotNull(NoiseBasedChunkGenerator.class.getDeclaredMethods());
		assertNotNull(CrashReport.class.getConstructor(String.class, Throwable.class));

		// BoundingBox, AABB, StructurePiece, and Mineshaft BigInt hooks.
		assertNotNull(BoundingBox.class.getMethod("orientBox", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, net.minecraft.core.Direction.class));
		assertNotNull(BoundingBox.class.getMethod("getCenter"));
		assertNotNull(AABB.class.getMethod("of", BoundingBox.class));
		assertNotNull(AABB.class.getMethod("sizedAround", net.minecraft.world.phys.Vec3.class, double.class, double.class, double.class, double.class, double.class, double.class));
		assertNotNull(StructurePiece.class.getDeclaredMethod("getWorldPos", int.class, int.class, int.class));
		assertNotNull(StructurePiece.class.getMethod("isCloseToChunk", ChunkPos.class, int.class));
		assertNotNull(MineshaftPieces.class.getDeclaredMethods());
		Class<?> mineShaftPieceClass = Class.forName(
			"net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces$MineShaftPiece",
			false,
			getClass().getClassLoader()
		);
		assertNotNull(mineShaftPieceClass.getDeclaredMethod("isInInvalidLocation", net.minecraft.world.level.LevelAccessor.class, BoundingBox.class));
		assertNotNull(net.minecraft.world.level.levelgen.material.MaterialSystem.class.getDeclaredMethod("getBand", int.class, int.class, int.class));
		assertNotNull(WorldCoordinate.class.getMethod("parseDouble", com.mojang.brigadier.StringReader.class, boolean.class));
		assertNotNull(WorldCoordinate.class.getMethod("parseInt", com.mojang.brigadier.StringReader.class));
		assertNotNull(WorldCoordinates.class.getMethod("getPosition", net.minecraft.commands.CommandSourceStack.class));

		// Vertical floating-origin chunk generation hooks.
		Class<?> chunkStatusTasks = net.minecraft.world.level.chunk.status.ChunkStatusTasks.class;
		assertNotNull(chunkStatusTasks.getMethod(
			"generateStructureStarts",
			net.minecraft.world.level.chunk.status.WorldGenContext.class,
			net.minecraft.world.level.chunk.status.ChunkStep.class,
			net.minecraft.util.StaticCache2D.class,
			ChunkAccess.class
		));
		assertNotNull(chunkStatusTasks.getMethod(
			"generateStructureReferences",
			net.minecraft.world.level.chunk.status.WorldGenContext.class,
			net.minecraft.world.level.chunk.status.ChunkStep.class,
			net.minecraft.util.StaticCache2D.class,
			ChunkAccess.class
		));
		assertNotNull(chunkStatusTasks.getMethod(
			"buildTerrain",
			net.minecraft.world.level.chunk.status.WorldGenContext.class,
			net.minecraft.world.level.chunk.status.ChunkStep.class,
			net.minecraft.util.StaticCache2D.class,
			ChunkAccess.class
		));
		assertNotNull(chunkStatusTasks.getMethod(
			"generateFeatures",
			net.minecraft.world.level.chunk.status.WorldGenContext.class,
			net.minecraft.world.level.chunk.status.ChunkStep.class,
			net.minecraft.util.StaticCache2D.class,
			ChunkAccess.class
		));
		assertNotNull(chunkStatusTasks.getMethod(
			"generateSpawn",
			net.minecraft.world.level.chunk.status.WorldGenContext.class,
			net.minecraft.world.level.chunk.status.ChunkStep.class,
			net.minecraft.util.StaticCache2D.class,
			ChunkAccess.class
		));

		// Entity, POI, StructureCheck, and server-pause origin-rebase hooks.
		assertNotNull(net.minecraft.world.level.entity.PersistentEntitySectionManager.class.getMethod("saveAll"));
		assertNotNull(net.minecraft.world.level.entity.PersistentEntitySectionManager.class.getMethod(
			"updateChunkStatus",
			ChunkPos.class,
			net.minecraft.world.level.entity.Visibility.class
		));
		assertNotNull(net.minecraft.world.level.chunk.storage.EntityStorage.class.getDeclaredField("emptyChunks"));
		assertNotNull(net.minecraft.world.level.chunk.storage.SectionStorage.class.getMethod("flushAll"));
		assertNotNull(net.minecraft.world.entity.ai.village.poi.PoiManager.class.getMethod("sectionsToVillage", SectionPos.class));
		assertNotNull(net.minecraft.world.level.levelgen.structure.StructureCheck.class.getDeclaredField("loadedChunks"));
		assertNotNull(net.minecraft.server.MinecraftServer.class.getDeclaredMethod("waitUntilNextTick"));
		assertNotNull(ChunkMap.class.getDeclaredMethod("removeEntity", Entity.class));
		assertNotNull(ChunkMap.class.getMethod("forEachEntityTrackedBy", net.minecraft.server.level.ServerPlayer.class, java.util.function.Consumer.class));
	}

	@Test
	void everyMixinShadowFieldAndMethodExistsInTargetHierarchy() throws Exception {
		List<String> failures = new ArrayList<>();
		ClassLoader cl = getClass().getClassLoader();
		try (InputStream stream = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(stream);
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			String pkg = root.get("package").getAsString();

			for (String section : new String[]{"mixins", "client"}) {
				JsonArray arr = root.getAsJsonArray(section);
				if (arr == null) {
					continue;
				}
				for (JsonElement elem : arr) {
					String mixinName = pkg + "." + elem.getAsString();
					String resource = mixinName.replace('.', '/') + ".class";
					ClassNode mixinNode = readClassNode(cl, resource);
					List<String> targets = extractMixinTargets(mixinNode);
					for (String targetInternal : targets) {
						ClassNode targetNode = readClassNode(cl, targetInternal + ".class");
						for (FieldNode fn : mixinNode.fields) {
							if (hasAnnotation(fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")
								|| hasAnnotation(fn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
								if (!hasFieldInHierarchy(cl, targetNode, fn.name, fn.desc)) {
									failures.add(mixinName + ": @Shadow field " + fn.name + " " + fn.desc + " missing on " + targetInternal);
								}
							}
						}
						for (MethodNode mn : mixinNode.methods) {
							if (hasAnnotation(mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")
								|| hasAnnotation(mn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
								boolean foundDirect = hasMethodDirect(targetNode, mn.name, mn.desc);
								boolean foundSuper = !"java/lang/Object".equals(mixinNode.superName)
									&& hasMethodOnClassOrSuperclass(cl, targetNode, mn.name, mn.desc);
								if (!foundDirect && !foundSuper) {
									failures.add(mixinName + ": @Shadow method " + mn.name + mn.desc + " not declared directly on " + targetInternal);
								}
							}
						}
					}
				}
			}
		}
		assertTrue(failures.isEmpty(), "Invalid @Shadow members found:\n" + String.join("\n", failures));
	}

	@Test
	void everyMixinInjectTargetMethodExistsOnTargetClass() throws Exception {
		List<String> failures = new ArrayList<>();
		ClassLoader cl = getClass().getClassLoader();
		try (InputStream stream = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(stream);
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			String pkg = root.get("package").getAsString();

			for (String section : new String[]{"mixins", "client"}) {
				JsonArray arr = root.getAsJsonArray(section);
				if (arr == null) {
					continue;
				}
				for (JsonElement elem : arr) {
					String mixinName = pkg + "." + elem.getAsString();
					String resource = mixinName.replace('.', '/') + ".class";
					ClassNode mixinNode = readClassNode(cl, resource);
					List<String> targets = extractMixinTargets(mixinNode);
					for (MethodNode mn : mixinNode.methods) {
						List<String> injectSpecs = extractInjectMethods(mn);
						if (injectSpecs.isEmpty()) {
							continue;
						}
						for (String targetInternal : targets) {
							ClassNode targetNode = readClassNode(cl, targetInternal + ".class");
							for (String spec : injectSpecs) {
								if (!matchesAnyTargetMethod(targetNode, spec)) {
									failures.add(mixinName + "#" + mn.name + ": @Inject target '" + spec + "' missing on " + targetInternal);
								}
							}
						}
					}
				}
			}
		}
		assertTrue(failures.isEmpty(), "Invalid @Inject targets found:\n" + String.join("\n", failures));
	}

	@Test
	void sodiumAndLithiumCompatMixinConfigsPassFullBytecodeAudit() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		List<String> failures = new ArrayList<>();

		String[] compatConfigs = new String[]{
			"cubic_bigint.compat.sodium.mixins.json",
			"cubic_bigint.compat.lithium.mixins.json"
		};

		int totalCompatMixins = 0;
		for (String configName : compatConfigs) {
			try (InputStream stream = cl.getResourceAsStream(configName)) {
				assertNotNull(stream, "Missing compat mixin config: " + configName);
				JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
				assertTrue(!root.get("required").getAsBoolean(), configName + " must have required=false");
				String pluginClass = root.get("plugin").getAsString();
				assertDoesNotThrow(
					() -> Class.forName(pluginClass, false, cl),
					"Compat mixin plugin missing: " + pluginClass
				);
				String pkg = root.get("package").getAsString();

				for (String section : new String[]{"mixins", "client"}) {
					JsonArray arr = root.getAsJsonArray(section);
					if (arr == null) {
						continue;
					}
					for (JsonElement elem : arr) {
						totalCompatMixins++;
						String mixinName = pkg + "." + elem.getAsString();
						ClassNode mixinNode = readClassNode(cl, mixinName.replace('.', '/') + ".class");
						List<String> targets = extractMixinTargets(mixinNode);
						assertTrue(!targets.isEmpty(), mixinName + " must declare @Mixin target");

						for (String targetInternal : targets) {
							ClassNode targetNode = readClassNode(cl, targetInternal + ".class");
							// LithiumLevelHeightMixin targets methods merged onto Level by Lithium's inline_height.LevelMixin.
							ClassNode lithiumMergedLevel = mixinName.endsWith("LithiumLevelHeightMixin")
								? readClassNode(cl, "net/caffeinemc/mods/lithium/mixin/world/inline_height/LevelMixin.class")
								: null;

							for (FieldNode fn : mixinNode.fields) {
								if (!hasAnnotation(fn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
									continue;
								}
								if (!hasFieldInHierarchy(cl, targetNode, fn.name, fn.desc)) {
									failures.add(mixinName + ": missing @Shadow field " + fn.name + " " + fn.desc + " on " + targetInternal);
								}
							}
							for (MethodNode mn : mixinNode.methods) {
								if (hasAnnotation(mn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
									if (!hasMethodOnClassOrSuperclass(cl, targetNode, mn.name, mn.desc)) {
										failures.add(mixinName + ": missing @Shadow method " + mn.name + mn.desc + " on " + targetInternal);
									}
								}
								List<String> injectSpecs = extractInjectMethods(mn);
								for (String spec : injectSpecs) {
									boolean found = matchesAnyTargetMethod(targetNode, spec)
										|| (lithiumMergedLevel != null && matchesAnyTargetMethod(lithiumMergedLevel, spec));
									if (!found) {
										failures.add(mixinName + "#" + mn.name + ": @Inject target '" + spec + "' missing on " + targetInternal);
									}
								}
							}
						}
					}
				}
			}
		}

		assertEquals(10, totalCompatMixins, "Expected 5 Sodium + 5 Lithium compat mixins");
		assertTrue(failures.isEmpty(), "Compat mixin bytecode audit failures:\n" + String.join("\n", failures));
	}

	private static List<String> extractInjectMethods(MethodNode mn) {
		List<String> specs = new ArrayList<>();
		if (mn.visibleAnnotations != null) {
			collectInjectSpecs(mn.visibleAnnotations, specs);
		}
		if (mn.invisibleAnnotations != null) {
			collectInjectSpecs(mn.invisibleAnnotations, specs);
		}
		return specs;
	}

	private static void collectInjectSpecs(List<AnnotationNode> annotations, List<String> out) {
		for (AnnotationNode ann : annotations) {
			if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("method".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof String s) {
							out.add(s);
						}
					}
				}
			}
		}
	}

	private static boolean matchesAnyTargetMethod(ClassNode targetNode, String spec) {
		int parenIdx = spec.indexOf('(');
		if (parenIdx >= 0) {
			String name = spec.substring(0, parenIdx);
			String desc = spec.substring(parenIdx);
			return hasMethodDirect(targetNode, name, desc);
		}
		for (MethodNode m : targetNode.methods) {
			if (m.name.equals(spec)) {
				return true;
			}
		}
		return false;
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

	private static boolean hasAnnotation(List<AnnotationNode> list, String desc) {
		if (list == null) {
			return false;
		}
		for (AnnotationNode ann : list) {
			if (desc.equals(ann.desc)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasFieldInHierarchy(ClassLoader cl, ClassNode node, String name, String desc) throws Exception {
		ClassNode cur = node;
		while (cur != null) {
			for (FieldNode f : cur.fields) {
				if (f.name.equals(name) && f.desc.equals(desc)) {
					return true;
				}
			}
			if (cur.superName == null || "java/lang/Object".equals(cur.superName)) {
				break;
			}
			cur = readClassNode(cl, cur.superName + ".class");
		}
		return false;
	}

	private static boolean hasMethodDirect(ClassNode node, String name, String desc) {
		for (MethodNode m : node.methods) {
			if (m.name.equals(name) && m.desc.equals(desc)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasMethodOnClassOrSuperclass(ClassLoader cl, ClassNode node, String name, String desc) throws Exception {
		ClassNode cur = node;
		while (cur != null) {
			for (MethodNode m : cur.methods) {
				if (m.name.equals(name) && m.desc.equals(desc)) {
					return true;
				}
			}
			if (cur.superName == null || "java/lang/Object".equals(cur.superName)) {
				break;
			}
			cur = readClassNode(cl, cur.superName + ".class");
		}
		return false;
	}
}
