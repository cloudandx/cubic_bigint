package org.cloudandx.cubic_bigint.command;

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
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import org.cloudandx.cubic_bigint.coord.SparseBigDecimal;
import org.cloudandx.cubic_bigint.coord.SparseBigInt;
import org.cloudandx.cubic_bigint.coord.SparseVec3;
import org.cloudandx.cubic_bigint.world.BigOriginAnchor;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class UniversalBigCommandsTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void sparseCommandExpressionsRoundTripThroughBigCoordParser() {
		SparseBigInt powMax = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);
		SparseBigInt[] samples = new SparseBigInt[]{
			SparseBigInt.ZERO,
			SparseBigInt.ONE,
			SparseBigInt.NEG_ONE,
			SparseBigInt.of(3_000_000_000L),
			SparseBigInt.of(-987_654_321_012_345L),
			powMax,
			powMax.negate(),
			powMax.add(86L),
			powMax.subtract(SparseBigInt.ONE),
			powMax.negate().add(30L),
			SparseBigInt.powerOfTwo(1000L).add(SparseBigInt.powerOfTwo(500L)).subtract(SparseBigInt.of(17L)),
			SparseBigInt.powerOfTwo(Integer.MAX_VALUE - 1L).multiply(SparseBigInt.of(3L)).add(15L)
		};

		for (SparseBigInt value : samples) {
			String expr = value.toCommandExpression();
			assertFalse(expr.contains(" "), "Command expression must contain no spaces: " + expr);
			SparseBigDecimal reparsed = BigCoordParser.parseSparseExpression(expr);
			assertTrue(reparsed.isInteger(), "Reparsed expression must remain exact integer: " + expr);
			assertEquals(value, reparsed.floor(), "Exact round-trip failed for expression: " + expr);
		}
	}

	@Test
	void clickableLocateTpCommandRoundTripsExtremeCoordinates() {
		SparseBigInt realX = SparseBigInt.powerOfTwo(Integer.MAX_VALUE).add(86L);
		SparseBigInt realY = SparseBigInt.of(-16L);
		SparseBigInt realZ = SparseBigInt.of(30L);

		String structureTp = BigCommandCoordinates.buildClickableTpCommand(realX, null, realZ);
		assertEquals("/tp @s 2^2147483647+86 ~ 30", structureTp);

		String biomeTp = BigCommandCoordinates.buildClickableTpCommand(realX, realY, realZ);
		assertEquals("/tp @s 2^2147483647+86 -16 30", biomeTp);

		String[] parts = biomeTp.split(" ");
		assertEquals(5, parts.length);
		assertEquals(realX, BigCoordParser.parseSparseExpression(parts[2]).floor());
		assertEquals(realY, BigCoordParser.parseSparseExpression(parts[3]).floor());
		assertEquals(realZ, BigCoordParser.parseSparseExpression(parts[4]).floor());
	}

	@Test
	void frameProjectionSupportsInFrameAndDetectsOutOfFrameAtExtremeOrigin() {
		SparseBigInt powMax = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);
		BigOriginAnchor origin = BigOriginAnchor.forTargetSparseWorldPosition(
			new SparseVec3(SparseBigDecimal.of(powMax), SparseBigDecimal.ZERO, SparseBigDecimal.ZERO)
		);

		// Target 42 blocks ahead of 2^2147483647 is cleanly inside the local frame.
		SparseVec3 nearTarget = new SparseVec3(
			SparseBigDecimal.of(powMax.add(42L)).add(SparseBigDecimal.HALF),
			SparseBigDecimal.of(70L),
			SparseBigDecimal.of(-15L)
		);
		BigCommandCoordinates.LocalResolution inFrame = BigCommandCoordinates.toFrameLocal(nearTarget, origin, false);
		assertTrue(inFrame.withinLocalFrame());
		assertEquals(42.5, inFrame.localVec().x, 1.0e-6);
		assertEquals(70.0, inFrame.localVec().y, 1.0e-6);
		assertEquals(-15.0, inFrame.localVec().z, 1.0e-6);

		// Target at world origin (0, 70, 0) while standing at 2^2147483647 must NOT wrap to local (0, 70, 0).
		SparseVec3 farTarget = new SparseVec3(
			SparseBigDecimal.ZERO,
			SparseBigDecimal.of(70L),
			SparseBigDecimal.ZERO
		);
		BigCommandCoordinates.LocalResolution outFrame = BigCommandCoordinates.toFrameLocal(farTarget, origin, false);
		assertFalse(outFrame.withinLocalFrame());
		assertEquals(BigCommandCoordinates.OUT_OF_FRAME_SENTINEL, outFrame.localVec().x);
		assertEquals(70.0, outFrame.localVec().y, 1.0e-6);
		assertEquals(0.0, outFrame.localVec().z, 1.0e-6);
	}

	@Test
	void twoDimensionalCommandsIgnoreUnusedYAxisUnderVerticalOrigin() {
		SparseBigInt powMax = SparseBigInt.powerOfTwo(Integer.MAX_VALUE);
		BigOriginAnchor verticalOrigin = BigOriginAnchor.forTargetSparseWorldPosition(
			new SparseVec3(
				SparseBigDecimal.of(powMax),
				SparseBigDecimal.of(SparseBigInt.powerOfTwo(500L)),
				SparseBigDecimal.ZERO
			)
		);
		WorldCoordinates columnCoords = new WorldCoordinates(
			new WorldCoordinate(true, 16.0),
			WorldCoordinates.UNUSED,
			new WorldCoordinate(true, -32.0)
		);
		SparseVec3 anchor = new SparseVec3(
			SparseBigDecimal.of(powMax.add(10L)),
			SparseBigDecimal.of(SparseBigInt.powerOfTwo(500L).add(64L)),
			SparseBigDecimal.of(5L)
		);

		SparseVec3 resolvedWorld = BigCommandCoordinates.resolveWorldPosition(columnCoords, anchor);
		BigCommandCoordinates.LocalResolution local = BigCommandCoordinates.toFrameLocal(
			resolvedWorld,
			verticalOrigin,
			columnCoords.y() == WorldCoordinates.UNUSED
		);
		assertTrue(local.withinLocalFrame(), "2D command must stay in-frame even with huge vertical origin");
		assertEquals(26.0, local.localVec().x, 1.0e-6);
		assertEquals(0.0, local.localVec().y, 1.0e-6);
		assertEquals(-27.0, local.localVec().z, 1.0e-6);
	}

	@Test
	void realWorldBlockChunkAndDoubleFormattersReflectFloatingOrigin() {
		BigOriginAnchor threeBillion = BigOriginAnchor.forTargetSparseWorldPosition(
			new SparseVec3(
				SparseBigDecimal.of(3_000_000_000L),
				SparseBigDecimal.ZERO,
				SparseBigDecimal.of(-3_000_000_000L)
			)
		);
		int localX = (int) (3_000_000_000L - threeBillion.sparseOriginBlockX().longValueExact()) + 5;
		int localZ = (int) (-3_000_000_000L - threeBillion.sparseOriginBlockZ().longValueExact()) - 3;
		String[] blockCoords = BigCommandCoordinates.formatRealBlockCoords(new BlockPos(localX, 64, localZ), threeBillion);
		assertEquals("3000000005", blockCoords[0]);
		assertEquals("64", blockCoords[1]);
		assertEquals("-3000000003", blockCoords[2]);

		String realChunk = BigCommandCoordinates.formatRealChunkCoords(new ChunkPos(0, 0), threeBillion);
		assertTrue(realChunk.startsWith("[") && realChunk.endsWith("]"));
		assertTrue(realChunk.contains(threeBillion.sparseOriginChunkX().toCompactString(24)));

		String realDouble = BigCommandCoordinates.formatRealDoubleCoord(localX + 0.5, threeBillion.sparseOriginBlockX());
		assertEquals("3000000005.5", realDouble);
	}

	@Test
	void selectorExpressionScannerSplitsOnSelectorDelimitersOnly() {
		String input = "x=2^2147483647+5,y=(10^2+6),z=-2^2147483647,distance=..10]";
		int xEnd = BigCommandCoordinates.scanSelectorExpressionEnd(input, 2);
		assertEquals("2^2147483647+5", input.substring(2, xEnd));

		int yStart = xEnd + 3; // skips ",y="
		int yEnd = BigCommandCoordinates.scanSelectorExpressionEnd(input, yStart);
		assertEquals("(10^2+6)", input.substring(yStart, yEnd));
		assertEquals(SparseBigInt.of(106L), BigCoordParser.parseSparseExpression(input.substring(yStart, yEnd)).floor());

		int zStart = yEnd + 3; // skips ",z="
		int zEnd = BigCommandCoordinates.scanSelectorExpressionEnd(input, zStart);
		assertEquals("-2^2147483647", input.substring(zStart, zEnd));
		assertEquals(
			SparseBigInt.powerOfTwo(Integer.MAX_VALUE).negate(),
			BigCoordParser.parseSparseExpression(input.substring(zStart, zEnd)).floor()
		);
	}

	@Test
	void everyCommandMixinInjectRedirectAndModifyConstantMatchesRealMinecraftBytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		List<String> failures = new ArrayList<>();
		int auditedMixins = 0;

		try (InputStream stream = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(stream);
			JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			String pkg = root.get("package").getAsString();
			JsonArray mixins = root.getAsJsonArray("mixins");

			for (JsonElement elem : mixins) {
				String rel = elem.getAsString();
				if (!rel.startsWith("command.") && !"world.ForceLoadCommandMixin".equals(rel)) {
					continue;
				}
				auditedMixins++;
				String mixinClassName = pkg + "." + rel;
				ClassNode mixinNode = readClassNode(cl, mixinClassName.replace('.', '/') + ".class", true);
				List<String> targets = extractMixinTargets(mixinNode);
				assertFalse(targets.isEmpty(), "Missing @Mixin target on " + mixinClassName);

				for (String targetInternal : targets) {
					ClassNode targetNode = readClassNode(cl, targetInternal + ".class", false);
					for (MethodNode mn : mixinNode.methods) {
						auditInjectorAnnotations(mixinClassName, mn, targetInternal, targetNode, failures);
					}
				}
			}
		}

		assertTrue(auditedMixins >= 22, "Expected at least 22 command mixins audited, found " + auditedMixins);
		assertTrue(failures.isEmpty(), "Command mixin bytecode audit failures:\n" + String.join("\n", failures));
	}

	private static void auditInjectorAnnotations(
		String mixinName,
		MethodNode mn,
		String targetInternal,
		ClassNode targetNode,
		List<String> failures
	) {
		List<AnnotationNode> all = new ArrayList<>();
		if (mn.visibleAnnotations != null) {
			all.addAll(mn.visibleAnnotations);
		}
		if (mn.invisibleAnnotations != null) {
			all.addAll(mn.invisibleAnnotations);
		}
		for (AnnotationNode ann : all) {
			boolean isInject = "Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc);
			boolean isRedirect = "Lorg/spongepowered/asm/mixin/injection/Redirect;".equals(ann.desc);
			boolean isModifyConstant = "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;".equals(ann.desc);
			if (!isInject && !isRedirect && !isModifyConstant) {
				continue;
			}
			List<String> methodSpecs = getStringList(ann, "method");
			List<AnnotationNode> atNodes = getAtNodes(ann);
			List<AnnotationNode> constNodes = getConstantNodes(ann);

			for (String spec : methodSpecs) {
				List<MethodNode> matched = findTargetMethods(targetNode, spec);
				if (matched.isEmpty()) {
					failures.add(mixinName + "#" + mn.name + ": target method '" + spec + "' missing on " + targetInternal);
					continue;
				}
				for (AnnotationNode at : atNodes) {
					String atValue = getString(at, "value");
					String atTarget = getString(at, "target");
					if ("INVOKE".equals(atValue) && atTarget != null) {
						boolean foundInvoke = matched.stream().anyMatch(tm -> containsMethodInsn(tm, atTarget));
						if (!foundInvoke) {
							failures.add(
								mixinName + "#" + mn.name + ": INVOKE target '" + atTarget + "' not found in "
									+ targetInternal + "#" + spec
							);
						}
					}
				}
				for (AnnotationNode cNode : constNodes) {
					Object expected = extractConstantValue(cNode);
					if (expected != null) {
						boolean foundConst = matched.stream().anyMatch(tm -> containsLdcConstant(tm, expected));
						if (!foundConst) {
							failures.add(
								mixinName + "#" + mn.name + ": @Constant(" + expected + ") not found in "
									+ targetInternal + "#" + spec
							);
						}
					}
				}
			}
		}
	}

	private static boolean containsMethodInsn(MethodNode targetMethod, String fullTarget) {
		// Format: Lowner/Class;name(desc)ret
		int semi = fullTarget.indexOf(';');
		int paren = fullTarget.indexOf('(');
		if (semi <= 1 || paren <= semi) {
			return false;
		}
		String owner = fullTarget.substring(1, semi);
		String name = fullTarget.substring(semi + 1, paren);
		String desc = fullTarget.substring(paren);
		for (AbstractInsnNode insn = targetMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
			if (insn instanceof MethodInsnNode mi
				&& owner.equals(mi.owner)
				&& name.equals(mi.name)
				&& desc.equals(mi.desc)) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsLdcConstant(MethodNode targetMethod, Object expected) {
		for (AbstractInsnNode insn = targetMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
			if (insn instanceof LdcInsnNode ldc && expected.equals(ldc.cst)) {
				return true;
			}
		}
		return false;
	}

	private static Object extractConstantValue(AnnotationNode cNode) {
		if (cNode.values == null) {
			return null;
		}
		for (int i = 0; i < cNode.values.size(); i += 2) {
			String key = (String) cNode.values.get(i);
			if ("intValue".equals(key) || "doubleValue".equals(key) || "floatValue".equals(key) || "longValue".equals(key)) {
				return cNode.values.get(i + 1);
			}
		}
		return null;
	}

	private static List<MethodNode> findTargetMethods(ClassNode targetNode, String spec) {
		List<MethodNode> out = new ArrayList<>();
		int paren = spec.indexOf('(');
		if (paren >= 0) {
			String name = spec.substring(0, paren);
			String desc = spec.substring(paren);
			for (MethodNode m : targetNode.methods) {
				if (m.name.equals(name) && m.desc.equals(desc)) {
					out.add(m);
				}
			}
		} else {
			for (MethodNode m : targetNode.methods) {
				if (m.name.equals(spec)) {
					out.add(m);
				}
			}
		}
		return out;
	}

	private static List<String> getStringList(AnnotationNode ann, String key) {
		List<String> out = new ArrayList<>();
		if (ann.values == null) {
			return out;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if (key.equals(ann.values.get(i))) {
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
		return out;
	}

	private static String getString(AnnotationNode ann, String key) {
		if (ann.values == null) {
			return null;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if (key.equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof String s) {
				return s;
			}
		}
		return null;
	}

	private static List<AnnotationNode> getAtNodes(AnnotationNode ann) {
		List<AnnotationNode> out = new ArrayList<>();
		if (ann.values == null) {
			return out;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if ("at".equals(ann.values.get(i))) {
				Object val = ann.values.get(i + 1);
				if (val instanceof AnnotationNode single) {
					out.add(single);
				} else if (val instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof AnnotationNode nested) {
							out.add(nested);
						}
					}
				}
			}
		}
		return out;
	}

	private static List<AnnotationNode> getConstantNodes(AnnotationNode ann) {
		List<AnnotationNode> out = new ArrayList<>();
		if (ann.values == null) {
			return out;
		}
		for (int i = 0; i < ann.values.size(); i += 2) {
			if ("constant".equals(ann.values.get(i))) {
				Object val = ann.values.get(i + 1);
				if (val instanceof AnnotationNode single) {
					out.add(single);
				} else if (val instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof AnnotationNode nested) {
							out.add(nested);
						}
					}
				}
			}
		}
		return out;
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
