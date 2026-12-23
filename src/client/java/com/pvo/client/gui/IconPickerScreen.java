package com.pvo.client.gui;

import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Picks the item shown on a vault's tile: a search box over a scrollable grid of every item in
 * the registry.
 *
 * <p>Choosing writes the id and returns immediately; Escape returns without touching it, so this
 * screen is a modal detour from {@link EditVaultScreen} rather than a second place edits live.
 *
 * <p>Geometry is derived from {@code width}/{@code height} by {@link #gridLeft()} and friends and
 * never cached, so what is drawn and what is clickable are computed the same way from the same
 * numbers.
 */
public class IconPickerScreen extends Screen {
	/** A 16px item with a pixel of air on each side. */
	private static final int CELL = 18;

	private static final int COLS = 9;
	private static final int GRID_W = COLS * CELL;

	private static final int SEARCH_W = 200;
	private static final int SEARCH_H = 20;
	private static final int SEARCH_Y = 26;

	/** Below the search box, with a gap. */
	private static final int GRID_TOP = SEARCH_Y + SEARCH_H + 10;

	/** Air below the grid, so the last row does not sit flush against the window edge. */
	private static final int GRID_BOTTOM_MARGIN = 10;

	/** One wheel notch moves one row. */
	private static final int SCROLL_STEP = CELL;

	private static final int MAX_QUERY_LEN = 64;

	// ARGB, always 0xFF-prefixed: a bare RGB renders fully transparent.
	private static final int COL_TITLE = 0xFFFFFFFF;
	private static final int COL_CELL = 0xFF212121;
	private static final int COL_CELL_HOVER = 0xFF4D4D4D;
	private static final int COL_EMPTY_TEXT = 0xFFA0A0A0;

	private final int entryId;

	/** Where a choice -- or Escape -- returns to. The editor that opened this screen. */
	private final Screen back;

	private EditBox searchBox;

	/** Kept out of the widget so a window resize, which rebuilds every widget, does not clear it. */
	private String query = "";

	/** Every item whose id matches {@link #query}, in registry order. Rebuilt on every edit. */
	private List<ItemStack> results = List.of();

	private int scrollY;

	public IconPickerScreen(int entryId, Screen back) {
		super(Component.literal("Choose an icon"));
		this.entryId = entryId;
		this.back = back;
	}

	/**
	 * {@code byIdOrEnder}, because the pinned ender chest tile has an icon to pick too and reaches
	 * this screen through the same Icon button. A plain {@code byId} would answer null for it, and
	 * {@link #tick()} would bounce straight back to the gallery the moment it opened.
	 */
	private VaultEntry entry() {
		return ProfileManager.current().byIdOrEnder(entryId);
	}

	// ---------------------------------------------------------------- layout

	private int gridLeft() {
		return (width - GRID_W) / 2;
	}

	private static int gridTop() {
		return GRID_TOP;
	}

	private int gridBottom() {
		return Math.max(GRID_TOP, height - GRID_BOTTOM_MARGIN);
	}

	private int viewportHeight() {
		return gridBottom() - gridTop();
	}

	private int rowCount() {
		return (results.size() + COLS - 1) / COLS;
	}

	/**
	 * Pulls {@link #scrollY} back into range. Run before every layout, not just on scroll: a
	 * narrower search and a resized window both shrink what there is to scroll through, and either
	 * can leave a previously valid position past the end.
	 */
	private void clampScroll() {
		int max = Math.max(0, rowCount() * CELL - viewportHeight());
		scrollY = Math.clamp(scrollY, 0, max);
	}

	@Override
	protected void init() {
		searchBox = new EditBox(font, (width - SEARCH_W) / 2, SEARCH_Y, SEARCH_W, SEARCH_H,
				Component.literal("Search"));
		searchBox.setMaxLength(MAX_QUERY_LEN);
		searchBox.setHint(Component.literal("Search items"));
		// Value before responder: setValue runs the responder, and restoring the box after a
		// resize would otherwise reset the scroll position the player was at.
		searchBox.setValue(query);
		searchBox.setResponder(this::onSearchTyped);
		addRenderableWidget(searchBox);

		rebuildResults();
	}

	/**
	 * Focuses the search box.
	 *
	 * <p>Overridden rather than called from {@link #init()}: the base class runs this after init,
	 * and its default focuses nothing when the screen was opened by mouse -- which is exactly how
	 * this screen is always opened, so a player's first keystroke would go nowhere.
	 */
	@Override
	protected void setInitialFocus() {
		if (searchBox != null) {
			setInitialFocus((GuiEventListener) searchBox);
		}
	}

	private void onSearchTyped(String typed) {
		query = typed;
		rebuildResults();
		// A different set of results makes the old offset meaningless; start from the top.
		scrollY = 0;
	}

	/**
	 * Refilters the registry. Matching is on the id's path against a lowercased query, so "chest"
	 * finds {@code minecraft:chest} and {@code minecraft:ender_chest} but the namespace is not
	 * searchable -- typing "minecraft" matches nothing.
	 *
	 * <p>Runs over the whole registry (~1500 items) on every keystroke, which is a string compare
	 * each; only matches get an {@link ItemStack} built for them.
	 */
	private void rebuildResults() {
		String needle = query.trim().toLowerCase(Locale.ROOT);
		List<ItemStack> found = new ArrayList<>();

		for (Item item : BuiltInRegistries.ITEM) {
			// Air is a real registry entry and renders as nothing; offering it as an icon would
			// just look like a broken tile.
			if (item == Items.AIR) {
				continue;
			}

			Identifier id = BuiltInRegistries.ITEM.getKey(item);

			if (id == null || !id.getPath().contains(needle)) {
				continue;
			}

			found.add(new ItemStack(item));
		}

		results = found;
	}

	// ---------------------------------------------------------------- rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();
		float a = g.partialTicks();
		super.extractRenderState(g);

		clampScroll();

		g.centeredText(font, getTitle(), width / 2, 10, COL_TITLE);

		if (results.isEmpty()) {
			g.centeredText(font, Component.literal("No items match"), width / 2,
					gridTop() + viewportHeight() / 2, COL_EMPTY_TEXT);
			return;
		}

		int left = gridLeft();
		int top = gridTop();
		int bottom = gridBottom();

		// The stack under the cursor, if any. Found inside the scissor but shown after it, so its
		// tooltip is not clipped to the grid it was found in.
		ItemStack hoveredStack = ItemStack.EMPTY;

		g.enableScissor(left, top, left + GRID_W, bottom);

		try {
			// Only the rows the viewport can show: the registry is far too long to draw whole.
			int firstRow = scrollY / CELL;
			int lastRow = (scrollY + viewportHeight()) / CELL;

			for (int row = firstRow; row <= lastRow; row++) {
				for (int col = 0; col < COLS; col++) {
					int index = row * COLS + col;

					if (index >= results.size()) {
						break;
					}

					int cx = left + col * CELL;
					int cy = top + row * CELL - scrollY;
					boolean hovered = mouseY >= top && mouseY < bottom
							&& mouseX >= cx && mouseX < cx + CELL
							&& mouseY >= cy && mouseY < cy + CELL;

					g.fill(cx, cy, cx + CELL - 1, cy + CELL - 1, hovered ? COL_CELL_HOVER : COL_CELL);

					ItemStack stack = results.get(index);
					// A 16px item in an 18px cell: no scaling, just centred by the one-pixel inset.
					g.item(stack, cx + 1, cy + 1);

					if (hovered) {
						hoveredStack = stack;
					}
				}
			}
		} finally {
			// Balanced even if a cell throws: an unbalanced scissor breaks every later screen.
			g.disableScissor();
		}

		if (!hoveredStack.isEmpty()) {
			g.setTooltipForNextFrame(font, hoveredStack, mouseX, mouseY);
		}
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseScrolled(double x, double y, double scrollXAmount, double scrollYAmount) {
		scrollY -= (int) (scrollYAmount * SCROLL_STEP);
		clampScroll();
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		int left = gridLeft();

		if (!event.isLeftMouse() || mx < left || mx >= left + GRID_W || my < gridTop() || my >= gridBottom()) {
			return super.mouseClicked(event, doubleClick);
		}

		int col = (int) ((mx - left) / CELL);
		int index = (int) ((my - gridTop() + scrollY) / CELL) * COLS + col;

		if (index >= 0 && index < results.size()) {
			choose(results.get(index));
		}

		// Swallowed either way: a click on a gap between the last row and the bottom of the
		// viewport is still a click on the grid, not on whatever is behind it.
		return true;
	}

	/** Writes the chosen item as the entry's icon, saves, and returns to the editor. */
	private void choose(ItemStack stack) {
		VaultEntry entry = entry();

		if (entry == null) {
			// The vault went away underneath us -- a disconnect swapped the profile out. There is
			// nothing to write it to and the editor behind us is just as dead.
			minecraft.gui.setScreen(new GalleryScreen());
			return;
		}

		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());

		if (id != null) {
			entry.iconItemId = id.toString();
			ProfileManager.saveCurrent();
		}

		goBack();
	}

	/** Escape leaves the icon as it was: this screen only ever writes on a click. */
	@Override
	public void onClose() {
		goBack();
	}

	private void goBack() {
		// back is never null in practice -- the editor passes itself -- but setScreen(null) would
		// drop the player into the world, which is not "back" by any reading.
		minecraft.gui.setScreen(back == null ? new GalleryScreen() : back);
	}

	@Override
	public void tick() {
		super.tick();

		if (entry() == null) {
			minecraft.gui.setScreen(new GalleryScreen());
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
