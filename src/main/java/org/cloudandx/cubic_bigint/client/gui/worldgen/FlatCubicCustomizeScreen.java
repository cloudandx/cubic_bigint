package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.worldgen.CubicWorldPresets;
import org.cloudandx.cubic_bigint.worldgen.config.BlockStateStringCodec;
import org.cloudandx.cubic_bigint.worldgen.config.FlatCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsHistory;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;
import org.jspecify.annotations.NonNull;

/**
 * Minimalist dark-glass split-pane workbench for Flat Cubic world customization, combining a smooth-scrolling
 * layer editor, undo/redo snapshot history, searchable biome dropdown, and a live vertical geological cutaway.
 */
public final class FlatCubicCustomizeScreen extends Screen {
	private static final int HEADER_H = 30;
	private static final int PRESET_BAR_H = 24;
	private static final int BOTTOM_BAR_H = 32;
	private static final int WARNING_BANNER_H = 22;
	private static final int LAYER_CARD_H = 56;
	private static final int LAYER_CARD_GAP = 7;
	private static final int DROPDOWN_ROW_H = 18;

	private final CreateWorldScreen parent;
	private final List<Identifier> allBiomes = new ArrayList<>();
	private final SettingsHistory<FlatCubicSettings> history;
	private FlatCubicSettings settings;

	// Layout geometry
	private int margin;
	private int leftX;
	private int leftW;
	private int rightX;
	private int rightW;
	private int bodyTop;
	private int bodyBottom;
	private int previewPlotX;
	private int previewPlotY;
	private int previewPlotW;
	private int previewPlotH;

	// Header & preset controls
	private CubicGuiWidgets.StudioButton undoBtn;
	private CubicGuiWidgets.StudioButton redoBtn;
	private CubicGuiWidgets.StudioButton revertBtn;
	private CubicGuiWidgets.StudioButton resetAllBtn;
	private final List<PresetChip> presetChips = new ArrayList<>();

	// Warning bar controls (shown above scroll list without rebuilding widgets)
	private CubicGuiWidgets.StudioButton restoreDefaultsBtn;
	private CubicGuiWidgets.StudioButton fixAllInvertedBtn;

	// Bottom bar & discard confirmation controls
	private CubicGuiWidgets.StudioButton cancelBtn;
	private CubicGuiWidgets.StudioButton doneBtn;
	private CubicGuiWidgets.StudioButton keepEditingBtn;
	private CubicGuiWidgets.StudioButton confirmDiscardBtn;
	private boolean confirmingDiscard;
	private boolean suppressHistoryCommits;

	// Left pane smooth scroll list & dynamic bindings
	private final CubicGuiWidgets.SmoothScrollList scrollList = new CubicGuiWidgets.SmoothScrollList(0, 0, 100, 100);
	private int savedScrollY;
	private CubicGuiWidgets.StudioButton biomeButton;
	private final List<LayerRowBinding> layerRows = new ArrayList<>();

	// Searchable biome dropdown overlay
	private boolean biomeDropdownOpen;
	private EditBox biomeSearchBox;
	private String biomeSearchQuery = "";
	private final List<Identifier> filteredBiomes = new ArrayList<>();
	private int biomeDropdownScroll;
	private int dropdownX;
	private int dropdownY;
	private int dropdownW;
	private int dropdownH;
	private boolean draggingDropdownScrollbar;
	private int dropdownDragOffset;

	// Right pane live geological cutaway preview state
	private CubicGuiWidgets.StudioButton resetViewBtn;
	private double cutawayZoom = 1.0;
	private double cutawayPanPx = 0.0;
	private boolean draggingCutaway;
	private int hoveredLayerIndex = -1;
	private boolean lastPreviewLogCompressed;

	private record PresetChip(CubicGuiWidgets.StudioButton button, FlatCubicSettings sample) {
	}

	private record LayerRowBinding(
		int layerIndex,
		int cardX,
		int cardW,
		int fromBaseX,
		int fieldRowW,
		CubicGuiWidgets.StudioNumberField fromField,
		CubicGuiWidgets.StudioNumberField toField,
		CubicGuiWidgets.StudioButton swapBtn
	) {
	}

	private record VisualBand(long fromY, long toY, BlockState state, int layerIndex) {
		boolean isAir() {
			return this.state.isAir();
		}

		BigInteger thickness() {
			return BigInteger.valueOf(this.toY).subtract(BigInteger.valueOf(this.fromY)).add(BigInteger.ONE);
		}
	}

	private record RenderedBand(VisualBand band, int yTop, int yBottom) {
	}

	public FlatCubicCustomizeScreen(
		CreateWorldScreen parent,
		WorldCreationContext context,
		FlatCubicSettings initialSettings
	) {
		super(CubicStudioTheme.tr("title.flat_cubic"));
		this.parent = parent;
		FlatCubicSettings opened = initialSettings != null ? initialSettings.copy() : FlatCubicSettings.defaults();
		this.history = new SettingsHistory<>(opened, FlatCubicSettings.defaults(), FlatCubicSettings::copy);
		this.settings = this.history.current();

		Registry<Biome> biomeRegistry = context.worldgenLoadContext().lookupOrThrow(Registries.BIOME);
		biomeRegistry.keySet().stream()
			.sorted(Comparator.comparing(Identifier::toString))
			.forEach(this.allBiomes::add);
		refilterBiomes("");
	}

	@Override
	protected void init() {
		this.savedScrollY = this.scrollList.scrollY();
		this.presetChips.clear();
		this.layerRows.clear();
		this.scrollList.clear();
		this.biomeDropdownOpen = false;
		this.draggingDropdownScrollbar = false;
		this.draggingCutaway = false;

		this.margin = this.width >= 720 ? 12 : (this.width >= 540 ? 8 : 6);
		int paneGap = this.width >= 560 ? 10 : 6;
		int innerW = Math.max(200, this.width - this.margin * 2);

		this.rightW = this.width >= 560
			? Math.max(180, (int) Math.round(innerW * 0.40))
			: Math.max(128, (int) Math.round(innerW * 0.34));
		this.leftW = Math.max(180, innerW - this.rightW - paneGap);
		this.rightW = Math.max(100, innerW - this.leftW - paneGap);
		this.leftX = this.margin;
		this.rightX = this.leftX + this.leftW + paneGap;

		this.bodyTop = HEADER_H + PRESET_BAR_H + 8;
		this.bodyBottom = this.height - BOTTOM_BAR_H - 6;

		initHeaderButtons();
		initPresetStrip();
		initWarningButtons();
		initLeftScrollPane();
		initPreviewHeader();
		initBottomBar();
		initBiomeSearchBox();

		this.scrollList.setScrollY(this.savedScrollY);
		syncDynamicUiState();
	}

	private void initHeaderButtons() {
		int btnH = 20;
		int btnY = (HEADER_H - btnH) / 2;
		int gap = 4;

		Component resetLabel = CubicStudioTheme.tr("action.reset_all");
		Component revertLabel = CubicStudioTheme.tr("action.revert_opened");
		Component redoLabel = CubicStudioTheme.tr("action.redo");
		Component undoLabel = CubicStudioTheme.tr("action.undo");

		int pad = this.width < 520 ? 18 : 20;
		int resetW = Math.max(58, this.font.width(resetLabel) + pad);
		int revertW = Math.max(48, this.font.width(revertLabel) + pad);
		int redoW = Math.max(44, this.font.width(redoLabel) + pad);
		int undoW = Math.max(44, this.font.width(undoLabel) + pad);

		int titleReserve = Math.min(this.font.width(getTitle()) + 20, this.width / 2);
		int maxCluster = Math.max(140, this.width - this.margin * 2 - titleReserve);
		int rawTotal = resetW + revertW + redoW + undoW + gap * 3;
		if (rawTotal > maxCluster) {
			double scale = (double) Math.max(100, maxCluster - gap * 3) / (resetW + revertW + redoW + undoW);
			resetW = Math.max(36, (int) Math.floor(resetW * scale));
			revertW = Math.max(34, (int) Math.floor(revertW * scale));
			redoW = Math.max(32, (int) Math.floor(redoW * scale));
			undoW = Math.max(32, (int) Math.floor(undoW * scale));
		}

		int rx = this.width - this.margin;

		rx -= resetW;
		this.resetAllBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, resetW, btnH, this.font, resetLabel, CubicGuiWidgets.StudioButton.Variant.GHOST, this::performResetAll
		).tooltip(resetLabel));

		rx -= gap + revertW;
		this.revertBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, revertW, btnH, this.font, revertLabel, CubicGuiWidgets.StudioButton.Variant.GHOST, this::performRevert
		).tooltip(revertLabel));

		rx -= gap + redoW;
		this.redoBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, redoW, btnH, this.font, redoLabel, CubicGuiWidgets.StudioButton.Variant.GHOST, this::performRedo
		).tooltip(Component.literal(redoLabel.getString() + " (Ctrl+Y)")));

		rx -= gap + undoW;
		this.undoBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			rx, btnY, undoW, btnH, this.font, undoLabel, CubicGuiWidgets.StudioButton.Variant.GHOST, this::performUndo
		).tooltip(Component.literal(undoLabel.getString() + " (Ctrl+Z)")));
	}

	private void initPresetStrip() {
		Map<String, FlatCubicSettings> presets = FlatCubicSettings.builtInPresets();
		int count = presets.size();
		if (count == 0) {
			return;
		}
		int barY = HEADER_H + 4;
		int gap = 5;
		int totalW = this.width - this.margin * 2;

		List<Map.Entry<String, FlatCubicSettings>> entries = new ArrayList<>(presets.entrySet());
		Component[] labels = new Component[count];
		int[] desired = new int[count];
		int pad = this.width < 520 ? 18 : 20;
		int sumDesired = 0;
		for (int i = 0; i < count; i++) {
			labels[i] = localizedPresetName(entries.get(i).getKey());
			desired[i] = Math.max(46, this.font.width(labels[i]) + pad);
			sumDesired += desired[i];
		}

		int avail = Math.max(count * 40, totalW - gap * (count - 1));
		int[] widths = new int[count];
		int used = 0;
		if (sumDesired <= avail) {
			int extra = (avail - sumDesired) / count;
			for (int i = 0; i < count; i++) {
				widths[i] = desired[i] + extra;
				used += widths[i];
			}
		} else {
			for (int i = 0; i < count; i++) {
				widths[i] = Math.max(40, (int) Math.floor((double) desired[i] * avail / sumDesired));
				used += widths[i];
			}
		}
		widths[count - 1] = Math.max(40, widths[count - 1] + (avail - used));

		int cx = this.margin;
		for (int i = 0; i < count; i++) {
			FlatCubicSettings sample = entries.get(i).getValue().copy();
			CubicGuiWidgets.StudioButton chip = addRenderableWidget(new CubicGuiWidgets.StudioButton(
				cx, barY, widths[i], 19, this.font, labels[i], CubicGuiWidgets.StudioButton.Variant.SECONDARY,
				() -> applyPreset(sample)
			).tooltip(labels[i]));
			this.presetChips.add(new PresetChip(chip, sample));
			cx += widths[i] + gap;
		}
	}

	private void initWarningButtons() {
		Component restoreLabel = CubicStudioTheme.tr("action.restore_defaults");
		int restoreW = Math.min(Math.max(84, this.font.width(restoreLabel) + 18), Math.max(78, this.leftW - 24));
		this.restoreDefaultsBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.leftX + this.leftW - restoreW - 4, this.bodyTop + 3, restoreW, 16, this.font,
			restoreLabel, CubicGuiWidgets.StudioButton.Variant.WARNING, this::performResetAll
		));

		Component fixLabel = CubicStudioTheme.tr("action.fix_all_inverted");
		int fixW = Math.min(Math.max(88, this.font.width(fixLabel) + 18), Math.max(80, this.leftW - 24));
		this.fixAllInvertedBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.leftX + this.leftW - fixW - 4, this.bodyTop + 3, fixW, 16, this.font,
			fixLabel, CubicGuiWidgets.StudioButton.Variant.WARNING, () -> {
				clearFocus();
				if (this.settings.fixInvertedLayers() > 0) {
					commitHistory();
					rebuildKeepingScroll();
				}
			}
		));
	}

	private void initLeftScrollPane() {
		int pad = 6;
		int contentX = this.leftX + pad;
		int contentW = Math.max(120, this.leftW - pad * 2 - 8);
		int y = 4;

		// World & Biome section
		this.scrollList.addSectionHeader(CubicStudioTheme.tr("section.flat_world"), contentX, y, contentW);
		y += 16;

		int worldCardH = 48;
		this.scrollList.addCard(contentX, y, contentW, worldCardH, 0);

		int innerX = contentX + 6;
		int innerW = Math.max(80, contentW - 12);
		this.biomeButton = new CubicGuiWidgets.StudioButton(
			innerX, 0, innerW, 18, this.font, formatBiomeButtonLabel(),
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::toggleBiomeDropdown
		).centered(false);
		addScrollWidget(this.biomeButton, y + 4);

		CubicGuiWidgets.StudioToggle structuresToggle = new CubicGuiWidgets.StudioToggle(
			innerX, 0, innerW, 18, this.font, CubicStudioTheme.tr("field.generate_structures"),
			false,
			() -> this.settings.generateStructures,
			v -> this.settings.generateStructures = v
		).onCommit(this::commitHistory);
		addScrollWidget(structuresToggle, y + 26);
		y += worldCardH + 10;

		// Block Layers section header + Add Layer button
		Component addLabel = CubicStudioTheme.tr("action.add_layer");
		int addBtnW = Math.min(Math.max(78, this.font.width(addLabel) + 18), Math.max(72, contentW / 2));
		int headerW = Math.max(40, contentW - addBtnW - 8);
		this.scrollList.addSectionHeader(CubicStudioTheme.tr("section.flat_layers"), contentX, y + 2, headerW);

		CubicGuiWidgets.StudioButton addLayerBtn = new CubicGuiWidgets.StudioButton(
			contentX + contentW - addBtnW, 0, addBtnW, 18, this.font, addLabel,
			CubicGuiWidgets.StudioButton.Variant.PRIMARY, this::addNewLayer
		);
		addScrollWidget(addLayerBtn, y);
		y += 24;

		// Layer cards ordered from top of stack (size - 1) down to bottom (0) to match vertical geological cutaway
		int totalLayers = this.settings.layers.size();
		for (int visualRow = 0; visualRow < totalLayers; visualRow++) {
			final int idx = totalLayers - 1 - visualRow;
			FlatCubicSettings.Layer layer = this.settings.layers.get(idx);
			int cardBaseY = y;

			this.scrollList.addCustomPainter(cardBaseY, LAYER_CARD_H, (g, screenY, scrollY) ->
				renderLayerCardChrome(g, idx, contentX, screenY, contentW, LAYER_CARD_H)
			);

			// Row 1: Block icon button on left, Up / Down / Delete buttons on right
			CubicGuiWidgets.BlockIconButton blockBtn = new CubicGuiWidgets.BlockIconButton(
				contentX + 6, 0, 22, this.font, layer.blockState(), () -> openBlockPickerForLayer(idx)
			);
			addScrollWidget(blockBtn, cardBaseY + 4);

			int actionBtnSize = 18;
			int actionGap = 2;
			int rightEdge = contentX + contentW - 5;

			int delX = rightEdge - actionBtnSize;
			CubicGuiWidgets.StudioButton delBtn = new CubicGuiWidgets.StudioButton(
				delX, 0, actionBtnSize, actionBtnSize, this.font, Component.literal("\u00D7"),
				CubicGuiWidgets.StudioButton.Variant.DANGER, () -> deleteLayer(idx)
			).tooltip(CubicStudioTheme.tr("action.delete"));
			addScrollWidget(delBtn, cardBaseY + 6);

			int downX = delX - actionGap - actionBtnSize;
			CubicGuiWidgets.StudioButton downBtn = new CubicGuiWidgets.StudioButton(
				downX, 0, actionBtnSize, actionBtnSize, this.font, Component.literal("v"),
				CubicGuiWidgets.StudioButton.Variant.GHOST, () -> moveLayer(idx, -1)
			).active(idx > 0).tooltip(CubicStudioTheme.tr("action.move_down"));
			addScrollWidget(downBtn, cardBaseY + 6);

			int upX = downX - actionGap - actionBtnSize;
			CubicGuiWidgets.StudioButton upBtn = new CubicGuiWidgets.StudioButton(
				upX, 0, actionBtnSize, actionBtnSize, this.font, Component.literal("^"),
				CubicGuiWidgets.StudioButton.Variant.GHOST, () -> moveLayer(idx, 1)
			).active(idx < totalLayers - 1).tooltip(CubicStudioTheme.tr("action.move_up"));
			addScrollWidget(upBtn, cardBaseY + 6);

			// Row 2: From Y + To Y validated long inputs + contextual Swap button
			int fieldRowX = contentX + 6;
			int fieldRowW = Math.max(100, contentW - 12);
			int fieldGap = 4;
			int halfW = Math.max(46, (fieldRowW - fieldGap) / 2);

			Component fromLabel = this.leftW >= 250 ? CubicStudioTheme.tr("field.flat.from_y") : Component.literal("Y1");
			Component toLabel = this.leftW >= 250 ? CubicStudioTheme.tr("field.flat.to_y") : Component.literal("Y2");

			CubicGuiWidgets.StudioNumberField fromField = CubicGuiWidgets.StudioNumberField.forLong(
				fieldRowX, 0, halfW, 18, this.font, fromLabel,
				layer.fromY(), layer.fromY(), Long.MIN_VALUE, Long.MAX_VALUE,
				val -> onLayerBoundChanged(idx, val, true),
				this::commitHistory
			).showResetButton(false).tooltip(CubicStudioTheme.tr("field.flat.from_y"));

			CubicGuiWidgets.StudioNumberField toField = CubicGuiWidgets.StudioNumberField.forLong(
				fieldRowX + halfW + fieldGap, 0, fieldRowW - halfW - fieldGap, 18, this.font, toLabel,
				layer.toY(), layer.toY(), Long.MIN_VALUE, Long.MAX_VALUE,
				val -> onLayerBoundChanged(idx, val, false),
				this::commitHistory
			).showResetButton(false).tooltip(CubicStudioTheme.tr("field.flat.to_y"));

			Component swapLabel = CubicStudioTheme.tr("action.swap");
			int swapW = Math.max(44, this.font.width(swapLabel) + 18);
			CubicGuiWidgets.StudioButton swapBtn = new CubicGuiWidgets.StudioButton(
				fieldRowX + fieldRowW - swapW, 0, swapW, 18, this.font, swapLabel,
				CubicGuiWidgets.StudioButton.Variant.WARNING, () -> swapLayerBounds(idx)
			).tooltip(swapLabel);

			addScrollWidget(fromField, cardBaseY + 32);
			addScrollWidget(toField, cardBaseY + 32);
			addScrollWidget(swapBtn, cardBaseY + 32);

			this.layerRows.add(new LayerRowBinding(idx, contentX, contentW, fieldRowX, fieldRowW, fromField, toField, swapBtn));
			y += LAYER_CARD_H + LAYER_CARD_GAP;
		}

		this.scrollList.setContentHeight(y + 8);
	}

	private void initPreviewHeader() {
		Component resetViewLabel = CubicStudioTheme.tr("action.reset_view");
		int btnW = Math.min(Math.max(64, this.font.width(resetViewLabel) + 18), Math.max(54, this.rightW - 16));
		this.resetViewBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.rightX + this.rightW - btnW - 5, this.bodyTop + 3, btnW, 17, this.font,
			resetViewLabel, CubicGuiWidgets.StudioButton.Variant.GHOST, this::resetCutawayView
		).tooltip(resetViewLabel));

		this.previewPlotX = this.rightX + 5;
		this.previewPlotY = this.bodyTop + 25;
		this.previewPlotW = Math.max(40, this.rightW - 10);
		this.previewPlotH = Math.max(40, this.bodyBottom - this.previewPlotY - 5);
	}

	private void initBottomBar() {
		int barY = this.height - BOTTOM_BAR_H;
		int btnH = 20;
		int btnY = barY + (BOTTOM_BAR_H - btnH) / 2;
		int gap = 8;

		Component doneLabel = CubicStudioTheme.tr("action.done");
		Component cancelLabel = CubicStudioTheme.tr("action.cancel");
		int doneW = Math.max(76, this.font.width(doneLabel) + 24);
		int cancelW = Math.max(72, this.font.width(cancelLabel) + 22);

		this.doneBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.width - this.margin - doneW, btnY, doneW, btnH, this.font,
			doneLabel, CubicGuiWidgets.StudioButton.Variant.PRIMARY, this::applyAndClose
		));

		this.cancelBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.doneBtn.getX() - gap - cancelW, btnY, cancelW, btnH, this.font,
			cancelLabel, CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::requestCancel
		));

		// Inline discard confirmation buttons (shown only when confirmingDiscard is active)
		Component discardLabel = CubicStudioTheme.tr("action.discard_confirm");
		Component keepLabel = CubicStudioTheme.tr("action.keep_editing");
		int discardW = Math.max(88, this.font.width(discardLabel) + 18);
		int keepW = Math.max(82, this.font.width(keepLabel) + 18);

		this.confirmDiscardBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.width - this.margin - discardW, btnY, discardW, btnH, this.font,
			discardLabel, CubicGuiWidgets.StudioButton.Variant.DANGER, this::discardAndClose
		));
		this.keepEditingBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.confirmDiscardBtn.getX() - gap - keepW, btnY, keepW, btnH, this.font,
			keepLabel, CubicGuiWidgets.StudioButton.Variant.SECONDARY, () -> {
				this.confirmingDiscard = false;
				syncDynamicUiState();
			}
		));
	}

	private void initBiomeSearchBox() {
		this.biomeSearchBox = new EditBox(this.font, 0, 0, 100, 12, CubicStudioTheme.tr("search.biomes"));
		this.biomeSearchBox.setBordered(false);
		this.biomeSearchBox.setMaxLength(96);
		this.biomeSearchBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		this.biomeSearchBox.setHint(CubicStudioTheme.tr("search.biomes"));
		this.biomeSearchBox.setValue(this.biomeSearchQuery);
		this.biomeSearchBox.setResponder(query -> {
			this.biomeSearchQuery = query == null ? "" : query;
			refilterBiomes(this.biomeSearchQuery);
			this.biomeDropdownScroll = 0;
		});
		this.biomeSearchBox.setVisible(false);
		addWidget(this.biomeSearchBox);
	}

	private <T extends AbstractWidget> T addScrollWidget(T widget, int baseY) {
		addWidget(widget);
		return this.scrollList.addWidget(widget, baseY);
	}

	// ---- Actions & State Synchronization ----

	private void syncDynamicUiState() {
		boolean emptyLayers = this.settings.layers.isEmpty();
		boolean hasInverted = this.settings.hasInvertedLayers();
		boolean showBanner = emptyLayers || hasInverted;

		if (this.restoreDefaultsBtn != null) {
			this.restoreDefaultsBtn.setVisible(emptyLayers);
			this.restoreDefaultsBtn.active = emptyLayers;
			if (this.restoreDefaultsBtn.getY() != this.bodyTop + 3) {
				this.restoreDefaultsBtn.setY(this.bodyTop + 3);
			}
		}
		if (this.fixAllInvertedBtn != null) {
			this.fixAllInvertedBtn.setVisible(!emptyLayers && hasInverted);
			this.fixAllInvertedBtn.active = !emptyLayers && hasInverted;
			if (this.fixAllInvertedBtn.getY() != this.bodyTop + 3) {
				this.fixAllInvertedBtn.setY(this.bodyTop + 3);
			}
		}

		int listTop = this.bodyTop + (showBanner ? WARNING_BANNER_H + 4 : 2);
		int listH = Math.max(24, this.bodyBottom - listTop - 2);
		int listX = this.leftX + 1;
		int listW = Math.max(40, this.leftW - 2);
		if (this.scrollList.viewportX() != listX
			|| this.scrollList.viewportY() != listTop
			|| this.scrollList.viewportWidth() != listW
			|| this.scrollList.viewportHeight() != listH) {
			this.scrollList.setViewport(listX, listTop, listW, listH);
		}

		// Update per-layer inverted highlights and Swap buttons in-place without losing focus
		for (LayerRowBinding row : this.layerRows) {
			if (row.layerIndex() < 0 || row.layerIndex() >= this.settings.layers.size()) {
				continue;
			}
			FlatCubicSettings.Layer layer = this.settings.layers.get(row.layerIndex());
			SettingsValidation.ValidationResult<Long> validation = SettingsValidation.validateFlatLayer(layer.fromY(), layer.toY());
			boolean inverted = !validation.valid();
			Component invError = inverted
				? CubicStudioTheme.tr("validation.inverted_range", Long.toString(layer.fromY()), Long.toString(layer.toY()))
				: null;
			row.fromField().setExternalError(invError);
			row.toField().setExternalError(invError);

			row.swapBtn().setVisible(inverted);
			row.swapBtn().active = inverted;

			int gap = 4;
			int availW = inverted ? Math.max(76, row.fieldRowW() - row.swapBtn().getWidth() - gap) : row.fieldRowW();
			int halfW = Math.max(36, (availW - gap) / 2);
			int toX = row.fromBaseX() + halfW + gap;
			int toW = Math.max(36, availW - halfW - gap);
			int swapX = row.fromBaseX() + row.fieldRowW() - row.swapBtn().getWidth();
			if (row.fromField().getX() != row.fromBaseX()) {
				row.fromField().setX(row.fromBaseX());
			}
			if (row.fromField().getWidth() != halfW) {
				row.fromField().setWidth(halfW);
			}
			if (row.toField().getX() != toX) {
				row.toField().setX(toX);
			}
			if (row.toField().getWidth() != toW) {
				row.toField().setWidth(toW);
			}
			if (row.swapBtn().getX() != swapX) {
				row.swapBtn().setX(swapX);
			}
		}

		// Sync header history buttons
		boolean unsaved = hasEffectiveUnsavedChanges();
		boolean differsDefaults = !this.settings.equals(this.history.factoryDefaults());
		boolean canUndo = this.history.canUndo() || !this.settings.equals(this.history.current());
		if (this.undoBtn != null) {
			this.undoBtn.active(canUndo);
		}
		if (this.redoBtn != null) {
			this.redoBtn.active(this.history.canRedo());
		}
		if (this.revertBtn != null) {
			this.revertBtn.active(unsaved);
		}
		if (this.resetAllBtn != null) {
			this.resetAllBtn.active(differsDefaults);
		}

		// Highlight matching preset chip
		for (PresetChip chip : this.presetChips) {
			chip.button().selected(chip.sample().equals(this.settings));
		}

		if (this.biomeButton != null) {
			this.biomeButton.setMessage(formatBiomeButtonLabel());
		}

		// Sync bottom bar vs discard confirmation mode
		boolean showConfirm = this.confirmingDiscard && unsaved;
		if (!unsaved) {
			this.confirmingDiscard = false;
		}
		boolean syntaxInvalid = hasSyntaxInvalidField();
		if (this.doneBtn != null) {
			this.doneBtn.setVisible(!showConfirm);
			this.doneBtn.active(!showConfirm && !syntaxInvalid);
			this.doneBtn.tooltip(syntaxInvalid ? CubicStudioTheme.tr("warning.invalid_fields") : null);
		}
		if (this.cancelBtn != null) {
			this.cancelBtn.setVisible(!showConfirm);
			this.cancelBtn.active(!showConfirm);
		}
		if (this.confirmDiscardBtn != null) {
			this.confirmDiscardBtn.setVisible(showConfirm);
			this.confirmDiscardBtn.active(showConfirm);
		}
		if (this.keepEditingBtn != null) {
			this.keepEditingBtn.setVisible(showConfirm);
			this.keepEditingBtn.active(showConfirm);
		}
	}

	private boolean hasEffectiveUnsavedChanges() {
		return this.history.hasUnsavedChanges() || !this.settings.equals(this.history.openedSnapshot());
	}

	private boolean hasSyntaxInvalidField() {
		for (LayerRowBinding row : this.layerRows) {
			if (!SettingsValidation.parseLong(row.fromField().rawText(), Long.MIN_VALUE, Long.MAX_VALUE).valid()) {
				return true;
			}
			if (!SettingsValidation.parseLong(row.toField().rawText(), Long.MIN_VALUE, Long.MAX_VALUE).valid()) {
				return true;
			}
		}
		return false;
	}

	private void commitHistory() {
		if (this.suppressHistoryCommits) {
			return;
		}
		this.history.recordChange(this.settings);
		syncDynamicUiState();
	}

	private void flushPendingEditsBeforeMutation() {
		clearFocus();
		if (!this.settings.equals(this.history.current())) {
			this.history.recordChange(this.settings);
		}
	}

	private void clearFocusSilently() {
		this.suppressHistoryCommits = true;
		try {
			clearFocus();
		} finally {
			this.suppressHistoryCommits = false;
		}
	}

	private void performUndo() {
		flushPendingEditsBeforeMutation();
		if (!this.history.canUndo()) {
			syncDynamicUiState();
			return;
		}
		this.settings = this.history.undo();
		this.confirmingDiscard = false;
		rebuildKeepingScroll();
	}

	private void performRedo() {
		clearFocusSilently();
		if (!this.history.canRedo()) {
			syncDynamicUiState();
			return;
		}
		this.settings = this.history.redo();
		this.confirmingDiscard = false;
		rebuildKeepingScroll();
	}

	private void performRevert() {
		flushPendingEditsBeforeMutation();
		this.settings = this.history.revertToOpened();
		this.confirmingDiscard = false;
		resetCutawayView();
		rebuildKeepingScroll();
	}

	private void performResetAll() {
		flushPendingEditsBeforeMutation();
		this.settings = this.history.resetToDefaults();
		this.confirmingDiscard = false;
		resetCutawayView();
		rebuildKeepingScroll();
	}

	private void applyPreset(FlatCubicSettings preset) {
		flushPendingEditsBeforeMutation();
		this.settings = preset.copy();
		this.history.recordChange(this.settings);
		this.confirmingDiscard = false;
		this.savedScrollY = 0;
		this.scrollList.setScrollY(0);
		resetCutawayView();
		rebuildWidgets();
	}

	private void addNewLayer() {
		flushPendingEditsBeforeMutation();
		long top = this.settings.layers.isEmpty() ? 0L : this.settings.topSolidY() + 1L;
		this.settings.layers.add(new FlatCubicSettings.Layer(top, top, Blocks.STONE.defaultBlockState()));
		this.history.recordChange(this.settings);
		rebuildKeepingScroll();
	}

	private void deleteLayer(int idx) {
		if (idx < 0 || idx >= this.settings.layers.size()) {
			return;
		}
		flushPendingEditsBeforeMutation();
		if (idx >= this.settings.layers.size()) {
			return;
		}
		this.settings.layers.remove(idx);
		this.history.recordChange(this.settings);
		rebuildKeepingScroll();
	}

	private void moveLayer(int idx, int delta) {
		int target = idx + delta;
		if (idx < 0 || idx >= this.settings.layers.size() || target < 0 || target >= this.settings.layers.size()) {
			return;
		}
		flushPendingEditsBeforeMutation();
		FlatCubicSettings.Layer a = this.settings.layers.get(idx);
		FlatCubicSettings.Layer b = this.settings.layers.get(target);
		this.settings.layers.set(idx, b);
		this.settings.layers.set(target, a);
		this.history.recordChange(this.settings);
		rebuildKeepingScroll();
	}

	private void swapLayerBounds(int idx) {
		if (idx < 0 || idx >= this.settings.layers.size()) {
			return;
		}
		FlatCubicSettings.Layer cur = this.settings.layers.get(idx);
		FlatCubicSettings.Layer swapped = cur.normalized();
		this.settings.layers.set(idx, swapped);
		this.history.recordChange(this.settings);
		for (LayerRowBinding row : this.layerRows) {
			if (row.layerIndex() == idx) {
				row.fromField().setLongValueSilently(swapped.fromY());
				row.toField().setLongValueSilently(swapped.toY());
				break;
			}
		}
		syncDynamicUiState();
	}

	private void onLayerBoundChanged(int idx, long newValue, boolean isFrom) {
		if (idx < 0 || idx >= this.settings.layers.size()) {
			return;
		}
		FlatCubicSettings.Layer cur = this.settings.layers.get(idx);
		FlatCubicSettings.Layer next = isFrom
			? new FlatCubicSettings.Layer(newValue, cur.toY(), cur.blockState())
			: new FlatCubicSettings.Layer(cur.fromY(), newValue, cur.blockState());
		this.settings.layers.set(idx, next);
		syncDynamicUiState();
	}

	private void openBlockPickerForLayer(int idx) {
		if (idx < 0 || idx >= this.settings.layers.size()) {
			return;
		}
		this.biomeDropdownOpen = false;
		this.minecraft.gui.setScreen(new BlockStatePickerScreen(this, picked -> {
			if (idx >= 0 && idx < this.settings.layers.size()) {
				FlatCubicSettings.Layer cur = this.settings.layers.get(idx);
				this.settings.layers.set(idx, new FlatCubicSettings.Layer(cur.fromY(), cur.toY(), picked));
				this.history.recordChange(this.settings);
			}
		}));
	}

	private void rebuildKeepingScroll() {
		this.savedScrollY = this.scrollList.scrollY();
		rebuildWidgets();
	}

	private void resetCutawayView() {
		this.cutawayZoom = 1.0;
		this.cutawayPanPx = 0.0;
	}

	private void applyAndClose() {
		if (hasSyntaxInvalidField()) {
			syncDynamicUiState();
			return;
		}
		commitHistory();
		FlatCubicSettings snapshot = this.settings.copy();
		this.parent.getUiState().updateDimensions(
			(registries, existing) -> CubicWorldPresets.applyFlatCubicSettings(registries, existing, snapshot)
		);
		this.minecraft.gui.setScreen(this.parent);
	}

	private void requestCancel() {
		this.biomeDropdownOpen = false;
		if (hasEffectiveUnsavedChanges()) {
			this.confirmingDiscard = true;
			syncDynamicUiState();
		} else {
			discardAndClose();
		}
	}

	private void discardAndClose() {
		this.confirmingDiscard = false;
		this.minecraft.gui.setScreen(this.parent);
	}

	// ---- Biome Searchable Dropdown ----

	private void toggleBiomeDropdown() {
		this.biomeDropdownOpen = !this.biomeDropdownOpen;
		if (this.biomeDropdownOpen) {
			this.biomeSearchQuery = "";
			this.biomeDropdownScroll = 0;
			refilterBiomes("");
			updateBiomeDropdownGeometry();
			this.biomeSearchBox.setVisible(true);
			this.biomeSearchBox.setValue("");
			setFocused(this.biomeSearchBox);
			this.biomeSearchBox.setFocused(true);
		} else {
			closeBiomeDropdown();
		}
	}

	private void closeBiomeDropdown() {
		this.biomeDropdownOpen = false;
		this.draggingDropdownScrollbar = false;
		if (this.biomeSearchBox != null) {
			this.biomeSearchBox.setVisible(false);
			this.biomeSearchBox.setFocused(false);
			if (getFocused() == this.biomeSearchBox) {
				setFocused(null);
			}
		}
	}

	private void refilterBiomes(String query) {
		this.filteredBiomes.clear();
		String lower = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		for (Identifier id : this.allBiomes) {
			if (lower.isEmpty()) {
				this.filteredBiomes.add(id);
				continue;
			}
			String rawId = id.toString().toLowerCase(Locale.ROOT);
			String nice = formatBiomeDisplayName(id.toString()).toLowerCase(Locale.ROOT);
			if (rawId.contains(lower) || nice.contains(lower)) {
				this.filteredBiomes.add(id);
			}
		}
	}

	private void updateBiomeDropdownGeometry() {
		int anchorX = this.biomeButton != null ? this.biomeButton.getX() : this.leftX + 8;
		int anchorBottom = this.biomeButton != null ? this.biomeButton.getBottom() + 2 : this.bodyTop + 42;
		int anchorTop = this.biomeButton != null ? this.biomeButton.getY() - 2 : this.bodyTop + 20;

		this.dropdownW = Math.min(Math.max(170, this.biomeButton != null ? this.biomeButton.getWidth() : this.leftW - 20), this.width - this.margin * 2);
		this.dropdownX = Math.max(this.margin, Math.min(this.width - this.margin - this.dropdownW, anchorX));

		int searchH = 22;
		int desiredRows = Math.min(8, Math.max(2, this.filteredBiomes.size()));
		int desiredH = searchH + desiredRows * DROPDOWN_ROW_H + 8;

		int spaceBelow = this.bodyBottom - anchorBottom;
		int spaceAbove = anchorTop - this.bodyTop;
		if (spaceBelow >= Math.min(desiredH, 80) || spaceBelow >= spaceAbove) {
			this.dropdownH = Math.max(54, Math.min(desiredH, Math.max(54, spaceBelow)));
			this.dropdownY = Math.max(this.bodyTop, Math.min(this.bodyBottom - this.dropdownH, anchorBottom));
		} else {
			this.dropdownH = Math.max(54, Math.min(desiredH, Math.max(54, spaceAbove)));
			this.dropdownY = Math.max(this.bodyTop, anchorTop - this.dropdownH);
		}

		if (this.biomeSearchBox != null) {
			this.biomeSearchBox.setRectangle(Math.max(30, this.dropdownW - 18), 10, this.dropdownX + 9, this.dropdownY + 9);
		}
	}

	private int dropdownListTop() {
		return this.dropdownY + 26;
	}

	private int dropdownListHeight() {
		return Math.max(16, this.dropdownH - 30);
	}

	private int dropdownMaxScroll() {
		return Math.max(0, this.filteredBiomes.size() * DROPDOWN_ROW_H - dropdownListHeight());
	}

	// ---- Rendering ----

	@Override
	public void extractRenderState(@NonNull GuiGraphicsExtractor g) {
		// Keep dynamic state synced if user is typing invalid text in a number field
		syncDynamicUiState();

		CubicStudioTheme.drawBackdrop(g, this.width, this.height);
		renderHeader(g);
		renderLeftWorkbenchChrome(g);
		this.scrollList.render(g, this.font);
		renderRightCutawayPanel(g);
		renderBottomBarChrome(g);

		// Render non-scroll Screen widgets (header, presets, warning actions, preview reset, bottom bar)
		super.extractRenderState(g);

		// Render searchable biome dropdown overlay on top of everything
		if (this.biomeDropdownOpen) {
			renderBiomeDropdownOverlay(g);
		}
	}

	private void renderHeader(GuiGraphicsExtractor g) {
		g.fill(0, 0, this.width, HEADER_H, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, HEADER_H, CubicStudioTheme.DIVIDER);

		int titleX = this.margin;
		int titleY = (HEADER_H - 8) / 2;
		int rightButtonsLeft = this.undoBtn != null ? this.undoBtn.getX() - 8 : this.width - this.margin;

		int diffCount = this.settings.countDifferencesFrom(this.history.factoryDefaults());
		Component badgeText = diffCount > 0
			? CubicStudioTheme.tr("status.modified_count", Integer.toString(diffCount))
			: CubicStudioTheme.tr("status.default_state");
		int badgeW = this.font.width(badgeText) + 10;
		boolean showBadge = rightButtonsLeft - titleX > badgeW + 90;

		int titleMaxW = Math.max(40, rightButtonsLeft - titleX - (showBadge ? badgeW + 8 : 0));
		String shownTitle = CubicStudioTheme.ellipsis(this.font, getTitle().getString(), titleMaxW);
		g.text(this.font, shownTitle, titleX, titleY, CubicStudioTheme.TEXT_PRIMARY);

		if (showBadge) {
			int bx = titleX + this.font.width(shownTitle) + 8;
			int by = (HEADER_H - 13) / 2;
			int bg = diffCount > 0 ? CubicStudioTheme.ACCENT_MODIFIED_FILL : CubicStudioTheme.BG_CONTROL;
			int fg = diffCount > 0 ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.TEXT_SECONDARY;
			CubicStudioTheme.drawBadge(g, this.font, badgeText, bx, by, bg, fg);
		}
	}

	private void renderLeftWorkbenchChrome(GuiGraphicsExtractor g) {
		int h = Math.max(20, this.bodyBottom - this.bodyTop);
		CubicStudioTheme.drawPanel(g, this.leftX, this.bodyTop, this.leftW, h);

		boolean emptyLayers = this.settings.layers.isEmpty();
		boolean hasInverted = this.settings.hasInvertedLayers();
		if (emptyLayers) {
			int btnReserve = this.restoreDefaultsBtn != null ? this.restoreDefaultsBtn.getWidth() + 10 : 80;
			drawBannerWithActionReserve(
				g,
				CubicStudioTheme.tr("warning.empty_layers"),
				this.leftX + 1,
				this.bodyTop + 1,
				this.leftW - 2,
				WARNING_BANNER_H,
				btnReserve,
				CubicStudioTheme.ACCENT_MODIFIED
			);
		} else if (hasInverted) {
			int btnReserve = this.fixAllInvertedBtn != null ? this.fixAllInvertedBtn.getWidth() + 10 : 84;
			drawBannerWithActionReserve(
				g,
				CubicStudioTheme.tr("warning.inverted_layers"),
				this.leftX + 1,
				this.bodyTop + 1,
				this.leftW - 2,
				WARNING_BANNER_H,
				btnReserve,
				CubicStudioTheme.ACCENT_ERROR
			);
		}
	}

	private void drawBannerWithActionReserve(
		GuiGraphicsExtractor g,
		Component text,
		int x,
		int y,
		int w,
		int h,
		int rightReserve,
		int accent
	) {
		g.fill(x, y, x + w, y + h, CubicStudioTheme.BG_CARD);
		g.fill(x, y, x + w, y + h, CubicStudioTheme.withAlpha(accent, 0x26));
		g.outline(x, y, w, h, CubicStudioTheme.withAlpha(accent, 0x88));
		g.fill(x, y, x + 3, y + h, accent);

		int availW = Math.max(12, w - rightReserve - 10);
		String full = text.getString();
		String shown = CubicStudioTheme.ellipsis(this.font, full, availW);
		g.text(this.font, shown, x + 8, y + (h - 8) / 2, CubicStudioTheme.TEXT_PRIMARY);

		int mx = g.mouseX();
		int my = g.mouseY();
		if (!this.biomeDropdownOpen && !shown.equals(full)
			&& mx >= x && mx < x + w - rightReserve && my >= y && my < y + h) {
			g.setTooltipForNextFrame(this.font, text, mx, my);
		}
	}

	private void renderLayerCardChrome(GuiGraphicsExtractor g, int idx, int cardX, int screenY, int cardW, int cardH) {
		if (idx < 0 || idx >= this.settings.layers.size()) {
			return;
		}
		FlatCubicSettings.Layer layer = this.settings.layers.get(idx);
		boolean inverted = layer.isInverted();
		int accent = inverted
			? CubicStudioTheme.ACCENT_ERROR
			: (this.hoveredLayerIndex == idx ? CubicStudioTheme.ACCENT_PRIMARY : 0);

		CubicStudioTheme.drawCard(g, cardX, screenY, cardW, cardH, accent);
		if (inverted) {
			g.fill(
				cardX + 2,
				screenY + 1,
				cardX + cardW - 1,
				screenY + cardH - 1,
				CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_ERROR, 0x1A)
			);
		}
		if (this.hoveredLayerIndex == idx) {
			g.outline(cardX, screenY, cardW, cardH, CubicStudioTheme.ACCENT_PRIMARY);
		}

		// Block name / ID + thickness pill between icon and action buttons
		int textStart = cardX + 33;
		int buttonsLeft = cardX + cardW - 68;
		int availW = Math.max(20, buttonsLeft - textStart);

		String blockId = BlockStateStringCodec.formatId(layer.blockState());
		String shortName = layer.blockState().getBlock().getName().getString();

		Component badgeText;
		int badgeBg;
		int badgeFg;
		if (inverted) {
			badgeText = Component.literal("!");
			badgeBg = CubicStudioTheme.ACCENT_ERROR_FILL;
			badgeFg = CubicStudioTheme.ACCENT_ERROR;
		} else {
			BigInteger thick = BigInteger.valueOf(layer.toY()).subtract(BigInteger.valueOf(layer.fromY())).add(BigInteger.ONE);
			badgeText = CubicStudioTheme.tr("status.blocks_thick", formatCompactBigInt(thick));
			badgeBg = CubicStudioTheme.BG_CONTROL;
			badgeFg = CubicStudioTheme.TEXT_SECONDARY;
		}
		int badgeW = this.font.width(badgeText) + 10;
		boolean showBadge = availW > badgeW + 34;

		int nameMaxW = showBadge ? Math.max(20, availW - badgeW - 6) : availW;
		String shownName = CubicStudioTheme.ellipsis(this.font, shortName, nameMaxW);
		g.text(this.font, shownName, textStart, screenY + 6, CubicStudioTheme.TEXT_PRIMARY);

		String shownId = CubicStudioTheme.ellipsis(this.font, blockId, nameMaxW);
		g.text(this.font, shownId, textStart, screenY + 16, CubicStudioTheme.TEXT_MUTED, false);

		if (showBadge) {
			int bx = buttonsLeft - badgeW - 2;
			int by = screenY + 8;
			CubicStudioTheme.drawBadge(g, this.font, badgeText, bx, by, badgeBg, badgeFg);
		}
	}

	private void renderRightCutawayPanel(GuiGraphicsExtractor g) {
		int panelH = Math.max(20, this.bodyBottom - this.bodyTop);
		CubicStudioTheme.drawPanel(g, this.rightX, this.bodyTop, this.rightW, panelH);

		// Panel header
		int headerH = 22;
		g.fill(this.rightX + 1, this.bodyTop + 1, this.rightX + this.rightW - 1, this.bodyTop + headerH, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(this.rightX + 1, this.rightX + this.rightW - 2, this.bodyTop + headerH, CubicStudioTheme.BORDER_SUBTLE);

		Component countLabel = CubicStudioTheme.tr("status.layer_count", Integer.toString(this.settings.layers.size()));
		int rightLimit = this.resetViewBtn != null ? this.resetViewBtn.getX() - 4 : this.rightX + this.rightW - 6;

		int tx = this.rightX + 7;
		int availTitleW = Math.max(20, rightLimit - tx);
		if (this.lastPreviewLogCompressed && availTitleW > 44) {
			String shown = CubicStudioTheme.ellipsis(this.font, countLabel.getString(), availTitleW - 34);
			g.text(this.font, shown, tx, this.bodyTop + 7, CubicStudioTheme.TEXT_PRIMARY);
			int bx = tx + this.font.width(shown) + 5;
			CubicStudioTheme.drawBadge(
				g, this.font, Component.literal("LOG"), bx, this.bodyTop + 4,
				CubicStudioTheme.ACCENT_PRIMARY_FILL, CubicStudioTheme.ACCENT_PRIMARY_HOVER
			);
		} else {
			String shown = CubicStudioTheme.ellipsis(this.font, countLabel.getString(), availTitleW);
			g.text(this.font, shown, tx, this.bodyTop + 7, CubicStudioTheme.TEXT_PRIMARY);
		}

		// Cutaway viewport backdrop
		int px = this.previewPlotX;
		int py = this.previewPlotY;
		int pw = this.previewPlotW;
		int ph = this.previewPlotH;
		g.fill(px, py, px + pw, py + ph, CubicStudioTheme.BG_DARKEST);

		List<VisualBand> bands = buildVisualBands();
		this.hoveredLayerIndex = -1;

		if (bands.isEmpty()) {
			this.lastPreviewLogCompressed = false;
			g.fillGradient(px + 1, py + 1, px + pw - 1, py + ph - 1, CubicStudioTheme.BG_DARKEST, CubicStudioTheme.BG_DARKEST_BOTTOM);
			String msg = CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("warning.empty_layers").getString(), Math.max(24, pw - 16));
			g.centeredText(this.font, msg, px + pw / 2, py + ph / 2 - 4, CubicStudioTheme.TEXT_SECONDARY);
			g.outline(px, py, pw, ph, CubicStudioTheme.BORDER_SUBTLE);
			return;
		}

		int axisW = pw >= 168 ? 44 : 34;
		int colX = px + axisW + 4;
		int colW = Math.max(24, pw - axisW - 8);

		long worldMinY = bands.get(0).fromY();
		long worldMaxY = bands.get(bands.size() - 1).toY();
		BigInteger totalSpan = BigInteger.valueOf(worldMaxY).subtract(BigInteger.valueOf(worldMinY)).add(BigInteger.ONE);
		boolean logCompressed = shouldUseLogScale(bands, totalSpan);
		this.lastPreviewLogCompressed = logCompressed;

		// Compute vertical band screen positions
		double baseH = Math.max(24.0, (ph - 24.0) * this.cutawayZoom);
		int topOrigin = py + 12 + (int) Math.round(this.cutawayPanPx);

		List<RenderedBand> renderedBands = layoutBands(bands, worldMinY, worldMaxY, totalSpan, logCompressed, topOrigin, baseH);
		int stackTopY = renderedBands.isEmpty() ? py : renderedBands.get(renderedBands.size() - 1).yTop();
		int stackBottomY = renderedBands.isEmpty() ? py + ph : renderedBands.get(0).yBottom();

		g.enableScissor(px + 1, py + 1, px + pw - 1, py + ph - 1);

		// Sky above top solid layer & deep void below bottom layer
		if (stackTopY > py) {
			g.fillGradient(colX, py, colX + colW, Math.min(py + ph, stackTopY), 0xFF141C2A, 0xFF1F2D42);
		}
		if (stackBottomY < py + ph) {
			g.fillGradient(colX, Math.max(py, stackBottomY), colX + colW, py + ph, CubicStudioTheme.BG_INPUT, CubicStudioTheme.BG_DARKEST);
		}

		// Render each geological stratum
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();
		boolean mouseInCol = !this.biomeDropdownOpen
			&& mouseX >= colX && mouseX < colX + colW
			&& mouseY >= py + 1 && mouseY < py + ph - 1;
		RenderedBand hoveredRendered = null;

		for (RenderedBand rb : renderedBands) {
			int y0 = rb.yTop();
			int y1 = rb.yBottom();
			if (y1 < py || y0 > py + ph) {
				continue;
			}
			int cy0 = Math.max(py, y0);
			int cy1 = Math.min(py + ph, y1);
			if (cy1 <= cy0) {
				continue;
			}
			drawStratumBand(g, rb, colX, colW, logCompressed);
			if (mouseInCol && mouseY >= y0 && mouseY < y1) {
				hoveredRendered = rb;
				if (!rb.band().isAir()) {
					this.hoveredLayerIndex = rb.band().layerIndex();
				}
			}
		}

		// Subtle column side frame
		g.outline(
			colX,
			Math.max(py, stackTopY),
			colW,
			Math.max(2, Math.min(py + ph, stackBottomY) - Math.max(py, stackTopY)),
			CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x66)
		);

		// Y-axis ticks & zero-line reference
		renderCutawayAxisTicks(g, renderedBands, px, py, ph, axisW, colX, colW, worldMinY, worldMaxY, logCompressed);

		// Hover highlight & probe line
		if (mouseInCol && !this.draggingCutaway) {
			if (hoveredRendered != null) {
				int hy0 = Math.max(py + 1, hoveredRendered.yTop());
				int hy1 = Math.min(py + ph - 1, hoveredRendered.yBottom());
				if (hy1 > hy0) {
					g.outline(colX, hy0, colW, hy1 - hy0, CubicStudioTheme.ACCENT_PRIMARY);
				}
			}
			g.horizontalLine(colX, colX + colW - 1, mouseY, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xCC));
			g.fill(colX - 3, mouseY - 1, colX, mouseY + 2, CubicStudioTheme.ACCENT_PRIMARY);
		} else if (pw >= 120 && ph >= 48) {
			String hint = CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("preview.controls_hint").getString(), pw - 12);
			int pillW = this.font.width(hint) + 8;
			int pillX = px + pw - pillW - 4;
			int pillY = py + ph - 15;
			g.fill(pillX, pillY, pillX + pillW, pillY + 12, CubicStudioTheme.withAlpha(CubicStudioTheme.BG_DARKEST, 0xCC));
			g.text(this.font, hint, pillX + 4, pillY + 2, CubicStudioTheme.TEXT_MUTED, false);
		}

		g.disableScissor();
		g.outline(px, py, pw, ph, CubicStudioTheme.BORDER_SUBTLE);

		// Floating hover probe tooltip (rendered outside scissor)
		if (mouseInCol && !this.draggingCutaway) {
			List<Component> tip = buildCutawayProbeTooltip(hoveredRendered, mouseY, stackTopY, stackBottomY, worldMaxY, worldMinY);
			g.setComponentTooltipForNextFrame(this.font, tip, mouseX, mouseY);
		}
	}

	private boolean shouldUseLogScale(List<VisualBand> bands, BigInteger totalSpan) {
		if (totalSpan.compareTo(BigInteger.valueOf(2048L)) > 0) {
			return true;
		}
		// Also compress if a thin layer would vanish under a tall column so every layer stays visible
		long span = totalSpan.longValue();
		if (span > 256L) {
			for (VisualBand b : bands) {
				if (!b.isAir() && b.thickness().longValue() * 80L < span) {
					return true;
				}
			}
		}
		return false;
	}

	private List<VisualBand> buildVisualBands() {
		List<FlatCubicSettings.Layer> validLayers = new ArrayList<>();
		List<Integer> validIndices = new ArrayList<>();
		for (int i = 0; i < this.settings.layers.size(); i++) {
			FlatCubicSettings.Layer layer = this.settings.layers.get(i);
			if (!layer.isInverted()) {
				validLayers.add(layer);
				validIndices.add(i);
			}
		}
		if (validLayers.isEmpty()) {
			return List.of();
		}

		// Collect unique boundary points using BigInteger to safely handle Long.MAX_VALUE endpoints
		TreeSet<BigInteger> boundaries = new TreeSet<>();
		for (FlatCubicSettings.Layer layer : validLayers) {
			boundaries.add(BigInteger.valueOf(layer.fromY()));
			boundaries.add(BigInteger.valueOf(layer.toY()).add(BigInteger.ONE));
		}

		List<BigInteger> sortedBounds = new ArrayList<>(boundaries);
		List<VisualBand> merged = new ArrayList<>();
		for (int i = 0; i < sortedBounds.size() - 1; i++) {
			long segStart = sortedBounds.get(i).longValue();
			long segEnd = sortedBounds.get(i + 1).subtract(BigInteger.ONE).longValue();
			if (segStart > segEnd) {
				continue;
			}
			BlockState state = Blocks.AIR.defaultBlockState();
			int ownerIndex = -1;
			for (int j = validLayers.size() - 1; j >= 0; j--) {
				FlatCubicSettings.Layer candidate = validLayers.get(j);
				if (segStart >= candidate.fromY() && segStart <= candidate.toY()) {
					state = candidate.blockState();
					ownerIndex = validIndices.get(j);
					break;
				}
			}
			if (!merged.isEmpty()) {
				VisualBand prev = merged.get(merged.size() - 1);
				if (prev.state().equals(state) && prev.layerIndex() == ownerIndex
					&& prev.toY() < Long.MAX_VALUE && prev.toY() + 1L == segStart) {
					merged.set(merged.size() - 1, new VisualBand(prev.fromY(), segEnd, state, ownerIndex));
					continue;
				}
			}
			merged.add(new VisualBand(segStart, segEnd, state, ownerIndex));
		}
		return merged;
	}

	private List<RenderedBand> layoutBands(
		List<VisualBand> bands,
		long worldMinY,
		long worldMaxY,
		BigInteger totalSpan,
		boolean logCompressed,
		int topOrigin,
		double totalHeightPx
	) {
		List<RenderedBand> out = new ArrayList<>(bands.size());
		if (!logCompressed) {
			double span = Math.max(1.0, totalSpan.doubleValue());
			for (VisualBand b : bands) {
				double topFrac = (worldMaxY - b.toY()) / span;
				double botFrac = (worldMaxY - b.fromY() + 1.0) / span;
				int y0 = topOrigin + (int) Math.round(topFrac * totalHeightPx);
				int y1 = topOrigin + (int) Math.round(botFrac * totalHeightPx);
				if (y1 <= y0) {
					y1 = y0 + 1;
				}
				out.add(new RenderedBand(b, y0, y1));
			}
			return out;
		}

		// Log-compressed strata heights: every band gets at least a crisp visible height while scaling smoothly with log(thickness)
		double[] weights = new double[bands.size()];
		double weightSum = 0.0;
		for (int i = 0; i < bands.size(); i++) {
			double thick = Math.max(1.0, bands.get(i).thickness().doubleValue());
			double w = bands.get(i).isAir() ? Math.max(0.8, Math.log1p(thick) * 0.65) : Math.max(1.2, Math.log1p(thick) + 0.6);
			weights[i] = w;
			weightSum += w;
		}
		double safeSum = Math.max(1.0e-6, weightSum);

		// Allocate from top (highest Y = bands.size() - 1) downwards
		int[] tops = new int[bands.size()];
		int[] bottoms = new int[bands.size()];
		double cursor = topOrigin;
		for (int i = bands.size() - 1; i >= 0; i--) {
			double segH = Math.max(4.0, (weights[i] / safeSum) * totalHeightPx);
			int y0 = (int) Math.round(cursor);
			cursor += segH;
			int y1 = Math.max(y0 + 3, (int) Math.round(cursor));
			tops[i] = y0;
			bottoms[i] = y1;
		}
		for (int i = 0; i < bands.size(); i++) {
			out.add(new RenderedBand(bands.get(i), tops[i], bottoms[i]));
		}
		return out;
	}

	private void drawStratumBand(GuiGraphicsExtractor g, RenderedBand rb, int colX, int colW, boolean logCompressed) {
		VisualBand band = rb.band();
		int y0 = rb.yTop();
		int y1 = rb.yBottom();
		int h = y1 - y0;
		BlockState state = band.state();

		if (band.isAir()) {
			g.fill(colX, y0, colX + colW, y1, CubicStudioTheme.BG_INPUT);
			int dashCol = CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x24);
			for (int sy = y0 + 3; sy < y1 - 2; sy += 7) {
				for (int sx = colX + 4; sx < colX + colW - 4; sx += 10) {
					g.horizontalLine(sx, Math.min(colX + colW - 4, sx + 3), sy, dashCol);
				}
			}
			return;
		}

		int primary = blockPrimaryColor(state);
		int shade = darkenColor(primary, 0.84);
		int highlight = brightenColor(primary, 1.15);

		g.fill(colX, y0, colX + colW, y1, primary);

		// Authentic block-specific geological textures
		if (state.is(Blocks.GRASS_BLOCK)) {
			int turfH = Math.max(2, Math.min(4, h / 2 + 1));
			g.fill(colX, y0, colX + colW, y0 + turfH, 0xFF5D9B3E);
			g.horizontalLine(colX, colX + colW - 1, y0, 0xFF79BC52);
			if (h > turfH + 1) {
				g.fill(colX, y0 + turfH, colX + colW, y1, 0xFF7A5638);
				for (int sx = colX + 3; sx < colX + colW - 3; sx += 9) {
					g.fill(sx, y0 + turfH, sx + 3, y0 + turfH + 1, 0xFF5D9B3E);
				}
			}
		} else if (state.is(Blocks.PODZOL)) {
			int capH = Math.max(2, Math.min(3, h));
			g.fill(colX, y0, colX + colW, y0 + capH, 0xFF6B4C23);
		} else if (state.is(Blocks.MYCELIUM)) {
			int capH = Math.max(2, Math.min(3, h));
			g.fill(colX, y0, colX + colW, y0 + capH, 0xFF7E7180);
		} else if (state.is(Blocks.BEDROCK)) {
			for (int sy = y0 + 1; sy < y1 - 1; sy += 3) {
				for (int sx = colX + 2; sx < colX + colW - 2; sx += 5) {
					int hash = (sx * 31 + sy * 17) & 7;
					if (hash < 3) {
						g.fill(sx, sy, Math.min(colX + colW - 1, sx + 3), Math.min(y1, sy + 2), 0xFF15161A);
					} else if (hash == 5) {
						g.fill(sx, sy, Math.min(colX + colW - 1, sx + 2), Math.min(y1, sy + 1), 0xFF5A5D66);
					}
				}
			}
		} else if (state.is(Blocks.WATER)) {
			g.fillGradient(colX, y0, colX + colW, y1, 0xFF2B74E8, 0xFF18489C);
			for (int sy = y0 + 3; sy < y1 - 2; sy += 8) {
				for (int sx = colX + 4 + ((sy * 3) & 7); sx < colX + colW - 8; sx += 14) {
					g.horizontalLine(sx, Math.min(colX + colW - 3, sx + 6), sy, 0x4493C5FD);
				}
			}
		} else if (state.is(Blocks.LAVA)) {
			g.fillGradient(colX, y0, colX + colW, y1, 0xFFF97316, 0xFFB91C1C);
			for (int sy = y0 + 2; sy < y1 - 2; sy += 6) {
				for (int sx = colX + 3 + ((sy * 5) & 7); sx < colX + colW - 6; sx += 12) {
					g.horizontalLine(sx, Math.min(colX + colW - 3, sx + 5), sy, 0x99FDE047);
				}
			}
		} else {
			// Subtle mineral strata lines + ore crystal flecks
			for (int sy = y0 + 4; sy < y1 - 2; sy += 7) {
				g.horizontalLine(colX + 2, colX + colW - 3, sy, shade);
			}
			int oreSpeckle = oreSpeckleColor(state);
			if (oreSpeckle != 0 && h >= 5) {
				for (int sy = y0 + 2; sy < y1 - 2; sy += 6) {
					for (int sx = colX + 4 + ((sy * 7) % 9); sx < colX + colW - 4; sx += 13) {
						g.fill(sx, sy, Math.min(colX + colW - 2, sx + 2), Math.min(y1 - 1, sy + 2), oreSpeckle);
					}
				}
			}
		}

		// Crisp 3D cutaway bevels and stratum boundary divider
		g.fill(colX, y0, colX + 2, y1, 0x22FFFFFF);
		g.fill(colX + colW - 2, y0, colX + colW, y1, 0x33000000);
		if (h >= 2) {
			g.horizontalLine(colX, colX + colW - 1, y0, CubicStudioTheme.withAlpha(highlight, 0x66));
			g.horizontalLine(colX, colX + colW - 1, y1 - 1, 0x55000000);
		}

		// Subtle compression notch for huge log-compressed layers
		if (logCompressed && band.thickness().compareTo(BigInteger.valueOf(1000L)) >= 0 && h >= 12) {
			int midY = (y0 + y1) / 2;
			g.fill(colX + 1, midY - 2, colX + 4, midY - 1, 0xBBFFFFFF);
			g.fill(colX + 1, midY + 1, colX + 4, midY + 2, 0xBBFFFFFF);
		}

		// Compact callout pill inside tall bands
		if (h >= 14 && colW >= 54) {
			String name = state.getBlock().getName().getString();
			String thickStr = formatCompactBigInt(band.thickness());
			String callout = name + " (" + thickStr + ")";
			String shown = CubicStudioTheme.ellipsis(this.font, callout, colW - 14);
			if (!shown.isEmpty()) {
				int pillW = this.font.width(shown) + 8;
				int pillH = 11;
				int pillX = colX + (colW - pillW) / 2;
				int pillY = y0 + (h - pillH) / 2;
				g.fill(pillX, pillY, pillX + pillW, pillY + pillH, CubicStudioTheme.withAlpha(CubicStudioTheme.BG_DARKEST, 0xC8));
				g.text(this.font, shown, pillX + 4, pillY + 2, CubicStudioTheme.TEXT_PRIMARY, false);
			}
		}
	}

	private void renderCutawayAxisTicks(
		GuiGraphicsExtractor g,
		List<RenderedBand> renderedBands,
		int plotX,
		int plotY,
		int plotH,
		int axisW,
		int colX,
		int colW,
		long worldMinY,
		long worldMaxY,
		boolean logCompressed
	) {
		g.verticalLine(colX - 2, plotY, plotY + plotH - 1, CubicStudioTheme.BORDER_SUBTLE);

		int lastDrawnY = Integer.MIN_VALUE;
		if (!logCompressed && !renderedBands.isEmpty()) {
			int stackTop = renderedBands.get(renderedBands.size() - 1).yTop();
			int stackBottom = renderedBands.get(0).yBottom();
			double pxSpan = Math.max(1.0, stackBottom - stackTop);
			double worldSpan = Math.max(1.0, (double) (worldMaxY - worldMinY + 1L));
			double step = niceStep(worldSpan / Math.max(3.0, pxSpan / 22.0));

			double firstTick = Math.ceil(worldMinY / step) * step;
			for (double ty = firstTick; ty <= worldMaxY + 1.0; ty += step) {
				int sy = stackTop + (int) Math.round(((worldMaxY - ty + 0.5) / worldSpan) * pxSpan);
				if (sy < plotY + 4 || sy > plotY + plotH - 6) {
					continue;
				}
				if (lastDrawnY != Integer.MIN_VALUE && Math.abs(sy - lastDrawnY) < 11) {
					continue;
				}
				long roundedY = Math.round(ty);
				boolean isZero = roundedY == 0L;
				drawAxisTick(g, plotX, axisW, colX, colW, sy, Long.toString(roundedY), isZero);
				lastDrawnY = sy;
			}
			return;
		}

		// In log-compressed mode, place ruler labels cleanly at stratum boundaries
		for (int i = renderedBands.size() - 1; i >= 0; i--) {
			RenderedBand rb = renderedBands.get(i);
			int topSy = rb.yTop();
			if (topSy >= plotY + 4 && topSy <= plotY + plotH - 6
				&& (lastDrawnY == Integer.MIN_VALUE || Math.abs(topSy - lastDrawnY) >= 11)) {
				drawAxisTick(g, plotX, axisW, colX, colW, topSy, formatCompactLong(rb.band().toY()), rb.band().toY() == 0L);
				lastDrawnY = topSy;
			}
			if (i == 0) {
				int botSy = rb.yBottom();
				if (botSy >= plotY + 4 && botSy <= plotY + plotH - 6
					&& (lastDrawnY == Integer.MIN_VALUE || Math.abs(botSy - lastDrawnY) >= 11)) {
					drawAxisTick(g, plotX, axisW, colX, colW, botSy, formatCompactLong(rb.band().fromY()), rb.band().fromY() == 0L);
				}
			}
		}
	}

	private void drawAxisTick(
		GuiGraphicsExtractor g,
		int plotX,
		int axisW,
		int colX,
		int colW,
		int sy,
		String text,
		boolean highlightZero
	) {
		int tickColor = highlightZero ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_ACTIVE;
		g.horizontalLine(colX - 4, colX - 1, sy, tickColor);
		if (highlightZero) {
			int zeroLine = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x88);
			for (int sx = colX; sx < colX + colW; sx += 7) {
				g.horizontalLine(sx, Math.min(colX + colW - 1, sx + 3), sy, zeroLine);
			}
		}
		String shown = CubicStudioTheme.ellipsis(this.font, text, axisW - 4);
		int lw = this.font.width(shown);
		g.text(
			this.font,
			shown,
			Math.max(plotX + 2, colX - 6 - lw),
			sy - 4,
			highlightZero ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_SECONDARY,
			false
		);
	}

	private List<Component> buildCutawayProbeTooltip(
		RenderedBand hovered,
		int mouseY,
		int stackTopY,
		int stackBottomY,
		long worldMaxY,
		long worldMinY
	) {
		List<Component> lines = new ArrayList<>(4);
		if (hovered == null) {
			boolean above = mouseY < stackTopY;
			long approxY = above ? (worldMaxY + Math.max(1L, stackTopY - mouseY)) : (worldMinY - Math.max(1L, mouseY - stackBottomY));
			lines.add(Component.literal("Y: " + approxY).withColor(CubicStudioTheme.ACCENT_PRIMARY_HOVER));
			lines.add(CubicStudioTheme.tr("preview.probe.air").withColor(CubicStudioTheme.TEXT_SECONDARY));
			return lines;
		}
		VisualBand band = hovered.band();
		int bandH = Math.max(1, hovered.yBottom() - hovered.yTop());
		double fracFromTop = Math.max(0.0, Math.min(1.0, (mouseY - hovered.yTop()) / (double) bandH));
		BigInteger span = band.thickness().subtract(BigInteger.ONE);
		BigInteger offset = new BigDecimal(span).multiply(BigDecimal.valueOf(fracFromTop)).toBigInteger();
		BigInteger probed = BigInteger.valueOf(band.toY()).subtract(offset);
		if (probed.compareTo(BigInteger.valueOf(band.fromY())) < 0) {
			probed = BigInteger.valueOf(band.fromY());
		}

		lines.add(Component.literal("Y: " + probed).withColor(CubicStudioTheme.ACCENT_PRIMARY_HOVER));
		if (band.isAir()) {
			lines.add(CubicStudioTheme.tr("preview.probe.air").withColor(CubicStudioTheme.TEXT_SECONDARY));
		} else {
			lines.add(band.state().getBlock().getName().copy().withColor(CubicStudioTheme.TEXT_PRIMARY));
			lines.add(Component.literal(BlockStateStringCodec.formatId(band.state())).withColor(CubicStudioTheme.TEXT_SECONDARY));
		}
		lines.add(Component.literal("[" + band.fromY() + " .. " + band.toY() + "]  ("
			+ CubicStudioTheme.tr("status.blocks_thick", formatCompactBigInt(band.thickness())).getString() + ")")
			.withColor(CubicStudioTheme.TEXT_MUTED));
		return lines;
	}

	private void renderBottomBarChrome(GuiGraphicsExtractor g) {
		int barY = this.height - BOTTOM_BAR_H;
		g.fill(0, barY, this.width, this.height, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, barY, CubicStudioTheme.DIVIDER);

		if (this.confirmingDiscard && hasEffectiveUnsavedChanges()) {
			int diffFromOpened = this.settings.countDifferencesFrom(this.history.openedSnapshot());
			Component prompt = diffFromOpened > 0
				? CubicStudioTheme.tr("warning.discard_prompt", Integer.toString(diffFromOpened))
				: CubicStudioTheme.tr("warning.discard_prompt_generic");
			int rightLimit = this.keepEditingBtn != null ? this.keepEditingBtn.getX() - 8 : this.width / 2;
			int w = Math.max(60, rightLimit - this.margin);
			CubicStudioTheme.drawStatusBanner(g, this.font, prompt, this.margin, barY + 5, w, BOTTOM_BAR_H - 10, CubicStudioTheme.ACCENT_MODIFIED);
			return;
		}

		int rightLimit = this.cancelBtn != null ? this.cancelBtn.getX() - 8 : this.width / 2;
		int avail = Math.max(20, rightLimit - this.margin);
		int textY = barY + (BOTTOM_BAR_H - 8) / 2;
		if (hasSyntaxInvalidField()) {
			String err = CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("warning.invalid_fields").getString(), avail);
			g.text(this.font, err, this.margin, textY, CubicStudioTheme.ACCENT_ERROR);
		} else if (hasEffectiveUnsavedChanges()) {
			g.fill(this.margin, barY + (BOTTOM_BAR_H - 5) / 2, this.margin + 5, barY + (BOTTOM_BAR_H + 5) / 2, CubicStudioTheme.ACCENT_MODIFIED);
			String msg = CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("status.unsaved_changes").getString(), Math.max(12, avail - 10));
			g.text(this.font, msg, this.margin + 10, textY, CubicStudioTheme.ACCENT_MODIFIED);
		} else {
			String summary = CubicStudioTheme.tr("status.layer_count", Integer.toString(this.settings.layers.size())).getString();
			g.text(this.font, CubicStudioTheme.ellipsis(this.font, summary, avail), this.margin, textY, CubicStudioTheme.TEXT_SECONDARY);
		}
	}

	private void renderBiomeDropdownOverlay(GuiGraphicsExtractor g) {
		updateBiomeDropdownGeometry();
		int dx = this.dropdownX;
		int dy = this.dropdownY;
		int dw = this.dropdownW;
		int dh = this.dropdownH;

		// Soft drop shadow + elevated dark-glass popup container
		g.fill(dx + 3, dy + 3, dx + dw + 3, dy + dh + 3, 0x77000000);
		CubicStudioTheme.drawRoundedRect(g, dx, dy, dw, dh, CubicStudioTheme.BG_POPUP, CubicStudioTheme.BORDER_ACTIVE);

		// Search input box frame
		int searchBoxX = dx + 5;
		int searchBoxY = dy + 5;
		int searchBoxW = dw - 10;
		int searchBoxH = 17;
		CubicStudioTheme.drawRoundedRect(
			g, searchBoxX, searchBoxY, searchBoxW, searchBoxH,
			CubicStudioTheme.BG_INPUT,
			this.biomeSearchBox.isFocused() ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_SUBTLE
		);
		this.biomeSearchBox.extractRenderState(g);

		// Scissored biome list
		int listTop = dropdownListTop();
		int listH = dropdownListHeight();
		int listRight = dx + dw - 10;
		int mx = g.mouseX();
		int my = g.mouseY();
		int maxS = dropdownMaxScroll();
		this.biomeDropdownScroll = Math.max(0, Math.min(maxS, this.biomeDropdownScroll));

		g.enableScissor(dx + 3, listTop, listRight, listTop + listH);
		for (int i = 0; i < this.filteredBiomes.size(); i++) {
			int ry = listTop + i * DROPDOWN_ROW_H - this.biomeDropdownScroll;
			if (ry + DROPDOWN_ROW_H < listTop || ry > listTop + listH) {
				continue;
			}
			Identifier id = this.filteredBiomes.get(i);
			boolean selected = id.toString().equals(this.settings.biome);
			boolean hovered = mx >= dx + 3 && mx < listRight && my >= Math.max(listTop, ry) && my < Math.min(listTop + listH, ry + DROPDOWN_ROW_H);
			if (selected) {
				g.fill(dx + 4, ry, listRight - 1, ry + DROPDOWN_ROW_H, CubicStudioTheme.BG_CONTROL_ACTIVE);
				g.fill(dx + 4, ry, dx + 6, ry + DROPDOWN_ROW_H, CubicStudioTheme.ACCENT_PRIMARY);
			} else if (hovered) {
				g.fill(dx + 4, ry, listRight - 1, ry + DROPDOWN_ROW_H, CubicStudioTheme.BG_CONTROL_HOVER);
				g.requestCursor(CursorTypes.POINTING_HAND);
			}
			String nice = formatBiomeDisplayName(id.toString());
			String shown = CubicStudioTheme.ellipsis(this.font, nice, Math.max(20, listRight - dx - 16));
			g.text(
				this.font,
				shown,
				dx + 10,
				ry + (DROPDOWN_ROW_H - 8) / 2,
				selected || hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY
			);
		}
		g.disableScissor();

		if (maxS > 0) {
			CubicStudioTheme.drawScrollbar(
				g, dx + dw - 8, listTop, listH, this.biomeDropdownScroll, maxS, listH, this.draggingDropdownScrollbar
			);
		}
	}

	// ---- Input Handling ----

	@Override
	public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		// 1. Biome searchable dropdown takes priority when open
		if (this.biomeDropdownOpen) {
			return handleBiomeDropdownClick(event, doubleClick);
		}

		// 2. Scrollbar drag on left SmoothScrollList
		if (this.scrollList.mouseClicked(event)) {
			return true;
		}

		// 3. Cutaway preview drag pan
		if (event.isLeftMouse()
			&& mx >= this.previewPlotX && mx < this.previewPlotX + this.previewPlotW
			&& my >= this.previewPlotY && my < this.previewPlotY + this.previewPlotH) {
			this.draggingCutaway = true;
			setFocused(null);
			return true;
		}

		// 4. Route clicks: non-scroll controls first, then scroll widgets ONLY when pointer is inside scroll viewport
		boolean inScrollViewport = this.scrollList.isInsideViewport(mx, my);
		GuiEventListener prevFocus = getFocused();
		for (GuiEventListener child : List.copyOf(children())) {
			if (child == this.biomeSearchBox) {
				continue;
			}
			if (this.scrollList.isTrackedWidget(child)) {
				continue;
			}
			if (child.mouseClicked(event, doubleClick)) {
				if (getFocused() == prevFocus && children().contains(child) && child.shouldTakeFocusAfterInteraction()) {
					setFocused(child);
				}
				if (event.isLeftMouse()) {
					setDragging(true);
				}
				return true;
			}
		}

		if (inScrollViewport) {
			for (AbstractWidget widget : List.copyOf(this.scrollList.widgets())) {
				if (widget.mouseClicked(event, doubleClick)) {
					if (getFocused() == prevFocus && children().contains(widget) && widget.shouldTakeFocusAfterInteraction()) {
						setFocused(widget);
					}
					if (event.isLeftMouse()) {
						setDragging(true);
					}
					return true;
				}
			}
		}

		setFocused(null);
		return false;
	}

	private boolean handleBiomeDropdownClick(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();
		updateBiomeDropdownGeometry();

		boolean inside = mx >= this.dropdownX && mx < this.dropdownX + this.dropdownW
			&& my >= this.dropdownY && my < this.dropdownY + this.dropdownH;
		if (!inside) {
			closeBiomeDropdown();
			return true;
		}

		// Search input click
		if (my < dropdownListTop()) {
			setFocused(this.biomeSearchBox);
			this.biomeSearchBox.setFocused(true);
			double cx = Math.max(this.biomeSearchBox.getX(), Math.min(this.biomeSearchBox.getRight() - 1, mx));
			double cy = Math.max(this.biomeSearchBox.getY(), Math.min(this.biomeSearchBox.getBottom() - 1, my));
			this.biomeSearchBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			return true;
		}

		// Scrollbar click
		int maxS = dropdownMaxScroll();
		int barX = this.dropdownX + this.dropdownW - 8;
		int listTop = dropdownListTop();
		int listH = dropdownListHeight();
		if (maxS > 0 && event.isLeftMouse() && mx >= barX - 3 && mx <= this.dropdownX + this.dropdownW) {
			int thumbH = Math.max(18, Math.min(listH, (int) ((long) listH * listH / ((long) listH + maxS))));
			int thumbY = listTop + (int) Math.round(((double) this.biomeDropdownScroll / maxS) * (listH - thumbH));
			this.draggingDropdownScrollbar = true;
			if (my >= thumbY && my <= thumbY + thumbH) {
				this.dropdownDragOffset = (int) Math.round(my - thumbY);
			} else {
				this.dropdownDragOffset = thumbH / 2;
				updateDropdownScrollFromMouseY(my, listTop, listH, thumbH, maxS);
			}
			return true;
		}

		// Row click
		if (event.isLeftMouse() && my >= listTop && my < listTop + listH) {
			int rowIdx = (int) ((my - listTop + this.biomeDropdownScroll) / DROPDOWN_ROW_H);
			if (rowIdx >= 0 && rowIdx < this.filteredBiomes.size()) {
				this.settings.biome = this.filteredBiomes.get(rowIdx).toString();
				closeBiomeDropdown();
				commitHistory();
				return true;
			}
		}
		return true;
	}

	private void updateDropdownScrollFromMouseY(double mouseY, int listTop, int listH, int thumbH, int maxS) {
		int span = Math.max(1, listH - thumbH);
		double ratio = (mouseY - this.dropdownDragOffset - listTop) / span;
		this.biomeDropdownScroll = (int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * maxS);
	}

	@Override
	public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
		if (this.draggingDropdownScrollbar) {
			int maxS = dropdownMaxScroll();
			if (maxS > 0) {
				int listTop = dropdownListTop();
				int listH = dropdownListHeight();
				int thumbH = Math.max(18, Math.min(listH, (int) ((long) listH * listH / ((long) listH + maxS))));
				updateDropdownScrollFromMouseY(event.y(), listTop, listH, thumbH, maxS);
			}
			return true;
		}
		if (this.scrollList.mouseDragged(event)) {
			return true;
		}
		if (this.draggingCutaway) {
			this.cutawayPanPx += dy;
			double maxPan = Math.max(120.0, this.previewPlotH * this.cutawayZoom);
			this.cutawayPanPx = Math.max(-maxPan, Math.min(maxPan, this.cutawayPanPx));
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
		if (this.scrollList.mouseReleased(event)) {
			return true;
		}
		if (this.draggingCutaway) {
			this.draggingCutaway = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.biomeDropdownOpen) {
			if (mouseX >= this.dropdownX && mouseX < this.dropdownX + this.dropdownW
				&& mouseY >= this.dropdownY && mouseY < this.dropdownY + this.dropdownH) {
				int maxS = dropdownMaxScroll();
				this.biomeDropdownScroll = Math.max(0, Math.min(maxS, this.biomeDropdownScroll - (int) Math.round(scrollY * 24.0)));
				return true;
			}
			return false;
		}

		// Right-pane cutaway zoom around cursor
		if (mouseX >= this.previewPlotX && mouseX < this.previewPlotX + this.previewPlotW
			&& mouseY >= this.previewPlotY && mouseY < this.previewPlotY + this.previewPlotH) {
			double factor = scrollY > 0.0 ? 1.18 : (1.0 / 1.18);
			double prevZoom = this.cutawayZoom;
			double nextZoom = Math.max(0.45, Math.min(24.0, prevZoom * factor));
			double cursorRel = mouseY - (this.previewPlotY + 12) - this.cutawayPanPx;
			this.cutawayZoom = nextZoom;
			this.cutawayPanPx -= cursorRel * (nextZoom / prevZoom - 1.0);
			return true;
		}

		// Left-pane smooth scroll (zero rebuildWidgets!)
		if (this.scrollList.mouseScrolled(mouseX, mouseY, scrollY)) {
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(@NonNull KeyEvent event) {
		if (event.isEscape()) {
			if (this.biomeDropdownOpen) {
				closeBiomeDropdown();
				return true;
			}
			if (this.confirmingDiscard) {
				this.confirmingDiscard = false;
				syncDynamicUiState();
				return true;
			}
			requestCancel();
			return true;
		}

		if (this.biomeDropdownOpen && this.biomeSearchBox != null) {
			if (event.isConfirmation() && !this.filteredBiomes.isEmpty()) {
				this.settings.biome = this.filteredBiomes.get(0).toString();
				closeBiomeDropdown();
				commitHistory();
				return true;
			}
			return this.biomeSearchBox.keyPressed(event);
		}

		// Global Undo / Redo shortcuts (Ctrl+Z, Ctrl+Shift+Z, Ctrl+Y)
		if (event.hasControlDownWithQuirk() && !event.hasAltDown()) {
			int shortcut = event.shortcutKey();
			if (shortcut == InputConstants.KEYCODE_Z) {
				if (event.hasShiftDown()) {
					performRedo();
				} else {
					performUndo();
				}
				return true;
			}
			if (shortcut == InputConstants.KEYCODE_Y) {
				performRedo();
				return true;
			}
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(@NonNull CharacterEvent event) {
		if (this.biomeDropdownOpen && this.biomeSearchBox != null) {
			return this.biomeSearchBox.charTyped(event);
		}
		return super.charTyped(event);
	}

	@Override
	public boolean preeditUpdated(@NonNull PreeditEvent event) {
		if (this.biomeDropdownOpen && this.biomeSearchBox != null) {
			return this.biomeSearchBox.preeditUpdated(event);
		}
		return super.preeditUpdated(event);
	}

	@Override
	public void onClose() {
		requestCancel();
	}

	// ---- Formatting & Geological Color Helpers ----

	private Component formatBiomeButtonLabel() {
		String prefix = CubicStudioTheme.tr("field.biome").getString();
		String nice = formatBiomeDisplayName(this.settings.biome);
		return Component.literal(prefix + ": " + nice + " \u25BE");
	}

	private static Component localizedPresetName(String presetKey) {
		return switch (presetKey) {
			case "Default Cubic Flat" -> CubicStudioTheme.tr("flat_preset.default");
			case "Classic Flat" -> CubicStudioTheme.tr("flat_preset.classic");
			case "Deep Stone (-1024..260)" -> CubicStudioTheme.tr("flat_preset.deep_stone");
			case "Water World" -> CubicStudioTheme.tr("flat_preset.water_world");
			case "The Void" -> CubicStudioTheme.tr("flat_preset.void");
			default -> Component.literal(presetKey);
		};
	}

	private static String formatBiomeDisplayName(String biomeId) {
		if (biomeId == null || biomeId.isBlank()) {
			return "Plains";
		}
		String path = biomeId.contains(":") ? biomeId.substring(biomeId.indexOf(':') + 1) : biomeId;
		String[] parts = path.split("_");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(part.charAt(0)));
			if (part.length() > 1) {
				sb.append(part.substring(1));
			}
		}
		return sb.isEmpty() ? biomeId : sb.toString();
	}

	private static String formatCompactBigInt(BigInteger value) {
		BigInteger abs = value.abs();
		String sign = value.signum() < 0 ? "-" : "";
		if (abs.compareTo(BigInteger.valueOf(10_000L)) < 0) {
			return value.toString();
		}
		double d = abs.doubleValue();
		if (d >= 1.0e12) {
			return sign + String.format(Locale.ROOT, "%.1fT", d / 1.0e12);
		}
		if (d >= 1.0e9) {
			return sign + String.format(Locale.ROOT, "%.1fB", d / 1.0e9);
		}
		if (d >= 1.0e6) {
			return sign + String.format(Locale.ROOT, "%.1fM", d / 1.0e6);
		}
		return sign + String.format(Locale.ROOT, "%.1fK", d / 1.0e3);
	}

	private static String formatCompactLong(long value) {
		return formatCompactBigInt(BigInteger.valueOf(value));
	}

	private static double niceStep(double raw) {
		double abs = Math.max(1.0, Math.abs(raw));
		double mag = Math.pow(10.0, Math.floor(Math.log10(abs)));
		double norm = abs / mag;
		if (norm <= 1.5) {
			return mag;
		}
		if (norm <= 3.5) {
			return 2.0 * mag;
		}
		if (norm <= 7.5) {
			return 5.0 * mag;
		}
		return 10.0 * mag;
	}

	private static int blockPrimaryColor(BlockState state) {
		Block block = state.getBlock();
		if (block == Blocks.GRASS_BLOCK) return 0xFF5D9B3E;
		if (block == Blocks.DIRT || block == Blocks.COARSE_DIRT || block == Blocks.ROOTED_DIRT) return 0xFF7A5638;
		if (block == Blocks.PODZOL) return 0xFF6E4E2E;
		if (block == Blocks.MYCELIUM) return 0xFF7B6E7D;
		if (block == Blocks.MUD) return 0xFF3C3842;
		if (block == Blocks.STONE || block == Blocks.COBBLESTONE || block == Blocks.ANDESITE) return 0xFF7E828A;
		if (block == Blocks.GRANITE) return 0xFF9A6B59;
		if (block == Blocks.DIORITE || block == Blocks.CALCITE) return 0xFFC7C8CC;
		if (block == Blocks.TUFF) return 0xFF676B63;
		if (block == Blocks.DEEPSLATE || block == Blocks.COBBLED_DEEPSLATE) return 0xFF474A54;
		if (block == Blocks.BEDROCK) return 0xFF2B2C32;
		if (block == Blocks.SAND) return 0xFFD9CC96;
		if (block == Blocks.RED_SAND) return 0xFFBE662C;
		if (block == Blocks.SANDSTONE) return 0xFFD1C28B;
		if (block == Blocks.RED_SANDSTONE) return 0xFFB55D26;
		if (block == Blocks.GRAVEL) return 0xFF837F7E;
		if (block == Blocks.CLAY) return 0xFF99A0B0;
		if (block == Blocks.WATER) return 0xFF2563EB;
		if (block == Blocks.LAVA) return 0xFFEA580C;
		if (block == Blocks.SNOW_BLOCK || block == Blocks.POWDER_SNOW) return 0xFFE8F1F8;
		if (block == Blocks.ICE || block == Blocks.PACKED_ICE || block == Blocks.BLUE_ICE) return 0xFF88B6F0;
		if (block == Blocks.NETHERRACK || block == Blocks.CRIMSON_NYLIUM) return 0xFF6B2828;
		if (block == Blocks.SOUL_SAND || block == Blocks.SOUL_SOIL) return 0xFF4D3B30;
		if (block == Blocks.BASALT || block == Blocks.BLACKSTONE) return 0xFF38373E;
		if (block == Blocks.END_STONE) return 0xFFD9D59E;
		if (block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) return 0xFF251A3B;
		if (block == Blocks.GLOWSTONE) return 0xFFE5B95C;
		if (block == Blocks.MAGMA_BLOCK) return 0xFF99391B;

		String id = BlockStateStringCodec.formatId(state).toLowerCase(Locale.ROOT);
		if (id.contains("deepslate_") && id.contains("_ore")) return 0xFF4A4D57;
		if (id.contains("nether_") && id.contains("_ore")) return 0xFF6E2B2B;
		if (id.contains("_ore")) return 0xFF7A7E86;

		int mapCol = block.defaultMapColor().col;
		if (mapCol != 0) {
			return 0xFF000000 | mapCol;
		}
		return 0xFF64748B;
	}

	private static int oreSpeckleColor(BlockState state) {
		String id = BlockStateStringCodec.formatId(state).toLowerCase(Locale.ROOT);
		if (!id.contains("_ore") && !id.contains("ancient_debris")) {
			return 0;
		}
		if (id.contains("diamond")) return 0xFF38E8E8;
		if (id.contains("emerald")) return 0xFF22C55E;
		if (id.contains("gold")) return 0xFFFACC15;
		if (id.contains("iron")) return 0xFFD6B496;
		if (id.contains("copper")) return 0xFFE87A48;
		if (id.contains("redstone")) return 0xFFEF4444;
		if (id.contains("lapis")) return 0xFF2563EB;
		if (id.contains("coal")) return 0xFF1F2329;
		if (id.contains("quartz")) return 0xFFF1F5F9;
		if (id.contains("ancient_debris")) return 0xFF8A5E4B;
		return 0xFFCBD5E1;
	}

	private static int darkenColor(int argb, double factor) {
		int a = (argb >>> 24) & 0xFF;
		int r = (int) Math.max(0, Math.min(255, ((argb >>> 16) & 0xFF) * factor));
		int gr = (int) Math.max(0, Math.min(255, ((argb >>> 8) & 0xFF) * factor));
		int b = (int) Math.max(0, Math.min(255, (argb & 0xFF) * factor));
		return (a << 24) | (r << 16) | (gr << 8) | b;
	}

	private static int brightenColor(int argb, double factor) {
		return darkenColor(argb, factor);
	}
}
