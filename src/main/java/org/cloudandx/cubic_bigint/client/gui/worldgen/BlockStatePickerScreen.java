package org.cloudandx.cubic_bigint.client.gui.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.cloudandx.cubic_bigint.worldgen.config.BlockStateStringCodec;
import org.jspecify.annotations.NonNull;

/**
 * Minimalist dark-glass modal BlockState picker featuring search, category filters, default/all states
 * switching, scissored icon grid, draggable scrollbar, and rich multi-line tooltips.
 */
public final class BlockStatePickerScreen extends Screen {
	private static final int CELL_SIZE = 24;

	private enum Category {
		ALL("category.all"),
		ORES("category.ores"),
		STONE("category.stone"),
		NATURE("category.nature"),
		FLUIDS("category.fluids"),
		BUILDING("category.building");

		private final String langKey;

		Category(String langKey) {
			this.langKey = langKey;
		}

		Component label() {
			return CubicStudioTheme.tr(this.langKey);
		}
	}

	private final Screen parent;
	private final Consumer<BlockState> onSelect;
	private final List<BlockState> allBlocks = new ArrayList<>();
	private final List<BlockState> filtered = new ArrayList<>();
	private final List<CubicGuiWidgets.StudioButton> categoryButtons = new ArrayList<>();

	private EditBox searchBox;
	private CubicGuiWidgets.StudioButton modeToggleBtn;
	private String searchQuery = "";
	private Category activeCategory = Category.ALL;
	private boolean showAllStates;

	// Layout & smooth pixel scroll state
	private int margin;
	private int headerH;
	private int searchFrameX;
	private int searchFrameY;
	private int searchFrameW;
	private int searchFrameH;
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private boolean singleRowHeader;
	private int scrollPx;
	private boolean draggingScrollbar;
	private int dragThumbOffset;

	public BlockStatePickerScreen(Screen parent, Consumer<BlockState> onSelect) {
		super(CubicStudioTheme.tr("title.block_picker"));
		this.parent = parent;
		this.onSelect = onSelect;
		rebuildCatalog();
	}

	private void rebuildCatalog() {
		this.allBlocks.clear();
		for (Block block : BuiltInRegistries.BLOCK) {
			if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) {
				continue;
			}
			if (this.showAllStates) {
				List<BlockState> states = block.getStateDefinition().getPossibleStates();
				int limit = Math.min(states.size(), 16);
				for (int i = 0; i < limit; i++) {
					this.allBlocks.add(states.get(i));
				}
			} else {
				this.allBlocks.add(block.defaultBlockState());
			}
		}
		applyFilter();
	}

	private void applyFilter() {
		this.filtered.clear();
		String lower = this.searchQuery == null ? "" : this.searchQuery.trim().toLowerCase(Locale.ROOT);
		for (BlockState state : this.allBlocks) {
			if (!matchesCategory(state, this.activeCategory)) {
				continue;
			}
			if (!lower.isEmpty()) {
				String id = BlockStateStringCodec.formatId(state).toLowerCase(Locale.ROOT);
				String name = state.getBlock().getName().getString().toLowerCase(Locale.ROOT);
				if (!id.contains(lower) && !name.contains(lower)) {
					continue;
				}
			}
			this.filtered.add(state);
		}
		this.scrollPx = 0;
	}

	@Override
	protected void init() {
		this.categoryButtons.clear();
		this.margin = this.width >= 720 ? 14 : 10;
		int contentW = Math.max(200, this.width - this.margin * 2);

		Component cancelLabel = CubicStudioTheme.tr("action.cancel");
		Component modeLabel = currentModeLabel();
		int cancelW = Math.max(60, this.font.width(cancelLabel) + 18);
		int modeW = Math.max(88, Math.max(
			this.font.width(CubicStudioTheme.tr("mode.default_states")),
			this.font.width(CubicStudioTheme.tr("mode.all_states"))
		) + 18);

		String sampleCount = this.allBlocks.size() + " / " + this.allBlocks.size();
		int titleAndBadgeW = this.font.width(getTitle()) + this.font.width(sampleCount) + 30;
		int modeX = this.width - this.margin - cancelW - 6 - modeW;
		int inlineSearchAvail = modeX - this.margin - titleAndBadgeW - 14;
		this.singleRowHeader = inlineSearchAvail >= 150;
		this.headerH = this.singleRowHeader ? 32 : 28;

		int topBtnH = 20;
		int topBtnY = (this.headerH - topBtnH) / 2;
		int cancelX = this.width - this.margin - cancelW;
		addRenderableWidget(new CubicGuiWidgets.StudioButton(
			cancelX, topBtnY, cancelW, topBtnH, this.font, cancelLabel,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, this::onClose
		));

		this.modeToggleBtn = addRenderableWidget(new CubicGuiWidgets.StudioButton(
			modeX, topBtnY, modeW, topBtnH, this.font, modeLabel,
			CubicGuiWidgets.StudioButton.Variant.SECONDARY, () -> {
				this.showAllStates = !this.showAllStates;
				this.modeToggleBtn.setMessage(currentModeLabel());
				this.modeToggleBtn.selected(this.showAllStates);
				rebuildCatalog();
			}
		).selected(this.showAllStates));

		int chipRowY;
		if (this.singleRowHeader) {
			int searchW = Math.min(280, inlineSearchAvail);
			this.searchFrameX = modeX - 8 - searchW;
			this.searchFrameY = topBtnY;
			this.searchFrameW = searchW;
			this.searchFrameH = topBtnH;
			chipRowY = this.headerH + 7;
		} else {
			this.searchFrameX = this.margin;
			this.searchFrameY = this.headerH + 6;
			this.searchFrameW = contentW;
			this.searchFrameH = 19;
			chipRowY = this.searchFrameY + this.searchFrameH + 6;
		}

		this.searchBox = new EditBox(
			this.font,
			this.searchFrameX + 6,
			this.searchFrameY + (this.searchFrameH - 8) / 2,
			Math.max(40, this.searchFrameW - 12),
			10,
			CubicStudioTheme.tr("search.blocks")
		);
		this.searchBox.setBordered(false);
		this.searchBox.setMaxLength(128);
		this.searchBox.setTextColor(CubicStudioTheme.TEXT_PRIMARY);
		this.searchBox.setHint(CubicStudioTheme.tr("search.blocks"));
		this.searchBox.setValue(this.searchQuery);
		this.searchBox.setResponder(q -> {
			this.searchQuery = q == null ? "" : q;
			applyFilter();
		});
		addRenderableWidget(this.searchBox);
		setInitialFocus(this.searchBox);

		// Category filter chip bar sized proportionally to each category label (zero truncation)
		Category[] categories = Category.values();
		int chipGap = 5;
		int chipPad = this.width < 520 ? 18 : 20;
		int[] desired = new int[categories.length];
		int sumDesired = 0;
		for (int i = 0; i < categories.length; i++) {
			desired[i] = Math.max(42, this.font.width(categories[i].label()) + chipPad);
			sumDesired += desired[i];
		}
		int availChipsW = Math.max(categories.length * 36, contentW - chipGap * (categories.length - 1));
		int[] chipWidths = new int[categories.length];
		int used = 0;
		if (sumDesired <= availChipsW) {
			int extra = (availChipsW - sumDesired) / categories.length;
			for (int i = 0; i < categories.length; i++) {
				chipWidths[i] = desired[i] + extra;
				used += chipWidths[i];
			}
		} else {
			for (int i = 0; i < categories.length; i++) {
				chipWidths[i] = Math.max(36, (int) Math.floor((double) desired[i] * availChipsW / sumDesired));
				used += chipWidths[i];
			}
		}
		chipWidths[categories.length - 1] = Math.max(36, chipWidths[categories.length - 1] + (availChipsW - used));

		int cx = this.margin;
		for (int i = 0; i < categories.length; i++) {
			Category cat = categories[i];
			CubicGuiWidgets.StudioButton chip = addRenderableWidget(new CubicGuiWidgets.StudioButton(
				cx, chipRowY, chipWidths[i], 19, this.font, cat.label(),
				CubicGuiWidgets.StudioButton.Variant.SECONDARY, () -> selectCategory(cat)
			).selected(this.activeCategory == cat));
			this.categoryButtons.add(chip);
			cx += chipWidths[i] + chipGap;
		}

		this.panelX = this.margin;
		this.panelY = chipRowY + 26;
		this.panelW = contentW;
		this.panelH = Math.max(48, this.height - this.panelY - this.margin);
		clampScroll();
	}

	private Component currentModeLabel() {
		return CubicStudioTheme.tr(this.showAllStates ? "mode.all_states" : "mode.default_states");
	}

	private void selectCategory(Category cat) {
		this.activeCategory = cat;
		Category[] categories = Category.values();
		for (int i = 0; i < this.categoryButtons.size() && i < categories.length; i++) {
			this.categoryButtons.get(i).selected(categories[i] == cat);
		}
		applyFilter();
	}

	private int innerX() {
		return this.panelX + 5;
	}

	private int innerY() {
		return this.panelY + 5;
	}

	private int innerW() {
		return Math.max(CELL_SIZE, this.panelW - 18);
	}

	private int innerH() {
		return Math.max(CELL_SIZE, this.panelH - 10);
	}

	private int columns() {
		return Math.max(1, innerW() / CELL_SIZE);
	}

	private int gridStartX() {
		int usedW = columns() * CELL_SIZE;
		return innerX() + Math.max(0, (innerW() - usedW) / 2);
	}

	private int contentHeight() {
		int cols = columns();
		int totalRows = (this.filtered.size() + cols - 1) / cols;
		return totalRows * CELL_SIZE;
	}

	private int maxScrollPx() {
		return Math.max(0, contentHeight() - innerH());
	}

	private void clampScroll() {
		this.scrollPx = Math.max(0, Math.min(maxScrollPx(), this.scrollPx));
	}

	private int scrollbarX() {
		return this.panelX + this.panelW - 9;
	}

	@Override
	public void extractRenderState(@NonNull GuiGraphicsExtractor g) {
		CubicStudioTheme.drawBackdrop(g, this.width, this.height);

		// Header chrome
		g.fill(0, 0, this.width, this.headerH, CubicStudioTheme.BG_HEADER);
		g.horizontalLine(0, this.width - 1, this.headerH, CubicStudioTheme.DIVIDER);

		int headerRightLimit = this.singleRowHeader ? this.searchFrameX - 10 : this.modeToggleBtn.getX() - 10;
		String countStr = this.filtered.size() + " / " + this.allBlocks.size();
		int badgeW = this.font.width(countStr) + 10;
		boolean showBadge = headerRightLimit - this.margin > badgeW + 64;

		int titleMaxW = Math.max(30, headerRightLimit - this.margin - (showBadge ? badgeW + 8 : 0));
		String shownTitle = CubicStudioTheme.ellipsis(this.font, getTitle().getString(), titleMaxW);
		g.text(this.font, shownTitle, this.margin, (this.headerH - 8) / 2, CubicStudioTheme.TEXT_PRIMARY);
		if (showBadge) {
			int bx = this.margin + this.font.width(shownTitle) + 8;
			CubicStudioTheme.drawBadge(
				g, this.font, Component.literal(countStr), bx, (this.headerH - 13) / 2,
				CubicStudioTheme.ACCENT_PRIMARY_FILL, CubicStudioTheme.ACCENT_PRIMARY_HOVER
			);
		}

		// Styled dark frame around search input
		int searchBorder = this.searchBox != null && this.searchBox.isFocused()
			? CubicStudioTheme.ACCENT_PRIMARY
			: CubicStudioTheme.BORDER_SUBTLE;
		CubicStudioTheme.drawRoundedRect(
			g, this.searchFrameX, this.searchFrameY, this.searchFrameW, this.searchFrameH,
			CubicStudioTheme.BG_INPUT, searchBorder
		);

		super.extractRenderState(g);

		// Scissored dark block grid panel
		CubicStudioTheme.drawPanel(g, this.panelX, this.panelY, this.panelW, this.panelH);
		clampScroll();

		int ix = innerX();
		int iy = innerY();
		int iw = innerW();
		int ih = innerH();
		int gx = gridStartX();
		int cols = columns();
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();
		boolean inGrid = mouseX >= ix && mouseX < ix + iw && mouseY >= iy && mouseY < iy + ih;

		int firstRow = Math.max(0, this.scrollPx / CELL_SIZE);
		int lastRow = (this.scrollPx + ih) / CELL_SIZE + 1;
		BlockState hoveredState = null;

		g.enableScissor(ix, iy, ix + iw, iy + ih);
		for (int r = firstRow; r <= lastRow; r++) {
			int cellY = iy + r * CELL_SIZE - this.scrollPx;
			if (cellY > iy + ih || cellY + CELL_SIZE < iy) {
				continue;
			}
			for (int c = 0; c < cols; c++) {
				int idx = r * cols + c;
				if (idx < 0 || idx >= this.filtered.size()) {
					break;
				}
				int cellX = gx + c * CELL_SIZE;
				BlockState state = this.filtered.get(idx);
				boolean hovered = inGrid
					&& mouseX >= cellX && mouseX < cellX + CELL_SIZE
					&& mouseY >= cellY && mouseY < cellY + CELL_SIZE;
				if (hovered) {
					hoveredState = state;
					g.fill(cellX, cellY, cellX + CELL_SIZE, cellY + CELL_SIZE, CubicStudioTheme.ACCENT_PRIMARY_FILL);
					g.requestCursor(CursorTypes.POINTING_HAND);
				}
				CubicGuiWidgets.renderBlockStateIcon(g, state, cellX + 4, cellY + 4, hovered);
				if (hovered) {
					g.outline(cellX + 1, cellY + 1, CELL_SIZE - 2, CELL_SIZE - 2, CubicStudioTheme.ACCENT_PRIMARY);
				}
			}
		}
		g.disableScissor();

		// Draggable Studio scrollbar
		int maxS = maxScrollPx();
		if (maxS > 0) {
			CubicStudioTheme.drawScrollbar(g, scrollbarX(), iy, ih, this.scrollPx, maxS, ih, this.draggingScrollbar);
		}

		// Rich multi-line tooltip for hovered block
		if (hoveredState != null) {
			List<Component> lines = new ArrayList<>(3);
			lines.add(hoveredState.getBlock().getName().copy().withColor(CubicStudioTheme.TEXT_PRIMARY));
			lines.add(Component.literal(BlockStateStringCodec.formatId(hoveredState)).withColor(CubicStudioTheme.ACCENT_PRIMARY_HOVER));
			if (!hoveredState.getProperties().isEmpty()) {
				lines.add(Component.literal(BlockStateStringCodec.formatProperties(hoveredState)).withColor(CubicStudioTheme.TEXT_SECONDARY));
			}
			g.setComponentTooltipForNextFrame(this.font, lines, mouseX, mouseY);
		}
	}

	@Override
	public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		double mx = event.x();
		double my = event.y();

		// Padding-tolerant click inside search box frame
		if (event.isLeftMouse() && this.searchBox != null
			&& mx >= this.searchFrameX && mx < this.searchFrameX + this.searchFrameW
			&& my >= this.searchFrameY && my < this.searchFrameY + this.searchFrameH) {
			setFocused(this.searchBox);
			double cx = Math.max(this.searchBox.getX(), Math.min(this.searchBox.getRight() - 1, mx));
			double cy = Math.max(this.searchBox.getY(), Math.min(this.searchBox.getBottom() - 1, my));
			this.searchBox.onClick(new MouseButtonEvent(cx, cy, event.buttonInfo()), doubleClick);
			return true;
		}

		// Scrollbar click & drag initiation
		int maxS = maxScrollPx();
		int barX = scrollbarX();
		int iy = innerY();
		int ih = innerH();
		if (maxS > 0 && event.isLeftMouse() && mx >= barX - 3 && mx <= this.panelX + this.panelW && my >= iy && my <= iy + ih) {
			int thumbH = Math.max(20, Math.min(ih, (int) ((long) ih * ih / ((long) ih + maxS))));
			int thumbY = iy + (int) Math.round(((double) this.scrollPx / maxS) * (ih - thumbH));
			this.draggingScrollbar = true;
			if (my >= thumbY && my <= thumbY + thumbH) {
				this.dragThumbOffset = (int) Math.round(my - thumbY);
			} else {
				this.dragThumbOffset = thumbH / 2;
				updateScrollFromMouseY(my, iy, ih, thumbH, maxS);
			}
			return true;
		}

		// Block cell click
		int ix = innerX();
		int iw = innerW();
		if (event.isLeftMouse() && mx >= ix && mx < ix + iw && my >= iy && my < iy + ih) {
			int col = (int) Math.floor((mx - gridStartX()) / CELL_SIZE);
			int row = (int) Math.floor((my - iy + this.scrollPx) / CELL_SIZE);
			int cols = columns();
			if (col >= 0 && col < cols && row >= 0) {
				int idx = row * cols + col;
				if (idx >= 0 && idx < this.filtered.size()) {
					if (this.minecraft != null && this.minecraft.getSoundManager() != null) {
						this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK));
					}
					this.onSelect.accept(this.filtered.get(idx));
					onClose();
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
		if (this.draggingScrollbar) {
			int maxS = maxScrollPx();
			if (maxS > 0) {
				int iy = innerY();
				int ih = innerH();
				int thumbH = Math.max(20, Math.min(ih, (int) ((long) ih * ih / ((long) ih + maxS))));
				updateScrollFromMouseY(event.y(), iy, ih, thumbH, maxS);
			}
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(@NonNull MouseButtonEvent event) {
		if (this.draggingScrollbar) {
			this.draggingScrollbar = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int maxS = maxScrollPx();
		if (maxS > 0) {
			this.scrollPx = Math.max(0, Math.min(maxS, this.scrollPx - (int) Math.round(scrollY * CELL_SIZE * 2.0)));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void updateScrollFromMouseY(double mouseY, int barY, int barH, int thumbH, int maxS) {
		int span = Math.max(1, barH - thumbH);
		double ratio = (mouseY - this.dragThumbOffset - barY) / span;
		this.scrollPx = (int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * maxS);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	// ---- Block Category Classification ----

	private static boolean matchesCategory(BlockState state, Category category) {
		if (category == Category.ALL) {
			return true;
		}
		String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().toLowerCase(Locale.ROOT);
		return switch (category) {
			case ALL -> true;
			case FLUIDS -> isFluidCategory(state, path);
			case ORES -> isOreCategory(path);
			case STONE -> isStoneCategory(path);
			case NATURE -> isNatureCategory(path);
			case BUILDING -> isBuildingCategory(path);
		};
	}

	private static boolean isFluidCategory(BlockState state, String path) {
		return !state.getFluidState().isEmpty()
			|| path.contains("water")
			|| path.contains("lava")
			|| path.contains("bubble_column")
			|| path.contains("powder_snow")
			|| path.endsWith("_ice")
			|| path.equals("ice")
			|| path.contains("kelp")
			|| path.contains("seagrass")
			|| path.contains("coral")
			|| path.contains("sponge");
	}

	private static boolean isOreCategory(String path) {
		return path.endsWith("_ore")
			|| path.contains("_ore_")
			|| path.equals("ancient_debris")
			|| path.startsWith("raw_")
			|| path.contains("amethyst")
			|| path.equals("gilded_blackstone");
	}

	private static boolean isStoneCategory(String path) {
		return path.contains("stone")
			|| path.contains("deepslate")
			|| path.contains("granite")
			|| path.contains("diorite")
			|| path.contains("andesite")
			|| path.contains("tuff")
			|| path.contains("calcite")
			|| path.contains("basalt")
			|| path.contains("blackstone")
			|| path.contains("netherrack")
			|| path.contains("obsidian")
			|| path.equals("bedrock")
			|| path.equals("gravel")
			|| path.contains("dripstone")
			|| path.contains("prismarine")
			|| path.contains("magma")
			|| path.contains("terracotta")
			|| path.equals("clay")
			|| path.contains("mud")
			|| path.contains("quartz");
	}

	private static boolean isNatureCategory(String path) {
		return path.contains("grass")
			|| path.contains("dirt")
			|| path.contains("podzol")
			|| path.contains("mycelium")
			|| path.contains("sand") && !path.contains("sandstone")
			|| path.endsWith("_log")
			|| path.endsWith("_wood")
			|| path.endsWith("_stem")
			|| path.endsWith("_hyphae")
			|| path.contains("leaves")
			|| path.contains("sapling")
			|| path.contains("moss")
			|| path.contains("vine")
			|| path.contains("flower")
			|| path.contains("tulip")
			|| path.contains("orchid")
			|| path.contains("poppy")
			|| path.contains("dandelion")
			|| path.contains("lily")
			|| path.contains("fern")
			|| path.contains("azalea")
			|| path.contains("mushroom")
			|| path.contains("cactus")
			|| path.contains("bamboo")
			|| path.contains("snow")
			|| path.contains("pumpkin")
			|| path.contains("melon")
			|| path.contains("sculk")
			|| path.contains("roots")
			|| path.contains("fungus")
			|| path.contains("nylium")
			|| path.contains("wart")
			|| path.contains("coral")
			|| path.contains("kelp")
			|| path.contains("seagrass")
			|| path.contains("bush")
			|| path.contains("spore")
			|| path.contains("dripleaf")
			|| path.contains("mangrove")
			|| path.contains("cherry");
	}

	private static boolean isBuildingCategory(String path) {
		return path.contains("planks")
			|| path.contains("brick")
			|| path.contains("concrete")
			|| path.contains("wool")
			|| path.contains("glass")
			|| path.contains("stairs")
			|| path.contains("slab")
			|| path.contains("wall")
			|| path.contains("fence")
			|| path.contains("door")
			|| path.contains("gate")
			|| path.contains("pillar")
			|| path.contains("chiseled")
			|| path.contains("polished")
			|| path.contains("smooth")
			|| path.contains("cut_")
			|| path.contains("copper")
			|| path.contains("iron_")
			|| path.contains("gold_")
			|| path.contains("diamond_")
			|| path.contains("emerald_")
			|| path.contains("netherite_")
			|| path.contains("purpur")
			|| path.contains("sandstone")
			|| path.contains("lantern")
			|| path.contains("lamp")
			|| path.contains("torch")
			|| path.contains("carpet")
			|| path.contains("bookshelf")
			|| path.contains("terracotta")
			|| path.contains("glazed")
			|| path.contains("rail")
			|| path.contains("bars")
			|| path.contains("chain");
	}
}
