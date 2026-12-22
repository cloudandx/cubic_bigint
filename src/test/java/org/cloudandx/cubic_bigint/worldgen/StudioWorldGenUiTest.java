package org.cloudandx.cubic_bigint.worldgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.client.gui.worldgen.TerrainPreviewRenderer;
import org.cloudandx.cubic_bigint.client.gui.worldgen.VoxelDioramaVolume;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.config.LakeConfig;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;
import org.cloudandx.cubic_bigint.worldgen.config.OreConfig;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsHistory;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicPerlinOctaves;
import org.cloudandx.cubic_bigint.worldgen.noise.CubicTerrainSampler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class StudioWorldGenUiTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	// ---- 1. SettingsHistory tests ----

	@Test
	void settingsHistorySupportsUndoRedoAndNoOpOnEqualState() {
		CustomCubicSettings opened = CustomCubicSettings.defaults();
		opened.waterLevel = 70.0F;
		SettingsHistory<CustomCubicSettings> history = new SettingsHistory<>(
			opened,
			CustomCubicSettings.defaults(),
			CustomCubicSettings::copy
		);

		assertFalse(history.canUndo());
		assertFalse(history.canRedo());
		assertFalse(history.hasUnsavedChanges());
		assertTrue(history.differsFromDefaults());

		// Recording an equal state must be a no-op
		CustomCubicSettings same = opened.copy();
		assertFalse(history.recordChange(same));
		assertEquals(0, history.undoCount());

		// Record two edits
		CustomCubicSettings step1 = opened.copy();
		step1.waterLevel = 80.0F;
		assertTrue(history.recordChange(step1));
		assertTrue(history.canUndo());
		assertFalse(history.canRedo());
		assertTrue(history.hasUnsavedChanges());
		assertEquals(1, history.undoCount());

		CustomCubicSettings step2 = step1.copy();
		step2.biomeSize = 7;
		assertTrue(history.recordChange(step2));
		assertEquals(2, history.undoCount());

		// Undo step2 -> step1 -> opened
		CustomCubicSettings afterUndo1 = history.undo();
		assertEquals(80.0F, afterUndo1.waterLevel);
		assertEquals(4, afterUndo1.biomeSize);
		assertTrue(history.canRedo());
		assertEquals(1, history.redoCount());

		// Equal-state recordChange must NOT clear redo stack
		assertFalse(history.recordChange(afterUndo1.copy()));
		assertTrue(history.canRedo());
		assertEquals(1, history.redoCount());

		CustomCubicSettings afterUndo2 = history.undo();
		assertEquals(70.0F, afterUndo2.waterLevel);
		assertFalse(history.canUndo());
		assertFalse(history.hasUnsavedChanges());
		assertEquals(2, history.redoCount());

		// Redo once -> step1
		CustomCubicSettings afterRedo1 = history.redo();
		assertEquals(80.0F, afterRedo1.waterLevel);
		assertEquals(1, history.undoCount());
		assertEquals(1, history.redoCount());

		// New edit clears redo stack
		CustomCubicSettings branch = afterRedo1.copy();
		branch.riverSize = 2;
		assertTrue(history.recordChange(branch));
		assertFalse(history.canRedo());
		assertEquals(0, history.redoCount());
		assertEquals(2, history.undoCount());
	}

	@Test
	void settingsHistoryCapsUndoStackAt64Entries() {
		assertEquals(64, SettingsHistory.MAX_HISTORY);
		CustomCubicSettings initial = CustomCubicSettings.defaults();
		SettingsHistory<CustomCubicSettings> history = new SettingsHistory<>(
			initial,
			CustomCubicSettings.defaults(),
			CustomCubicSettings::copy
		);

		for (int i = 1; i <= 80; i++) {
			CustomCubicSettings next = initial.copy();
			next.waterLevel = 63.0F + i;
			assertTrue(history.recordChange(next));
		}

		assertEquals(SettingsHistory.MAX_HISTORY, history.undoCount());
		assertEquals(143.0F, history.current().waterLevel);

		int steps = 0;
		CustomCubicSettings cur = history.current();
		while (history.canUndo()) {
			cur = history.undo();
			steps++;
		}
		assertEquals(64, steps);
		// Oldest surviving state after 80 pushes with 64-cap is waterLevel = 63 + (80 - 64) = 79
		assertEquals(79.0F, cur.waterLevel);
	}

	@Test
	void settingsHistoryRevertToOpenedAndResetToDefaultsAreUndoableAndIsolated() {
		CustomCubicSettings opened = CustomCubicSettings.defaults();
		opened.waterLevel = 90.0F;
		SettingsHistory<CustomCubicSettings> history = new SettingsHistory<>(
			opened,
			CustomCubicSettings.defaults(),
			CustomCubicSettings::copy
		);

		// Deep copy isolation on constructor input & returned snapshots
		opened.waterLevel = -999.0F;
		assertEquals(90.0F, history.openedSnapshot().waterLevel);
		assertEquals(90.0F, history.current().waterLevel);

		CustomCubicSettings leaked = history.current();
		leaked.waterLevel = 555.0F;
		leaked.ores.clear();
		assertEquals(90.0F, history.current().waterLevel);
		assertFalse(history.current().ores.isEmpty());

		// Edit to 120, then revertToOpened() -> undoable
		CustomCubicSettings edited = history.current();
		edited.waterLevel = 120.0F;
		history.recordChange(edited);
		assertTrue(history.hasUnsavedChanges());

		CustomCubicSettings reverted = history.revertToOpened();
		assertEquals(90.0F, reverted.waterLevel);
		assertFalse(history.hasUnsavedChanges());
		assertTrue(history.differsFromDefaults());
		assertTrue(history.canUndo());

		// Undo the revert -> back to 120
		assertEquals(120.0F, history.undo().waterLevel);
		assertTrue(history.hasUnsavedChanges());

		// resetToDefaults() -> undoable
		CustomCubicSettings reset = history.resetToDefaults();
		assertEquals(63.0F, reset.waterLevel);
		assertFalse(history.differsFromDefaults());
		assertTrue(history.hasUnsavedChanges());
		assertTrue(history.canUndo());

		// Undo the reset -> back to 120
		assertEquals(120.0F, history.undo().waterLevel);
	}

	// ---- 2. SettingsValidation & JSON tests ----

	@Test
	void parseDoubleValidAndInvalidCases() {
		var ok1 = SettingsValidation.parseDouble(" 64.5 ", -100.0, 100.0, false);
		assertTrue(ok1.valid());
		assertEquals(64.5, ok1.value(), 1.0e-9);

		var okSci = SettingsValidation.parseDouble("1.5e2", 0.0, 1000.0, true);
		assertTrue(okSci.valid());
		assertEquals(150.0, okSci.value(), 1.0e-9);

		var blank = SettingsValidation.parseDouble("   ", 0.0, 10.0, false);
		assertFalse(blank.valid());
		assertEquals("validation.empty", blank.errorKey());
		assertEquals("gui.cubic_bigint.worldgen.validation.empty", blank.fullTranslationKey());

		var nullVal = SettingsValidation.parseDouble(null, 0.0, 10.0, false);
		assertFalse(nullVal.valid());
		assertEquals("validation.empty", nullVal.errorKey());

		var nonNum = SettingsValidation.parseDouble("abc", 0.0, 10.0, false);
		assertFalse(nonNum.valid());
		assertEquals("validation.not_number", nonNum.errorKey());

		var suffix = SettingsValidation.parseDouble("10.0d", 0.0, 20.0, false);
		assertFalse(suffix.valid());
		assertEquals("validation.not_number", suffix.errorKey());

		var nan = SettingsValidation.parseDouble("NaN", -100.0, 100.0, false);
		assertFalse(nan.valid());
		assertEquals("validation.not_finite", nan.errorKey());

		var inf = SettingsValidation.parseDouble("Infinity", -100.0, 100.0, false);
		assertFalse(inf.valid());
		assertEquals("validation.not_finite", inf.errorKey());

		var nonPos = SettingsValidation.parseDouble("0", 0.0, 100.0, true);
		assertFalse(nonPos.valid());
		assertEquals("validation.must_be_positive", nonPos.errorKey());

		var negPos = SettingsValidation.parseDouble("-5", -100.0, 100.0, true);
		assertFalse(negPos.valid());
		assertEquals("validation.must_be_positive", negPos.errorKey());

		var outOfRange = SettingsValidation.parseDouble("500", -100.0, 100.0, false);
		assertFalse(outOfRange.valid());
		assertEquals("validation.out_of_range", outOfRange.errorKey());
		assertEquals(2, outOfRange.errorArgs().length);
	}

	@Test
	void parseIntAndParseLongValidAndInvalidCases() {
		assertEquals(42, SettingsValidation.parseInt("42", 0, 100).value());
		assertEquals("validation.empty", SettingsValidation.parseInt("", 0, 100).errorKey());
		assertEquals("validation.not_number", SettingsValidation.parseInt("3.14", 0, 100).errorKey());
		assertEquals("validation.out_of_range", SettingsValidation.parseInt("101", 0, 100).errorKey());
		assertEquals("validation.out_of_range", SettingsValidation.parseInt("999999999999", 0, 100).errorKey());

		assertEquals(Long.MIN_VALUE, SettingsValidation.parseLong(Long.toString(Long.MIN_VALUE), Long.MIN_VALUE, Long.MAX_VALUE).value());
		assertEquals(Long.MAX_VALUE, SettingsValidation.parseLong(Long.toString(Long.MAX_VALUE), Long.MIN_VALUE, Long.MAX_VALUE).value());
		assertEquals("validation.empty", SettingsValidation.parseLong(" ", -10L, 10L).errorKey());
		assertEquals("validation.not_number", SettingsValidation.parseLong("12x", -10L, 10L).errorKey());
		assertEquals("validation.out_of_range", SettingsValidation.parseLong("-11", -10L, 10L).errorKey());
		assertEquals("validation.out_of_range", SettingsValidation.parseLong("99999999999999999999999", Long.MIN_VALUE, Long.MAX_VALUE).errorKey());
	}

	@Test
	void validateCustomCubicJsonEnforcesStrictSyntaxAndFieldTypes() {
		// Compact & pretty for every built-in preset
		for (CustomCubicSettings.PresetMeta meta : CustomCubicSettings.builtInPresetMeta()) {
			CustomCubicSettings sample = meta.create();
			var compactRes = SettingsValidation.validateCustomCubicJson(sample.toJson(false));
			assertTrue(compactRes.valid(), "Compact JSON failed for " + meta.key() + ": " + compactRes.fallbackDetail());
			assertEquals(sample, compactRes.value());

			var prettyRes = SettingsValidation.validateCustomCubicJson(sample.toJson(true));
			assertTrue(prettyRes.valid(), "Pretty JSON failed for " + meta.key() + ": " + prettyRes.fallbackDetail());
			assertEquals(sample, prettyRes.value());
		}

		// Empty rejected
		var empty = SettingsValidation.validateCustomCubicJson("   ");
		assertFalse(empty.valid());
		assertEquals("validation.empty", empty.errorKey());

		// Syntax errors rejected
		var brokenSyntax = SettingsValidation.validateCustomCubicJson("{\"waterLevel\": 63");
		assertFalse(brokenSyntax.valid());
		assertEquals("validation.json_syntax", brokenSyntax.errorKey());

		var trailing = SettingsValidation.validateCustomCubicJson("{} trailing");
		assertFalse(trailing.valid());
		assertEquals("validation.json_syntax", trailing.errorKey());

		var arrayRoot = SettingsValidation.validateCustomCubicJson("[]");
		assertFalse(arrayRoot.valid());
		assertEquals("validation.json_syntax", arrayRoot.errorKey());

		// Wrong field types rejected with field name detail
		var strForFloat = SettingsValidation.validateCustomCubicJson("{\"waterLevel\": \"high\"}");
		assertFalse(strForFloat.valid());
		assertEquals("validation.json_type", strForFloat.errorKey());
		assertEquals("waterLevel", strForFloat.errorArgs()[0]);

		var intForBool = SettingsValidation.validateCustomCubicJson("{\"caves\": 1}");
		assertFalse(intForBool.valid());
		assertEquals("validation.json_type", intForBool.errorKey());
		assertEquals("caves", intForBool.errorArgs()[0]);

		var badPeriod = SettingsValidation.validateCustomCubicJson("{\"lowNoisePeriodX\": 0}");
		assertFalse(badPeriod.valid());
		assertEquals("validation.json_type", badPeriod.errorKey());
		assertEquals("lowNoisePeriodX", badPeriod.errorArgs()[0]);

		var badMode = SettingsValidation.validateCustomCubicJson("{\"generatorMode\": \"UNKNOWN\"}");
		assertFalse(badMode.valid());
		assertEquals("validation.json_type", badMode.errorKey());
		assertEquals("generatorMode", badMode.errorArgs()[0]);

		var badOre = SettingsValidation.validateCustomCubicJson("{\"standardOres\": [{\"spawnSize\": \"big\"}]}");
		assertFalse(badOre.valid());
		assertEquals("validation.json_type", badOre.errorKey());
		assertEquals("standardOres[0].spawnSize", badOre.errorArgs()[0]);

		var badRouter = SettingsValidation.validateCustomCubicJson("{\"noiseRouter\": {\"finalDensity\": {\"scaleX\": -2}}}");
		assertFalse(badRouter.valid());
		assertEquals("validation.json_type", badRouter.errorKey());
		assertEquals("noiseRouter.finalDensity.scaleX", badRouter.errorArgs()[0]);
	}

	@Test
	void validateFlatLayerHandlesNormalExtremeAndInvertedRanges() {
		var normal = SettingsValidation.validateFlatLayer(-64L, 63L);
		assertTrue(normal.valid());
		assertEquals(128L, normal.value());

		var single = SettingsValidation.validateFlatLayer(0L, 0L);
		assertTrue(single.valid());
		assertEquals(1L, single.value());

		var extreme = SettingsValidation.validateFlatLayer(Long.MIN_VALUE, Long.MAX_VALUE);
		assertTrue(extreme.valid());
		assertEquals(Long.MAX_VALUE, extreme.value());

		var inverted = SettingsValidation.validateFlatLayer(100L, 10L);
		assertFalse(inverted.valid());
		assertEquals("validation.inverted_range", inverted.errorKey());
		assertEquals("100", inverted.errorArgs()[0]);
		assertEquals("10", inverted.errorArgs()[1]);
	}

	// ---- 3. CustomCubicSettings, FlatCubicSettings & CubicWorldPresets isolation tests ----

	@Test
	void customCubicSettingsPageDifferencesAndResetPageAreIsolated() {
		CustomCubicSettings def = CustomCubicSettings.defaults();
		assertEquals(0, def.countDifferencesFrom(def));
		for (int p = 0; p < 5; p++) {
			assertEquals(0, def.countPageDifferencesFrom(p, def));
		}
		assertThrows(IllegalArgumentException.class, () -> def.countPageDifferencesFrom(5, def));
		assertThrows(IllegalArgumentException.class, () -> def.resetPageToDefaults(-1));

		for (int targetPage = 0; targetPage < 5; targetPage++) {
			CustomCubicSettings s = CustomCubicSettings.defaults();
			// Modify all 5 pages distinctly
			s.waterLevel = 99.0F;
			s.villages = false;
			s.ores.add(OreConfig.uniform(Blocks.TNT.defaultBlockState(), 5, 2, 0.5F, -1.0F, 1.0F).build());
			s.lakes.add(LakeConfig.createDefaultFor(Blocks.SLIME_BLOCK.defaultBlockState()));
			s.heightOffset = 128.0F;
			s.lowNoiseOctaves = 8;
			s.noiseRouter = s.noiseRouter.toBuilder()
				.aquifers(false)
				.finalDensity(new NoiseRouterConfig.Channel(true, 2.0F, 1.0F, 1.0F, 1.5F, 0.2F))
				.build();

			int[] before = new int[5];
			int totalBefore = 0;
			for (int p = 0; p < 5; p++) {
				before[p] = s.countPageDifferencesFrom(p, def);
				assertTrue(before[p] > 0, "Expected non-zero diff on page " + p);
				totalBefore += before[p];
			}
			assertEquals(totalBefore, s.countDifferencesFrom(def));

			// Reset ONLY targetPage
			s.resetPageToDefaults(targetPage);
			assertEquals(0, s.countPageDifferencesFrom(targetPage, def), "Page " + targetPage + " should be reset to 0 diffs");
			for (int p = 0; p < 5; p++) {
				if (p != targetPage) {
					assertEquals(before[p], s.countPageDifferencesFrom(p, def),
						"Resetting page " + targetPage + " must not alter page " + p);
				}
			}
		}
	}

	@Test
	void resetTerrainParametersToDefaultsRestoresBrokenTerrainWhilePreservingNonTerrainConfig() {
		CustomCubicSettings s = CustomCubicSettings.defaults();
		s.villages = false;
		s.ores.clear();
		s.lakes.clear();
		s.noiseRouter = s.noiseRouter.toBuilder()
			.temperature(new NoiseRouterConfig.Channel(true, 2.0F, 1.0F, 2.0F, 1.5F, 0.25F))
			.finalDensity(new NoiseRouterConfig.Channel(false, 1.0F, 1.0F, 1.0F, 1.0F, -10.0F))
			.build();
		s.heightOffset = -100_000.0F;
		s.waterLevel = -500.0F;
		s.lowNoisePeriodX = 9999.0;

		s.resetTerrainParametersToDefaults();

		assertEquals(63.0F, s.waterLevel);
		assertEquals(64.0F, s.heightOffset);
		assertEquals(CustomCubicSettings.DEFAULT_MAIN_PERIOD_XZ, s.lowNoisePeriodX, 1.0e-9);
		assertEquals(NoiseRouterConfig.Channel.IDENTITY, s.noiseRouter.finalDensity());
		// Non-terrain settings remain intact
		assertFalse(s.villages);
		assertTrue(s.ores.isEmpty());
		assertTrue(s.lakes.isEmpty());
		assertEquals(2.0F, s.noiseRouter.temperature().scaleX());
	}

	@Test
	void flatCubicSettingsDetectsAndFixesInvertedLayersWithCopyIsolation() {
		FlatCubicSettings flat = FlatCubicSettings.defaults();
		assertFalse(flat.hasInvertedLayers());
		assertEquals(0, flat.countDifferencesFrom(FlatCubicSettings.defaults()));

		FlatCubicSettings.Layer inverted = new FlatCubicSettings.Layer(50L, 10L, Blocks.GOLD_BLOCK.defaultBlockState());
		assertTrue(inverted.isInverted());
		assertEquals(10L, inverted.minY());
		assertEquals(50L, inverted.maxY());
		assertFalse(inverted.contains(30L));

		flat.layers.add(inverted);
		assertTrue(flat.hasInvertedLayers());
		assertTrue(flat.countDifferencesFrom(FlatCubicSettings.defaults()) > 0);

		FlatCubicSettings snapshot = flat.copy();
		int fixed = flat.fixInvertedLayers();
		assertEquals(1, fixed);
		assertFalse(flat.hasInvertedLayers());
		assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), flat.blockAt(30L));
		// Deep copy was unaffected
		assertTrue(snapshot.hasInvertedLayers());
	}

	@Test
	void cubicWorldPresetsIsolatesActiveCustomSettingsAndResetsCleanly() {
		try {
			CustomCubicSettings custom = CustomCubicSettings.defaults();
			custom.waterLevel = 123.0F;
			CubicWorldPresets.setActiveCustomSettings(custom);

			// Mutating original caller object must not leak into activeCustomSettings
			custom.waterLevel = -50.0F;
			CustomCubicSettings fetched = CubicWorldPresets.activeCustomSettings();
			assertEquals(123.0F, fetched.waterLevel);

			// Mutating fetched deep copy must not leak into subsequent reads
			fetched.waterLevel = 999.0F;
			fetched.ores.clear();
			assertEquals(123.0F, CubicWorldPresets.activeCustomSettings().waterLevel);
			assertFalse(CubicWorldPresets.activeCustomSettings().ores.isEmpty());

			// Reset restores factory defaults
			CubicWorldPresets.resetActiveCustomSettings();
			assertEquals(CustomCubicSettings.defaults(), CubicWorldPresets.activeCustomSettings());
		} finally {
			CubicWorldPresets.resetActiveCustomSettings();
		}
	}

	// ---- 4. TerrainPreviewRenderer tests ----

	@Test
	void terrainPreviewRendererRendersRichMultiColorOutputAcrossAllModesAndDimensions() {
		int[][] sizes = { { 120, 80 }, { 320, 240 }, { 480, 320 } };
		for (TerrainPreviewRenderer.ViewMode mode : TerrainPreviewRenderer.ViewMode.values()) {
			TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(42L, CustomCubicSettings.defaults());
			renderer.setViewMode(mode);

			for (int[] dim : sizes) {
				int w = dim[0];
				int h = dim[1];
				TerrainPreviewRenderer.RenderResult result = renderer.render(w, h);
				assertEquals(w, result.width());
				assertEquals(h, result.height());
				assertEquals(w * h, result.pixels().length);
				assertEquals(
					TerrainPreviewRenderer.TerrainHealth.Status.OK,
					result.health().status(),
					"Expected OK health for " + mode + " at " + w + "x" + h
				);

				Set<Integer> distinctColors = new HashSet<>();
				int minLuma = 255;
				int maxLuma = 0;
				int saturatedPixels = 0;
				for (int argb : result.pixels()) {
					assertEquals(0xFF, (argb >>> 24) & 0xFF, "Pixel alpha must be opaque");
					distinctColors.add(argb);
					int r = (argb >>> 16) & 0xFF;
					int g = (argb >>> 8) & 0xFF;
					int b = argb & 0xFF;
					int luma = (r * 3 + g * 6 + b) / 10;
					minLuma = Math.min(minLuma, luma);
					maxLuma = Math.max(maxLuma, luma);
					int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
					if (chroma >= 20) {
						saturatedPixels++;
					}
				}
				assertTrue(
					distinctColors.size() >= 15,
					"Expected >= 15 distinct colors for " + mode + " " + w + "x" + h + ", got " + distinctColors.size()
				);
				assertTrue(
					maxLuma - minLuma >= 60,
					"Expected strong contrast (not flat/monochrome) for " + mode + " " + w + "x" + h + ", luma range=" + (maxLuma - minLuma)
				);
				assertTrue(
					saturatedPixels > (w * h) / 10,
					"Expected vibrant non-grey pixels for " + mode + " " + w + "x" + h + ", saturated=" + saturatedPixels
				);
			}
		}
	}

	@Test
	void terrainPreviewRendererHandlesAllFiveJumpTargetsAndFringeLandsPanZoom() {
		TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(42L, CustomCubicSettings.beta173FarLandsPreset());

		for (TerrainPreviewRenderer.JumpTarget target : TerrainPreviewRenderer.JumpTarget.values()) {
			renderer.jumpTo(target);
			assertEquals(target, renderer.activeJumpTarget());

			for (TerrainPreviewRenderer.ViewMode mode : TerrainPreviewRenderer.ViewMode.values()) {
				renderer.setViewMode(mode);
				TerrainPreviewRenderer.RenderResult res = renderer.render(160, 100);
				assertEquals(160 * 100, res.pixels().length);
				assertNotNull(res.health());
				TerrainPreviewRenderer.ProbeResult probe = renderer.probe(80, 50, 160, 100);
				assertNotNull(probe.x());
				assertNotNull(probe.y());
				assertNotNull(probe.z());
				assertFalse(probe.biomeName().isBlank());
			}
		}

		// Explicit pan + zoom stability check at Fringe Lands (6.75e48)
		renderer.jumpTo(TerrainPreviewRenderer.JumpTarget.FRINGE_LANDS);
		assertTrue(renderer.isViewingFringeLands());
		assertTrue(renderer.anchorX().compareTo(BigInteger.TEN.pow(48)) > 0);
		double initialBpp = renderer.blocksPerPixel();

		renderer.setViewMode(TerrainPreviewRenderer.ViewMode.CROSS_SECTION);
		renderer.panByPixels(35.0, -18.0);
		renderer.zoomAt(0.3, 0.7, 0.75, 320, 240);
		assertTrue(Double.isFinite(renderer.panX()));
		assertTrue(Double.isFinite(renderer.panY()));
		assertNotEquals(initialBpp, renderer.blocksPerPixel());
		assertTrue(renderer.isViewingFringeLands());

		TerrainPreviewRenderer.RenderResult afterPanZoom = renderer.render(160, 100);
		assertEquals(160 * 100, afterPanZoom.pixels().length);
		TerrainPreviewRenderer.ProbeResult fringeProbe = renderer.probe(80, 50, 160, 100);
		assertTrue(fringeProbe.x().compareTo(BigInteger.TEN.pow(48)) > 0);
	}

	@Test
	void terrainPreviewRendererDetectsDegenerateTerrainAndRecoversOnReset() {
		for (TerrainPreviewRenderer.ViewMode mode : TerrainPreviewRenderer.ViewMode.values()) {
			CustomCubicSettings s = CustomCubicSettings.defaults();
			TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(BigSeed.ofLong(42L), s);
			renderer.setViewMode(mode);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.OK,
				renderer.render(120, 80).health().status(),
				"Expected OK default health in " + mode
			);

			// 1. Disabled finalDensity with negative offset (in HYBRID mode) -> EMPTY_VOID
			s.generatorMode = GeneratorMode.HYBRID;
			s.noiseRouter = s.noiseRouter.toBuilder()
				.finalDensity(new NoiseRouterConfig.Channel(false, 1.0F, 1.0F, 1.0F, 1.0F, -1.0F))
				.build();
			renderer.updateSettings(s);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.EMPTY_VOID,
				renderer.render(120, 80).health().status(),
				"Expected EMPTY_VOID for disabled negative finalDensity in " + mode
			);

			// Recover via resetTerrainParametersToDefaults()
			s.resetTerrainParametersToDefaults();
			renderer.updateSettings(s);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.OK,
				renderer.render(120, 80).health().status(),
				"Expected OK recovery after reset in " + mode
			);

			// 2. heightOffset = -100000 (on CLASSIC_CUBIC defaults) -> EMPTY_VOID
			s.generatorMode = GeneratorMode.CLASSIC_CUBIC;
			s.heightOffset = -100_000.0F;
			renderer.updateSettings(s);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.EMPTY_VOID,
				renderer.render(120, 80).health().status(),
				"Expected EMPTY_VOID for heightOffset=-100000 in " + mode
			);

			// 3. heightOffset = +100000 -> SOLID_WALL
			s.heightOffset = 100_000.0F;
			renderer.updateSettings(s);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.SOLID_WALL,
				renderer.render(120, 80).health().status(),
				"Expected SOLID_WALL for heightOffset=+100000 in " + mode
			);

			// Recover via resetTerrainParametersToDefaults()
			s.resetTerrainParametersToDefaults();
			renderer.updateSettings(s);
			assertEquals(
				TerrainPreviewRenderer.TerrainHealth.Status.OK,
				renderer.render(120, 80).health().status(),
				"Expected OK recovery from SOLID_WALL in " + mode
			);
		}
	}

	@Test
	void terrainPreviewRendererProbeReturnsExpectedCoordinatesBiomeAndMaterial() {
		CustomCubicSettings s = CustomCubicSettings.defaults();
		s.biome = "minecraft:plains";
		TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(42L, s);
		renderer.setViewMode(TerrainPreviewRenderer.ViewMode.CROSS_SECTION);
		renderer.render(240, 160);

		// Top of plot (high Y sky) -> AIR
		TerrainPreviewRenderer.ProbeResult skyProbe = renderer.probe(120, 4, 240, 160);
		assertEquals("Plains", skyProbe.biomeName());
		assertEquals(TerrainPreviewRenderer.MaterialKind.AIR, skyProbe.material());
		assertTrue(skyProbe.y().longValue() > 150L);

		// Bottom of plot (deep underground) -> SOLID or CAVE
		TerrainPreviewRenderer.ProbeResult deepProbe = renderer.probe(120, 155, 240, 160);
		assertEquals("Plains", deepProbe.biomeName());
		assertTrue(
			deepProbe.material() == TerrainPreviewRenderer.MaterialKind.SOLID
				|| deepProbe.material() == TerrainPreviewRenderer.MaterialKind.CAVE,
			"Expected SOLID or CAVE deep underground, got " + deepProbe.material()
		);
		assertTrue(deepProbe.y().longValue() < 0L);

		// Ocean biome below waterLevel -> WATER (and LAVA when lavaOceans is enabled)
		s.biome = "minecraft:deep_ocean";
		s.waterLevel = 63.0F;
		renderer.updateSettings(s);
		renderer.render(240, 160);
		int waterPy = (int) Math.round(renderer.worldYToScreenY(55.0, 160));
		TerrainPreviewRenderer.ProbeResult waterProbe = renderer.probe(120, waterPy, 240, 160);
		assertEquals("Deep Ocean", waterProbe.biomeName());
		assertEquals(TerrainPreviewRenderer.MaterialKind.WATER, waterProbe.material());

		s.lavaOceans = true;
		renderer.updateSettings(s);
		renderer.render(240, 160);
		TerrainPreviewRenderer.ProbeResult lavaProbe = renderer.probe(120, waterPy, 240, 160);
		assertEquals(TerrainPreviewRenderer.MaterialKind.LAVA, lavaProbe.material());
	}

	// ---- 5. Localization Audit test ----

	@Test
	void localizationFilesHaveIdenticalKeysPlaceholdersAndCoverEveryCodeReference() throws Exception {
		Path enPath = Path.of("src/main/resources/assets/cubic_bigint/lang/en_us.json");
		Path zhPath = Path.of("src/main/resources/assets/cubic_bigint/lang/zh_tw.json");
		assertTrue(Files.isRegularFile(enPath), "Missing en_us.json at " + enPath.toAbsolutePath());
		assertTrue(Files.isRegularFile(zhPath), "Missing zh_tw.json at " + zhPath.toAbsolutePath());

		JsonObject enObj = JsonParser.parseString(Files.readString(enPath, StandardCharsets.UTF_8)).getAsJsonObject();
		JsonObject zhObj = JsonParser.parseString(Files.readString(zhPath, StandardCharsets.UTF_8)).getAsJsonObject();

		Set<String> enKeys = new TreeSet<>(enObj.keySet());
		Set<String> zhKeys = new TreeSet<>(zhObj.keySet());
		assertEquals(enKeys, zhKeys, "en_us.json and zh_tw.json must contain identical key sets");

		Pattern placeholderPattern = Pattern.compile("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z]");
		List<String> parityErrors = new ArrayList<>();
		for (String key : enKeys) {
			JsonElement enEl = enObj.get(key);
			JsonElement zhEl = zhObj.get(key);
			if (!enEl.isJsonPrimitive() || enEl.getAsString().isBlank()) {
				parityErrors.add("Blank en_us value for key: " + key);
				continue;
			}
			if (!zhEl.isJsonPrimitive() || zhEl.getAsString().isBlank()) {
				parityErrors.add("Blank zh_tw value for key: " + key);
				continue;
			}
			int enCount = countMatches(placeholderPattern, enEl.getAsString());
			int zhCount = countMatches(placeholderPattern, zhEl.getAsString());
			if (enCount != zhCount) {
				parityErrors.add("Placeholder mismatch for " + key + ": en_us=" + enCount + ", zh_tw=" + zhCount);
			}
		}
		assertTrue(parityErrors.isEmpty(), "Localization parity errors:\n" + String.join("\n", parityErrors));

		// Scan every Java file under client/gui/worldgen and worldgen/config
		List<Path> scanDirs = List.of(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/client/gui/worldgen"),
			Path.of("src/main/java/org/cloudandx/cubic_bigint/worldgen/config")
		);
		Pattern trCallPattern = Pattern.compile("\\btr\\(\\s*\"([a-z0-9_.-]+)\"");
		Pattern fullKeyPattern = Pattern.compile("\"(gui\\.cubic_bigint\\.worldgen\\.[a-z0-9_.-]+)\"");
		Pattern suffixKeyPattern = Pattern.compile(
			"\"((?:title|tab|action|status|warning|validation|preview|section|field|mode|channel|preset|flat_preset|category|search|graph)\\.[a-z0-9_.]+)\""
		);

		Set<String> referencedKeys = new TreeSet<>();
		for (Path dir : scanDirs) {
			assertTrue(Files.isDirectory(dir), "Missing source dir: " + dir.toAbsolutePath());
			try (Stream<Path> walk = Files.walk(dir)) {
				for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
					String content = Files.readString(file, StandardCharsets.UTF_8);
					Matcher mTr = trCallPattern.matcher(content);
					while (mTr.find()) {
						referencedKeys.add("gui.cubic_bigint.worldgen." + mTr.group(1));
					}
					Matcher mFull = fullKeyPattern.matcher(content);
					while (mFull.find()) {
						String full = mFull.group(1);
						if (!full.endsWith(".")) {
							referencedKeys.add(full);
						}
					}
					Matcher mSuffix = suffixKeyPattern.matcher(content);
					while (mSuffix.find()) {
						referencedKeys.add("gui.cubic_bigint.worldgen." + mSuffix.group(1));
					}
				}
			}
		}

		assertTrue(referencedKeys.size() >= 100, "Expected to discover >= 100 Studio lang keys in source, found " + referencedKeys.size());
		List<String> missing = new ArrayList<>();
		for (String key : referencedKeys) {
			if (!enKeys.contains(key)) {
				missing.add("Missing in en_us.json: " + key);
			}
			if (!zhKeys.contains(key)) {
				missing.add("Missing in zh_tw.json: " + key);
			}
		}
		assertTrue(missing.isEmpty(), "Referenced localization keys missing from lang files:\n" + String.join("\n", missing));
		assertEquals(279, enKeys.size(), "Expected 279 bilingual localization keys");
	}

	@Test
	void round4DefaultsBuiltInPresetsDarkGlassThemeAndWidgetSourceInvariants() throws Exception {
		CustomCubicSettings def = CustomCubicSettings.defaults();
		assertEquals(GeneratorMode.MODERN_NOISE_ROUTER, def.generatorMode);
		assertEquals(FarLandsMode.RELEASE_1_18_2, def.farLandsMode);
		assertEquals(128.0 / 0.534696875, CustomCubicSettings.DEFAULT_SELECTOR_PERIOD_Y, 1.0e-9);
		assertEquals(CustomCubicSettings.DEFAULT_SELECTOR_PERIOD_Y, def.selectorNoisePeriodY, 1.0e-9);
		assertEquals(12.8F, def.selectorNoiseFactor, 1.0e-6F);

		CustomCubicSettings classic = CustomCubicSettings.classicCubicPreset();
		assertEquals(GeneratorMode.CLASSIC_CUBIC, classic.generatorMode);
		assertEquals(FarLandsMode.BETA_1_7_3, classic.farLandsMode);

		List<CustomCubicSettings.PresetMeta> metas = CustomCubicSettings.builtInPresetMeta();
		assertEquals(7, metas.size(), "Expected 7 built-in presets");
		assertEquals("Default (26.4 NoiseRouter)", metas.get(0).key());
		assertEquals(GeneratorMode.MODERN_NOISE_ROUTER, metas.get(0).create().generatorMode);
		assertEquals(FarLandsMode.RELEASE_1_18_2, metas.get(0).create().farLandsMode);
		assertEquals("Classic Cubic (Beta 1.7.3)", metas.get(1).key());
		assertEquals(GeneratorMode.CLASSIC_CUBIC, metas.get(1).create().generatorMode);
		assertEquals(FarLandsMode.BETA_1_7_3, metas.get(1).create().farLandsMode);
		assertEquals("Beta 1.7.3 FarLands", metas.get(2).key());
		assertEquals("Hybrid (Classic + 26.4)", metas.get(3).key());
		assertEquals(GeneratorMode.HYBRID, metas.get(3).create().generatorMode);
		assertEquals("Amplified Cubic", metas.get(4).key());
		assertEquals("Endless Caves", metas.get(5).key());
		assertEquals("Floating Islands", metas.get(6).key());

		// Every built-in preset must round-trip cleanly through JSON without validation errors.
		for (CustomCubicSettings.PresetMeta meta : metas) {
			CustomCubicSettings s = meta.create();
			String json = s.toJson(false);
			assertTrue(SettingsValidation.validateCustomCubicJson(json).valid(),
				"Built-in preset JSON failed validation: " + meta.key());
			CustomCubicSettings parsed = CustomCubicSettings.fromJson(json);
			assertEquals(s.generatorMode, parsed.generatorMode, "GeneratorMode round-trip mismatch for " + meta.key());
			assertEquals(s.farLandsMode, parsed.farLandsMode, "FarLandsMode round-trip mismatch for " + meta.key());
		}

		// Audit ALL UI files under client/gui/worldgen/ for zero leftover neon-cyan or old dark-navy chrome hexes.
		Path uiRoot = Path.of("src/main/java/org/cloudandx/cubic_bigint/client/gui/worldgen");
		List<String> staleHexViolations = new ArrayList<>();
		Pattern staleHex = Pattern.compile("(?i)(38BDF8|0D1117|161B22)");
		try (Stream<Path> walk = Files.walk(uiRoot)) {
			for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
				String src = Files.readString(file, StandardCharsets.UTF_8);
				Matcher m = staleHex.matcher(src);
				if (m.find()) {
					staleHexViolations.add(file.getFileName() + " contains legacy hex " + m.group(1));
				}
			}
		}
		assertTrue(staleHexViolations.isEmpty(),
			"Leftover pre-Round-4 chrome hexes found:\n" + String.join("\n", staleHexViolations));

		// Verify TerrainPreviewWidget uses strictly FilterMode.NEAREST, compact short labels, SDL3 key helpers, and zero bottom jump chips.
		String widgetSrc = Files.readString(uiRoot.resolve("TerrainPreviewWidget.java"), StandardCharsets.UTF_8);
		assertFalse(widgetSrc.contains("FilterMode.LINEAR"), "TerrainPreviewWidget must never use blurry FilterMode.LINEAR");
		assertTrue(widgetSrc.contains("FilterMode.NEAREST"), "TerrainPreviewWidget must use crisp FilterMode.NEAREST");
		assertFalse(widgetSrc.contains("KEY_ESCAPE = 256"), "Must not hardcode GLFW keycode 256");
		assertFalse(widgetSrc.contains("KEY_TAB = 258"), "Must not hardcode GLFW keycode 258");
		assertFalse(widgetSrc.contains("JumpTarget.values()"), "Bottom jump buttons must be removed in favor of direct X/Y/Z inputs");
		assertTrue(widgetSrc.contains("shortLangKey()"), "Preview mode tabs must use compact shortLangKey() labels");
		assertTrue(widgetSrc.contains("action.random_seed_short"), "Seed toolbar must use compact Random label");
		assertTrue(widgetSrc.contains("action.copy_seed_short"), "Seed toolbar must use compact Copy label");
		assertTrue(widgetSrc.contains("isAnyInputFocused()"), "Widget must expose isAnyInputFocused()");
		assertTrue(widgetSrc.contains("unfocusAllInputs()"), "Widget must expose unfocusAllInputs()");
		assertTrue(widgetSrc.contains("event.isCycleFocus()"), "Widget must use SDL3 event.isCycleFocus() for Tab cycling");

		// Verify CustomCubicCustomizeScreen uses full-width StudioSettingRow for Tab 0 pipeline controls.
		String mainScreenSrc = Files.readString(uiRoot.resolve("CustomCubicCustomizeScreen.java"), StandardCharsets.UTF_8);
		assertTrue(mainScreenSrc.contains("StudioSettingRow"),
			"CustomCubicCustomizeScreen must use full-width StudioSettingRow to avoid GeneratorMode/FarLands truncation");
	}

	@Test
	void parseCoordinateExpressionAndDirectXYZCoordinatesWorkAtAllFarLandsLocations() {
		assertEquals(BigInteger.ZERO, TerrainPreviewRenderer.parseCoordinateExpression("0"));
		assertEquals(BigInteger.valueOf(12_550_824L), TerrainPreviewRenderer.parseCoordinateExpression("12550824"));
		assertEquals(BigInteger.valueOf(-12_550_824L), TerrainPreviewRenderer.parseCoordinateExpression("-12550824"));
		assertEquals(BigInteger.valueOf(1_004_065_920L), TerrainPreviewRenderer.parseCoordinateExpression("1_004_065_920"));
		assertEquals(BigInteger.valueOf(25_101_648L), TerrainPreviewRenderer.parseCoordinateExpression("25,101,648"));
		assertEquals(BigInteger.valueOf(53_905_315_916_201_984L), TerrainPreviewRenderer.parseCoordinateExpression("53905315916201984"));
		assertEquals(BigInteger.ONE.shiftLeft(30), TerrainPreviewRenderer.parseCoordinateExpression("2^30"));
		assertEquals(BigInteger.ONE.shiftLeft(30), TerrainPreviewRenderer.parseCoordinateExpression("2**30"));
		assertEquals(BigInteger.ONE.shiftLeft(24).negate(), TerrainPreviewRenderer.parseCoordinateExpression("-2^24"));
		assertEquals(BigInteger.TEN.pow(48), TerrainPreviewRenderer.parseCoordinateExpression("10^48"));
		assertEquals(BigInteger.valueOf(675L).multiply(BigInteger.TEN.pow(46)), TerrainPreviewRenderer.parseCoordinateExpression("6.75e48"));
		assertEquals(BigInteger.valueOf(-53_900_000_000_000_000L), TerrainPreviewRenderer.parseCoordinateExpression("-5.39e16"));
		assertEquals(BigInteger.valueOf(Integer.MAX_VALUE), TerrainPreviewRenderer.parseCoordinateExpression("2^31 - 1"));
		assertEquals(BigInteger.valueOf(500L), TerrainPreviewRenderer.parseCoordinateExpression("(100 + 25) * 4"));
		assertEquals(BigInteger.valueOf(125L), TerrainPreviewRenderer.parseCoordinateExpression("1000 / 8"));

		for (String invalid : new String[]{ null, "", "   ", "abc", "1 / 0", "2^-3", "2^5000", "1e5000", "(1 + 2", "1e", "_123" }) {
			assertThrows(IllegalArgumentException.class, () -> TerrainPreviewRenderer.parseCoordinateExpression(invalid),
				"Expected rejection for invalid coordinate expression: " + invalid);
		}

		// Direct XYZ coordinates update centerX/Y/Z, cameraState, and render crisp 3D + 2D world-aligned lattices:
		// 1) Classic Cubic 32-bit Beta 1.7.3 Edge / Corner / Sky / Farther Far Lands landmarks
		TerrainPreviewRenderer classicRenderer = new TerrainPreviewRenderer(BigSeed.ofLong(42L), CustomCubicSettings.classicCubicPreset());
		BigInteger[][] classicLandmarks = {
			{ BigInteger.valueOf(12_550_824L), BigInteger.valueOf(64L), BigInteger.ZERO },
			{ BigInteger.valueOf(12_550_824L), BigInteger.valueOf(64L), BigInteger.valueOf(12_550_824L) },
			{ BigInteger.ZERO, BigInteger.valueOf(25_101_648L), BigInteger.ZERO },
			{ BigInteger.valueOf(1_004_065_920L), BigInteger.valueOf(64L), BigInteger.ZERO }
		};
		for (BigInteger[] lm : classicLandmarks) {
			classicRenderer.setCenterCoordinates(lm[0], lm[1], lm[2]);
			assertEquals(lm[0], classicRenderer.centerX());
			assertEquals(lm[1], classicRenderer.centerY());
			assertEquals(lm[2], classicRenderer.centerZ());
			TerrainPreviewRenderer.CameraState cam = classicRenderer.cameraState();
			assertEquals(lm[0], cam.anchorX());
			assertEquals(lm[1], cam.anchorY());
			assertEquals(lm[2], cam.anchorZ());

			classicRenderer.setViewMode(TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D);
			TerrainPreviewRenderer.RenderResult r3d = classicRenderer.render(160, 120);
			assertEquals(TerrainPreviewRenderer.TerrainHealth.Status.OK, r3d.health().status(),
				"Expected OK 3D health at classic (" + lm[0] + "," + lm[1] + "," + lm[2] + ")");
			assertTrue(r3d.health().solidRatio() > 0.05 && r3d.health().airRatio() > 0.05);

			classicRenderer.setViewMode(TerrainPreviewRenderer.ViewMode.CROSS_SECTION);
			TerrainPreviewRenderer.RenderResult r2d = classicRenderer.render(160, 120);
			assertEquals(TerrainPreviewRenderer.TerrainHealth.Status.OK, r2d.health().status(),
				"Expected OK 2D health at classic (" + lm[0] + "," + lm[1] + "," + lm[2] + ")");
		}

		// 2) Default 26.4 NoiseRouter 64-bit 1.18.2+ Origin, Layer 1 Plateau, and Layer 3 Tunneling landmarks
		TerrainPreviewRenderer modernRenderer = new TerrainPreviewRenderer(BigSeed.ofLong(42L), CustomCubicSettings.defaults());
		BigInteger[][] modernLandmarks = {
			{ BigInteger.ZERO, BigInteger.valueOf(64L), BigInteger.ZERO },
			{ TerrainPreviewRenderer.parseCoordinateExpression("1808764400000000000000000"), BigInteger.valueOf(160L), BigInteger.ZERO },
			{ TerrainPreviewRenderer.parseCoordinateExpression("608000000000000000000000000"), BigInteger.valueOf(130L), BigInteger.ZERO }
		};
		for (BigInteger[] lm : modernLandmarks) {
			modernRenderer.setCenterCoordinates(lm[0], lm[1], lm[2]);
			modernRenderer.setViewMode(TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D);
			TerrainPreviewRenderer.RenderResult r3d = modernRenderer.render(160, 120);
			assertEquals(TerrainPreviewRenderer.TerrainHealth.Status.OK, r3d.health().status(),
				"Expected OK 3D health at 1.18.2+ (" + lm[0] + "," + lm[1] + "," + lm[2] + ")");
			assertTrue(r3d.health().solidRatio() > 0.05 && r3d.health().airRatio() > 0.05);
		}
	}

	// ---- 6. BigSeed arbitrary-precision parsing, expressions & full-entropy sensitivity ----

	@Test
	void bigSeedParsesHugeDecimalsNegativesExpressionsAndTextHashesDeterministically() {
		// 500-digit and 1000-digit exact decimal integers
		String digits500 = "9" + "1234567890".repeat(49) + "123456789";
		assertEquals(500, digits500.length());
		BigSeed seed500 = BigSeed.parse(digits500);
		assertEquals(new BigInteger(digits500), seed500.value());
		assertEquals(digits500, seed500.canonicalString());
		assertTrue(seed500.exceedsLong());
		assertTrue(seed500.bitLength() > 1600);

		String digits1000 = "-" + "8765432109".repeat(100);
		BigSeed seed1000 = BigSeed.parse(digits1000);
		assertEquals(new BigInteger(digits1000), seed1000.value());
		assertTrue(seed1000.value().signum() < 0);
		assertTrue(seed1000.exceedsLong());

		// Underscore / comma grouped decimals
		assertEquals(BigInteger.valueOf(1_000_000L), BigSeed.parse("1_000_000").value());
		assertEquals(BigInteger.valueOf(-987_654_321L), BigSeed.parse("-987,654,321").value());

		// Math expressions & named constants
		assertEquals(BigInteger.ONE.shiftLeft(256), BigSeed.parse("2^256").value());
		assertEquals(BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE), BigSeed.parse("2**128 - 1").value());
		assertEquals(BigInteger.TEN.pow(100), BigSeed.parse("10^100").value());
		assertEquals(BigInteger.TEN.pow(100), BigSeed.parse("GOOGOL").value());
		assertEquals(BigInteger.valueOf(Long.MAX_VALUE), BigSeed.parse("Long.MAX_VALUE").value());
		assertEquals(BigInteger.valueOf(Long.MIN_VALUE), BigSeed.parse("Long.MIN_VALUE").value());
		assertEquals(BigInteger.valueOf(Integer.MAX_VALUE), BigSeed.parse("Integer.MAX_VALUE").value());
		assertEquals(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE), BigSeed.parse("Long.MAX_VALUE + 1").value());
		assertEquals(BigInteger.valueOf(24L), BigSeed.parse("(2 + 4) * 4").value());
		assertEquals(BigInteger.valueOf(-16L), BigSeed.parse("-2^4").value());

		// Reject exponent > MAX_EXPONENT with validation.seed_exponent_too_large
		assertThrows(IllegalArgumentException.class, () -> BigSeed.parse("2^" + (BigSeed.MAX_EXPONENT + 1)));
		var tooLarge = BigSeed.validate("2^20000");
		assertFalse(tooLarge.valid());
		assertEquals("validation.seed_exponent_too_large", tooLarge.errorKey());
		assertEquals("gui.cubic_bigint.worldgen.validation.seed_exponent_too_large", tooLarge.fullTranslationKey());
		assertEquals(BigSeed.MAX_EXPONENT, tooLarge.errorArgs()[0]);

		var magOverflow = BigSeed.validate("1000^16384");
		assertFalse(magOverflow.valid());
		assertEquals("validation.seed_exponent_too_large", magOverflow.errorKey());

		// Blank / null validate -> ok(null) (inherit vanilla seed)
		var blank = BigSeed.validate("   ");
		assertTrue(blank.valid());
		assertNull(blank.value());
		var nullRes = BigSeed.validate(null);
		assertTrue(nullRes.valid());
		assertNull(nullRes.value());

		// Deterministic 256-bit SHA-256 text hashing
		BigSeed textA1 = BigSeed.parse("Cubic BigInt Studio");
		BigSeed textA2 = BigSeed.parse("Cubic BigInt Studio");
		BigSeed textB = BigSeed.parse("Cubic BigInt Studio!");
		assertEquals(textA1, textA2);
		assertNotEquals(textA1, textB);
		assertTrue(textA1.exceedsLong());
		assertTrue(textA1.bitLength() >= 240 && textA1.bitLength() <= 256);

		// toVanillaLong exactness for 64-bit longs & deterministic SHA-256 folding beyond 64-bit
		for (long v : new long[]{ 0L, 1L, -1L, 42L, Long.MAX_VALUE, Long.MIN_VALUE }) {
			BigSeed s = BigSeed.ofLong(v);
			assertFalse(s.exceedsLong());
			assertEquals(v, s.toVanillaLong());
		}
		BigSeed overMax = BigSeed.of(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE));
		BigSeed overMax2 = BigSeed.of(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.TWO));
		assertTrue(overMax.exceedsLong());
		assertEquals(overMax.toVanillaLong(), BigSeed.parse("Long.MAX_VALUE + 1").toVanillaLong());
		assertNotEquals(overMax.toVanillaLong(), overMax2.toVanillaLong());

		// randomBigInt(128)
		BigSeed rand1 = BigSeed.randomBigInt(128);
		BigSeed rand2 = BigSeed.randomBigInt(128);
		assertTrue(rand1.exceedsLong());
		assertTrue(rand1.bitLength() >= 127 && rand1.bitLength() <= 128);
		assertNotEquals(rand1, rand2);

		// formatCompact preserves leading & trailing digits
		String compact = seed500.formatCompact(20);
		assertEquals(20, compact.length());
		assertTrue(compact.contains("..."));
		assertTrue(compact.startsWith("9123"));
		assertTrue(compact.endsWith("6789"));
	}

	@Test
	void fiveHundredDigitBigSeedSingleDigitDiffChangesPerlinSamplerAndDiorama() {
		String base500 = "7" + "3141592653".repeat(49) + "589793238";
		String lastDigitDiff = base500.substring(0, base500.length() - 1) + "9";
		String highDigitDiff = "8" + base500.substring(1);
		assertEquals(500, base500.length());
		assertEquals(500, lastDigitDiff.length());
		assertEquals(500, highDigitDiff.length());

		BigSeed sBase = BigSeed.parse(base500);
		BigSeed sLast = BigSeed.parse(lastDigitDiff);
		BigSeed sHigh = BigSeed.parse(highDigitDiff);

		// 1. CubicPerlinOctaves sensitivity
		CubicPerlinOctaves octBase = new CubicPerlinOctaves(sBase, "low", 16);
		CubicPerlinOctaves octLast = new CubicPerlinOctaves(sLast, "low", 16);
		CubicPerlinOctaves octHigh = new CubicPerlinOctaves(sHigh, "low", 16);
		double fXZ = 0.01;
		double fY = 0.01;
		int octDiffLast = 0;
		int octDiffHigh = 0;
		for (int i = 0; i < 16; i++) {
			double a = octBase.sample3D(i * 19.0, 64.0 + i, i * 13.0, fXZ, fY, fXZ, FarLandsMode.OFF);
			double b = octLast.sample3D(i * 19.0, 64.0 + i, i * 13.0, fXZ, fY, fXZ, FarLandsMode.OFF);
			double c = octHigh.sample3D(i * 19.0, 64.0 + i, i * 13.0, fXZ, fY, fXZ, FarLandsMode.OFF);
			if (Math.abs(a - b) > 1.0e-6) octDiffLast++;
			if (Math.abs(a - c) > 1.0e-6) octDiffHigh++;
		}
		assertTrue(octDiffLast >= 14, "500-digit last-digit diff must alter Perlin octaves, diffs=" + octDiffLast);
		assertTrue(octDiffHigh >= 14, "500-digit high-digit diff must alter Perlin octaves, diffs=" + octDiffHigh);

		// 2. CubicTerrainSampler sensitivity
		CustomCubicSettings settings = CustomCubicSettings.defaults();
		CubicTerrainSampler sampBase = new CubicTerrainSampler(sBase, settings);
		CubicTerrainSampler sampLast = new CubicTerrainSampler(sLast, settings);
		CubicTerrainSampler sampHigh = new CubicTerrainSampler(sHigh, settings);
		int sampDiffLast = 0;
		int sampDiffHigh = 0;
		for (int i = 0; i < 12; i++) {
			BigInteger x = BigInteger.valueOf(i * 23L);
			BigInteger y = BigInteger.valueOf(64L);
			BigInteger z = BigInteger.valueOf(i * 17L);
			double a = sampBase.sampleDensity(x, y, z, 0.1, 0.2);
			double b = sampLast.sampleDensity(x, y, z, 0.1, 0.2);
			double c = sampHigh.sampleDensity(x, y, z, 0.1, 0.2);
			if (Math.abs(a - b) > 1.0e-6) sampDiffLast++;
			if (Math.abs(a - c) > 1.0e-6) sampDiffHigh++;
		}
		assertTrue(sampDiffLast >= 10, "500-digit last-digit diff must alter CubicTerrainSampler, diffs=" + sampDiffLast);
		assertTrue(sampDiffHigh >= 10, "500-digit high-digit diff must alter CubicTerrainSampler, diffs=" + sampDiffHigh);

		// 3. VoxelDioramaVolume sensitivity
		VoxelDioramaVolume volBase = VoxelDioramaVolume.build(
			sampBase, settings, sBase,
			BigInteger.ZERO, BigInteger.valueOf(64L), BigInteger.ZERO,
			0.0, 0.0, 0.0, 1.5, 1.725, 64.0, 0.0, false,
			TerrainPreviewRenderer.renderPool(), new AtomicBoolean(false)
		);
		VoxelDioramaVolume volLast = VoxelDioramaVolume.build(
			sampLast, settings, sLast,
			BigInteger.ZERO, BigInteger.valueOf(64L), BigInteger.ZERO,
			0.0, 0.0, 0.0, 1.5, 1.725, 64.0, 0.0, false,
			TerrainPreviewRenderer.renderPool(), new AtomicBoolean(false)
		);
		assertNotNull(volBase);
		assertNotNull(volLast);
		int voxelDiffs = 0;
		for (int vx = 0; vx < volBase.sizeX(); vx += 4) {
			for (int vz = 0; vz < volBase.sizeZ(); vz += 4) {
				if (volBase.surfaceVoxelY(vx, vz) != volLast.surfaceVoxelY(vx, vz)) {
					voxelDiffs++;
				}
			}
		}
		assertTrue(voxelDiffs >= 20, "Expected distinct VoxelDioramaVolume surfaces for 500-digit single-digit diff, got " + voxelDiffs);
	}

	@Test
	void customCubicSettingsWorldSeedRoundtripValidationCopyAndReset() {
		CustomCubicSettings def = CustomCubicSettings.defaults();
		assertEquals("", def.worldSeed);
		assertEquals(BigSeed.ofLong(999L), def.resolveBigSeed(999L));

		CustomCubicSettings s = CustomCubicSettings.defaults();
		s.worldSeed = "2^256 + 1337";
		assertEquals(1, s.countPageDifferencesFrom(0, def));
		assertEquals(1, s.countDifferencesFrom(def));
		assertNotEquals(def, s);

		// Deep copy & equals/hashCode
		CustomCubicSettings copy = s.copy();
		assertEquals(s, copy);
		assertEquals(s.hashCode(), copy.hashCode());
		assertEquals(BigInteger.ONE.shiftLeft(256).add(BigInteger.valueOf(1337L)), s.resolveBigSeed(42L).value());

		// Compact & pretty JSON roundtrip
		var compactRes = SettingsValidation.validateCustomCubicJson(s.toJson(false));
		assertTrue(compactRes.valid());
		assertEquals(s, compactRes.value());
		assertEquals("2^256 + 1337", compactRes.value().worldSeed);

		var prettyRes = SettingsValidation.validateCustomCubicJson(s.toJson(true));
		assertTrue(prettyRes.valid());
		assertEquals(s, prettyRes.value());

		// Strict JSON rejects invalid exponent & non-string worldSeed
		var badExp = SettingsValidation.validateCustomCubicJson("{\"worldSeed\": \"2^99999\"}");
		assertFalse(badExp.valid());
		assertEquals("validation.json_type", badExp.errorKey());
		assertEquals("worldSeed", badExp.errorArgs()[0]);

		var badType = SettingsValidation.validateCustomCubicJson("{\"worldSeed\": 12345}");
		assertFalse(badType.valid());
		assertEquals("validation.json_type", badType.errorKey());
		assertEquals("worldSeed", badType.errorArgs()[0]);

		// Invalid worldSeed falls back gracefully in resolveBigSeed
		CustomCubicSettings brokenSeed = CustomCubicSettings.defaults();
		brokenSeed.worldSeed = "2^99999";
		assertEquals(BigSeed.ofLong(77L), brokenSeed.resolveBigSeed(77L));

		// resetPageToDefaults(0) resets worldSeed to ""
		s.resetPageToDefaults(0);
		assertEquals("", s.worldSeed);
		assertEquals(0, s.countPageDifferencesFrom(0, def));
	}

	// ---- 7. 3D Perspective Orbit, HD 2.5D Isometric, Volume Cache & Probe tests ----

	@Test
	void perspective3DAndHdIsometricRender720x480OrbitReuseCacheAndProbe() throws Exception {
		TerrainPreviewRenderer renderer = new TerrainPreviewRenderer(BigSeed.ofLong(42L), CustomCubicSettings.defaults());
		Field cachedVolField = TerrainPreviewRenderer.class.getDeclaredField("cachedVolume");
		cachedVolField.setAccessible(true);

		// 1. PERSPECTIVE_3D at 720x480
		renderer.setViewMode(TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D);
		TerrainPreviewRenderer.RenderResult p1 = renderer.render(720, 480);
		assertEquals(720, p1.width());
		assertEquals(480, p1.height());
		assertEquals(TerrainPreviewRenderer.TerrainHealth.Status.OK, p1.health().status());
		assertRichFrame(p1, "PERSPECTIVE_3D 720x480");
		Object vol1 = cachedVolField.get(renderer);
		assertNotNull(vol1, "Expected VoxelDioramaVolume to be cached after 3D render");

		// Orbit camera & zoom -> pixels change smoothly while REUSING exact same VoxelDioramaVolume instance!
		renderer.orbitBy(42.0, 8.0);
		renderer.zoomCamera(1.25);
		TerrainPreviewRenderer.RenderResult p2 = renderer.render(720, 480);
		assertSame(vol1, cachedVolField.get(renderer), "3D orbit/zoom must reuse cached VoxelDioramaVolume with 0 noise resampling");
		assertFalse(Arrays.equals(p1.pixels(), p2.pixels()), "3D orbit/zoom must update rendered pixels");

		// Probe across 3D frame: center hits diorama (SOLID/WATER), top-left corner misses into AIR backdrop
		boolean hit3dTerrain = false;
		for (int py = 120; py <= 360 && !hit3dTerrain; py += 20) {
			for (int px = 180; px <= 540 && !hit3dTerrain; px += 20) {
				TerrainPreviewRenderer.ProbeResult pr = renderer.probe(px, py, 720, 480);
				assertNotNull(pr.x());
				assertNotNull(pr.y());
				assertNotNull(pr.z());
				assertFalse(pr.biomeName().isBlank());
				if (pr.material() == TerrainPreviewRenderer.MaterialKind.SOLID
					|| pr.material() == TerrainPreviewRenderer.MaterialKind.WATER) {
					hit3dTerrain = true;
				}
			}
		}
		assertTrue(hit3dTerrain, "Expected 3D DDA probe to hit solid or water voxel on diorama");
		TerrainPreviewRenderer.ProbeResult corner3d = renderer.probe(2, 2, 720, 480);
		assertEquals(TerrainPreviewRenderer.MaterialKind.AIR, corner3d.material());

		// 2. ISOMETRIC_3D ("2.5D HD") at 720x480 reuses same cached volume!
		renderer.setViewMode(TerrainPreviewRenderer.ViewMode.ISOMETRIC_3D);
		TerrainPreviewRenderer.RenderResult iso1 = renderer.render(720, 480);
		assertSame(vol1, cachedVolField.get(renderer), "Switching to 2.5D HD at same location must reuse cached volume");
		assertEquals(TerrainPreviewRenderer.TerrainHealth.Status.OK, iso1.health().status());
		assertRichFrame(iso1, "ISOMETRIC_3D 720x480");

		renderer.rotateIsometricBy(35.0);
		TerrainPreviewRenderer.RenderResult iso2 = renderer.render(720, 480);
		assertSame(vol1, cachedVolField.get(renderer), "2.5D azimuth rotation must reuse cached VoxelDioramaVolume");
		assertFalse(Arrays.equals(iso1.pixels(), iso2.pixels()), "2.5D rotation must update rendered pixels");

		boolean hitIsoTerrain = false;
		for (int py = 120; py <= 360 && !hitIsoTerrain; py += 20) {
			for (int px = 180; px <= 540 && !hitIsoTerrain; px += 20) {
				TerrainPreviewRenderer.ProbeResult pr = renderer.probe(px, py, 720, 480);
				if (pr.material() == TerrainPreviewRenderer.MaterialKind.SOLID
					|| pr.material() == TerrainPreviewRenderer.MaterialKind.WATER) {
					hitIsoTerrain = true;
				}
			}
		}
		assertTrue(hitIsoTerrain, "Expected 2.5D DDA probe to hit solid or water voxel on diorama");
	}

	// ---- 8. Client WorldGen Mixin Bytecode Audit ----

	@Test
	void clientWorldGenSeedMixinsAreRegisteredAndMatchMinecraft264Bytecode() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		JsonObject mixinConfig;
		try (InputStream in = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(in, "Missing cubic_bigint.mixins.json");
			mixinConfig = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
		String pkg = mixinConfig.get("package").getAsString();
		Set<String> clientMixins = new HashSet<>();
		for (JsonElement elem : mixinConfig.getAsJsonArray("client")) {
			clientMixins.add(elem.getAsString());
		}

		List<String> toAudit = List.of(
			"client.worldgen.CreateWorldScreenWorldTabMixin",
			"client.worldgen.WorldCreationUiStateMixin"
		);
		List<String> failures = new ArrayList<>();
		for (String rel : toAudit) {
			assertTrue(clientMixins.contains(rel), "Missing client mixin in cubic_bigint.mixins.json: " + rel);
			ClassNode mixinNode = readClassNode(cl, (pkg + "." + rel).replace('.', '/') + ".class");
			List<String> targets = extractMixinTargets(mixinNode);
			assertFalse(targets.isEmpty(), "No @Mixin targets found on " + rel);

			for (String target : targets) {
				ClassNode targetNode = readClassNode(cl, target + ".class");
				for (FieldNode fn : mixinNode.fields) {
					if (hasAnnotation(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.fields.stream().anyMatch(f -> f.name.equals(fn.name) && f.desc.equals(fn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow field " + fn.name + ":" + fn.desc + " on " + target);
						}
					}
				}
				for (MethodNode mn : mixinNode.methods) {
					if (hasAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.methods.stream().anyMatch(m -> m.name.equals(mn.name) && m.desc.equals(mn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow method " + mn.name + mn.desc + " on " + target);
						}
					}
					for (String spec : extractInjectSpecs(mn)) {
						int paren = spec.indexOf('(');
						boolean ok = paren >= 0
							? targetNode.methods.stream().anyMatch(m -> m.name.equals(spec.substring(0, paren)) && m.desc.equals(spec.substring(paren)))
							: targetNode.methods.stream().anyMatch(m -> m.name.equals(spec));
						if (!ok) {
							failures.add(rel + "#" + mn.name + ": missing @Inject target " + spec + " on " + target);
						}
					}
				}
			}
		}
		assertTrue(failures.isEmpty(), "Client WorldGen mixin bytecode audit failures:\n" + String.join("\n", failures));
	}

	@Test
	void round4NoiseChunkPromotionRotatingStorageAndFpsOptimizationAudit() throws Exception {
		ClassLoader cl = getClass().getClassLoader();
		JsonObject mixinConfig;
		try (InputStream in = cl.getResourceAsStream("cubic_bigint.mixins.json")) {
			assertNotNull(in, "Missing cubic_bigint.mixins.json");
			mixinConfig = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
		String pkg = mixinConfig.get("package").getAsString();
		Set<String> commonMixins = new HashSet<>();
		for (JsonElement elem : mixinConfig.getAsJsonArray("mixins")) {
			commonMixins.add(elem.getAsString());
		}
		Set<String> clientMixins = new HashSet<>();
		for (JsonElement elem : mixinConfig.getAsJsonArray("client")) {
			clientMixins.add(elem.getAsString());
		}

		List<String> commonAudit = List.of(
			"world.GradientNoiseMixin",
			"world.PerlinNoiseMixin",
			"world.SmearedPerlinNoiseMixin",
			"chunk.LevelChunkMixin"
		);
		List<String> clientAudit = List.of(
			"client.render.RotatingSectionStorageMixin",
			"client.network.ClientPacketListenerMixin"
		);
		List<String> allAudit = new ArrayList<>();
		for (String rel : commonAudit) {
			assertTrue(commonMixins.contains(rel), "Missing common mixin in cubic_bigint.mixins.json: " + rel);
			allAudit.add(rel);
		}
		for (String rel : clientAudit) {
			assertTrue(clientMixins.contains(rel), "Missing client mixin in cubic_bigint.mixins.json: " + rel);
			allAudit.add(rel);
		}

		List<String> failures = new ArrayList<>();
		for (String rel : allAudit) {
			ClassNode mixinNode = readClassNode(cl, (pkg + "." + rel).replace('.', '/') + ".class");
			List<String> targets = extractMixinTargets(mixinNode);
			assertFalse(targets.isEmpty(), "No @Mixin targets found on " + rel);
			for (String target : targets) {
				ClassNode targetNode = readClassNode(cl, target + ".class");
				for (FieldNode fn : mixinNode.fields) {
					if (hasAnnotation(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.fields.stream().anyMatch(f -> f.name.equals(fn.name) && f.desc.equals(fn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow field " + fn.name + ":" + fn.desc + " on " + target);
						}
					}
				}
				for (MethodNode mn : mixinNode.methods) {
					if (hasAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
						boolean ok = targetNode.methods.stream().anyMatch(m -> m.name.equals(mn.name) && m.desc.equals(mn.desc));
						if (!ok) {
							failures.add(rel + ": missing @Shadow method " + mn.name + mn.desc + " on " + target);
						}
					}
					for (String spec : extractInjectSpecs(mn)) {
						int paren = spec.indexOf('(');
						boolean ok = paren >= 0
							? targetNode.methods.stream().anyMatch(m -> m.name.equals(spec.substring(0, paren)) && m.desc.equals(spec.substring(paren)))
							: targetNode.methods.stream().anyMatch(m -> m.name.equals(spec));
						if (!ok) {
							failures.add(rel + "#" + mn.name + ": missing @Inject target " + spec + " on " + target);
						}
					}
				}
			}
		}
		assertTrue(failures.isEmpty(), "Round 4 mixin bytecode audit failures:\n" + String.join("\n", failures));

		// Verify Y=320 cutoff fix & Far Lands FPS optimization invariants in source.
		String levelChunkSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/mixin/chunk/LevelChunkMixin.java"), StandardCharsets.UTF_8);
		assertTrue(levelChunkSrc.contains("cubicBigInt$copyExtraSectionsFromProtoChunk"),
			"LevelChunkMixin must promote ProtoChunk extra vertical sections onto live LevelChunk");
		assertTrue(levelChunkSrc.contains("cubicBigInt$extraSectionsView()") && levelChunkSrc.contains("cubicBigInt$putExtraSection("),
			"LevelChunkMixin must copy non-empty sections from ProtoChunk extra map onto LevelChunk");

		String rotatingSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/mixin/client/render/RotatingSectionStorageMixin.java"), StandardCharsets.UTF_8);
		assertTrue(rotatingSrc.contains("centerY >= -2 && centerY <= 12") && rotatingSrc.contains("sectionGridSizeY / 3"),
			"RotatingSectionStorageMixin must surface-bias vertical window at ground level so Y=320..447 render without sliding");

		String packetSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/mixin/client/network/ClientPacketListenerMixin.java"), StandardCharsets.UTF_8);
		assertTrue(packetSrc.contains("setSectionRangeDirty("),
			"ClientPacketListenerMixin must use narrow setSectionRangeDirty(x, y, z, x, y, z)");
		assertFalse(packetSrc.contains("setSectionDirtyWithNeighbors("),
			"ClientPacketListenerMixin must NOT trigger 27x setSectionDirtyWithNeighbors rebuild storms");

		String genSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/worldgen/CustomCubicChunkGenerator.java"), StandardCharsets.UTF_8);
		assertTrue(genSrc.contains("MAX_EXTRA_ABOVE_BLOCKS = 128"),
			"CustomCubicChunkGenerator must cap extra-above generation to 128 blocks per Far Lands chunk");
		assertTrue(genSrc.contains("pushWorldgenFarLandsMode(") && genSrc.contains("popWorldgenFarLandsMode()"),
			"CustomCubicChunkGenerator must push/pop FarLandsMode around modernDelegate()");
	}

	private static void assertRichFrame(TerrainPreviewRenderer.RenderResult result, String label) {
		Set<Integer> distinctColors = new HashSet<>();
		int minLuma = 255;
		int maxLuma = 0;
		int saturated = 0;
		for (int argb : result.pixels()) {
			assertEquals(0xFF, (argb >>> 24) & 0xFF, label + " pixel alpha must be opaque");
			distinctColors.add(argb);
			int r = (argb >>> 16) & 0xFF;
			int g = (argb >>> 8) & 0xFF;
			int b = argb & 0xFF;
			int luma = (r * 3 + g * 6 + b) / 10;
			minLuma = Math.min(minLuma, luma);
			maxLuma = Math.max(maxLuma, luma);
			int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
			if (chroma >= 20) {
				saturated++;
			}
		}
		assertTrue(distinctColors.size() >= 100, label + " expected >= 100 distinct colors, got " + distinctColors.size());
		assertTrue(maxLuma - minLuma >= 80, label + " expected strong contrast, luma range=" + (maxLuma - minLuma));
		assertTrue(saturated > result.pixels().length / 10, label + " expected vibrant colors, saturated=" + saturated);
	}

	private static ClassNode readClassNode(ClassLoader cl, String path) throws Exception {
		try (InputStream in = cl.getResourceAsStream(path)) {
			assertNotNull(in, "Missing class resource: " + path);
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return node;
		}
	}

	private static List<String> extractMixinTargets(ClassNode node) {
		List<String> out = new ArrayList<>();
		if (node.invisibleAnnotations == null) {
			return out;
		}
		for (AnnotationNode ann : node.invisibleAnnotations) {
			if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				String key = String.valueOf(ann.values.get(i));
				if ("value".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof Type t) {
							out.add(t.getInternalName());
						}
					}
				} else if ("targets".equals(key) && ann.values.get(i + 1) instanceof List<?> list) {
					for (Object item : list) {
						if (item instanceof String s) {
							out.add(s.replace('.', '/'));
						}
					}
				}
			}
		}
		return out;
	}

	private static boolean hasAnnotation(List<AnnotationNode> vis, List<AnnotationNode> invis, String desc) {
		if (vis != null && vis.stream().anyMatch(a -> desc.equals(a.desc))) {
			return true;
		}
		return invis != null && invis.stream().anyMatch(a -> desc.equals(a.desc));
	}

	private static List<String> extractInjectSpecs(MethodNode mn) {
		List<String> out = new ArrayList<>();
		List<AnnotationNode> all = new ArrayList<>();
		if (mn.visibleAnnotations != null) all.addAll(mn.visibleAnnotations);
		if (mn.invisibleAnnotations != null) all.addAll(mn.invisibleAnnotations);
		for (AnnotationNode ann : all) {
			if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc) || ann.values == null) {
				continue;
			}
			for (int i = 0; i < ann.values.size(); i += 2) {
				if ("method".equals(ann.values.get(i))) {
					Object val = ann.values.get(i + 1);
					if (val instanceof List<?> list) {
						for (Object item : list) {
							if (item instanceof String s) out.add(s);
						}
					} else if (val instanceof String s) {
						out.add(s);
					}
				}
			}
		}
		return out;
	}

	@Test
	void round7FarLandsToggleSixEraMenuAndHistoricalEngineHook() throws Exception {
		FarLandsMode[] enabled = FarLandsMode.enabledValues();
		assertEquals(3, enabled.length, "Expected only the 3 implemented Far Lands eras to be exposed in UI");
		assertEquals(FarLandsMode.BETA_1_7_3, enabled[0]);
		assertEquals(FarLandsMode.BETA_1_8, enabled[1]);
		assertEquals(FarLandsMode.RELEASE_1_18_2, enabled[2]);

		FarLandsMode cursor = enabled[0];
		for (int i = 0; i < enabled.length; i++) {
			assertTrue(cursor.isEnabled(), "nextEnabled() must never cycle to OFF");
			assertTrue(cursor.isNoisePortReady(), "UI eras must all have ready noise ports");
			cursor = cursor.nextEnabled();
		}
		assertEquals(enabled[0], cursor, "nextEnabled() must wrap cleanly over implemented eras");
		assertEquals(FarLandsMode.BETA_1_7_3, FarLandsMode.OFF.nextEnabled());

		assertTrue(FarLandsMode.OFF.isNoisePortReady());
		assertTrue(FarLandsMode.BETA_1_7_3.isNoisePortReady());
		assertTrue(FarLandsMode.BETA_1_8.isNoisePortReady());
		assertTrue(FarLandsMode.RELEASE_1_18_2.isNoisePortReady());
		assertFalse(FarLandsMode.INDEV_20100223.isNoisePortReady());
		assertFalse(FarLandsMode.INFDEV_20100227.isNoisePortReady());
		assertFalse(FarLandsMode.INFDEV_20100327.isNoisePortReady());

		assertEquals(FarLandsMode.INFDEV_20100227, FarLandsMode.byName("INFDEV_20100227_20100325", FarLandsMode.OFF));
		assertEquals(FarLandsMode.BETA_1_8, FarLandsMode.byName("BETA_1_8_1_13_2", FarLandsMode.OFF));

		CustomCubicSettings s = CustomCubicSettings.defaults();
		assertTrue(s.isFarLandsEnabled());
		s.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		assertEquals(FarLandsMode.BETA_1_7_3, s.farLandsMode);
		s.setFarLandsEnabled(false);
		assertFalse(s.isFarLandsEnabled());
		assertEquals(FarLandsMode.OFF, s.farLandsMode);
		s.setFarLandsEnabled(true);
		assertTrue(s.isFarLandsEnabled());
		assertEquals(FarLandsMode.BETA_1_7_3, s.farLandsMode, "Re-enabling Far Lands must restore previous era");

		for (FarLandsMode mode : FarLandsMode.values()) {
			CustomCubicSettings roundTrip = CustomCubicSettings.defaults();
			roundTrip.selectFarLandsEra(mode);
			String json = roundTrip.toJson(false);
			assertTrue(SettingsValidation.validateCustomCubicJson(json).valid(), "JSON invalid for " + mode);
			CustomCubicSettings parsed = CustomCubicSettings.fromJson(json);
			assertEquals(mode, parsed.farLandsMode, "JSON round-trip mismatch for " + mode);
		}
		CustomCubicSettings disabledViaFlag = CustomCubicSettings.fromJson("{\"farLandsMode\":\"BETA_1_7_3\",\"enableFarLands\":false}");
		assertEquals(FarLandsMode.OFF, disabledViaFlag.farLandsMode);

		String screenSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/client/gui/worldgen/CustomCubicCustomizeScreen.java"),
			StandardCharsets.UTF_8
		);
		assertTrue(screenSrc.contains("field.far_lands_enabled"), "Basic tab must expose Enable Far Lands toggle");
		assertTrue(screenSrc.contains("if (this.settings.isFarLandsEnabled())"), "Era selector must appear only when Far Lands toggle is ON");

		var testEngine = new org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise.HistoricalNoiseEngine() {
			@Override
			public FarLandsMode era() {
				return FarLandsMode.INDEV_20100223;
			}

			@Override
			public double[] sampleLatticeRegion(
				BigSeed seed,
				CustomCubicSettings settings,
				org.cloudandx.cubic_bigint.coord.SparseBigInt startBlockX,
				org.cloudandx.cubic_bigint.coord.SparseBigInt startBlockY,
				org.cloudandx.cubic_bigint.coord.SparseBigInt startBlockZ,
				int sizeX,
				int sizeY,
				int sizeZ,
				double[] biomeBaseGrid,
				double[] biomeVarGrid
			) {
				double[] out = new double[sizeX * sizeY * sizeZ];
				java.util.Arrays.fill(out, 42.25);
				return out;
			}

			@Override
			public double sampleDensity(
				BigSeed seed,
				CustomCubicSettings settings,
				org.cloudandx.cubic_bigint.coord.SparseBigInt blockX,
				org.cloudandx.cubic_bigint.coord.SparseBigInt blockY,
				org.cloudandx.cubic_bigint.coord.SparseBigInt blockZ,
				double biomeBaseHeight,
				double biomeHeightVariation
			) {
				return 42.25;
			}
		};
		org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise.registerEngine(testEngine);
		try {
			assertTrue(org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise.hasRegisteredEngine(FarLandsMode.INDEV_20100223));
			CustomCubicSettings indevSettings = CustomCubicSettings.defaults();
			indevSettings.selectFarLandsEra(FarLandsMode.INDEV_20100223);
			CubicTerrainSampler sampler = new CubicTerrainSampler(BigSeed.ofLong(12345L), indevSettings);
			assertEquals(42.25, sampler.sampleDensity(BigInteger.ZERO, BigInteger.valueOf(64), BigInteger.ZERO, 0.1, 0.1), 1.0e-12);
			assertEquals(
				42.25,
				sampler.sampleDensity(
					org.cloudandx.cubic_bigint.coord.SparseBigInt.of(33554432L),
					org.cloudandx.cubic_bigint.coord.SparseBigInt.of(64L),
					org.cloudandx.cubic_bigint.coord.SparseBigInt.ZERO,
					0.1,
					0.1
				),
				1.0e-12
			);
			double[] lattice = sampler.sampleLatticeRegion(
				BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO,
				2, 2, 2, new double[4], new double[4]
			);
			assertEquals(8, lattice.length);
			assertEquals(42.25, lattice[0], 1.0e-12);
		} finally {
			org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise.unregisterEngine(FarLandsMode.INDEV_20100223);
		}
		assertFalse(org.cloudandx.cubic_bigint.worldgen.noise.HistoricalFarLandsNoise.hasRegisteredEngine(FarLandsMode.INDEV_20100223));
	}

	@Test
	void round8FarLandsAbove320SkyAndVoidTogglesAndMixinAudit() throws Exception {
		// 1. Defaults, copy, diff, reset, and strict/lenient JSON round-trip.
		CustomCubicSettings def = CustomCubicSettings.defaults();
		assertTrue(def.allowFarLandsAbove320);
		assertTrue(def.skyFarLands);
		assertTrue(def.voidFarLands);

		CustomCubicSettings custom = def.copy();
		custom.allowFarLandsAbove320 = false;
		custom.skyFarLands = false;
		custom.voidFarLands = false;
		assertEquals(3, custom.countPageDifferencesFrom(0, def));

		String json = custom.toJson(false);
		assertTrue(SettingsValidation.validateCustomCubicJson(json).valid(), "Round 8 JSON must validate strictly");
		CustomCubicSettings parsedStrict = CustomCubicSettings.fromJsonStrict(json);
		CustomCubicSettings parsedLenient = CustomCubicSettings.fromJson(json);
		assertFalse(parsedStrict.allowFarLandsAbove320);
		assertFalse(parsedStrict.skyFarLands);
		assertFalse(parsedStrict.voidFarLands);
		assertEquals(custom, parsedStrict);
		assertEquals(custom, parsedLenient);

		custom.resetPageToDefaults(0);
		assertTrue(custom.allowFarLandsAbove320);
		assertTrue(custom.skyFarLands);
		assertTrue(custom.voidFarLands);

		// 2. Classic Cubic horizontal Far Lands Y>320 toggle.
		double[] bBase = new double[25];
		double[] bVar = new double[25];
		java.util.Arrays.fill(bBase, 0.125);
		java.util.Arrays.fill(bVar, 0.1);

		CustomCubicSettings allow320 = CustomCubicSettings.classicCubicPreset();
		allow320.allowFarLandsAbove320 = true;
		CubicTerrainSampler allowSampler = new CubicTerrainSampler(BigSeed.ofLong(42L), allow320);
		double[] aboveAllowed = allowSampler.sampleLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO,
			5, 17, 5, bBase, bVar
		);
		boolean anySolidAbove320 = false;
		for (double d : aboveAllowed) {
			if (d > 0.0) {
				anySolidAbove320 = true;
				break;
			}
		}
		assertTrue(anySolidAbove320, "Horizontal Far Lands with allowFarLandsAbove320=true must break past Y=320");

		CustomCubicSettings cap320 = CustomCubicSettings.classicCubicPreset();
		cap320.allowFarLandsAbove320 = false;
		CubicTerrainSampler capSampler = new CubicTerrainSampler(BigSeed.ofLong(42L), cap320);
		double[] aboveCapped = capSampler.sampleLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO,
			5, 17, 5, bBase, bVar
		);
		for (double d : aboveCapped) {
			assertTrue(d < 0.0, "Horizontal Far Lands with allowFarLandsAbove320=false must cap at Y=319, got " + d);
		}
		assertTrue(
			capSampler.sampleDensity(BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO, 0.125, 0.1) < 0.0,
			"Single-point sample at Y=320 must be air when allowFarLandsAbove320=false"
		);

		// 3. Independent Sky (+Y) and Void (-Y) Far Lands toggles (including allowAbove320=false + skyFarLands=true).
		CustomCubicSettings skyOnly = CustomCubicSettings.classicCubicPreset();
		skyOnly.allowFarLandsAbove320 = false;
		skyOnly.skyFarLands = true;
		skyOnly.voidFarLands = false;
		CubicTerrainSampler skyOnlySampler = new CubicTerrainSampler(BigSeed.ofLong(42L), skyOnly);

		double[] skyAt25M = skyOnlySampler.sampleLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(25_101_664L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar
		);
		boolean anySkySolid = false;
		for (double d : skyAt25M) {
			if (d > 0.0) {
				anySkySolid = true;
				break;
			}
		}
		assertTrue(anySkySolid, "Sky Far Lands must still generate at Y=+25.1M when skyFarLands=true even if allowAbove320=false");

		double[] voidSuppressed = skyOnlySampler.sampleLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_664L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar
		);
		for (double d : voidSuppressed) {
			assertTrue(d > 0.0, "Void Far Lands must be suppressed (solid deep underground) when voidFarLands=false, got " + d);
		}

		CustomCubicSettings voidOnly = CustomCubicSettings.classicCubicPreset();
		voidOnly.skyFarLands = false;
		voidOnly.voidFarLands = true;
		CubicTerrainSampler voidOnlySampler = new CubicTerrainSampler(BigSeed.ofLong(42L), voidOnly);

		double[] skySuppressed = voidOnlySampler.sampleLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(25_101_664L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar
		);
		for (double d : skySuppressed) {
			assertTrue(d < 0.0, "Sky Far Lands must be suppressed (clean open sky) when skyFarLands=false, got " + d);
		}

		// Ultra-sparse Sky suppression up to +2^2,147,483,647.
		double ultraSkySuppressed = voidOnlySampler.sampleDensity(
			org.cloudandx.cubic_bigint.coord.SparseBigInt.ZERO,
			org.cloudandx.cubic_bigint.coord.SparseBigInt.powerOfTwo(2_147_483_647L),
			org.cloudandx.cubic_bigint.coord.SparseBigInt.ZERO,
			0.125,
			0.1
		);
		assertTrue(ultraSkySuppressed < 0.0, "Sky Far Lands at +2^2,147,483,647 must stay air when skyFarLands=false");

		double[] voidAt25M = voidOnlySampler.sampleLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_664L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar
		);
		boolean anyVoidCavity = false;
		for (double d : voidAt25M) {
			if (d <= 0.0) {
				anyVoidCavity = true;
				break;
			}
		}
		assertTrue(anyVoidCavity, "Void Far Lands must generate cavities at Y=-25.1M when voidFarLands=true");

		// Horizontal Far Lands remains intact even with both Sky and Void disabled.
		CustomCubicSettings horizOnly = CustomCubicSettings.classicCubicPreset();
		horizOnly.skyFarLands = false;
		horizOnly.voidFarLands = false;
		CubicTerrainSampler horizSampler = new CubicTerrainSampler(BigSeed.ofLong(42L), horizOnly);
		double[] horizGrid = horizSampler.sampleLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(64L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar
		);
		double maxAbsHoriz = 0.0;
		for (double d : horizGrid) {
			maxAbsHoriz = Math.max(maxAbsHoriz, Math.abs(d));
		}
		assertTrue(maxAbsHoriz > 1.0e6, "Horizontal Far Lands must still overflow naturally when Sky & Void are OFF");

		// 4. Modern 26.4 NoiseRouter preview + BigOriginManager Y suppression & slide overrides.
		CustomCubicSettings modernAllow = CustomCubicSettings.defaults();
		modernAllow.selectFarLandsEra(FarLandsMode.BETA_1_7_3);
		modernAllow.allowFarLandsAbove320 = true;
		var modernAllowSampler = new org.cloudandx.cubic_bigint.worldgen.noise.ModernNoiseRouterPreviewSampler(BigSeed.ofLong(42L), modernAllow);
		double[] modernAboveAllowed = modernAllowSampler.samplePreviewLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar, null, null
		);
		boolean anyModernAbove = false;
		for (double d : modernAboveAllowed) {
			if (d > 0.0) {
				anyModernAbove = true;
				break;
			}
		}
		assertTrue(anyModernAbove, "26.4 NoiseRouter Far Lands must break past Y=320 when allowFarLandsAbove320=true");

		CustomCubicSettings modernCap = modernAllow.copy();
		modernCap.allowFarLandsAbove320 = false;
		modernCap.skyFarLands = false;
		modernCap.voidFarLands = false;
		var modernCapSampler = new org.cloudandx.cubic_bigint.worldgen.noise.ModernNoiseRouterPreviewSampler(BigSeed.ofLong(42L), modernCap);
		double[] modernAboveCapped = modernCapSampler.samplePreviewLatticeRegion(
			BigInteger.valueOf(12_550_828L), BigInteger.valueOf(320L), BigInteger.ZERO,
			5, 9, 5, bBase, bVar, null, null
		);
		for (double d : modernAboveCapped) {
			assertTrue(d < 0.0, "26.4 NoiseRouter Far Lands must cap at Y=319 when allowFarLandsAbove320=false");
		}
		double[] modernSkyOff = modernCapSampler.samplePreviewLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(25_101_664L), BigInteger.ZERO,
			3, 5, 3, bBase, bVar, null, null
		);
		for (double d : modernSkyOff) {
			assertTrue(d < 0.0, "26.4 NoiseRouter Sky Far Lands must be clean air when skyFarLands=false");
		}
		double[] modernVoidOff = modernCapSampler.samplePreviewLatticeRegion(
			BigInteger.ZERO, BigInteger.valueOf(-25_101_664L), BigInteger.ZERO,
			3, 5, 3, bBase, bVar, null, null
		);
		for (double d : modernVoidOff) {
			assertTrue(d > 0.0, "26.4 NoiseRouter Void Far Lands must be solid underground when voidFarLands=false");
		}

		// BigOriginManager.wrapGradientCoordinateY honors independent Sky / Void suppression.
		var optsNoSky = new org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions(false, false, true);
		double wrappedPosY = org.cloudandx.cubic_bigint.world.BigOriginManager.wrapGradientCoordinateY(
			25_101_664.0 * 85.5515, FarLandsMode.BETA_1_7_3, optsNoSky
		);
		assertTrue(wrappedPosY >= 0.0 && wrappedPosY < 256.0, "Suppressed +Y must wrap into [0, 256), got " + wrappedPosY);
		double wrappedNegY = org.cloudandx.cubic_bigint.world.BigOriginManager.wrapGradientCoordinateY(
			-25_101_664.0 * 85.5515, FarLandsMode.BETA_1_7_3, optsNoSky
		);
		assertTrue(Math.abs(wrappedNegY) > 1.0e9, "Enabled -Y must stay unwrapped for Void Far Lands, got " + wrappedNegY);

		// Slide override heuristics: false at spawn, true at Far Lands when allowAbove320=true,
		// false at horizontal Far Lands when allowAbove320=false, true at Sky Far Lands when skyFarLands=true.
		var zeroOrigin = org.cloudandx.cubic_bigint.world.BigOriginAnchor.ZERO;
		var flOrigin = org.cloudandx.cubic_bigint.world.BigOriginAnchor.ofChunkOrigin(
			BigInteger.valueOf(784_426L), BigInteger.ZERO, BigInteger.ZERO
		);
		var skyOrigin = org.cloudandx.cubic_bigint.world.BigOriginAnchor.ofChunkOrigin(
			BigInteger.ZERO, BigInteger.valueOf(1_568_854L), BigInteger.ZERO
		);
		var chunk0 = new net.minecraft.world.level.ChunkPos(0, 0);
		assertFalse(org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions.DEFAULT.shouldLiftTopSlideForChunk(zeroOrigin, chunk0, FarLandsMode.BETA_1_7_3));
		assertTrue(org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions.DEFAULT.shouldLiftTopSlideForChunk(flOrigin, chunk0, FarLandsMode.BETA_1_7_3));
		var capWithSky = new org.cloudandx.cubic_bigint.worldgen.config.FarLandsOptions(false, true, true);
		assertFalse(capWithSky.shouldLiftTopSlideForChunk(flOrigin, chunk0, FarLandsMode.BETA_1_7_3));
		assertTrue(capWithSky.shouldLiftTopSlideForChunk(skyOrigin, chunk0, FarLandsMode.BETA_1_7_3));

		// 5. UI source & live MC 26.4.1 ASM bytecode audit for GradientFunctionClampedSamplerMixin.
		String screenSrc = Files.readString(
			Path.of("src/main/java/org/cloudandx/cubic_bigint/client/gui/worldgen/CustomCubicCustomizeScreen.java"),
			StandardCharsets.UTF_8
		);
		assertTrue(screenSrc.contains("field.far_lands_above_320"));
		assertTrue(screenSrc.contains("field.far_lands_sky"));
		assertTrue(screenSrc.contains("field.far_lands_void"));

		ClassLoader cl = StudioWorldGenUiTest.class.getClassLoader();
		ClassNode targetNode = readClassNode(cl, "net/minecraft/world/level/levelgen/densityfunction/generator/GradientFunction$ClampedSampler.class");
		assertTrue(
			targetNode.methods.stream().anyMatch(m -> "compute".equals(m.name) && "(I)F".equals(m.desc)),
			"MC 26.4.1 GradientFunction$ClampedSampler must declare compute(I)F"
		);
		for (String fieldName : List.of("axis", "fromCoordinate", "minCoordinate", "maxCoordinate", "fromValue", "coordinateFactor")) {
			assertTrue(
				targetNode.fields.stream().anyMatch(f -> fieldName.equals(f.name)),
				"MC 26.4.1 GradientFunction$ClampedSampler missing shadowed field: " + fieldName
			);
		}
	}

	private static int countMatches(Pattern pattern, String input) {
		Matcher m = pattern.matcher(input);
		int count = 0;
		while (m.find()) {
			count++;
		}
		return count;
	}
}
