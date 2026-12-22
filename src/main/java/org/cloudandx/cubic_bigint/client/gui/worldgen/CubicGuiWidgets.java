package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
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
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.worldgen.config.BlockStateStringCodec;
import org.cloudandx.cubic_bigint.worldgen.config.CustomCubicSettings;
import org.cloudandx.cubic_bigint.worldgen.config.ProbabilityCurve;
import org.cloudandx.cubic_bigint.worldgen.config.SettingsValidation;

/**
 * Reusable minimalist dark-glass widgets and smooth-scrolling layout helpers for Cubic WorldGen screens.
 * Every widget supports in-place repositioning via {@link AbstractWidget#setY(int)} so scrolling
 * preserves input focus and in-progress text without rebuilding the screen.
 */
public final class CubicGuiWidgets {
	private CubicGuiWidgets() {
	}

	/**
	 * Draws a 1px Bresenham line segment between {@code (x0, y0)} and {@code (x1, y1)}.
	 */
	public static void drawLine(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
		int dx = Math.abs(x1 - x0);
		int dy = Math.abs(y1 - y0);
		int sx = x0 < x1 ? 1 : -1;
		int sy = y0 < y1 ? 1 : -1;
		int err = dx - dy;
		int x = x0;
		int y = y0;
		int guard = dx + dy + 4;
		while (guard-- > 0) {
			g.fill(x, y, x + 1, y + 1, color);
			if (x == x1 && y == y1) {
				break;
			}
			int e2 = err * 2;
			if (e2 > -dy) {
				err -= dy;
				x += sx;
			}
			if (e2 < dx) {
				err += dx;
				y += sy;
			}
		}
	}

	/**
	 * Renders a 16x16 block icon inside a dark slate slot at {@code (x, y)}.
	 */
	public static void renderBlockStateIcon(GuiGraphicsExtractor g, BlockState state, int x, int y) {
		renderBlockStateIcon(g, state, x, y, false);
	}

	/**
	 * Renders a 16x16 block icon inside a dark-glass slot with optional hover highlight.
	 */
	public static void renderBlockStateIcon(GuiGraphicsExtractor g, BlockState state, int x, int y, boolean hovered) {
		int bg = hovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_INPUT;
		int border = hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE;
		CubicStudioTheme.drawRoundedRect(g, x - 2, y - 2, 20, 20, bg, border);
		if (hovered) {
			g.fill(x - 1, y - 1, x + 17, y + 17, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x16));
		}
		Item item = state.getBlock().asItem();
		if (item != Items.AIR) {
			g.item(new ItemStack(item), x, y);
			return;
		}
		int swatch = state.is(Blocks.WATER) ? 0xFF2F6EE6
			: (state.is(Blocks.LAVA) ? 0xFFEA580C
			: (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) ? 0xFFF59E0B : 0xFF475569));
		g.fill(x + 1, y + 1, x + 15, y + 15, swatch);
		g.horizontalLine(x + 1, x + 14, y + 1, 0x26FFFFFF);
	}

	private static void playClickSound(AbstractWidget widget) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.getSoundManager() != null) {
			widget.playDownSound(mc.getSoundManager());
		}
	}

	private static String formatCompactNumber(double v) {
		if (!Double.isFinite(v)) {
			return Double.toString(v);
		}
		double abs = Math.abs(v);
		if (abs < 1.0e-9) {
			return "0";
		}
		if (Math.abs(v - Math.rint(v)) < 1.0e-6 && abs < 1.0e9) {
			return Long.toString(Math.round(v));
		}
		if (abs >= 1000.0) {
			return trimTrailingZeros(String.format(Locale.ROOT, "%.1f", v));
		}
		if (abs >= 10.0) {
			return trimTrailingZeros(String.format(Locale.ROOT, "%.2f", v));
		}
		return trimTrailingZeros(String.format(Locale.ROOT, "%.3f", v));
	}

	private static String formatEditableNumber(double v, boolean intMode) {
		if (intMode) {
			return Long.toString(Math.round(v));
		}
		if (!Double.isFinite(v)) {
			return "0";
		}
		if (Math.abs(v - Math.rint(v)) < 1.0e-9 && Math.abs(v) < 1.0e12) {
			return Long.toString(Math.round(v));
		}
		return trimTrailingZeros(String.format(Locale.ROOT, "%.6f", v));
	}

	private static String trimTrailingZeros(String formatted) {
		int dot = formatted.indexOf('.');
		if (dot < 0) {
			return formatted;
		}
		int end = formatted.length();
		while (end > dot + 1 && formatted.charAt(end - 1) == '0') {
			end--;
		}
		if (end == dot + 1) {
			end = dot;
		}
		String result = formatted.substring(0, end);
		return "-0".equals(result) ? "0" : result;
	}

	private static Component validationErrorComponent(SettingsValidation.ValidationResult<?> result) {
		if (result == null || result.valid() || result.errorKey() == null) {
			return null;
		}
		return CubicStudioTheme.tr(result.errorKey(), result.errorArgs());
	}

	private static void drawResetPill(GuiGraphicsExtractor g, Font font, int x, int y, int size, boolean hovered) {
		int bg = hovered ? CubicStudioTheme.BG_CONTROL_HOVER : 0;
		int border = hovered ? CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_MODIFIED, 0x88) : 0;
		int fg = hovered ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.TEXT_MUTED;
		if ((bg >>> 24) != 0 || (border >>> 24) != 0) {
			CubicStudioTheme.drawRoundedRect(g, x, y, size, size, bg, border);
		}
		String glyph = CubicStudioTheme.RESET_GLYPH;
		int gw = font.width(glyph);
		g.text(font, glyph, x + (size - gw) / 2, y + (size - 8) / 2, fg, false);
	}

	// ---- StudioButton ----

	/**
	 * Styled Studio button supporting semantic variants, active tab indicators, badges, and tooltips.
	 */
	public static final class StudioButton extends AbstractWidget {
		public enum Variant {
			PRIMARY,
			SECONDARY,
			GHOST,
			DANGER,
			WARNING,
			TAB
		}

		private final Font font;
		private Variant variant;
		private final Runnable onPress;
		private boolean selected;
		private boolean verticalTab;
		private boolean centered = true;
		private int badgeCount;
		private int badgeBgOverride;
		private int badgeFgOverride;
		private Component tooltipText;

		public StudioButton(int x, int y, int width, int height, Font font, Component label, Runnable onPress) {
			this(x, y, width, height, font, label, Variant.SECONDARY, onPress);
		}

		public StudioButton(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			Variant variant,
			Runnable onPress
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.font = font;
			this.variant = variant == null ? Variant.SECONDARY : variant;
			this.onPress = onPress;
		}

		public StudioButton selected(boolean selected) {
			this.selected = selected;
			return this;
		}

		public boolean isSelected() {
			return this.selected;
		}

		public StudioButton verticalTab(boolean vertical) {
			this.verticalTab = vertical;
			return this;
		}

		public StudioButton centered(boolean centered) {
			this.centered = centered;
			return this;
		}

		public StudioButton variant(Variant variant) {
			this.variant = variant == null ? Variant.SECONDARY : variant;
			return this;
		}

		public Variant variant() {
			return this.variant;
		}

		public StudioButton badgeCount(int count) {
			this.badgeCount = Math.max(0, count);
			return this;
		}

		public int badgeCount() {
			return this.badgeCount;
		}

		public StudioButton badgeColors(int bgColor, int fgColor) {
			this.badgeBgOverride = bgColor;
			this.badgeFgOverride = fgColor;
			return this;
		}

		public StudioButton tooltip(Component tooltip) {
			this.tooltipText = tooltip;
			return this;
		}

		public StudioButton active(boolean active) {
			this.active = active;
			return this;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			boolean hovered = this.isHovered && this.active;

			if (this.isHovered) {
				g.requestCursor(this.active ? CursorTypes.POINTING_HAND : CursorTypes.NOT_ALLOWED);
			}

			int fill = 0;
			int border = 0;
			int textColor = CubicStudioTheme.TEXT_PRIMARY;
			boolean textShadow = false;

			if (!this.active) {
				fill = this.variant == Variant.GHOST || this.variant == Variant.TAB ? 0 : CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL, 0x77);
				border = this.variant == Variant.GHOST || this.variant == Variant.TAB ? 0 : CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_SUBTLE, 0x99);
				textColor = CubicStudioTheme.TEXT_MUTED;
			} else {
				switch (this.variant) {
					case PRIMARY -> {
						fill = hovered ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY;
						border = hovered ? 0xCCFFFFFF : CubicStudioTheme.ACCENT_PRIMARY_DIM;
						textColor = CubicStudioTheme.TEXT_ON_PRIMARY;
					}
					case SECONDARY -> {
						if (this.selected) {
							fill = hovered ? 0xFF2D3C52 : CubicStudioTheme.BG_CONTROL_ACTIVE;
							border = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xAA);
							textColor = CubicStudioTheme.TEXT_PRIMARY;
						} else {
							fill = hovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL;
							border = hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE;
							textColor = CubicStudioTheme.TEXT_PRIMARY;
						}
					}
					case GHOST -> {
						if (this.selected) {
							fill = CubicStudioTheme.ACCENT_PRIMARY_FILL;
							border = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x66);
							textColor = CubicStudioTheme.ACCENT_PRIMARY_HOVER;
						} else if (hovered) {
							fill = CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL_HOVER, 0xCC);
							border = 0;
							textColor = CubicStudioTheme.TEXT_PRIMARY;
						} else {
							fill = 0;
							border = 0;
							textColor = CubicStudioTheme.TEXT_SECONDARY;
						}
					}
					case DANGER -> {
						fill = hovered ? 0x3DEF4444 : 0x1FEF4444;
						border = hovered ? CubicStudioTheme.ACCENT_ERROR : 0x55EF4444;
						textColor = hovered ? 0xFFFFFFFF : 0xFFFCA5A5;
					}
					case WARNING -> {
						fill = hovered ? 0x3DF59E0B : 0x1FF59E0B;
						border = hovered ? CubicStudioTheme.ACCENT_MODIFIED : 0x55F59E0B;
						textColor = hovered ? 0xFFFFFFFF : 0xFFFDE68A;
					}
					case TAB -> {
						if (this.selected) {
							fill = hovered ? CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL_HOVER, 0xCC) : CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL, 0xB8);
							border = 0;
							textColor = CubicStudioTheme.TEXT_PRIMARY;
						} else if (hovered) {
							fill = CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL, 0x77);
							border = 0;
							textColor = CubicStudioTheme.TEXT_PRIMARY;
						} else {
							fill = 0;
							border = 0;
							textColor = CubicStudioTheme.TEXT_SECONDARY;
						}
					}
				}
			}

			if (this.variant == Variant.TAB) {
				if ((fill >>> 24) != 0) {
					CubicStudioTheme.drawRoundedRect(g, x, y, w, h, fill, 0);
				}
				if (this.selected) {
					if (this.verticalTab) {
						g.fill(x, y + 3, x + 2, y + h - 3, CubicStudioTheme.ACCENT_PRIMARY);
					} else {
						int inset = w > 18 ? 4 : 1;
						g.fill(x + inset, y + h - 2, x + w - inset, y + h, CubicStudioTheme.ACCENT_PRIMARY);
					}
				}
			} else {
				CubicStudioTheme.drawRoundedRect(g, x, y, w, h, fill, border);
				if (this.active && this.variant == Variant.PRIMARY && w > 4 && h > 3) {
					g.horizontalLine(x + 2, x + w - 3, y + 1, 0x28FFFFFF);
				}
			}

			if (isFocused() && this.active) {
				CubicStudioTheme.drawRoundedRect(g, x, y, w, h, 0, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xCC));
			}

			// Optional count badge on right edge
			int badgeReserve = 0;
			String badgeStr = null;
			int badgeW = 0;
			if (this.badgeCount > 0) {
				badgeStr = this.badgeCount > 99 ? "99+" : Integer.toString(this.badgeCount);
				badgeW = this.font.width(badgeStr) + 6;
				badgeReserve = badgeW + 5;
			}

			int basePad = w < 44 ? 4 : 8;
			int leftPad = this.variant == Variant.TAB && this.verticalTab ? 10 : basePad;
			int rightPad = basePad + badgeReserve;
			int availW = Math.max(8, w - leftPad - rightPad);
			String fullLabel = getMessage().getString();
			String shown = CubicStudioTheme.ellipsis(this.font, fullLabel, availW);
			boolean truncated = !shown.equals(fullLabel);
			int textW = this.font.width(shown);
			int textY = y + (h - 8) / 2;
			int textX;
			if (this.centered && badgeReserve == 0) {
				textX = x + (w - textW) / 2;
			} else if (this.centered) {
				textX = x + leftPad + Math.max(0, (availW - textW) / 2);
			} else {
				textX = x + leftPad;
			}
			g.text(this.font, shown, textX, textY, textColor, textShadow);

			if (badgeStr != null && w > badgeW + 10) {
				int bx = x + w - badgeW - 4;
				int by = y + (h - 11) / 2;
				int bg = this.badgeBgOverride != 0
					? this.badgeBgOverride
					: (this.variant == Variant.TAB ? CubicStudioTheme.ACCENT_MODIFIED_FILL : CubicStudioTheme.ACCENT_PRIMARY_FILL);
				int fg = this.badgeFgOverride != 0
					? this.badgeFgOverride
					: (this.variant == Variant.TAB ? CubicStudioTheme.ACCENT_MODIFIED : CubicStudioTheme.ACCENT_PRIMARY_HOVER);
				if (this.variant == Variant.PRIMARY) {
					bg = 0x330B111A;
					fg = CubicStudioTheme.TEXT_ON_PRIMARY;
				}
				CubicStudioTheme.drawRoundedRect(g, bx, by, badgeW, 11, bg, 0);
				g.text(this.font, badgeStr, bx + 3, by + 2, fg, false);
			}

			if (this.isHovered) {
				if (this.tooltipText != null) {
					g.setTooltipForNextFrame(this.font, this.tooltipText, g.mouseX(), g.mouseY());
				} else if (truncated) {
					g.setTooltipForNextFrame(this.font, getMessage(), g.mouseX(), g.mouseY());
				}
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (this.onPress != null) {
				this.onPress.run();
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playClickSound(this);
				if (this.onPress != null) {
					this.onPress.run();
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

	// ---- StudioToggle ----

	/**
	 * Modern pill toggle switch with ellipsis-safe label, amber modified indicator, and per-field reset.
	 */
	public static final class StudioToggle extends AbstractWidget {
		private static final int TRACK_W = 26;
		private static final int TRACK_H = 13;
		private static final int RESET_SIZE = 14;

		private final Font font;
		private final boolean defaultValue;
		private final BooleanSupplier getter;
		private final Consumer<Boolean> setter;
		private Runnable onCommit;
		private Component tooltipText;

		public StudioToggle(
			int x,
			int y,
			int width,
			Font font,
			Component label,
			boolean defaultValue,
			BooleanSupplier getter,
			Consumer<Boolean> setter
		) {
			this(x, y, width, 20, font, label, defaultValue, getter, setter);
		}

		public StudioToggle(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			boolean defaultValue,
			BooleanSupplier getter,
			Consumer<Boolean> setter
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.font = font;
			this.defaultValue = defaultValue;
			this.getter = getter;
			this.setter = setter;
		}

		public StudioToggle onCommit(Runnable onCommit) {
			this.onCommit = onCommit;
			return this;
		}

		public StudioToggle tooltip(Component tooltip) {
			this.tooltipText = tooltip;
			return this;
		}

		public boolean currentValue() {
			return this.getter.getAsBoolean();
		}

		public boolean defaultValue() {
			return this.defaultValue;
		}

		public boolean isModified() {
			return this.getter.getAsBoolean() != this.defaultValue;
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 2;
		}

		private int resetY() {
			return getY() + (getHeight() - RESET_SIZE) / 2;
		}

		private boolean isInResetZone(double mx, double my) {
			if (!isModified()) {
				return false;
			}
			int rx = resetX();
			int ry = resetY();
			return mx >= rx && mx < rx + RESET_SIZE && my >= ry && my < ry + RESET_SIZE;
		}

		private void applyValue(boolean next) {
			boolean prev = this.getter.getAsBoolean();
			this.setter.accept(next);
			if (prev != next && this.onCommit != null) {
				this.onCommit.run();
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			boolean checked = this.getter.getAsBoolean();
			boolean modified = checked != this.defaultValue;
			int mx = g.mouseX();
			int my = g.mouseY();
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			if (this.isHovered) {
				g.requestCursor(this.active ? CursorTypes.POINTING_HAND : CursorTypes.NOT_ALLOWED);
				CubicStudioTheme.drawRoundedRect(g, x, y, w, h, CubicStudioTheme.withAlpha(CubicStudioTheme.BG_CONTROL, 0x80), 0);
			}
			if (isFocused()) {
				CubicStudioTheme.drawRoundedRect(g, x, y, w, h, 0, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0xCC));
			}

			// Slim 26x13 pill switch track
			int trackX = x + 4;
			int trackY = y + (h - TRACK_H) / 2;
			int trackFill = checked
				? (this.isHovered && !resetHovered ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY)
				: (this.isHovered && !resetHovered ? CubicStudioTheme.BG_CONTROL : CubicStudioTheme.BG_INPUT);
			int trackBorder = checked ? CubicStudioTheme.ACCENT_PRIMARY_DIM : CubicStudioTheme.BORDER_ACTIVE;
			CubicStudioTheme.drawRoundedRect(g, trackX, trackY, TRACK_W, TRACK_H, trackFill, trackBorder);

			// Crisp centered sliding knob (9x9 inside 26x13 track)
			int knobSize = TRACK_H - 4;
			int knobX = checked ? (trackX + TRACK_W - knobSize - 2) : (trackX + 2);
			int knobY = trackY + 2;
			int knobColor = checked ? 0xFFF9FAFB : (this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
			CubicStudioTheme.drawRoundedRect(g, knobX, knobY, knobSize, knobSize, knobColor, 0);

			// Modified dot + compact reset button on right
			int rightReserve = 6;
			if (modified) {
				int rx = resetX();
				int ry = resetY();
				drawResetPill(g, this.font, rx, ry, RESET_SIZE, resetHovered);
				int dotX = rx - 6;
				int dotY = y + (h - 3) / 2;
				g.fill(dotX, dotY, dotX + 3, dotY + 3, CubicStudioTheme.ACCENT_MODIFIED);
				rightReserve = RESET_SIZE + 13;
			}

			// Label with generous spacing and ellipsis truncation
			int labelX = trackX + TRACK_W + 8;
			int availW = Math.max(8, x + w - rightReserve - labelX);
			String fullLabel = getMessage().getString();
			String shown = CubicStudioTheme.ellipsis(this.font, fullLabel, availW);
			boolean truncated = !shown.equals(fullLabel);
			int labelColor = !this.active ? CubicStudioTheme.TEXT_MUTED
				: (checked || this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
			g.text(this.font, shown, labelX, y + (h - 8) / 2, labelColor, false);

			if (this.isHovered) {
				if (resetHovered) {
					g.setTooltipForNextFrame(this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (this.tooltipText != null) {
					g.setTooltipForNextFrame(this.font, this.tooltipText, mx, my);
				} else if (truncated) {
					g.setTooltipForNextFrame(this.font, getMessage(), mx, my);
				}
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !isMouseOver(event.x(), event.y())) {
				return false;
			}
			if (event.isRightMouse() && isModified()) {
				playClickSound(this);
				applyValue(this.defaultValue);
				return true;
			}
			return super.mouseClicked(event, doubleClick);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (isInResetZone(event.x(), event.y())) {
				applyValue(this.defaultValue);
			} else {
				applyValue(!this.getter.getAsBoolean());
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playClickSound(this);
				applyValue(!this.getter.getAsBoolean());
				return true;
			}
			return false;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	// ---- StudioSlider ----

	/**
	 * Modern Studio slider supporting linear/exponential double and integer modes, default tick mark,
	 * modified dot + per-field reset, single-commit Undo callbacks, and inline exact numeric editing.
	 */
	public static final class StudioSlider extends AbstractWidget {
		private static final int RESET_SIZE = 14;
		private static final double DOUBLE_EPSILON = 1.0e-5;

		private final Font font;
		private final boolean intMode;
		private final boolean exponential;
		private final double min;
		private final double max;
		private double inputMin;
		private double inputMax;
		private final double defaultValue;
		private DoubleFunction<String> valueFormatter;
		private final DoubleConsumer onChanged;
		private Runnable onCommit;
		private Component tooltipText;

		private double exactValue;
		private boolean dragging;
		private double dragStartValue;
		private boolean dragDirty;
		private long lastClickMs;
		private double lastClickX;
		private double preClickValue;

		// Inline direct numeric input state
		private boolean inlineEditing;
		private EditBox inlineBox;
		private boolean inlineInvalid;
		private Component inlineError;
		private double parsedInlineValue;
		private boolean suppressInlineResponder;

		private StudioSlider(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			boolean intMode,
			double min,
			double max,
			double current,
			double defaultValue,
			boolean exponential,
			DoubleFunction<String> valueFormatter,
			DoubleConsumer onChanged,
			Runnable onCommit
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.font = font;
			this.intMode = intMode;
			this.min = min;
			this.max = Math.max(min, max);
			this.inputMin = this.min;
			this.inputMax = this.max;
			this.defaultValue = intMode ? Math.rint(defaultValue) : defaultValue;
			this.exponential = exponential && !intMode && this.min > 0.0 && this.max > this.min;
			this.valueFormatter = valueFormatter != null
				? valueFormatter
				: (intMode ? v -> Long.toString(Math.round(v)) : CubicGuiWidgets::formatCompactNumber);
			this.onChanged = onChanged;
			this.onCommit = onCommit;
			this.exactValue = intMode ? Math.rint(current) : current;
		}

		public static StudioSlider forDouble(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			double min,
			double max,
			double current,
			double defaultValue,
			boolean exponential,
			DoubleFunction<String> valueFormatter,
			DoubleConsumer onChanged,
			Runnable onCommit
		) {
			return new StudioSlider(
				x, y, width, height, font, label, false,
				min, max, current, defaultValue, exponential,
				valueFormatter, onChanged, onCommit
			);
		}

		public static StudioSlider forDouble(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			double min,
			double max,
			double current,
			double defaultValue,
			boolean exponential,
			DoubleFunction<String> valueFormatter,
			DoubleConsumer onChanged
		) {
			return forDouble(x, y, width, height, font, label, min, max, current, defaultValue, exponential, valueFormatter, onChanged, null);
		}

		public static StudioSlider forInt(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			int min,
			int max,
			int current,
			int defaultValue,
			IntConsumer onChanged,
			Runnable onCommit
		) {
			return new StudioSlider(
				x, y, width, height, font, label, true,
				min, max, current, defaultValue, false,
				v -> Integer.toString((int) Math.round(v)),
				onChanged == null ? null : v -> onChanged.accept((int) Math.round(v)),
				onCommit
			);
		}

		public static StudioSlider forInt(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			int min,
			int max,
			int current,
			int defaultValue,
			IntConsumer onChanged
		) {
			return forInt(x, y, width, height, font, label, min, max, current, defaultValue, onChanged, null);
		}

		public static StudioSlider forInt(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			int min,
			int max,
			int current,
			int defaultValue,
			IntFunction<String> valueFormatter,
			IntConsumer onChanged,
			Runnable onCommit
		) {
			return new StudioSlider(
				x, y, width, height, font, label, true,
				min, max, current, defaultValue, false,
				valueFormatter == null ? v -> Integer.toString((int) Math.round(v)) : v -> valueFormatter.apply((int) Math.round(v)),
				onChanged == null ? null : v -> onChanged.accept((int) Math.round(v)),
				onCommit
			);
		}

		public StudioSlider tooltip(Component tooltip) {
			this.tooltipText = tooltip;
			return this;
		}

		public StudioSlider onCommit(Runnable onCommit) {
			this.onCommit = onCommit;
			return this;
		}

		public StudioSlider valueFormatter(DoubleFunction<String> formatter) {
			if (formatter != null) {
				this.valueFormatter = formatter;
			}
			return this;
		}

		/**
		 * Sets custom validation bounds for direct typed numeric input (defaults to the slider drag range).
		 */
		public StudioSlider inputBounds(double inputMin, double inputMax) {
			this.inputMin = inputMin;
			this.inputMax = Math.max(inputMin, inputMax);
			return this;
		}

		public double doubleValue() {
			return this.exactValue;
		}

		public int intValue() {
			return (int) Math.round(this.exactValue);
		}

		public double defaultValue() {
			return this.defaultValue;
		}

		public boolean isModified() {
			if (this.intMode) {
				return Math.round(this.exactValue) != Math.round(this.defaultValue);
			}
			double tol = DOUBLE_EPSILON * Math.max(1.0, Math.abs(this.max - this.min));
			return Math.abs(this.exactValue - this.defaultValue) > tol;
		}

		public boolean isInlineEditing() {
			return this.inlineEditing;
		}

		public boolean isInlineInvalid() {
			return this.inlineEditing && this.inlineInvalid;
		}

		/**
		 * Updates the slider value without firing {@code onChanged} or {@code onCommit} (for Undo/Redo/Reset sync).
		 */
		public void setValueSilently(double value) {
			this.exactValue = this.intMode ? Math.rint(value) : value;
			this.dragging = false;
			this.dragDirty = false;
			if (this.inlineEditing) {
				endInlineEdit();
			}
		}

		public void setValueSilently(int value) {
			setValueSilently((double) value);
		}

		/**
		 * Cancels inline numeric editing and restores the preserved last valid value.
		 */
		public void cancelInlineEdit() {
			if (this.inlineEditing) {
				endInlineEdit();
			}
		}

		private double toNormalized(double v) {
			double clamped = Math.max(this.min, Math.min(this.max, v));
			if (this.exponential) {
				return (Math.log(clamped) - Math.log(this.min)) / (Math.log(this.max) - Math.log(this.min));
			}
			return this.max <= this.min ? 0.0 : (clamped - this.min) / (this.max - this.min);
		}

		private double fromNormalized(double t) {
			double ct = Math.max(0.0, Math.min(1.0, t));
			if (this.exponential) {
				return Math.exp(Math.log(this.min) + ct * (Math.log(this.max) - Math.log(this.min)));
			}
			double v = this.min + ct * (this.max - this.min);
			return this.intMode ? Math.rint(v) : v;
		}

		private boolean isCompactHeight() {
			return getHeight() < 22;
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 4;
		}

		private int resetY() {
			return isCompactHeight() ? getY() + (getHeight() - RESET_SIZE) / 2 : getY() + 2;
		}

		private int trackLeft() {
			return getX() + 8;
		}

		private int trackRight() {
			return getX() + getWidth() - 8;
		}

		private int valuePillRight() {
			return isModified() ? resetX() - 3 : getX() + getWidth() - 6;
		}

		private int valuePillWidth(String formatted) {
			return Math.min(Math.max(30, this.font.width(formatted) + 10), Math.max(38, getWidth() / 2));
		}

		private int valuePillX(String formatted) {
			return valuePillRight() - valuePillWidth(formatted);
		}

		private int valuePillY() {
			return isCompactHeight() ? getY() + 2 : getY() + 2;
		}

		private int valuePillHeight() {
			return isCompactHeight() ? 11 : 12;
		}

		private boolean isInResetZone(double mx, double my) {
			if (!isModified()) {
				return false;
			}
			int rx = resetX();
			int ry = resetY();
			return mx >= rx && mx < rx + RESET_SIZE && my >= ry && my < ry + RESET_SIZE;
		}

		private boolean isInValuePill(double mx, double my) {
			String formatted = this.valueFormatter.apply(this.exactValue);
			int px = valuePillX(formatted);
			int py = valuePillY();
			int pw = valuePillWidth(formatted);
			int ph = valuePillHeight();
			return mx >= px && mx < px + pw && my >= py && my < py + ph;
		}

		private int inlineBoxOuterX() {
			int right = isModified() ? resetX() - 3 : getX() + getWidth() - 3;
			if (getWidth() < 148) {
				return getX() + 3;
			}
			int boxW = Math.max(66, Math.min(110, (right - getX()) / 2));
			return right - boxW;
		}

		private int inlineBoxOuterRight() {
			return isModified() ? resetX() - 3 : getX() + getWidth() - 3;
		}

		private void syncInlineBoxBounds() {
			if (this.inlineBox == null) {
				return;
			}
			int ox = inlineBoxOuterX();
			int ow = Math.max(24, inlineBoxOuterRight() - ox);
			int oy = getY() + 2;
			int oh = Math.max(12, getHeight() - 4);
			this.inlineBox.setRectangle(ow - 8, 10, ox + 4, oy + (oh - 8) / 2);
		}

		private void beginInlineEdit() {
			this.dragging = false;
			this.inlineEditing = true;
			this.inlineInvalid = false;
			this.inlineError = null;
			this.parsedInlineValue = this.exactValue;
			if (this.inlineBox == null) {
				this.inlineBox = new EditBox(this.font, 0, 0, 60, 10, getMessage());
				this.inlineBox.setBordered(false);
				this.inlineBox.setMaxLength(32);
				this.inlineBox.setResponder(this::onInlineTextChanged);
			}
			syncInlineBoxBounds();
			this.suppressInlineResponder = true;
			try {
				this.inlineBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
				this.inlineBox.setValue(formatEditableNumber(this.exactValue, this.intMode));
				this.inlineBox.moveCursorToEnd(false);
				this.inlineBox.setHighlightPos(0);
			} finally {
				this.suppressInlineResponder = false;
			}
			super.setFocused(true);
			this.inlineBox.setFocused(true);
		}

		private void endInlineEdit() {
			this.inlineEditing = false;
			this.inlineInvalid = false;
			this.inlineError = null;
			if (this.inlineBox != null) {
				this.inlineBox.setFocused(false);
			}
		}

		private void commitInlineEdit() {
			if (!this.inlineEditing || this.inlineInvalid) {
				return;
			}
			double prev = this.exactValue;
			this.exactValue = this.intMode ? Math.rint(this.parsedInlineValue) : this.parsedInlineValue;
			endInlineEdit();
			if (this.onChanged != null) {
				this.onChanged.accept(this.exactValue);
			}
			if (hasValueChanged(prev, this.exactValue) && this.onCommit != null) {
				this.onCommit.run();
			}
		}

		private void commitOrCancelInlineEdit() {
			if (!this.inlineEditing) {
				return;
			}
			if (!this.inlineInvalid) {
				commitInlineEdit();
			} else {
				endInlineEdit();
			}
		}

		private void onInlineTextChanged(String text) {
			if (this.suppressInlineResponder) {
				return;
			}
			if (this.intMode) {
				long lo = Math.round(this.inputMin);
				long hi = Math.round(this.inputMax);
				SettingsValidation.ValidationResult<Long> result = SettingsValidation.parseLong(text, lo, hi);
				if (!result.valid() || result.value() == null) {
					markInlineInvalid(validationErrorComponent(result));
					return;
				}
				this.inlineInvalid = false;
				this.inlineError = null;
				this.parsedInlineValue = result.value();
				if (this.inlineBox != null) {
					this.inlineBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
				}
			} else {
				SettingsValidation.ValidationResult<Double> result = SettingsValidation.parseDouble(
					text,
					this.inputMin,
					this.inputMax,
					this.exponential
				);
				if (!result.valid() || result.value() == null) {
					markInlineInvalid(validationErrorComponent(result));
					return;
				}
				this.inlineInvalid = false;
				this.inlineError = null;
				this.parsedInlineValue = result.value();
				if (this.inlineBox != null) {
					this.inlineBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
				}
			}
		}

		private void markInlineInvalid(Component error) {
			this.inlineInvalid = true;
			this.inlineError = error;
			if (this.inlineBox != null) {
				this.inlineBox.setTextColor(0xFFFCA5A5);
			}
		}

		private boolean hasValueChanged(double a, double b) {
			if (this.intMode) {
				return Math.round(a) != Math.round(b);
			}
			return Math.abs(a - b) > 1.0e-9;
		}

		private void resetToDefault() {
			if (this.inlineEditing) {
				endInlineEdit();
			}
			double prev = this.exactValue;
			this.exactValue = this.defaultValue;
			if (this.onChanged != null) {
				this.onChanged.accept(this.exactValue);
			}
			if (hasValueChanged(prev, this.exactValue) && this.onCommit != null) {
				this.onCommit.run();
			}
		}

		private void updateFromMouseX(double mouseX) {
			int left = trackLeft();
			int right = trackRight();
			double norm = (mouseX - left) / Math.max(1.0, (double) (right - left));
			double next = fromNormalized(norm);
			if (hasValueChanged(this.exactValue, next)) {
				this.exactValue = next;
				this.dragDirty = true;
				if (this.onChanged != null) {
					this.onChanged.accept(this.exactValue);
				}
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			int mx = g.mouseX();
			int my = g.mouseY();
			boolean modified = isModified();
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			int bg = this.dragging || this.isHovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL;
			int border = this.inlineEditing
				? (this.inlineInvalid ? CubicStudioTheme.ACCENT_ERROR : CubicStudioTheme.ACCENT_PRIMARY)
				: (this.dragging || isFocused() ? CubicStudioTheme.ACCENT_PRIMARY
				: (this.isHovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE));
			CubicStudioTheme.drawRoundedRect(g, x, y, w, h, bg, border);

			if (this.inlineEditing) {
				renderInlineEdit(g, x, y, w, h, mx, my, modified, resetHovered);
				return;
			}

			String formatted = this.valueFormatter.apply(this.exactValue);
			int pillW = valuePillWidth(formatted);
			int pillX = valuePillRight() - pillW;
			int pillY = valuePillY();
			int pillH = valuePillHeight();
			boolean pillHovered = this.isHovered && !resetHovered && mx >= pillX && mx < pillX + pillW && my >= pillY && my < pillY + pillH;

			if (this.isHovered) {
				if (!this.active) {
					g.requestCursor(CursorTypes.NOT_ALLOWED);
				} else if (pillHovered) {
					g.requestCursor(CursorTypes.IBEAM);
				} else if (resetHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				} else {
					g.requestCursor(CursorTypes.RESIZE_EW);
				}
			}

			// Optional modified indicator dot + label on left
			int textX = x + 8;
			int textY = isCompactHeight() ? y + 3 : y + 4;
			if (modified) {
				g.fill(textX, textY + 2, textX + 3, textY + 5, CubicStudioTheme.ACCENT_MODIFIED);
				textX += 6;
			}
			int labelAvailW = Math.max(8, pillX - textX - 6);
			String fullLabel = getMessage().getString();
			String shownLabel = CubicStudioTheme.ellipsis(this.font, fullLabel, labelAvailW);
			boolean labelTruncated = !shownLabel.equals(fullLabel);
			int labelColor = !this.active ? CubicStudioTheme.TEXT_MUTED
				: (this.dragging || this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
			g.text(this.font, shownLabel, textX, textY, labelColor, false);

			// Tabular value pill on right (click to edit exact number)
			int pillBg = pillHovered ? CubicStudioTheme.BG_HEADER : CubicStudioTheme.BG_INPUT;
			int pillBorder = pillHovered ? CubicStudioTheme.ACCENT_PRIMARY : CubicStudioTheme.BORDER_SUBTLE;
			CubicStudioTheme.drawRoundedRect(g, pillX, pillY, pillW, pillH, pillBg, pillBorder);
			String shownVal = CubicStudioTheme.ellipsis(this.font, formatted, pillW - 6);
			int valW = this.font.width(shownVal);
			g.text(
				this.font,
				shownVal,
				pillX + Math.max(3, (pillW - valW) / 2),
				pillY + (pillH - 8) / 2,
				this.active ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_MUTED,
				false
			);

			// Compact reset button when modified
			if (modified) {
				drawResetPill(g, this.font, resetX(), resetY(), RESET_SIZE, resetHovered);
			}

			// Sleek 3px track, subtle default tick, soft-accent fill, and crisp centered thumb
			int tLeft = trackLeft();
			int tRight = trackRight();
			int tSpan = Math.max(1, tRight - tLeft);
			boolean compact = isCompactHeight();
			int trackH = 3;
			int trackY = compact ? (y + h - 4) : (h >= 24 ? y + h - 6 : y + h - 5);

			g.fill(tLeft, trackY, tRight, trackY + trackH, CubicStudioTheme.BG_INPUT);
			g.horizontalLine(tLeft, tRight - 1, trackY, 0xFF0C0E12);

			// Default value tick mark
			double defNorm = toNormalized(this.defaultValue);
			int defX = tLeft + (int) Math.round(defNorm * tSpan);
			g.verticalLine(defX, trackY - 1, trackY + trackH, CubicStudioTheme.BORDER_ACTIVE);

			// Filled soft-accent progress bar
			double norm = toNormalized(this.exactValue);
			int handleX = tLeft + (int) Math.round(norm * tSpan);
			if (handleX > tLeft) {
				int barColor = this.dragging || this.isHovered ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY;
				g.fill(tLeft, trackY, handleX, trackY + trackH, barColor);
			}

			// Crisp vertically centered thumb
			int thumbW = 5;
			int thumbH = compact ? 5 : 7;
			int thumbX = Math.max(tLeft - 1, Math.min(tRight - thumbW + 1, handleX - thumbW / 2));
			int thumbY = trackY + 1 - thumbH / 2;
			int thumbRim = this.dragging ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY_DIM;
			CubicStudioTheme.drawRoundedRect(g, thumbX, thumbY, thumbW, thumbH, 0xFFF9FAFB, thumbRim);

			// Contextual tooltip
			if (this.isHovered && !this.dragging) {
				if (resetHovered) {
					g.setTooltipForNextFrame(this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (this.tooltipText != null) {
					g.setTooltipForNextFrame(this.font, this.tooltipText, mx, my);
				} else if (labelTruncated) {
					g.setTooltipForNextFrame(this.font, Component.literal(fullLabel + ": " + formatted), mx, my);
				}
			}
		}

		private void renderInlineEdit(
			GuiGraphicsExtractor g,
			int x,
			int y,
			int w,
			int h,
			int mx,
			int my,
			boolean modified,
			boolean resetHovered
		) {
			syncInlineBoxBounds();
			int ox = inlineBoxOuterX();
			int or = inlineBoxOuterRight();
			int ow = Math.max(24, or - ox);
			int oy = y + 2;
			int oh = Math.max(12, h - 4);

			if (w >= 148) {
				int textX = x + 8;
				if (modified) {
					g.fill(textX, y + (h - 3) / 2, textX + 3, y + (h + 3) / 2, CubicStudioTheme.ACCENT_MODIFIED);
					textX += 6;
				}
				int avail = Math.max(8, ox - textX - 6);
				String shown = CubicStudioTheme.ellipsis(this.font, getMessage().getString(), avail);
				g.text(this.font, shown, textX, y + (h - 8) / 2, CubicStudioTheme.TEXT_PRIMARY, false);
			}

			int boxBorder = this.inlineInvalid ? CubicStudioTheme.ACCENT_ERROR : CubicStudioTheme.ACCENT_PRIMARY;
			CubicStudioTheme.drawRoundedRect(g, ox, oy, ow, oh, CubicStudioTheme.BG_INPUT, boxBorder);
			if (this.inlineInvalid) {
				g.fill(ox + 1, oy + 1, ox + ow - 1, oy + oh - 1, CubicStudioTheme.ACCENT_ERROR_FILL);
			}
			if (this.inlineBox != null) {
				this.inlineBox.extractRenderState(g);
			}
			if (modified) {
				drawResetPill(g, this.font, resetX(), resetY(), RESET_SIZE, resetHovered);
			}

			if (this.isHovered) {
				if (!this.active) {
					g.requestCursor(CursorTypes.NOT_ALLOWED);
				} else if (resetHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				} else if (mx >= ox && mx < or && my >= oy && my < oy + oh) {
					g.requestCursor(CursorTypes.IBEAM);
				}

				if (resetHovered) {
					g.setTooltipForNextFrame(this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (this.inlineInvalid && this.inlineError != null) {
					g.setTooltipForNextFrame(this.font, this.inlineError, mx, my);
				}
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible) {
				return false;
			}
			double mx = event.x();
			double my = event.y();
			if (!isMouseOver(mx, my)) {
				if (this.inlineEditing) {
					commitOrCancelInlineEdit();
				}
				return false;
			}
			if (event.isRightMouse()) {
				if (isModified() || this.inlineEditing) {
					playClickSound(this);
					resetToDefault();
					return true;
				}
				return false;
			}
			if (!event.isLeftMouse()) {
				return false;
			}

			if (isInResetZone(mx, my)) {
				playClickSound(this);
				resetToDefault();
				return true;
			}

			if (this.inlineEditing) {
				int ox = inlineBoxOuterX();
				int or = inlineBoxOuterRight();
				if (mx >= ox && mx < or && this.inlineBox != null) {
					double clampedX = Math.max(this.inlineBox.getX(), Math.min(this.inlineBox.getRight() - 1, mx));
					double clampedY = Math.max(this.inlineBox.getY(), Math.min(this.inlineBox.getBottom() - 1, my));
					this.inlineBox.setFocused(true);
					this.inlineBox.onClick(new MouseButtonEvent(clampedX, clampedY, event.buttonInfo()), doubleClick);
					return true;
				}
				commitOrCancelInlineEdit();
				return true;
			}

			if (isInValuePill(mx, my)) {
				playClickSound(this);
				beginInlineEdit();
				return true;
			}

			long now = System.currentTimeMillis();
			boolean isQuickDouble = doubleClick || (now - this.lastClickMs <= 350L && Math.abs(mx - this.lastClickX) <= 4.0);
			if (isQuickDouble) {
				if (Math.abs(mx - this.lastClickX) <= 4.0 && hasValueChanged(this.exactValue, this.preClickValue)) {
					this.exactValue = this.preClickValue;
					if (this.onChanged != null) {
						this.onChanged.accept(this.exactValue);
					}
				}
				this.lastClickMs = 0L;
				playClickSound(this);
				beginInlineEdit();
				return true;
			}

			this.lastClickMs = now;
			this.lastClickX = mx;
			this.preClickValue = this.exactValue;

			playClickSound(this);
			this.dragging = true;
			this.dragStartValue = this.exactValue;
			this.dragDirty = false;
			updateFromMouseX(mx);
			return true;
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			if (this.inlineEditing && this.inlineBox != null) {
				this.inlineBox.mouseDragged(event, dx, dy);
				return;
			}
			if (this.dragging) {
				updateFromMouseX(event.x());
			}
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			if (this.dragging) {
				this.dragging = false;
				if (this.dragDirty && hasValueChanged(this.dragStartValue, this.exactValue) && this.onCommit != null) {
					this.onCommit.run();
				}
				this.dragDirty = false;
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (!this.active || !isFocused()) {
				return false;
			}
			if (this.inlineEditing) {
				if (event.isConfirmation()) {
					if (!this.inlineInvalid) {
						playClickSound(this);
						commitInlineEdit();
					}
					return true;
				}
				if (event.isEscape()) {
					cancelInlineEdit();
					return true;
				}
				return this.inlineBox != null && this.inlineBox.keyPressed(event);
			}
			if (event.isConfirmation()) {
				playClickSound(this);
				beginInlineEdit();
				return true;
			}
			if (event.isLeft() || event.isRight()) {
				int dir = event.isRight() ? 1 : -1;
				double prev = this.exactValue;
				double next;
				if (this.intMode) {
					int step = event.hasShiftDown() ? Math.max(1, (int) Math.round((this.max - this.min) * 0.1)) : 1;
					next = Math.max(this.min, Math.min(this.max, Math.rint(this.exactValue + dir * step)));
				} else {
					double delta = event.hasShiftDown() ? 0.1 : (event.hasAltDown() ? 0.002 : 0.01);
					next = fromNormalized(toNormalized(this.exactValue) + dir * delta);
				}
				if (hasValueChanged(prev, next)) {
					this.exactValue = next;
					if (this.onChanged != null) {
						this.onChanged.accept(this.exactValue);
					}
					if (this.onCommit != null) {
						this.onCommit.run();
					}
				}
				return true;
			}
			return false;
		}

		@Override
		public boolean charTyped(CharacterEvent event) {
			if (this.inlineEditing && this.inlineBox != null) {
				return this.inlineBox.charTyped(event);
			}
			return false;
		}

		@Override
		public boolean preeditUpdated(PreeditEvent event) {
			if (this.inlineEditing && this.inlineBox != null) {
				return this.inlineBox.preeditUpdated(event);
			}
			return false;
		}

		@Override
		public boolean capturesInput() {
			return this.inlineEditing && this.inlineBox != null && this.inlineBox.capturesInput();
		}

		@Override
		public void setFocused(boolean focused) {
			super.setFocused(focused);
			if (!focused && this.inlineEditing) {
				commitOrCancelInlineEdit();
			}
		}

		@Override
		public void setX(int x) {
			super.setX(x);
			syncInlineBoxBounds();
		}

		@Override
		public void setY(int y) {
			super.setY(y);
			syncInlineBoxBounds();
		}

		@Override
		public void setWidth(int width) {
			super.setWidth(width);
			syncInlineBoxBounds();
		}

		@Override
		public void setHeight(int height) {
			super.setHeight(height);
			syncInlineBoxBounds();
		}

		@Override
		public void setSize(int width, int height) {
			super.setSize(width, height);
			syncInlineBoxBounds();
		}

		@Override
		public void setRectangle(int width, int height, int x, int y) {
			super.setRectangle(width, height, x, y);
			syncInlineBoxBounds();
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	// ---- StudioNumberField ----

	/**
	 * Labeled or standalone numeric field with non-destructive validation, red error border/tooltip,
	 * amber modified indicator, and per-field reset. Preserves last valid value on invalid input.
	 */
	public static final class StudioNumberField extends AbstractWidget {
		private static final int RESET_SIZE = 14;

		private final Font font;
		private final boolean longMode;
		private final boolean strictlyPositive;
		private final double minDouble;
		private final double maxDouble;
		private final double defaultDouble;
		private final long minLong;
		private final long maxLong;
		private final long defaultLong;
		private final DoubleConsumer onDoubleChanged;
		private final LongConsumer onLongChanged;
		private Runnable onCommit;
		private Component tooltipText;

		private final EditBox innerBox;
		private int customInputWidth = -1;
		private boolean showResetButton = true;
		private boolean suppressResponder;

		private double lastValidDouble;
		private double committedDouble;
		private long lastValidLong;
		private long committedLong;
		private boolean invalid;
		private Component validationError;
		private Component externalError;

		private StudioNumberField(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			boolean longMode,
			double initialDouble,
			double defaultDouble,
			double minDouble,
			double maxDouble,
			boolean strictlyPositive,
			long initialLong,
			long defaultLong,
			long minLong,
			long maxLong,
			DoubleConsumer onDoubleChanged,
			LongConsumer onLongChanged,
			Runnable onCommit
		) {
			super(x, y, width, height, label == null ? Component.empty() : label);
			this.font = font;
			this.longMode = longMode;
			this.strictlyPositive = strictlyPositive;
			this.minDouble = minDouble;
			this.maxDouble = maxDouble;
			this.defaultDouble = defaultDouble;
			this.minLong = minLong;
			this.maxLong = maxLong;
			this.defaultLong = defaultLong;
			this.onDoubleChanged = onDoubleChanged;
			this.onLongChanged = onLongChanged;
			this.onCommit = onCommit;

			this.lastValidDouble = initialDouble;
			this.committedDouble = initialDouble;
			this.lastValidLong = initialLong;
			this.committedLong = initialLong;

			this.innerBox = new EditBox(font, x, y, Math.max(24, width), 10, getMessage());
			this.innerBox.setBordered(false);
			this.innerBox.setMaxLength(32);
			this.innerBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
			this.innerBox.setResponder(this::onTextChanged);

			this.suppressResponder = true;
			try {
				this.innerBox.setValue(longMode ? Long.toString(initialLong) : formatEditableNumber(initialDouble, false));
			} finally {
				this.suppressResponder = false;
			}
			syncInnerBoxBounds();
		}

		public static StudioNumberField forDouble(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			double initialValue,
			double defaultValue,
			double min,
			double max,
			boolean strictlyPositive,
			DoubleConsumer onValidChange,
			Runnable onCommit
		) {
			return new StudioNumberField(
				x, y, width, height, font, label, false,
				initialValue, defaultValue, min, max, strictlyPositive,
				0L, 0L, Long.MIN_VALUE, Long.MAX_VALUE,
				onValidChange, null, onCommit
			);
		}

		public static StudioNumberField forDouble(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			double initialValue,
			double defaultValue,
			double min,
			double max,
			boolean strictlyPositive,
			DoubleConsumer onValidChange
		) {
			return forDouble(x, y, width, height, font, label, initialValue, defaultValue, min, max, strictlyPositive, onValidChange, null);
		}

		public static StudioNumberField forLong(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			long initialValue,
			long defaultValue,
			long min,
			long max,
			LongConsumer onValidChange,
			Runnable onCommit
		) {
			return new StudioNumberField(
				x, y, width, height, font, label, true,
				initialValue, defaultValue, min, max, false,
				initialValue, defaultValue, min, max,
				null, onValidChange, onCommit
			);
		}

		public static StudioNumberField forLong(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component label,
			long initialValue,
			long defaultValue,
			long min,
			long max,
			LongConsumer onValidChange
		) {
			return forLong(x, y, width, height, font, label, initialValue, defaultValue, min, max, onValidChange, null);
		}

		public StudioNumberField inputWidth(int px) {
			this.customInputWidth = Math.max(28, px);
			syncInnerBoxBounds();
			return this;
		}

		public StudioNumberField showResetButton(boolean show) {
			this.showResetButton = show;
			syncInnerBoxBounds();
			return this;
		}

		public StudioNumberField tooltip(Component tooltip) {
			this.tooltipText = tooltip;
			return this;
		}

		public StudioNumberField onCommit(Runnable onCommit) {
			this.onCommit = onCommit;
			return this;
		}

		public StudioNumberField hint(Component hint) {
			this.innerBox.setHint(hint);
			return this;
		}

		public boolean isInvalid() {
			return this.invalid || this.externalError != null;
		}

		public Component errorMessage() {
			return this.invalid ? this.validationError : this.externalError;
		}

		/**
		 * Attaches or clears a cross-field validation error (for example, inverted From Y &gt; To Y range).
		 */
		public void setExternalError(Component error) {
			this.externalError = error;
			updateInnerTextColor();
		}

		public double doubleValue() {
			return this.longMode ? (double) this.lastValidLong : this.lastValidDouble;
		}

		public long longValue() {
			return this.longMode ? this.lastValidLong : Math.round(this.lastValidDouble);
		}

		public String rawText() {
			return this.innerBox.getValue();
		}

		public boolean isModified() {
			if (this.longMode) {
				return this.lastValidLong != this.defaultLong;
			}
			double tol = 1.0e-5 * Math.max(1.0, Math.abs(this.defaultDouble));
			return Math.abs(this.lastValidDouble - this.defaultDouble) > tol;
		}

		public void setNumericValueSilently(double value) {
			if (this.longMode) {
				setLongValueSilently(Math.round(value));
				return;
			}
			this.lastValidDouble = value;
			this.committedDouble = value;
			this.invalid = false;
			this.validationError = null;
			this.suppressResponder = true;
			try {
				this.innerBox.setValue(formatEditableNumber(value, false));
			} finally {
				this.suppressResponder = false;
			}
			updateInnerTextColor();
			syncInnerBoxBounds();
		}

		public void setLongValueSilently(long value) {
			this.lastValidLong = value;
			this.committedLong = value;
			this.lastValidDouble = value;
			this.committedDouble = value;
			this.invalid = false;
			this.validationError = null;
			this.suppressResponder = true;
			try {
				this.innerBox.setValue(Long.toString(value));
			} finally {
				this.suppressResponder = false;
			}
			updateInnerTextColor();
			syncInnerBoxBounds();
		}

		/**
		 * Restores the visible text to the preserved last valid numeric value and clears any parse error.
		 */
		public void restoreLastValid() {
			if (this.longMode) {
				setLongValueSilently(this.lastValidLong);
			} else {
				setNumericValueSilently(this.lastValidDouble);
			}
		}

		private boolean hasLabel() {
			return !getMessage().getString().isEmpty();
		}

		private boolean showsResetControl() {
			return this.showResetButton && (isModified() || this.invalid);
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 1;
		}

		private int resetY() {
			return getY() + (getHeight() - RESET_SIZE) / 2;
		}

		private int boxX() {
			if (!hasLabel()) {
				return getX();
			}
			return boxRight() - computeBoxWidth();
		}

		private int boxRight() {
			return showsResetControl() ? resetX() - 3 : getX() + getWidth();
		}

		private int computeBoxWidth() {
			int maxW = Math.max(28, boxRight() - getX());
			if (!hasLabel()) {
				return maxW;
			}
			if (this.customInputWidth > 0) {
				return Math.min(this.customInputWidth, Math.max(36, maxW - 24));
			}
			int preferred = Math.max(66, Math.min(104, getWidth() * 2 / 5));
			return Math.min(preferred, Math.max(36, maxW - 28));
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
			if (this.innerBox == null) {
				return;
			}
			int bx = boxX();
			int bw = Math.max(20, boxRight() - bx);
			int by = getY();
			int bh = getHeight();
			this.innerBox.setRectangle(Math.max(12, bw - 8), 10, bx + 4, by + (bh - 8) / 2);
		}

		private void updateInnerTextColor() {
			this.innerBox.setTextColor(isInvalid() ? 0xFFFCA5A5 : CubicStudioTheme.TEXT_PRIMARY);
		}

		private void onTextChanged(String text) {
			if (this.suppressResponder) {
				return;
			}
			if (this.longMode) {
				SettingsValidation.ValidationResult<Long> result = SettingsValidation.parseLong(
					text,
					this.minLong,
					this.maxLong
				);
				if (!result.valid() || result.value() == null) {
					this.invalid = true;
					this.validationError = validationErrorComponent(result);
					updateInnerTextColor();
					syncInnerBoxBounds();
					return;
				}
				long parsed = result.value();
				this.invalid = false;
				this.validationError = null;
				this.lastValidLong = parsed;
				this.lastValidDouble = parsed;
				updateInnerTextColor();
				syncInnerBoxBounds();
				if (this.onLongChanged != null) {
					this.onLongChanged.accept(parsed);
				}
			} else {
				SettingsValidation.ValidationResult<Double> result = SettingsValidation.parseDouble(
					text,
					this.minDouble,
					this.maxDouble,
					this.strictlyPositive
				);
				if (!result.valid() || result.value() == null) {
					this.invalid = true;
					this.validationError = validationErrorComponent(result);
					updateInnerTextColor();
					syncInnerBoxBounds();
					return;
				}
				double parsed = result.value();
				this.invalid = false;
				this.validationError = null;
				this.lastValidDouble = parsed;
				updateInnerTextColor();
				syncInnerBoxBounds();
				if (this.onDoubleChanged != null) {
					this.onDoubleChanged.accept(parsed);
				}
			}
		}

		private void commitIfChanged() {
			if (this.invalid || this.onCommit == null) {
				return;
			}
			if (this.longMode) {
				if (this.lastValidLong != this.committedLong) {
					this.committedLong = this.lastValidLong;
					this.onCommit.run();
				}
			} else if (Math.abs(this.lastValidDouble - this.committedDouble) > 1.0e-9) {
				this.committedDouble = this.lastValidDouble;
				this.onCommit.run();
			}
		}

		private void resetToDefault() {
			boolean changed;
			if (this.longMode) {
				changed = this.lastValidLong != this.defaultLong || this.invalid;
				this.lastValidLong = this.defaultLong;
				this.committedLong = this.defaultLong;
				this.lastValidDouble = this.defaultLong;
				this.invalid = false;
				this.validationError = null;
				this.suppressResponder = true;
				try {
					this.innerBox.setValue(Long.toString(this.defaultLong));
				} finally {
					this.suppressResponder = false;
				}
				updateInnerTextColor();
				syncInnerBoxBounds();
				if (this.onLongChanged != null) {
					this.onLongChanged.accept(this.defaultLong);
				}
			} else {
				changed = Math.abs(this.lastValidDouble - this.defaultDouble) > 1.0e-9 || this.invalid;
				this.lastValidDouble = this.defaultDouble;
				this.committedDouble = this.defaultDouble;
				this.invalid = false;
				this.validationError = null;
				this.suppressResponder = true;
				try {
					this.innerBox.setValue(formatEditableNumber(this.defaultDouble, false));
				} finally {
					this.suppressResponder = false;
				}
				updateInnerTextColor();
				syncInnerBoxBounds();
				if (this.onDoubleChanged != null) {
					this.onDoubleChanged.accept(this.defaultDouble);
				}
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
			boolean err = isInvalid();
			boolean modified = isModified();
			boolean showReset = showsResetControl();
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			int bx = boxX();
			int br = boxRight();
			int bw = Math.max(20, br - bx);
			boolean boxHovered = this.isHovered && mx >= bx && mx < br;

			if (this.isHovered) {
				if (!this.active) {
					g.requestCursor(CursorTypes.NOT_ALLOWED);
				} else if (resetHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				} else if (boxHovered) {
					g.requestCursor(CursorTypes.IBEAM);
				}
			}

			// Optional label on left with modified/error dot
			boolean labelTruncated = false;
			String fullLabel = getMessage().getString();
			if (!fullLabel.isEmpty()) {
				int lx = x + 4;
				if (err || modified) {
					int dotColor = err ? CubicStudioTheme.ACCENT_ERROR : CubicStudioTheme.ACCENT_MODIFIED;
					g.fill(lx, y + (h - 3) / 2, lx + 3, y + (h + 3) / 2, dotColor);
					lx += 6;
				}
				int avail = Math.max(8, bx - lx - 8);
				String shown = CubicStudioTheme.ellipsis(this.font, fullLabel, avail);
				labelTruncated = !shown.equals(fullLabel);
				int labelColor = !this.active ? CubicStudioTheme.TEXT_MUTED
					: (isFocused() || this.isHovered ? CubicStudioTheme.TEXT_PRIMARY : CubicStudioTheme.TEXT_SECONDARY);
				g.text(this.font, shown, lx, y + (h - 8) / 2, labelColor, false);
			}

			// Dark inset numeric input box
			int border = err ? CubicStudioTheme.ACCENT_ERROR
				: (isFocused() ? CubicStudioTheme.ACCENT_PRIMARY
				: (boxHovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE));
			CubicStudioTheme.drawRoundedRect(g, bx, y, bw, h, CubicStudioTheme.BG_INPUT, border);
			if (err) {
				g.fill(bx + 1, y + 1, bx + bw - 1, y + h - 1, CubicStudioTheme.ACCENT_ERROR_FILL);
			}
			this.innerBox.active = this.active;
			this.innerBox.extractRenderState(g);

			// Compact reset button on right
			if (showReset) {
				drawResetPill(g, this.font, resetX(), resetY(), RESET_SIZE, resetHovered);
			}

			// Hover tooltips
			if (this.isHovered) {
				Component errMsg = errorMessage();
				if (resetHovered) {
					g.setTooltipForNextFrame(this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else if (errMsg != null) {
					g.setTooltipForNextFrame(this.font, errMsg, mx, my);
				} else if (this.tooltipText != null) {
					g.setTooltipForNextFrame(this.font, this.tooltipText, mx, my);
				} else if (labelTruncated) {
					g.setTooltipForNextFrame(this.font, getMessage(), mx, my);
				}
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !isMouseOver(event.x(), event.y())) {
				return false;
			}
			if (event.isRightMouse() && (isModified() || this.invalid)) {
				playClickSound(this);
				resetToDefault();
				return true;
			}
			if (!event.isLeftMouse()) {
				return false;
			}
			if (isInResetZone(event.x(), event.y())) {
				playClickSound(this);
				resetToDefault();
				return true;
			}
			syncInnerBoxBounds();
			super.setFocused(true);
			this.innerBox.setFocused(true);
			if (event.x() >= boxX() && event.x() < boxRight()) {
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

	// ---- HeightRangeSlider ----

	/**
	 * Upgraded Studio dual-handle range slider for ore height factors (-Infinity% to +Infinity%).
	 */
	public static final class HeightRangeSlider extends AbstractWidget {
		private static final float FINITE_MIN = -2.0F;
		private static final float FINITE_MAX = 2.0F;
		private static final int RESET_SIZE = 14;

		private final Font font;
		private final CustomCubicSettings settings;
		private final BiFloatConsumer onChanged;
		private final Runnable onCommit;
		private final float defaultMinFactor;
		private final float defaultMaxFactor;
		private float minFactor;
		private float maxFactor;
		private int draggingHandle; // 0 = none, 1 = left, 2 = right
		private float dragStartMin;
		private float dragStartMax;
		private boolean dragDirty;

		@FunctionalInterface
		public interface BiFloatConsumer {
			void accept(float minFactor, float maxFactor);
		}

		public HeightRangeSlider(
			int x,
			int y,
			int width,
			int height,
			Font font,
			CustomCubicSettings settings,
			float minFactor,
			float maxFactor,
			BiFloatConsumer onChanged
		) {
			this(x, y, width, height, font, settings, minFactor, maxFactor, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, onChanged, null);
		}

		public HeightRangeSlider(
			int x,
			int y,
			int width,
			int height,
			Font font,
			CustomCubicSettings settings,
			float minFactor,
			float maxFactor,
			float defaultMinFactor,
			float defaultMaxFactor,
			BiFloatConsumer onChanged,
			Runnable onCommit
		) {
			super(x, y, width, height, Component.empty());
			this.font = font;
			this.settings = settings;
			this.minFactor = minFactor;
			this.maxFactor = maxFactor;
			this.defaultMinFactor = defaultMinFactor;
			this.defaultMaxFactor = defaultMaxFactor;
			this.onChanged = onChanged;
			this.onCommit = onCommit;
		}

		public float minFactor() {
			return this.minFactor;
		}

		public float maxFactor() {
			return this.maxFactor;
		}

		public boolean isModified() {
			return !factorsEqual(this.minFactor, this.defaultMinFactor) || !factorsEqual(this.maxFactor, this.defaultMaxFactor);
		}

		public void setRangeSilently(float minFactor, float maxFactor) {
			this.minFactor = minFactor;
			this.maxFactor = maxFactor;
			this.draggingHandle = 0;
		}

		private static boolean factorsEqual(float a, float b) {
			if (Float.isInfinite(a) || Float.isInfinite(b)) {
				return a == b;
			}
			return Math.abs(a - b) < 1.0e-4F;
		}

		private boolean isCompactHeight() {
			return getHeight() < 22;
		}

		private int resetX() {
			return getX() + getWidth() - RESET_SIZE - 3;
		}

		private int resetY() {
			return isCompactHeight() ? getY() + (getHeight() - RESET_SIZE) / 2 : getY() + 2;
		}

		private boolean isInResetZone(double mx, double my) {
			if (!isModified()) {
				return false;
			}
			int rx = resetX();
			int ry = resetY();
			return mx >= rx && mx < rx + RESET_SIZE && my >= ry && my < ry + RESET_SIZE;
		}

		private int trackLeft() {
			return getX() + 8;
		}

		private int trackRight() {
			return getX() + getWidth() - (isModified() && isCompactHeight() ? RESET_SIZE + 10 : 8);
		}

		private void resetToDefault() {
			boolean changed = isModified();
			this.minFactor = this.defaultMinFactor;
			this.maxFactor = this.defaultMaxFactor;
			if (this.onChanged != null) {
				this.onChanged.accept(this.minFactor, this.maxFactor);
			}
			if (changed && this.onCommit != null) {
				this.onCommit.run();
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			int mx = g.mouseX();
			int my = g.mouseY();
			boolean modified = isModified();
			boolean resetHovered = this.isHovered && isInResetZone(mx, my);

			if (this.isHovered) {
				g.requestCursor(resetHovered ? CursorTypes.POINTING_HAND : CursorTypes.RESIZE_EW);
			}

			int bg = this.draggingHandle != 0 || this.isHovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_CONTROL;
			int border = this.draggingHandle != 0 || isFocused()
				? CubicStudioTheme.ACCENT_PRIMARY
				: (this.isHovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
			CubicStudioTheme.drawRoundedRect(g, x, y, w, h, bg, border);

			int tLeft = trackLeft();
			int tRight = trackRight();
			int tSpan = Math.max(1, tRight - tLeft);
			boolean compact = isCompactHeight();
			int trackH = 3;
			int trackY = compact ? (y + h - 4) : (h >= 24 ? y + h - 6 : y + h - 5);

			// Inset 3px track
			g.fill(tLeft, trackY, tRight, trackY + trackH, CubicStudioTheme.BG_INPUT);
			g.horizontalLine(tLeft, tRight - 1, trackY, 0xFF0C0E12);

			// Default markers
			int defLx = tLeft + (int) Math.round(factorToNorm(this.defaultMinFactor) * tSpan);
			int defRx = tLeft + (int) Math.round(factorToNorm(this.defaultMaxFactor) * tSpan);
			g.verticalLine(defLx, trackY - 1, trackY + trackH, CubicStudioTheme.BORDER_ACTIVE);
			g.verticalLine(defRx, trackY - 1, trackY + trackH, CubicStudioTheme.BORDER_ACTIVE);

			// Selected range fill + centered handles
			int lx = tLeft + (int) Math.round(factorToNorm(this.minFactor) * tSpan);
			int rx = tLeft + (int) Math.round(factorToNorm(this.maxFactor) * tSpan);
			if (rx < lx) {
				int tmp = lx;
				lx = rx;
				rx = tmp;
			}
			if (rx > lx) {
				int rangeColor = this.draggingHandle != 0 || this.isHovered
					? CubicStudioTheme.ACCENT_PRIMARY_HOVER
					: CubicStudioTheme.ACCENT_PRIMARY;
				g.fill(lx, trackY, rx, trackY + trackH, rangeColor);
			}

			drawHandle(g, lx, trackY, compact, this.draggingHandle == 1);
			drawHandle(g, rx, trackY, compact, this.draggingHandle == 2);

			// Compact non-overflowing label above track
			int labelX = x + 8;
			int labelY = compact ? y + 2 : y + 3;
			if (modified) {
				g.fill(labelX, labelY + 2, labelX + 3, labelY + 5, CubicStudioTheme.ACCENT_MODIFIED);
				labelX += 6;
			}
			int labelRight = modified ? resetX() - 4 : x + w - 8;
			int availW = Math.max(12, labelRight - labelX);
			String label = formatCompactLabel(availW);
			g.text(this.font, label, labelX, labelY, CubicStudioTheme.TEXT_PRIMARY, false);

			if (modified) {
				drawResetPill(g, this.font, resetX(), resetY(), RESET_SIZE, resetHovered);
			}

			if (this.isHovered && this.draggingHandle == 0) {
				if (resetHovered) {
					g.setTooltipForNextFrame(this.font, CubicStudioTheme.tr("action.reset_field"), mx, my);
				} else {
					g.setComponentTooltipForNextFrame(this.font, buildFullTooltip(), mx, my);
				}
			}
		}

		private void drawHandle(GuiGraphicsExtractor g, int cx, int trackY, boolean compact, boolean active) {
			int thumbW = 5;
			int thumbH = compact ? 5 : 7;
			int x0 = cx - thumbW / 2;
			int y0 = trackY + 1 - thumbH / 2;
			int rim = active ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY_DIM;
			CubicStudioTheme.drawRoundedRect(g, x0, y0, thumbW, thumbH, 0xFFF9FAFB, rim);
		}

		private String formatCompactLabel(int maxWidth) {
			String minBlk = formatBlockValue(this.settings.heightFactorToBlocks(this.minFactor), true);
			String maxBlk = formatBlockValue(this.settings.heightFactorToBlocks(this.maxFactor), true);
			String minPct = formatPercentValue(this.minFactor, true);
			String maxPct = formatPercentValue(this.maxFactor, true);

			String full = "Y " + minBlk + " .. " + maxBlk + " (" + minPct + " .. " + maxPct + ")";
			if (this.font.width(full) <= maxWidth) {
				return full;
			}
			String medium = "Y " + minBlk + " .. " + maxBlk;
			if (this.font.width(medium) <= maxWidth) {
				return medium;
			}
			return CubicStudioTheme.ellipsis(this.font, medium, maxWidth);
		}

		private List<Component> buildFullTooltip() {
			List<Component> lines = new ArrayList<>(3);
			String minPct = formatPercentValue(this.minFactor, false);
			String maxPct = formatPercentValue(this.maxFactor, false);
			String minBlk = formatBlockValue(this.settings.heightFactorToBlocks(this.minFactor), false);
			String maxBlk = formatBlockValue(this.settings.heightFactorToBlocks(this.maxFactor), false);
			lines.add(Component.literal("Height Factor: " + minPct + " to " + maxPct).withColor(CubicStudioTheme.TEXT_PRIMARY));
			lines.add(Component.literal("Blocks Y: " + minBlk + " to " + maxBlk).withColor(CubicStudioTheme.ACCENT_PRIMARY_HOVER));
			if (isModified()) {
				lines.add(CubicStudioTheme.tr("action.reset_field").withColor(CubicStudioTheme.TEXT_SECONDARY));
			}
			return lines;
		}

		private static String formatPercentValue(float factor, boolean compact) {
			if (Float.isInfinite(factor)) {
				return factor < 0.0F ? "-\u221E%" : "+\u221E%";
			}
			return String.format(Locale.ROOT, compact ? "%.0f%%" : "%.2f%%", factor * 100.0F);
		}

		private static String formatBlockValue(double blocks, boolean compact) {
			if (Double.isInfinite(blocks)) {
				return blocks < 0.0 ? "-\u221E" : "+\u221E";
			}
			return String.format(Locale.ROOT, compact ? "%.0f" : "%.1f", blocks);
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !isMouseOver(event.x(), event.y())) {
				return false;
			}
			if (event.isRightMouse() && isModified()) {
				playClickSound(this);
				resetToDefault();
				return true;
			}
			return super.mouseClicked(event, doubleClick);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (isInResetZone(event.x(), event.y())) {
				resetToDefault();
				return;
			}
			double norm = normFromMouse(event.x());
			double leftNorm = factorToNorm(this.minFactor);
			double rightNorm = factorToNorm(this.maxFactor);
			this.draggingHandle = Math.abs(norm - leftNorm) <= Math.abs(norm - rightNorm) ? 1 : 2;
			this.dragStartMin = this.minFactor;
			this.dragStartMax = this.maxFactor;
			this.dragDirty = false;
			updateHandle(norm);
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			if (this.draggingHandle != 0) {
				updateHandle(normFromMouse(event.x()));
			}
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			if (this.draggingHandle != 0) {
				this.draggingHandle = 0;
				boolean changed = !factorsEqual(this.dragStartMin, this.minFactor) || !factorsEqual(this.dragStartMax, this.maxFactor);
				if (this.dragDirty && changed && this.onCommit != null) {
					this.onCommit.run();
				}
				this.dragDirty = false;
			}
		}

		private double normFromMouse(double mouseX) {
			int left = trackLeft();
			int right = trackRight();
			return Math.max(0.0, Math.min(1.0, (mouseX - left) / Math.max(1.0, (double) (right - left))));
		}

		private void updateHandle(double norm) {
			float f = normToFactor(norm);
			float prevMin = this.minFactor;
			float prevMax = this.maxFactor;
			if (this.draggingHandle == 1) {
				this.minFactor = f;
				if (!Float.isInfinite(this.maxFactor) && !Float.isInfinite(this.minFactor) && this.minFactor > this.maxFactor) {
					this.maxFactor = this.minFactor;
				}
			} else if (this.draggingHandle == 2) {
				this.maxFactor = f;
				if (!Float.isInfinite(this.minFactor) && !Float.isInfinite(this.maxFactor) && this.maxFactor < this.minFactor) {
					this.minFactor = this.maxFactor;
				}
			}
			if (!factorsEqual(prevMin, this.minFactor) || !factorsEqual(prevMax, this.maxFactor)) {
				this.dragDirty = true;
				if (this.onChanged != null) {
					this.onChanged.accept(this.minFactor, this.maxFactor);
				}
			}
		}

		private static double factorToNorm(float factor) {
			if (Float.isInfinite(factor)) {
				return factor < 0.0F ? 0.0 : 1.0;
			}
			double t = (Math.max(FINITE_MIN, Math.min(FINITE_MAX, factor)) - FINITE_MIN) / (FINITE_MAX - FINITE_MIN);
			return 0.03 + t * 0.94;
		}

		private static float normToFactor(double norm) {
			if (norm <= 0.025) {
				return Float.NEGATIVE_INFINITY;
			}
			if (norm >= 0.975) {
				return Float.POSITIVE_INFINITY;
			}
			double t = (norm - 0.03) / 0.94;
			return (float) (FINITE_MIN + Math.max(0.0, Math.min(1.0, t)) * (FINITE_MAX - FINITE_MIN));
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	// ---- BlockIconButton ----

	/**
	 * Dark Studio card slot button displaying a BlockState icon with hover cyan border and rich tooltip.
	 */
	public static final class BlockIconButton extends AbstractWidget {
		private final Font font;
		private BlockState state;
		private final Runnable onPress;

		public BlockIconButton(int x, int y, Font font, BlockState state, Runnable onPress) {
			this(x, y, 22, font, state, onPress);
		}

		public BlockIconButton(int x, int y, int size, Font font, BlockState state, Runnable onPress) {
			super(x, y, Math.max(20, size), Math.max(20, size), Component.literal(BlockStateStringCodec.formatId(state)));
			this.font = font;
			this.state = state;
			this.onPress = onPress;
		}

		public BlockState blockState() {
			return this.state;
		}

		public void setBlockState(BlockState state) {
			if (state != null) {
				this.state = state;
				setMessage(Component.literal(BlockStateStringCodec.formatId(state)));
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			boolean hovered = this.isHovered && this.active;

			if (this.isHovered) {
				g.requestCursor(this.active ? CursorTypes.POINTING_HAND : CursorTypes.NOT_ALLOWED);
			}

			int bg = hovered ? CubicStudioTheme.BG_CONTROL_HOVER : CubicStudioTheme.BG_INPUT;
			int border = isFocused() ? CubicStudioTheme.ACCENT_PRIMARY
				: (hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
			CubicStudioTheme.drawRoundedRect(g, x, y, w, h, bg, border);
			if (hovered) {
				g.fill(x + 1, y + 1, x + w - 1, y + h - 1, CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x16));
			}

			int ix = x + (w - 16) / 2;
			int iy = y + (h - 16) / 2;
			Item item = this.state.getBlock().asItem();
			if (item != Items.AIR) {
				g.item(new ItemStack(item), ix, iy);
			} else {
				int swatch = this.state.is(Blocks.WATER) ? 0xFF2F6EE6
					: (this.state.is(Blocks.LAVA) ? 0xFFEA580C
					: (this.state.is(Blocks.FIRE) || this.state.is(Blocks.SOUL_FIRE) ? 0xFFF59E0B : 0xFF475569));
				g.fill(ix + 1, iy + 1, ix + 15, iy + 15, swatch);
			}

			if (this.isHovered) {
				List<Component> lines = new ArrayList<>(3);
				lines.add(this.state.getBlock().getName().copy().withColor(CubicStudioTheme.TEXT_PRIMARY));
				lines.add(Component.literal(BlockStateStringCodec.formatId(this.state)).withColor(CubicStudioTheme.TEXT_SECONDARY));
				if (!this.state.getProperties().isEmpty()) {
					lines.add(Component.literal(BlockStateStringCodec.formatProperties(this.state)).withColor(CubicStudioTheme.ACCENT_PRIMARY_HOVER));
				}
				g.setComponentTooltipForNextFrame(this.font, lines, g.mouseX(), g.mouseY());
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (this.onPress != null) {
				this.onPress.run();
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playClickSound(this);
				if (this.onPress != null) {
					this.onPress.run();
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

	// ---- MiniCurvePlot ----

	/**
	 * Compact clickable Dark Studio plot of a lake {@link ProbabilityCurve}.
	 */
	public static final class MiniCurvePlot extends AbstractWidget {
		private final Font font;
		private ProbabilityCurve curve;
		private final Runnable onOpenEditor;

		public MiniCurvePlot(
			int x,
			int y,
			int width,
			int height,
			Font font,
			String caption,
			ProbabilityCurve curve,
			Runnable onOpenEditor
		) {
			this(x, y, width, height, font, Component.literal(caption == null ? "" : caption), curve, onOpenEditor);
		}

		public MiniCurvePlot(
			int x,
			int y,
			int width,
			int height,
			Font font,
			Component caption,
			ProbabilityCurve curve,
			Runnable onOpenEditor
		) {
			super(x, y, width, height, caption == null ? Component.empty() : caption);
			this.font = font;
			this.curve = curve;
			this.onOpenEditor = onOpenEditor;
		}

		public ProbabilityCurve curve() {
			return this.curve;
		}

		public void setCurve(ProbabilityCurve curve) {
			if (curve != null) {
				this.curve = curve;
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int x = getX();
			int y = getY();
			int w = getWidth();
			int h = getHeight();
			int plotH = Math.max(18, h - 13);
			boolean hovered = this.isHovered && this.active;

			if (this.isHovered) {
				g.requestCursor(this.active ? CursorTypes.POINTING_HAND : CursorTypes.NOT_ALLOWED);
			}

			int border = isFocused() ? CubicStudioTheme.ACCENT_PRIMARY
				: (hovered ? CubicStudioTheme.BORDER_ACTIVE : CubicStudioTheme.BORDER_SUBTLE);
			CubicStudioTheme.drawRoundedRect(g, x, y, w, plotH, CubicStudioTheme.BG_INPUT, border);

			double maxV = 0.05;
			List<ProbabilityCurve.Point> pts = this.curve.points();
			for (ProbabilityCurve.Point p : pts) {
				if (p.value() > maxV) {
					maxV = p.value();
				}
			}
			double minY = -250.0;
			double maxY = 250.0;
			int innerLeft = x + 4;
			int innerRight = x + w - 4;
			int innerW = Math.max(4, innerRight - innerLeft);
			int innerTop = y + 4;
			int baseY = y + plotH - 4;
			int innerH = Math.max(4, baseY - innerTop);

			// Subtle dashed horizontal grid lines
			int gridColor = CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x44);
			for (int row = 1; row <= 2; row++) {
				int gy = innerTop + innerH * row / 3;
				drawDashedHorizontal(g, innerLeft, innerRight, gy, gridColor);
			}

			// Zero-height vertical axis and baseline
			int zeroX = innerLeft + (int) Math.round((-minY) / (maxY - minY) * innerW);
			drawDashedVertical(g, zeroX, innerTop, baseY, CubicStudioTheme.withAlpha(CubicStudioTheme.BORDER_ACTIVE, 0x66));
			g.horizontalLine(innerLeft, innerRight, baseY, CubicStudioTheme.BORDER_SUBTLE);

			// Shaded soft-accent area under curve + crisp polyline
			int areaColor = hovered
				? CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x36)
				: CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x22);
			int lineColor = hovered ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.ACCENT_PRIMARY;
			int prevPx = -1;
			int prevPy = -1;
			for (int sx = 0; sx <= innerW; sx++) {
				double worldY = minY + ((double) sx / innerW) * (maxY - minY);
				double prob = this.curve.evaluate(worldY);
				int px = innerLeft + sx;
				int py = baseY - (int) Math.round((prob / maxV) * innerH);
				py = Math.max(innerTop, Math.min(baseY, py));
				if (py < baseY) {
					g.fill(px, py, px + 1, baseY, areaColor);
				}
				if (prevPx >= 0) {
					drawLine(g, prevPx, prevPy, px, py, lineColor);
				}
				prevPx = px;
				prevPy = py;
			}

			// Control point dots with soft halo
			int dotHalo = CubicStudioTheme.withAlpha(CubicStudioTheme.ACCENT_PRIMARY, 0x4D);
			for (ProbabilityCurve.Point p : pts) {
				if (p.y() >= minY && p.y() <= maxY) {
					int px = innerLeft + (int) Math.round((p.y() - minY) / (maxY - minY) * innerW);
					int py = baseY - (int) Math.round((p.value() / maxV) * innerH);
					py = Math.max(innerTop, Math.min(baseY, py));
					g.fill(px - 2, py - 2, px + 3, py + 3, dotHalo);
					g.fill(px - 1, py - 1, px + 2, py + 2, CubicStudioTheme.TEXT_PRIMARY);
				}
			}

			// Clean axis labels (spaced to avoid collisions on narrow plots)
			g.text(this.font, String.format(Locale.ROOT, "%.2f", maxV), x + 4, y + 2, CubicStudioTheme.TEXT_SECONDARY, false);
			if (w >= 90) {
				g.text(this.font, "-250", x + 4, y + plotH - 10, CubicStudioTheme.TEXT_MUTED, false);
				g.text(this.font, "0", zeroX - 2, y + plotH - 10, CubicStudioTheme.TEXT_MUTED, false);
				String rightLabel = "250";
				g.text(this.font, rightLabel, x + w - this.font.width(rightLabel) - 4, y + plotH - 10, CubicStudioTheme.TEXT_MUTED, false);
			}

			// Bottom caption with ellipsis truncation
			String caption = CubicStudioTheme.ellipsis(this.font, getMessage().getString(), w - 4);
			int capColor = hovered ? CubicStudioTheme.ACCENT_PRIMARY_HOVER : CubicStudioTheme.TEXT_PRIMARY;
			g.centeredText(this.font, caption, x + w / 2, y + plotH + 3, capColor);

			if (this.isHovered) {
				List<Component> lines = new ArrayList<>(2);
				lines.add(getMessage().copy().withColor(CubicStudioTheme.TEXT_PRIMARY));
				lines.add(Component.literal(String.format(Locale.ROOT, "%d pts | max %.3f", pts.size(), maxV))
					.withColor(CubicStudioTheme.TEXT_SECONDARY));
				g.setComponentTooltipForNextFrame(this.font, lines, g.mouseX(), g.mouseY());
			}
		}

		private static void drawDashedHorizontal(GuiGraphicsExtractor g, int x0, int x1, int y, int color) {
			for (int x = x0; x <= x1; x += 6) {
				g.horizontalLine(x, Math.min(x1, x + 2), y, color);
			}
		}

		private static void drawDashedVertical(GuiGraphicsExtractor g, int x, int y0, int y1, int color) {
			for (int y = y0; y <= y1; y += 6) {
				g.verticalLine(x, y, Math.min(y1, y + 2), color);
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (this.onOpenEditor != null) {
				this.onOpenEditor.run();
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (this.active && isFocused() && event.isSelection()) {
				playClickSound(this);
				if (this.onOpenEditor != null) {
					this.onOpenEditor.run();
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

	// ---- SmoothScrollList ----

	/**
	 * Lightweight smooth-scrolling layout container that shifts child widgets via {@link AbstractWidget#setY(int)}
	 * without invoking {@code rebuildWidgets()}, preserving focus and in-progress invalid text across scrolling.
	 */
	public static final class SmoothScrollList {
		@FunctionalInterface
		public interface CustomPainter {
			void paint(GuiGraphicsExtractor g, int screenY, int scrollY);
		}

		private record WidgetEntry(AbstractWidget widget, int baseY) {
		}

		private record CardEntry(int x, int baseY, int width, int height, int accentColor) {
		}

		private record HeaderEntry(Component title, int x, int baseY, int width) {
		}

		private record LabelEntry(Component text, int x, int baseY, int maxWidth, boolean centered, int color) {
		}

		private record CustomEntry(int baseY, int height, CustomPainter painter) {
		}

		private int viewportX;
		private int viewportY;
		private int viewportWidth;
		private int viewportHeight;
		private int contentHeight;
		private int scrollY;
		private int wheelStep = 24;

		private boolean draggingScrollbar;
		private int dragThumbOffset;

		private final List<WidgetEntry> widgetEntries = new ArrayList<>();
		private final List<AbstractWidget> widgetList = new ArrayList<>();
		private final Set<AbstractWidget> trackedSet = Collections.newSetFromMap(new IdentityHashMap<>());
		private final List<CardEntry> cards = new ArrayList<>();
		private final List<HeaderEntry> headers = new ArrayList<>();
		private final List<LabelEntry> labels = new ArrayList<>();
		private final List<CustomEntry> customPainters = new ArrayList<>();

		public SmoothScrollList(int x, int y, int width, int height) {
			setViewport(x, y, width, height);
		}

		public void setViewport(int x, int y, int width, int height) {
			this.viewportX = x;
			this.viewportY = y;
			this.viewportWidth = Math.max(0, width);
			this.viewportHeight = Math.max(0, height);
			setScrollY(this.scrollY);
		}

		public void setWheelStep(int pixelsPerNotch) {
			this.wheelStep = Math.max(8, pixelsPerNotch);
		}

		public int viewportX() {
			return this.viewportX;
		}

		public int viewportY() {
			return this.viewportY;
		}

		public int viewportWidth() {
			return this.viewportWidth;
		}

		public int viewportHeight() {
			return this.viewportHeight;
		}

		public int viewportBottom() {
			return this.viewportY + this.viewportHeight;
		}

		public int scrollbarX() {
			return this.viewportX + this.viewportWidth - 6;
		}

		public void clear() {
			this.widgetEntries.clear();
			this.widgetList.clear();
			this.trackedSet.clear();
			this.cards.clear();
			this.headers.clear();
			this.labels.clear();
			this.customPainters.clear();
			this.contentHeight = 0;
			this.draggingScrollbar = false;
		}

		public void setContentHeight(int contentHeight) {
			this.contentHeight = Math.max(0, contentHeight);
			setScrollY(this.scrollY);
		}

		public int contentHeight() {
			return this.contentHeight;
		}

		public int maxScroll() {
			return Math.max(0, this.contentHeight - this.viewportHeight);
		}

		public int scrollY() {
			return this.scrollY;
		}

		public void setScrollY(int nextScrollY) {
			this.scrollY = Math.max(0, Math.min(maxScroll(), nextScrollY));
			updateWidgetPositions();
		}

		public void scrollBy(int deltaPixels) {
			setScrollY(this.scrollY + deltaPixels);
		}

		/**
		 * Adjusts scroll position minimally so the content band {@code [contentY, contentY + itemHeight]} is visible.
		 */
		public void scrollToReveal(int contentY, int itemHeight) {
			if (contentY < this.scrollY) {
				setScrollY(contentY);
			} else if (contentY + itemHeight > this.scrollY + this.viewportHeight) {
				setScrollY(contentY + itemHeight - this.viewportHeight);
			}
		}

		/**
		 * Tracks a widget at logical content-local {@code baseY} (screen Y = {@code viewportY + baseY - scrollY}).
		 */
		public <T extends AbstractWidget> T addWidget(T widget, int baseY) {
			this.widgetEntries.add(new WidgetEntry(widget, baseY));
			this.widgetList.add(widget);
			this.trackedSet.add(widget);
			widget.setY(this.viewportY + baseY - this.scrollY);
			int bottom = baseY + widget.getHeight();
			if (bottom > this.contentHeight) {
				this.contentHeight = bottom;
			}
			return widget;
		}

		public void addCard(int x, int baseY, int width, int height, int accentColor) {
			this.cards.add(new CardEntry(x, baseY, width, height, accentColor));
			int bottom = baseY + height;
			if (bottom > this.contentHeight) {
				this.contentHeight = bottom;
			}
		}

		public void addSectionHeader(Component title, int x, int baseY, int width) {
			this.headers.add(new HeaderEntry(title, x, baseY, width));
			int bottom = baseY + 14;
			if (bottom > this.contentHeight) {
				this.contentHeight = bottom;
			}
		}

		public void addLabel(Component text, int x, int baseY, int maxWidth, boolean centered, int color) {
			this.labels.add(new LabelEntry(text, x, baseY, maxWidth, centered, color));
			int bottom = baseY + 10;
			if (bottom > this.contentHeight) {
				this.contentHeight = bottom;
			}
		}

		public void addCustomPainter(int baseY, int height, CustomPainter painter) {
			this.customPainters.add(new CustomEntry(baseY, height, painter));
			int bottom = baseY + height;
			if (bottom > this.contentHeight) {
				this.contentHeight = bottom;
			}
		}

		public List<AbstractWidget> widgets() {
			return Collections.unmodifiableList(this.widgetList);
		}

		public boolean isTrackedWidget(Object widget) {
			return widget instanceof AbstractWidget aw && this.trackedSet.contains(aw);
		}

		public boolean isInsideViewport(double mouseX, double mouseY) {
			return mouseX >= this.viewportX
				&& mouseX < this.viewportX + this.viewportWidth
				&& mouseY >= this.viewportY
				&& mouseY < viewportBottom();
		}

		/**
		 * Returns {@code true} if clicks on {@code widget} should be allowed (blocks clicks on clipped scroll widgets).
		 */
		public boolean canClickWidget(AbstractWidget widget, double mouseX, double mouseY) {
			return !this.trackedSet.contains(widget) || isInsideViewport(mouseX, mouseY);
		}

		public void updateWidgetPositions() {
			for (WidgetEntry entry : this.widgetEntries) {
				entry.widget().setY(this.viewportY + entry.baseY() - this.scrollY);
			}
		}

		public boolean isDraggingScrollbar() {
			return this.draggingScrollbar;
		}

		/**
		 * Renders all visible cards, section headers, labels, custom painters, and tracked widgets
		 * inside a scissored viewport, followed by the scrollbar.
		 */
		public void render(GuiGraphicsExtractor g, Font font) {
			int top = this.viewportY;
			int bottom = viewportBottom();
			if (this.viewportWidth <= 0 || this.viewportHeight <= 0) {
				return;
			}

			g.enableScissor(this.viewportX, top, this.viewportX + this.viewportWidth, bottom);

			for (CardEntry card : this.cards) {
				int sy = top + card.baseY() - this.scrollY;
				if (sy + card.height() >= top && sy <= bottom) {
					CubicStudioTheme.drawCard(g, card.x(), sy, card.width(), card.height(), card.accentColor());
				}
			}

			for (HeaderEntry header : this.headers) {
				int sy = top + header.baseY() - this.scrollY;
				if (sy + 14 >= top && sy <= bottom) {
					CubicStudioTheme.drawSectionHeader(g, font, header.title(), header.x(), sy, header.width());
				}
			}

			for (LabelEntry label : this.labels) {
				int sy = top + label.baseY() - this.scrollY;
				if (sy + 12 >= top && sy <= bottom) {
					String raw = label.text() == null ? "" : label.text().getString();
					String text = label.maxWidth() > 0 ? CubicStudioTheme.ellipsis(font, raw, label.maxWidth()) : raw;
					if (label.centered()) {
						g.centeredText(font, text, label.x(), sy, label.color());
					} else {
						g.text(font, text, label.x(), sy, label.color());
					}
				}
			}

			for (CustomEntry custom : this.customPainters) {
				int sy = top + custom.baseY() - this.scrollY;
				if (sy + custom.height() >= top && sy <= bottom) {
					custom.painter().paint(g, sy, this.scrollY);
				}
			}

			for (WidgetEntry entry : this.widgetEntries) {
				AbstractWidget widget = entry.widget();
				if (widget.isVisible() && widget.getBottom() >= top && widget.getY() <= bottom) {
					widget.extractRenderState(g);
				}
			}

			g.disableScissor();

			int maxS = maxScroll();
			if (maxS > 0) {
				CubicStudioTheme.drawScrollbar(
					g,
					scrollbarX(),
					top + 2,
					Math.max(8, this.viewportHeight - 4),
					this.scrollY,
					maxS,
					this.viewportHeight,
					this.draggingScrollbar
				);
			}
		}

		/**
		 * Scrolls smoothly on mouse wheel when the pointer is inside the viewport.
		 */
		public boolean mouseScrolled(double mouseX, double mouseY, double scrollDeltaY) {
			if (!isInsideViewport(mouseX, mouseY)) {
				return false;
			}
			int maxS = maxScroll();
			if (maxS <= 0) {
				return false;
			}
			int next = Math.max(0, Math.min(maxS, this.scrollY - (int) Math.round(scrollDeltaY * this.wheelStep)));
			if (next != this.scrollY) {
				setScrollY(next);
				return true;
			}
			return false;
		}

		/**
		 * Handles clicks on the scrollbar track/thumb for smooth drag scrolling.
		 */
		public boolean mouseClicked(MouseButtonEvent event) {
			int maxS = maxScroll();
			if (maxS <= 0 || !event.isLeftMouse()) {
				return false;
			}
			int barX = scrollbarX();
			int barY = this.viewportY + 2;
			int barH = Math.max(8, this.viewportHeight - 4);
			double mx = event.x();
			double my = event.y();
			if (mx < barX - 3 || mx > barX + 7 || my < barY || my > barY + barH) {
				return false;
			}
			int thumbH = Math.max(20, Math.min(barH, (int) ((long) barH * this.viewportHeight / ((long) this.viewportHeight + maxS))));
			int thumbY = barY + (int) Math.round(((double) this.scrollY / maxS) * (barH - thumbH));
			this.draggingScrollbar = true;
			if (my >= thumbY && my <= thumbY + thumbH) {
				this.dragThumbOffset = (int) Math.round(my - thumbY);
			} else {
				this.dragThumbOffset = thumbH / 2;
				updateScrollFromMouseY(my, barY, barH, thumbH, maxS);
			}
			return true;
		}

		public boolean mouseDragged(MouseButtonEvent event) {
			if (!this.draggingScrollbar) {
				return false;
			}
			int maxS = maxScroll();
			if (maxS <= 0) {
				this.draggingScrollbar = false;
				return false;
			}
			int barY = this.viewportY + 2;
			int barH = Math.max(8, this.viewportHeight - 4);
			int thumbH = Math.max(20, Math.min(barH, (int) ((long) barH * this.viewportHeight / ((long) this.viewportHeight + maxS))));
			updateScrollFromMouseY(event.y(), barY, barH, thumbH, maxS);
			return true;
		}

		public boolean mouseReleased(MouseButtonEvent event) {
			if (this.draggingScrollbar) {
				this.draggingScrollbar = false;
				return true;
			}
			return false;
		}

		private void updateScrollFromMouseY(double mouseY, int barY, int barH, int thumbH, int maxS) {
			int span = Math.max(1, barH - thumbH);
			double ratio = (mouseY - this.dragThumbOffset - barY) / span;
			setScrollY((int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * maxS));
		}
	}
}
