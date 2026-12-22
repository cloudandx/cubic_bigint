package org.cloudandx.cubic_bigint.client.gui.worldgen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Minimalist dark-glass color palette and low-level drawing primitives for the Cubic WorldGen UI.
 */
public final class CubicStudioTheme {
	public static final String LANG_PREFIX = "gui.cubic_bigint.worldgen.";

	// Core translucent charcoal-glass surfaces
	public static final int BG_DARKEST = 0xE60E1014;
	public static final int BG_DARKEST_BOTTOM = 0xF012151B;
	public static final int BG_HEADER = 0xEE151820;
	public static final int BG_PANEL = 0xDC161A21;
	public static final int BG_CARD = 0xE61C2029;
	public static final int BG_CONTROL = 0xFF232833;
	public static final int BG_CONTROL_HOVER = 0xFF2C3240;
	public static final int BG_CONTROL_ACTIVE = 0xFF263345;
	public static final int BG_INPUT = 0xFF12151B;
	public static final int BG_OVERLAY = 0xB80A0C10;
	public static final int BG_POPUP = 0xF6171B22;

	// Warm-neutral hairline borders and separators
	public static final int BORDER_SUBTLE = 0xFF2B313D;
	public static final int BORDER_ACTIVE = 0xFF475063;
	public static final int DIVIDER = 0xFF252A35;

	// Restrained modern accents and semantic colors
	public static final int ACCENT_PRIMARY = 0xFF60A5FA;
	public static final int ACCENT_PRIMARY_HOVER = 0xFF93C5FD;
	public static final int ACCENT_PRIMARY_DIM = 0xFF3B82F6;
	public static final int ACCENT_PRIMARY_FILL = 0x2660A5FA;
	public static final int ACCENT_MODIFIED = 0xFFF59E0B;
	public static final int ACCENT_MODIFIED_FILL = 0x24F59E0B;
	public static final int ACCENT_ERROR = 0xFFEF4444;
	public static final int ACCENT_ERROR_FILL = 0x2AEF4444;
	public static final int ACCENT_SUCCESS = 0xFF22C55E;
	public static final int ACCENT_SUCCESS_FILL = 0x2422C55E;

	// Neutral high-contrast typography
	public static final int TEXT_PRIMARY = 0xFFF3F4F6;
	public static final int TEXT_SECONDARY = 0xFFA1A9B8;
	public static final int TEXT_MUTED = 0xFF6B7280;
	public static final int TEXT_ON_PRIMARY = 0xFF0C1118;

	// Shared glyph for per-control reset buttons
	public static final String RESET_GLYPH = "\u21BA";

	private CubicStudioTheme() {
	}

	/**
	 * Builds a translatable component under the {@code gui.cubic_bigint.worldgen.} namespace.
	 */
	public static MutableComponent tr(String key, Object... args) {
		return Component.translatable(LANG_PREFIX + key, args);
	}

	/**
	 * Replaces the alpha channel of an ARGB color.
	 */
	public static int withAlpha(int argb, int alpha) {
		return ((alpha & 0xFF) << 24) | (argb & 0x00FFFFFF);
	}

	/**
	 * Draws a clean translucent dark charcoal wash over the menu background.
	 */
	public static void drawBackdrop(GuiGraphicsExtractor g, int width, int height) {
		g.fillGradient(0, 0, width, height, BG_DARKEST, BG_DARKEST_BOTTOM);
	}

	/**
	 * Draws a translucent dark-glass panel with a hairline border.
	 */
	public static void drawPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		if (w <= 0 || h <= 0) {
			return;
		}
		g.fill(x, y, x + w, y + h, BG_PANEL);
		g.outline(x, y, w, h, BORDER_SUBTLE);
	}

	/**
	 * Draws a crisp 1px-chamfered rounded rectangle with optional fill and border.
	 */
	public static void drawRoundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int fillColor, int borderColor) {
		if (w <= 0 || h <= 0) {
			return;
		}
		if (w <= 2 || h <= 2) {
			if ((fillColor >>> 24) != 0) {
				g.fill(x, y, x + w, y + h, fillColor);
			}
			return;
		}
		if ((fillColor >>> 24) != 0) {
			g.fill(x + 1, y, x + w - 1, y + h, fillColor);
			g.fill(x, y + 1, x + 1, y + h - 1, fillColor);
			g.fill(x + w - 1, y + 1, x + w, y + h - 1, fillColor);
		}
		if ((borderColor >>> 24) != 0) {
			g.horizontalLine(x + 1, x + w - 2, y, borderColor);
			g.horizontalLine(x + 1, x + w - 2, y + h - 1, borderColor);
			g.verticalLine(x, y + 1, y + h - 2, borderColor);
			g.verticalLine(x + w - 1, y + 1, y + h - 2, borderColor);
		}
	}

	/**
	 * Draws a minimalist dark-glass hairline card with soft elevation shadow.
	 * Semantic accents ({@link #ACCENT_ERROR}, {@link #ACCENT_MODIFIED}) show a crisp left accent bar;
	 * neutral and passive accents keep a restrained hairline border without neon striping.
	 */
	public static void drawCard(GuiGraphicsExtractor g, int x, int y, int w, int h, int accentColor) {
		if (w <= 2 || h <= 2) {
			return;
		}
		g.fill(x + 1, y + h, x + w - 1, y + h + 1, 0x38000000);
		boolean semanticHighlight = accentColor == ACCENT_ERROR || accentColor == ACCENT_MODIFIED;
		boolean subtleActive = accentColor != 0
			&& !semanticHighlight
			&& accentColor != BORDER_SUBTLE
			&& accentColor != BORDER_ACTIVE;
		int border = semanticHighlight
			? withAlpha(accentColor, 0x77)
			: (subtleActive ? withAlpha(accentColor, 0x48) : BORDER_SUBTLE);
		drawRoundedRect(g, x, y, w, h, BG_CARD, border);
		if (w > 4) {
			g.horizontalLine(x + 2, x + w - 3, y + 1, 0x0AFFFFFF);
		}
		if (semanticHighlight) {
			g.fill(x, y + 2, x + 2, y + h - 2, accentColor);
		}
	}

	/**
	 * Draws a clean section heading with crisp title typography and a thin subtle bottom rule.
	 */
	public static void drawSectionHeader(GuiGraphicsExtractor g, Font font, Component title, int x, int y, int w) {
		if (w <= 8) {
			return;
		}
		String text = ellipsis(font, title == null ? "" : title.getString(), Math.max(12, w - 4));
		g.text(font, text, x + 2, y + 1, TEXT_PRIMARY, false);
		g.horizontalLine(x, x + w - 1, y + 11, DIVIDER);
	}

	/**
	 * Draws a compact pill badge and returns its rendered pixel width.
	 */
	public static int drawBadge(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int bgColor, int fgColor) {
		String raw = text == null ? "" : text.getString();
		int textW = font.width(raw);
		int badgeW = textW + 10;
		int badgeH = 13;
		drawRoundedRect(g, x, y, badgeW, badgeH, bgColor, withAlpha(fgColor, 0x3C));
		g.text(font, raw, x + 5, y + 3, fgColor, false);
		return badgeW;
	}

	/**
	 * Draws a status or warning banner with dark-glass backing, soft semantic tint, and 2px left accent bar.
	 */
	public static void drawStatusBanner(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int w, int h, int accentColor) {
		if (w <= 4 || h <= 4) {
			return;
		}
		drawRoundedRect(g, x, y, w, h, BG_CARD, withAlpha(accentColor, 0x66));
		g.fill(x + 1, y + 1, x + w - 1, y + h - 1, withAlpha(accentColor, 0x1E));
		g.fill(x, y + 1, x + 2, y + h - 1, accentColor);
		String shown = ellipsis(font, text == null ? "" : text.getString(), Math.max(8, w - 16));
		g.text(font, shown, x + 10, y + (h - 8) / 2, TEXT_PRIMARY, false);
	}

	/**
	 * Draws a slim vertical scrollbar track and hover-reactive thumb when content overflows.
	 */
	public static void drawScrollbar(GuiGraphicsExtractor g, int x, int y, int h, int scrollPos, int maxScroll, int visibleH) {
		drawScrollbar(g, x, y, h, scrollPos, maxScroll, visibleH, false);
	}

	/**
	 * Draws a slim vertical scrollbar, allowing callers to force the active highlight while dragging.
	 */
	public static void drawScrollbar(
		GuiGraphicsExtractor g,
		int x,
		int y,
		int h,
		int scrollPos,
		int maxScroll,
		int visibleH,
		boolean forceActive
	) {
		if (maxScroll <= 0 || h <= 6) {
			return;
		}
		int trackW = 4;
		g.fill(x, y, x + trackW, y + h, 0x5512151B);
		int clampedVisible = Math.max(1, visibleH);
		int thumbH = Math.max(20, Math.min(h, (int) ((long) h * clampedVisible / ((long) clampedVisible + maxScroll))));
		int clampedPos = Math.max(0, Math.min(maxScroll, scrollPos));
		int thumbY = y + (int) Math.round(((double) clampedPos / maxScroll) * (h - thumbH));

		int mx = g.mouseX();
		int my = g.mouseY();
		boolean hovered = forceActive || (mx >= x - 3 && mx <= x + trackW + 3 && my >= y && my < y + h);
		int thumbColor = hovered ? ACCENT_PRIMARY : BORDER_ACTIVE;
		drawRoundedRect(g, x, thumbY, trackW, thumbH, thumbColor, 0);
	}

	/**
	 * Truncates {@code text} with {@code "..."} so its rendered width never exceeds {@code maxWidth}.
	 */
	public static String ellipsis(Font font, String text, int maxWidth) {
		if (text == null || text.isEmpty() || maxWidth <= 0) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String dots = "...";
		int dotsW = font.width(dots);
		if (maxWidth <= dotsW) {
			return font.plainSubstrByWidth(dots, maxWidth);
		}
		String cut = font.plainSubstrByWidth(text, maxWidth - dotsW);
		while (!cut.isEmpty() && Character.isWhitespace(cut.charAt(cut.length() - 1))) {
			cut = cut.substring(0, cut.length() - 1);
		}
		return cut + dots;
	}

	/**
	 * Truncates a {@link Component} if its width exceeds {@code maxWidth}, preserving original styling when it fits.
	 */
	public static Component ellipsisComponent(Font font, Component text, int maxWidth) {
		if (text == null || maxWidth <= 0) {
			return Component.empty();
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		return Component.literal(ellipsis(font, text.getString(), maxWidth));
	}
}
