package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;
import org.jspecify.annotations.NonNull;

/**
 * Minimalist dark-glass preset gallery and non-destructive JSON editor for Custom Cubic worlds.
 */
public final class CubicPresetsScreen extends Screen {
	private static final long COPIED_TOAST_MS = 2400L;

	private final Screen parent;
	private final CustomCubicSettings initialSettings;
	private final Consumer<CustomCubicSettings> onApply;
	private final List<PresetEntry> presets = new ArrayList<>();

	private CustomCubicSettings lastValidSettings;
	private String compactText;
	private String prettyText;
	private boolean valid = true;
	private Component validationMessage;
	private boolean syncing;
	private long copiedUntilMs;

	// Layout rects
	private int margin;
	private int headerH;
	private int bottomBarH;
	private int galleryHeaderY;
	private int galleryViewportX;
	private int galleryViewportY;
	private int galleryViewportW;
	private int galleryViewportH;
	private int galleryContentH;
	private int galleryScrollY;
	private boolean galleryScrollable;
	private boolean draggingGalleryScrollbar;
	private int galleryDragOffset;
	private int compactLabelY;
	private int compactFrameX;
	private int compactFrameY;
	private int compactFrameW;
	private int compactFrameH;
	private int prettyLabelY;
	private int prettyFrameX;
	private int prettyFrameY;
	private int prettyFrameW;
	private int prettyFrameH;
	private int statusBannerY;
	private int statusBannerH;

	// Widgets
	private final List<PresetCardSlot> galleryCards = new ArrayList<>();
	private EditBox compactBox;
	private MultiLineEditBox prettyBox;
	private CubicGuiWidgets.StudioButton formatBtn;
	private CubicGuiWidgets.StudioButton copyBtn;
	private CubicGuiWidgets.StudioButton restoreValidBtn;
	private CubicGuiWidgets.StudioButton restoreOpenedBtn;
	private CubicGuiWidgets.StudioButton resetDefaultsBtn;
	private CubicGuiWidgets.StudioButton applyBtn;
	private CubicGuiWidgets.StudioButton cancelBtn;

	private record PresetEntry(CustomCubicSettings.PresetMeta meta, CustomCubicSettings sample) {
	}

	private record PresetCardSlot(PresetCardWidget widget, int baseY) {
	}

	public CubicPresetsScreen(
		Screen parent,
		CustomCubicSettings currentSettings,
		Consumer<CustomCubicSettings> onApply
	) {
		super(CubicStudioTheme.tr("title.presets"));
		this.parent = parent;
		this.initialSettings = currentSettings != null ? currentSettings.copy() : CustomCubicSettings.defaults();
		this.lastValidSettings = this.initialSettings.copy();
		this.onApply = onApply;
		this.compactText = this.initialSettings.toJson(false);
		this.prettyText = this.initialSettings.toJson(true);
		this.validationMessage = CubicStudioTheme.tr("status.valid_json");

		for (CustomCubicSettings.PresetMeta meta : CustomCubicSettings.builtInPresetMeta()) {
			this.presets.add(new PresetEntry(meta, meta.create()));
		}
	}

	@Override
	protected void init() {
		this.galleryCards.clear();
		this.draggingGalleryScrollbar = false;
		boolean ultraCompactH = this.height <= 260;
		boolean compactH = this.height < 320;
		this.margin = this.width >= 720 ? 14 : (ultraCompactH ? 6 : 8);
		this.headerH = ultraCompactH ? 22 : (compactH ? 26 : 30);
		this.bottomBarH = ultraCompactH ? 24 : (compactH ? 26 : 32);
		this.statusBannerH = ultraCompactH ? 16 : (compactH ? 16 : 18);

		int contentW = Math.max(200, this.width - this.margin * 2);
		int y = this.headerH + (ultraCompactH ? 3 : (compactH ? 4 : 8));

		// 1. Built-in Preset Card Gallery (sizes columns dynamically so all 7 preset titles fit with zero truncation)
		this.galleryHeaderY = y;
		y += ultraCompactH ? 11 : (compactH ? 12 : 14);

		int maxTitleAndBadgeW = 140;
		for (PresetEntry entry : this.presets) {
			int tw = this.font.width(CubicStudioTheme.tr(entry.meta().langKey()));
			int bw = this.font.width(CubicStudioTheme.tr(entry.meta().categoryBadgeKey())) + 8;
			maxTitleAndBadgeW = Math.max(maxTitleAndBadgeW, tw + bw + 18);
		}

		int cardGapX = compactH ? 5 : 6;
		int cardGapY = ultraCompactH ? 3 : (compactH ? 3 : 5);
		int cols = pickPresetColumns(contentW, cardGapX, maxTitleAndBadgeW, this.presets.size());
		int rows = Math.max(1, (this.presets.size() + cols - 1) / cols);

		int cardH;
		if (ultraCompactH) {
			cardH = 20;
		} else if (compactH) {
			cardH = rows <= 2 ? 28 : 20;
		} else if (this.height >= 450) {
			cardH = rows <= 2 ? 44 : 38;
		} else if (this.height >= 360) {
			cardH = rows <= 2 ? 36 : 30;
		} else {
			cardH = rows <= 2 ? 30 : 24;
		}

		this.galleryContentH = rows * cardH + Math.max(0, rows - 1) * cardGapY;
		int maxGalleryH = ultraCompactH
			? Math.min(this.galleryContentH, 44)
			: (this.height < 300 ? Math.min(this.galleryContentH, 66)
			: (compactH ? Math.min(this.galleryContentH, 92)
			: Math.min(this.galleryContentH, Math.max(100, (this.height - this.headerH - this.bottomBarH) / 2 - 16))));
		this.galleryScrollable = this.galleryContentH > maxGalleryH;
		this.galleryViewportX = this.margin;
		this.galleryViewportY = y;
		this.galleryViewportW = contentW;
		this.galleryViewportH = this.galleryScrollable ? maxGalleryH : this.galleryContentH;
		this.galleryScrollY = Math.max(0, Math.min(maxGalleryScroll(), this.galleryScrollY));

		int cardAreaW = this.galleryScrollable ? Math.max(120, contentW - 10) : contentW;
		int cardW = Math.max(80, (cardAreaW - cardGapX * (cols - 1)) / cols);

		for (int i = 0; i < this.presets.size(); i++) {
			int r = i / cols;
			int c = i % cols;
			int cx = this.margin + c * (cardW + cardGapX);
			int cw = (c == cols - 1 && (r < rows - 1 || this.presets.size() % cols == 0))
				? Math.max(80, this.margin + cardAreaW - cx)
				: cardW;
			int baseY = r * (cardH + cardGapY);
			PresetEntry entry = this.presets.get(i);
			PresetCardWidget card = new PresetCardWidget(cx, this.galleryViewportY + baseY - this.galleryScrollY, cw, cardH, entry);
			if (this.galleryScrollable) {
				addWidget(card);
			} else {
				addRenderableWidget(card);
			}
			this.galleryCards.add(new PresetCardSlot(card, baseY));
		}
		y += this.galleryViewportH + (ultraCompactH ? 4 : (compactH ? 6 : 10));

		// 2. Compact Share String bar
		this.compactLabelY = y;
		y += ultraCompactH ? 10 : 11;
		this.compactFrameX = this.margin;
		this.compactFrameY = y;
		this.compactFrameW = contentW;
		this.compactFrameH = ultraCompactH ? 16 : (compactH ? 18 : 20);

		this.compactBox = new EditBox(
			this.font,
			this.compactFrameX + 6,
			this.compactFrameY + (this.compactFrameH - 8) / 2,
			Math.max(40, this.compactFrameW - 12),
			10,
			CubicStudioTheme.tr("section.compact_json")
		);
		this.compactBox.setBordered(false);
		this.compactBox.setMaxLength(131072);
		this.compactBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		this.syncing = true;
		try {
			this.compactBox.setValue(this.compactText);
			this.compactBox.moveCursorToStart(false);
		} finally {
			this.syncing = false;
		}
		this.compactBox.setResponder(this::onCompactEdited);
		addRenderableWidget(this.compactBox);
		y += this.compactFrameH + (ultraCompactH ? 4 : (compactH ? 5 : 8));

		// 3. Utility Action Bar (natural-width allocation prevents truncating longer labels like "Restore Last Valid")
		int utilH = ultraCompactH ? 16 : (compactH ? 18 : 20);
		int utilGap = compactH ? 4 : 6;

		Component formatLbl = CubicStudioTheme.tr("action.format");
		Component copyLbl = CubicStudioTheme.tr("action.copy");
		Component restoreValidLbl = CubicStudioTheme.tr("action.restore_valid");
		Component restoreOpenedLbl = CubicStudioTheme.tr("action.restore_opened");
		Component resetLbl = CubicStudioTheme.tr("action.reset_all");

		int pad = compactH ? 18 : 20;
		int[] desired = {
			this.font.width(formatLbl) + pad,
			this.font.width(copyLbl) + pad,
			this.font.width(restoreValidLbl) + pad,
			this.font.width(restoreOpenedLbl) + pad,
			this.font.width(resetLbl) + pad
		};
		int[] utilWidths = distributeWidths(desired, contentW, utilGap);
		int ux = this.margin;

		this.formatBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			ux, y, utilWidths[0], utilH, this.font, formatLbl, CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::formatJson
		).tooltip(formatLbl));
		ux += utilWidths[0] + utilGap;

		this.copyBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			ux, y, utilWidths[1], utilH, this.font, copyLbl, CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::copyJsonToClipboard
		).tooltip(copyLbl));
		ux += utilWidths[1] + utilGap;

		this.restoreValidBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			ux, y, utilWidths[2], utilH, this.font, restoreValidLbl, CubicGuiWidgets.StudioButton.Variant.GHOST, this::restoreLastValid
		).tooltip(restoreValidLbl));
		ux += utilWidths[2] + utilGap;

		this.restoreOpenedBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			ux, y, utilWidths[3], utilH, this.font, restoreOpenedLbl, CubicGuiWidgets.StudioButton.Variant.GHOST, () -> loadSettings(this.initialSettings)
		).tooltip(restoreOpenedLbl));
		ux += utilWidths[3] + utilGap;

		this.resetDefaultsBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			ux, y, utilWidths[4], utilH, this.font, resetLbl, CubicGuiWidgets.StudioButton.Variant.GHOST, () -> loadSettings(CustomCubicSettings.defaults())
		).tooltip(resetLbl));

		y += utilH + (ultraCompactH ? 4 : (compactH ? 5 : 8));

		// 4. Pretty Formatted JSON Editor
		int statusGap = ultraCompactH ? 3 : (compactH ? 4 : 6);
		this.statusBannerY = this.height - this.bottomBarH - this.statusBannerH - statusGap;
		this.prettyLabelY = y;
		y += ultraCompactH ? 10 : 11;

		this.prettyFrameX = this.margin;
		this.prettyFrameY = y;
		this.prettyFrameW = contentW;
		this.prettyFrameH = Math.max(20, this.statusBannerY - this.prettyFrameY - statusGap);

		this.prettyBox = MultiLineEditBox.builder()
			.setX(this.prettyFrameX + 3)
			.setY(this.prettyFrameY + 2)
			.setShowBackground(false)
			.setShowDecorations(false)
			.setTextColor(CubicStudioTheme.TEXT_PRIMARY)
			.setTextShadow(false)
			.setCursorColor(CubicStudioTheme.ACCENT_PRIMARY)
			.build(this.font, Math.max(40, this.prettyFrameW - 6), Math.max(16, this.prettyFrameH - 4), CubicStudioTheme.tr("section.pretty_json"));
		this.prettyBox.setCharacterLimit(262144);
		this.syncing = true;
		try {
			this.prettyBox.setValue(this.prettyText);
		} finally {
			this.syncing = false;
		}
		this.prettyBox.setValueListener(this::onPrettyEdited);
		addRenderableWidget(this.prettyBox);

		// 5. Bottom action bar: Cancel + Apply
		int barY = this.height - this.bottomBarH;
		int btnH = ultraCompactH ? 18 : 20;
		int btnY = barY + (this.bottomBarH - btnH) / 2;

		Component applyLbl = CubicStudioTheme.tr("action.apply");
		Component cancelLbl = CubicStudioTheme.tr("action.cancel");
		int applyW = Math.max(84, this.font.width(applyLbl) + 26);
		int cancelW = Math.max(76, this.font.width(cancelLbl) + 24);

		this.applyBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.width - this.margin - applyW, btnY, applyW, btnH, this.font,
			applyLbl, CubicGuiWidgets.StudioButton.Variant.PRIMARY, this::applyAndClose
		));
		this.cancelBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			this.applyBtn.getX() - 8 - cancelW, btnY, cancelW, btnH, this.font,
			cancelLbl, CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::onClose
		));

		syncButtonStates();
	}

	private static int pickPresetColumns(int contentW, int gapX, int minCardW, int count) {
		if (count <= 1) {
			return 1;
		}
		int maxCols = Math.min(4, count);
		for (int c = maxCols; c >= 2; c--) {
			int cardW = (contentW - gapX * (c - 1)) / c;
			if (cardW >= minCardW) {
				return c;
			}
		}
		return contentW >= 340 ? 2 : 1;
	}

	private static int[] distributeWidths(int[] desired, int totalW, int gap) {
		int n = desired.length;
		int[] out = new int[n];
		int avail = Math.max(n * 32, totalW - gap * Math.max(0, n - 1));
		int sumDesired = 0;
		for (int w : desired) {
			sumDesired += Math.max(32, w);
		}

		int used = 0;
		if (sumDesired <= avail) {
			int extraPerItem = (avail - sumDesired) / n;
			for (int i = 0; i < n; i++) {
				int w = Math.max(32, desired[i]) + extraPerItem;
				out[i] = w;
				used += w;
			}
		} else {
			for (int i = 0; i < n; i++) {
				int w = Math.max(32, (int) Math.floor((double) Math.max(32, desired[i]) * avail / sumDesired));
				out[i] = w;
				used += w;
			}
		}
		if (n > 0) {
			out[n - 1] = Math.max(32, out[n - 1] + (avail - used));
		}
		return out;
	}

	private int maxGalleryScroll() {
		return Math.max(0, this.galleryContentH - this.galleryViewportH);
	}

	private void updateGalleryCardPositions() {
		for (PresetCardSlot slot : this.galleryCards) {
			slot.widget().setY(this.galleryViewportY + slot.baseY() - this.galleryScrollY);
		}
	}

	private void loadSettings(CustomCubicSettings preset) {
		CustomCubicSettings copy = preset.copy();
		this.lastValidSettings = copy;
		this.compactText = copy.toJson(false);
		this.prettyText = copy.toJson(true);
		this.valid = true;
		this.validationMessage = CubicStudioTheme.tr("status.valid_json");

		this.syncing = true;
		try {
			if (this.compactBox != null) {
				this.compactBox.setValue(this.compactText);
				this.compactBox.moveCursorToStart(false);
			}
			if (this.prettyBox != null) {
				this.prettyBox.setValue(this.prettyText);
			}
		} finally {
			this.syncing = false;
		}
		syncButtonStates();
	}

	private void onCompactEdited(String text) {
		if (this.syncing) {
			return;
		}
		this.compactText = text == null ? "" : text;
		SettingsValidation.ValidationResult<CustomCubicSettings> result = SettingsValidation.validateCustomCubicJson(this.compactText);
		if (result.valid() && result.value() != null) {
			this.lastValidSettings = result.value().copy();
			this.valid = true;
			this.validationMessage = CubicStudioTheme.tr("status.valid_json");
			this.prettyText = this.lastValidSettings.toJson(true);
			this.syncing = true;
			try {
				if (this.prettyBox != null) {
					this.prettyBox.setValue(this.prettyText);
				}
			} finally {
				this.syncing = false;
			}
		} else {
			markInvalid(result);
		}
		syncButtonStates();
	}

	private void onPrettyEdited(String text) {
		if (this.syncing) {
			return;
		}
		this.prettyText = text == null ? "" : text;
		SettingsValidation.ValidationResult<CustomCubicSettings> result = SettingsValidation.validateCustomCubicJson(this.prettyText);
		if (result.valid() && result.value() != null) {
			this.lastValidSettings = result.value().copy();
			this.valid = true;
			this.validationMessage = CubicStudioTheme.tr("status.valid_json");
			this.compactText = this.lastValidSettings.toJson(false);
			this.syncing = true;
			try {
				if (this.compactBox != null) {
					this.compactBox.setValue(this.compactText);
				}
			} finally {
				this.syncing = false;
			}
		} else {
			markInvalid(result);
		}
		syncButtonStates();
	}

	private void markInvalid(SettingsValidation.ValidationResult<CustomCubicSettings> result) {
		this.valid = false;
		Component reason;
		if (result.fullTranslationKey() != null) {
			reason = Component.translatable(result.fullTranslationKey(), result.errorArgs());
		} else if (result.fallbackDetail() != null) {
			reason = Component.literal(result.fallbackDetail());
		} else {
			reason = Component.literal("Syntax error");
		}
		this.validationMessage = CubicStudioTheme.tr("status.invalid_json", reason);
	}

	private void formatJson() {
		String activeText = (this.compactBox != null && this.compactBox.isFocused()) ? this.compactText : this.prettyText;
		SettingsValidation.ValidationResult<CustomCubicSettings> result = SettingsValidation.validateCustomCubicJson(activeText);
		if (result.valid() && result.value() != null) {
			loadSettings(result.value());
		} else {
			markInvalid(result);
			syncButtonStates();
		}
	}

	private void copyJsonToClipboard() {
		String toCopy = (this.compactBox != null && this.compactBox.isFocused())
			? this.compactBox.getValue()
			: (this.prettyBox != null ? this.prettyBox.getValue() : this.prettyText);
		if (this.minecraft != null && this.minecraft.keyboardHandler != null) {
			this.minecraft.keyboardHandler.setClipboard(toCopy == null ? "" : toCopy);
			this.copiedUntilMs = System.currentTimeMillis() + COPIED_TOAST_MS;
		}
	}

	private void restoreLastValid() {
		loadSettings(this.lastValidSettings);
	}

	private void applyAndClose() {
		if (!this.valid) {
			return;
		}
		SettingsValidation.ValidationResult<CustomCubicSettings> result = SettingsValidation.validateCustomCubicJson(this.prettyText);
		if (!result.valid() || result.value() == null) {
			markInvalid(result);
			syncButtonStates();
			return;
		}
		this.lastValidSettings = result.value().copy();
		this.onApply.accept(this.lastValidSettings.copy());
		onClose();
	}

	private void syncButtonStates() {
		if (this.applyBtn != null) {
			this.applyBtn.active(this.valid);
			this.applyBtn.tooltip(this.valid ? null : this.validationMessage);
		}
		if (this.formatBtn != null) {
			this.formatBtn.active(this.valid);
		}
		if (this.restoreValidBtn != null) {
			boolean needsRestore = !this.valid
				|| !this.prettyText.equals(this.lastValidSettings.toJson(true))
				|| !this.compactText.equals(this.lastValidSettings.toJson(false));
			this.restoreValidBtn.active(needsRestore);
			this.restoreValidBtn.variant(this.valid
				? CubicGuiWidgets.StudioButton.Variant.GHOST
				: CubicGuiWidgets.StudioButton.Variant.WARNING);
		}
		if (this.restoreOpenedBtn != null) {
			boolean differsOpened = !this.valid || !this.lastValidSettings.equals(this.initialSettings);
			this.restoreOpenedBtn.active(differsOpened);
		}
		if (this.resetDefaultsBtn != null) {
			boolean differsDefault = !this.valid || !this.lastValidSettings.equals(CustomCubicSettings.defaults());
			this.resetDefaultsBtn.active(differsDefault);
		}
	}

	@Override
	public void extractRenderState(@NonNull GuiGraphicsExtractor g) {
		CubicStudioTheme.drawBackdrop(g, this.width, this.height);

		// Header bar
		g.fill(0, 0, this.width, this.headerH, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, this.headerH, CubicStudioTheme.DIVIDER);

		int titleY = (this.headerH - 8) / 2;
		int rightEdge = this.width - this.margin;

		// Validation badge in top-right header
		Component statusPill = this.valid ? CubicStudioTheme.tr("status.valid_json") : CubicStudioTheme.tr("status.invalid_json", "!");
		int pillBg = this.valid ? CubicStudioTheme.ACCENT_SUCCESS_FILL : CubicStudioTheme.ACCENT_ERROR_FILL;
		int pillFg = this.valid ? CubicStudioTheme.ACCENT_SUCCESS : CubicStudioTheme.ACCENT_ERROR;
		int statusPillW = this.font.width(statusPill) + 10;
		rightEdge -= statusPillW;
		CubicStudioTheme.drawBadge(g, this.font, statusPill, rightEdge, (this.headerH - 13) / 2, pillBg, pillFg);

		// Transient "Copied to clipboard" badge
		if (System.currentTimeMillis() < this.copiedUntilMs) {
			Component copiedComp = CubicStudioTheme.tr("status.copied");
			int copiedW = this.font.width(copiedComp) + 10;
			if (rightEdge - copiedW - 8 > this.margin + 80) {
				rightEdge -= copiedW + 6;
				CubicStudioTheme.drawBadge(
					g, this.font, copiedComp, rightEdge, (this.headerH - 13) / 2,
					CubicStudioTheme.ACCENT_PRIMARY_FILL, CubicStudioTheme.ACCENT_PRIMARY_HOVER
				);
			}
		}

		int titleMaxW = Math.max(40, rightEdge - this.margin - 8);
		g.text(this.font, CubicStudioTheme.ellipsis(this.font, getTitle().getString(), titleMaxW), this.margin, titleY, CubicStudioTheme.TEXT_PRIMARY);

		// Section header for presets
		int contentW = Math.max(200, this.width - this.margin * 2);
		CubicStudioTheme.drawSectionHeader(g, this.font, CubicStudioTheme.tr("section.built_in_presets"), this.margin, this.galleryHeaderY, contentW);

		// Scissored scrollable preset gallery when viewport height is tight
		if (this.galleryScrollable) {
			g.enableScissor(
				this.galleryViewportX,
				this.galleryViewportY,
				this.galleryViewportX + this.galleryViewportW,
				this.galleryViewportY + this.galleryViewportH
			);
			for (PresetCardSlot slot : this.galleryCards) {
				PresetCardWidget card = slot.widget();
				if (card.getBottom() >= this.galleryViewportY && card.getY() <= this.galleryViewportY + this.galleryViewportH) {
					card.extractRenderState(g);
				}
			}
			g.disableScissor();
			CubicStudioTheme.drawScrollbar(
				g,
				this.galleryViewportX + this.galleryViewportW - 6,
				this.galleryViewportY,
				this.galleryViewportH,
				this.galleryScrollY,
				maxGalleryScroll(),
				this.galleryViewportH,
				this.draggingGalleryScrollbar
			);
		}

		// Compact JSON label & framed dark-glass input (subtle hairline idle, soft accent focused, red invalid)
		g.text(this.font, CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("section.compact_json").getString(), contentW), this.margin, this.compactLabelY, CubicStudioTheme.TEXT_SECONDARY, false);
		int compactBorder = !this.valid
			? CubicStudioTheme.ACCENT_ERROR
			: (this.compactBox != null && this.compactBox.isFocused() ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_SUBTLE);
		CubicStudioTheme.drawRoundedRect(g, this.compactFrameX, this.compactFrameY, this.compactFrameW, this.compactFrameH, CubicStudioTheme.BG_INPUT, compactBorder);
		if (!this.valid) {
			g.fill(
				this.compactFrameX + 1,
				this.compactFrameY + 1,
				this.compactFrameX + this.compactFrameW - 1,
				this.compactFrameY + this.compactFrameH - 1,
				CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_ERROR, 0x16)
			);
		}

		// Pretty JSON label & framed multi-line editor panel
		g.text(this.font, CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("section.pretty_json").getString(), contentW), this.margin, this.prettyLabelY, CubicStudioTheme.TEXT_SECONDARY, false);
		int prettyBorder = !this.valid
			? CubicStudioTheme.ACCENT_ERROR
			: (this.prettyBox != null && this.prettyBox.isFocused() ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_SUBTLE);
		CubicStudioTheme.drawRoundedRect(g, this.prettyFrameX, this.prettyFrameY, this.prettyFrameW, this.prettyFrameH, CubicStudioTheme.BG_INPUT, prettyBorder);
		if (!this.valid) {
			g.fill(
				this.prettyFrameX + 1,
				this.prettyFrameY + 1,
				this.prettyFrameX + this.prettyFrameW - 1,
				this.prettyFrameY + this.prettyFrameH - 1,
				CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_ERROR, 0x14)
			);
		}

		// Live validation status banner
		int bannerAccent = this.valid ? CubicStudioTheme.ACCENT_SUCCESS : CubicStudioTheme.ACCENT_ERROR;
		CubicStudioTheme.drawStatusBanner(
			g, this.font, this.validationMessage,
			this.margin, this.statusBannerY, contentW, this.statusBannerH, bannerAccent
		);
		int mx = g.mouseX();
		int my = g.mouseY();
		if (!this.valid && mx >= this.margin && mx < this.margin + contentW
			&& my >= this.statusBannerY && my < this.statusBannerY + this.statusBannerH) {
			g.setTooltipForNextFrame(this.font, this.validationMessage, mx, my);
		}

		// Bottom action bar backdrop
		int barY = this.height - this.bottomBarH;
		g.fill(0, barY, this.width, this.height, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, barY, CubicStudioTheme.DIVIDER);

		super.extractRenderState(g);
	}

	@Override
	public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();
		if (this.galleryScrollable) {
			int maxS = maxGalleryScroll();
			int barX = this.galleryViewportX + this.galleryViewportW - 6;
			if (maxS > 0 && event.isLeftMouse()
				&& mx >= barX - 3 && mx <= this.galleryViewportX + this.galleryViewportW + 2
				&& my >= this.galleryViewportY && my <= this.galleryViewportY + this.galleryViewportH) {
				int thumbH = Math.max(16, Math.min(this.galleryViewportH, (int) ((long) this.galleryViewportH * this.galleryViewportH / ((long) this.galleryViewportH + maxS))));
				int thumbY = this.galleryViewportY + (int) Math.round(((double) this.galleryScrollY / maxS) * (this.galleryViewportH - thumbH));
				this.draggingGalleryScrollbar = true;
				if (my >= thumbY && my <= thumbY + thumbH) {
					this.galleryDragOffset = (int) Math.round(my - thumbY);
				} else {
					this.galleryDragOffset = thumbH / 2;
					updateGalleryScrollFromMouseY(my, thumbH, maxS);
				}
				return true;
			}
			boolean inGallery = mx >= this.galleryViewportX && mx < this.galleryViewportX + this.galleryViewportW - 8
				&& my >= this.galleryViewportY && my < this.galleryViewportY + this.galleryViewportH;
			if (inGallery) {
				for (PresetCardSlot slot : this.galleryCards) {
					if (slot.widget().mouseClicked(event, doubleClick)) {
						setFocused(slot.widget());
						return true;
					}
				}
			}
			// Route remaining clicks to non-gallery widgets
			var prevFocus = getFocused();
			for (var child : List.copyOf(children())) {
				if (child instanceof PresetCardWidget) {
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
		} else if (super.mouseClicked(event, doubleClick)) {
			return true;
		}

		if (event.isLeftMouse() && this.compactBox != null
			&& mx >= this.compactFrameX && mx < this.compactFrameX + this.compactFrameW
			&& my >= this.compactFrameY && my < this.compactFrameY + this.compactFrameH) {
			setFocused(this.compactBox);
			double cx = Math.max(this.compactBox.getX(), Math.min(this.compactBox.getRight() - 1, mx));
			double cy = Math.max(this.compactBox.getY(), Math.min(this.compactBox.getBottom() - 1, my));
			this.compactBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			return true;
		}
		return false;
	}

	private void updateGalleryScrollFromMouseY(double mouseY, int thumbH, int maxS) {
		int span = Math.max(1, this.galleryViewportH - thumbH);
		double ratio = (mouseY - this.galleryDragOffset - this.galleryViewportY) / span;
		this.galleryScrollY = (int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * maxS);
		updateGalleryCardPositions();
	}

	@Override
	public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
		if (this.draggingGalleryScrollbar) {
			int maxS = maxGalleryScroll();
			if (maxS > 0) {
				int thumbH = Math.max(16, Math.min(this.galleryViewportH, (int) ((long) this.galleryViewportH * this.galleryViewportH / ((long) this.galleryViewportH + maxS))));
				updateGalleryScrollFromMouseY(event.y(), thumbH, maxS);
			}
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(@NonNull MouseButtonEvent event) {
		if (this.draggingGalleryScrollbar) {
			this.draggingGalleryScrollbar = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.galleryScrollable
			&& mouseX >= this.galleryViewportX && mouseX < this.galleryViewportX + this.galleryViewportW
			&& mouseY >= this.galleryViewportY && mouseY < this.galleryViewportY + this.galleryViewportH) {
			int maxS = maxGalleryScroll();
			int next = Math.max(0, Math.min(maxS, this.galleryScrollY - (int) Math.round(scrollY * 18.0)));
			if (next != this.galleryScrollY) {
				this.galleryScrollY = next;
				updateGalleryCardPositions();
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	// ---- Preset Gallery Card Widget ----

	private final class PresetCardWidget extends AbstractWidget {
		private final PresetEntry entry;

		PresetCardWidget(int x, int y, int width, int height, PresetEntry entry) {
			super(x, y, width, height, CubicStudioTheme.tr(entry.meta().langKey()));
			this.entry = entry;
		}

		private boolean isActivePreset() {
			return CubicPresetsScreen.this.valid && this.entry.sample().equals(CubicPresetsScreen.this.lastValidSettings);
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			boolean active = isActivePreset();
			boolean hovered = this.isHovered;

			if (hovered) {
				g.requestCursor(CursorTypes.POINTING_HAND);
			}

			int badgeColor = badgeAccentFor(this.entry.meta().categoryBadgeKey());
			int accent = active ? CubicStudioTheme.ACCENT_PRIMARY : 0;
			CubicStudioTheme.drawCard(g, x, y, w, h, accent);

			if (active) {
				g.fill(x + 2, y + 1, x + w - 1, y + h - 1, CubicStudioTheme.ACCENT_PRIMARY_FILL);
				g.outline(x, y, w, h, CubicStudioTheme.ACCENT_PRIMARY);
			} else if (hovered) {
				g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0x0EFFFFFF);
				g.outline(x, y, w, h, CubicStudioTheme.BORDER_ACTIVE);
			}

			Component badgeComp = CubicStudioTheme.tr(this.entry.meta().categoryBadgeKey());
			int badgeW = CubicPresetsScreen.this.font.width(badgeComp) + 8;
			String fullTitle = getMessage().getString();
			int fullTitleW = CubicPresetsScreen.this.font.width(fullTitle);
			boolean showBadge = w >= fullTitleW + badgeW + 18;

			int titleX = x + 7;
			boolean singleRow = h < 26;
			int titleY = singleRow ? y + (h - 8) / 2 : (h < 32 ? y + 4 : y + 6);
			int titleMaxW = Math.max(16, w - 14 - (showBadge ? badgeW + 6 : 0));
			String shownTitle = CubicStudioTheme.ellipsis(CubicPresetsScreen.this.font, fullTitle, titleMaxW);
			g.text(
				CubicPresetsScreen.this.font,
				shownTitle,
				titleX,
				titleY,
				active ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_PRIMARY
			);

			if (showBadge) {
				int bx = x + w - badgeW - 5;
				int by = singleRow ? y + (h - 11) / 2 : (h < 32 ? y + 3 : y + 5);
				CubicStudioTheme.drawRoundedRect(
					g, bx, by, badgeW, 11,
					CubicStudioTheme.withAlpha(badgeColor, 0x26),
					CubicStudioTheme.withAlpha(badgeColor, 0x66)
				);
				g.text(CubicPresetsScreen.this.font, badgeComp.getString(), bx + 4, by + 2, badgeColor, false);
			}

			// Description preview (1 line in compact mode, up to 2 wrapped lines in roomy mode; full description in tooltip)
			Component descComp = CubicStudioTheme.tr(this.entry.meta().descriptionLangKey());
			int descY = titleY + 11;
			int descAvailH = y + h - descY - 2;
			if (!singleRow && descAvailH >= 8) {
				int descW = Math.max(20, w - 14);
				if (descAvailH >= 19) {
					List<FormattedCharSequence> lines = CubicPresetsScreen.this.font.split(descComp, descW);
					int maxLines = Math.min(2, lines.size());
					for (int li = 0; li < maxLines; li++) {
						g.text(CubicPresetsScreen.this.font, lines.get(li), titleX, descY + li * 9, CubicStudioTheme.TEXT_SECONDARY, false);
					}
				} else {
					String shownDesc = CubicStudioTheme.ellipsis(CubicPresetsScreen.this.font, descComp.getString(), descW);
					g.text(CubicPresetsScreen.this.font, shownDesc, titleX, descY, CubicStudioTheme.TEXT_SECONDARY, false);
				}
			}

			if (hovered) {
				List<Component> tooltip = new ArrayList<>(4);
				tooltip.add(getMessage().copy().withColor(CubicStudioTheme.TEXT_PRIMARY));
				tooltip.add(badgeComp.copy().withColor(badgeColor));
				tooltip.add(descComp.copy().withColor(CubicStudioTheme.TEXT_SECONDARY));
				g.setComponentTooltipForNextFrame(CubicPresetsScreen.this.font, tooltip, g.mouseX(), g.mouseY());
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			loadSettings(this.entry.sample());
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playDownSound(CubicPresetsScreen.this.minecraft.getSoundManager());
				loadSettings(this.entry.sample());
				return true;
			}
			return false;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	private static int badgeAccentFor(String badgeKey) {
		return switch (badgeKey) {
			case "preset.badge.balanced" -> CubicStudioTheme.ACCENT_PRIMARY;
			case "preset.badge.retro" -> CubicStudioTheme.ACCENT_MODIFIED;
			case "preset.badge.extreme" -> 0xFFF97316;
			case "preset.badge.underground" -> 0xFFA78BFA;
			case "preset.badge.sky" -> CubicStudioTheme.ACCENT_PRIMARY_HOVER;
			case "preset.badge.modern" -> CubicStudioTheme.ACCENT_SUCCESS;
			default -> CubicStudioTheme.ACCENT_PRIMARY;
		};
	}
}
