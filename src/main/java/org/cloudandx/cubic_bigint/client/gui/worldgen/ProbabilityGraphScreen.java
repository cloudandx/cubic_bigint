package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.cloudandx.cubic_bigint.worldgen.config.ProbabilityCurve;
import org.jspecify.annotations.NonNull;

/**
 * Minimalist dark-glass interactive piecewise-linear probability curve editor with translucent area fill,
 * live crosshair readout, and a synced Selected Point Inspector for exact coordinate entry.
 */
public final class ProbabilityGraphScreen extends Screen {
	private static final int HEADER_H = 30;
	private static final int BOTTOM_BAR_H = 32;
	private static final int LEFT_AXIS_W = 46;
	private static final int BOTTOM_AXIS_H = 18;

	private final Screen parent;
	private final Component customTitle;
	private final ProbabilityCurve initialCurve;
	private final List<ProbabilityCurve.Point> points;
	private final Consumer<ProbabilityCurve> onDone;

	// X axis = probability [0, 1], Y axis = block height
	private double minProb = -0.005;
	private double maxProb = 0.25;
	private double minHeight = -150.0;
	private double maxHeight = 150.0;

	private int selectedIndex = -1;
	private boolean draggingPoint;
	private boolean panning;
	private boolean updatingInspector;

	// Layout geometry
	private int margin;
	private boolean sideInspector;
	private int chartPanelX;
	private int chartPanelY;
	private int chartPanelW;
	private int chartPanelH;
	private int plotLeft;
	private int plotTop;
	private int plotRight;
	private int plotBottom;
	private int inspectorX;
	private int inspectorY;
	private int inspectorW;
	private int inspectorH;

	// Inspector controls
	private CubicGuiWidgets.StudioNumberField heightField;
	private CubicGuiWidgets.StudioNumberField probField;
	private CubicGuiWidgets.StudioButton deletePointBtn;

	public ProbabilityGraphScreen(
		Screen parent,
		String title,
		ProbabilityCurve curve,
		Consumer<ProbabilityCurve> onDone
	) {
		this(parent, title == null || title.isBlank() ? CubicStudioTheme.tr("title.prob_graph") : Component.literal(title), curve, onDone);
	}

	public ProbabilityGraphScreen(
		Screen parent,
		Component title,
		ProbabilityCurve curve,
		Consumer<ProbabilityCurve> onDone
	) {
		super(title != null ? title : CubicStudioTheme.tr("title.prob_graph"));
		this.parent = parent;
		this.customTitle = getTitle();
		this.initialCurve = curve != null ? curve : ProbabilityCurve.constant(0.05);
		this.points = new ArrayList<>(this.initialCurve.points());
		this.onDone = onDone;
		if (!this.points.isEmpty()) {
			this.selectedIndex = 0;
		}
		fitView();
	}

	private void fitView() {
		double highestProb = 0.05;
		double lowY = -140.0;
		double highY = 140.0;
		for (ProbabilityCurve.Point p : this.points) {
			if (p.value() > highestProb) {
				highestProb = p.value();
			}
			if (p.y() - 24.0 < lowY) {
				lowY = p.y() - 24.0;
			}
			if (p.y() + 24.0 > highY) {
				highY = p.y() + 24.0;
			}
		}
		this.minProb = -highestProb * 0.08;
		this.maxProb = Math.min(1.12, Math.max(0.08, highestProb * 1.25));
		this.minHeight = lowY;
		this.maxHeight = Math.max(lowY + 32.0, highY);
	}

	@Override
	protected void init() {
		this.margin = this.width >= 720 ? 14 : 10;
		int bodyTop = HEADER_H + 8;
		int bodyBottom = this.height - BOTTOM_BAR_H - 8;
		int bodyH = Math.max(80, bodyBottom - bodyTop);
		int contentW = Math.max(200, this.width - this.margin * 2);

		this.sideInspector = this.width >= 600;
		if (this.sideInspector) {
			this.inspectorW = Math.max(176, Math.min(220, this.width / 4));
			int gap = 10;
			this.chartPanelX = this.margin;
			this.chartPanelY = bodyTop;
			this.chartPanelW = Math.max(160, contentW - this.inspectorW - gap);
			this.chartPanelH = bodyH;

			this.inspectorX = this.chartPanelX + this.chartPanelW + gap;
			this.inspectorY = bodyTop;
			this.inspectorH = bodyH;
		} else {
			int inspectorBarH = 28;
			int gap = 6;
			this.chartPanelX = this.margin;
			this.chartPanelY = bodyTop;
			this.chartPanelW = contentW;
			this.chartPanelH = Math.max(56, bodyH - inspectorBarH - gap);

			this.inspectorX = this.margin;
			this.inspectorY = this.chartPanelY + this.chartPanelH + gap;
			this.inspectorW = contentW;
			this.inspectorH = inspectorBarH;
		}

		this.plotLeft = this.chartPanelX + LEFT_AXIS_W;
		this.plotTop = this.chartPanelY + 8;
		this.plotRight = this.chartPanelX + this.chartPanelW - 10;
		this.plotBottom = this.chartPanelY + this.chartPanelH - BOTTOM_AXIS_H - 4;

		initInspectorWidgets();
		initBottomBar();
		syncInspectorFromSelected();
	}

	private void initInspectorWidgets() {
		double curY = hasValidSelection() ? this.points.get(this.selectedIndex).y() : 0.0;
		double curP = hasValidSelection() ? this.points.get(this.selectedIndex).value() : 0.0;
		Component heightLbl = CubicStudioTheme.tr("graph.height_y");
		Component probLbl = CubicStudioTheme.tr("graph.probability");

		if (this.sideInspector) {
			int ix = this.inspectorX + 10;
			int iw = Math.max(80, this.inspectorW - 20);
			int iy = this.inspectorY + 28;
			int maxLabelW = Math.max(this.font.width(heightLbl), this.font.width(probLbl)) + 14;
			int inputW = Math.max(64, Math.min(iw - maxLabelW, iw * 3 / 5));

			this.heightField = addRenderableWidget(CubicGuiWidgets.StudioNumberField.forDouble(
				ix, iy, iw, 20, this.font, heightLbl,
				curY, curY, -1.0e9, 1.0e9, false, this::onInspectorHeightEdited
			).showResetButton(false).inputWidth(inputW));

			this.probField = addRenderableWidget(CubicGuiWidgets.StudioNumberField.forDouble(
				ix, iy + 28, iw, 20, this.font, probLbl,
				curP, curP, 0.0, 1.0, false, this::onInspectorProbEdited
			).showResetButton(false).inputWidth(inputW));

			this.deletePointBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
				ix, iy + 58, iw, 20, this.font, CubicStudioTheme.tr("action.delete"),
				CubicGuiWidgets.StudioButton.Variant.DANGER, this::deleteSelectedPoint
			));
		} else {
			// Compact horizontal inspector strip below chart with full non-truncated labels
			int pad = 8;
			int iy = this.inspectorY + (this.inspectorH - 19) / 2;
			int gap = 8;
			Component delLabel = CubicStudioTheme.tr("action.delete");
			int delW = Math.max(56, this.font.width(delLabel) + 18);
			int fieldsAvail = Math.max(100, this.inspectorW - pad * 2 - delW - gap * 2);
			int fieldW = fieldsAvail / 2;
			int hInputW = Math.max(52, fieldW - this.font.width(heightLbl) - 14);
			int pInputW = Math.max(52, (fieldsAvail - fieldW) - this.font.width(probLbl) - 14);

			this.heightField = addRenderableWidget(CubicGuiWidgets.StudioNumberField.forDouble(
				this.inspectorX + pad, iy, fieldW, 19, this.font, heightLbl,
				curY, curY, -1.0e9, 1.0e9, false, this::onInspectorHeightEdited
			).showResetButton(false).inputWidth(hInputW));

			this.probField = addRenderableWidget(CubicGuiWidgets.StudioNumberField.forDouble(
				this.inspectorX + pad + fieldW + gap, iy, fieldsAvail - fieldW, 19, this.font, probLbl,
				curP, curP, 0.0, 1.0, false, this::onInspectorProbEdited
			).showResetButton(false).inputWidth(pInputW));

			this.deletePointBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
				this.inspectorX + this.inspectorW - pad - delW, iy, delW, 19, this.font, delLabel,
				CubicGuiWidgets.StudioButton.Variant.DANGER, this::deleteSelectedPoint
			));
		}
	}

	private void initBottomBar() {
		int barY = this.height - BOTTOM_BAR_H;
		int btnH = 20;
		int btnY = barY + (BOTTOM_BAR_H - btnH) / 2;
		int gap = 6;

		Component revertLbl = CubicStudioTheme.tr("action.revert_opened");
		Component fitLbl = CubicStudioTheme.tr("action.fit_view");
		Component flatLbl = CubicStudioTheme.tr("action.flat_edges");
		Component cancelLbl = CubicStudioTheme.tr("action.cancel");
		Component doneLbl = CubicStudioTheme.tr("action.done");

		int doneW = Math.max(64, this.font.width(doneLbl) + 22);
		int cancelW = Math.max(62, this.font.width(cancelLbl) + 20);

		int doneX = this.width - this.margin - doneW;
		int cancelX = doneX - gap - cancelW;

		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			doneX, btnY, doneW, btnH, this.font, doneLbl,
			CubicGuiWidgets.StudioButton.Variant.PRIMARY, () -> {
				this.onDone.accept(new ProbabilityCurve(this.points));
				onClose();
			}
		));
		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			cancelX, btnY, cancelW, btnH, this.font, cancelLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::onClose
		));

		int pad = this.width < 520 ? 18 : 20;
		int revertW = Math.max(46, this.font.width(revertLbl) + pad);
		int fitW = Math.max(54, this.font.width(fitLbl) + pad);
		int flatW = Math.max(60, this.font.width(flatLbl) + pad);

		int leftAvail = Math.max(120, cancelX - this.margin - 10);
		int leftSum = revertW + fitW + flatW + gap * 2;
		if (leftSum > leftAvail) {
			double scale = (double) Math.max(96, leftAvail - gap * 2) / (revertW + fitW + flatW);
			revertW = Math.max(36, (int) Math.floor(revertW * scale));
			fitW = Math.max(38, (int) Math.floor(fitW * scale));
			flatW = Math.max(40, Math.max(36, leftAvail - gap * 2 - revertW - fitW));
		}

		int lx = this.margin;

		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			lx, btnY, revertW, btnH, this.font, revertLbl,
			CubicGuiWidgets.StudioButton.Variant.GHOST, () -> {
				this.points.clear();
				this.points.addAll(this.initialCurve.points());
				this.selectedIndex = this.points.isEmpty() ? -1 : 0;
				syncInspectorFromSelected();
			}
		).tooltip(revertLbl));
		lx += revertW + gap;

		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			lx, btnY, fitW, btnH, this.font, fitLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::fitView
		).tooltip(fitLbl));
		lx += fitW + gap;

		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			lx, btnY, flatW, btnH, this.font, flatLbl,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, () -> {
				ProbabilityCurve flat = new ProbabilityCurve(this.points).makeFlatEdges();
				this.points.clear();
				this.points.addAll(flat.points());
				if (this.selectedIndex >= this.points.size()) {
					this.selectedIndex = this.points.size() - 1;
				}
				syncInspectorFromSelected();
			}
		).tooltip(flatLbl));
	}

	private boolean hasValidSelection() {
		return this.selectedIndex >= 0 && this.selectedIndex < this.points.size();
	}

	private void syncInspectorFromSelected() {
		boolean hasSel = hasValidSelection();
		this.updatingInspector = true;
		try {
			if (this.heightField != null) {
				this.heightField.active = hasSel;
				this.heightField.setVisible(this.sideInspector || hasSel);
				if (hasSel) {
					this.heightField.setNumericValueSilently(this.points.get(this.selectedIndex).y());
				}
			}
			if (this.probField != null) {
				this.probField.active = hasSel;
				this.probField.setVisible(this.sideInspector || hasSel);
				if (hasSel) {
					this.probField.setNumericValueSilently(this.points.get(this.selectedIndex).value());
				}
			}
			if (this.deletePointBtn != null) {
				this.deletePointBtn.active(hasSel && this.points.size() > 1);
				this.deletePointBtn.setVisible(this.sideInspector || hasSel);
			}
		} finally {
			this.updatingInspector = false;
		}
	}

	private void onInspectorHeightEdited(double newY) {
		if (this.updatingInspector || !hasValidSelection()) {
			return;
		}
		ProbabilityCurve.Point cur = this.points.get(this.selectedIndex);
		this.points.set(this.selectedIndex, new ProbabilityCurve.Point(newY, cur.value()));
	}

	private void onInspectorProbEdited(double newProb) {
		if (this.updatingInspector || !hasValidSelection()) {
			return;
		}
		double clamped = Math.max(0.0, Math.min(1.0, newProb));
		ProbabilityCurve.Point cur = this.points.get(this.selectedIndex);
		this.points.set(this.selectedIndex, new ProbabilityCurve.Point(cur.y(), clamped));
	}

	private void deleteSelectedPoint() {
		if (!hasValidSelection() || this.points.size() <= 1) {
			return;
		}
		this.points.remove(this.selectedIndex);
		if (this.selectedIndex >= this.points.size()) {
			this.selectedIndex = this.points.size() - 1;
		}
		syncInspectorFromSelected();
	}

	// ---- Coordinate Mapping ----

	private int probToScreenX(double prob) {
		double t = (prob - this.minProb) / Math.max(1.0e-9, this.maxProb - this.minProb);
		return this.plotLeft + (int) Math.round(t * (this.plotRight - this.plotLeft));
	}

	private int heightToScreenY(double heightVal) {
		double t = (this.maxHeight - heightVal) / Math.max(1.0e-9, this.maxHeight - this.minHeight);
		return this.plotTop + (int) Math.round(t * (this.plotBottom - this.plotTop));
	}

	private double screenXToProb(double sx) {
		double t = (sx - this.plotLeft) / Math.max(1.0, this.plotRight - this.plotLeft);
		return Math.max(0.0, Math.min(1.0, this.minProb + t * (this.maxProb - this.minProb)));
	}

	private double screenYToHeight(double sy) {
		double t = (sy - this.plotTop) / Math.max(1.0, this.plotBottom - this.plotTop);
		return this.maxHeight - t * (this.maxHeight - this.minHeight);
	}

	private List<ProbabilityCurve.Point> sortedPoints() {
		List<ProbabilityCurve.Point> sorted = new ArrayList<>(this.points);
		sorted.sort(Comparator.comparingDouble(ProbabilityCurve.Point::y));
		return sorted;
	}

	private static double evaluateSorted(List<ProbabilityCurve.Point> sorted, double y) {
		int size = sorted.size();
		if (size == 0) {
			return 0.0;
		}
		ProbabilityCurve.Point first = sorted.get(0);
		if (y <= first.y()) {
			return Math.max(0.0, Math.min(1.0, first.value()));
		}
		ProbabilityCurve.Point last = sorted.get(size - 1);
		if (y >= last.y()) {
			return Math.max(0.0, Math.min(1.0, last.value()));
		}
		for (int i = 0; i < size - 1; i++) {
			ProbabilityCurve.Point a = sorted.get(i);
			ProbabilityCurve.Point b = sorted.get(i + 1);
			if (y >= a.y() && y <= b.y()) {
				double span = b.y() - a.y();
				if (span <= 1.0e-12) {
					return Math.max(0.0, Math.min(1.0, b.value()));
				}
				double t = (y - a.y()) / span;
				return Math.max(0.0, Math.min(1.0, a.value() + (b.value() - a.value()) * t));
			}
		}
		return Math.max(0.0, Math.min(1.0, last.value()));
	}

	// ---- Rendering ----

	@Override
	public void extractRenderState(@NonNull GuiGraphicsExtractor g) {
		CubicStudioTheme.drawBackdrop(g, this.width, this.height);
		renderHeader(g);
		renderChartPanel(g);
		renderInspectorPanel(g);

		// Bottom bar frame
		int barY = this.height - BOTTOM_BAR_H;
		g.fill(0, barY, this.width, this.height, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, barY, CubicStudioTheme.DIVIDER);

		super.extractRenderState(g);
	}

	private void renderHeader(GuiGraphicsExtractor g) {
		g.fill(0, 0, this.width, HEADER_H, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, HEADER_H, CubicStudioTheme.DIVIDER);

		int titleY = (HEADER_H - 8) / 2;
		Component countBadge = CubicStudioTheme.tr("graph.point_count", Integer.toString(this.points.size()));
		int badgeW = this.font.width(countBadge) + 10;

		Component hint = CubicStudioTheme.tr("graph.hint");
		int hintFullW = this.font.width(hint);
		int titleFullW = this.font.width(this.customTitle);
		boolean showFullHint = this.margin * 2 + titleFullW + 8 + badgeW + 16 + hintFullW <= this.width;

		int titleMaxW = Math.max(60, this.width - this.margin * 2 - badgeW - 10 - (showFullHint ? hintFullW + 16 : 0));
		String shownTitle = CubicStudioTheme.ellipsis(this.font, this.customTitle.getString(), titleMaxW);
		g.text(this.font, shownTitle, this.margin, titleY, CubicStudioTheme.TEXT_PRIMARY);

		int badgeX = this.margin + this.font.width(shownTitle) + 8;
		CubicStudioTheme.drawBadge(
			g, this.font, countBadge, badgeX, (HEADER_H - 13) / 2,
			CubicStudioTheme.ACCENT_PRIMARY_FILL, CubicStudioTheme.ACCENT_PRIMARY_HOVER
		);

		if (showFullHint) {
			g.text(this.font, hint.getString(), this.width - this.margin - hintFullW, titleY, CubicStudioTheme.TEXT_SECONDARY, false);
		}
	}

	private void renderChartPanel(GuiGraphicsExtractor g) {
		CubicStudioTheme.drawPanel(g, this.chartPanelX, this.chartPanelY, this.chartPanelW, this.chartPanelH);

		int left = this.plotLeft;
		int top = this.plotTop;
		int right = this.plotRight;
		int bottom = this.plotBottom;
		int plotW = Math.max(8, right - left);
		int plotH = Math.max(8, bottom - top);

		// Dark-glass chart surface
		g.fill(left, top, right, bottom, CubicStudioTheme.BG_INPUT);

		// Tick step calculation
		double yStep = niceStep((this.maxHeight - this.minHeight) / Math.max(4.0, plotH / 26.0));
		double pStep = niceStep((this.maxProb - this.minProb) / Math.max(4.0, plotW / 44.0));

		// Axis labels outside scissor
		int lastYTick = Integer.MIN_VALUE;
		for (double hy = Math.ceil(this.minHeight / yStep) * yStep; hy <= this.maxHeight; hy += yStep) {
			int sy = heightToScreenY(hy);
			if (sy < top + 4 || sy > bottom - 4) {
				continue;
			}
			if (lastYTick != Integer.MIN_VALUE && Math.abs(sy - lastYTick) < 11) {
				continue;
			}
			boolean isZero = Math.abs(hy) < 1.0e-6;
			g.horizontalLine(left - 4, left - 1, sy, isZero ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_ACTIVE);
			String label = CubicStudioTheme.ellipsis(this.font, Long.toString(Math.round(hy)), LEFT_AXIS_W - 8);
			g.text(
				this.font,
				label,
				Math.max(this.chartPanelX + 3, left - 6 - this.font.width(label)),
				sy - 4,
				isZero ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_SECONDARY,
				false
			);
			lastYTick = sy;
		}

		int lastXRight = Integer.MIN_VALUE;
		for (double px = Math.ceil(this.minProb / pStep) * pStep; px <= this.maxProb; px += pStep) {
			int sx = probToScreenX(px);
			if (sx < left + 2 || sx > right - 4) {
				continue;
			}
			boolean isZero = Math.abs(px) < 1.0e-6;
			String label = formatProbTick(px);
			int lw = this.font.width(label);
			int drawX = Math.max(left, Math.min(right - lw, sx - lw / 2));
			if (drawX < lastXRight + 6) {
				continue;
			}
			g.verticalLine(sx, bottom + 1, bottom + 4, isZero ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_ACTIVE);
			g.text(
				this.font,
				label,
				drawX,
				bottom + 6,
				isZero ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_SECONDARY,
				false
			);
			lastXRight = drawX + lw;
		}

		// Clipped plot contents
		g.enableScissor(left, top, right, bottom);

		// Subtle dashed gridlines
		int gridLineColor = CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x2A);
		for (double hy = Math.ceil(this.minHeight / yStep) * yStep; hy <= this.maxHeight; hy += yStep) {
			int sy = heightToScreenY(hy);
			if (sy > top && sy < bottom) {
				drawDashedHorizontal(g, left, right, sy, gridLineColor);
			}
		}
		for (double px = Math.ceil(this.minProb / pStep) * pStep; px <= this.maxProb; px += pStep) {
			int sx = probToScreenX(px);
			if (sx > left && sx < right) {
				drawDashedVertical(g, sx, top, bottom, gridLineColor);
			}
		}

		// Emphasized Y=0, Prob=0, and Prob=1 reference axes
		int zeroProbX = probToScreenX(0.0);
		if (zeroProbX >= left && zeroProbX <= right) {
			g.verticalLine(zeroProbX, top, bottom, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xAA));
		}
		int oneProbX = probToScreenX(1.0);
		if (oneProbX >= left && oneProbX <= right) {
			drawDashedVertical(g, oneProbX, top, bottom, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_MODIFIED, 0x66));
		}
		int zeroHeightY = heightToScreenY(0.0);
		if (zeroHeightY >= top && zeroHeightY <= bottom) {
			g.horizontalLine(left, right, zeroHeightY, CubicStudioTheme.withAlpha(CubicStudioTheme.TEXT_MUTED, 0x88));
			String y0 = "Y=0";
			int pillW = this.font.width(y0) + 6;
			g.fill(right - pillW - 3, zeroHeightY - 10, right - 3, zeroHeightY - 1, CubicStudioTheme.withAlpha(CubicStudioTheme.BG_DARKEST, 0xCC));
			g.text(this.font, y0, right - pillW, zeroHeightY - 9, CubicStudioTheme.TEXT_SECONDARY, false);
		}

		List<ProbabilityCurve.Point> sorted = sortedPoints();
		if (!sorted.isEmpty()) {
			// Translucent accent area under the curve (between Prob=0 and curve(Y))
			int areaFill = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x26);
			int edgeGlow = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY_HOVER, 0x1E);
			int extColor = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xAA);
			int haloColor = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x36);

			int clampedZeroX = Math.max(left, Math.min(right, zeroProbX));
			for (int sy = top; sy < bottom; sy++) {
				double worldY = screenYToHeight(sy + 0.5);
				double prob = evaluateSorted(sorted, worldY);
				int curveX = Math.max(left, Math.min(right, probToScreenX(prob)));
				int x0 = Math.min(clampedZeroX, curveX);
				int x1 = Math.max(clampedZeroX, curveX);
				if (x1 > x0) {
					g.fill(x0, sy, x1, sy + 1, areaFill);
					int edgeGlowStart = Math.max(x0, x1 - 5);
					g.fill(edgeGlowStart, sy, x1, sy + 1, edgeGlow);
				}
			}

			// Flat endpoint extensions below lowest Y and above highest Y
			ProbabilityCurve.Point first = sorted.get(0);
			int fx = probToScreenX(first.value());
			int fy = heightToScreenY(first.y());
			drawDashedVertical(g, fx, Math.max(top, fy), bottom, extColor);

			ProbabilityCurve.Point last = sorted.get(sorted.size() - 1);
			int lx = probToScreenX(last.value());
			int ly = heightToScreenY(last.y());
			drawDashedVertical(g, lx, top, Math.min(bottom, ly), extColor);

			// Anti-aliased-feel glowing polyline
			for (int i = 0; i < sorted.size() - 1; i++) {
				ProbabilityCurve.Point a = sorted.get(i);
				ProbabilityCurve.Point b = sorted.get(i + 1);
				int x0 = probToScreenX(a.value());
				int y0 = heightToScreenY(a.y());
				int x1 = probToScreenX(b.value());
				int y1 = heightToScreenY(b.y());

				// Soft outer halo for smooth anti-aliased visual feel
				CubicGuiWidgets.drawLine(g, x0 - 1, y0, x1 - 1, y1, haloColor);
				CubicGuiWidgets.drawLine(g, x0 + 1, y0, x1 + 1, y1, haloColor);
				CubicGuiWidgets.drawLine(g, x0, y0 - 1, x1, y1 - 1, haloColor);
				CubicGuiWidgets.drawLine(g, x0, y0 + 1, x1, y1 + 1, haloColor);
				// Crisp bright core
				CubicGuiWidgets.drawLine(g, x0, y0, x1, y1, CubicStudioTheme.ACCENT_PRIMARY_HOVER);
			}
		}

		// Hover detection & live crosshair
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();
		boolean inPlot = mouseX >= left && mouseX <= right && mouseY >= top && mouseY <= bottom;
		int hoveredIdx = inPlot ? findPointAt(mouseX, mouseY) : -1;

		if (inPlot) {
			if (this.draggingPoint || hoveredIdx >= 0) {
				g.requestCursor(CursorTypes.POINTING_HAND);
			} else if (this.panning) {
				g.requestCursor(CursorTypes.RESIZE_ALL);
			}
			int crossColor = CubicStudioTheme.withAlpha(CubicStudioTheme.TEXT_SECONDARY, 0x48);
			drawDashedHorizontal(g, left, right, mouseY, crossColor);
			drawDashedVertical(g, mouseX, top, bottom, crossColor);
		}

		// Glowing handles
		int selGlow = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_MODIFIED, 0x40);
		int hovGlow = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x44);
		int idleGlow = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x34);
		for (int i = 0; i < this.points.size(); i++) {
			ProbabilityCurve.Point p = this.points.get(i);
			int sx = probToScreenX(p.value());
			int sy = heightToScreenY(p.y());
			boolean isSel = i == this.selectedIndex;
			boolean isHov = i == hoveredIdx;

			if (isSel) {
				g.fill(sx - 6, sy - 6, sx + 7, sy + 7, selGlow);
				g.fill(sx - 4, sy - 4, sx + 5, sy + 5, CubicStudioTheme.ACCENT_MODIFIED);
				g.fill(sx - 2, sy - 2, sx + 3, sy + 3, 0xFFFFFFFF);
			} else if (isHov) {
				g.fill(sx - 6, sy - 6, sx + 7, sy + 7, hovGlow);
				g.fill(sx - 4, sy - 4, sx + 5, sy + 5, CubicStudioTheme.ACCENT_PRIMARY_HOVER);
				g.fill(sx - 2, sy - 2, sx + 3, sy + 3, 0xFFFFFFFF);
			} else {
				g.fill(sx - 4, sy - 4, sx + 5, sy + 5, idleGlow);
				g.fill(sx - 3, sy - 3, sx + 4, sy + 4, CubicStudioTheme.ACCENT_PRIMARY);
				g.fill(sx - 1, sy - 1, sx + 2, sy + 2, CubicStudioTheme.TEXT_PRIMARY);
			}
		}

		// Floating (Y, Prob) readout pill near cursor
		if (inPlot) {
			double dispY = hoveredIdx >= 0 ? this.points.get(hoveredIdx).y() : screenYToHeight(mouseY);
			double dispP = hoveredIdx >= 0 ? this.points.get(hoveredIdx).value() : screenXToProb(mouseX);
			String readout = String.format(Locale.ROOT, "Y: %.1f  P: %.3f", dispY, dispP);
			int pillW = this.font.width(readout) + 10;
			int pillH = 14;
			int pillX = mouseX + 10;
			if (pillX + pillW > right - 3) {
				pillX = mouseX - pillW - 10;
			}
			pillX = Math.max(left + 3, Math.min(right - pillW - 3, pillX));
			int pillY = mouseY - pillH - 6;
			if (pillY < top + 3) {
				pillY = mouseY + 10;
			}
			pillY = Math.max(top + 3, Math.min(bottom - pillH - 3, pillY));

			int pillBorder = hoveredIdx >= 0 ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.ACCENT_PRIMARY;
			CubicStudioTheme.drawRoundedRect(g, pillX, pillY, pillW, pillH, CubicStudioTheme.BG_POPUP, pillBorder);
			g.text(this.font, readout, pillX + 5, pillY + 3, CubicStudioTheme.TEXT_PRIMARY, false);
		}

		g.disableScissor();
		g.outline(left, top, plotW, plotH, CubicStudioTheme.BORDER_SUBTLE);
	}

	private void renderInspectorPanel(GuiGraphicsExtractor g) {
		boolean hasSel = hasValidSelection();
		int accent = hasSel ? CubicStudioTheme.ACCENT_MODIFIED : 0;
		CubicStudioTheme.drawCard(g, this.inspectorX, this.inspectorY, this.inspectorW, this.inspectorH, accent);

		if (this.sideInspector) {
			Component hdr = hasSel
				? Component.literal("#" + (this.selectedIndex + 1))
				: CubicStudioTheme.tr("graph.point_count", Integer.toString(this.points.size()));
			CubicStudioTheme.drawSectionHeader(g, this.font, hdr, this.inspectorX + 10, this.inspectorY + 8, this.inspectorW - 20);

			if (!hasSel) {
				int msgY = this.inspectorY + 114;
				if (msgY + 18 < this.inspectorY + this.inspectorH) {
					List<FormattedCharSequence> wrapped = this.font.split(CubicStudioTheme.tr("graph.no_selection"), Math.max(40, this.inspectorW - 20));
					for (int i = 0; i < Math.min(3, wrapped.size()); i++) {
						g.text(this.font, wrapped.get(i), this.inspectorX + 10, msgY + i * 10, CubicStudioTheme.TEXT_MUTED, false);
					}
				}
			} else if (this.inspectorH >= 152) {
				// Subtle curve range summary below Delete button
				double minY = Double.POSITIVE_INFINITY;
				double maxY = Double.NEGATIVE_INFINITY;
				double peakP = 0.0;
				for (ProbabilityCurve.Point p : this.points) {
					minY = Math.min(minY, p.y());
					maxY = Math.max(maxY, p.y());
					peakP = Math.max(peakP, p.value());
				}
				int statsY = this.inspectorY + 114;
				g.horizontalLine(this.inspectorX + 10, this.inspectorX + this.inspectorW - 11, statsY - 4, CubicStudioTheme.DIVIDER);
				String yRange = String.format(Locale.ROOT, "Y: %.0f .. %.0f", minY, maxY);
				String pPeak = String.format(Locale.ROOT, "Max P: %.3f", peakP);
				g.text(this.font, CubicStudioTheme.ellipsis(this.font, yRange, this.inspectorW - 20), this.inspectorX + 10, statsY + 2, CubicStudioTheme.TEXT_SECONDARY, false);
				g.text(this.font, CubicStudioTheme.ellipsis(this.font, pPeak, this.inspectorW - 20), this.inspectorX + 10, statsY + 14, CubicStudioTheme.TEXT_SECONDARY, false);
			}
		} else if (!hasSel) {
			String prompt = CubicStudioTheme.ellipsis(this.font, CubicStudioTheme.tr("graph.no_selection").getString(), this.inspectorW - 16);
			g.centeredText(this.font, prompt, this.inspectorX + this.inspectorW / 2, this.inspectorY + (this.inspectorH - 8) / 2, CubicStudioTheme.TEXT_SECONDARY);
		}
	}

	// ---- Input Handling ----

	@Override
	public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		double mx = event.x();
		double my = event.y();
		if (mx < this.plotLeft || mx > this.plotRight || my < this.plotTop || my > this.plotBottom) {
			return false;
		}
		setFocused(null);

		int hit = findPointAt(mx, my);
		if (event.isRightMouse()) {
			if (hit >= 0 && this.points.size() > 1) {
				this.points.remove(hit);
				if (this.selectedIndex == hit) {
					this.selectedIndex = Math.min(hit, this.points.size() - 1);
				} else if (this.selectedIndex > hit) {
					this.selectedIndex--;
				}
				syncInspectorFromSelected();
				return true;
			}
			this.panning = true;
			return true;
		}
		if (event.isLeftMouse()) {
			if (hit >= 0) {
				this.selectedIndex = hit;
				this.draggingPoint = true;
				syncInspectorFromSelected();
				return true;
			}
			double prob = screenXToProb(mx);
			double heightVal = Math.round(screenYToHeight(my));
			this.points.add(new ProbabilityCurve.Point(heightVal, prob));
			this.selectedIndex = this.points.size() - 1;
			this.draggingPoint = true;
			syncInspectorFromSelected();
			return true;
		}
		if (event.isMiddleMouse()) {
			this.panning = true;
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
		if (this.draggingPoint && hasValidSelection()) {
			double prob = screenXToProb(event.x());
			double heightVal = Math.round(screenYToHeight(event.y()));
			this.points.set(this.selectedIndex, new ProbabilityCurve.Point(heightVal, prob));
			syncInspectorFromSelected();
			return true;
		}
		if (this.panning) {
			double dProb = dx / Math.max(1.0, this.plotRight - this.plotLeft) * (this.maxProb - this.minProb);
			double dH = dy / Math.max(1.0, this.plotBottom - this.plotTop) * (this.maxHeight - this.minHeight);
			this.minProb -= dProb;
			this.maxProb -= dProb;
			this.minHeight += dH;
			this.maxHeight += dH;
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(@NonNull MouseButtonEvent event) {
		this.draggingPoint = false;
		this.panning = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseX < this.plotLeft || mouseX > this.plotRight || mouseY < this.plotTop || mouseY > this.plotBottom) {
			return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
		}
		double scale = scrollY > 0.0 ? 0.85 : 1.18;
		double tx = (mouseX - this.plotLeft) / Math.max(1.0, this.plotRight - this.plotLeft);
		double ty = (mouseY - this.plotTop) / Math.max(1.0, this.plotBottom - this.plotTop);

		double anchorP = this.minProb + tx * (this.maxProb - this.minProb);
		double newSpanP = Math.max(0.004, Math.min(4.0, (this.maxProb - this.minProb) * scale));
		this.minProb = anchorP - tx * newSpanP;
		this.maxProb = this.minProb + newSpanP;

		double anchorH = this.maxHeight - ty * (this.maxHeight - this.minHeight);
		double newSpanH = Math.max(16.0, Math.min(1.0e8, (this.maxHeight - this.minHeight) * scale));
		this.maxHeight = anchorH + ty * newSpanH;
		this.minHeight = this.maxHeight - newSpanH;
		return true;
	}

	@Override
	public boolean keyPressed(@NonNull KeyEvent event) {
		if (super.keyPressed(event)) {
			return true;
		}
		boolean fieldFocused = (this.heightField != null && this.heightField.isFocused())
			|| (this.probField != null && this.probField.isFocused());
		if (!fieldFocused && hasValidSelection() && this.points.size() > 1
			&& (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE)) {
			deleteSelectedPoint();
			return true;
		}
		return false;
	}

	private int findPointAt(double mx, double my) {
		int bestIdx = -1;
		double bestDistSq = 49.0; // 7px hit radius
		for (int i = 0; i < this.points.size(); i++) {
			ProbabilityCurve.Point p = this.points.get(i);
			double dx = mx - probToScreenX(p.value());
			double dy = my - heightToScreenY(p.y());
			double d2 = dx * dx + dy * dy;
			if (d2 <= bestDistSq) {
				bestDistSq = d2;
				bestIdx = i;
			}
		}
		return bestIdx;
	}

	private static void drawDashedHorizontal(GuiGraphicsExtractor g, int x0, int x1, int y, int color) {
		for (int x = x0; x <= x1; x += 7) {
			g.horizontalLine(x, Math.min(x1, x + 3), y, color);
		}
	}

	private static void drawDashedVertical(GuiGraphicsExtractor g, int x, int y0, int y1, int color) {
		for (int y = y0; y <= y1; y += 7) {
			g.verticalLine(x, y, Math.min(y1, y + 3), color);
		}
	}

	private static String formatProbTick(double value) {
		if (Math.abs(value) < 1.0e-6) {
			return "0";
		}
		if (Math.abs(value - Math.rint(value)) < 1.0e-5) {
			return Long.toString(Math.round(value));
		}
		if (Math.abs(value) < 0.01) {
			return String.format(Locale.ROOT, "%.3f", value);
		}
		return String.format(Locale.ROOT, "%.2f", value);
	}

	private static double niceStep(double raw) {
		double abs = Math.max(1.0e-4, Math.abs(raw));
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

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
