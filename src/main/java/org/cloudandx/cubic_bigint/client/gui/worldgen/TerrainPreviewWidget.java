package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import org.cloudandx.cubic_bigint.worldgen.config.BigSeed;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;

/**
 * Interactive minimalist dark-glass terrain preview widget backed by a single RenderPearl GPU
 * texture ({@link TextureResources} + single {@code g.blit} draw call with crisp
 * {@link FilterMode#NEAREST} sampling) and a non-blocking multi-threaded HiDPI render pipeline.
 *
 * <p>Supports 3D Perspective Orbit, 2.5D HD Isometric, 2D Cross-Section, and Top-Down Shaded Relief
 * modes, direct arbitrary-precision {@link BigSeed} input, direct editable {@code X}/{@code Y}/{@code Z}
 * {@link BigInteger} coordinate inputs with expression support, crisp UV-shifted 2D dragging,
 * instant hover probing, and a degenerate terrain rescue banner.
 */
public final class TerrainPreviewWidget extends AbstractWidget {
	private static final int COL_VIEWPORT_BG = 0xFF0E1014;
	private static final int COL_ERROR_TEXT = 0xFFFCA5A5;

	private static final String EXPAND_GLYPH = "\u2922";
	private static final String COLLAPSE_GLYPH = "\u2921";
	private static final String CHECK_GLYPH = "\u2713";

	// Muted modern axis accents (soft rose X, soft sage Y, soft slate-blue Z)
	private static final int[] AXIS_COLORS = { 0xFFE57373, 0xFF81C784, 0xFF64B5F6 };
	private static final String[] AXIS_LABELS = { "X", "Y", "Z" };
	private static final String[] AXIS_HINT_KEYS = {
		"gui.cubic_bigint.worldgen.preview.coord_x_hint",
		"gui.cubic_bigint.worldgen.preview.coord_y_hint",
		"gui.cubic_bigint.worldgen.preview.coord_z_hint"
	};

	private static final int TOP_ROW1_H = 22;
	private static final int TOP_ROW2_H = 20;
	private static final int TOP_CHROME_H = TOP_ROW1_H + TOP_ROW2_H;
	private static final int BOTTOM_BAR_H = 22;
	private static final int CROSS_LEFT_AXIS_W = 38;
	private static final int X_AXIS_H = 12;
	private static final int BANNER_H = 22;

	private static final int MAX_HD_W = 1024;
	private static final int MAX_HD_H = 720;
	private static final int MAX_DRAG_3D_W = 640;
	private static final int MAX_DRAG_3D_H = 480;
	private static final long RENDER_BADGE_DELAY_MS = 120L;
	private static final long COPIED_TOAST_MS = 1500L;

	private static final AtomicInteger INSTANCE_SEQ = new AtomicInteger(1);

	private enum DragAction {
		NONE,
		ORBIT_3D,
		ROTATE_ISO,
		PAN
	}

	private record Rect(int x, int y, int w, int h) {
		boolean contains(double mx, double my) {
			return this.w > 0 && this.h > 0
				&& mx >= this.x && mx < this.x + this.w
				&& my >= this.y && my < this.y + this.h;
		}
	}

	private record Layout(
		Rect[] modeTabs,
		Rect resetViewBtn,
		Rect expandBtn,
		Rect seedFrame,
		Rect seedInput,
		Rect seedBitBadge,
		Rect randomSeedBtn,
		Rect copySeedBtn,
		Rect plot,
		Rect[] coordFrames,
		Rect[] coordInputs,
		Rect banner,
		Rect undoBtn,
		Rect rescueBtn
	) {
	}

	private record CompletedFrame(
		long generation,
		boolean dragPass,
		int plotW,
		int plotH,
		TerrainPreviewRenderer.CameraState cameraState,
		TerrainPreviewRenderer.RenderResult result
	) {
	}

	private final int instanceId = INSTANCE_SEQ.getAndIncrement();
	private final Font font;
	private CustomCubicSettings settings;
	private final TerrainPreviewRenderer renderer;

	// Direct BigInteger Seed Bar
	private final EditBox seedBox;
	private boolean syncingSeedText;
	private boolean seedInvalid;
	private Component seedErrorTooltip;
	private long fallbackWorldSeed = 42L;
	private long copiedToastUntilMs;
	private Consumer<String> onSeedChanged;

	// Direct Editable BigInteger X / Y / Z Coordinate Bar
	private final EditBox[] coordBoxes = new EditBox[3];
	private final boolean[] coordInvalid = new boolean[3];
	private final boolean[] coordEdited = new boolean[3];
	private final BigInteger[] coordParsed = new BigInteger[3];
	private boolean syncingCoordText;

	// Screen callbacks
	private Runnable onToggleExpand;
	private boolean expanded;
	private Runnable onUndo;
	private BooleanSupplier canUndo = () -> false;
	private Runnable onResetTerrain;

	// Async progressive HiDPI pipeline (0ms main-thread render stall, crisp NEAREST only)
	private final AtomicLong renderGeneration = new AtomicLong(0L);
	private final AtomicReference<CompletedFrame> completedFrame = new AtomicReference<>();
	private volatile AtomicBoolean activeCancelFlag;
	private volatile Future<?> activeFuture;
	private volatile boolean renderInFlight;
	private volatile long renderStartedMs;
	private boolean dirty = true;
	private boolean wantDragPass;
	private int lastScheduledPlotW = -1;
	private int lastScheduledPlotH = -1;
	private int lastScheduledHiDpi = -1;

	// GPU texture resources (closed deterministically via dispose())
	private TextureResources gpuTexture;
	private NativeImage backingImage;
	private int gpuTexW;
	private int gpuTexH;
	private long uploadedGeneration = -1L;
	private TerrainPreviewRenderer.CameraState texCameraState;
	private TerrainPreviewRenderer.RenderResult displayedResult;

	// Interactive mouse drag & hover probe cache
	private DragAction dragAction = DragAction.NONE;
	private boolean dragMoved;
	private int lastProbeX = Integer.MIN_VALUE;
	private int lastProbeY = Integer.MIN_VALUE;
	private TerrainPreviewRenderer.ProbeResult cachedProbe;

	public TerrainPreviewWidget(int x, int y, int width, int height, Font font, CustomCubicSettings settings) {
		super(x, y, width, height, Component.translatable("gui.cubic_bigint.worldgen.preview.title"));
		this.font = Objects.requireNonNull(font, "font");
		this.settings = Objects.requireNonNull(settings, "settings");
		BigSeed initialSeed = settings.resolveBigSeed(this.fallbackWorldSeed);
		this.renderer = new TerrainPreviewRenderer(initialSeed, this.settings);

		this.seedBox = new EditBox(font, x + 6, y + TOP_ROW1_H + 5, Math.max(40, width - 110), 12,
			Component.translatable("gui.cubic_bigint.worldgen.field.world_seed"));
		this.seedBox.setBordered(false);
		this.seedBox.setMaxLength(4096);
		this.seedBox.setHint(Component.translatable("gui.cubic_bigint.worldgen.preview.seed_placeholder"));
		if (settings.worldSeed != null && !settings.worldSeed.isBlank()) {
			this.seedBox.setValue(settings.worldSeed);
		}
		this.seedBox.setResponder(this::onSeedTextEdited);

		for (int i = 0; i < 3; i++) {
			final int axis = i;
			EditBox box = new EditBox(font, x + 16, y + height - BOTTOM_BAR_H + 6, 40, 12,
				Component.translatable(AXIS_HINT_KEYS[i]));
			box.setBordered(false);
			box.setMaxLength(1024);
			box.setHint(Component.translatable(AXIS_HINT_KEYS[i]));
			box.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			box.setResponder(text -> onCoordTextEdited(axis, text));
			this.coordBoxes[i] = box;
		}
		syncCoordBoxesFromRenderer(true);
		syncAllEditBoxBounds(computeLayout());
	}

	public TerrainPreviewRenderer renderer() {
		return this.renderer;
	}

	public EditBox seedEditBox() {
		return this.seedBox;
	}

	public boolean isSeedInputFocused() {
		return this.seedBox.isFocused();
	}

	public boolean isSeedFocused() {
		return this.seedBox.isFocused();
	}

	/**
	 * Returns {@code true} when the BigInteger seed input or any X/Y/Z coordinate input is focused.
	 */
	public boolean isAnyInputFocused() {
		return this.seedBox.isFocused()
			|| this.coordBoxes[0].isFocused()
			|| this.coordBoxes[1].isFocused()
			|| this.coordBoxes[2].isFocused();
	}

	/**
	 * Commits any valid pending coordinate edits and clears focus from all preview text inputs.
	 */
	public void unfocusAllInputs() {
		commitCoordinateInputsIfValid();
		this.seedBox.setFocused(false);
		for (EditBox box : this.coordBoxes) {
			box.setFocused(false);
		}
		super.setFocused(false);
	}

	public boolean isSeedInvalid() {
		return this.seedInvalid;
	}

	public boolean isCoordInvalid() {
		return this.coordInvalid[0] || this.coordInvalid[1] || this.coordInvalid[2];
	}

	public void setOnSeedChanged(Consumer<String> onSeedChanged) {
		this.onSeedChanged = onSeedChanged;
	}

	public void setFallbackWorldSeed(long fallbackWorldSeed) {
		if (this.fallbackWorldSeed != fallbackWorldSeed) {
			this.fallbackWorldSeed = fallbackWorldSeed;
			if (this.seedBox.getValue().isBlank()) {
				this.renderer.setBigSeed(BigSeed.ofLong(fallbackWorldSeed));
				markDirty();
			}
		}
	}

	/**
	 * Updates the seed input text programmatically without firing {@code onSeedChanged}.
	 */
	public void setSeedTextSilently(String raw) {
		String safe = raw == null ? "" : raw;
		this.syncingSeedText = true;
		try {
			if (!this.seedBox.getValue().equals(safe)) {
				this.seedBox.setValue(safe);
			}
			applySeedValidation(safe, false);
		} finally {
			this.syncingSeedText = false;
		}
	}

	private void onSeedTextEdited(String text) {
		if (this.syncingSeedText) {
			return;
		}
		applySeedValidation(text, true);
	}

	private void applySeedValidation(String text, boolean notifyListener) {
		String raw = text == null ? "" : text.trim();
		SettingsValidation.ValidationResult<BigSeed> result = BigSeed.validate(raw);
		if (!result.valid()) {
			this.seedInvalid = true;
			String key = result.fullTranslationKey();
			this.seedErrorTooltip = key != null
				? Component.translatable(key, result.errorArgs())
				: Component.literal(result.fallbackDetail() != null ? result.fallbackDetail() : "Invalid seed");
			return;
		}
		this.seedInvalid = false;
		this.seedErrorTooltip = null;
		BigSeed resolved = result.value() != null ? result.value() : BigSeed.ofLong(this.fallbackWorldSeed);
		this.renderer.setBigSeed(resolved);
		markDirty();
		if (notifyListener && this.onSeedChanged != null) {
			this.onSeedChanged.accept(raw);
		}
	}

	// ---- Direct X / Y / Z BigInteger Coordinate Input Logic ----

	private void onCoordTextEdited(int axis, String text) {
		if (this.syncingCoordText) {
			return;
		}
		this.coordEdited[axis] = true;
		try {
			BigInteger parsed = TerrainPreviewRenderer.parseCoordinateExpression(text);
			this.coordInvalid[axis] = false;
			this.coordParsed[axis] = parsed;
			this.coordBoxes[axis].setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		} catch (IllegalArgumentException ex) {
			this.coordInvalid[axis] = true;
			this.coordParsed[axis] = null;
			this.coordBoxes[axis].setTextColor(COL_ERROR_TEXT);
		}
	}

	private boolean commitCoordinateInputsIfValid() {
		boolean anyEdited = this.coordEdited[0] || this.coordEdited[1] || this.coordEdited[2];
		if (!anyEdited) {
			return false;
		}
		BigInteger curX = this.renderer.centerX();
		BigInteger curY = this.renderer.centerY();
		BigInteger curZ = this.renderer.centerZ();

		BigInteger[] next = { curX, curY, curZ };
		boolean changed = false;
		for (int i = 0; i < 3; i++) {
			if (!this.coordEdited[i]) {
				continue;
			}
			if (!this.coordInvalid[i] && this.coordParsed[i] != null) {
				if (!this.coordParsed[i].equals(next[i])) {
					next[i] = this.coordParsed[i];
					changed = true;
				}
				this.coordEdited[i] = false;
			}
		}

		if (changed) {
			this.renderer.setCenterCoordinates(next[0], next[1], next[2]);
			syncValidEditedCoordBoxes();
			markDirty(false);
			return true;
		}
		// Normalize valid edited expressions (e.g. 2^24 -> 16777216) when already at that coord.
		syncValidEditedCoordBoxes();
		return false;
	}

	private void syncValidEditedCoordBoxes() {
		BigInteger[] cur = { this.renderer.centerX(), this.renderer.centerY(), this.renderer.centerZ() };
		this.syncingCoordText = true;
		try {
			for (int i = 0; i < 3; i++) {
				if (!this.coordInvalid[i]) {
					String canonical = cur[i].toString();
					if (!this.coordBoxes[i].getValue().equals(canonical)) {
						this.coordBoxes[i].setValue(canonical);
						this.coordBoxes[i].moveCursorToStart(false);
					}
					this.coordParsed[i] = cur[i];
					this.coordEdited[i] = false;
					this.coordBoxes[i].setTextColor(CubicStudioTheme.TEXT_PRIMARY);
				}
			}
		} finally {
			this.syncingCoordText = false;
		}
	}

	private void syncCoordBoxesFromRenderer(boolean force) {
		BigInteger[] cur = { this.renderer.centerX(), this.renderer.centerY(), this.renderer.centerZ() };
		this.syncingCoordText = true;
		try {
			for (int i = 0; i < 3; i++) {
				if (!force && (this.coordBoxes[i].isFocused() || this.coordInvalid[i])) {
					continue;
				}
				String canonical = cur[i].toString();
				if (!this.coordBoxes[i].getValue().equals(canonical)) {
					this.coordBoxes[i].setValue(canonical);
					this.coordBoxes[i].moveCursorToStart(false);
				}
				this.coordInvalid[i] = false;
				this.coordEdited[i] = false;
				this.coordParsed[i] = cur[i];
				this.coordBoxes[i].setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			}
		} finally {
			this.syncingCoordText = false;
		}
	}

	private EditBox activeInputBox() {
		if (this.seedBox.isFocused()) {
			return this.seedBox;
		}
		for (EditBox box : this.coordBoxes) {
			if (box.isFocused()) {
				return box;
			}
		}
		return null;
	}

	private int focusedCoordIndex() {
		for (int i = 0; i < 3; i++) {
			if (this.coordBoxes[i].isFocused()) {
				return i;
			}
		}
		return -1;
	}

	public void setBounds(int x, int y, int width, int height) {
		if (getX() != x || getY() != y || getWidth() != width || getHeight() != height) {
			setX(x);
			setY(y);
			setWidth(width);
			setHeight(height);
			syncAllEditBoxBounds(computeLayout());
			markDirty();
		}
	}

	public void setSettings(CustomCubicSettings settings) {
		this.settings = Objects.requireNonNull(settings, "settings");
		this.renderer.updateSettings(this.settings);
		if (settings.worldSeed != null) {
			setSeedTextSilently(settings.worldSeed);
		}
		markDirty();
	}

	public void rebuildSampler() {
		this.renderer.updateSettings(this.settings);
		markDirty();
	}

	public void markDirty() {
		markDirty(false);
	}

	private void markDirty(boolean dragPass) {
		this.dirty = true;
		this.wantDragPass = dragPass;
		this.cachedProbe = null;
	}

	public void setOnToggleExpand(Runnable onToggleExpand) {
		this.onToggleExpand = onToggleExpand;
	}

	public boolean isExpanded() {
		return this.expanded;
	}

	public void setExpanded(boolean expanded) {
		this.expanded = expanded;
	}

	public void setOnUndo(Runnable onUndo) {
		setOnUndo(onUndo, () -> onUndo != null);
	}

	public void setOnUndo(Runnable onUndo, BooleanSupplier canUndo) {
		this.onUndo = onUndo;
		this.canUndo = canUndo != null ? canUndo : () -> false;
	}

	public void setOnResetTerrain(Runnable onResetTerrain) {
		this.onResetTerrain = onResetTerrain;
	}

	public TerrainPreviewRenderer.ViewMode viewMode() {
		return this.renderer.viewMode();
	}

	public void setViewMode(TerrainPreviewRenderer.ViewMode mode) {
		if (this.renderer.viewMode() != mode) {
			this.renderer.setViewMode(mode);
			markDirty(false);
		}
	}

	public void jumpTo(TerrainPreviewRenderer.JumpTarget target) {
		this.renderer.jumpTo(target);
		syncCoordBoxesFromRenderer(true);
		markDirty(false);
	}

	public void setCenterCoordinates(BigInteger x, BigInteger y, BigInteger z) {
		this.renderer.setCenterCoordinates(x, y, z);
		syncCoordBoxesFromRenderer(true);
		markDirty(false);
	}

	public void resetView() {
		this.renderer.resetView();
		syncCoordBoxesFromRenderer(true);
		markDirty(false);
	}

	public double previewBiomeSize() {
		return this.renderer.biomeSize();
	}

	public void setPreviewBiomeSize(double size) {
		this.renderer.setBiomeSize(size);
		markDirty(false);
	}

	public double previewBiomeOffset() {
		return this.renderer.biomeOffset();
	}

	public void setPreviewBiomeOffset(double offset) {
		this.renderer.setBiomeOffset(offset);
		markDirty(false);
	}

	public TerrainPreviewRenderer.TerrainHealth lastHealth() {
		return this.displayedResult != null ? this.displayedResult.health() : this.renderer.lastHealth();
	}

	public void copyStateFrom(TerrainPreviewWidget other) {
		if (other == null || other == this) {
			return;
		}
		this.renderer.copyCameraFrom(other.renderer);
		this.expanded = other.expanded;
		this.fallbackWorldSeed = other.fallbackWorldSeed;
		setSeedTextSilently(other.seedBox.getValue());
		syncCoordBoxesFromRenderer(true);
		markDirty(false);
	}

	/**
	 * Cancels any in-flight background render tasks and releases GPU texture resources cleanly.
	 * Idempotent and safe to call from {@code Screen.removed()}; if the same widget instance is
	 * subsequently rendered again (e.g. after returning from a child screen), it automatically
	 * recreates its GPU texture and re-renders.
	 */
	public void dispose() {
		cancelActiveJob();
		this.completedFrame.set(null);
		if (this.gpuTexture != null) {
			this.gpuTexture.close();
			this.gpuTexture = null;
		}
		if (this.backingImage != null) {
			this.backingImage.close();
			this.backingImage = null;
		}
		this.gpuTexW = 0;
		this.gpuTexH = 0;
		this.uploadedGeneration = this.renderGeneration.get();
		this.texCameraState = null;
		this.displayedResult = null;
		this.dragAction = DragAction.NONE;
		this.dirty = true;
		this.wantDragPass = false;
		this.lastScheduledPlotW = -1;
		this.lastScheduledPlotH = -1;
		this.lastScheduledHiDpi = -1;
	}

	private void cancelActiveJob() {
		this.renderGeneration.incrementAndGet();
		AtomicBoolean flag = this.activeCancelFlag;
		if (flag != null) {
			flag.set(true);
		}
		Future<?> future = this.activeFuture;
		if (future != null) {
			future.cancel(false);
			this.activeFuture = null;
		}
		this.renderInFlight = false;
	}

	// ---- Responsive Layout Computation ----

	private Layout computeLayout() {
		int x = getX();
		int y = getY();
		int w = Math.max(96, getWidth());
		int h = Math.max(112, getHeight());

		// Top Row 1: 4 compact ViewMode tabs (3D / 2.5D / Slice / Map) + compact glyph Reset & Expand buttons
		boolean hasExpand = this.onToggleExpand != null;
		int rightBtnCount = hasExpand ? 2 : 1;
		int gap = 3;
		int sepGap = 6;
		int innerW = Math.max(76, w - 8);
		int iconBtnW = 18;
		int actionsTotalW = rightBtnCount * iconBtnW + (rightBtnCount - 1) * gap;
		int tabsAvailW = Math.max(56, innerW - actionsTotalW - sepGap);

		int row1Y = y + 3;
		int row1H = TOP_ROW1_H - 6;
		TerrainPreviewRenderer.ViewMode[] modes = TerrainPreviewRenderer.ViewMode.values();
		int[] minTabW = new int[modes.length];
		int sumMinW = 0;
		for (int i = 0; i < modes.length; i++) {
			String shortLabel = Component.translatable(modes[i].shortLangKey()).getString();
			minTabW[i] = Math.max(18, this.font.width(shortLabel) + 8);
			sumMinW += minTabW[i];
		}

		int usableTabsW = Math.max(48, tabsAvailW - gap * 3);
		Rect[] modeTabs = new Rect[4];
		int tx = x + 4;
		int extraTotal = Math.max(0, usableTabsW - sumMinW);
		for (int i = 0; i < 4; i++) {
			int tw;
			if (i == 3) {
				tw = Math.max(12, x + 4 + tabsAvailW - tx);
			} else if (usableTabsW >= sumMinW) {
				tw = minTabW[i] + extraTotal / 4;
			} else {
				tw = Math.max(12, (int) Math.round((double) minTabW[i] * usableTabsW / Math.max(1, sumMinW)));
			}
			modeTabs[i] = new Rect(tx, row1Y, tw, row1H);
			tx += tw + gap;
		}

		int rx = x + w - 4;
		Rect expandBtn;
		if (hasExpand) {
			rx -= iconBtnW;
			expandBtn = new Rect(rx, row1Y, iconBtnW, row1H);
			rx -= gap;
		} else {
			expandBtn = new Rect(0, 0, 0, 0);
		}
		rx -= iconBtnW;
		Rect resetViewBtn = new Rect(rx, row1Y, iconBtnW, row1H);

		// Top Row 2: Direct BigInteger Seed Bar ([EditBox + optional bit badge] [Random] [Copy])
		int row2Y = y + TOP_ROW1_H + 2;
		int row2H = TOP_ROW2_H - 4;
		String randText = Component.translatable("gui.cubic_bigint.worldgen.action.random_seed_short").getString();
		String copyText = Component.translatable("gui.cubic_bigint.worldgen.action.copy_seed_short").getString();
		int desiredCopyW = Math.max(26, this.font.width(copyText) + 10);
		int desiredRandW = Math.max(32, this.font.width(randText) + 10);
		int maxActionBudget = Math.max(48, w - 58);
		int copyW = desiredCopyW;
		int randW = desiredRandW;
		if (copyW + randW + gap > maxActionBudget) {
			double scale = (double) Math.max(44, maxActionBudget - gap) / Math.max(1, copyW + randW);
			copyW = Math.max(20, (int) Math.floor(copyW * scale));
			randW = Math.max(24, (int) Math.floor(randW * scale));
		}
		int srx = x + w - 4;
		srx -= copyW;
		Rect copySeedBtn = new Rect(srx, row2Y, copyW, row2H);
		srx -= gap + randW;
		Rect randomSeedBtn = new Rect(srx, row2Y, randW, row2H);

		int seedFrameX = x + 4;
		int seedFrameW = Math.max(36, srx - gap - seedFrameX);
		Rect seedFrame = new Rect(seedFrameX, row2Y, seedFrameW, row2H);

		BigSeed currentSeed = this.renderer.bigSeed();
		Rect seedBitBadge;
		int inputW = seedFrameW - 8;
		if (!this.seedInvalid && currentSeed.exceedsLong() && seedFrameW >= 90) {
			String badgeTxt = currentSeed.bitLength() + "b";
			int bw = Math.min(38, this.font.width(badgeTxt) + 8);
			seedBitBadge = new Rect(seedFrameX + seedFrameW - bw - 2, row2Y + 2, bw, row2H - 4);
			inputW = Math.max(24, seedFrameW - bw - 10);
		} else {
			seedBitBadge = new Rect(0, 0, 0, 0);
		}
		Rect seedInput = new Rect(seedFrameX + 4, row2Y + 4, inputW, Math.max(10, row2H - 5));

		// Plot area between header chrome and bottom coordinate bar
		TerrainPreviewRenderer.ViewMode mode = this.renderer.viewMode();
		int leftMargin = mode == TerrainPreviewRenderer.ViewMode.CROSS_SECTION ? CROSS_LEFT_AXIS_W : 4;
		int bottomAxis = (mode == TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D
			|| mode == TerrainPreviewRenderer.ViewMode.ISOMETRIC_3D) ? 4 : (X_AXIS_H + 2);
		int plotX = x + leftMargin;
		int plotY = y + TOP_CHROME_H + 2;
		int plotW = Math.max(16, w - leftMargin - 4);
		int plotH = Math.max(16, h - TOP_CHROME_H - BOTTOM_BAR_H - bottomAxis - 3);
		Rect plot = new Rect(plotX, plotY, plotW, plotH);

		// Bottom Coordinate Bar: 3 direct editable X / Y / Z BigInteger input fields
		Rect[] coordFrames = new Rect[3];
		Rect[] coordInputs = new Rect[3];
		int coordY = y + h - BOTTOM_BAR_H + 3;
		int coordH = BOTTOM_BAR_H - 6;
		int coordAreaW = Math.max(60, w - 8);
		int coordGap = 4;
		int baseCoordW = Math.max(18, (coordAreaW - coordGap * 2) / 3);
		int cx = x + 4;
		int labelSlotW = 13;
		for (int i = 0; i < 3; i++) {
			int cw = (i == 2) ? Math.max(18, x + w - 4 - cx) : baseCoordW;
			coordFrames[i] = new Rect(cx, coordY, cw, coordH);
			int editW = Math.max(8, cw - labelSlotW - 3);
			coordInputs[i] = new Rect(cx + labelSlotW, coordY + 4, editW, Math.max(10, coordH - 5));
			cx += cw + coordGap;
		}

		// Degenerate terrain rescue banner inside top of plot
		Rect banner = new Rect(plot.x() + 2, plot.y() + 2, Math.max(0, plot.w() - 4), BANNER_H);
		int bBtnH = 16;
		int bBtnY = banner.y() + (BANNER_H - bBtnH) / 2;
		int brx = banner.x() + banner.w() - 4;

		Rect rescueBtn;
		if (this.onResetTerrain != null && banner.w() > 70) {
			String label = Component.translatable("gui.cubic_bigint.worldgen.action.rescue_terrain").getString();
			int rw = Math.max(42, Math.min(88, this.font.width(label) + 10));
			brx -= rw;
			rescueBtn = new Rect(brx, bBtnY, rw, bBtnH);
			brx -= 4;
		} else {
			rescueBtn = new Rect(0, 0, 0, 0);
		}

		Rect undoBtn;
		if (this.onUndo != null && this.canUndo.getAsBoolean() && banner.w() > 110) {
			String label = Component.translatable("gui.cubic_bigint.worldgen.action.undo").getString();
			int uw = Math.max(32, Math.min(56, this.font.width(label) + 10));
			brx -= uw;
			undoBtn = new Rect(brx, bBtnY, uw, bBtnH);
		} else {
			undoBtn = new Rect(0, 0, 0, 0);
		}

		return new Layout(
			modeTabs, resetViewBtn, expandBtn,
			seedFrame, seedInput, seedBitBadge, randomSeedBtn, copySeedBtn,
			plot, coordFrames, coordInputs, banner, undoBtn, rescueBtn
		);
	}

	private void syncAllEditBoxBounds(Layout layout) {
		Rect r = layout.seedInput();
		this.seedBox.setX(r.x());
		this.seedBox.setY(r.y());
		this.seedBox.setWidth(Math.max(16, r.w()));
		this.seedBox.setHeight(Math.max(10, r.h()));

		for (int i = 0; i < 3; i++) {
			Rect cr = layout.coordInputs()[i];
			this.coordBoxes[i].setX(cr.x());
			this.coordBoxes[i].setY(cr.y());
			this.coordBoxes[i].setWidth(Math.max(8, cr.w()));
			this.coordBoxes[i].setHeight(Math.max(10, cr.h()));
		}
	}

	// ---- Async HiDPI Render Scheduling & GPU Upload (Crisp NEAREST Only) ----

	private static int detectHiDpiScale() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.getWindow() == null) {
			return 1;
		}
		return Math.max(1, Math.min(3, mc.getWindow().getGuiScale()));
	}

	private void tickAsyncRenderPipeline(Rect plot) {
		// 1. Poll any newly completed background frame and upload to GPU in <1ms
		CompletedFrame ready = this.completedFrame.getAndSet(null);
		if (ready != null && ready.generation() > this.uploadedGeneration) {
			uploadFrameToGpu(ready);
			// If a 3D/2.5D drag pass finished after mouse release, immediately queue HiDPI refinement
			if (ready.dragPass() && this.dragAction == DragAction.NONE && !this.dirty) {
				this.dirty = true;
				this.wantDragPass = false;
			}
		}

		// 2. Check if plot dimensions, GUI HiDPI scale changed, or GPU texture was disposed
		int hiDpi = detectHiDpiScale();
		if (plot.w() != this.lastScheduledPlotW
			|| plot.h() != this.lastScheduledPlotH
			|| hiDpi != this.lastScheduledHiDpi
			|| (this.gpuTexture == null && !this.renderInFlight)) {
			this.dirty = true;
			this.wantDragPass = this.dragAction != DragAction.NONE;
		}

		// 3. Dispatch new background render job when dirty (never blocks Render thread)
		if (!this.dirty) {
			return;
		}

		TerrainPreviewRenderer.ViewMode mode = this.renderer.viewMode();
		boolean is3D = mode == TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D
			|| mode == TerrainPreviewRenderer.ViewMode.ISOMETRIC_3D;
		boolean dragging = this.wantDragPass || this.dragAction != DragAction.NONE;

		// While actively dragging, let an in-flight render finish before queueing the next so frames
		// land smoothly without starvation (2D views pan instantaneously via UV shift in the meantime).
		if (dragging && this.renderInFlight) {
			return;
		}

		this.dirty = false;
		this.wantDragPass = false;
		this.lastScheduledPlotW = plot.w();
		this.lastScheduledPlotH = plot.h();
		this.lastScheduledHiDpi = hiDpi;

		int targetW;
		int targetH;
		boolean dragPass;
		if (is3D && dragging) {
			// Crisp 1:1 logical plot resolution during 3D/2.5D drag (never half-res blur!), capped cleanly
			double clampScale = Math.min(1.0, Math.min((double) MAX_DRAG_3D_W / plot.w(), (double) MAX_DRAG_3D_H / plot.h()));
			targetW = Math.max(16, (int) Math.round(plot.w() * clampScale));
			targetH = Math.max(16, (int) Math.round(plot.h() * clampScale));
			dragPass = true;
		} else {
			// Full crisp HiDPI resolution for 2D modes (even during drag) and idle/released 3D/2.5D
			int rawW = Math.max(16, plot.w() * hiDpi);
			int rawH = Math.max(16, plot.h() * hiDpi);
			double clampScale = Math.min(1.0, Math.min((double) MAX_HD_W / rawW, (double) MAX_HD_H / rawH));
			targetW = Math.max(16, (int) Math.round(rawW * clampScale));
			targetH = Math.max(16, (int) Math.round(rawH * clampScale));
			dragPass = false;
		}

		AtomicBoolean prevCancel = this.activeCancelFlag;
		if (prevCancel != null) {
			prevCancel.set(true);
		}
		long gen = this.renderGeneration.incrementAndGet();
		AtomicBoolean cancelFlag = new AtomicBoolean(false);
		this.activeCancelFlag = cancelFlag;
		this.renderInFlight = true;
		this.renderStartedMs = System.currentTimeMillis();

		final int rw = targetW;
		final int rh = targetH;
		final int lw = plot.w();
		final int lh = plot.h();
		final boolean isDragPass = dragPass;
		final TerrainPreviewRenderer.CameraState camSnapshot = this.renderer.cameraState();

		this.activeFuture = TerrainPreviewRenderer.renderPool().submit(() -> {
			try {
				if (cancelFlag.get()) {
					return;
				}
				TerrainPreviewRenderer.RenderResult res = this.renderer.renderCancellable(rw, rh, lw, lh, cancelFlag);
				if (res != null && !cancelFlag.get()) {
					this.completedFrame.set(new CompletedFrame(gen, isDragPass, lw, lh, camSnapshot, res));
				}
			} finally {
				if (this.renderGeneration.get() == gen) {
					this.renderInFlight = false;
				}
			}
		});
	}

	private void uploadFrameToGpu(CompletedFrame frame) {
		TerrainPreviewRenderer.RenderResult res = frame.result();
		int w = res.width();
		int h = res.height();
		int[] pixels = res.pixels();
		if (w <= 0 || h <= 0 || pixels.length < w * h) {
			return;
		}

		if (this.gpuTexture == null || this.backingImage == null || this.gpuTexW != w || this.gpuTexH != h) {
			if (this.gpuTexture != null) {
				this.gpuTexture.close();
				this.gpuTexture = null;
			}
			if (this.backingImage != null) {
				this.backingImage.close();
				this.backingImage = null;
			}
			GpuDevice device = RenderSystem.getDevice();
			int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
			GpuTexture tex = device.createTexture(
				() -> "cubic_bigint:terrain_preview_" + this.instanceId,
				usage,
				GpuFormat.RGBA8_UNORM,
				w,
				h,
				1,
				1
			);
			GpuTextureView view = device.createTextureView(tex);
			GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
			this.gpuTexture = new TextureResources(tex, view, sampler);
			this.backingImage = new NativeImage(NativeImage.Format.RGBA, w, h, false);
			this.gpuTexW = w;
			this.gpuTexH = h;
		}

		for (int py = 0; py < h; py++) {
			int rowOff = py * w;
			for (int px = 0; px < w; px++) {
				this.backingImage.setPixel(px, py, pixels[rowOff + px]);
			}
		}
		this.backingImage.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.gpuTexture.texture());

		this.displayedResult = res;
		this.texCameraState = frame.cameraState();
		this.uploadedGeneration = frame.generation();
		this.cachedProbe = null;
	}

	// ---- Rendering ----

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();

		Layout layout = computeLayout();
		syncAllEditBoxBounds(layout);
		tickAsyncRenderPipeline(layout.plot());

		// Minimalist dark-glass frame & 2-row header + bottom coordinate footer chrome
		CubicStudioTheme.drawRoundedRect(g, x, y, w, h, CubicStudioTheme.BG_CARD, CubicStudioTheme.BORDER_SUBTLE);
		g.fill(x + 1, y + 1, x + w - 1, y + TOP_CHROME_H, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(x + 1, x + w - 2, y + TOP_ROW1_H, CubicStudioTheme.DIVIDER);
		g.horizontalLine(x + 1, x + w - 2, y + TOP_CHROME_H, CubicStudioTheme.BORDER_SUBTLE);
		g.fill(x + 1, y + h - BOTTOM_BAR_H, x + w - 1, y + h - 1, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(x + 1, x + w - 2, y + h - BOTTOM_BAR_H, CubicStudioTheme.BORDER_SUBTLE);

		// Top Row 1: 4 minimalist ViewMode tabs (short labels, full names in tooltips)
		TerrainPreviewRenderer.ViewMode[] modes = TerrainPreviewRenderer.ViewMode.values();
		for (int i = 0; i < modes.length; i++) {
			TerrainPreviewRenderer.ViewMode mode = modes[i];
			Rect r = layout.modeTabs()[i];
			boolean active = this.renderer.viewMode() == mode;
			boolean hovered = r.contains(mouseX, mouseY);
			drawModeTab(g, r, Component.translatable(mode.shortLangKey()), active, hovered);
			if (hovered) {
				g.setTooltipForNextFrame(this.font, Component.translatable(mode.langKey()), mouseX, mouseY);
			}
		}

		// Top Row 1 right: crisp glyph Reset View (↺) + Expand/Collapse (⤢ / ⤡)
		boolean resetHover = layout.resetViewBtn().contains(mouseX, mouseY);
		drawGlyphButton(g, layout.resetViewBtn(), CubicStudioTheme.RESET_GLYPH, false, resetHover, CubicStudioTheme.ACCENT_PRIMARY);
		if (resetHover) {
			g.setTooltipForNextFrame(this.font, Component.translatable("gui.cubic_bigint.worldgen.action.reset_view"), mouseX, mouseY);
		}

		if (layout.expandBtn().w() > 0) {
			boolean expHover = layout.expandBtn().contains(mouseX, mouseY);
			Component expTip = Component.translatable(
				this.expanded
					? "gui.cubic_bigint.worldgen.action.collapse_preview"
					: "gui.cubic_bigint.worldgen.action.expand_preview"
			);
			drawGlyphButton(
				g, layout.expandBtn(),
				this.expanded ? COLLAPSE_GLYPH : EXPAND_GLYPH,
				this.expanded, expHover, CubicStudioTheme.ACCENT_PRIMARY
			);
			if (expHover) {
				g.setTooltipForNextFrame(this.font, expTip, mouseX, mouseY);
			}
		}

		// Top Row 2: Direct Editable BigInteger Seed Bar
		Rect sf = layout.seedFrame();
		boolean seedHover = sf.contains(mouseX, mouseY);
		int seedBorder = this.seedInvalid
			? CubicStudioTheme.ACCENT_ERROR
			: (this.seedBox.isFocused()
				? CubicStudioTheme.ACCENT_PRIMARY
				: (seedHover ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE));
		CubicStudioTheme.drawRoundedRect(g, sf.x(), sf.y(), sf.w(), sf.h(), CubicStudioTheme.BG_INPUT, seedBorder);
		this.seedBox.extractRenderState(g);

		if (layout.seedBitBadge().w() > 0) {
			Rect bb = layout.seedBitBadge();
			CubicStudioTheme.drawRoundedRect(
				g, bb.x(), bb.y(), bb.w(), bb.h(),
				CubicStudioTheme.ACCENT_PRIMARY_FILL,
				CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x55)
			);
			String badgeTxt = this.renderer.bigSeed().bitLength() + "b";
			drawCenteredLabel(g, badgeTxt, bb.x() + bb.w() / 2, bb.y() + (bb.h() - 8) / 2, CubicStudioTheme.ACCENT_PRIMARY);
		}

		if (seedHover) {
			if (this.seedInvalid && this.seedErrorTooltip != null) {
				g.setTooltipForNextFrame(this.font, this.seedErrorTooltip, mouseX, mouseY);
			} else if (layout.seedBitBadge().contains(mouseX, mouseY)) {
				BigSeed cur = this.renderer.bigSeed();
				g.setTooltipForNextFrame(
					this.font,
					Component.translatable("gui.cubic_bigint.worldgen.preview.seed_bits", cur.bitLength()),
					mouseX,
					mouseY
				);
			} else {
				g.setTooltipForNextFrame(
					this.font,
					Component.translatable("gui.cubic_bigint.worldgen.preview.seed_hint"),
					mouseX,
					mouseY
				);
			}
		}

		boolean randHover = layout.randomSeedBtn().contains(mouseX, mouseY);
		drawActionButton(
			g, layout.randomSeedBtn(),
			Component.translatable("gui.cubic_bigint.worldgen.action.random_seed_short"),
			false, randHover, CubicStudioTheme.ACCENT_PRIMARY
		);
		if (randHover) {
			g.setTooltipForNextFrame(
				this.font,
				Component.translatable("gui.cubic_bigint.worldgen.action.random_bigint_seed"),
				mouseX,
				mouseY
			);
		}

		boolean copiedActive = System.currentTimeMillis() < this.copiedToastUntilMs;
		boolean copyHover = layout.copySeedBtn().contains(mouseX, mouseY);
		Component copyLabel = copiedActive
			? Component.literal(CHECK_GLYPH)
			: Component.translatable("gui.cubic_bigint.worldgen.action.copy_seed_short");
		drawActionButton(
			g, layout.copySeedBtn(), copyLabel, copiedActive, copyHover,
			copiedActive ? CubicStudioTheme.ACCENT_SUCCESS : CubicStudioTheme.ACCENT_PRIMARY
		);
		if (copyHover) {
			Component copyTip = copiedActive
				? Component.translatable("gui.cubic_bigint.worldgen.status.copied")
				: Component.translatable("gui.cubic_bigint.worldgen.preview.seed", this.renderer.bigSeed().formatCompact(32));
			g.setTooltipForNextFrame(this.font, copyTip, mouseX, mouseY);
		}

		// Plot viewport: 1 SINGLE GPU blit call with crisp FilterMode.NEAREST always!
		Rect plot = layout.plot();
		g.fill(plot.x(), plot.y(), plot.x() + plot.w(), plot.y() + plot.h(), COL_VIEWPORT_BG);

		boolean showBanner = this.displayedResult != null
			&& this.displayedResult.health().status() != TerrainPreviewRenderer.TerrainHealth.Status.OK;

		TerrainPreviewRenderer.ViewMode activeMode = this.renderer.viewMode();
		g.enableScissor(plot.x(), plot.y(), plot.x() + plot.w(), plot.y() + plot.h());
		if (this.gpuTexture != null) {
			blitCrispTerrainTexture(g, plot, activeMode);
		}

		if (activeMode == TerrainPreviewRenderer.ViewMode.CROSS_SECTION) {
			drawCrossSectionOverlays(g, plot, showBanner);
		} else if (activeMode == TerrainPreviewRenderer.ViewMode.TOP_DOWN) {
			drawTopDownOverlays(g, plot, showBanner);
		}

		if (showBanner) {
			drawRescueBanner(g, layout, mouseX, mouseY);
		}

		// Subtle rendering indicator badge only when an off-thread job exceeds 120ms
		if (this.renderInFlight && (System.currentTimeMillis() - this.renderStartedMs) > RENDER_BADGE_DELAY_MS) {
			String badge = Component.translatable("gui.cubic_bigint.worldgen.preview.rendering").getString();
			int bw = this.font.width(badge) + 10;
			int bh = 12;
			int bx = plot.x() + plot.w() - bw - 4;
			int by = plot.y() + (showBanner ? BANNER_H + 5 : 4);
			if (activeMode == TerrainPreviewRenderer.ViewMode.TOP_DOWN) {
				bx -= 18;
			}
			CubicStudioTheme.drawRoundedRect(
				g, bx, by, bw, bh,
				CubicStudioTheme.BG_OVERLAY,
				CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x66)
			);
			g.text(this.font, badge, bx + 5, by + 2, CubicStudioTheme.ACCENT_PRIMARY, false);
		}

		// Hover crosshair & probe HUD (or mode-specific controls hint when idle)
		boolean overBanner = showBanner && layout.banner().contains(mouseX, mouseY);
		if (plot.contains(mouseX, mouseY) && !overBanner && this.dragAction == DragAction.NONE && this.displayedResult != null) {
			drawHoverProbeHud(g, plot, mouseX, mouseY);
		} else if (plot.w() >= 110 && plot.h() >= 48) {
			String hintKey = switch (activeMode) {
				case PERSPECTIVE_3D -> "gui.cubic_bigint.worldgen.preview.controls_hint_3d";
				case ISOMETRIC_3D -> "gui.cubic_bigint.worldgen.preview.controls_hint_25d";
				case CROSS_SECTION, TOP_DOWN -> "gui.cubic_bigint.worldgen.preview.controls_hint";
			};
			int reserveRight = activeMode == TerrainPreviewRenderer.ViewMode.TOP_DOWN
				? computeTopDownScaleBarWidth() + 10
				: 4;
			int maxHintW = Math.max(24, plot.w() - 12 - reserveRight);
			String hint = CubicStudioTheme.ellipsis(this.font, Component.translatable(hintKey).getString(), maxHintW);
			if (!hint.isEmpty()) {
				int pillW = this.font.width(hint) + 8;
				int pillH = 12;
				int pillX = plot.x() + 4;
				int pillY = plot.y() + plot.h() - pillH - 4;
				CubicStudioTheme.drawRoundedRect(g, pillX, pillY, pillW, pillH, CubicStudioTheme.BG_OVERLAY, 0);
				g.text(this.font, hint, pillX + 4, pillY + 2, CubicStudioTheme.TEXT_SECONDARY, false);
			}
		}
		g.disableScissor();
		g.outline(plot.x(), plot.y(), plot.w(), plot.h(), CubicStudioTheme.BORDER_SUBTLE);

		// Axes outside the plot scissor
		if (activeMode == TerrainPreviewRenderer.ViewMode.CROSS_SECTION) {
			drawCrossSectionAxes(g, plot);
		} else if (activeMode == TerrainPreviewRenderer.ViewMode.TOP_DOWN) {
			drawTopDownXAxis(g, plot);
		}

		// Bottom Direct BigInteger X / Y / Z Coordinate Bar (minimalist charcoal frames & muted axis labels)
		for (int i = 0; i < 3; i++) {
			Rect cf = layout.coordFrames()[i];
			boolean hovered = cf.contains(mouseX, mouseY);
			boolean focused = this.coordBoxes[i].isFocused();
			int border = this.coordInvalid[i]
				? CubicStudioTheme.ACCENT_ERROR
				: (focused
					? CubicStudioTheme.withAlpha(AXIS_COLORS[i], 0xCC)
					: (hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE));
			CubicStudioTheme.drawRoundedRect(g, cf.x(), cf.y(), cf.w(), cf.h(), CubicStudioTheme.BG_INPUT, border);
			int axisTextCol = focused ? AXIS_COLORS[i] : CubicStudioTheme.withAlpha(AXIS_COLORS[i], 0xCC);
			g.text(this.font, AXIS_LABELS[i], cf.x() + 4, cf.y() + (cf.h() - 8) / 2, axisTextCol, false);
			this.coordBoxes[i].extractRenderState(g);

			if (hovered) {
				Component tip = this.coordInvalid[i]
					? Component.translatable("gui.cubic_bigint.worldgen.preview.coord_invalid")
					: Component.translatable("gui.cubic_bigint.worldgen.preview.coord_tooltip");
				g.setTooltipForNextFrame(this.font, tip, mouseX, mouseY);
			}
		}
	}

	/**
	 * Blits the cached GPU texture using crisp {@link FilterMode#NEAREST} sampling.
	 * In 2D Cross-Section and Top-Down views, translates the texture immediately via exact UV-clipped
	 * screen offset while dragging so panning stays razor-sharp at 60 FPS while off-thread HiDPI
	 * frames stream in.
	 */
	private void blitCrispTerrainTexture(GuiGraphicsExtractor g, Rect plot, TerrainPreviewRenderer.ViewMode activeMode) {
		GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		int offX = 0;
		int offY = 0;

		TerrainPreviewRenderer.CameraState texCam = this.texCameraState;
		if (texCam != null
			&& texCam.viewMode() == activeMode
			&& (activeMode == TerrainPreviewRenderer.ViewMode.CROSS_SECTION
				|| activeMode == TerrainPreviewRenderer.ViewMode.TOP_DOWN)) {
			TerrainPreviewRenderer.CameraState curCam = this.renderer.cameraState();
			double bpp = texCam.blocksPerPixel();
			if (bpp > 0.0 && Math.abs(bpp - curCam.blocksPerPixel()) < 1.0e-6) {
				double dxWorld = curCam.anchorX().subtract(texCam.anchorX()).doubleValue() + (curCam.panX() - texCam.panX());
				offX = (int) Math.round(-dxWorld / bpp);
				if (activeMode == TerrainPreviewRenderer.ViewMode.CROSS_SECTION) {
					double dyWorld = curCam.anchorY().subtract(texCam.anchorY()).doubleValue() + (curCam.panY() - texCam.panY());
					offY = (int) Math.round(dyWorld / bpp);
				} else {
					double dzWorld = curCam.anchorZ().subtract(texCam.anchorZ()).doubleValue() + (curCam.panZ() - texCam.panZ());
					offY = (int) Math.round(-dzWorld / bpp);
				}
			}
		}

		if (offX == 0 && offY == 0) {
			g.blit(
				this.gpuTexture.textureView(),
				sampler,
				plot.x(),
				plot.y(),
				plot.x() + plot.w(),
				plot.y() + plot.h(),
				0.0F,
				1.0F,
				0.0F,
				1.0F
			);
			return;
		}

		int shiftedX0 = plot.x() + offX;
		int shiftedY0 = plot.y() + offY;
		int dstX0 = Math.max(plot.x(), shiftedX0);
		int dstY0 = Math.max(plot.y(), shiftedY0);
		int dstX1 = Math.min(plot.x() + plot.w(), shiftedX0 + plot.w());
		int dstY1 = Math.min(plot.y() + plot.h(), shiftedY0 + plot.h());
		if (dstX1 <= dstX0 || dstY1 <= dstY0) {
			return;
		}

		float u0 = (float) (dstX0 - shiftedX0) / (float) plot.w();
		float u1 = (float) (dstX1 - shiftedX0) / (float) plot.w();
		float v0 = (float) (dstY0 - shiftedY0) / (float) plot.h();
		float v1 = (float) (dstY1 - shiftedY0) / (float) plot.h();
		g.blit(
			this.gpuTexture.textureView(),
			sampler,
			dstX0,
			dstY0,
			dstX1,
			dstY1,
			u0,
			u1,
			v0,
			v1
		);
	}

	private void drawCrossSectionOverlays(GuiGraphicsExtractor g, Rect plot, boolean showBanner) {
		int seaY = plot.y() + (int) Math.round(this.renderer.worldYToScreenY(this.settings.waterLevel, plot.h()));
		if (seaY >= plot.y() + 2 && seaY <= plot.y() + plot.h() - 2) {
			boolean lava = this.settings.lavaOceans
				|| (this.settings.noiseRouter != null
				&& this.settings.noiseRouter.defaultFluid() != null
				&& this.settings.noiseRouter.defaultFluid().is(Blocks.LAVA));
			int seaAccent = lava ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.ACCENT_PRIMARY;
			int lineColor = CubicStudioTheme.withAlpha(seaAccent, 0xAA);
			for (int dx = 0; dx < plot.w(); dx += 9) {
				int x0 = plot.x() + dx;
				int x1 = Math.min(plot.x() + plot.w(), x0 + 5);
				g.fill(x0, seaY, x1, seaY + 1, lineColor);
			}

			String seaText = formatSeaLevelLabel(this.settings.waterLevel);
			int pillW = this.font.width(seaText) + 8;
			int pillH = 11;
			int pillX = plot.x() + plot.w() - pillW - 4;
			int pillY = Math.max(plot.y() + (showBanner ? BANNER_H + 4 : 2), Math.min(plot.y() + plot.h() - pillH - 2, seaY - pillH - 2));
			CubicStudioTheme.drawRoundedRect(
				g, pillX, pillY, pillW, pillH,
				CubicStudioTheme.BG_OVERLAY,
				CubicStudioTheme.withAlpha(seaAccent, 0x66)
			);
			g.text(this.font, seaText, pillX + 4, pillY + 2, seaAccent, false);
		}

		if (this.displayedResult == null || this.displayedResult.biomeBands().isEmpty()) {
			return;
		}
		int pillY = plot.y() + (showBanner ? BANNER_H + 5 : 3);
		int pillH = 12;
		for (TerrainPreviewRenderer.BiomeBand band : this.displayedResult.biomeBands()) {
			int bx0 = Math.max(0, band.startPx());
			int bx1 = Math.min(plot.w(), band.endPx());
			if (bx0 > 0 && bx0 < plot.w()) {
				g.verticalLine(plot.x() + bx0, plot.y(), plot.y() + plot.h() - 1, 0x2AFFFFFF);
			}
			int bandW = bx1 - bx0;
			if (bandW < 28) {
				continue;
			}
			String label = CubicStudioTheme.ellipsis(this.font, band.displayName(), bandW - 10);
			if (label.isEmpty()) {
				continue;
			}
			int textW = this.font.width(label);
			int pillW = Math.min(bandW - 4, textW + 8);
			int pillX = plot.x() + bx0 + (bandW - pillW) / 2;
			CubicStudioTheme.drawRoundedRect(
				g, pillX, pillY, pillW, pillH,
				CubicStudioTheme.BG_OVERLAY,
				CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x66)
			);
			g.text(this.font, label, pillX + (pillW - textW) / 2, pillY + 2, CubicStudioTheme.TEXT_PRIMARY, false);
		}
	}

	private void drawTopDownOverlays(GuiGraphicsExtractor g, Rect plot, boolean showBanner) {
		int badgeY = plot.y() + (showBanner ? BANNER_H + 5 : 4);
		int badgeW = 14;
		int badgeH = 13;
		int badgeX = plot.x() + plot.w() - badgeW - 4;
		CubicStudioTheme.drawRoundedRect(g, badgeX, badgeY, badgeW, badgeH, CubicStudioTheme.BG_OVERLAY, CubicStudioTheme.BORDER_SUBTLE);
		drawCenteredLabel(g, "N", badgeX + badgeW / 2, badgeY + 3, CubicStudioTheme.ACCENT_PRIMARY);

		double spanBlocks = niceStep(48.0 * this.renderer.blocksPerPixel());
		int barPx = Math.max(18, Math.min(72, (int) Math.round(spanBlocks / this.renderer.blocksPerPixel())));
		String scaleLabel = ((int) Math.round(spanBlocks)) + "b";
		int boxW = computeTopDownScaleBarWidth();
		int boxH = 15;
		int boxX = plot.x() + plot.w() - boxW - 4;
		int boxY = plot.y() + plot.h() - boxH - 4;
		CubicStudioTheme.drawRoundedRect(g, boxX, boxY, boxW, boxH, CubicStudioTheme.BG_OVERLAY, CubicStudioTheme.BORDER_SUBTLE);
		int lineX0 = boxX + (boxW - barPx) / 2;
		g.fill(lineX0, boxY + boxH - 4, lineX0 + barPx, boxY + boxH - 2, CubicStudioTheme.ACCENT_PRIMARY);
		drawCenteredLabel(g, scaleLabel, boxX + boxW / 2, boxY + 2, CubicStudioTheme.TEXT_SECONDARY);
	}

	private int computeTopDownScaleBarWidth() {
		double spanBlocks = niceStep(48.0 * this.renderer.blocksPerPixel());
		int barPx = Math.max(18, Math.min(72, (int) Math.round(spanBlocks / this.renderer.blocksPerPixel())));
		String scaleLabel = ((int) Math.round(spanBlocks)) + "b";
		return Math.max(barPx, this.font.width(scaleLabel)) + 8;
	}

	private void drawRescueBanner(GuiGraphicsExtractor g, Layout layout, int mouseX, int mouseY) {
		TerrainPreviewRenderer.TerrainHealth.Status status = this.displayedResult.health().status();
		boolean isErr = status == TerrainPreviewRenderer.TerrainHealth.Status.EXTREME_NAN;
		int accent = isErr ? CubicStudioTheme.ACCENT_ERROR : CubicStudioTheme.ACCENT_MODIFIED;

		Rect b = layout.banner();
		CubicStudioTheme.drawRoundedRect(
			g, b.x(), b.y(), b.w(), b.h(),
			CubicStudioTheme.BG_POPUP,
			CubicStudioTheme.withAlpha(accent, 0x77)
		);
		g.fill(b.x() + 1, b.y() + 1, b.x() + b.w() - 1, b.y() + b.h() - 1, CubicStudioTheme.withAlpha(accent, 0x1E));
		g.fill(b.x(), b.y() + 1, b.x() + 2, b.y() + b.h() - 1, accent);

		String key = switch (status) {
			case EMPTY_VOID -> "gui.cubic_bigint.worldgen.warning.empty_void";
			case SOLID_WALL -> "gui.cubic_bigint.worldgen.warning.solid_wall";
			case EXTREME_NAN -> "gui.cubic_bigint.worldgen.warning.extreme_nan";
			default -> "gui.cubic_bigint.worldgen.warning.empty_void";
		};

		int buttonsLeft = b.x() + b.w() - 4;
		if (layout.rescueBtn().w() > 0) {
			buttonsLeft = Math.min(buttonsLeft, layout.rescueBtn().x() - 4);
		}
		if (layout.undoBtn().w() > 0) {
			buttonsLeft = Math.min(buttonsLeft, layout.undoBtn().x() - 4);
		}

		int textAvail = Math.max(16, buttonsLeft - (b.x() + 8));
		String msg = CubicStudioTheme.ellipsis(this.font, Component.translatable(key).getString(), textAvail);
		g.text(this.font, msg, b.x() + 7, b.y() + (b.h() - 8) / 2, CubicStudioTheme.TEXT_PRIMARY, false);

		if (layout.undoBtn().w() > 0) {
			boolean h = layout.undoBtn().contains(mouseX, mouseY);
			drawActionButton(g, layout.undoBtn(), Component.translatable("gui.cubic_bigint.worldgen.action.undo"), false, h, accent);
		}
		if (layout.rescueBtn().w() > 0) {
			boolean h = layout.rescueBtn().contains(mouseX, mouseY);
			drawActionButton(g, layout.rescueBtn(), Component.translatable("gui.cubic_bigint.worldgen.action.rescue_terrain"), true, h, accent);
		}
	}

	private void drawHoverProbeHud(GuiGraphicsExtractor g, Rect plot, int mouseX, int mouseY) {
		int relPx = mouseX - plot.x();
		int relPy = mouseY - plot.y();
		if (this.cachedProbe == null || this.lastProbeX != relPx || this.lastProbeY != relPy) {
			this.cachedProbe = this.renderer.probe(relPx, relPy, plot.w(), plot.h());
			this.lastProbeX = relPx;
			this.lastProbeY = relPy;
		}
		TerrainPreviewRenderer.ProbeResult probe = this.cachedProbe;

		g.fill(mouseX - 4, mouseY, mouseX + 5, mouseY + 1, 0x88FFFFFF);
		g.fill(mouseX, mouseY - 4, mouseX + 1, mouseY + 5, 0x88FFFFFF);

		String matLabel = switch (probe.material()) {
			case SOLID -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.solid").getString();
			case AIR -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.air").getString();
			case WATER -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.water").getString();
			case LAVA -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.lava").getString();
			case CAVE -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.cave").getString();
			case NAN -> Component.translatable("gui.cubic_bigint.worldgen.preview.probe.nan").getString();
		};

		String densStr = Double.isFinite(probe.density())
			? String.format(Locale.ROOT, "%.1f", probe.density())
			: "NaN";
		String coords;
		if (this.renderer.viewMode() == TerrainPreviewRenderer.ViewMode.CROSS_SECTION) {
			coords = "X:" + TerrainPreviewRenderer.formatCompactCoord(probe.x())
				+ " Y:" + TerrainPreviewRenderer.formatCompactCoord(probe.y());
		} else {
			coords = "X:" + TerrainPreviewRenderer.formatCompactCoord(probe.x())
				+ " Y:" + TerrainPreviewRenderer.formatCompactCoord(probe.y())
				+ " Z:" + TerrainPreviewRenderer.formatCompactCoord(probe.z());
		}
		String fullHud = coords + " | " + probe.biomeName() + " | " + matLabel + " | d=" + densStr;

		int reserveRight = this.renderer.viewMode() == TerrainPreviewRenderer.ViewMode.TOP_DOWN
			? computeTopDownScaleBarWidth() + 10
			: 4;
		int maxHudW = Math.max(40, plot.w() - 4 - reserveRight);
		String shown = CubicStudioTheme.ellipsis(this.font, fullHud, maxHudW - 10);
		int pillW = Math.min(maxHudW, this.font.width(shown) + 10);
		int pillH = 13;
		int pillX = plot.x() + 4;
		int pillY = plot.y() + plot.h() - pillH - 4;
		CubicStudioTheme.drawRoundedRect(g, pillX, pillY, pillW, pillH, CubicStudioTheme.BG_POPUP, CubicStudioTheme.BORDER_SUBTLE);
		g.text(this.font, shown, pillX + 5, pillY + 3, CubicStudioTheme.TEXT_PRIMARY, false);
	}

	private void drawCrossSectionAxes(GuiGraphicsExtractor g, Rect plot) {
		double bpp = this.renderer.blocksPerPixel();
		double ySpan = plot.h() * bpp;
		double yStep = niceStep(ySpan / 4.0);
		double centerY = this.renderer.anchorY().doubleValue() + this.renderer.panY();
		double minY = centerY - ySpan * 0.5;
		double maxY = centerY + ySpan * 0.5;
		double firstY = Math.ceil(minY / yStep) * yStep;

		int lastTickSy = Integer.MIN_VALUE;
		for (double ty = firstY; ty <= maxY; ty += yStep) {
			int sy = plot.y() + (int) Math.round(plot.h() * 0.5 - (ty - centerY) / bpp);
			if (sy < plot.y() + 4 || sy > plot.y() + plot.h() - 6) {
				continue;
			}
			if (lastTickSy != Integer.MIN_VALUE && Math.abs(sy - lastTickSy) < 11) {
				continue;
			}
			g.horizontalLine(plot.x() - 3, plot.x() - 1, sy, CubicStudioTheme.BORDER_SUBTLE);
			BigInteger bigTickY = this.renderer.anchorY().add(BigInteger.valueOf(Math.round(this.renderer.panY() + (ty - centerY))));
			String label = CubicStudioTheme.ellipsis(this.font, TerrainPreviewRenderer.formatCompactCoord(bigTickY), CROSS_LEFT_AXIS_W - 6);
			int lw = this.font.width(label);
			g.text(this.font, label, plot.x() - 5 - lw, sy - 4, CubicStudioTheme.TEXT_SECONDARY, false);
			lastTickSy = sy;
		}
		drawTopDownXAxis(g, plot);
	}

	private void drawTopDownXAxis(GuiGraphicsExtractor g, Rect plot) {
		double bpp = this.renderer.blocksPerPixel();
		double xSpan = plot.w() * bpp;
		double xStep = niceStep(xSpan / 5.0);
		double minRel = -xSpan * 0.5;
		double maxRel = xSpan * 0.5;
		boolean hugeX = this.renderer.anchorX().bitLength() > 40;
		double baseOffset = hugeX
			? this.renderer.panX()
			: this.renderer.anchorX().doubleValue() + this.renderer.panX();
		double firstX = Math.ceil((baseOffset + minRel) / xStep) * xStep;

		int lastRight = Integer.MIN_VALUE;
		int labelY = plot.y() + plot.h() + 3;
		for (double tx = firstX; tx <= baseOffset + maxRel; tx += xStep) {
			double rel = tx - baseOffset;
			int sx = plot.x() + (int) Math.round(plot.w() * 0.5 + rel / bpp);
			if (sx < plot.x() + 4 || sx > plot.x() + plot.w() - 6) {
				continue;
			}
			String label;
			if (hugeX) {
				long delta = Math.round(this.renderer.panX() + rel);
				if (Math.abs(rel) <= xStep * 0.5) {
					label = TerrainPreviewRenderer.formatCompactCoord(this.renderer.anchorX());
				} else {
					label = (delta >= 0 ? "+" : "") + delta;
				}
			} else {
				BigInteger bigTickX = this.renderer.anchorX().add(BigInteger.valueOf(Math.round(this.renderer.panX() + rel)));
				label = TerrainPreviewRenderer.formatCompactCoord(bigTickX);
			}
			int lw = this.font.width(label);
			int drawX = Math.max(plot.x(), Math.min(plot.x() + plot.w() - lw, sx - lw / 2));
			if (drawX < lastRight + 6) {
				continue;
			}
			g.verticalLine(sx, plot.y() + plot.h(), plot.y() + plot.h() + 2, CubicStudioTheme.BORDER_SUBTLE);
			g.text(this.font, label, drawX, labelY, CubicStudioTheme.TEXT_SECONDARY, false);
			lastRight = drawX + lw;
		}
	}

	private void drawModeTab(GuiGraphicsExtractor g, Rect r, Component label, boolean active, boolean hovered) {
		if (r.w() <= 2 || r.h() <= 2) {
			return;
		}
		int fill = active
			? CubicStudioTheme.BG_CONTROL_ACTIVE
			: (hovered ? CubicStudioTheme.BG_CONTROL_HOVER : 0);
		int border = active
			? CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x3C)
			: (hovered ? CubicStudioTheme.BORDER_SUBTLE : 0);
		if (fill != 0 || border != 0) {
			CubicStudioTheme.drawRoundedRect(g, r.x(), r.y(), r.w(), r.h(), fill, border);
		}
		if (active && r.w() > 6) {
			g.fill(r.x() + 3, r.y() + r.h() - 1, r.x() + r.w() - 3, r.y() + r.h(), CubicStudioTheme.ACCENT_PRIMARY);
		}
		int textCol = active
			? CubicStudioTheme.TEXT_PRIMARY
			: (hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
		String shown = CubicStudioTheme.ellipsis(this.font, label.getString(), Math.max(6, r.w() - 4));
		drawCenteredLabel(g, shown, r.x() + r.w() / 2, r.y() + (r.h() - 8) / 2, textCol);
	}

	private void drawGlyphButton(GuiGraphicsExtractor g, Rect r, String glyph, boolean active, boolean hovered, int accent) {
		if (r.w() <= 2 || r.h() <= 2) {
			return;
		}
		int fill = active
			? CubicStudioTheme.withAlpha(accent, 0x26)
			: (hovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL);
		int border = active
			? CubicStudioTheme.withAlpha(accent, 0x80)
			: (hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
		int textCol = active
			? accent
			: (hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
		CubicStudioTheme.drawRoundedRect(g, r.x(), r.y(), r.w(), r.h(), fill, border);
		drawCenteredLabel(g, glyph, r.x() + r.w() / 2, r.y() + (r.h() - 8) / 2, textCol);
	}

	private void drawActionButton(GuiGraphicsExtractor g, Rect r, Component label, boolean active, boolean hovered, int accent) {
		if (r.w() <= 2 || r.h() <= 2) {
			return;
		}
		int fill = active
			? CubicStudioTheme.withAlpha(accent, 0x2A)
			: (hovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL);
		int border = active
			? CubicStudioTheme.withAlpha(accent, 0x88)
			: (hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
		int textCol = active
			? (accent == CubicStudioTheme.ACCENT_SUCCESS ? CubicStudioTheme.ACCENT_SUCCESS : CubicStudioTheme.TEXT_PRIMARY)
			: (hovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
		CubicStudioTheme.drawRoundedRect(g, r.x(), r.y(), r.w(), r.h(), fill, border);
		String shown = CubicStudioTheme.ellipsis(this.font, label.getString(), Math.max(6, r.w() - 6));
		drawCenteredLabel(g, shown, r.x() + r.w() / 2, r.y() + (r.h() - 8) / 2, textCol);
	}

	private void drawCenteredLabel(GuiGraphicsExtractor g, String text, int centerX, int y, int color) {
		int textW = this.font.width(text);
		g.text(this.font, text, centerX - textW / 2, y, color, false);
	}

	private String formatSeaLevelLabel(float waterLevel) {
		String raw = Component.translatable("gui.cubic_bigint.worldgen.preview.sea_level", Math.round(waterLevel)).getString();
		String num = Integer.toString(Math.round(waterLevel));
		return raw.contains(num) ? raw : (raw + " Y=" + num);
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

	// ---- Full Mouse & Keyboard Input Handling ----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!this.active || !this.visible) {
			return false;
		}
		double mx = event.x();
		double my = event.y();
		if (!isMouseOver(mx, my)) {
			if (isAnyInputFocused()) {
				unfocusAllInputs();
			}
			return false;
		}

		Layout layout = computeLayout();
		syncAllEditBoxBounds(layout);

		// 1. Seed EditBox click (left-click focuses SDL3 EditBox cleanly even in frame padding / badge)
		if (layout.seedFrame().contains(mx, my)) {
			if (event.isLeftMouse()) {
				commitCoordinateInputsIfValid();
				for (EditBox box : this.coordBoxes) {
					box.setFocused(false);
				}
				super.setFocused(true);
				this.seedBox.setFocused(true);
				double cx = Math.max(this.seedBox.getX(), Math.min(this.seedBox.getRight() - 1, mx));
				double cy = Math.max(this.seedBox.getY(), Math.min(this.seedBox.getBottom() - 1, my));
				this.seedBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
				return true;
			}
			return false;
		}

		// 2. Bottom X / Y / Z Coordinate EditBox clicks
		for (int i = 0; i < 3; i++) {
			if (layout.coordFrames()[i].contains(mx, my)) {
				if (event.isLeftMouse()) {
					int prevCoord = focusedCoordIndex();
					if (prevCoord >= 0 && prevCoord != i) {
						commitCoordinateInputsIfValid();
					}
					this.seedBox.setFocused(false);
					for (int j = 0; j < 3; j++) {
						this.coordBoxes[j].setFocused(j == i);
					}
					super.setFocused(true);
					EditBox box = this.coordBoxes[i];
					double cx = Math.max(box.getX(), Math.min(box.getRight() - 1, mx));
					double cy = Math.max(box.getY(), Math.min(box.getBottom() - 1, my));
					box.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
					return true;
				}
				return false;
			}
		}

		// Clicking anywhere else in the preview commits & blurs all text inputs
		if (isAnyInputFocused()) {
			commitCoordinateInputsIfValid();
			this.seedBox.setFocused(false);
			for (EditBox box : this.coordBoxes) {
				box.setFocused(false);
			}
		}

		if (event.isLeftMouse()) {
			// 3. Top Row 1 ViewMode tabs
			TerrainPreviewRenderer.ViewMode[] modes = TerrainPreviewRenderer.ViewMode.values();
			for (int i = 0; i < modes.length; i++) {
				if (layout.modeTabs()[i].contains(mx, my)) {
					setViewMode(modes[i]);
					return true;
				}
			}

			// 4. Top Row 1 action pills
			if (layout.resetViewBtn().contains(mx, my)) {
				resetView();
				return true;
			}
			if (layout.expandBtn().contains(mx, my) && this.onToggleExpand != null) {
				this.onToggleExpand.run();
				markDirty(false);
				return true;
			}

			// 5. Top Row 2 Seed bar buttons (Random BigInt / Copy)
			if (layout.randomSeedBtn().contains(mx, my)) {
				BigSeed fresh = this.renderer.randomBigSeed();
				this.syncingSeedText = true;
				try {
					this.seedBox.setValue(fresh.canonicalString());
					this.seedInvalid = false;
					this.seedErrorTooltip = null;
				} finally {
					this.syncingSeedText = false;
				}
				markDirty(false);
				if (this.onSeedChanged != null) {
					this.onSeedChanged.accept(fresh.canonicalString());
				}
				return true;
			}
			if (layout.copySeedBtn().contains(mx, my)) {
				String toCopy = this.seedBox.getValue().isBlank()
					? this.renderer.bigSeed().canonicalString()
					: this.seedBox.getValue().trim();
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.keyboardHandler != null) {
					mc.keyboardHandler.setClipboard(toCopy);
					this.copiedToastUntilMs = System.currentTimeMillis() + COPIED_TOAST_MS;
				}
				return true;
			}

			// 6. Degenerate terrain rescue banner buttons
			boolean showBanner = this.displayedResult != null
				&& this.displayedResult.health().status() != TerrainPreviewRenderer.TerrainHealth.Status.OK;
			if (showBanner) {
				if (layout.undoBtn().contains(mx, my) && this.onUndo != null && this.canUndo.getAsBoolean()) {
					this.onUndo.run();
					markDirty(false);
					return true;
				}
				if (layout.rescueBtn().contains(mx, my) && this.onResetTerrain != null) {
					this.onResetTerrain.run();
					markDirty(false);
					return true;
				}
			}
		}

		// 7. Interactive plot gestures (Left & Right drag supported cleanly)
		if (layout.plot().contains(mx, my)) {
			TerrainPreviewRenderer.ViewMode mode = this.renderer.viewMode();
			if (mode == TerrainPreviewRenderer.ViewMode.PERSPECTIVE_3D) {
				if (event.isRightMouse() || (event.isLeftMouse() && event.hasShiftDown())) {
					this.dragAction = DragAction.PAN;
					this.dragMoved = false;
					return true;
				}
				if (event.isLeftMouse()) {
					this.dragAction = DragAction.ORBIT_3D;
					this.dragMoved = false;
					return true;
				}
			} else if (mode == TerrainPreviewRenderer.ViewMode.ISOMETRIC_3D) {
				if (event.isRightMouse()) {
					this.dragAction = DragAction.ROTATE_ISO;
					this.dragMoved = false;
					return true;
				}
				if (event.isLeftMouse()) {
					this.dragAction = DragAction.PAN;
					this.dragMoved = false;
					return true;
				}
			} else if (event.isLeftMouse() || event.isRightMouse()) {
				this.dragAction = DragAction.PAN;
				this.dragMoved = false;
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (!this.active || !this.visible) {
			return false;
		}
		EditBox activeBox = activeInputBox();
		if (activeBox != null) {
			return activeBox.mouseDragged(event, dx, dy);
		}
		if (this.dragAction == DragAction.NONE) {
			return false;
		}
		if (Math.abs(dx) > 1.0e-4 || Math.abs(dy) > 1.0e-4) {
			switch (this.dragAction) {
				case ORBIT_3D -> this.renderer.orbitBy(-dx * 0.55, dy * 0.45);
				case ROTATE_ISO -> this.renderer.rotateIsometricBy(-dx * 0.55);
				case PAN -> {
					this.renderer.panByPixels(dx, dy);
					syncCoordBoxesFromRenderer(false);
				}
				default -> {
				}
			}
			this.dragMoved = true;
			markDirty(true);
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.dragAction != DragAction.NONE) {
			boolean hadDrag = this.dragMoved;
			this.dragAction = DragAction.NONE;
			this.dragMoved = false;
			if (hadDrag) {
				syncCoordBoxesFromRenderer(false);
				markDirty(false);
			}
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (!isMouseOver(mouseX, mouseY)) {
			return false;
		}
		Layout layout = computeLayout();
		Rect plot = layout.plot();
		if (!plot.contains(mouseX, mouseY)) {
			return false;
		}
		double normX = plot.w() > 0 ? (mouseX - plot.x()) / plot.w() : 0.5;
		double normY = plot.h() > 0 ? (mouseY - plot.y()) / plot.h() : 0.5;
		double factor = scrollY > 0.0 ? 0.84 : 1.19;
		this.renderer.zoomAt(normX, normY, factor, plot.w(), plot.h());
		syncCoordBoxesFromRenderer(false);
		markDirty(false);
		return true;
	}

	@Override
	public boolean capturesInput() {
		EditBox activeBox = activeInputBox();
		return activeBox != null && activeBox.capturesInput();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!this.active || !this.visible) {
			return false;
		}
		if (this.seedBox.isFocused()) {
			if (event.isEscape()) {
				unfocusAllInputs();
				return true;
			}
			return this.seedBox.keyPressed(event);
		}
		int coordIdx = focusedCoordIndex();
		if (coordIdx >= 0) {
			if (event.isCycleFocus()) {
				int step = event.hasShiftDown() ? 2 : 1;
				int nextIdx = (coordIdx + step) % 3;
				for (int j = 0; j < 3; j++) {
					this.coordBoxes[j].setFocused(j == nextIdx);
				}
				commitCoordinateInputsIfValid();
				this.coordBoxes[nextIdx].moveCursorToEnd(false);
				return true;
			}
			if (event.isConfirmation()) {
				commitCoordinateInputsIfValid();
				if (!this.coordInvalid[coordIdx]) {
					this.coordBoxes[coordIdx].setFocused(false);
					super.setFocused(false);
				}
				return true;
			}
			if (event.isEscape()) {
				unfocusAllInputs();
				return true;
			}
			return this.coordBoxes[coordIdx].keyPressed(event);
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (!this.active || !this.visible) {
			return false;
		}
		EditBox activeBox = activeInputBox();
		if (activeBox != null) {
			return activeBox.charTyped(event);
		}
		return super.charTyped(event);
	}

	@Override
	public boolean preeditUpdated(PreeditEvent event) {
		if (!this.active || !this.visible) {
			return false;
		}
		EditBox activeBox = activeInputBox();
		if (activeBox != null) {
			return activeBox.preeditUpdated(event);
		}
		return super.preeditUpdated(event);
	}

	@Override
	public void setFocused(boolean focused) {
		super.setFocused(focused);
		if (!focused) {
			commitCoordinateInputsIfValid();
			this.seedBox.setFocused(false);
			for (EditBox box : this.coordBoxes) {
				box.setFocused(false);
			}
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
	}
}
