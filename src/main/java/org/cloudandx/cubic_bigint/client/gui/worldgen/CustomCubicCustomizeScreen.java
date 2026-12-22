package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.worldgen.CubicWorldPresets;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.BlockStateStringCodec;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.FarLandsMode;
import org.cloudandx.cubic_bigint.worldgen.config.GeneratorMode;
import org.cloudandx.cubic_bigint.worldgen.config.LakeConfig;
import org.cloudandx.cubic_bigint.worldgen.config.NoiseRouterConfig;
import org.cloudandx.cubic_bigint.worldgen.config.OreConfig;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsHistory;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;
import org.jspecify.annotations.NonNull;

/**
 * Minimalist Modern Minecraft Dark-Glass (Sodium / Modern UI) split-pane workbench for
 * customizing Custom Cubic world generation. Combines 5 direct-access parameter tabs,
 * smooth non-destructive scrolling, spacious zero-truncation setting rows, undo/redo history,
 * safe discard confirmation, and a persistent live multi-view terrain preview.
 */
public final class CustomCubicCustomizeScreen extends Screen {
	private static final int TOTAL_PAGES = 5;
	private static final int HEADER_H = 56;
	private static final int FOOTER_H = 32;
	private static final int NARROW_AUTO_COLLAPSE_WIDTH = 520;
	private static final int SLIDER_H = 24;
	private static final int TOGGLE_H = 21;
	private static final int FIELD_H = 22;
	private static final int ROW_H = 22;
	private static final int STACKED_ROW_H = 35;
	private static final int BTN_H = 20;
	private static final int CARD_PAD_X = 10;
	private static final int CARD_PAD_TOP = 9;
	private static final int CARD_PAD_BOTTOM = 7;
	private static final int CARD_GAP = 10;
	private static final int SECTION_HEADER_STEP = 19;
	private static final int BIOME_ROW_H = 14;
	private static final int DROPDOWN_ROW_H = 16;
	private static final int DROPDOWN_SEARCH_H = 22;

	private static final String[] TAB_LANG_KEYS = {
		"tab.basic",
		"tab.ores",
		"tab.lakes",
		"tab.terrain",
		"tab.noise_router"
	};

	private final CreateWorldScreen parent;
	private final long fallbackWorldSeed;
	private final List<Identifier> allBiomes = new ArrayList<>();
	private final CustomCubicSettings defaults = CustomCubicSettings.defaults();
	private final SettingsHistory<CustomCubicSettings> history;
	private CustomCubicSettings settings;

	// Tab, smooth scroll, and per-tab search state
	private int pageIndex;
	private final int[] pageScrollY = new int[TOTAL_PAGES];
	private final String[] pageSearchQuery = { "", "", "", "", "" };
	private boolean suppressSearchResponder;

	// Persistent live terrain preview state
	private Boolean userPreviewVisible;
	private boolean previewExpanded;
	private boolean draggingPreview;
	private double previewBiomeSize = 64.0;
	private double previewBiomeOffset = 0.0;
	private TerrainPreviewWidget previewWidget;

	// Layout geometry
	private int outerPad;
	private int splitGap;
	private int bodyTop;
	private int bodyBottom;
	private int bodyH;
	private boolean leftPaneVisible;
	private boolean rightPaneVisible;
	private int leftPaneX;
	private int leftPaneW;
	private int searchFrameX;
	private int searchFrameY;
	private int searchFrameW;
	private int searchFrameH;
	private int previewX;
	private int previewY;
	private int previewW;
	private int previewH;
	private int headerTitleMaxRight;
	private int footerStatusLeft;
	private int footerStatusRight;
	private int discardBannerX;
	private int discardBannerY;
	private int discardBannerW;
	private int discardBannerH;

	// Persistent chrome widgets (never torn down on scroll or tab switch)
	private final List<AbstractWidget> chromeWidgets = new ArrayList<>();
	private final CubicGuiWidgets.StudioButton[] tabButtons = new CubicGuiWidgets.StudioButton[TOTAL_PAGES];
	private CubicGuiWidgets.StudioButton undoBtn;
	private CubicGuiWidgets.StudioButton redoBtn;
	private CubicGuiWidgets.StudioButton resetPageBtn;
	private CubicGuiWidgets.StudioButton resetAllBtn;
	private CubicGuiWidgets.StudioButton togglePreviewBtn;
	private CubicGuiWidgets.StudioButton cancelBtn;
	private CubicGuiWidgets.StudioButton revertBtn;
	private CubicGuiWidgets.StudioButton presetsBtn;
	private CubicGuiWidgets.StudioButton doneBtn;
	private EditBox searchBox;
	private CubicGuiWidgets.StudioButton clearSearchBtn;

	// Discard confirmation overlay
	private boolean discardPromptVisible;
	private CubicGuiWidgets.StudioButton discardConfirmBtn;
	private CubicGuiWidgets.StudioButton keepEditingBtn;

	// Tab 0 searchable biome dropdown overlay
	private boolean biomeDropdownOpen;
	private int biomeDropdownScroll;
	private String biomeDropdownQuery = "";
	private boolean dropdownIncludesAll = true;
	private final List<Identifier> filteredDropdownBiomes = new ArrayList<>();
	private EditBox biomeDropdownSearchBox;
	private boolean suppressDropdownResponder;
	private boolean draggingDropdownScrollbar;
	private int dropdownDragOffset;
	private StudioSettingRow biomeTriggerRow;

	// Smooth scrollable parameter viewport
	private final CubicGuiWidgets.SmoothScrollList scrollList = new CubicGuiWidgets.SmoothScrollList(0, 0, 0, 0);
	private final List<CubicGuiWidgets.StudioNumberField> activeNumberFields = new ArrayList<>();
	private final List<CubicGuiWidgets.StudioSlider> activeSliders = new ArrayList<>();
	private StudioSeedField tab0SeedField;
	private CubicGuiWidgets.StudioSlider terrainHeightFactorSlider;
	private CubicGuiWidgets.StudioSlider terrainHeightOffsetSlider;
	private CubicGuiWidgets.StudioSlider terrainHeightVarFactorSlider;

	// Scissored inline biome checklists for Ores (2-col) and Lakes (3-col)
	private final List<Integer> oreBiomeScroll = new ArrayList<>();
	private final List<Integer> lakeBiomeScroll = new ArrayList<>();
	private final List<BiomeChecklistPanel> checklistPanels = new ArrayList<>();
	private BiomeChecklistPanel draggingChecklistPanel;
	private int checklistDragOffset;

	private record BiomeChecklistPanel(boolean isLake, int itemIndex, int x, int baseY, int w, int h, int cols) {
	}

	private record ToggleSpec(
		String langKey,
		boolean defaultValue,
		BooleanSupplier getter,
		Consumer<Boolean> setter,
		boolean refreshPreview
	) {
	}

	private record DropdownRect(int x, int y, int w, int h, int listY, int listH, int visibleRows) {
	}

	public CustomCubicCustomizeScreen(
		CreateWorldScreen parent,
		WorldCreationContext context,
		CustomCubicSettings initialSettings
	) {
		super(CubicStudioTheme.tr("title.custom_cubic"));
		this.parent = parent;
		this.fallbackWorldSeed = context.options().seed();
		CustomCubicSettings opened = initialSettings != null ? initialSettings.copy() : CustomCubicSettings.defaults();
		this.history = new SettingsHistory<>(opened, this.defaults, CustomCubicSettings::copy);
		this.settings = this.history.current();

		Registry<Biome> biomeRegistry = context.worldgenLoadContext().lookupOrThrow(Registries.BIOME);
		biomeRegistry.keySet().stream()
			.sorted(Comparator.comparing(Identifier::toString))
			.forEach(this.allBiomes::add);
		rebuildFilteredDropdownBiomes();
	}

	@Override
	protected void init() {
		TerrainPreviewWidget oldPreview = this.previewWidget;
		this.chromeWidgets.clear();
		this.scrollList.clear();
		this.activeNumberFields.clear();
		this.activeSliders.clear();
		this.checklistPanels.clear();
		this.draggingChecklistPanel = null;
		this.draggingDropdownScrollbar = false;
		this.draggingPreview = false;
		this.biomeTriggerRow = null;
		this.tab0SeedField = null;
		this.terrainHeightFactorSlider = null;
		this.terrainHeightOffsetSlider = null;
		this.terrainHeightVarFactorSlider = null;
		this.biomeDropdownOpen = false;

		computeLayoutGeometry();
		buildHeaderWidgets();
		buildLeftSearchWidgets();
		buildPreviewPane(oldPreview);
		buildFooterWidgets();
		buildDiscardOverlayWidgets();
		buildBiomeDropdownSearchWidget();

		rebuildActiveTabContent();
		syncChromeState();
	}

	@Override
	public void removed() {
		this.draggingPreview = false;
		disposePreview();
		super.removed();
	}

	private void disposePreview() {
		if (this.previewWidget != null) {
			this.previewWidget.dispose();
		}
	}

	private boolean isPreviewVisibleNow() {
		if (this.previewExpanded) {
			return true;
		}
		if (this.userPreviewVisible != null) {
			return this.userPreviewVisible;
		}
		return this.width >= NARROW_AUTO_COLLAPSE_WIDTH;
	}

	private void computeLayoutGeometry() {
		this.outerPad = this.width >= 600 ? 10 : 8;
		this.splitGap = this.width >= 600 ? 8 : 6;
		this.bodyTop = HEADER_H + 4;
		this.bodyBottom = this.height - FOOTER_H - 4;
		this.bodyH = Math.max(60, this.bodyBottom - this.bodyTop);

		boolean showPreview = isPreviewVisibleNow();
		if (!showPreview) {
			this.previewExpanded = false;
		}

		this.rightPaneVisible = showPreview;
		this.leftPaneVisible = !(showPreview && this.previewExpanded);

		int totalBodyW = Math.max(160, this.width - this.outerPad * 2);
		if (showPreview && this.previewExpanded) {
			this.leftPaneX = this.outerPad;
			this.leftPaneW = 0;
			this.previewX = this.outerPad;
			this.previewY = this.bodyTop;
			this.previewW = totalBodyW;
			this.previewH = this.bodyH;
		} else if (showPreview) {
			int avail = Math.max(160, totalBodyW - this.splitGap);
			int minLeft = avail < 400 ? Math.max(150, avail * 54 / 100) : 230;
			int minPreview = Math.min(200, avail - minLeft);
			int targetPreview = (int) Math.round(avail * 0.45);
			this.previewW = Math.max(minPreview, Math.min(targetPreview, avail - minLeft));
			this.leftPaneW = Math.max(120, avail - this.previewW);
			this.leftPaneX = this.outerPad;
			this.previewX = this.leftPaneX + this.leftPaneW + this.splitGap;
			this.previewY = this.bodyTop;
			this.previewH = this.bodyH;
		} else {
			this.leftPaneX = this.outerPad;
			this.leftPaneW = totalBodyW;
			this.previewX = 0;
			this.previewY = 0;
			this.previewW = 0;
			this.previewH = 0;
		}

		this.searchFrameX = this.leftPaneX + 8;
		this.searchFrameY = this.bodyTop + 6;
		this.searchFrameW = Math.max(60, this.leftPaneW - 16);
		this.searchFrameH = 19;

		int listTop = this.searchFrameY + this.searchFrameH + 6;
		int listH = Math.max(24, this.bodyBottom - listTop - 5);
		this.scrollList.setViewport(this.leftPaneX + 2, listTop, Math.max(40, this.leftPaneW - 4), listH);
		this.scrollList.setWheelStep(24);

		this.discardBannerW = Math.max(200, this.width - this.outerPad * 2);
		this.discardBannerH = 32;
		this.discardBannerX = this.outerPad;
		this.discardBannerY = this.height - FOOTER_H - this.discardBannerH - 6;
	}

	private void buildHeaderWidgets() {
		boolean showPreview = isPreviewVisibleNow();
		Component previewLbl = CubicStudioTheme.tr(showPreview ? "action.hide_preview" : "action.show_preview");
		Component resetAllLbl = CubicStudioTheme.tr("action.reset_all");
		Component resetPageLbl = CubicStudioTheme.tr("action.reset_page");
		Component redoLbl = CubicStudioTheme.tr("action.redo");
		Component undoLbl = CubicStudioTheme.tr("action.undo");

		this.togglePreviewBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			0, 0, 60, 18, this.font, previewLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::togglePreviewVisibility
		).selected(showPreview).tooltip(previewLbl));

		this.resetAllBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			0, 0, 54, 18, this.font, resetAllLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, this::resetAllSettings
		).tooltip(resetAllLbl));

		this.resetPageBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			0, 0, 54, 18, this.font, resetPageLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, this::resetCurrentPage
		).tooltip(resetPageLbl));

		this.redoBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			0, 0, 36, 18, this.font, redoLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, this::performRedo
		).tooltip(Component.literal(redoLbl.getString() + " (Ctrl+Y)")));

		this.undoBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			0, 0, 36, 18, this.font, undoLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, this::performUndo
		).tooltip(Component.literal(undoLbl.getString() + " (Ctrl+Z)")));

		for (int i = 0; i < TOTAL_PAGES; i++) {
			final int target = i;
			this.tabButtons[i] = addChromeWidget(new CubicGuiWidgets.StudioButton(
				0, 0, 60, 24, this.font, CubicStudioTheme.tr(TAB_LANG_KEYS[i]),
				CubicGuiWidgets.StudioButton.Variant.TAB, () -> switchTab(target)
			).selected(i == this.pageIndex));
		}

		layoutHeaderControls();
	}

	/**
	 * Positions the 5 compact tabs and header action controls cleanly across all resolutions
	 * ({@code 427x240} to {@code 1920x1080}) with zero label truncation. On {@code >= 600px}
	 * viewports, places the utility toolbar right-aligned on Row 2 beside the compact tab strip
	 * so the top-right corner stays completely clear of Minecraft's F3 Memory/FPS HUD.
	 */
	private void layoutHeaderControls() {
		if (this.undoBtn == null || this.tabButtons[0] == null) {
			return;
		}
		boolean showPreview = isPreviewVisibleNow();
		Component undoFull = CubicStudioTheme.tr("action.undo");
		Component redoFull = CubicStudioTheme.tr("action.redo");
		Component resetPageFull = CubicStudioTheme.tr("action.reset_page");
		Component resetAllFull = CubicStudioTheme.tr("action.reset_all");
		Component previewFull = CubicStudioTheme.tr(showPreview ? "action.hide_preview" : "action.show_preview");

		int totalRowW = Math.max(160, this.width - this.outerPad * 2);
		int tabY = 29;
		int tabH = 24;
		int tabGap = this.width >= 720 ? 4 : 2;

		int[] tabW = new int[TOTAL_PAGES];
		int tabsTotalW = 0;
		for (int i = 0; i < TOTAL_PAGES; i++) {
			Component lbl = CubicStudioTheme.tr(TAB_LANG_KEYS[i]);
			int badge = this.tabButtons[i].badgeCount();
			int badgeExtra = badge > 0
				? (this.font.width(badge > 99 ? "99+" : Integer.toString(badge)) + 12)
				: 0;
			int textW = this.font.width(lbl);
			if (badgeExtra == 0 && textW + 14 < 44) {
				tabW[i] = Math.max(36, textW + 14);
			} else {
				tabW[i] = Math.max(44, textW + 18 + badgeExtra);
			}
			tabsTotalW += tabW[i] + (i > 0 ? tabGap : 0);
		}

		int toolGap = this.width >= 720 ? 4 : 2;
		int wUndoFull = studioButtonWidth(undoFull, 32);
		int wRedoFull = studioButtonWidth(redoFull, 32);
		int wResetPageFull = studioButtonWidth(resetPageFull, 44);
		int wResetAllFull = studioButtonWidth(resetAllFull, 44);
		int wPreviewFull = studioButtonWidth(previewFull, 48);
		int fullToolbarW = wUndoFull + wRedoFull + wResetPageFull + wResetAllFull + wPreviewFull + toolGap * 4;

		int wUndoCompact = 20;
		int wRedoCompact = 20;
		int compactToolbarW = wUndoCompact + wRedoCompact + wResetPageFull + wResetAllFull + wPreviewFull + toolGap * 4;

		boolean fitRow2Full = this.width >= 600 && (tabsTotalW + 10 + fullToolbarW <= totalRowW);
		boolean fitRow2Compact = !fitRow2Full && this.width >= 600 && (tabsTotalW + 8 + compactToolbarW <= totalRowW);

		if (fitRow2Full || fitRow2Compact) {
			// Row 1 top-right remains 100% open & uncluttered (zero collision with F3 Memory HUD)
			this.headerTitleMaxRight = this.width - this.outerPad;

			int tx = this.outerPad;
			for (int i = 0; i < TOTAL_PAGES; i++) {
				this.tabButtons[i].setRectangle(tabW[i], tabH, tx, tabY);
				tx += tabW[i] + tabGap;
			}

			int toolY = tabY + (tabH - 18) / 2;
			int wUndo = fitRow2Full ? wUndoFull : wUndoCompact;
			int wRedo = fitRow2Full ? wRedoFull : wRedoCompact;
			this.undoBtn.setMessage(fitRow2Full ? undoFull : Component.literal("\u2190"));
			this.redoBtn.setMessage(fitRow2Full ? redoFull : Component.literal("\u2192"));
			this.resetPageBtn.setMessage(resetPageFull);
			this.resetAllBtn.setMessage(resetAllFull);
			this.togglePreviewBtn.setMessage(previewFull);

			int rx = this.width - this.outerPad;
			rx -= wPreviewFull;
			this.togglePreviewBtn.setRectangle(wPreviewFull, 18, rx, toolY);
			rx -= toolGap + wResetAllFull;
			this.resetAllBtn.setRectangle(wResetAllFull, 18, rx, toolY);
			rx -= toolGap + wResetPageFull;
			this.resetPageBtn.setRectangle(wResetPageFull, 18, rx, toolY);
			rx -= toolGap + wRedo;
			this.redoBtn.setRectangle(wRedo, 18, rx, toolY);
			rx -= toolGap + wUndo;
			this.undoBtn.setRectangle(wUndo, 18, rx, toolY);
			return;
		}

		// Narrow viewport (< 600px): Row 2 hosts all 5 tabs across full width, Row 1 right hosts compact toolbar
		int tx = this.outerPad;
		if (tabsTotalW <= totalRowW) {
			int extraPerTab = (totalRowW - tabsTotalW) / TOTAL_PAGES;
			for (int i = 0; i < TOTAL_PAGES; i++) {
				int tw = (i == TOTAL_PAGES - 1) ? Math.max(30, this.outerPad + totalRowW - tx) : (tabW[i] + extraPerTab);
				this.tabButtons[i].setRectangle(tw, tabH, tx, tabY);
				tx += tw + tabGap;
			}
		} else {
			int availTabW = Math.max(150, totalRowW - tabGap * (TOTAL_PAGES - 1));
			for (int i = 0; i < TOTAL_PAGES; i++) {
				int tw = (i == TOTAL_PAGES - 1)
					? Math.max(28, this.outerPad + totalRowW - tx)
					: Math.max(28, (int) Math.floor((double) tabW[i] * availTabW / Math.max(1, tabsTotalW - tabGap * (TOTAL_PAGES - 1))));
				this.tabButtons[i].setRectangle(tw, tabH, tx, tabY);
				tx += tw + tabGap;
			}
		}

		int topY = 5;
		int maxToolbarW = Math.max(160, totalRowW - 92);
		boolean useCompactUndo = fullToolbarW > maxToolbarW;
		int wUndo = useCompactUndo ? wUndoCompact : wUndoFull;
		int wRedo = useCompactUndo ? wRedoCompact : wRedoFull;
		int wResetPage = wResetPageFull;
		int wResetAll = wResetAllFull;
		int wPreview = wPreviewFull;
		this.undoBtn.setMessage(useCompactUndo ? Component.literal("\u2190") : undoFull);
		this.redoBtn.setMessage(useCompactUndo ? Component.literal("\u2192") : redoFull);
		this.resetPageBtn.setMessage(resetPageFull);
		this.resetAllBtn.setMessage(resetAllFull);
		this.togglePreviewBtn.setMessage(previewFull);

		int sum = wUndo + wRedo + wResetPage + wResetAll + wPreview + toolGap * 4;
		if (sum > maxToolbarW) {
			double scale = (double) Math.max(132, maxToolbarW - toolGap * 4) / Math.max(1, sum - toolGap * 4);
			wUndo = Math.max(18, (int) Math.floor(wUndo * scale));
			wRedo = Math.max(18, (int) Math.floor(wRedo * scale));
			wResetPage = Math.max(28, (int) Math.floor(wResetPage * scale));
			wResetAll = Math.max(28, (int) Math.floor(wResetAll * scale));
			wPreview = Math.max(30, (int) Math.floor(wPreview * scale));
		}

		int rx = this.width - this.outerPad;
		rx -= wPreview;
		this.togglePreviewBtn.setRectangle(wPreview, 18, rx, topY);
		rx -= toolGap + wResetAll;
		this.resetAllBtn.setRectangle(wResetAll, 18, rx, topY);
		rx -= toolGap + wResetPage;
		this.resetPageBtn.setRectangle(wResetPage, 18, rx, topY);
		rx -= toolGap + wRedo;
		this.redoBtn.setRectangle(wRedo, 18, rx, topY);
		rx -= toolGap + wUndo;
		this.undoBtn.setRectangle(wUndo, 18, rx, topY);
		this.headerTitleMaxRight = rx - 6;
	}

	/**
	 * Computes an exact non-truncating {@link CubicGuiWidgets.StudioButton} width matching
	 * its internal adaptive padding ({@code 4px} per side below 44px, {@code 8px} per side at 44px+).
	 */
	private int studioButtonWidth(Component label, int minW) {
		int textW = this.font.width(label);
		int narrow = Math.max(minW, textW + 12);
		if (narrow < 44) {
			return narrow;
		}
		return Math.max(minW, textW + 18);
	}

	private void buildLeftSearchWidgets() {
		int clearW = 14;
		int inputW = Math.max(36, this.searchFrameW - clearW - 10);
		this.searchBox = new EditBox(
			this.font,
			this.searchFrameX + 5,
			this.searchFrameY + 5,
			inputW,
			10,
			CubicStudioTheme.tr("search.settings")
		);
		this.searchBox.setBordered(false);
		this.searchBox.setMaxLength(96);
		this.searchBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		this.searchBox.setHint(CubicStudioTheme.tr("search.settings"));
		this.suppressSearchResponder = true;
		try {
			this.searchBox.setValue(this.pageSearchQuery[this.pageIndex]);
		} finally {
			this.suppressSearchResponder = false;
		}
		this.searchBox.setResponder(this::onSearchQueryChanged);
		this.searchBox.setVisible(this.leftPaneVisible);
		addChromeWidget(this.searchBox);

		this.clearSearchBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			this.searchFrameX + this.searchFrameW - clearW - 2,
			this.searchFrameY + 2,
			clearW,
			this.searchFrameH - 4,
			this.font,
			Component.literal("\u00D7"),
			CubicGuiWidgets.StudioButton.Variant.GHOST,
			() -> {
				if (this.searchBox != null) {
					this.searchBox.setValue("");
				}
			}
		));
		this.clearSearchBtn.setVisible(this.leftPaneVisible && !currentSearchQuery().isEmpty());
	}

	private void buildPreviewPane(TerrainPreviewWidget oldPreview) {
		int w = Math.max(96, this.previewW);
		int h = Math.max(108, this.previewH);
		TerrainPreviewWidget fresh = new TerrainPreviewWidget(this.previewX, this.previewY, w, h, this.font, this.settings);
		fresh.setFallbackWorldSeed(this.fallbackWorldSeed);
		if (oldPreview != null) {
			fresh.copyStateFrom(oldPreview);
			this.previewBiomeSize = fresh.previewBiomeSize();
			this.previewBiomeOffset = fresh.previewBiomeOffset();
			oldPreview.dispose();
		} else {
			fresh.setPreviewBiomeSize(this.previewBiomeSize);
			fresh.setPreviewBiomeOffset(this.previewBiomeOffset);
		}
		// Sync authoritative settings.worldSeed after copyStateFrom so preset/child-screen edits win
		fresh.setSeedTextSilently(this.settings.worldSeed);
		fresh.setExpanded(this.previewExpanded);
		fresh.setOnToggleExpand(this::togglePreviewExpanded);
		fresh.setOnUndo(this::performUndo, this::canUndoNow);
		fresh.setOnResetTerrain(this::rescueTerrainParameters);
		fresh.setOnSeedChanged(this::onPreviewSeedChanged);
		fresh.setVisible(this.rightPaneVisible);
		this.previewWidget = fresh;
		if (this.rightPaneVisible) {
			addWidget(fresh);
		}
	}

	private void buildFooterWidgets() {
		int btnY = this.height - FOOTER_H + (FOOTER_H - BTN_H) / 2;
		int gap = 5;

		Component cancelLbl = CubicStudioTheme.tr("action.cancel");
		Component revertLbl = CubicStudioTheme.tr("action.revert_opened");
		Component presetsLbl = CubicStudioTheme.tr("action.presets");
		Component doneLbl = CubicStudioTheme.tr("action.done");

		int cancelW = Math.max(56, this.font.width(cancelLbl) + 20);
		int revertW = Math.max(52, this.font.width(revertLbl) + 20);
		int presetsW = Math.max(76, this.font.width(presetsLbl) + 20);
		int doneW = Math.max(60, this.font.width(doneLbl) + 24);

		int totalBtnW = cancelW + revertW + presetsW + doneW + gap * 3;
		int maxAllowed = this.width - this.outerPad * 2;
		if (totalBtnW > maxAllowed) {
			double scale = (double) Math.max(160, maxAllowed - gap * 3) / Math.max(1, totalBtnW - gap * 3);
			cancelW = Math.max(40, (int) Math.floor(cancelW * scale));
			revertW = Math.max(38, (int) Math.floor(revertW * scale));
			presetsW = Math.max(48, (int) Math.floor(presetsW * scale));
			doneW = Math.max(42, (int) Math.floor(doneW * scale));
		}

		int lx = this.outerPad;
		this.cancelBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			lx, btnY, cancelW, BTN_H, this.font, cancelLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::requestCancel
		));
		lx += cancelW + gap;
		this.revertBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			lx, btnY, revertW, BTN_H, this.font, revertLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, this::revertToOpened
		).tooltip(revertLbl));
		this.footerStatusLeft = lx + revertW + 8;

		int rx = this.width - this.outerPad - doneW;
		this.doneBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, doneW, BTN_H, this.font, doneLbl,
			CubicGuiWidgets.StudioButton.Variant.PRIMARY, this::applyAndClose
		));
		rx -= gap + presetsW;
		this.presetsBtn = addChromeWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, presetsW, BTN_H, this.font, presetsLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::openPresetsScreen
		));
		this.footerStatusRight = rx - 8;
	}

	private void buildDiscardOverlayWidgets() {
		Component discardLbl = CubicStudioTheme.tr("action.discard_confirm");
		Component keepLbl = CubicStudioTheme.tr("action.keep_editing");
		int discardW = Math.max(78, this.font.width(discardLbl) + 20);
		int keepW = Math.max(72, this.font.width(keepLbl) + 20);
		int maxButtonsW = Math.max(120, this.discardBannerW * 58 / 100);
		if (discardW + keepW + 6 > maxButtonsW) {
			double scale = (double) Math.max(110, maxButtonsW - 6) / Math.max(1, discardW + keepW);
			discardW = Math.max(54, (int) Math.floor(discardW * scale));
			keepW = Math.max(50, (int) Math.floor(keepW * scale));
		}
		int btnY = this.discardBannerY + (this.discardBannerH - 18) / 2;

		int discardX = this.discardBannerX + this.discardBannerW - discardW - 6;
		int keepX = discardX - 6 - keepW;

		this.keepEditingBtn = new CubicGuiWidgets.StudioButton(
			keepX, btnY, keepW, 18, this.font, keepLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::hideDiscardPrompt
		);
		this.discardConfirmBtn = new CubicGuiWidgets.StudioButton(
			discardX, btnY, discardW, 18, this.font, discardLbl,
			CubicGuiWidgets.StudioButton.Variant.DANGER, this::closeWithoutSaving
		);
		this.keepEditingBtn.setVisible(this.discardPromptVisible);
		this.discardConfirmBtn.setVisible(this.discardPromptVisible);
		addWidget(this.keepEditingBtn);
		addWidget(this.discardConfirmBtn);
	}

	private void buildBiomeDropdownSearchWidget() {
		this.biomeDropdownSearchBox = new EditBox(
			this.font, 0, 0, 120, 10, CubicStudioTheme.tr("search.biomes")
		);
		this.biomeDropdownSearchBox.setBordered(false);
		this.biomeDropdownSearchBox.setMaxLength(64);
		this.biomeDropdownSearchBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		this.biomeDropdownSearchBox.setHint(CubicStudioTheme.tr("search.biomes"));
		this.suppressDropdownResponder = true;
		try {
			this.biomeDropdownSearchBox.setValue(this.biomeDropdownQuery);
		} finally {
			this.suppressDropdownResponder = false;
		}
		this.biomeDropdownSearchBox.setResponder(this::onBiomeDropdownSearchChanged);
		this.biomeDropdownSearchBox.setVisible(false);
		addWidget(this.biomeDropdownSearchBox);
	}

	// ---- Widget Registration & Tab Rebuilding ----

	private <T extends AbstractWidget> T addChromeWidget(T widget) {
		this.chromeWidgets.add(widget);
		return addWidget(widget);
	}

	private <T extends AbstractWidget> T addScrollWidget(T widget, int baseY) {
		this.scrollList.addWidget(widget, baseY);
		if (widget instanceof CubicGuiWidgets.StudioNumberField field) {
			this.activeNumberFields.add(field);
		} else if (widget instanceof CubicGuiWidgets.StudioSlider slider) {
			this.activeSliders.add(slider);
		}
		return addWidget(widget);
	}

	private void clearTabContent() {
		for (AbstractWidget widget : new ArrayList<>(this.scrollList.widgets())) {
			removeWidget(widget);
		}
		this.scrollList.clear();
		this.activeNumberFields.clear();
		this.activeSliders.clear();
		this.checklistPanels.clear();
		this.draggingChecklistPanel = null;
		this.biomeTriggerRow = null;
		this.tab0SeedField = null;
		this.terrainHeightFactorSlider = null;
		this.terrainHeightOffsetSlider = null;
		this.terrainHeightVarFactorSlider = null;
	}

	private void rebuildActiveTabContent() {
		clearTabContent();
		if (!this.leftPaneVisible) {
			return;
		}

		switch (this.pageIndex) {
			case 0 -> buildTab0Basic();
			case 1 -> buildTab1Ores();
			case 2 -> buildTab2Lakes();
			case 3 -> buildTab3Terrain();
			case 4 -> buildTab4NoiseRouter();
			default -> buildTab0Basic();
		}

		this.scrollList.setScrollY(this.pageScrollY[this.pageIndex]);
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		syncChromeState();
	}

	private int scrollCardX() {
		return this.scrollList.viewportX() + 6;
	}

	private int scrollCardW() {
		return Math.max(120, this.scrollList.viewportWidth() - 18);
	}

	// ---- State & Lifecycle Actions ----

	private void switchTab(int targetPage) {
		if (targetPage < 0 || targetPage >= TOTAL_PAGES) {
			return;
		}
		flushFocusedInput();
		if (this.previewExpanded) {
			this.previewExpanded = false;
			this.pageIndex = targetPage;
			rebuildWidgets();
			return;
		}
		if (targetPage == this.pageIndex) {
			return;
		}
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		closeBiomeDropdown();
		this.pageIndex = targetPage;

		if (this.searchBox != null) {
			this.suppressSearchResponder = true;
			try {
				this.searchBox.setValue(this.pageSearchQuery[this.pageIndex]);
			} finally {
				this.suppressSearchResponder = false;
			}
		}
		if (this.clearSearchBtn != null) {
			this.clearSearchBtn.setVisible(this.leftPaneVisible && !currentSearchQuery().isEmpty());
		}

		rebuildActiveTabContent();
	}

	private void togglePreviewVisibility() {
		flushFocusedInput();
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		boolean currentlyVisible = isPreviewVisibleNow();
		this.userPreviewVisible = !currentlyVisible;
		if (!this.userPreviewVisible) {
			this.previewExpanded = false;
		}
		rebuildWidgets();
	}

	private void togglePreviewExpanded() {
		flushFocusedInput();
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		this.previewExpanded = !this.previewExpanded;
		if (this.previewExpanded) {
			this.userPreviewVisible = true;
		}
		rebuildWidgets();
	}

	private void flushFocusedInput() {
		if (this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			if (this.previewWidget.isSeedInputFocused() && !this.previewWidget.isSeedInvalid()) {
				commitPendingSeedChange();
			}
			this.previewWidget.unfocusAllInputs();
		}
		GuiEventListener focused = getFocused();
		if (focused instanceof CubicGuiWidgets.StudioSlider
			|| focused instanceof CubicGuiWidgets.StudioNumberField
			|| focused instanceof StudioSeedField
			|| focused == this.previewWidget) {
			setFocused(null);
		}
	}

	private void onPreviewSeedChanged(String rawSeed) {
		String trimmed = rawSeed == null ? "" : rawSeed.trim();
		if (!Objects.equals(this.settings.worldSeed, trimmed)) {
			this.settings.worldSeed = trimmed;
			if (this.tab0SeedField != null) {
				this.tab0SeedField.setSeedTextSilently(trimmed);
			}
			// Discrete Random BigInt button triggers while seedBox is unfocused: commit immediately
			if (this.previewWidget == null || !this.previewWidget.isSeedInputFocused()) {
				this.history.recordChange(this.settings);
			}
			syncChromeState();
		}
	}

	private void commitPendingSeedChange() {
		if (!Objects.equals(this.settings, this.history.current())) {
			this.history.recordChange(this.settings);
			syncChromeState();
		}
	}

	private boolean canUndoNow() {
		return this.history.canUndo() || !Objects.equals(this.settings, this.history.current());
	}

	private void onSearchQueryChanged(String query) {
		if (this.suppressSearchResponder) {
			return;
		}
		this.pageSearchQuery[this.pageIndex] = query == null ? "" : query;
		this.pageScrollY[this.pageIndex] = 0;
		if (this.clearSearchBtn != null) {
			this.clearSearchBtn.setVisible(this.leftPaneVisible && !this.pageSearchQuery[this.pageIndex].isEmpty());
		}
		closeBiomeDropdown();
		rebuildActiveTabContent();
	}

	private String currentSearchQuery() {
		return this.pageSearchQuery[this.pageIndex] == null ? "" : this.pageSearchQuery[this.pageIndex].trim();
	}

	private boolean matchesSearch(String... haystacks) {
		String query = currentSearchQuery();
		if (query.isEmpty()) {
			return true;
		}
		StringBuilder combined = new StringBuilder();
		for (String h : haystacks) {
			if (h != null && !h.isEmpty()) {
				combined.append(' ').append(h.toLowerCase(Locale.ROOT));
			}
		}
		String corpus = combined.toString();
		String[] tokens = query.toLowerCase(Locale.ROOT).split("\\s+");
		for (String token : tokens) {
			if (!token.isEmpty() && !corpus.contains(token)) {
				return false;
			}
		}
		return true;
	}

	private void commitChange(boolean refreshPreviewNow) {
		this.history.recordChange(this.settings);
		if (refreshPreviewNow) {
			refreshPreview();
		}
		syncChromeState();
	}

	private void refreshPreview() {
		if (this.previewWidget != null) {
			this.previewWidget.rebuildSampler();
		}
	}

	private void applySettingsToPreview() {
		if (this.previewWidget != null) {
			this.previewWidget.setSettings(this.settings);
			this.previewWidget.setSeedTextSilently(this.settings.worldSeed);
		}
	}

	private void cancelActiveInputsAndClearFocus() {
		for (CubicGuiWidgets.StudioSlider slider : this.activeSliders) {
			if (slider.isInlineEditing()) {
				slider.cancelInlineEdit();
			}
		}
		for (CubicGuiWidgets.StudioNumberField field : this.activeNumberFields) {
			field.restoreLastValid();
		}
		if (this.tab0SeedField != null) {
			this.tab0SeedField.restoreLastValid();
		}
		if (this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			this.previewWidget.unfocusAllInputs();
		}
		setFocused(null);
	}

	private void performUndo() {
		closeBiomeDropdown();
		hideDiscardPrompt();
		flushFocusedInput();
		if (!Objects.equals(this.settings, this.history.current())) {
			this.history.recordChange(this.settings);
		}
		if (!this.history.canUndo()) {
			syncChromeState();
			return;
		}
		cancelActiveInputsAndClearFocus();
		this.settings = this.history.undo();
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void performRedo() {
		closeBiomeDropdown();
		hideDiscardPrompt();
		if (!this.history.canRedo()) {
			return;
		}
		cancelActiveInputsAndClearFocus();
		this.settings = this.history.redo();
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void resetCurrentPage() {
		closeBiomeDropdown();
		hideDiscardPrompt();
		cancelActiveInputsAndClearFocus();
		this.settings.resetPageToDefaults(this.pageIndex);
		this.history.recordChange(this.settings);
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void resetAllSettings() {
		closeBiomeDropdown();
		hideDiscardPrompt();
		cancelActiveInputsAndClearFocus();
		this.settings = this.history.resetToDefaults();
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void revertToOpened() {
		if (!hasUnsavedChanges()) {
			return;
		}
		closeBiomeDropdown();
		hideDiscardPrompt();
		cancelActiveInputsAndClearFocus();
		this.settings = this.history.revertToOpened();
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void rescueTerrainParameters() {
		closeBiomeDropdown();
		hideDiscardPrompt();
		cancelActiveInputsAndClearFocus();
		this.settings.resetTerrainParametersToDefaults();
		this.history.recordChange(this.settings);
		applySettingsToPreview();
		rebuildActiveTabContent();
		syncChromeState();
	}

	private void openPresetsScreen() {
		flushFocusedInput();
		closeBiomeDropdown();
		hideDiscardPrompt();
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		this.minecraft.gui.setScreen(new CubicPresetsScreen(this, this.settings, updated -> {
			this.settings = updated.copy();
			this.history.recordChange(this.settings);
			applySettingsToPreview();
		}));
	}

	private boolean hasInvalidInputs() {
		for (CubicGuiWidgets.StudioNumberField field : this.activeNumberFields) {
			if (field.isInvalid()) {
				return true;
			}
		}
		for (CubicGuiWidgets.StudioSlider slider : this.activeSliders) {
			if (slider.isInlineInvalid()) {
				return true;
			}
		}
		if (this.tab0SeedField != null && this.tab0SeedField.isInvalid()) {
			return true;
		}
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isSeedInvalid()) {
			return true;
		}
		return false;
	}

	private boolean hasUnsavedChanges() {
		return this.history.hasUnsavedChanges()
			|| !Objects.equals(this.settings, this.history.openedSnapshot());
	}

	private void applyAndClose() {
		if (hasInvalidInputs()) {
			return;
		}
		// Flush any valid in-progress inline slider, number field, or seed edit before snapshotting
		flushFocusedInput();
		setFocused(null);
		if (hasInvalidInputs()) {
			return;
		}
		this.history.recordChange(this.settings);
		CustomCubicSettings snapshot = this.settings.copy();
		this.parent.getUiState().updateDimensions(
			(registries, existing) -> CubicWorldPresets.applyCustomCubicSettings(registries, existing, snapshot)
		);
		String currentUiSeed = this.parent.getUiState().getSeed();
		String normalizedUiSeed = currentUiSeed == null ? "" : currentUiSeed;
		if (!Objects.equals(snapshot.worldSeed, normalizedUiSeed)) {
			this.parent.getUiState().setSeed(snapshot.worldSeed);
		}
		disposePreview();
		this.minecraft.gui.setScreen(this.parent);
	}

	private void requestCancel() {
		closeBiomeDropdown();
		if (hasUnsavedChanges()) {
			showDiscardPrompt();
		} else {
			closeWithoutSaving();
		}
	}

	private void showDiscardPrompt() {
		if (this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			this.previewWidget.unfocusAllInputs();
		}
		this.discardPromptVisible = true;
		if (this.keepEditingBtn != null) {
			this.keepEditingBtn.setVisible(true);
		}
		if (this.discardConfirmBtn != null) {
			this.discardConfirmBtn.setVisible(true);
		}
		setFocused(this.keepEditingBtn);
	}

	private void hideDiscardPrompt() {
		this.discardPromptVisible = false;
		if (this.keepEditingBtn != null) {
			this.keepEditingBtn.setVisible(false);
		}
		if (this.discardConfirmBtn != null) {
			this.discardConfirmBtn.setVisible(false);
		}
		GuiEventListener focused = getFocused();
		if (focused == this.keepEditingBtn || focused == this.discardConfirmBtn) {
			setFocused(null);
		}
	}

	private void closeWithoutSaving() {
		this.discardPromptVisible = false;
		disposePreview();
		this.minecraft.gui.setScreen(this.parent);
	}

	private void syncChromeState() {
		if (this.undoBtn != null) {
			this.undoBtn.active(canUndoNow());
		}
		if (this.redoBtn != null) {
			this.redoBtn.active(this.history.canRedo());
		}
		if (this.resetPageBtn != null) {
			this.resetPageBtn.active(this.settings.countPageDifferencesFrom(this.pageIndex, this.defaults) > 0);
		}
		if (this.resetAllBtn != null) {
			this.resetAllBtn.active(this.settings.countDifferencesFrom(this.defaults) > 0);
		}
		if (this.revertBtn != null) {
			this.revertBtn.active(hasUnsavedChanges());
		}
		for (int i = 0; i < TOTAL_PAGES; i++) {
			if (this.tabButtons[i] != null) {
				this.tabButtons[i]
					.selected(i == this.pageIndex)
					.badgeCount(this.settings.countPageDifferencesFrom(i, this.defaults));
			}
		}
		layoutHeaderControls();
		syncDynamicFooterState();
	}

	private void syncDynamicFooterState() {
		boolean invalid = hasInvalidInputs();
		if (this.doneBtn != null) {
			this.doneBtn.active(!invalid);
			this.doneBtn.tooltip(invalid ? CubicStudioTheme.tr("warning.invalid_fields") : null);
		}
		if (this.revertBtn != null) {
			this.revertBtn.active(hasUnsavedChanges());
		}
	}

	// ---- Tab 0: Basic ----

	private void buildTab0Basic() {
		int cardX = scrollCardX();
		int cardW = scrollCardW();
		int innerX = cardX + CARD_PAD_X;
		int innerW = Math.max(100, cardW - CARD_PAD_X * 2);
		int y = 6;

		// Card 1: Generation Pipeline (Spacious full-width rows — zero truncation!)
		Component pipelineTitle = CubicStudioTheme.tr("section.world_pipeline");
		boolean pipelineTitleMatch = matchesSearch(pipelineTitle.getString(), "world", "pipeline", "mode");

		boolean showWorldSeed = pipelineTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.world_seed").getString(),
			this.settings.worldSeed,
			"seed", "bigint", "biginteger"
		);
		boolean showGen = pipelineTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.generator_mode").getString(),
			generatorModeLabel(this.settings.generatorMode).getString(),
			"generator", "mode"
		);
		boolean showFarLands = pipelineTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.far_lands_enabled").getString(),
			CubicStudioTheme.tr("field.far_lands_mode").getString(),
			CubicStudioTheme.tr("field.far_lands_above_320").getString(),
			CubicStudioTheme.tr("field.far_lands_sky").getString(),
			CubicStudioTheme.tr("field.far_lands_void").getString(),
			farLandsModeLabel(this.settings.farLandsMode).getString(),
			"farlands", "overflow", "indev", "infdev", "beta", "319", "320", "sky", "void", "vertical"
		);

		if (showWorldSeed || showGen || showFarLands) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(pipelineTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			if (showWorldSeed) {
				Component seedLbl = CubicStudioTheme.tr("field.world_seed");
				boolean stackedSeed = needsStackedSeedLayout(seedLbl, innerW);
				int seedH = stackedSeed ? STACKED_ROW_H : ROW_H;
				this.tab0SeedField = addScrollWidget(new StudioSeedField(
					innerX, 0, innerW, seedH,
					seedLbl,
					stackedSeed,
					this.settings.worldSeed,
					validSeed -> {
						this.settings.worldSeed = validSeed;
						if (this.previewWidget != null) {
							this.previewWidget.setSeedTextSilently(validSeed);
						}
						syncChromeState();
					},
					() -> commitChange(false)
				), cy);
				cy += seedH + 7;
			}

			if (showGen) {
				StudioSettingRow genRow = createGeneratorModeRow(innerX, innerW);
				addScrollWidget(genRow, cy);
				cy += genRow.getHeight() + 7;
			}

			if (showFarLands) {
				CubicGuiWidgets.StudioToggle flToggle = new CubicGuiWidgets.StudioToggle(
					innerX, 0, innerW, TOGGLE_H, this.font,
					CubicStudioTheme.tr("field.far_lands_enabled"),
					this.defaults.isFarLandsEnabled(),
					() -> this.settings.isFarLandsEnabled(),
					v -> this.settings.setFarLandsEnabled(v)
				).onCommit(() -> {
					commitChange(true);
					rebuildActiveTabContent();
				});
				addScrollWidget(flToggle, cy);
				cy += TOGGLE_H + 6;

				if (this.settings.isFarLandsEnabled()) {
					StudioSettingRow flRow = createFarLandsModeRow(innerX, innerW);
					addScrollWidget(flRow, cy);
					cy += flRow.getHeight() + 6;

					CubicGuiWidgets.StudioToggle above320Toggle = new CubicGuiWidgets.StudioToggle(
						innerX, 0, innerW, TOGGLE_H, this.font,
						CubicStudioTheme.tr("field.far_lands_above_320"),
						this.defaults.allowFarLandsAbove320,
						() -> this.settings.allowFarLandsAbove320,
						v -> this.settings.allowFarLandsAbove320 = v
					).onCommit(() -> commitChange(true));
					addScrollWidget(above320Toggle, cy);
					cy += TOGGLE_H + 5;

					CubicGuiWidgets.StudioToggle skyFlToggle = new CubicGuiWidgets.StudioToggle(
						innerX, 0, innerW, TOGGLE_H, this.font,
						CubicStudioTheme.tr("field.far_lands_sky"),
						this.defaults.skyFarLands,
						() -> this.settings.skyFarLands,
						v -> this.settings.skyFarLands = v
					).onCommit(() -> commitChange(true));
					addScrollWidget(skyFlToggle, cy);
					cy += TOGGLE_H + 5;

					CubicGuiWidgets.StudioToggle voidFlToggle = new CubicGuiWidgets.StudioToggle(
						innerX, 0, innerW, TOGGLE_H, this.font,
						CubicStudioTheme.tr("field.far_lands_void"),
						this.defaults.voidFarLands,
						() -> this.settings.voidFarLands,
						v -> this.settings.voidFarLands = v
					).onCommit(() -> commitChange(true));
					addScrollWidget(voidFlToggle, cy);
					cy += TOGGLE_H + 7;
				}
			}

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 3;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 2: Biomes & Sea Level
		Component biomesTitle = CubicStudioTheme.tr("section.biomes_oceans");
		boolean biomesTitleMatch = matchesSearch(biomesTitle.getString(), "biome", "ocean", "sea", "water");

		boolean showBiome = biomesTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.biome").getString(),
			formatCurrentBiomeLabel().getString(),
			"biome"
		);
		boolean showWater = biomesTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.water_level").getString(), "sea", "ocean", "water"
		);
		boolean showBiomeSize = biomesTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.biome_size").getString(), "biome", "size"
		);
		boolean showRiverSize = biomesTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.river_size").getString(), "river", "size"
		);
		boolean showDungeonCount = biomesTitleMatch || matchesSearch(
			CubicStudioTheme.tr("field.dungeon_count").getString(), "dungeon", "count"
		);

		if (showBiome || showWater || showBiomeSize || showRiverSize || showDungeonCount) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(biomesTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			if (showBiome) {
				this.biomeTriggerRow = createBiomeSelectorRow(innerX, innerW);
				addScrollWidget(this.biomeTriggerRow, cy);
				cy += this.biomeTriggerRow.getHeight() + 8;
			}

			int sliderCols = innerW >= 336 ? 2 : 1;
			int colW = sliderCols == 2 ? (innerW - 8) / 2 : innerW;
			List<AbstractWidget> sliders = new ArrayList<>(4);
			if (showWater) {
				sliders.add(CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.water_level"),
					-256.0, 256.0, this.settings.waterLevel, this.defaults.waterLevel, false,
					v -> String.format(Locale.ROOT, "%.1f", v),
					v -> {
						this.settings.waterLevel = (float) v;
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(-1.0e6, 1.0e6));
			}
			if (showBiomeSize) {
				sliders.add(CubicGuiWidgets.StudioSlider.forInt(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.biome_size"),
					1, 8, this.settings.biomeSize, this.defaults.biomeSize,
					v -> this.settings.biomeSize = v,
					() -> commitChange(false)
				));
			}
			if (showRiverSize) {
				sliders.add(CubicGuiWidgets.StudioSlider.forInt(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.river_size"),
					1, 8, this.settings.riverSize, this.defaults.riverSize,
					v -> this.settings.riverSize = v,
					() -> commitChange(false)
				));
			}
			if (showDungeonCount) {
				sliders.add(CubicGuiWidgets.StudioSlider.forInt(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.dungeon_count"),
					0, 100, this.settings.dungeonCount, this.defaults.dungeonCount,
					v -> this.settings.dungeonCount = v,
					() -> commitChange(false)
				));
			}
			cy = layoutGridRow(sliders, innerX, cy, innerW, SLIDER_H, sliderCols, 8, 6);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 3: Classic Structures & Carving (10 StudioToggles)
		List<ToggleSpec> classicToggles = List.of(
			new ToggleSpec("field.caves", this.defaults.caves, () -> this.settings.caves, v -> this.settings.caves = v, false),
			new ToggleSpec("field.strongholds", this.defaults.strongholds, () -> this.settings.strongholds, v -> this.settings.strongholds = v, false),
			new ToggleSpec("field.villages", this.defaults.villages, () -> this.settings.villages, v -> this.settings.villages = v, false),
			new ToggleSpec("field.mineshafts", this.defaults.mineshafts, () -> this.settings.mineshafts, v -> this.settings.mineshafts = v, false),
			new ToggleSpec("field.temples", this.defaults.temples, () -> this.settings.temples, v -> this.settings.temples = v, false),
			new ToggleSpec("field.ravines", this.defaults.ravines, () -> this.settings.ravines, v -> this.settings.ravines = v, false),
			new ToggleSpec("field.ocean_monuments", this.defaults.oceanMonuments, () -> this.settings.oceanMonuments, v -> this.settings.oceanMonuments = v, false),
			new ToggleSpec("field.woodland_mansions", this.defaults.woodlandMansions, () -> this.settings.woodlandMansions, v -> this.settings.woodlandMansions = v, false),
			new ToggleSpec("field.dungeons", this.defaults.dungeons, () -> this.settings.dungeons, v -> this.settings.dungeons = v, false),
			new ToggleSpec("field.lava_oceans", this.defaults.lavaOceans, () -> this.settings.lavaOceans, v -> this.settings.lavaOceans = v, true)
		);
		y = buildToggleCard("section.classic_structures", classicToggles, cardX, y, cardW, innerX, innerW);

		// Card 4: Modern 26.4 Structures + Aquifers & Noise Caves (12 StudioToggles)
		List<ToggleSpec> modernToggles = List.of(
			new ToggleSpec("field.ancient_cities", this.defaults.ancientCities, () -> this.settings.ancientCities, v -> this.settings.ancientCities = v, false),
			new ToggleSpec("field.trial_chambers", this.defaults.trialChambers, () -> this.settings.trialChambers, v -> this.settings.trialChambers = v, false),
			new ToggleSpec("field.pillager_outposts", this.defaults.pillagerOutposts, () -> this.settings.pillagerOutposts, v -> this.settings.pillagerOutposts = v, false),
			new ToggleSpec("field.ruined_portals", this.defaults.ruinedPortals, () -> this.settings.ruinedPortals, v -> this.settings.ruinedPortals = v, false),
			new ToggleSpec("field.shipwrecks", this.defaults.shipwrecks, () -> this.settings.shipwrecks, v -> this.settings.shipwrecks = v, false),
			new ToggleSpec("field.ocean_ruins", this.defaults.oceanRuins, () -> this.settings.oceanRuins, v -> this.settings.oceanRuins = v, false),
			new ToggleSpec("field.buried_treasure", this.defaults.buriedTreasure, () -> this.settings.buriedTreasure, v -> this.settings.buriedTreasure = v, false),
			new ToggleSpec("field.trail_ruins", this.defaults.trailRuins, () -> this.settings.trailRuins, v -> this.settings.trailRuins = v, false),
			new ToggleSpec("field.igloos", this.defaults.igloos, () -> this.settings.igloos, v -> this.settings.igloos = v, false),
			new ToggleSpec("field.swamp_huts", this.defaults.swampHuts, () -> this.settings.swampHuts, v -> this.settings.swampHuts = v, false),
			new ToggleSpec(
				"field.aquifers", this.defaults.noiseRouter.aquifers(),
				() -> this.settings.noiseRouter.aquifers(),
				v -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().aquifers(v).build(),
				false
			),
			new ToggleSpec(
				"field.noise_caves", this.defaults.noiseRouter.noiseCaves(),
				() -> this.settings.noiseRouter.noiseCaves(),
				v -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().noiseCaves(v).build(),
				true
			)
		);
		y = buildToggleCard("section.modern_structures", modernToggles, cardX, y, cardW, innerX, innerW);

		this.scrollList.setContentHeight(y + 8);
	}

	private int buildToggleCard(
		String sectionKey,
		List<ToggleSpec> specs,
		int cardX,
		int y,
		int cardW,
		int innerX,
		int innerW
	) {
		Component title = CubicStudioTheme.tr(sectionKey);
		boolean sectionMatches = matchesSearch(title.getString(), sectionKey);
		List<ToggleSpec> visible = new ArrayList<>(specs.size());
		for (ToggleSpec spec : specs) {
			if (sectionMatches || matchesSearch(CubicStudioTheme.tr(spec.langKey()).getString(), spec.langKey())) {
				visible.add(spec);
			}
		}
		if (visible.isEmpty()) {
			return y;
		}

		int cardStart = y;
		int cy = y + CARD_PAD_TOP;
		this.scrollList.addSectionHeader(title, innerX, cy, innerW);
		cy += SECTION_HEADER_STEP;

		int cols = innerW >= 332 ? 2 : 1;
		int colW = cols == 2 ? (innerW - 8) / 2 : innerW;
		List<AbstractWidget> widgets = new ArrayList<>(visible.size());
		for (ToggleSpec spec : visible) {
			widgets.add(new CubicGuiWidgets.StudioToggle(
				0, 0, colW, TOGGLE_H, this.font,
				CubicStudioTheme.tr(spec.langKey()),
				spec.defaultValue(),
				spec.getter(),
				spec.setter()
			).onCommit(() -> commitChange(spec.refreshPreview())));
		}
		cy = layoutGridRow(widgets, innerX, cy, innerW, TOGGLE_H, cols, 8, 4);

		int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
		this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
		return cardStart + cardH + CARD_GAP;
	}

	private boolean needsStackedSeedLayout(Component label, int rowWidth) {
		int labelNeeded = this.font.width(label) + 18;
		return rowWidth < Math.max(316, labelNeeded + 178);
	}

	private int maxGeneratorLabelWidth() {
		int maxW = 0;
		for (GeneratorMode m : GeneratorMode.values()) {
			maxW = Math.max(maxW, this.font.width(generatorModeLabel(m)));
		}
		return maxW;
	}

	private int maxFarLandsLabelWidth() {
		int maxW = 0;
		for (FarLandsMode m : FarLandsMode.enabledValues()) {
			maxW = Math.max(maxW, this.font.width(farLandsModeLabel(m)));
		}
		return maxW;
	}

	private StudioSettingRow createGeneratorModeRow(int x, int width) {
		Component label = CubicStudioTheme.tr("field.generator_mode");
		int maxValW = maxGeneratorLabelWidth() + 20;
		boolean stacked = (this.font.width(label) + 18 + maxValW + 30) > width;
		return new StudioSettingRow(
			x, 0, width, stacked ? STACKED_ROW_H : ROW_H,
			label,
			() -> generatorModeLabel(this.settings.generatorMode),
			() -> this.settings.generatorMode != this.defaults.generatorMode,
			stacked,
			maxValW,
			false,
			() -> {
				this.settings.generatorMode = this.settings.generatorMode.next();
				commitChange(true);
			},
			() -> {
				this.settings.generatorMode = this.defaults.generatorMode;
				commitChange(true);
			}
		);
	}

	private StudioSettingRow createFarLandsModeRow(int x, int width) {
		Component label = CubicStudioTheme.tr("field.far_lands_mode");
		int maxValW = maxFarLandsLabelWidth() + 20;
		boolean stacked = (this.font.width(label) + 18 + maxValW + 30) > width;
		FarLandsMode defaultEra = this.defaults.farLandsMode.isEnabled()
			? this.defaults.farLandsMode
			: FarLandsMode.RELEASE_1_18_2;
		return new StudioSettingRow(
			x, 0, width, stacked ? STACKED_ROW_H : ROW_H,
			label,
			() -> farLandsModeLabel(this.settings.farLandsMode),
			() -> this.settings.farLandsMode != defaultEra,
			stacked,
			maxValW,
			false,
			() -> {
				this.settings.selectFarLandsEra(this.settings.farLandsMode.nextEnabled());
				commitChange(true);
			},
			() -> {
				this.settings.selectFarLandsEra(defaultEra);
				commitChange(true);
			}
		);
	}

	private StudioSettingRow createBiomeSelectorRow(int x, int width) {
		Component label = CubicStudioTheme.tr("field.biome");
		int valW = Math.max(120, this.font.width(formatCurrentBiomeLabel()) + 28);
		boolean stacked = (this.font.width(label) + 18 + Math.max(144, valW) + 30) > width;
		return new StudioSettingRow(
			x, 0, width, stacked ? STACKED_ROW_H : ROW_H,
			label,
			this::formatCurrentBiomeLabel,
			() -> !Objects.equals(this.settings.biome, this.defaults.biome),
			stacked,
			valW,
			true,
			this::toggleBiomeDropdown,
			() -> {
				closeBiomeDropdown();
				this.settings.biome = this.defaults.biome;
				commitChange(true);
			}
		);
	}

	// ---- Tab 1: Ores ----

	private void buildTab1Ores() {
		ensureScrollCapacity(this.oreBiomeScroll, this.settings.ores.size());
		int cardX = scrollCardX();
		int cardW = scrollCardW();
		int innerX = cardX + CARD_PAD_X;
		int innerW = Math.max(100, cardW - CARD_PAD_X * 2);
		int y = 6;

		// Top bar: Add Ore button + Ore count label
		Component addLbl = CubicStudioTheme.tr("action.add_ore");
		int addW = Math.max(90, this.font.width(addLbl) + 22);
		addScrollWidget(new CubicGuiWidgets.StudioButton(
			cardX, 0, addW, BTN_H, this.font, addLbl,
			CubicGuiWidgets.StudioButton.Variant.PRIMARY,
			() -> {
				this.settings.ores.add(0, OreConfig.uniform(
					Blocks.TNT.defaultBlockState(), 8, 4, 1.0F,
					Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY
				).build());
				this.oreBiomeScroll.add(0, 0);
				commitChange(false);
				rebuildActiveTabContent();
			}
		), y);

		Component countText = CubicStudioTheme.tr("status.ore_count", this.settings.ores.size());
		this.scrollList.addLabel(
			countText, cardX + addW + 10, y + 6,
			Math.max(40, cardW - addW - 12), false, CubicStudioTheme.TEXT_SECONDARY
		);
		y += BTN_H + 10;

		int cols = innerW >= 324 ? 2 : 1;
		int colW = cols == 2 ? (innerW - 8) / 2 : innerW;

		for (int i = 0; i < this.settings.ores.size(); i++) {
			final int index = i;
			OreConfig ore = this.settings.ores.get(index);
			String blockId = BlockStateStringCodec.formatId(ore.blockState());
			String props = BlockStateStringCodec.formatProperties(ore.blockState());
			String blockName = ore.blockState().getBlock().getName().getString();
			Component distLabel = oreDistributionLabel(ore.distribution());

			if (!matchesSearch(blockId, props, blockName, distLabel.getString(), ore.distribution().name())) {
				continue;
			}

			OreConfig defOre = findDefaultOreFor(index, ore);
			boolean isGauss = ore.distribution() == OreConfig.Distribution.PERIODIC_GAUSS;
			boolean showBiomes = ore.restrictToBiomes();
			boolean modifiedCard = defOre == null || !ore.equals(defOre);

			int cardStart = y;
			int cy = y + CARD_PAD_TOP;

			// Header row: BlockIconButton | truncated ID & properties | Distribution + Delete
			addScrollWidget(new CubicGuiWidgets.BlockIconButton(
				innerX, 0, 22, this.font, ore.blockState(),
				() -> {
					flushFocusedInput();
					this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
					this.minecraft.gui.setScreen(new BlockStatePickerScreen(this, picked -> {
						updateOre(index, o -> o.toBuilder().blockState(picked).build());
						commitChange(false);
					}));
				}
			), cy);

			Component delLbl = CubicStudioTheme.tr("action.delete");
			int delW = Math.max(48, this.font.width(delLbl) + 18);
			int distW = Math.max(70, this.font.width(distLabel) + 18);
			boolean inlineDist = innerW >= (delW + distW + 136);

			int delX = innerX + innerW - delW;
			addScrollWidget(new CubicGuiWidgets.StudioButton(
				delX, 0, delW, 18, this.font, delLbl,
				CubicGuiWidgets.StudioButton.Variant.DANGER,
				() -> {
					if (index < this.settings.ores.size()) {
						this.settings.ores.remove(index);
					}
					if (index < this.oreBiomeScroll.size()) {
						this.oreBiomeScroll.remove(index);
					}
					commitChange(false);
					rebuildActiveTabContent();
				}
			), cy + 2);

			int textRight;
			if (inlineDist) {
				int distX = delX - 5 - distW;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					distX, 0, distW, 18, this.font, distLabel,
					CubicGuiWidgets.StudioButton.Variant.SECONDARY,
					() -> {
						updateOre(index, o -> o.toBuilder().distribution(o.distribution().next()).build());
						commitChange(false);
						rebuildActiveTabContent();
					}
				).tooltip(CubicStudioTheme.tr("field.ore.distribution")), cy + 2);
				textRight = distX - 6;
			} else {
				textRight = delX - 6;
			}

			int textX = innerX + 28;
			int textMaxW = Math.max(24, textRight - textX);
			this.scrollList.addLabel(Component.literal(blockId), textX, cy + 2, textMaxW, false, CubicStudioTheme.TEXT_PRIMARY);
			String subText = !props.isEmpty() ? props : blockName;
			this.scrollList.addLabel(Component.literal(subText), textX, cy + 13, textMaxW, false, CubicStudioTheme.TEXT_SECONDARY);
			cy += 28;

			if (!inlineDist) {
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					innerX, 0, innerW, 19, this.font,
					Component.literal(CubicStudioTheme.tr("field.ore.distribution").getString() + ": " + distLabel.getString()),
					CubicGuiWidgets.StudioButton.Variant.SECONDARY,
					() -> {
						updateOre(index, o -> o.toBuilder().distribution(o.distribution().next()).build());
						commitChange(false);
						rebuildActiveTabContent();
					}
				), cy);
				cy += 24;
			}

			int defSize = defOre != null ? defOre.spawnSize() : 8;
			int defTries = defOre != null ? defOre.spawnTries() : 4;
			double defProb = defOre != null ? defOre.spawnProbability() : 1.0;
			boolean defRestrict = defOre != null && defOre.restrictToBiomes();
			float defMinH = defOre != null ? defOre.minHeightFactor() : Float.NEGATIVE_INFINITY;
			float defMaxH = defOre != null ? defOre.maxHeightFactor() : Float.POSITIVE_INFINITY;
			double defCenter = defOre != null ? defOre.gaussianCenter() : -0.75;
			double defSpacing = defOre != null ? defOre.gaussianSpacing() : 3.0;
			double defStdDev = defOre != null ? defOre.gaussianStdDev() : 0.112;

			// Spawn Size | Spawn Tries
			List<AbstractWidget> coreRow1 = List.of(
				CubicGuiWidgets.StudioSlider.forInt(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.spawn_size"),
					1, 64, ore.spawnSize(), defSize,
					v -> updateOre(index, o -> o.toBuilder().spawnSize(v).build()),
					() -> commitChange(false)
				),
				CubicGuiWidgets.StudioSlider.forInt(
					0, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.spawn_tries"),
					0, 64, ore.spawnTries(), defTries,
					v -> updateOre(index, o -> o.toBuilder().spawnTries(v).build()),
					() -> commitChange(false)
				).inputBounds(0, 256)
			);
			cy = layoutGridRow(coreRow1, innerX, cy, innerW, SLIDER_H, cols, 8, 5);

			// Probability | Restrict to biomes (give long toggle full width below 390px)
			if (innerW >= 390) {
				addScrollWidget(CubicGuiWidgets.StudioSlider.forDouble(
					innerX, 0, colW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.spawn_probability"),
					0.0, 1.0, ore.spawnProbability(), defProb, false,
					v -> String.format(Locale.ROOT, "%.3f", v),
					v -> updateOre(index, o -> o.toBuilder().spawnProbability((float) v).build()),
					() -> commitChange(false)
				), cy);
				addScrollWidget(new CubicGuiWidgets.StudioToggle(
					innerX + colW + 8, 0, innerW - colW - 8, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.restrict_biomes"),
					defRestrict,
					() -> index < this.settings.ores.size() && this.settings.ores.get(index).restrictToBiomes(),
					v -> {
						updateOre(index, o -> o.toBuilder().restrictToBiomes(v).build());
						commitChange(false);
						rebuildActiveTabContent();
					}
				), cy);
				cy += SLIDER_H + 6;
			} else {
				addScrollWidget(CubicGuiWidgets.StudioSlider.forDouble(
					innerX, 0, innerW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.spawn_probability"),
					0.0, 1.0, ore.spawnProbability(), defProb, false,
					v -> String.format(Locale.ROOT, "%.3f", v),
					v -> updateOre(index, o -> o.toBuilder().spawnProbability((float) v).build()),
					() -> commitChange(false)
				), cy);
				cy += SLIDER_H + 5;
				addScrollWidget(new CubicGuiWidgets.StudioToggle(
					innerX, 0, innerW, TOGGLE_H, this.font,
					CubicStudioTheme.tr("field.ore.restrict_biomes"),
					defRestrict,
					() -> index < this.settings.ores.size() && this.settings.ores.get(index).restrictToBiomes(),
					v -> {
						updateOre(index, o -> o.toBuilder().restrictToBiomes(v).build());
						commitChange(false);
						rebuildActiveTabContent();
					}
				), cy);
				cy += TOGGLE_H + 6;
			}

			// Periodic Gaussian sliders
			if (isGauss) {
				List<AbstractWidget> gaussRow = List.of(
					CubicGuiWidgets.StudioSlider.forDouble(
						0, 0, colW, SLIDER_H, this.font,
						CubicStudioTheme.tr("field.ore.gaussian_center"),
						-2.0, 2.0, ore.gaussianCenter(), defCenter, false,
						v -> String.format(Locale.ROOT, "%.0f%% (Y%.0f)", v * 100.0, this.settings.heightFactorToBlocks((float) v)),
						v -> updateOre(index, o -> o.toBuilder().gaussianCenter((float) v).build()),
						() -> commitChange(false)
					).inputBounds(-16.0, 16.0),
					CubicGuiWidgets.StudioSlider.forDouble(
						0, 0, colW, SLIDER_H, this.font,
						CubicStudioTheme.tr("field.ore.gaussian_spacing"),
						0.1, 8.0, ore.gaussianSpacing(), defSpacing, false,
						v -> String.format(Locale.ROOT, "%.2f (%.0fb)", v, v * this.settings.expectedHeightVariation),
						v -> updateOre(index, o -> o.toBuilder().gaussianSpacing((float) v).build()),
						() -> commitChange(false)
					).inputBounds(0.05, 64.0)
				);
				cy = layoutGridRow(gaussRow, innerX, cy, innerW, SLIDER_H, innerW >= 360 ? 2 : 1, 8, 5);

				addScrollWidget(CubicGuiWidgets.StudioSlider.forDouble(
					innerX, 0, innerW, SLIDER_H, this.font,
					CubicStudioTheme.tr("field.ore.gaussian_std_dev"),
					0.01, 2.0, ore.gaussianStdDev(), defStdDev, false,
					v -> String.format(Locale.ROOT, "%.3f (%.1fb)", v, v * this.settings.expectedHeightVariation),
					v -> updateOre(index, o -> o.toBuilder().gaussianStdDev((float) v).build()),
					() -> commitChange(false)
				).inputBounds(0.01, 16.0), cy);
				cy += SLIDER_H + 6;
			}

			// Height range slider
			addScrollWidget(new CubicGuiWidgets.HeightRangeSlider(
				innerX, 0, innerW, SLIDER_H, this.font, this.settings,
				ore.minHeightFactor(), ore.maxHeightFactor(),
				defMinH, defMaxH,
				(minF, maxF) -> updateOre(index, o -> o.toBuilder().minHeightFactor(minF).maxHeightFactor(maxF).build()),
				() -> commitChange(false)
			), cy);
			cy += SLIDER_H + 6;

			// Scissored 2-column biome checklist when restricted to biomes
			if (showBiomes) {
				int panelH = 74;
				int biomeCols = innerW >= 190 ? 2 : 1;
				BiomeChecklistPanel panel = new BiomeChecklistPanel(false, index, innerX, cy, innerW, panelH, biomeCols);
				this.checklistPanels.add(panel);
				this.scrollList.addCustomPainter(cy, panelH, (g, screenY, scrollY) -> renderBiomeChecklistPanel(g, panel, screenY));
				cy += panelH + 4;
			}

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, modifiedCard ? CubicStudioTheme.ACCENT_MODIFIED : 0);
			y = cardStart + cardH + CARD_GAP;
		}

		this.scrollList.setContentHeight(y + 8);
	}

	private OreConfig findDefaultOreFor(int index, OreConfig current) {
		if (index >= 0 && index < this.defaults.ores.size()) {
			OreConfig byIdx = this.defaults.ores.get(index);
			if (byIdx.blockState().equals(current.blockState())) {
				return byIdx;
			}
		}
		for (OreConfig candidate : this.defaults.ores) {
			if (candidate.blockState().equals(current.blockState())) {
				return candidate;
			}
		}
		return null;
	}

	private void updateOre(int index, UnaryOperator<OreConfig> updater) {
		if (index >= 0 && index < this.settings.ores.size()) {
			this.settings.ores.set(index, updater.apply(this.settings.ores.get(index)));
		}
	}

	// ---- Tab 2: Lakes ----

	private void buildTab2Lakes() {
		ensureScrollCapacity(this.lakeBiomeScroll, this.settings.lakes.size());
		int cardX = scrollCardX();
		int cardW = scrollCardW();
		int innerX = cardX + CARD_PAD_X;
		int innerW = Math.max(100, cardW - CARD_PAD_X * 2);
		int y = 6;

		// Top bar: Add Lake button + Lake count label
		Component addLbl = CubicStudioTheme.tr("action.add_lake");
		int addW = Math.max(94, this.font.width(addLbl) + 22);
		addScrollWidget(new CubicGuiWidgets.StudioButton(
			cardX, 0, addW, BTN_H, this.font, addLbl,
			CubicGuiWidgets.StudioButton.Variant.PRIMARY,
			() -> {
				this.settings.lakes.add(0, LakeConfig.createDefaultFor(Blocks.TNT.defaultBlockState()));
				this.lakeBiomeScroll.add(0, 0);
				commitChange(false);
				rebuildActiveTabContent();
			}
		), y);

		Component countText = CubicStudioTheme.tr("status.lake_count", this.settings.lakes.size());
		this.scrollList.addLabel(
			countText, cardX + addW + 10, y + 6,
			Math.max(40, cardW - addW - 12), false, CubicStudioTheme.TEXT_SECONDARY
		);
		y += BTN_H + 10;

		for (int i = 0; i < this.settings.lakes.size(); i++) {
			final int index = i;
			LakeConfig lake = this.settings.lakes.get(index);
			String blockId = BlockStateStringCodec.formatId(lake.blockState());
			String blockName = lake.blockState().getBlock().getName().getString();
			Component modeLabel = lakeModeLabel(lake.biomeSelectMode());

			if (!matchesSearch(blockId, blockName, modeLabel.getString(), lake.biomeSelectMode().name())) {
				continue;
			}

			LakeConfig defLake = findDefaultLakeFor(index, lake);
			boolean modifiedCard = defLake == null || !lake.equals(defLake);

			int cardStart = y;
			int cy = y + CARD_PAD_TOP;

			// Header: BlockIconButton | truncated block ID | Delete
			addScrollWidget(new CubicGuiWidgets.BlockIconButton(
				innerX, 0, 22, this.font, lake.blockState(),
				() -> {
					flushFocusedInput();
					this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
					this.minecraft.gui.setScreen(new BlockStatePickerScreen(this, picked -> {
						updateLake(index, l -> l.withBlockState(picked));
						commitChange(false);
					}));
				}
			), cy);

			Component delLbl = CubicStudioTheme.tr("action.delete");
			int delW = Math.max(48, this.font.width(delLbl) + 18);
			int delX = innerX + innerW - delW;
			addScrollWidget(new CubicGuiWidgets.StudioButton(
				delX, 0, delW, 18, this.font, delLbl,
				CubicGuiWidgets.StudioButton.Variant.DANGER,
				() -> {
					if (index < this.settings.lakes.size()) {
						this.settings.lakes.remove(index);
					}
					if (index < this.lakeBiomeScroll.size()) {
						this.lakeBiomeScroll.remove(index);
					}
					commitChange(false);
					rebuildActiveTabContent();
				}
			), cy + 2);

			int textX = innerX + 28;
			int textMaxW = Math.max(24, delX - textX - 6);
			this.scrollList.addLabel(Component.literal(blockId), textX, cy + 2, textMaxW, false, CubicStudioTheme.TEXT_PRIMARY);
			this.scrollList.addLabel(Component.literal(blockName), textX, cy + 13, textMaxW, false, CubicStudioTheme.TEXT_SECONDARY);
			cy += 28;

			// Two Studio MiniCurvePlot widgets (side-by-side on wide panes, stacked on narrow)
			Component ugLabel = CubicStudioTheme.tr("field.lake.underground_prob");
			Component sfLabel = CubicStudioTheme.tr("field.lake.surface_prob");
			int plotH = 56;
			if (innerW >= 340) {
				int halfW = (innerW - 8) / 2;
				addScrollWidget(new CubicGuiWidgets.MiniCurvePlot(
					innerX, 0, halfW, plotH, this.font, ugLabel, lake.undergroundProbability(),
					() -> openLakeCurveEditor(index, true, ugLabel)
				), cy);
				addScrollWidget(new CubicGuiWidgets.MiniCurvePlot(
					innerX + halfW + 8, 0, innerW - halfW - 8, plotH, this.font, sfLabel, lake.surfaceProbability(),
					() -> openLakeCurveEditor(index, false, sfLabel)
				), cy);
				cy += plotH + 8;
			} else {
				addScrollWidget(new CubicGuiWidgets.MiniCurvePlot(
					innerX, 0, innerW, plotH, this.font, ugLabel, lake.undergroundProbability(),
					() -> openLakeCurveEditor(index, true, ugLabel)
				), cy);
				cy += plotH + 6;
				addScrollWidget(new CubicGuiWidgets.MiniCurvePlot(
					innerX, 0, innerW, plotH, this.font, sfLabel, lake.surfaceProbability(),
					() -> openLakeCurveEditor(index, false, sfLabel)
				), cy);
				cy += plotH + 8;
			}

			// Biome filter label
			this.scrollList.addLabel(
				CubicStudioTheme.tr("field.lake.biomes"),
				innerX, cy, innerW, false, CubicStudioTheme.TEXT_SECONDARY
			);
			cy += 13;

			// Mode + Select All + Clear All + Invert controls + scissored 3-column biome checklist
			CubicGuiWidgets.StudioButton[] modeHolder = new CubicGuiWidgets.StudioButton[1];
			Runnable toggleModeAction = () -> {
				updateLake(index, l -> l.withBiomeSelectMode(l.biomeSelectMode().toggle()));
				if (index < this.settings.lakes.size() && modeHolder[0] != null) {
					modeHolder[0].setMessage(lakeModeLabel(this.settings.lakes.get(index).biomeSelectMode()));
				}
				commitChange(false);
			};
			Runnable selectAllAction = () -> {
				updateLake(index, l -> l.withBiomes(new ArrayList<>(this.allBiomes)));
				commitChange(false);
			};
			Runnable clearAllAction = () -> {
				updateLake(index, l -> l.withBiomes(List.of()));
				commitChange(false);
			};
			Runnable invertAction = () -> {
				updateLake(index, cur -> {
					List<Identifier> inverted = new ArrayList<>();
					for (Identifier b : this.allBiomes) {
						if (!cur.biomes().contains(b)) {
							inverted.add(b);
						}
					}
					return cur.withBiomes(inverted);
				});
				commitChange(false);
			};

			// Intrinsic text-fit button sizing (1 clean row when roomy, 2 crisp rows when narrow — zero truncation!)
			Component selAllLbl = CubicStudioTheme.tr("action.select_all");
			Component clrAllLbl = CubicStudioTheme.tr("action.clear_all");
			Component invLbl = CubicStudioTheme.tr("action.invert");
			int maxModeW = Math.max(
				studioButtonWidth(CubicStudioTheme.tr("field.lake.mode.include"), 64),
				studioButtonWidth(CubicStudioTheme.tr("field.lake.mode.exclude"), 64)
			);
			int wSel = studioButtonWidth(selAllLbl, 36);
			int wClr = studioButtonWidth(clrAllLbl, 36);
			int wInv = studioButtonWidth(invLbl, 32);
			int btnGap = 4;

			if (maxModeW + wSel + wClr + wInv + btnGap * 3 <= innerW) {
				int extra = innerW - (maxModeW + wSel + wClr + wInv + btnGap * 3);
				int modeW = maxModeW + extra / 4;
				int bx = innerX;
				modeHolder[0] = addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, modeW, 18, this.font, modeLabel,
					CubicGuiWidgets.StudioButton.Variant.SECONDARY, toggleModeAction
				), cy);
				bx += modeW + btnGap;
				int eSel = wSel + (extra - extra / 4) / 3;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, eSel, 18, this.font, selAllLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, selectAllAction
				), cy);
				bx += eSel + btnGap;
				int eClr = wClr + (extra - extra / 4) / 3;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, eClr, 18, this.font, clrAllLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, clearAllAction
				), cy);
				bx += eClr + btnGap;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, Math.max(28, innerX + innerW - bx), 18, this.font, invLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, invertAction
				), cy);
				cy += 23;
			} else {
				modeHolder[0] = addScrollWidget(new CubicGuiWidgets.StudioButton(
					innerX, 0, innerW, 18, this.font, modeLabel,
					CubicGuiWidgets.StudioButton.Variant.SECONDARY, toggleModeAction
				), cy);
				cy += 22;
				int thirdW = (innerW - btnGap * 2) / 3;
				int bx = innerX;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, thirdW, 18, this.font, selAllLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, selectAllAction
				), cy);
				bx += thirdW + btnGap;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, thirdW, 18, this.font, clrAllLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, clearAllAction
				), cy);
				bx += thirdW + btnGap;
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					bx, 0, Math.max(28, innerX + innerW - bx), 18, this.font, invLbl,
					CubicGuiWidgets.StudioButton.Variant.GHOST, invertAction
				), cy);
				cy += 23;
			}

			int panelH = 84;
			int biomeCols = innerW >= 260 ? 3 : (innerW >= 170 ? 2 : 1);
			BiomeChecklistPanel panel = new BiomeChecklistPanel(true, index, innerX, cy, innerW, panelH, biomeCols);
			this.checklistPanels.add(panel);
			this.scrollList.addCustomPainter(cy, panelH, (g, screenY, scrollY) -> renderBiomeChecklistPanel(g, panel, screenY));
			cy += panelH + 4;

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, modifiedCard ? CubicStudioTheme.ACCENT_MODIFIED : 0);
			y = cardStart + cardH + CARD_GAP;
		}

		this.scrollList.setContentHeight(y + 8);
	}

	private void openLakeCurveEditor(int index, boolean underground, Component title) {
		if (index < 0 || index >= this.settings.lakes.size()) {
			return;
		}
		flushFocusedInput();
		this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
		LakeConfig lake = this.settings.lakes.get(index);
		this.minecraft.gui.setScreen(new ProbabilityGraphScreen(
			this,
			title,
			underground ? lake.undergroundProbability() : lake.surfaceProbability(),
			updated -> {
				updateLake(index, l -> underground ? l.withUndergroundProbability(updated) : l.withSurfaceProbability(updated));
				commitChange(false);
			}
		));
	}

	private LakeConfig findDefaultLakeFor(int index, LakeConfig current) {
		if (index >= 0 && index < this.defaults.lakes.size()) {
			LakeConfig byIdx = this.defaults.lakes.get(index);
			if (byIdx.blockState().equals(current.blockState())) {
				return byIdx;
			}
		}
		for (LakeConfig candidate : this.defaults.lakes) {
			if (candidate.blockState().equals(current.blockState())) {
				return candidate;
			}
		}
		return null;
	}

	private void updateLake(int index, UnaryOperator<LakeConfig> updater) {
		if (index >= 0 && index < this.settings.lakes.size()) {
			this.settings.lakes.set(index, updater.apply(this.settings.lakes.get(index)));
		}
	}

	// ---- Tab 3: Terrain ----

	private void buildTab3Terrain() {
		int cardX = scrollCardX();
		int cardW = scrollCardW();
		int innerX = cardX + CARD_PAD_X;
		int innerW = Math.max(100, cardW - CARD_PAD_X * 2);
		int longCols2 = innerW >= 336 ? 2 : 1;
		int noiseCols2 = innerW >= 264 ? 2 : 1;
		int noiseCols3 = innerW >= 372 ? 3 : noiseCols2;
		int y = 6;

		// Card 1: Preview Biome Controls (live wired to previewWidget)
		Component previewTitle = CubicStudioTheme.tr("preview.title");
		Component prevSizeLbl = labelFromFormatKey("preview.biome_size");
		Component prevOffLbl = labelFromFormatKey("preview.biome_offset");
		if (matchesSearch(previewTitle.getString(), prevSizeLbl.getString(), prevOffLbl.getString(), "preview", "biome")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(previewTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			List<AbstractWidget> previewSliders = List.of(
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, prevSizeLbl,
					16.0, 256.0, this.previewBiomeSize, 64.0, false,
					v -> String.format(Locale.ROOT, "%.1f", v),
					v -> {
						this.previewBiomeSize = v;
						if (this.previewWidget != null) {
							this.previewWidget.setPreviewBiomeSize(v);
						}
					}
				),
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, prevOffLbl,
					-256.0, 256.0, this.previewBiomeOffset, 0.0, false,
					v -> String.format(Locale.ROOT, "%.1f", v),
					v -> {
						this.previewBiomeOffset = v;
						if (this.previewWidget != null) {
							this.previewWidget.setPreviewBiomeOffset(v);
						}
					}
				)
			);
			cy = layoutGridRow(previewSliders, innerX, cy, innerW, SLIDER_H, longCols2, 8, 5);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 2: Expected Heights (Lock toggle + 3 validated StudioNumberFields)
		Component expTitle = CubicStudioTheme.tr("section.expected_heights");
		Component lockLbl = CubicStudioTheme.tr("field.lock_expected_heights");
		Component actualLbl = CubicStudioTheme.tr("field.actual_height");
		Component baseLbl = CubicStudioTheme.tr("field.expected_base_height");
		Component varLbl = CubicStudioTheme.tr("field.expected_height_variation");
		if (matchesSearch(expTitle.getString(), lockLbl.getString(), actualLbl.getString(), baseLbl.getString(), varLbl.getString(), "expected", "height")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(expTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			int fieldCols = innerW >= 440 ? 2 : 1;
			List<AbstractWidget> expectedWidgets = List.of(
				new CubicGuiWidgets.StudioToggle(
					0, 0, innerW, FIELD_H, this.font, lockLbl, this.defaults.lockExpectedHeights,
					() -> this.settings.lockExpectedHeights,
					v -> this.settings.lockExpectedHeights = v
				).onCommit(() -> commitChange(false)),
				CubicGuiWidgets.StudioNumberField.forDouble(
					0, 0, innerW, FIELD_H, this.font, actualLbl,
					this.settings.actualHeight, this.defaults.actualHeight, 16.0, 4096.0, true,
					v -> {
						this.settings.actualHeight = (float) v;
						refreshPreview();
					},
					() -> commitChange(false)
				),
				CubicGuiWidgets.StudioNumberField.forDouble(
					0, 0, innerW, FIELD_H, this.font, baseLbl,
					this.settings.expectedBaseHeight, this.defaults.expectedBaseHeight, -1.0e7, 1.0e7, false,
					v -> {
						this.settings.expectedBaseHeight = (float) v;
						if (this.settings.lockExpectedHeights) {
							this.settings.heightOffset = (float) v;
							if (this.terrainHeightOffsetSlider != null) {
								this.terrainHeightOffsetSlider.setValueSilently(v);
							}
						}
						refreshPreview();
					},
					() -> commitChange(false)
				),
				CubicGuiWidgets.StudioNumberField.forDouble(
					0, 0, innerW, FIELD_H, this.font, varLbl,
					this.settings.expectedHeightVariation, this.defaults.expectedHeightVariation, 1.0, 1.0e6, true,
					v -> {
						this.settings.expectedHeightVariation = (float) v;
						if (this.settings.lockExpectedHeights) {
							this.settings.heightFactor = (float) v;
							this.settings.heightVariationFactor = (float) v;
							if (this.terrainHeightFactorSlider != null) {
								this.terrainHeightFactorSlider.setValueSilently(v);
							}
							if (this.terrainHeightVarFactorSlider != null) {
								this.terrainHeightVarFactorSlider.setValueSilently(v);
							}
						}
						refreshPreview();
					},
					() -> commitChange(false)
				)
			);
			cy = layoutGridRow(expectedWidgets, innerX, cy, innerW, FIELD_H, fieldCols, 8, 6);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 3: Height Variation
		Component hvTitle = CubicStudioTheme.tr("section.height_variation");
		if (matchesSearch(hvTitle.getString(), CubicStudioTheme.tr("field.factor").getString(), CubicStudioTheme.tr("field.special").getString(), CubicStudioTheme.tr("field.offset").getString(), "height", "variation")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(hvTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			this.terrainHeightVarFactorSlider = CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.factor"),
				0.0, 512.0, this.settings.heightVariationFactor, this.defaults.heightVariationFactor, false,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					this.settings.heightVariationFactor = (float) v;
					refreshPreview();
				},
				() -> commitChange(false)
			).inputBounds(-1.0e6, 1.0e6);

			List<AbstractWidget> hvSliders = List.of(
				this.terrainHeightVarFactorSlider,
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.special"),
					-2.0, 2.0, this.settings.heightVariationSpecial, this.defaults.heightVariationSpecial, false,
					v -> String.format(Locale.ROOT, "%.2f", v),
					v -> {
						this.settings.heightVariationSpecial = (float) v;
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(-100.0, 100.0),
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.offset"),
					-256.0, 256.0, this.settings.heightVariationOffset, this.defaults.heightVariationOffset, false,
					v -> String.format(Locale.ROOT, "%.2f", v),
					v -> {
						this.settings.heightVariationOffset = (float) v;
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(-1.0e6, 1.0e6)
			);
			cy = layoutGridRow(hvSliders, innerX, cy, innerW, SLIDER_H, noiseCols3, 8, 5);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 4: Base Height
		Component hTitle = CubicStudioTheme.tr("section.height");
		if (matchesSearch(hTitle.getString(), CubicStudioTheme.tr("field.factor").getString(), CubicStudioTheme.tr("field.offset").getString(), "height", "base")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(hTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			this.terrainHeightFactorSlider = CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.factor"),
				-512.0, 512.0, this.settings.heightFactor, this.defaults.heightFactor, false,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					this.settings.heightFactor = (float) v;
					refreshPreview();
				},
				() -> commitChange(false)
			).inputBounds(-1.0e6, 1.0e6);

			this.terrainHeightOffsetSlider = CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.offset"),
				-512.0, 512.0, this.settings.heightOffset, this.defaults.heightOffset, false,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					this.settings.heightOffset = (float) v;
					refreshPreview();
				},
				() -> commitChange(false)
			).inputBounds(-1.0e7, 1.0e7);

			cy = layoutGridRow(List.of(this.terrainHeightFactorSlider, this.terrainHeightOffsetSlider), innerX, cy, innerW, SLIDER_H, noiseCols2, 8, 5);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 5: Depth Noise (2D: Period X, Period Z, Octaves, Factor, Offset)
		Component depthTitle = CubicStudioTheme.tr("section.depth_noise");
		if (matchesSearch(depthTitle.getString(), "depth", "noise", "period", "octaves", "factor", "offset")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(depthTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			List<AbstractWidget> periodRow = List.of(
				noisePeriodSlider("field.period_x", this.settings.depthNoisePeriodX, this.defaults.depthNoisePeriodX, v -> {
					this.settings.depthNoisePeriodX = v;
					refreshPreview();
				}),
				noisePeriodSlider("field.period_z", this.settings.depthNoisePeriodZ, this.defaults.depthNoisePeriodZ, v -> {
					this.settings.depthNoisePeriodZ = v;
					refreshPreview();
				})
			);
			cy = layoutGridRow(periodRow, innerX, cy, innerW, SLIDER_H, noiseCols2, 8, 5);

			List<AbstractWidget> tuneRow = List.of(
				noiseOctavesSlider(this.settings.depthNoiseOctaves, this.defaults.depthNoiseOctaves, v -> {
					this.settings.depthNoiseOctaves = v;
					refreshPreview();
				}),
				noiseFactorSlider(this.settings.depthNoiseFactor, this.defaults.depthNoiseFactor, 8.0, v -> {
					this.settings.depthNoiseFactor = v;
					refreshPreview();
				}),
				noiseOffsetSlider(this.settings.depthNoiseOffset, this.defaults.depthNoiseOffset, v -> {
					this.settings.depthNoiseOffset = v;
					refreshPreview();
				})
			);
			cy = layoutGridRow(tuneRow, innerX, cy, innerW, SLIDER_H, noiseCols3, 8, 5);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 6: Selector Noise
		y = build3DNoiseCard(
			"section.selector_noise", "selector", cardX, y, cardW, innerX, innerW, noiseCols3,
			this.settings.selectorNoisePeriodX, this.defaults.selectorNoisePeriodX,
			this.settings.selectorNoisePeriodY, this.defaults.selectorNoisePeriodY,
			this.settings.selectorNoisePeriodZ, this.defaults.selectorNoisePeriodZ,
			this.settings.selectorNoiseOctaves, this.defaults.selectorNoiseOctaves,
			this.settings.selectorNoiseFactor, this.defaults.selectorNoiseFactor, 32.0,
			this.settings.selectorNoiseOffset, this.defaults.selectorNoiseOffset,
			v -> { this.settings.selectorNoisePeriodX = v; refreshPreview(); },
			v -> { this.settings.selectorNoisePeriodY = v; refreshPreview(); },
			v -> { this.settings.selectorNoisePeriodZ = v; refreshPreview(); },
			v -> { this.settings.selectorNoiseOctaves = v; refreshPreview(); },
			v -> { this.settings.selectorNoiseFactor = v; refreshPreview(); },
			v -> { this.settings.selectorNoiseOffset = v; refreshPreview(); }
		);

		// Card 7: Low Noise
		y = build3DNoiseCard(
			"section.low_noise", "low", cardX, y, cardW, innerX, innerW, noiseCols3,
			this.settings.lowNoisePeriodX, this.defaults.lowNoisePeriodX,
			this.settings.lowNoisePeriodY, this.defaults.lowNoisePeriodY,
			this.settings.lowNoisePeriodZ, this.defaults.lowNoisePeriodZ,
			this.settings.lowNoiseOctaves, this.defaults.lowNoiseOctaves,
			this.settings.lowNoiseFactor, this.defaults.lowNoiseFactor, 8.0,
			this.settings.lowNoiseOffset, this.defaults.lowNoiseOffset,
			v -> { this.settings.lowNoisePeriodX = v; refreshPreview(); },
			v -> { this.settings.lowNoisePeriodY = v; refreshPreview(); },
			v -> { this.settings.lowNoisePeriodZ = v; refreshPreview(); },
			v -> { this.settings.lowNoiseOctaves = v; refreshPreview(); },
			v -> { this.settings.lowNoiseFactor = v; refreshPreview(); },
			v -> { this.settings.lowNoiseOffset = v; refreshPreview(); }
		);

		// Card 8: High Noise
		y = build3DNoiseCard(
			"section.high_noise", "high", cardX, y, cardW, innerX, innerW, noiseCols3,
			this.settings.highNoisePeriodX, this.defaults.highNoisePeriodX,
			this.settings.highNoisePeriodY, this.defaults.highNoisePeriodY,
			this.settings.highNoisePeriodZ, this.defaults.highNoisePeriodZ,
			this.settings.highNoiseOctaves, this.defaults.highNoiseOctaves,
			this.settings.highNoiseFactor, this.defaults.highNoiseFactor, 8.0,
			this.settings.highNoiseOffset, this.defaults.highNoiseOffset,
			v -> { this.settings.highNoisePeriodX = v; refreshPreview(); },
			v -> { this.settings.highNoisePeriodY = v; refreshPreview(); },
			v -> { this.settings.highNoisePeriodZ = v; refreshPreview(); },
			v -> { this.settings.highNoiseOctaves = v; refreshPreview(); },
			v -> { this.settings.highNoiseFactor = v; refreshPreview(); },
			v -> { this.settings.highNoiseOffset = v; refreshPreview(); }
		);

		this.scrollList.setContentHeight(y + 8);
	}

	private int build3DNoiseCard(
		String sectionKey,
		String keyword,
		int cardX,
		int y,
		int cardW,
		int innerX,
		int innerW,
		int cols3,
		double px, double defPx,
		double py, double defPy,
		double pz, double defPz,
		int octaves, int defOct,
		double factor, double defFactor, double maxFactor,
		double offset, double defOffset,
		DoubleConsumer setPx,
		DoubleConsumer setPy,
		DoubleConsumer setPz,
		IntConsumer setOct,
		DoubleConsumer setFac,
		DoubleConsumer setOff
	) {
		Component title = CubicStudioTheme.tr(sectionKey);
		if (!matchesSearch(title.getString(), keyword, "noise", "period", "octaves", "factor", "offset")) {
			return y;
		}
		int cardStart = y;
		int cy = y + CARD_PAD_TOP;
		this.scrollList.addSectionHeader(title, innerX, cy, innerW);
		cy += SECTION_HEADER_STEP;

		List<AbstractWidget> periods = List.of(
			noisePeriodSlider("field.period_x", px, defPx, setPx),
			noisePeriodSlider("field.period_y", py, defPy, setPy),
			noisePeriodSlider("field.period_z", pz, defPz, setPz)
		);
		cy = layoutGridRow(periods, innerX, cy, innerW, SLIDER_H, cols3, 8, 5);

		List<AbstractWidget> tuning = List.of(
			noiseOctavesSlider(octaves, defOct, setOct),
			noiseFactorSlider(factor, defFactor, maxFactor, setFac),
			noiseOffsetSlider(offset, defOffset, setOff)
		);
		cy = layoutGridRow(tuning, innerX, cy, innerW, SLIDER_H, cols3, 8, 5);

		int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
		this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
		return cardStart + cardH + CARD_GAP;
	}

	private CubicGuiWidgets.StudioSlider noisePeriodSlider(String labelKey, double current, double defVal, DoubleConsumer onChange) {
		return CubicGuiWidgets.StudioSlider.forDouble(
			0, 0, 120, SLIDER_H, this.font, CubicStudioTheme.tr(labelKey),
			1.0, 4096.0, current, defVal, true,
			v -> String.format(Locale.ROOT, "%.2f", v),
			onChange,
			() -> commitChange(false)
		).inputBounds(0.01, 1.0e6);
	}

	private CubicGuiWidgets.StudioSlider noiseOctavesSlider(int current, int defVal, IntConsumer onChange) {
		return CubicGuiWidgets.StudioSlider.forInt(
			0, 0, 120, SLIDER_H, this.font, CubicStudioTheme.tr("field.octaves"),
			1, 16, current, defVal,
			onChange,
			() -> commitChange(false)
		);
	}

	private CubicGuiWidgets.StudioSlider noiseFactorSlider(double current, double defVal, double max, DoubleConsumer onChange) {
		DoubleFunction<String> fmt = max > 10.0
			? v -> String.format(Locale.ROOT, "%.3f", v)
			: v -> String.format(Locale.ROOT, "%.4f", v);
		return CubicGuiWidgets.StudioSlider.forDouble(
			0, 0, 120, SLIDER_H, this.font, CubicStudioTheme.tr("field.factor"),
			0.0, max, current, defVal, false,
			fmt,
			onChange,
			() -> commitChange(false)
		).inputBounds(-1000.0, 1000.0);
	}

	private CubicGuiWidgets.StudioSlider noiseOffsetSlider(double current, double defVal, DoubleConsumer onChange) {
		return CubicGuiWidgets.StudioSlider.forDouble(
			0, 0, 120, SLIDER_H, this.font, CubicStudioTheme.tr("field.offset"),
			-4.0, 4.0, current, defVal, false,
			v -> String.format(Locale.ROOT, "%.2f", v),
			onChange,
			() -> commitChange(false)
		).inputBounds(-1000.0, 1000.0);
	}

	// ---- Tab 4: NoiseRouter ----

	private void buildTab4NoiseRouter() {
		int cardX = scrollCardX();
		int cardW = scrollCardW();
		int innerX = cardX + CARD_PAD_X;
		int innerW = Math.max(100, cardW - CARD_PAD_X * 2);
		int channelCols2 = innerW >= 256 ? 2 : 1;
		int channelCols3 = innerW >= 364 ? 3 : channelCols2;
		int y = 6;

		// Card 1: Full-width GeneratorMode & FarLandsMode rows (zero truncation!)
		Component modeTitle = CubicStudioTheme.tr("section.world_pipeline");
		if (matchesSearch(modeTitle.getString(), CubicStudioTheme.tr("field.generator_mode").getString(), CubicStudioTheme.tr("field.far_lands_mode").getString(), "generator", "farlands", "mode")) {
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(modeTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			StudioSettingRow genRow = createGeneratorModeRow(innerX, innerW);
			addScrollWidget(genRow, cy);
			cy += genRow.getHeight() + 7;

			StudioSettingRow flRow = createFarLandsModeRow(innerX, innerW);
			addScrollWidget(flRow, cy);
			cy += flRow.getHeight() + 7;

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 3;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Card 2: Global NoiseRouter, Caves & Default Fluid
		Component globalTitle = CubicStudioTheme.tr("section.router_global");
		if (matchesSearch(
			globalTitle.getString(),
			CubicStudioTheme.tr("field.aquifers").getString(),
			CubicStudioTheme.tr("field.noise_caves").getString(),
			CubicStudioTheme.tr("field.legacy_random").getString(),
			CubicStudioTheme.tr("field.default_fluid").getString(),
			CubicStudioTheme.tr("field.cheese_cave_scale").getString(),
			CubicStudioTheme.tr("field.spaghetti_cave_scale").getString(),
			CubicStudioTheme.tr("field.noodle_cave_scale").getString(),
			"aquifers", "caves", "fluid", "cheese", "spaghetti", "noodle", "legacy"
		)) {
			NoiseRouterConfig defRouter = this.defaults.noiseRouter;
			int cardStart = y;
			int cy = y + CARD_PAD_TOP;
			this.scrollList.addSectionHeader(globalTitle, innerX, cy, innerW);
			cy += SECTION_HEADER_STEP;

			int toggleCols = innerW >= 390 ? 3 : (innerW >= 274 ? 2 : 1);
			List<AbstractWidget> toggles = List.of(
				new CubicGuiWidgets.StudioToggle(
					0, 0, innerW, TOGGLE_H, this.font, CubicStudioTheme.tr("field.aquifers"), defRouter.aquifers(),
					() -> this.settings.noiseRouter.aquifers(),
					v -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().aquifers(v).build()
				).onCommit(() -> commitChange(false)),
				new CubicGuiWidgets.StudioToggle(
					0, 0, innerW, TOGGLE_H, this.font, CubicStudioTheme.tr("field.noise_caves"), defRouter.noiseCaves(),
					() -> this.settings.noiseRouter.noiseCaves(),
					v -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().noiseCaves(v).build()
				).onCommit(() -> commitChange(true)),
				new CubicGuiWidgets.StudioToggle(
					0, 0, innerW, TOGGLE_H, this.font, CubicStudioTheme.tr("field.legacy_random"), defRouter.useLegacyRandomSource(),
					() -> this.settings.noiseRouter.useLegacyRandomSource(),
					v -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().useLegacyRandomSource(v).build()
				).onCommit(() -> commitChange(false))
			);
			cy = layoutGridRow(toggles, innerX, cy, innerW, TOGGLE_H, toggleCols, 8, 5);

			// Default fluid BlockIconButton + label + reset button when non-default
			boolean fluidModified = !this.settings.noiseRouter.defaultFluid().equals(defRouter.defaultFluid());
			addScrollWidget(new CubicGuiWidgets.BlockIconButton(
				innerX, 0, 22, this.font, this.settings.noiseRouter.defaultFluid(),
				() -> {
					flushFocusedInput();
					this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
					this.minecraft.gui.setScreen(new BlockStatePickerScreen(this, picked -> {
						this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().defaultFluid(picked).build();
						commitChange(true);
					}));
				}
			), cy);

			int resetReserve = fluidModified ? 22 : 0;
			int fluidTextX = innerX + 28;
			int fluidTextW = Math.max(40, innerW - 30 - resetReserve);
			this.scrollList.addLabel(
				CubicStudioTheme.tr("field.default_fluid"),
				fluidTextX, cy + 2, fluidTextW, false, CubicStudioTheme.TEXT_SECONDARY
			);
			this.scrollList.addLabel(
				Component.literal(BlockStateStringCodec.formatId(this.settings.noiseRouter.defaultFluid())),
				fluidTextX, cy + 12, fluidTextW, false,
				fluidModified ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.TEXT_PRIMARY
			);

			if (fluidModified) {
				addScrollWidget(new CubicGuiWidgets.StudioButton(
					innerX + innerW - 18, 0, 18, 18, this.font,
					Component.literal(CubicStudioTheme.RESET_GLYPH),
					CubicGuiWidgets.StudioButton.Variant.GHOST,
					() -> {
						this.settings.noiseRouter = this.settings.noiseRouter.toBuilder()
							.defaultFluid(defRouter.defaultFluid()).build();
						commitChange(true);
						rebuildActiveTabContent();
					}
				).tooltip(CubicStudioTheme.tr("action.reset_field")), cy + 2);
			}
			cy += 28;

			int caveCols = innerW >= 490 ? 3 : (innerW >= 336 ? 2 : 1);
			List<AbstractWidget> caveSliders = List.of(
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.cheese_cave_scale"),
					0.1, 4.0, this.settings.noiseRouter.cheeseCaveScale(), defRouter.cheeseCaveScale(), false,
					v -> String.format(Locale.ROOT, "%.2f", v),
					v -> {
						this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().cheeseCaveScale((float) v).build();
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(0.05, 16.0),
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.spaghetti_cave_scale"),
					0.1, 4.0, this.settings.noiseRouter.spaghettiCaveScale(), defRouter.spaghettiCaveScale(), false,
					v -> String.format(Locale.ROOT, "%.2f", v),
					v -> {
						this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().spaghettiCaveScale((float) v).build();
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(0.05, 16.0),
				CubicGuiWidgets.StudioSlider.forDouble(
					0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.noodle_cave_scale"),
					0.1, 4.0, this.settings.noiseRouter.noodleCaveScale(), defRouter.noodleCaveScale(), false,
					v -> String.format(Locale.ROOT, "%.2f", v),
					v -> {
						this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().noodleCaveScale((float) v).build();
						refreshPreview();
					},
					() -> commitChange(false)
				).inputBounds(0.05, 16.0)
			);
			cy = layoutGridRow(caveSliders, innerX, cy, innerW, SLIDER_H, caveCols, 8, 5);

			int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
			this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
			y = cardStart + cardH + CARD_GAP;
		}

		// Section header for all 8 NoiseRouter channels
		int channelsHeaderY = y + 2;
		int beforeChannels = this.scrollList.widgets().size();
		int channelsStartY = y + 20;

		int cy = channelsStartY;
		cy = buildRouterChannelCard("channel.temperature", "temperature", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.temperature(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().temperature(c).build(),
			false);
		cy = buildRouterChannelCard("channel.vegetation", "vegetation", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.vegetation(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().vegetation(c).build(),
			false);
		cy = buildRouterChannelCard("channel.continents", "continents", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.continents(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().continents(c).build(),
			false);
		cy = buildRouterChannelCard("channel.erosion", "erosion", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.erosion(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().erosion(c).build(),
			false);
		cy = buildRouterChannelCard("channel.depth", "depth", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.depth(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().depth(c).build(),
			false);
		cy = buildRouterChannelCard("channel.ridges", "ridges", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.ridges(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().ridges(c).build(),
			false);
		cy = buildRouterChannelCard("channel.chunk_surface_level", "chunk surface level", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.chunkSurfaceLevel(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().chunkSurfaceLevel(c).build(),
			false);
		cy = buildRouterChannelCard("channel.final_density", "final density", cardX, cy, cardW, innerX, innerW, channelCols2, channelCols3,
			() -> this.settings.noiseRouter.finalDensity(),
			c -> this.settings.noiseRouter = this.settings.noiseRouter.toBuilder().finalDensity(c).build(),
			true);

		if (this.scrollList.widgets().size() > beforeChannels) {
			this.scrollList.addSectionHeader(CubicStudioTheme.tr("section.router_channels"), cardX, channelsHeaderY, cardW);
			y = cy;
		}

		this.scrollList.setContentHeight(y + 8);
	}

	private int buildRouterChannelCard(
		String channelLangKey,
		String keyword,
		int cardX,
		int y,
		int cardW,
		int innerX,
		int innerW,
		int cols2,
		int cols3,
		Supplier<NoiseRouterConfig.Channel> getter,
		Consumer<NoiseRouterConfig.Channel> setter,
		boolean refreshPreviewOnEdit
	) {
		Component title = CubicStudioTheme.tr(channelLangKey);
		if (!matchesSearch(title.getString(), keyword, "noiserouter", "channel", "scale", "factor", "offset", "enabled")) {
			return y;
		}

		NoiseRouterConfig.Channel current = getter.get();
		int cardStart = y;
		int cy = y + CARD_PAD_TOP;

		// Top row: Channel title on left + Enabled StudioToggle on right
		int toggleW = Math.min(112, Math.max(82, innerW / 3));
		int titleW = Math.max(40, innerW - toggleW - 8);
		this.scrollList.addLabel(
			title, innerX, cy + 5, titleW, false,
			refreshPreviewOnEdit ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_PRIMARY
		);
		addScrollWidget(new CubicGuiWidgets.StudioToggle(
			innerX + innerW - toggleW, 0, toggleW, TOGGLE_H, this.font,
			CubicStudioTheme.tr("field.channel.enabled"),
			true,
			() -> getter.get().enabled(),
			v -> {
				NoiseRouterConfig.Channel c = getter.get();
				setter.accept(new NoiseRouterConfig.Channel(v, c.scaleX(), c.scaleY(), c.scaleZ(), c.factor(), c.offset()));
			}
		).onCommit(() -> commitChange(refreshPreviewOnEdit)), cy);
		cy += TOGGLE_H + 6;

		// Scale X / Y / Z sliders
		List<AbstractWidget> scaleSliders = List.of(
			CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.channel.scale_x"),
				0.05, 8.0, current.scaleX(), 1.0, true,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					NoiseRouterConfig.Channel c = getter.get();
					setter.accept(new NoiseRouterConfig.Channel(c.enabled(), (float) v, c.scaleY(), c.scaleZ(), c.factor(), c.offset()));
					if (refreshPreviewOnEdit) {
						refreshPreview();
					}
				},
				() -> commitChange(false)
			).inputBounds(0.01, 64.0),
			CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.channel.scale_y"),
				0.05, 8.0, current.scaleY(), 1.0, true,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					NoiseRouterConfig.Channel c = getter.get();
					setter.accept(new NoiseRouterConfig.Channel(c.enabled(), c.scaleX(), (float) v, c.scaleZ(), c.factor(), c.offset()));
					if (refreshPreviewOnEdit) {
						refreshPreview();
					}
				},
				() -> commitChange(false)
			).inputBounds(0.01, 64.0),
			CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.channel.scale_z"),
				0.05, 8.0, current.scaleZ(), 1.0, true,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					NoiseRouterConfig.Channel c = getter.get();
					setter.accept(new NoiseRouterConfig.Channel(c.enabled(), c.scaleX(), c.scaleY(), (float) v, c.factor(), c.offset()));
					if (refreshPreviewOnEdit) {
						refreshPreview();
					}
				},
				() -> commitChange(false)
			).inputBounds(0.01, 64.0)
		);
		cy = layoutGridRow(scaleSliders, innerX, cy, innerW, SLIDER_H, cols3, 8, 5);

		// Factor / Offset sliders
		List<AbstractWidget> transformSliders = List.of(
			CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.factor"),
				-4.0, 4.0, current.factor(), 1.0, false,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					NoiseRouterConfig.Channel c = getter.get();
					setter.accept(new NoiseRouterConfig.Channel(c.enabled(), c.scaleX(), c.scaleY(), c.scaleZ(), (float) v, c.offset()));
					if (refreshPreviewOnEdit) {
						refreshPreview();
					}
				},
				() -> commitChange(false)
			).inputBounds(-100.0, 100.0),
			CubicGuiWidgets.StudioSlider.forDouble(
				0, 0, innerW, SLIDER_H, this.font, CubicStudioTheme.tr("field.offset"),
				-4.0, 4.0, current.offset(), 0.0, false,
				v -> String.format(Locale.ROOT, "%.2f", v),
				v -> {
					NoiseRouterConfig.Channel c = getter.get();
					setter.accept(new NoiseRouterConfig.Channel(c.enabled(), c.scaleX(), c.scaleY(), c.scaleZ(), c.factor(), (float) v));
					if (refreshPreviewOnEdit) {
						refreshPreview();
					}
				},
				() -> commitChange(false)
			).inputBounds(-100.0, 100.0)
		);
		cy = layoutGridRow(transformSliders, innerX, cy, innerW, SLIDER_H, cols2, 8, 5);

		int cardH = (cy - cardStart) + CARD_PAD_BOTTOM - 2;
		this.scrollList.addCard(cardX, cardStart, cardW, cardH, 0);
		return cardStart + cardH + CARD_GAP - 1;
	}

	/**
	 * Places a list of widgets into an adaptive {@code cols}-column grid inside {@link #scrollList}
	 * and returns the next content-local Y coordinate.
	 */
	private int layoutGridRow(
		List<AbstractWidget> widgets,
		int x,
		int startY,
		int totalW,
		int rowH,
		int cols,
		int gapX,
		int gapY
	) {
		if (widgets.isEmpty()) {
			return startY;
		}
		int effCols = Math.max(1, cols);
		int baseColW = (totalW - gapX * (effCols - 1)) / effCols;
		int y = startY;
		int index = 0;
		while (index < widgets.size()) {
			int remaining = widgets.size() - index;
			int rowCount = Math.min(effCols, remaining);
			int cx = x;
			for (int c = 0; c < rowCount; c++) {
				AbstractWidget w = widgets.get(index++);
				int cellW;
				if (rowCount == 1 && remaining == 1 && effCols > 1) {
					cellW = totalW;
				} else if (c == rowCount - 1 && rowCount == effCols) {
					cellW = Math.max(40, x + totalW - cx);
				} else {
					cellW = Math.max(40, baseColW);
				}
				w.setX(cx);
				w.setWidth(cellW);
				w.setHeight(rowH);
				addScrollWidget(w, y);
				cx += cellW + gapX;
			}
			y += rowH + gapY;
		}
		return y;
	}

	// ---- Scissored Inline Biome Checklists (Ores 2-col & Lakes 3-col) ----

	private void ensureScrollCapacity(List<Integer> list, int size) {
		while (list.size() < size) {
			list.add(0);
		}
		while (list.size() > size) {
			list.remove(list.size() - 1);
		}
	}

	private int checklistMaxScrollRows(BiomeChecklistPanel panel) {
		int totalRows = (this.allBiomes.size() + panel.cols() - 1) / panel.cols();
		int visRows = Math.max(1, (panel.h() - 4) / BIOME_ROW_H);
		return Math.max(0, totalRows - visRows);
	}

	private int getChecklistScroll(BiomeChecklistPanel panel) {
		List<Integer> list = panel.isLake() ? this.lakeBiomeScroll : this.oreBiomeScroll;
		if (panel.itemIndex() < 0 || panel.itemIndex() >= list.size()) {
			return 0;
		}
		int clamped = Math.max(0, Math.min(checklistMaxScrollRows(panel), list.get(panel.itemIndex())));
		list.set(panel.itemIndex(), clamped);
		return clamped;
	}

	private void setChecklistScroll(BiomeChecklistPanel panel, int row) {
		List<Integer> list = panel.isLake() ? this.lakeBiomeScroll : this.oreBiomeScroll;
		if (panel.itemIndex() < 0 || panel.itemIndex() >= list.size()) {
			return;
		}
		list.set(panel.itemIndex(), Math.max(0, Math.min(checklistMaxScrollRows(panel), row)));
	}

	private void renderBiomeChecklistPanel(GuiGraphicsExtractor g, BiomeChecklistPanel panel, int screenY) {
		List<Identifier> selectedBiomes;
		if (panel.isLake()) {
			if (panel.itemIndex() >= this.settings.lakes.size()) {
				return;
			}
			selectedBiomes = this.settings.lakes.get(panel.itemIndex()).biomes();
		} else {
			if (panel.itemIndex() >= this.settings.ores.size()) {
				return;
			}
			selectedBiomes = this.settings.ores.get(panel.itemIndex()).biomes();
		}

		int px = panel.x();
		int py = screenY;
		int pw = panel.w();
		int ph = panel.h();
		int cols = panel.cols();

		CubicStudioTheme.drawRoundedRect(g, px, py, pw, ph, CubicStudioTheme.BG_INPUT, CubicStudioTheme.BORDER_SUBTLE);

		int maxScrollRows = checklistMaxScrollRows(panel);
		int scrollRow = getChecklistScroll(panel);
		int visRows = Math.max(1, (ph - 4) / BIOME_ROW_H);
		int rightReserve = maxScrollRows > 0 ? 10 : 4;
		int contentW = Math.max(24, pw - 6 - rightReserve);
		int colW = Math.max(20, contentW / cols);

		int mx = g.mouseX();
		int my = g.mouseY();
		boolean inPanel = !this.discardPromptVisible && !this.biomeDropdownOpen
			&& this.scrollList.isInsideViewport(mx, my)
			&& mx >= px + 2 && mx < px + pw - rightReserve
			&& my >= py + 2 && my < py + ph - 2;

		g.enableScissor(px + 1, py + 1, px + pw - rightReserve, py + ph - 1);
		for (int r = 0; r < visRows; r++) {
			int ry = py + 2 + r * BIOME_ROW_H;
			for (int c = 0; c < cols; c++) {
				int idx = (scrollRow + r) * cols + c;
				if (idx < 0 || idx >= this.allBiomes.size()) {
					continue;
				}
				Identifier biomeId = this.allBiomes.get(idx);
				boolean checked = selectedBiomes.contains(biomeId);
				int bx = px + 4 + c * colW;
				int cellW = (c == cols - 1) ? Math.max(16, px + pw - rightReserve - bx - 1) : colW - 2;
				boolean hovered = inPanel && mx >= bx && mx < bx + cellW && my >= ry && my < ry + BIOME_ROW_H;

				if (hovered) {
					g.fill(bx, ry, bx + cellW, ry + BIOME_ROW_H, CubicStudioTheme.BG_CONTROL_HOVER);
					g.requestCursor(CursorTypes.POINTING_HAND);
				}

				int boxY = ry + 2;
				int boxFill = checked ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BG_CONTROL;
				int boxBorder = checked ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.BORDER_ACTIVE;
				CubicStudioTheme.drawRoundedRect(g, bx + 1, boxY, 9, 9, boxFill, boxBorder);
				if (checked) {
					g.fill(bx + 3, boxY + 4, bx + 5, boxY + 6, CubicStudioTheme.TEXT_ON_PRIMARY);
					g.fill(bx + 5, boxY + 5, bx + 6, boxY + 7, CubicStudioTheme.TEXT_ON_PRIMARY);
					g.fill(bx + 6, boxY + 3, bx + 8, boxY + 5, CubicStudioTheme.TEXT_ON_PRIMARY);
				}

				String fullName = formatBiomeName(biomeId.toString());
				int textMaxW = Math.max(8, cellW - 14);
				String shown = CubicStudioTheme.ellipsis(this.font, fullName, textMaxW);
				int textCol = checked ? CubicStudioTheme.TEXT_PRIMARY : (hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
				g.text(this.font, shown, bx + 13, ry + 3, textCol, false);

				if (hovered && !shown.equals(fullName)) {
					g.setTooltipForNextFrame(this.font, Component.literal(fullName), mx, my);
				}
			}
		}
		g.disableScissor();

		if (maxScrollRows > 0) {
			CubicStudioTheme.drawScrollbar(
				g, px + pw - 7, py + 2, ph - 4,
				scrollRow, maxScrollRows, visRows,
				this.draggingChecklistPanel == panel
			);
		}
	}

	private boolean handleChecklistClick(MouseButtonEvent event) {
		if (!event.isLeftMouse()) {
			return false;
		}
		double mx = event.x();
		double my = event.y();
		for (BiomeChecklistPanel panel : this.checklistPanels) {
			int screenY = this.scrollList.viewportY() + panel.baseY() - this.scrollList.scrollY();
			if (mx < panel.x() || mx >= panel.x() + panel.w() || my < screenY || my >= screenY + panel.h()) {
				continue;
			}
			int maxScrollRows = checklistMaxScrollRows(panel);
			int barX = panel.x() + panel.w() - 9;
			if (maxScrollRows > 0 && mx >= barX) {
				int visRows = Math.max(1, (panel.h() - 4) / BIOME_ROW_H);
				int barY = screenY + 2;
				int barH = Math.max(8, panel.h() - 4);
				int thumbH = Math.max(16, Math.min(barH, (int) ((long) barH * visRows / ((long) visRows + maxScrollRows))));
				int scrollRow = getChecklistScroll(panel);
				int thumbY = barY + (int) Math.round(((double) scrollRow / maxScrollRows) * (barH - thumbH));
				this.draggingChecklistPanel = panel;
				if (my >= thumbY && my <= thumbY + thumbH) {
					this.checklistDragOffset = (int) Math.round(my - thumbY);
				} else {
					this.checklistDragOffset = thumbH / 2;
					updateChecklistScrollFromMouseY(panel, my, screenY);
				}
				return true;
			}

			int rightReserve = maxScrollRows > 0 ? 10 : 4;
			int contentW = Math.max(24, panel.w() - 6 - rightReserve);
			int colW = Math.max(20, contentW / panel.cols());
			int col = (int) ((mx - panel.x() - 4) / colW);
			int row = (int) ((my - screenY - 2) / BIOME_ROW_H);
			int visRows = Math.max(1, (panel.h() - 4) / BIOME_ROW_H);
			if (col < 0 || col >= panel.cols() || row < 0 || row >= visRows) {
				return true;
			}
			int idx = (getChecklistScroll(panel) + row) * panel.cols() + col;
			if (idx < 0 || idx >= this.allBiomes.size()) {
				return true;
			}
			Identifier biomeId = this.allBiomes.get(idx);
			if (panel.isLake()) {
				updateLake(panel.itemIndex(), lake -> {
					List<Identifier> updated = new ArrayList<>(lake.biomes());
					if (!updated.remove(biomeId)) {
						updated.add(biomeId);
					}
					return lake.withBiomes(updated);
				});
			} else {
				updateOre(panel.itemIndex(), ore -> {
					List<Identifier> updated = new ArrayList<>(ore.biomes());
					if (!updated.remove(biomeId)) {
						updated.add(biomeId);
					}
					return ore.toBuilder().biomes(updated).build();
				});
			}
			playUiClickSound();
			commitChange(false);
			return true;
		}
		return false;
	}

	private void updateChecklistScrollFromMouseY(BiomeChecklistPanel panel, double mouseY, int screenY) {
		int maxScrollRows = checklistMaxScrollRows(panel);
		if (maxScrollRows <= 0) {
			return;
		}
		int visRows = Math.max(1, (panel.h() - 4) / BIOME_ROW_H);
		int barY = screenY + 2;
		int barH = Math.max(8, panel.h() - 4);
		int thumbH = Math.max(16, Math.min(barH, (int) ((long) barH * visRows / ((long) visRows + maxScrollRows))));
		int span = Math.max(1, barH - thumbH);
		double ratio = Math.max(0.0, Math.min(1.0, (mouseY - this.checklistDragOffset - barY) / span));
		setChecklistScroll(panel, (int) Math.round(ratio * maxScrollRows));
	}

	// ---- Tab 0 Searchable Biome Dropdown Overlay ----

	private void toggleBiomeDropdown() {
		if (this.biomeDropdownOpen) {
			closeBiomeDropdown();
		} else {
			openBiomeDropdown();
		}
	}

	private void openBiomeDropdown() {
		if (this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			this.previewWidget.unfocusAllInputs();
		}
		this.biomeDropdownOpen = true;
		this.biomeDropdownScroll = 0;
		this.biomeDropdownQuery = "";
		rebuildFilteredDropdownBiomes();
		if (this.biomeDropdownSearchBox != null) {
			this.suppressDropdownResponder = true;
			try {
				this.biomeDropdownSearchBox.setValue("");
			} finally {
				this.suppressDropdownResponder = false;
			}
			this.biomeDropdownSearchBox.setVisible(true);
			syncBiomeDropdownSearchBoxBounds();
			setFocused(this.biomeDropdownSearchBox);
		}
	}

	private void closeBiomeDropdown() {
		this.biomeDropdownOpen = false;
		this.draggingDropdownScrollbar = false;
		if (this.biomeDropdownSearchBox != null) {
			this.biomeDropdownSearchBox.setVisible(false);
			if (getFocused() == this.biomeDropdownSearchBox) {
				setFocused(null);
			}
		}
	}

	private void onBiomeDropdownSearchChanged(String query) {
		if (this.suppressDropdownResponder) {
			return;
		}
		this.biomeDropdownQuery = query == null ? "" : query;
		this.biomeDropdownScroll = 0;
		rebuildFilteredDropdownBiomes();
	}

	private void rebuildFilteredDropdownBiomes() {
		this.filteredDropdownBiomes.clear();
		String q = this.biomeDropdownQuery == null ? "" : this.biomeDropdownQuery.trim().toLowerCase(Locale.ROOT);
		String allLabel = CubicStudioTheme.tr("field.biome_all").getString().toLowerCase(Locale.ROOT);
		this.dropdownIncludesAll = q.isEmpty() || allLabel.contains(q) || "all".contains(q);
		for (Identifier id : this.allBiomes) {
			if (q.isEmpty()) {
				this.filteredDropdownBiomes.add(id);
			} else {
				String raw = id.toString().toLowerCase(Locale.ROOT);
				String pretty = formatBiomeName(id.toString()).toLowerCase(Locale.ROOT);
				if (raw.contains(q) || pretty.contains(q)) {
					this.filteredDropdownBiomes.add(id);
				}
			}
		}
	}

	private int totalDropdownItems() {
		return (this.dropdownIncludesAll ? 1 : 0) + this.filteredDropdownBiomes.size();
	}

	private DropdownRect computeBiomeDropdownRect() {
		int triggerX = this.biomeTriggerRow != null ? this.biomeTriggerRow.controlX() : this.leftPaneX + 12;
		int triggerY = this.biomeTriggerRow != null ? this.biomeTriggerRow.controlY() : this.bodyTop + 40;
		int triggerW = this.biomeTriggerRow != null ? this.biomeTriggerRow.controlWidth() : 200;
		int triggerBottom = this.biomeTriggerRow != null ? this.biomeTriggerRow.controlBottom() : triggerY + BTN_H;

		int w = Math.max(184, Math.min(Math.max(220, triggerW), this.width - 16));
		int x = Math.max(8, Math.min(triggerX, this.width - w - 8));

		int items = totalDropdownItems();
		int visibleRows = Math.max(1, Math.min(10, Math.max(1, items)));
		int listH = visibleRows * DROPDOWN_ROW_H + 2;
		int h = DROPDOWN_SEARCH_H + listH + 4;

		int maxBottom = this.height - FOOTER_H - 4;
		int y = triggerBottom + 2;
		if (y + h > maxBottom) {
			int above = triggerY - h - 2;
			if (above >= HEADER_H + 2) {
				y = above;
			} else {
				y = Math.max(HEADER_H + 2, maxBottom - h);
			}
		}
		return new DropdownRect(x, y, w, h, y + DROPDOWN_SEARCH_H + 2, listH, visibleRows);
	}

	private void syncBiomeDropdownSearchBoxBounds() {
		if (this.biomeDropdownSearchBox == null) {
			return;
		}
		DropdownRect r = computeBiomeDropdownRect();
		this.biomeDropdownSearchBox.setRectangle(Math.max(40, r.w() - 16), 10, r.x() + 8, r.y() + 7);
	}

	private void selectBiomeDropdownItem(int itemIndex) {
		if (itemIndex < 0 || itemIndex >= totalDropdownItems()) {
			return;
		}
		if (this.dropdownIncludesAll && itemIndex == 0) {
			this.settings.biome = "";
		} else {
			int listIdx = this.dropdownIncludesAll ? itemIndex - 1 : itemIndex;
			if (listIdx >= 0 && listIdx < this.filteredDropdownBiomes.size()) {
				this.settings.biome = this.filteredDropdownBiomes.get(listIdx).toString();
			}
		}
		playUiClickSound();
		closeBiomeDropdown();
		commitChange(true);
	}

	private void renderBiomeDropdownOverlay(GuiGraphicsExtractor g) {
		DropdownRect r = computeBiomeDropdownRect();
		syncBiomeDropdownSearchBoxBounds();

		// Drop shadow + clean dark-glass popup surface
		g.fill(r.x() + 2, r.y() + 2, r.x() + r.w() + 2, r.y() + r.h() + 2, 0x66000000);
		CubicStudioTheme.drawRoundedRect(g, r.x(), r.y(), r.w(), r.h(), CubicStudioTheme.BG_POPUP, CubicStudioTheme.BORDER_ACTIVE);

		// Search input box frame
		int sx = r.x() + 4;
		int sy = r.y() + 3;
		int sw = r.w() - 8;
		int sh = DROPDOWN_SEARCH_H - 4;
		int sBorder = this.biomeDropdownSearchBox != null && this.biomeDropdownSearchBox.isFocused()
			? CubicStudioTheme.ACCENT_PRIMARY
			: CubicStudioTheme.BORDER_SUBTLE;
		CubicStudioTheme.drawRoundedRect(g, sx, sy, sw, sh, CubicStudioTheme.BG_INPUT, sBorder);
		if (this.biomeDropdownSearchBox != null) {
			this.biomeDropdownSearchBox.extractRenderState(g);
		}

		// Divider
		g.horizontalLine(r.x() + 2, r.x() + r.w() - 3, r.listY() - 1, CubicStudioTheme.BORDER_SUBTLE);

		int total = totalDropdownItems();
		int maxScroll = Math.max(0, total - r.visibleRows());
		this.biomeDropdownScroll = Math.max(0, Math.min(maxScroll, this.biomeDropdownScroll));
		int rightReserve = maxScroll > 0 ? 10 : 4;

		int mx = g.mouseX();
		int my = g.mouseY();
		g.enableScissor(r.x() + 1, r.listY(), r.x() + r.w() - rightReserve, r.listY() + r.listH());
		if (total == 0) {
			g.centeredText(this.font, "-", r.x() + r.w() / 2, r.listY() + 4, CubicStudioTheme.TEXT_MUTED);
		} else {
			for (int i = 0; i < r.visibleRows(); i++) {
				int idx = this.biomeDropdownScroll + i;
				if (idx < 0 || idx >= total) {
					break;
				}
				int ry = r.listY() + 1 + i * DROPDOWN_ROW_H;
				boolean isAll = this.dropdownIncludesAll && idx == 0;
				String idStr = isAll ? "" : this.filteredDropdownBiomes.get(this.dropdownIncludesAll ? idx - 1 : idx).toString();
				String label = isAll ? CubicStudioTheme.tr("field.biome_all").getString() : formatBiomeName(idStr);
				boolean selected = isAll
					? (this.settings.biome == null || this.settings.biome.isBlank())
					: idStr.equals(this.settings.biome);
				boolean hovered = mx >= r.x() + 2 && mx < r.x() + r.w() - rightReserve && my >= ry && my < ry + DROPDOWN_ROW_H;

				if (selected) {
					g.fill(r.x() + 2, ry, r.x() + r.w() - rightReserve, ry + DROPDOWN_ROW_H, CubicStudioTheme.ACCENT_PRIMARY_FILL);
					g.fill(r.x() + 2, ry + 1, r.x() + 4, ry + DROPDOWN_ROW_H - 1, CubicStudioTheme.ACCENT_PRIMARY);
				} else if (hovered) {
					g.fill(r.x() + 2, ry, r.x() + r.w() - rightReserve, ry + DROPDOWN_ROW_H, CubicStudioTheme.BG_CONTROL_HOVER);
				}
				if (hovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				}

				int textMaxW = Math.max(20, r.w() - rightReserve - 12);
				String shown = CubicStudioTheme.ellipsis(this.font, label, textMaxW);
				int col = selected ? CubicStudioTheme.ACCENT_PRIMARY_HOVER
					: (hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
				g.text(this.font, shown, r.x() + 8, ry + 3, col, false);

				if (hovered && !shown.equals(label)) {
					g.setTooltipForNextFrame(this.font, Component.literal(label), mx, my);
				}
			}
		}
		g.disableScissor();

		if (maxScroll > 0) {
			CubicStudioTheme.drawScrollbar(
				g, r.x() + r.w() - 7, r.listY() + 1, r.listH() - 2,
				this.biomeDropdownScroll, maxScroll, r.visibleRows(),
				this.draggingDropdownScrollbar
			);
		}
	}

	private boolean handleBiomeDropdownClick(MouseButtonEvent event, boolean doubleClick) {
		DropdownRect r = computeBiomeDropdownRect();
		double mx = event.x();
		double my = event.y();
		if (mx < r.x() || mx >= r.x() + r.w() || my < r.y() || my >= r.y() + r.h()) {
			closeBiomeDropdown();
			return true;
		}
		// Click inside search input
		if (my < r.listY()) {
			if (this.biomeDropdownSearchBox != null) {
				syncBiomeDropdownSearchBoxBounds();
				setFocused(this.biomeDropdownSearchBox);
				double cx = Math.max(this.biomeDropdownSearchBox.getX(), Math.min(this.biomeDropdownSearchBox.getRight() - 1, mx));
				double cy = Math.max(this.biomeDropdownSearchBox.getY(), Math.min(this.biomeDropdownSearchBox.getBottom() - 1, my));
				this.biomeDropdownSearchBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			}
			return true;
		}

		int total = totalDropdownItems();
		int maxScroll = Math.max(0, total - r.visibleRows());
		if (maxScroll > 0 && event.isLeftMouse() && mx >= r.x() + r.w() - 10) {
			int barY = r.listY() + 1;
			int barH = Math.max(8, r.listH() - 2);
			int thumbH = Math.max(16, Math.min(barH, (int) ((long) barH * r.visibleRows() / ((long) r.visibleRows() + maxScroll))));
			int thumbY = barY + (int) Math.round(((double) this.biomeDropdownScroll / maxScroll) * (barH - thumbH));
			this.draggingDropdownScrollbar = true;
			if (my >= thumbY && my <= thumbY + thumbH) {
				this.dropdownDragOffset = (int) Math.round(my - thumbY);
			} else {
				this.dropdownDragOffset = thumbH / 2;
				updateDropdownScrollFromMouseY(r, my);
			}
			return true;
		}

		if (event.isLeftMouse()) {
			int row = (int) ((my - r.listY() - 1) / DROPDOWN_ROW_H);
			if (row >= 0 && row < r.visibleRows()) {
				selectBiomeDropdownItem(this.biomeDropdownScroll + row);
			}
		}
		return true;
	}

	private void updateDropdownScrollFromMouseY(DropdownRect r, double mouseY) {
		int maxScroll = Math.max(0, totalDropdownItems() - r.visibleRows());
		if (maxScroll <= 0) {
			return;
		}
		int barY = r.listY() + 1;
		int barH = Math.max(8, r.listH() - 2);
		int thumbH = Math.max(16, Math.min(barH, (int) ((long) barH * r.visibleRows() / ((long) r.visibleRows() + maxScroll))));
		int span = Math.max(1, barH - thumbH);
		double ratio = Math.max(0.0, Math.min(1.0, (mouseY - this.dropdownDragOffset - barY) / span));
		this.biomeDropdownScroll = (int) Math.round(ratio * maxScroll);
	}

	// ---- Rendering ----

	@Override
	public void extractBackground(@NonNull GuiGraphicsExtractor g) {
		// Rendered directly in extractRenderState via CubicStudioTheme.drawBackdrop.
	}

	@Override
	public void extractRenderState(@NonNull GuiGraphicsExtractor g) {
		syncDynamicFooterState();
		CubicStudioTheme.drawBackdrop(g, this.width, this.height);

		// 1. Left Pane: Search bar + smoothly scrollable parameter cards
		if (this.leftPaneVisible) {
			CubicStudioTheme.drawPanel(g, this.leftPaneX, this.bodyTop, this.leftPaneW, this.bodyH);

			int searchBorder = this.searchBox != null && this.searchBox.isFocused()
				? CubicStudioTheme.ACCENT_PRIMARY
				: CubicStudioTheme.BORDER_SUBTLE;
			CubicStudioTheme.drawRoundedRect(
				g, this.searchFrameX, this.searchFrameY, this.searchFrameW, this.searchFrameH,
				CubicStudioTheme.BG_INPUT, searchBorder
			);
			if (this.searchBox != null && this.searchBox.isVisible()) {
				this.searchBox.extractRenderState(g);
			}
			if (this.clearSearchBtn != null && this.clearSearchBtn.isVisible()) {
				this.clearSearchBtn.extractRenderState(g);
			}

			this.scrollList.render(g, this.font);
			if (this.scrollList.widgets().isEmpty() && !currentSearchQuery().isEmpty()) {
				g.centeredText(
					this.font,
					CubicStudioTheme.ellipsis(this.font, currentSearchQuery(), Math.max(40, this.scrollList.viewportWidth() - 24)),
					this.scrollList.viewportX() + this.scrollList.viewportWidth() / 2,
					this.scrollList.viewportY() + 24,
					CubicStudioTheme.TEXT_MUTED
				);
			}
		}

		// 2. Right Pane: Persistent Live TerrainPreviewWidget
		if (this.rightPaneVisible && this.previewWidget != null) {
			this.previewWidget.extractRenderState(g);
		}

		// 3. Top Header Bar (Minimalist translucent glass strip — clear top-right above Row 2 toolbar)
		g.fill(0, 0, this.width, HEADER_H, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, HEADER_H - 1, CubicStudioTheme.BORDER_SUBTLE);

		int totalMod = this.settings.countDifferencesFrom(this.defaults);
		Component modBadgeComp = totalMod > 0 ? CubicStudioTheme.tr("status.modified_count", totalMod) : null;
		int badgeReserve = modBadgeComp != null ? (this.font.width(modBadgeComp) + 16) : 0;
		int availTitleArea = Math.max(36, this.headerTitleMaxRight - this.outerPad);
		boolean showModBadge = modBadgeComp != null && availTitleArea > badgeReserve + 48;
		int titleMaxW = Math.max(28, availTitleArea - (showModBadge ? badgeReserve : 0));
		String shownTitle = CubicStudioTheme.ellipsis(this.font, getTitle().getString(), titleMaxW);
		g.text(this.font, shownTitle, this.outerPad, 10, CubicStudioTheme.TEXT_PRIMARY);
		if (showModBadge) {
			int badgeX = this.outerPad + this.font.width(shownTitle) + 8;
			CubicStudioTheme.drawBadge(
				g, this.font, modBadgeComp, badgeX, 7,
				CubicStudioTheme.ACCENT_MODIFIED_FILL, CubicStudioTheme.ACCENT_MODIFIED
			);
		}

		// 4. Bottom Footer Bar
		int footerTop = this.height - FOOTER_H;
		g.fill(0, footerTop, this.width, this.height, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, footerTop, CubicStudioTheme.BORDER_SUBTLE);

		// Render header & footer chrome buttons (excluding searchBox/clearSearchBtn already rendered inside left pane)
		for (AbstractWidget widget : this.chromeWidgets) {
			if (widget != this.searchBox && widget != this.clearSearchBtn && widget.isVisible()) {
				widget.extractRenderState(g);
			}
		}

		// Center footer status indicator
		int statusAvailW = this.footerStatusRight - this.footerStatusLeft;
		if (statusAvailW >= 48) {
			boolean invalid = hasInvalidInputs();
			boolean unsaved = hasUnsavedChanges();
			Component statusComp = null;
			int statusColor = CubicStudioTheme.TEXT_MUTED;
			int dotColor = 0;
			if (invalid) {
				statusComp = CubicStudioTheme.tr("warning.invalid_fields");
				statusColor = CubicStudioTheme.ACCENT_ERROR;
				dotColor = CubicStudioTheme.ACCENT_ERROR;
			} else if (unsaved) {
				statusComp = CubicStudioTheme.tr("status.unsaved_changes");
				statusColor = CubicStudioTheme.ACCENT_MODIFIED;
				dotColor = CubicStudioTheme.ACCENT_MODIFIED;
			} else if (totalMod == 0) {
				statusComp = CubicStudioTheme.tr("status.default_state");
				statusColor = CubicStudioTheme.TEXT_MUTED;
			}
			if (statusComp != null) {
				String full = statusComp.getString();
				int textBudget = statusAvailW - (dotColor != 0 ? 10 : 0);
				String shown = CubicStudioTheme.ellipsis(this.font, full, Math.max(12, textBudget));
				int textW = this.font.width(shown);
				int totalW = textW + (dotColor != 0 ? 8 : 0);
				int sx = this.footerStatusLeft + Math.max(0, (statusAvailW - totalW) / 2);
				int sy = footerTop + (FOOTER_H - 8) / 2;
				if (dotColor != 0) {
					g.fill(sx, sy + 2, sx + 4, sy + 6, dotColor);
					sx += 8;
				}
				g.text(this.font, shown, sx, sy, statusColor, false);

				int mx = g.mouseX();
				int my = g.mouseY();
				if (!shown.equals(full) && mx >= this.footerStatusLeft && mx < this.footerStatusRight && my >= footerTop) {
					g.setTooltipForNextFrame(this.font, statusComp, mx, my);
				}
			}
		}

		// 5. Searchable Biome Dropdown Overlay (floats above everything)
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			renderBiomeDropdownOverlay(g);
		}

		// 6. Discard Confirmation Overlay Strip (topmost)
		if (this.discardPromptVisible) {
			renderDiscardConfirmationOverlay(g);
		}
	}

	private void renderDiscardConfirmationOverlay(GuiGraphicsExtractor g) {
		g.fill(0, HEADER_H, this.width, this.height - FOOTER_H, CubicStudioTheme.BG_OVERLAY);

		int bx = this.discardBannerX;
		int by = this.discardBannerY;
		int bw = this.discardBannerW;
		int bh = this.discardBannerH;

		g.fill(bx + 1, by + bh, bx + bw, by + bh + 2, 0x66000000);
		g.fill(bx, by, bx + bw, by + bh, CubicStudioTheme.BG_POPUP);
		g.fill(bx, by, bx + bw, by + bh, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_MODIFIED, 0x22));
		g.outline(bx, by, bw, bh, CubicStudioTheme.ACCENT_MODIFIED);
		g.fill(bx, by, bx + 3, by + bh, CubicStudioTheme.ACCENT_MODIFIED);

		int diffs = this.settings.countDifferencesFrom(this.history.openedSnapshot());
		Component prompt = diffs > 0
			? CubicStudioTheme.tr("warning.discard_prompt", diffs)
			: CubicStudioTheme.tr("warning.discard_prompt_generic");
		int textRight = this.keepEditingBtn != null ? this.keepEditingBtn.getX() - 8 : bx + bw - 8;
		int textAvail = Math.max(24, textRight - (bx + 10));
		String shown = CubicStudioTheme.ellipsis(this.font, prompt.getString(), textAvail);
		g.text(this.font, shown, bx + 10, by + (bh - 8) / 2, CubicStudioTheme.TEXT_PRIMARY);

		if (this.keepEditingBtn != null) {
			this.keepEditingBtn.extractRenderState(g);
		}
		if (this.discardConfirmBtn != null) {
			this.discardConfirmBtn.extractRenderState(g);
		}
	}

	// ---- Input Handling ----

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public boolean isInputCaptured() {
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			return this.previewWidget.capturesInput();
		}
		return super.isInputCaptured();
	}

	@Override
	public void onClose() {
		requestCancel();
	}

	private boolean isTextBoxFocused() {
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			return true;
		}
		GuiEventListener focused = getFocused();
		return focused instanceof EditBox || focused instanceof StudioSeedField;
	}

	@Override
	public boolean keyPressed(@NonNull KeyEvent event) {
		// 1. Discard confirmation modal captures ESC and focus cycling first
		if (this.discardPromptVisible) {
			if (event.isEscape()) {
				hideDiscardPrompt();
				return true;
			}
			if (event.isCycleFocus() || event.isLeft() || event.isRight()) {
				setFocused(getFocused() == this.discardConfirmBtn ? this.keepEditingBtn : this.discardConfirmBtn);
				return true;
			}
			if (getFocused() == this.keepEditingBtn && this.keepEditingBtn != null && this.keepEditingBtn.keyPressed(event)) {
				return true;
			}
			if (getFocused() == this.discardConfirmBtn && this.discardConfirmBtn != null && this.discardConfirmBtn.keyPressed(event)) {
				return true;
			}
			return true;
		}

		// 2. Searchable biome dropdown captures keyboard while open
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			if (event.isEscape()) {
				closeBiomeDropdown();
				return true;
			}
			if (event.isConfirmation()) {
				if (totalDropdownItems() > 0) {
					selectBiomeDropdownItem(this.biomeDropdownScroll);
				}
				return true;
			}
			if (event.isDown()) {
				int maxS = Math.max(0, totalDropdownItems() - computeBiomeDropdownRect().visibleRows());
				this.biomeDropdownScroll = Math.min(maxS, this.biomeDropdownScroll + 1);
				return true;
			}
			if (event.isUp()) {
				this.biomeDropdownScroll = Math.max(0, this.biomeDropdownScroll - 1);
				return true;
			}
			if (this.biomeDropdownSearchBox != null && this.biomeDropdownSearchBox.keyPressed(event)) {
				return true;
			}
			return true;
		}

		// 3. ESC: unfocus preview seed/XYZ inputs or cancel active slider inline edit first, otherwise safe cancel flow
		if (event.isEscape()) {
			if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
				if (this.previewWidget.isSeedInputFocused() && !this.previewWidget.isSeedInvalid()) {
					commitPendingSeedChange();
				}
				this.previewWidget.unfocusAllInputs();
				if (getFocused() == this.previewWidget) {
					setFocused(null);
				}
				return true;
			}
			if (getFocused() instanceof StudioSeedField) {
				setFocused(null);
				return true;
			}
			for (CubicGuiWidgets.StudioSlider slider : this.activeSliders) {
				if (slider.isInlineEditing()) {
					slider.cancelInlineEdit();
					return true;
				}
			}
			requestCancel();
			return true;
		}

		// 4. Direct BigInteger seed & X/Y/Z coordinate inputs inside TerrainPreviewWidget
		boolean wasPreviewSeedFocused = this.rightPaneVisible
			&& this.previewWidget != null
			&& this.previewWidget.isSeedInputFocused();
		boolean wasPreviewInputFocused = this.rightPaneVisible
			&& this.previewWidget != null
			&& this.previewWidget.isAnyInputFocused();
		if (wasPreviewInputFocused) {
			if (wasPreviewSeedFocused && event.isConfirmation()) {
				if (!this.previewWidget.isSeedInvalid()) {
					commitPendingSeedChange();
					this.previewWidget.unfocusAllInputs();
					if (getFocused() == this.previewWidget) {
						setFocused(null);
					}
				}
				return true;
			}
			if (this.previewWidget.keyPressed(event)) {
				if (!this.previewWidget.isAnyInputFocused() && getFocused() == this.previewWidget) {
					setFocused(null);
				}
				return true;
			}
		}

		// 5. Undo / Redo keyboard shortcuts (Ctrl+Z, Ctrl+Y, Ctrl+Shift+Z) — never hijack while editing text boxes
		if (!isTextBoxFocused() && event.hasControlDownWithQuirk() && !event.hasAltDown()) {
			int sc = event.shortcutKey();
			if (sc == InputConstants.KEYCODE_Z) {
				if (event.hasShiftDown()) {
					performRedo();
				} else {
					performUndo();
				}
				return true;
			}
			if (sc == InputConstants.KEYCODE_Y && !event.hasShiftDown()) {
				performRedo();
				return true;
			}
		}

		boolean handled = super.keyPressed(event);
		if (wasPreviewSeedFocused && this.previewWidget != null && !this.previewWidget.isSeedInputFocused() && !this.previewWidget.isSeedInvalid()) {
			commitPendingSeedChange();
		}
		return handled;
	}

	@Override
	public boolean charTyped(@NonNull CharacterEvent event) {
		if (this.discardPromptVisible) {
			return true;
		}
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			return this.biomeDropdownSearchBox != null && this.biomeDropdownSearchBox.charTyped(event);
		}
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			return this.previewWidget.charTyped(event);
		}
		return super.charTyped(event);
	}

	@Override
	public boolean preeditUpdated(PreeditEvent event) {
		if (this.discardPromptVisible) {
			return true;
		}
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			return this.biomeDropdownSearchBox != null && this.biomeDropdownSearchBox.preeditUpdated(event);
		}
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			return this.previewWidget.preeditUpdated(event);
		}
		return super.preeditUpdated(event);
	}

	@Override
	public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		// 1. Discard confirmation overlay intercepts all clicks
		if (this.discardPromptVisible) {
			if (this.keepEditingBtn != null && this.keepEditingBtn.mouseClicked(event, doubleClick)) {
				return true;
			}
			if (this.discardConfirmBtn != null && this.discardConfirmBtn.mouseClicked(event, doubleClick)) {
				return true;
			}
			return true;
		}

		// 2. Searchable biome dropdown intercepts clicks while open
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			return handleBiomeDropdownClick(event, doubleClick);
		}

		boolean wasPreviewSeedFocused = this.rightPaneVisible
			&& this.previewWidget != null
			&& this.previewWidget.isSeedInputFocused();
		boolean wasPreviewAnyInputFocused = this.rightPaneVisible
			&& this.previewWidget != null
			&& this.previewWidget.isAnyInputFocused();

		// 3. Header, tabs, search bar, and footer chrome widgets
		for (AbstractWidget widget : new ArrayList<>(this.chromeWidgets)) {
			if (!widget.isVisible()) {
				continue;
			}
			GuiEventListener prevFocus = getFocused();
			if (widget.mouseClicked(event, doubleClick)) {
				blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
				if (getFocused() == prevFocus && children().contains(widget) && widget.shouldTakeFocusAfterInteraction()) {
					setFocused(widget);
					if (event.isLeftMouse()) {
						setDragging(true);
					}
				}
				return true;
			}
		}

		// Clicking anywhere inside the padded dark search input frame focuses searchBox
		if (this.leftPaneVisible && this.searchBox != null && this.searchBox.isVisible() && event.isLeftMouse()
			&& mx >= this.searchFrameX && mx < this.searchFrameX + this.searchFrameW
			&& my >= this.searchFrameY && my < this.searchFrameY + this.searchFrameH) {
			blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
			double cx = Math.max(this.searchBox.getX(), Math.min(this.searchBox.getRight() - 1, mx));
			double cy = Math.max(this.searchBox.getY(), Math.min(this.searchBox.getBottom() - 1, my));
			setFocused(this.searchBox);
			this.searchBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			setDragging(true);
			return true;
		}

		// 4. Live TerrainPreviewWidget (supports BOTH left-drag orbit/pan AND right-drag pan/rotate!)
		TerrainPreviewWidget targetPreview = this.previewWidget;
		if (this.rightPaneVisible && targetPreview != null && targetPreview.isMouseOver(mx, my)) {
			GuiEventListener prevFocus = getFocused();
			if (targetPreview.mouseClicked(event, doubleClick)) {
				if (wasPreviewSeedFocused && !targetPreview.isSeedInputFocused() && !targetPreview.isSeedInvalid()) {
					commitPendingSeedChange();
				}
				if (this.previewWidget == targetPreview && getFocused() == prevFocus && children().contains(targetPreview)) {
					setFocused(targetPreview);
					if (event.isLeftMouse() || event.isRightMouse()) {
						setDragging(true);
						this.draggingPreview = true;
					}
				}
				return true;
			}
			if (wasPreviewSeedFocused && !targetPreview.isSeedInputFocused() && !targetPreview.isSeedInvalid()) {
				commitPendingSeedChange();
			}
		}

		// 5. Left pane smooth scroll list (scrollbar, inline biome checklists, and scissored widgets)
		if (this.leftPaneVisible) {
			if (this.scrollList.mouseClicked(event)) {
				blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
				this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
				return true;
			}
			if (this.scrollList.isInsideViewport(mx, my)) {
				if (handleChecklistClick(event)) {
					blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
					return true;
				}
				for (AbstractWidget widget : new ArrayList<>(this.scrollList.widgets())) {
					if (!widget.isVisible()) {
						continue;
					}
					GuiEventListener prevFocus = getFocused();
					if (widget.mouseClicked(event, doubleClick)) {
						blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
						if (getFocused() == prevFocus && children().contains(widget) && widget.shouldTakeFocusAfterInteraction()) {
							setFocused(widget);
							if (event.isLeftMouse()) {
								setDragging(true);
							}
						}
						return true;
					}
				}
			}
		}

		// Clicking empty background blurs any active preview seed/XYZ input, inline slider edit, or number field
		blurPreviewInputs(wasPreviewSeedFocused, wasPreviewAnyInputFocused);
		GuiEventListener focused = getFocused();
		if (focused != null) {
			setFocused(null);
		}
		return false;
	}

	private void blurPreviewInputs(boolean wasPreviewSeedFocused, boolean wasPreviewAnyInputFocused) {
		if (wasPreviewAnyInputFocused && this.previewWidget != null && this.previewWidget.isAnyInputFocused()) {
			if (wasPreviewSeedFocused && this.previewWidget.isSeedInputFocused() && !this.previewWidget.isSeedInvalid()) {
				commitPendingSeedChange();
			}
			this.previewWidget.unfocusAllInputs();
		}
	}

	@Override
	public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
		if (this.discardPromptVisible) {
			return true;
		}
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			if (this.draggingDropdownScrollbar) {
				updateDropdownScrollFromMouseY(computeBiomeDropdownRect(), event.y());
				return true;
			}
			if (this.biomeDropdownSearchBox != null) {
				return this.biomeDropdownSearchBox.mouseDragged(event, dx, dy);
			}
			return true;
		}
		if (this.draggingPreview && this.previewWidget != null && (event.isLeftMouse() || event.isRightMouse())) {
			return this.previewWidget.mouseDragged(event, dx, dy);
		}
		if (this.scrollList.isDraggingScrollbar()) {
			this.scrollList.mouseDragged(event);
			this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
			return true;
		}
		if (this.draggingChecklistPanel != null) {
			int screenY = this.scrollList.viewportY() + this.draggingChecklistPanel.baseY() - this.scrollList.scrollY();
			updateChecklistScrollFromMouseY(this.draggingChecklistPanel, event.y(), screenY);
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(@NonNull MouseButtonEvent event) {
		if (this.draggingDropdownScrollbar) {
			this.draggingDropdownScrollbar = false;
			return true;
		}
		if (this.draggingPreview) {
			this.draggingPreview = false;
			setDragging(false);
			if (this.previewWidget != null) {
				return this.previewWidget.mouseReleased(event);
			}
			return true;
		}
		if (this.scrollList.mouseReleased(event)) {
			this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
			return true;
		}
		if (this.draggingChecklistPanel != null) {
			this.draggingChecklistPanel = null;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.discardPromptVisible) {
			return true;
		}
		if (this.pageIndex == 0 && this.biomeDropdownOpen) {
			DropdownRect r = computeBiomeDropdownRect();
			int maxS = Math.max(0, totalDropdownItems() - r.visibleRows());
			this.biomeDropdownScroll = Math.max(0, Math.min(maxS, this.biomeDropdownScroll - (int) Math.signum(scrollY) * 2));
			return true;
		}
		if (this.rightPaneVisible && this.previewWidget != null && this.previewWidget.isMouseOver(mouseX, mouseY)) {
			return this.previewWidget.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
		}
		if (this.leftPaneVisible && this.scrollList.isInsideViewport(mouseX, mouseY)) {
			for (BiomeChecklistPanel panel : this.checklistPanels) {
				int screenY = this.scrollList.viewportY() + panel.baseY() - this.scrollList.scrollY();
				if (mouseX >= panel.x() && mouseX < panel.x() + panel.w()
					&& mouseY >= screenY && mouseY < screenY + panel.h()) {
					int maxRows = checklistMaxScrollRows(panel);
					if (maxRows > 0) {
						int cur = getChecklistScroll(panel);
						int next = Math.max(0, Math.min(maxRows, cur - (int) Math.signum(scrollY) * 2));
						if (next != cur) {
							setChecklistScroll(panel, next);
							return true;
						}
					}
					break;
				}
			}
			// Smooth scroll without rebuilding widgets (preserves focus and invalid input text)
			if (this.scrollList.mouseScrolled(mouseX, mouseY, scrollY)) {
				this.pageScrollY[this.pageIndex] = this.scrollList.scrollY();
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	// ---- Formatting & Localization Helpers ----

	private void playUiClickSound() {
		if (this.minecraft != null && this.minecraft.getSoundManager() != null) {
			this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK));
		}
	}

	private Component formatCurrentBiomeLabel() {
		if (this.settings.biome == null || this.settings.biome.isBlank()) {
			return CubicStudioTheme.tr("field.biome_all");
		}
		return Component.literal(formatBiomeName(this.settings.biome));
	}

	private static Component generatorModeLabel(GeneratorMode mode) {
		return switch (mode) {
			case CLASSIC_CUBIC -> CubicStudioTheme.tr("mode.generator.classic_cubic");
			case MODERN_NOISE_ROUTER -> CubicStudioTheme.tr("mode.generator.modern_noise_router");
			case HYBRID -> CubicStudioTheme.tr("mode.generator.hybrid");
		};
	}

	private static Component farLandsModeLabel(FarLandsMode mode) {
		return switch (mode) {
			case OFF -> CubicStudioTheme.tr("mode.far_lands.off");
			case INDEV_20100223 -> CubicStudioTheme.tr("mode.far_lands.indev_20100223");
			case INFDEV_20100227 -> CubicStudioTheme.tr("mode.far_lands.infdev_20100227");
			case INFDEV_20100327 -> CubicStudioTheme.tr("mode.far_lands.infdev_20100327");
			case BETA_1_7_3 -> CubicStudioTheme.tr("mode.far_lands.beta_1_7_3");
			case BETA_1_8 -> CubicStudioTheme.tr("mode.far_lands.beta_1_8");
			case RELEASE_1_18_2 -> CubicStudioTheme.tr("mode.far_lands.release_1_18_2");
		};
	}

	private static Component oreDistributionLabel(OreConfig.Distribution dist) {
		return dist == OreConfig.Distribution.PERIODIC_GAUSS
			? CubicStudioTheme.tr("field.ore.distribution.periodic_gauss")
			: CubicStudioTheme.tr("field.ore.distribution.uniform");
	}

	private static Component lakeModeLabel(LakeConfig.BiomeSelectMode mode) {
		return mode == LakeConfig.BiomeSelectMode.INCLUDE
			? CubicStudioTheme.tr("field.lake.mode.include")
			: CubicStudioTheme.tr("field.lake.mode.exclude");
	}

	private static Component labelFromFormatKey(String key) {
		String raw = CubicStudioTheme.tr(key, "").getString().trim();
		while (!raw.isEmpty()) {
			char tail = raw.charAt(raw.length() - 1);
			if (tail == ':' || tail == '\uFF1A' || Character.isWhitespace(tail)) {
				raw = raw.substring(0, raw.length() - 1);
			} else {
				break;
			}
		}
		return Component.literal(raw);
	}

	private static String formatBiomeName(String idText) {
		int colon = idText.indexOf(':');
		String path = colon >= 0 ? idText.substring(colon + 1) : idText;
		String[] parts = path.split("_");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return sb.toString();
	}

	// ---- Minimalist Dark-Glass Full-Width Setting Row (Cycle / Dropdown) ----

	/**
	 * Spacious Sodium / Modern UI style full-width setting row with a clean label, an interactive
	 * value control pill, modified dot, and inline reset button. Automatically switches between
	 * single-line ({@code Label | Control}) and 2-line stacked layout so long option names never
	 * truncate with {@code "..."}.
	 */
	private final class StudioSettingRow extends AbstractWidget {
		private static final int RESET_SIZE = 15;
		private static final int STACKED_LABEL_H = 13;

		private final Supplier<Component> valueSupplier;
		private final BooleanSupplier modifiedSupplier;
		private final boolean stacked;
		private final int preferredControlW;
		private final boolean dropdownChevron;
		private final Runnable onActivate;
		private final Runnable onReset;

		private StudioSettingRow(
			int x,
			int y,
			int width,
			int height,
			Component label,
			Supplier<Component> valueSupplier,
			BooleanSupplier modifiedSupplier,
			boolean stacked,
			int preferredControlW,
			boolean dropdownChevron,
			Runnable onActivate,
			Runnable onReset
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.valueSupplier = valueSupplier;
			this.modifiedSupplier = modifiedSupplier;
			this.stacked = stacked;
			this.preferredControlW = preferredControlW;
			this.dropdownChevron = dropdownChevron;
			this.onActivate = onActivate;
			this.onReset = onReset;
		}

		private boolean isModified() {
			return this.modifiedSupplier != null && this.modifiedSupplier.getAsBoolean();
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 1;
		}

		private int resetY() {
			return controlY() + (controlHeight() - RESET_SIZE) / 2;
		}

		private boolean isInResetZone(double mx, double my) {
			if (!isModified() || this.onReset == null) {
				return false;
			}
			int rx = resetX();
			int ry = resetY();
			return mx >= rx && mx < rx + RESET_SIZE && my >= ry && my < ry + RESET_SIZE;
		}

		int controlY() {
			return this.stacked ? getY() + STACKED_LABEL_H : getY() + 1;
		}

		int controlHeight() {
			return this.stacked ? Math.max(18, getHeight() - STACKED_LABEL_H) : Math.max(18, getHeight() - 2);
		}

		int controlBottom() {
			return controlY() + controlHeight();
		}

		int controlRight() {
			return (isModified() && this.onReset != null) ? resetX() - 4 : getX() + getWidth();
		}

		private String currentValueText() {
			Component val = this.valueSupplier != null ? this.valueSupplier.get() : null;
			return val != null ? val.getString() : "";
		}

		int controlX() {
			if (this.stacked) {
				return getX();
			}
			int labelW = CustomCubicCustomizeScreen.this.font.width(getMessage()) + (isModified() ? 15 : 8);
			int maxStart = Math.max(getX() + 48, getX() + labelW + 10);
			int liveNeededW = CustomCubicCustomizeScreen.this.font.width(currentValueText())
				+ 18 + (this.dropdownChevron ? 14 : 0);
			int desiredW = Math.max(Math.max(this.preferredControlW, liveNeededW), (controlRight() - getX()) * 56 / 100);
			return Math.max(maxStart, controlRight() - desiredW);
		}

		int controlWidth() {
			return Math.max(48, controlRight() - controlX());
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int mx = g.mouseX();
			int my = g.mouseY();
			boolean modified = isModified();
			boolean showReset = modified && this.onReset != null;
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			int cx = controlX();
			int cy = controlY();
			int cw = controlWidth();
			int ch = controlHeight();
			boolean pillHovered = this.isHovered && !resetHovered && mx >= cx && mx < cx + cw && my >= cy && my < cy + ch;

			if (this.isHovered) {
				if (!this.active) {
					g.requestCursor(CursorTypes.NOT_ALLOWED);
				} else if (resetHovered || pillHovered || this.isHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				}
			}

			// Label with subtle amber modified dot
			int lx = x + 1;
			int labelY = this.stacked ? y + 1 : y + (getHeight() - 8) / 2;
			if (modified) {
				g.fill(lx, labelY + 2, lx + 4, labelY + 6, CubicStudioTheme.ACCENT_MODIFIED);
				lx += 7;
			}
			String fullLabel = getMessage().getString();
			int labelAvail = this.stacked
				? Math.max(24, (getX() + getWidth()) - lx - 2)
				: Math.max(24, cx - lx - 8);
			String shownLabel = CubicStudioTheme.ellipsis(CustomCubicCustomizeScreen.this.font, fullLabel, labelAvail);
			boolean labelTruncated = !shownLabel.equals(fullLabel);
			int labelCol = !this.active ? CubicStudioTheme.TEXT_MUTED
				: (isFocused() || this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
			g.text(CustomCubicCustomizeScreen.this.font, shownLabel, lx, labelY, labelCol, false);

			// Clean dark-glass interactive value pill
			boolean rowActiveHover = pillHovered || (this.isHovered && !resetHovered);
			int fill = !this.active ? CubicStudioTheme.BG_PANEL
				: (rowActiveHover ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL);
			int border = isFocused() && this.active ? CubicStudioTheme.ACCENT_PRIMARY
				: (rowActiveHover && this.active ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
			CubicStudioTheme.drawRoundedRect(g, cx, cy, cw, ch, fill, border);

			String fullValue = currentValueText();
			int chevronReserve = this.dropdownChevron ? 14 : 0;
			int valPad = 8;
			int valAvail = Math.max(16, cw - valPad * 2 - chevronReserve);
			String shownValue = CubicStudioTheme.ellipsis(CustomCubicCustomizeScreen.this.font, fullValue, valAvail);
			boolean valueTruncated = !shownValue.equals(fullValue);
			int valCol = !this.active ? CubicStudioTheme.TEXT_MUTED : CubicStudioTheme.TEXT_PRIMARY;
			int textY = cy + (ch - 8) / 2;
			g.text(CustomCubicCustomizeScreen.this.font, shownValue, cx + valPad, textY, valCol, false);

			if (this.dropdownChevron) {
				g.text(
					CustomCubicCustomizeScreen.this.font, "\u25BE",
					cx + cw - 11, textY,
					pillHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY,
					false
				);
			}

			// Inline reset pill when modified
			if (showReset) {
				int rx = resetX();
				int ry = resetY();
				int rBg = resetHovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL;
				int rBorder = resetHovered ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.BORDER_SUBTLE;
				int rFg = resetHovered ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.TEXT_SECONDARY;
				CubicStudioTheme.drawRoundedRect(g, rx, ry, RESET_SIZE, RESET_SIZE, rBg, rBorder);
				int gw = CustomCubicCustomizeScreen.this.font.width(CubicStudioTheme.RESET_GLYPH);
				g.text(
					CustomCubicCustomizeScreen.this.font, CubicStudioTheme.RESET_GLYPH,
					rx + (RESET_SIZE - gw) / 2, ry + (RESET_SIZE - 8) / 2, rFg, false
				);
			}

			if (this.isHovered) {
				if (resetHovered) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (valueTruncated) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, Component.literal(fullValue), mx, my);
				} else if (labelTruncated) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, getMessage(), mx, my);
				}
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !isMouseOver(event.x(), event.y())) {
				return false;
			}
			if (event.isRightMouse() && isModified() && this.onReset != null) {
				playUiClickSound();
				this.onReset.run();
				return true;
			}
			if (!event.isLeftMouse()) {
				return false;
			}
			if (isInResetZone(event.x(), event.y())) {
				playUiClickSound();
				this.onReset.run();
				return true;
			}
			playUiClickSound();
			if (this.onActivate != null) {
				this.onActivate.run();
			}
			return true;
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playUiClickSound();
				if (this.onActivate != null) {
					this.onActivate.run();
				}
				return true;
			}
			return false;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	// ---- Tab 0 BigInteger World Seed Input Widget ----

	/**
	 * Spacious dark-glass input row for arbitrary-precision {@link BigSeed} strings.
	 * Automatically adapts between inline and 2-line stacked layout so the label never truncates,
	 * and moves cleanly with {@link CubicGuiWidgets.SmoothScrollList} without losing focus or invalid text.
	 */
	private final class StudioSeedField extends AbstractWidget {
		private static final int RESET_SIZE = 15;
		private static final int STACKED_LABEL_H = 13;

		private final EditBox innerBox;
		private final boolean stacked;
		private final Consumer<String> onValidChange;
		private final Runnable onCommit;
		private boolean suppressResponder;

		private String lastValidRaw;
		private String committedRaw;
		private BigSeed resolvedSeed;
		private boolean invalid;
		private Component errorTooltip;

		private StudioSeedField(
			int x,
			int y,
			int width,
			int height,
			Component label,
			boolean stacked,
			String initialSeed,
			Consumer<String> onValidChange,
			Runnable onCommit
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.stacked = stacked;
			this.onValidChange = onValidChange;
			this.onCommit = onCommit;

			this.innerBox = new EditBox(CustomCubicCustomizeScreen.this.font, x, y, Math.max(40, width / 2), 10, getMessage());
			this.innerBox.setBordered(false);
			this.innerBox.setMaxLength(4096);
			this.innerBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			this.innerBox.setHint(CubicStudioTheme.tr("preview.seed_placeholder"));
			this.innerBox.setResponder(this::onTextChanged);

			this.lastValidRaw = "";
			this.committedRaw = "";
			setSeedTextSilently(initialSeed);
		}

		boolean isInvalid() {
			return this.invalid;
		}

		void setSeedTextSilently(String raw) {
			String safe = raw == null ? "" : raw.trim();
			SettingsValidation.ValidationResult<BigSeed> res = BigSeed.validate(safe);
			if (res.valid()) {
				this.lastValidRaw = safe;
				this.committedRaw = safe;
				this.resolvedSeed = res.value();
				this.invalid = false;
				this.errorTooltip = null;
			} else {
				this.resolvedSeed = null;
				this.invalid = true;
				String key = res.fullTranslationKey();
				this.errorTooltip = key != null
					? Component.translatable(key, res.errorArgs())
					: Component.literal(res.fallbackDetail() != null ? res.fallbackDetail() : "Invalid seed");
			}
			this.suppressResponder = true;
			try {
				if (!this.innerBox.getValue().equals(safe)) {
					this.innerBox.setValue(safe);
				}
				this.innerBox.setTextColor(this.invalid ? 0xFFFCA5A5 : CubicStudioTheme.TEXT_PRIMARY);
			} finally {
				this.suppressResponder = false;
			}
			syncInnerBoxBounds();
		}

		void restoreLastValid() {
			setSeedTextSilently(this.lastValidRaw);
		}

		private boolean isModified() {
			return !this.lastValidRaw.isEmpty();
		}

		private boolean showsResetControl() {
			return isModified() || this.invalid || !this.innerBox.getValue().isBlank();
		}

		private int inputY() {
			return this.stacked ? getY() + STACKED_LABEL_H : getY() + 1;
		}

		private int inputH() {
			return this.stacked ? Math.max(18, getHeight() - STACKED_LABEL_H) : Math.max(18, getHeight() - 2);
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 1;
		}

		private int resetY() {
			return inputY() + (inputH() - RESET_SIZE) / 2;
		}

		private int boxRight() {
			return showsResetControl() ? resetX() - 4 : getX() + getWidth();
		}

		private int boxX() {
			if (this.stacked) {
				return getX();
			}
			int labelW = CustomCubicCustomizeScreen.this.font.width(getMessage()) + 16;
			int desired = Math.min(boxRight() - 120, getX() + labelW + 8);
			return Math.max(getX() + 54, desired);
		}

		private int bitBadgeWidth(int boxW) {
			if (this.invalid || this.resolvedSeed == null || !this.resolvedSeed.exceedsLong() || boxW < 105) {
				return 0;
			}
			String txt = this.resolvedSeed.bitLength() + "b";
			return Math.min(38, CustomCubicCustomizeScreen.this.font.width(txt) + 8);
		}

		private boolean isInResetZone(double mx, double my) {
			if (!showsResetControl()) {
				return false;
			}
			int rx = resetX();
			int ry = resetY();
			return mx >= rx && mx < rx + RESET_SIZE && my >= ry && my < ry + RESET_SIZE;
		}

		private void syncInnerBoxBounds() {
			int bx = boxX();
			int by = inputY();
			int bh = inputH();
			int bw = Math.max(24, boxRight() - bx);
			int badgeW = bitBadgeWidth(bw);
			int innerW = Math.max(16, bw - 10 - (badgeW > 0 ? badgeW + 3 : 0));
			this.innerBox.setRectangle(innerW, 10, bx + 5, by + (bh - 8) / 2);
		}

		private void onTextChanged(String text) {
			if (this.suppressResponder) {
				return;
			}
			String trimmed = text == null ? "" : text.trim();
			SettingsValidation.ValidationResult<BigSeed> result = BigSeed.validate(trimmed);
			if (!result.valid()) {
				this.invalid = true;
				String key = result.fullTranslationKey();
				this.errorTooltip = key != null
					? Component.translatable(key, result.errorArgs())
					: Component.literal(result.fallbackDetail() != null ? result.fallbackDetail() : "Invalid seed");
				this.innerBox.setTextColor(0xFFFCA5A5);
				syncInnerBoxBounds();
				return;
			}
			this.invalid = false;
			this.errorTooltip = null;
			this.resolvedSeed = result.value();
			this.lastValidRaw = trimmed;
			this.innerBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			syncInnerBoxBounds();
			if (this.onValidChange != null) {
				this.onValidChange.accept(trimmed);
			}
		}

		private void commitIfChanged() {
			if (this.invalid || this.onCommit == null) {
				return;
			}
			if (!Objects.equals(this.lastValidRaw, this.committedRaw)) {
				this.committedRaw = this.lastValidRaw;
				this.onCommit.run();
			}
		}

		private void resetToDefault() {
			boolean changed = !this.lastValidRaw.isEmpty() || this.invalid || !this.innerBox.getValue().isEmpty();
			this.lastValidRaw = "";
			this.committedRaw = "";
			this.resolvedSeed = null;
			this.invalid = false;
			this.errorTooltip = null;
			this.suppressResponder = true;
			try {
				this.innerBox.setValue("");
				this.innerBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			} finally {
				this.suppressResponder = false;
			}
			syncInnerBoxBounds();
			if (this.onValidChange != null) {
				this.onValidChange.accept("");
			}
			if (changed && this.onCommit != null) {
				this.onCommit.run();
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			syncInnerBoxBounds();
			int x = getX();
			int y = getY();
			int h = getHeight();
			int mx = g.mouseX();
			int my = g.mouseY();
			boolean err = this.invalid;
			boolean modified = isModified();
			boolean showReset = showsResetControl();
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			int bx = boxX();
			int by = inputY();
			int bh = inputH();
			int br = boxRight();
			int bw = Math.max(24, br - bx);
			boolean boxHovered = this.isHovered && mx >= bx && mx < br && my >= by && my < by + bh;
			int badgeW = bitBadgeWidth(bw);
			int badgeX = br - badgeW - 3;
			int badgeY = by + 3;
			int badgeH = Math.max(10, bh - 6);
			boolean badgeHovered = badgeW > 0 && this.isHovered && mx >= badgeX && mx < badgeX + badgeW && my >= badgeY && my < badgeY + badgeH;

			if (this.isHovered) {
				if (!this.active) {
					g.requestCursor(CursorTypes.NOT_ALLOWED);
				} else if (resetHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				} else if (boxHovered && !badgeHovered) {
					g.requestCursor(CursorTypes.IBEAM);
				}
			}

			// Label with subtle amber modified / red error dot
			int lx = x + 1;
			int labelY = this.stacked ? y + 1 : y + (h - 8) / 2;
			if (err || modified) {
				int dotColor = err ? CubicStudioTheme.ACCENT_ERROR : CubicStudioTheme.ACCENT_MODIFIED;
				g.fill(lx, labelY + 2, lx + 4, labelY + 6, dotColor);
				lx += 7;
			}
			String fullLabel = getMessage().getString();
			int labelAvail = this.stacked
				? Math.max(24, (x + getWidth()) - lx - 2)
				: Math.max(24, bx - lx - 8);
			String shownLabel = CubicStudioTheme.ellipsis(CustomCubicCustomizeScreen.this.font, fullLabel, labelAvail);
			boolean labelTruncated = !shownLabel.equals(fullLabel);
			int labelColor = !this.active ? CubicStudioTheme.TEXT_MUTED
				: (isFocused() || this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
			g.text(CustomCubicCustomizeScreen.this.font, shownLabel, lx, labelY, labelColor, false);

			// Inset dark-glass input box
			int border = err ? CubicStudioTheme.ACCENT_ERROR
				: (isFocused() ? CubicStudioTheme.ACCENT_PRIMARY
				: (boxHovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE));
			CubicStudioTheme.drawRoundedRect(g, bx, by, bw, bh, CubicStudioTheme.BG_INPUT, border);
			if (err) {
				g.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, CubicStudioTheme.ACCENT_ERROR_FILL);
			}
			this.innerBox.active = this.active;
			this.innerBox.extractRenderState(g);

			if (badgeW > 0 && this.resolvedSeed != null) {
				CubicStudioTheme.drawRoundedRect(
					g, badgeX, badgeY, badgeW, badgeH,
					CubicStudioTheme.ACCENT_PRIMARY_FILL,
					CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x88)
				);
				String txt = this.resolvedSeed.bitLength() + "b";
				g.centeredText(
					CustomCubicCustomizeScreen.this.font, txt,
					badgeX + badgeW / 2, badgeY + (badgeH - 8) / 2,
					CubicStudioTheme.ACCENT_PRIMARY_HOVER
				);
			}

			if (showReset) {
				int rx = resetX();
				int ry = resetY();
				int rBg = resetHovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL;
				int rBorder = resetHovered ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.BORDER_SUBTLE;
				int rFg = resetHovered ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.TEXT_SECONDARY;
				CubicStudioTheme.drawRoundedRect(g, rx, ry, RESET_SIZE, RESET_SIZE, rBg, rBorder);
				int gw = CustomCubicCustomizeScreen.this.font.width(CubicStudioTheme.RESET_GLYPH);
				g.text(
					CustomCubicCustomizeScreen.this.font,
					CubicStudioTheme.RESET_GLYPH,
					rx + (RESET_SIZE - gw) / 2,
					ry + (RESET_SIZE - 8) / 2,
					rFg,
					false
				);
			}

			if (this.isHovered) {
				if (resetHovered) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (err && this.errorTooltip != null) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, this.errorTooltip, mx, my);
				} else if (badgeHovered && this.resolvedSeed != null) {
					g.setTooltipForNextFrame(
						CustomCubicCustomizeScreen.this.font,
						CubicStudioTheme.tr("preview.seed_bits", this.resolvedSeed.bitLength()),
						mx, my
					);
				} else if (boxHovered) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, CubicStudioTheme.tr("preview.seed_hint"), mx, my);
				} else if (labelTruncated) {
					g.setTooltipForNextFrame(CustomCubicCustomizeScreen.this.font, getMessage(), mx, my);
				}
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !isMouseOver(event.x(), event.y())) {
				return false;
			}
			if (event.isRightMouse() && showsResetControl()) {
				playUiClickSound();
				resetToDefault();
				return true;
			}
			if (!event.isLeftMouse()) {
				return false;
			}
			if (isInResetZone(event.x(), event.y())) {
				playUiClickSound();
				resetToDefault();
				return true;
			}
			syncInnerBoxBounds();
			super.setFocused(true);
			this.innerBox.setFocused(true);
			if (event.x() >= boxX() && event.x() < boxRight() && event.y() >= inputY() && event.y() < inputY() + inputH()) {
				double cx = Math.max(this.innerBox.getX(), Math.min(this.innerBox.getRight() - 1, event.x()));
				double cy = Math.max(this.innerBox.getY(), Math.min(this.innerBox.getBottom() - 1, event.y()));
				this.innerBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			} else {
				this.innerBox.moveCursorToEnd(false);
			}
			return true;
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			if (this.active) {
				this.innerBox.mouseDragged(event, dx, dy);
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (!this.active || !isFocused()) {
				return false;
			}
			if (event.isConfirmation()) {
				commitIfChanged();
				return true;
			}
			return this.innerBox.keyPressed(event);
		}

		@Override
		public boolean charTyped(CharacterEvent event) {
			return this.active && isFocused() && this.innerBox.charTyped(event);
		}

		@Override
		public boolean preeditUpdated(PreeditEvent event) {
			return this.active && isFocused() && this.innerBox.preeditUpdated(event);
		}

		@Override
		public boolean capturesInput() {
			return this.innerBox.capturesInput();
		}

		@Override
		public void setFocused(boolean focused) {
			boolean wasFocused = isFocused();
			super.setFocused(focused);
			if (this.innerBox.isFocused() != focused) {
				this.innerBox.setFocused(focused);
			}
			if (wasFocused && !focused) {
				commitIfChanged();
			}
		}

		@Override
		public void setX(int x) {
			super.setX(x);
			syncInnerBoxBounds();
		}

		@Override
		public void setY(int y) {
			super.setY(y);
			syncInnerBoxBounds();
		}

		@Override
		public void setWidth(int width) {
			super.setWidth(width);
			syncInnerBoxBounds();
		}

		@Override
		public void setHeight(int height) {
			super.setHeight(height);
			syncInnerBoxBounds();
		}

		@Override
		public void setSize(int width, int height) {
			super.setSize(width, height);
			syncInnerBoxBounds();
		}

		@Override
		public void setRectangle(int width, int height, int x, int y) {
			super.setRectangle(width, height, x, y);
			syncInnerBoxBounds();
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}
}
