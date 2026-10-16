package com.pvo.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.pvo.client.PvoClient;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The vault gallery: every configured vault as a tile showing what was last seen inside it.
 * Clicking a tile sends that vault's command; the star bookmarks it and the pencil opens its
 * editor; the "+" tile makes a new one.
 *
 * <p>All geometry lives in {@link TileLayout}, in content space. This class adds
 * {@link #TITLE_BAR_H} to reach screen space and does so through {@link #onScreen} alone, so
 * what is drawn and what is clickable cannot drift apart.
 */
public class GalleryScreen extends Screen {
	/** Fixed strip across the top holding the title; the scrollable viewport starts below it. */
	private static final int TITLE_BAR_H = 20;

	/** Wide enough for the word "Settings" with a button's worth of padding around it. */
	private static final int SETTINGS_W = 60;

	/** Air either side of a title-bar button's label, and between two of them. */
	private static final int BUTTON_PAD = 10;
	private static final int BUTTON_GAP = 4;

	/** How wide the search box would like to be. It gives up whatever the bar cannot spare. */
	private static final int SEARCH_W = 120;

	/**
	 * Narrower than this and a query cannot be read back, so the heading gives up its space first;
	 * see {@link #addSearchBox}. Vanilla clamps the GUI scale so the screen is never under 320
	 * wide, and at 320 there is room for the full {@link #SEARCH_W} even with the heading shown.
	 */
	private static final int SEARCH_MIN_W = 60;

	/** As long as the icon picker's, and for the same reason: no real query is anywhere near it. */
	private static final int MAX_QUERY_LEN = 64;

	/**
	 * How many of a box's matching contents the hover tooltip names before it starts counting them
	 * instead. A shulker box of 27 matching stacks would otherwise put a tooltip taller than the
	 * screen over the gallery it is describing; five names and a total says the same thing.
	 */
	private static final int MAX_MATCH_LINES = 5;

	/**
	 * How far the cursor may wander between press and release and still count as a click rather
	 * than a drag. A few pixels, because a mouse moves a little under a deliberate click and
	 * running the wrong vault's command is a worse outcome than a drag that does nothing.
	 */
	private static final int DRAG_SLOP = 4;

	/** The bar marking where a dropped tile would land. */
	private static final int INSERT_BAR_W = 2;

	/** Entry ids start at 1, so zero is free to mean "no press is in flight". */
	private static final int NO_PRESS = 0;

	/**
	 * The {@code targetIdOrMinusOne} that {@code VaultProfile.moveBefore} reads as the end slot.
	 * Numerically the same as {@link TileLayout#PLUS_ID} and unrelated to it -- one names a tile,
	 * the other names a position -- so it is spelled out separately rather than shared.
	 */
	private static final int DROP_AT_END = -1;

	/**
	 * An item sprite's natural size. Every mini cell draws one shrunk to the cell's own pitch, so
	 * the item scale is {@code cell / ITEM_PX} -- 0.75 at the small size the gallery shipped with.
	 */
	private static final float ITEM_PX = 16f;

	/**
	 * Stack counts are drawn at half size: "64" is 12px wide at full scale, which is the whole of
	 * the smallest cell. Halved it takes six, so two digits sit in the corner without covering the
	 * item.
	 *
	 * <p>Fixed rather than scaled with the cell, and calibrated at the smallest one: the number only
	 * has to be readable, and a count that grew with the tiles would be back to covering the sprite
	 * it is a note about.
	 */
	private static final float COUNT_SCALE = 0.5f;

	/**
	 * Clickable pencil in the tile's top-right corner, shown on hover. The quick-bookmark star
	 * uses the same size and sits immediately to its left; see {@link #starZone}.
	 */
	private static final int EDIT_ZONE = 12;

	/** One wheel notch. Roughly a fifth of a tile, so a flick moves about half a row. */
	private static final int SCROLL_STEP = 20;

	private static final String WATERMARK = "NO DATA";

	// ARGB, always 0xFF-prefixed: a bare RGB renders fully transparent.
	private static final int COL_TITLE_BAR = 0xFF1A1A1A;
	private static final int COL_TITLE_TEXT = 0xFFFFFFFF;
	private static final int COL_SECTION = 0xFFA0A0A0;
	private static final int COL_TILE_BG = 0xFF2B2B2B;
	private static final int COL_TILE_BG_HOVER = 0xFF3D3D3D;
	private static final int COL_TILE_BORDER = 0xFF6B6B6B;
	private static final int COL_TILE_BORDER_HOVER = 0xFFFFFFFF;
	private static final int COL_NAME = 0xFFE0E0E0;
	private static final int COL_STAR = 0xFFFFD700;

	/** The star's un-bookmarked state: legible enough to invite a click, dim enough to read as off. */
	private static final int COL_STAR_OFF = 0xFF999999;

	private static final int COL_PENCIL = 0xFFCCCCCC;
	private static final int COL_SLOT = 0xFF212121;

	/**
	 * The slot behind an enchanted item: a purple the glint would have been, in the colour of the
	 * enchanting table's own text. Under the sprite, so it must stay dark enough for the sprite to
	 * read on top of it; see {@code VaultProfile.enchantMarker} for why there is no glint.
	 */
	private static final int COL_SLOT_ENCHANTED = 0xFF3B2A5A;

	/** A filled cell drawn without its sprite, when the profile asks for sprites on hover only. */
	private static final int COL_SLOT_FILLED = 0xFF4A4A4A;
	private static final int COL_PLUS = 0xFF9A9A9A;

	/** White, and drawn with the font's shadow, because the digits sit on top of item sprites. */
	private static final int COL_COUNT = 0xFFFFFFFF;

	// The tile riding the cursor mid-drag. Alpha is load-bearing and it really does blend:
	// GuiGraphicsExtractor.fill draws on RenderPipelines.GUI, whose colour target is
	// BlendFunction.TRANSLUCENT. Sheer enough to read what is underneath, solid enough to read as
	// a tile rather than as a smudge.
	private static final int COL_GHOST_BG = 0xB02B2B2B;
	private static final int COL_GHOST_BORDER = 0xE0FFFFFF;

	/** The insertion marker: gold, the colour this gallery already uses for "this one". */
	private static final int COL_INSERT_BAR = 0xFFFFD700;

	/** A cell the search found. The same gold, in its third role: "this one, here". */
	private static final int COL_SEARCH_HIT = 0xFFFFD700;

	/**
	 * A cell whose <em>contents</em> the search found: a shulker box with the item in it. Aqua and
	 * not the gold, because the two say different things -- gold is "here it is", aqua is "it is in
	 * this box" -- and a player scanning a gallery for the gold should not have to hover a tile to
	 * find out which of the two they are looking at.
	 */
	private static final int COL_SEARCH_HIT_INSIDE = 0xFF55FFFF;

	/**
	 * Laid over a cell the search did not find. Translucent black rather than a colour, so it reads
	 * as turned down over any item sprite, and it really does blend -- {@code GuiGraphicsExtractor.fill}
	 * draws on {@code RenderPipelines.GUI}, whose colour target is {@code BlendFunction.TRANSLUCENT}.
	 */
	private static final int COL_SEARCH_MISS = 0xB0000000;

	// A vault nobody has opened yet is drawn in red throughout -- background, cells and watermark
	// alike -- so "there is nothing here to show you" reads at a glance across a full gallery
	// rather than only from the small grey watermark it used to be. The hover pair keeps the same
	// step the grey pair uses, so a red tile lights up by as much as any other.
	private static final int COL_TILE_BG_UNSEEN = 0xFF3A2626;
	private static final int COL_TILE_BG_UNSEEN_HOVER = 0xFF4C3838;
	private static final int COL_UNSEEN_CELL = 0xFF4A2E2E;
	private static final int COL_WATERMARK = 0xFFFF5555;

	/**
	 * Resolved icons, keyed by the icon's item id rather than by entry. Keying on the string
	 * means editing a vault's icon resolves the new one instead of serving the old entry's
	 * cached stack, and two vaults sharing an icon share one stack.
	 */
	private final Map<String, ItemStack> iconCache = new HashMap<>();

	/**
	 * Item registry paths, memoised on the item itself. Items are registry singletons, so this is
	 * bounded by the number of distinct items the player's vaults hold between them.
	 *
	 * <p>Worth caching where the icons' string key is not: this is asked once per filled cell per
	 * frame while a search is running, and a full gallery is a few hundred cells.
	 */
	private final Map<Item, String> idPathCache = new HashMap<>();

	private EditBox searchBox;

	/**
	 * The lock toggle, held so {@link #toggleSort} can grey it out: it only means anything while
	 * custom sorting is on, and a button that can be pressed but does nothing is a broken button.
	 */
	private Button lockButton;

	/**
	 * What is in the search box. Kept out of the widget so a window resize, which rebuilds every
	 * widget, does not silently drop the filter the player is looking at.
	 */
	private String query = "";

	/**
	 * The vaults that hold something {@link #hitsQuery} answers, by id; everything else is hidden
	 * while that query is in the box. See {@link #shownBySearch}.
	 *
	 * <p>Worked out once per query rather than once per frame: answering it walks every stored stack
	 * of every vault, shulker boxes included, where drawing only walks the tiles on screen. Holding
	 * it for the life of the screen is safe because contents cannot change under an open gallery --
	 * a capture needs the vault's own container open, which closes this screen, and every way back
	 * builds a new one.
	 */
	private Set<Integer> hitIds = Set.of();
	private String hitsQuery = "";

	/** False when the bar was too narrow to hold the heading and a usable search box both. */
	private boolean titleFits = true;

	private int scrollY;

	/**
	 * The vault a left press landed on inside a tile body while dragging is enabled -- custom
	 * sorting on and the lock off -- or {@link #NO_PRESS}. Written in {@link #mouseClicked} and nowhere else, which is the point:
	 * {@link #mouseDragged} is a separate callback with no way of knowing that mouseClicked
	 * returned early on the star or the pencil, so only a press that reached the body branch
	 * leaves a draggable tile behind.
	 */
	private int pressedId = NO_PRESS;

	private double pressX;
	private double pressY;

	/** Where inside the tile the cursor took hold, so the ghost hangs off the same point. */
	private int grabOffsetX;
	private int grabOffsetY;

	/** Set once the cursor has left the {@link #DRAG_SLOP} circle; sticky until the button rises. */
	private boolean dragging;

	/** The latest cursor position, which is where the ghost and the insertion bar are drawn. */
	private double dragX;
	private double dragY;

	public GalleryScreen() {
		super(Component.literal("Vaults"));
	}

	// ---------------------------------------------------------------- layout

	/**
	 * Builds the title bar: the search box on the left, then the lock, the sort-mode toggle and
	 * Settings on the right.
	 *
	 * <p>Real widgets rather than more hand-tested zones, unlike the tiles': they sit in the title
	 * bar, outside the scissored viewport the tile hit-testing is written against, and
	 * {@link #mouseClicked} hands everything above {@link #TITLE_BAR_H} straight to the base class
	 * for exactly that reason.
	 *
	 * <p>Words, not glyphs. The tiles lean on ★, ✎ and + because each sits where its meaning is
	 * obvious; a lone ⚙ or ⇅ in a bar has no such context and would read as tofu if the font ever
	 * missed it, which is the house call made elsewhere in this mod.
	 *
	 * <p>Also runs on resize, which is why the drag state is dropped here: every rect the drag was
	 * measured against has just moved.
	 */
	@Override
	protected void init() {
		clearDrag();

		VaultProfile profile = ProfileManager.current();

		// Sized from the longer of the two labels rather than from a constant, so a button
		// cannot end up narrower than the word it has to show after a relabel.
		int sortW = Math.max(font.width(sortText(false)), font.width(sortText(true))) + BUTTON_PAD;
		int sortX = width - SETTINGS_W - TileLayout.GAP - BUTTON_GAP - sortW;

		int lockW = Math.max(font.width(lockText(false)), font.width(lockText(true))) + BUTTON_PAD;
		int lockX = sortX - BUTTON_GAP - lockW;

		// First, so Tab walks the bar left to right.
		addSearchBox(lockX - BUTTON_GAP);

		// Left of the sort toggle it qualifies. Greyed out rather than hidden in numeric mode:
		// hiding it would shift the sort button under the cursor that just pressed it.
		lockButton = addRenderableWidget(Button.builder(Component.literal(lockText(profile.sortLocked)), this::toggleLock)
				.bounds(lockX, 0, lockW, TITLE_BAR_H)
				.build());
		lockButton.active = profile.customSort;

		addRenderableWidget(Button.builder(Component.literal(sortText(profile.customSort)), this::toggleSort)
				.bounds(sortX, 0, sortW, TITLE_BAR_H)
				.build());

		addRenderableWidget(Button.builder(Component.literal("Settings"), b -> openSettings())
				.bounds(width - SETTINGS_W - TileLayout.GAP, 0, SETTINGS_W, TITLE_BAR_H)
				.build());
	}

	/**
	 * The search box, in the title bar beside the heading.
	 *
	 * <p><strong>In the bar and not below it</strong>, which is not a cosmetic choice: the bar's
	 * background is filled before {@code super.extractRenderState} draws the widgets, so the tiles
	 * -- drawn after that -- paint over anything the widget layer put below {@link #TITLE_BAR_H}. A
	 * widget down there would be invisible. See the fill in {@link #extractRenderState}.
	 *
	 * <p>The heading yields its place first when the bar is tight: a search box too narrow to read
	 * a query back in is useless, whereas the word "Vaults" above a screen full of vault tiles is
	 * decoration. In practice it never comes to that -- see {@link #SEARCH_MIN_W} -- but the bar
	 * has three things in it now and only one of them can be the one that breaks.
	 *
	 * @param rightLimit the x the box must stop before, which is the sort button's left edge less
	 *                   the gap between them
	 */
	private void addSearchBox(int rightLimit) {
		int afterTitle = TileLayout.GAP + font.width(getTitle()) + BUTTON_GAP;
		titleFits = rightLimit - afterTitle >= SEARCH_MIN_W;

		int x = titleFits ? afterTitle : TileLayout.GAP;
		int w = Math.clamp(rightLimit - x, SEARCH_MIN_W, SEARCH_W);

		searchBox = new EditBox(font, x, 0, w, TITLE_BAR_H, Component.literal("Search"));
		searchBox.setMaxLength(MAX_QUERY_LEN);
		searchBox.setHint(Component.literal("Search items"));
		// Value before responder: setValue runs the responder, and this method runs again on every
		// resize -- with them the other way round, restoring the box would be a no-op write.
		searchBox.setValue(query);
		searchBox.setResponder(typed -> {
			// Back to the top on every change: the search hides tiles, so the gallery reflows under
			// the player, and wherever they were scrolled to no longer holds what it held.
			if (!typed.equals(query)) {
				scrollY = 0;
			}

			query = typed;
		});
		addRenderableWidget(searchBox);
	}

	/**
	 * Focuses nothing.
	 *
	 * <p>Overridden rather than left to the base class, which focuses the first widget whenever the
	 * screen was opened from the keyboard -- and this one always is, since it opens on a keybind.
	 * That would drop the caret into the search box before the player asked for it, and by the rule
	 * in {@link #keyPressed} it would also swallow the keybind that closes the gallery again, so
	 * the key that opened the screen would type a character instead of shutting it.
	 *
	 * <p>The gallery is a mouse screen; Tab still reaches the box for anyone who wants it.
	 */
	@Override
	protected void setInitialFocus() {
	}

	private static String sortText(boolean customSort) {
		return customSort ? "Sort: Custom" : "Sort: Numeric";
	}

	private static String lockText(boolean locked) {
		return locked ? "Lock: On" : "Lock: Off";
	}

	/**
	 * Flips the sort mode and saves.
	 *
	 * <p>Through {@code setCustomSort} rather than by assigning the field: turning custom sorting on
	 * is what writes a real order onto a profile from before sort indices existed, so that the file
	 * records the arrangement instead of leaving it implied by an id tie-break. Dragging would work
	 * either way -- see that method -- but only one of the two toggles doing it would mean the
	 * profile came out differently depending on which one the player used. The Settings screen's
	 * toggle goes through the same call.
	 *
	 * <p>Relabelled from what the profile ended up holding rather than from the value just written,
	 * so the button can only say what is actually in force.
	 */
	private void toggleSort(Button button) {
		VaultProfile profile = ProfileManager.current();
		profile.setCustomSort(!profile.customSort);
		ProfileManager.saveCurrent();
		button.setMessage(Component.literal(sortText(profile.customSort)));
		lockButton.active = profile.customSort;
		clearDrag();
	}

	/**
	 * Flips the lock and saves. The lock only changes what a press does from now on, so the drag
	 * state is dropped for the same reason {@link #toggleSort} drops it: a press taken under the
	 * old rule must not be finished under the new one.
	 */
	private void toggleLock(Button button) {
		VaultProfile profile = ProfileManager.current();
		profile.sortLocked = !profile.sortLocked;
		ProfileManager.saveCurrent();
		button.setMessage(Component.literal(lockText(profile.sortLocked)));
		clearDrag();
	}

	private void openSettings() {
		minecraft.gui.setScreen(new SettingsScreen());
	}

	/**
	 * The bookmarked ids, in profile order. The bookmarked/normal split happens after the ordering
	 * and not instead of it, so a bookmarked vault keeps its place relative to the other
	 * bookmarked ones whichever sort mode is on.
	 */
	private List<Integer> favoriteIds() {
		return sectionIds(true);
	}

	private List<Integer> normalIds() {
		return sectionIds(false);
	}

	/**
	 * The pinned ender chest tile's id, or null when the player has the tile switched off or a
	 * search is hiding it -- which is what {@link TileLayout} reads as "no such section".
	 *
	 * <p>Asked of the profile on every layout rather than cached, exactly as the two id lists are:
	 * the setting can be flipped in the Settings screen and the gallery is rebuilt from the profile
	 * every frame regardless.
	 */
	private Integer enderId() {
		VaultProfile profile = ProfileManager.current();
		return profile.showEnderChest && shownBySearch(profile.enderChestEntry()) ? VaultProfile.ENDER_ID : null;
	}

	/**
	 * Does this vault stay in the gallery? Always, with the search box empty; with a query in it,
	 * only when something in the vault answers it, directly or from inside a box.
	 *
	 * <p>Asked through the id lists and {@link #enderId}, which every layout, hit test and drop goes
	 * through, so a hidden tile is gone from all of them at once and a click cannot land on a vault
	 * the player can no longer see.
	 */
	private boolean shownBySearch(VaultEntry entry) {
		if (!SearchMatcher.isActive(query)) {
			return true;
		}

		if (!query.equals(hitsQuery)) {
			hitIds = findHits();
			hitsQuery = query;
		}

		return hitIds.contains(entry.id);
	}

	/** Every vault, the ender chest included, with at least one cell the current query hits. */
	private Set<Integer> findHits() {
		VaultProfile profile = ProfileManager.current();
		Set<Integer> hits = new HashSet<>();

		for (VaultEntry e : profile.entries) {
			if (hasHit(e)) {
				hits.add(e.id);
			}
		}

		VaultEntry ender = profile.enderChestEntry();

		if (hasHit(ender)) {
			hits.add(ender.id);
		}

		return hits;
	}

	/**
	 * Would the grid outline anything in this vault? Bounded by the same slot count
	 * {@link #drawContentsGrid} draws, so a tile is never kept for a match it cannot show. A vault
	 * nobody has opened has no rows, so it never has a hit and is always hidden by a search.
	 */
	private boolean hasHit(VaultEntry entry) {
		List<ItemStack> contents = ProfileManager.decodedContents(entry);
		int rows = Math.clamp(entry.rows, 0, TileLayout.GRID_ROWS);
		int slots = Math.min(rows * TileLayout.GRID_COLS, contents.size());

		for (int i = 0; i < slots; i++) {
			ItemStack stack = contents.get(i);

			if (!stack.isEmpty() && (matchesQuery(stack) || ContainerSearch.anyMatch(stack, this::matchesQuery))) {
				return true;
			}
		}

		return false;
	}

	/**
	 * The tile geometry in force, at the size the player picked in Settings.
	 *
	 * <p>Asked of the profile at every use rather than held in a field, exactly as {@link #enderId}
	 * and the two id lists are: the setting can be changed in the Settings screen and the gallery is
	 * rebuilt from the profile every frame anyway. Cheap enough for that -- {@link TileLayout#of}
	 * hands back a shared instance at the default size and a two-word record otherwise.
	 *
	 * <p>Every layout call in this class goes through here. A frame drawn at one size and hit-tested
	 * at another is the bug that would put a click on the tile beside the one the player aimed at.
	 */
	private static TileLayout.Metrics metrics() {
		return TileLayout.of(ProfileManager.current().effectiveTileCell());
	}

	/**
	 * Walks the entries rather than the ids: this runs twice a frame over every vault, and looking
	 * each id up again would be a scan of the whole list per vault -- a hundred thousand steps a
	 * frame at three hundred vaults, for an answer the sorted entries already hold.
	 */
	private List<Integer> sectionIds(boolean bookmarked) {
		VaultProfile profile = ProfileManager.current();
		List<Integer> ids = new ArrayList<>();

		for (VaultEntry e : profile.orderedEntries(profile.customSort)) {
			if (e.bookmarked == bookmarked && shownBySearch(e)) {
				ids.add(e.id);
			}
		}

		return ids;
	}

	/**
	 * One section's tiles, in display order, without the "+" tile.
	 *
	 * <p>Filtered by id membership rather than sliced out of the full layout by index: the "+"
	 * tile falls out for free, and nothing here has to know where in the layout each section
	 * starts.
	 */
	private List<TileLayout.Placed> sectionTiles(boolean bookmarked) {
		List<Integer> favorites = favoriteIds();
		List<Integer> normals = normalIds();
		Set<Integer> wanted = Set.copyOf(bookmarked ? favorites : normals);

		return metrics().layout(enderId(), favorites, normals, width, scrollY).stream()
				.filter(p -> wanted.contains(p.entryId()))
				.toList();
	}

	/**
	 * Is a screen-space y inside the bookmarked section rather than the normal one?
	 *
	 * <p>The sections are stacked, so the boundary is the "Vaults" heading -- the last one
	 * {@link TileLayout#sections} emits and the only one it always emits. Asked of empty space as
	 * well as of tiles, which is why it is a band test and not a hit test: a drop in the gap below
	 * the last bookmarked row is still a drop in that section.
	 *
	 * <p>Everything above that heading counts, which now includes the pinned ender chest section.
	 * That is the right answer rather than a gap in the test: releasing a bookmarked tile up there
	 * lands it at the front of the bookmarked ones, which is where "above them all" means, and the
	 * pinned tile itself never takes part in a drag to be displaced by it.
	 */
	private boolean overFavorites(double my) {
		List<TileLayout.Section> sections = metrics().sections(enderId(), favoriteIds(), normalIds(), width, scrollY);
		return my - TITLE_BAR_H < sections.get(sections.size() - 1).y();
	}

	/** Height of the scrollable area below the title bar. */
	private int viewportHeight() {
		return Math.max(0, height - TITLE_BAR_H);
	}

	/**
	 * Pulls {@link #scrollY} back into range. Run before every layout, not just on scroll: the
	 * content shrinks when a vault is deleted and the viewport grows when the window is resized,
	 * and either can leave a previously valid scroll position past the end.
	 */
	private void clampScroll(TileLayout.Metrics m, List<Integer> favorites, List<Integer> normals) {
		int max = Math.max(0, m.contentHeight(enderId(), favorites, normals, width) - viewportHeight());
		scrollY = Math.clamp(scrollY, 0, max);
	}

	/** Content space to screen space. The single place the title bar offset is applied. */
	private static TileLayout.Rect onScreen(TileLayout.Rect r) {
		return new TileLayout.Rect(r.x(), r.y() + TITLE_BAR_H, r.w(), r.h());
	}

	/** The pencil's hit box within an already-on-screen tile rect. */
	private static TileLayout.Rect editZone(TileLayout.Rect tile) {
		return new TileLayout.Rect(tile.x() + tile.w() - EDIT_ZONE - 2, tile.y() + 2, EDIT_ZONE, EDIT_ZONE);
	}

	/**
	 * The quick-bookmark star's hit box: the same square as the pencil, immediately to its left.
	 * Derived from {@link #editZone} rather than measured from the tile again, so the two cannot
	 * drift into each other if the pencil ever moves.
	 */
	private static TileLayout.Rect starZone(TileLayout.Rect tile) {
		TileLayout.Rect edit = editZone(tile);
		return new TileLayout.Rect(edit.x() - EDIT_ZONE, edit.y(), EDIT_ZONE, EDIT_ZONE);
	}

	// ---------------------------------------------------------------- rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		VaultProfile profile = ProfileManager.current();
		List<Integer> favorites = favoriteIds();
		List<Integer> normals = normalIds();

		// Once for the frame, and passed down from here rather than re-read per tile: every
		// rectangle drawn below has to come from one answer about how big a tile is.
		TileLayout.Metrics m = metrics();

		clampScroll(m, favorites, normals);

		// Read once per frame and passed down, like the metrics: a setting flipped mid-frame
		// cannot draw half a gallery one way and half the other.
		FrameOptions opts = new FrameOptions(
				profile.showStackNumbers || leftShiftDown(),
				profile.enchantMarker,
				!profile.spritesHoveredOnly,
				profile.flatGrid);

		// Null unless a drag is genuinely in flight past the slop circle. Resolved once: the
		// insertion bar and the ghost must agree about which tile is being carried.
		VaultEntry dragged = dragging ? profile.byId(pressedId) : null;

		// The bar is filled before the widgets are drawn, not after. super.extractRenderState is
		// what draws registered widgets, so the Settings button sitting in this bar would be
		// painted over by a background filled afterwards -- the order here is the z-order.
		//
		// INVARIANT, and the price of that order: everything below runs after the widget layer, so
		// any widget placed below TITLE_BAR_H would be painted over by the tiles and never seen.
		// Keep every widget inside the bar. Widening the bar is the way to fit another one in.
		g.fill(0, 0, width, TITLE_BAR_H, COL_TITLE_BAR);

		super.extractRenderState(g, mouseX, mouseY, a);

		// Dropped when the search box needed its room; see addSearchBox.
		if (titleFits) {
			g.text(font, getTitle(), TileLayout.GAP, 6, COL_TITLE_TEXT);
		}

		// The stack under the cursor, if any. Resolved inside the scissor but shown after it,
		// so the tooltip is not clipped to the viewport it was found in.
		ItemStack hoveredStack = ItemStack.EMPTY;

		g.enableScissor(0, TITLE_BAR_H, width, height);

		// A search that hides every vault leaves only the "+" tile, which on its own reads as a
		// gallery that lost its vaults rather than as a search that found nothing.
		boolean noMatches = SearchMatcher.isActive(query) && favorites.isEmpty() && normals.isEmpty() && enderId() == null;

		try {
			for (TileLayout.Section s : m.sections(enderId(), favorites, normals, width, scrollY)) {
				String label = noMatches ? s.label() + " (no matches)" : s.label();
				g.text(font, label, s.x(), s.y() + TITLE_BAR_H + 5, COL_SECTION);
			}

			for (TileLayout.Placed p : m.layout(enderId(), favorites, normals, width, scrollY)) {
				TileLayout.Rect r = onScreen(p.rect());

				// Scrolled out of sight: skip before decoding anything for it.
				if (r.y() + r.h() < TITLE_BAR_H || r.y() > height) {
					continue;
				}

				boolean hovered = mouseY >= TITLE_BAR_H && r.contains(mouseX, mouseY);

				if (p.entryId() == TileLayout.PLUS_ID) {
					drawPlusTile(g, r, hovered);
					continue;
				}

				// byIdOrEnder: the pinned tile is not one of the entries, and this is one of the
				// three places that mean "the tile this id names" rather than "a configured vault".
				VaultEntry entry = profile.byIdOrEnder(p.entryId());

				if (entry == null) {
					continue;
				}

				ItemStack cellStack = drawVaultTile(g, m, r, entry, hovered, mouseX, mouseY, opts);

				if (!cellStack.isEmpty()) {
					hoveredStack = cellStack;
				}
			}

			// Inside the scissor with the tiles it points between, so it clips at the title bar
			// the same way they do.
			if (dragged != null) {
				drawInsertionBar(g, dragged);
			}
		} finally {
			// Balanced even if a tile throws: an unbalanced scissor breaks every later screen.
			g.disableScissor();
		}

		// Last, and outside the scissor: the carried tile follows the cursor everywhere, including
		// over the title bar, and nothing may be drawn on top of it.
		if (dragged != null) {
			drawGhost(g, m, dragged);
		} else if (!hoveredStack.isEmpty()) {
			// Suppressed mid-drag: a tooltip about whatever the ghost happens to be passing over
			// answers a question nobody asked while a tile is in hand.
			g.setTooltipForNextFrame(font, countedTooltip(hoveredStack), hoveredStack.getTooltipImage(),
					mouseX, mouseY, hoveredStack.get(DataComponents.TOOLTIP_STYLE));

			// The same stack again, through the overload that takes it whole. The tooltip this
			// call builds is discarded -- setTooltipForNextFrameInternal keeps the frame's first
			// tooltip, and the counted one above got there first -- but mods hook this overload to
			// see the stack itself: malilib injects at its tail and hands the stack to Tweakeroo,
			// which is what makes its shulker box preview appear over these cells. Without such a
			// mod this builds a tooltip nobody shows, once per hovered frame, which is cheap.
			//
			// The same stack, except while a search is running and the box has a match in it: then
			// the hook is handed a copy whose matching contents are marked, so the preview picks the
			// search result out for the player. See ContainerSearch.markedForPeek for why the mark
			// travels on the item rather than being drawn over the preview.
			g.setTooltipForNextFrame(font, peekStack(hoveredStack), mouseX, mouseY);
		}
	}

	/**
	 * The bar showing where the carried tile would land, in the gap it would land in.
	 *
	 * <p>Drawn from {@link #slotAt}, the same call {@link #drop} makes, so the marker cannot
	 * promise a move that the release then declines. Not drawn at all when that returns null.
	 */
	private void drawInsertionBar(GuiGraphicsExtractor g, VaultEntry dragged) {
		Slot slot = slotAt(dragged, dragX, dragY);

		if (slot == null) {
			return;
		}

		// The end slot has no tile of its own, so it is drawn off the back of the last one.
		TileLayout.Rect r = onScreen(slot.section().get(slot.atEnd() ? slot.index() - 1 : slot.index()).rect());

		// Centred in the gap either before that tile or after the last one, so the bar reads as
		// "between these two" rather than as an outline on one of them.
		int x = (slot.atEnd() ? r.x() + r.w() : r.x() - TileLayout.GAP) + TileLayout.GAP / 2 - INSERT_BAR_W / 2;
		g.fill(x, r.y(), x + INSERT_BAR_W, r.y() + r.h(), COL_INSERT_BAR);
	}

	/**
	 * The tile riding the cursor: a translucent body, its border, its icon and its name.
	 *
	 * <p>No mini grid, deliberately. Ghosting a grid of empty cells would say "this vault has
	 * nothing in it", which is the one thing the marker must not claim about a vault it is only
	 * carrying -- and the items themselves cannot be drawn translucent, since {@code g.item} has
	 * no alpha to give. Header plus outline is enough to tell which tile is in hand.
	 */
	private void drawGhost(GuiGraphicsExtractor g, TileLayout.Metrics m, VaultEntry entry) {
		int x = (int) dragX - grabOffsetX;
		int y = (int) dragY - grabOffsetY;

		g.fill(x, y, x + m.tileW(), y + m.tileH(), COL_GHOST_BG);
		g.outline(x, y, m.tileW(), m.tileH(), COL_GHOST_BORDER);
		g.item(iconFor(entry), x + 8, y + 2);

		String name = entry.displayName == null ? "" : entry.displayName;
		g.text(font, font.plainSubstrByWidth(name, nameWidth(m)), x + 28, y + 6, COL_NAME);
	}

	/**
	 * Is Left Shift down right now? Asked once per frame rather than once per cell: it is a native
	 * GLFW poll, and a key cannot change state partway through drawing a frame anyway.
	 *
	 * <p>Left Shift specifically, not {@link Screen#hasShiftDown()} -- the gallery is a
	 * peek-while-held gesture aimed at the left hand, and leaving Right Shift free keeps it
	 * available to anything bound to it.
	 */
	private boolean leftShiftDown() {
		// isKeyDown takes the Window itself in 26.2, not the raw GLFW handle; internally it does
		// glfwGetKey(window.handle(), key).
		return InputConstants.isKeyDown(minecraft.getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT);
	}

	/**
	 * The item's ordinary tooltip with its stack size appended.
	 *
	 * <p>Rebuilt here rather than calling the {@code (font, stack, x, y)} overload because that one
	 * takes no extra lines. This reproduces exactly what it does -- vanilla lines, tooltip image
	 * (so a bundle still previews), the item's tooltip style -- and adds the count, which the mini
	 * grid has no room to show unless the player asks for it.
	 */
	private List<Component> countedTooltip(ItemStack stack) {
		// Copied: getTooltipFromItem makes no promise about the returned list being mutable.
		List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(minecraft, stack));

		// A non-empty stack always holds at least one item, so this line is never "Count: 0".
		lines.add(Component.literal("Count: " + stack.getCount()).withStyle(ChatFormatting.GRAY));

		if (SearchMatcher.isActive(query)) {
			appendMatchesInside(lines, stack);
		}

		return lines;
	}

	/**
	 * Names what the search found inside a hovered box, under a heading in the colour the cell was
	 * outlined in.
	 *
	 * <p>This is the answer for a player with no preview mod installed: without it an aqua cell says
	 * "something you asked for is in this shulker box" and then declines to say what, which is barely
	 * better than not having looked. With Tweakeroo the preview says it more directly and this
	 * repeats it in words, which is no loss -- the tooltip and the peek sit side by side.
	 *
	 * <p>Only reached for the one cell under the cursor, and only while a query is live.
	 */
	private void appendMatchesInside(List<Component> lines, ItemStack stack) {
		List<ItemStack> inside = ContainerSearch.matchesInside(stack, this::matchesQuery);

		if (inside.isEmpty()) {
			return;
		}

		lines.add(Component.literal("Matches inside:").withStyle(ChatFormatting.AQUA));

		for (int i = 0; i < Math.min(inside.size(), MAX_MATCH_LINES); i++) {
			ItemStack match = inside.get(i);
			lines.add(Component.literal(" " + match.getCount() + "x " + match.getHoverName().getString())
					.withStyle(ChatFormatting.GRAY));
		}

		// Exact rather than "...and more": the list was gathered whole, so the number is free and a
		// player deciding whether a box is worth opening is being told how much is in it.
		if (inside.size() > MAX_MATCH_LINES) {
			lines.add(Component.literal(" ...and " + (inside.size() - MAX_MATCH_LINES) + " more")
					.withStyle(ChatFormatting.DARK_GRAY));
		}
	}

	/**
	 * The per-frame drawing choices, resolved once in {@link #extractRenderState} from the profile
	 * and the keyboard and handed down to every tile.
	 *
	 * @param showCounts        cells carry their stack size
	 * @param enchantMarker     an enchanted item's slot is tinted; see {@code VaultProfile.enchantMarker}
	 * @param spritesEverywhere item sprites in every tile, not only the hovered one
	 * @param flatGrid          one dark block per grid instead of a cell per slot
	 */
	private record FrameOptions(boolean showCounts, boolean enchantMarker, boolean spritesEverywhere, boolean flatGrid) {
	}

	/**
	 * Draws one vault tile.
	 *
	 * @param opts the frame's drawing choices, decided once for the frame
	 * @return the stack under the cursor, or {@link ItemStack#EMPTY} if the cursor is elsewhere
	 */
	private ItemStack drawVaultTile(GuiGraphicsExtractor g, TileLayout.Metrics m, TileLayout.Rect r, VaultEntry entry,
			boolean hovered, int mouseX, int mouseY, FrameOptions opts) {
		boolean unseen = isUnseen(entry);
		int background = tileBackground(unseen, hovered);

		g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), background);
		g.outline(r.x(), r.y(), r.w(), r.h(), tileBorder(entry, hovered));

		g.item(iconFor(entry), r.x() + 8, r.y() + 2);

		// Truncated to stop short of the star and pencil, both of which sit further right.
		String name = entry.displayName == null ? "" : entry.displayName;
		int nameColor = entry.colorArgb == 0 ? COL_NAME : opaque(entry.colorArgb);
		g.text(font, font.plainSubstrByWidth(name, nameWidth(m)), r.x() + 28, r.y() + 6, nameColor);

		// One star, not two. The badge marking a vault as bookmarked is the same glyph as the
		// button that toggles it, so they are the same star: always drawn gold when bookmarked,
		// and drawn grey on hover when not, as the invitation to bookmark it.
		//
		// The pinned tile has none. Bookmarking it would answer a question nobody asked: it is
		// already at the top of the gallery in a section of its own, and the star's only effect is
		// to move a tile into a section this one is not in. mouseClicked skips the zone to match.
		if (!isEnder(entry) && (entry.bookmarked || hovered)) {
			TileLayout.Rect star = starZone(r);
			g.text(font, "★", star.x() + 2, star.y() + 2, entry.bookmarked ? COL_STAR : COL_STAR_OFF);
		}

		ItemStack hoveredStack = unseen
				? drawUnseenGrid(g, m, r, background, opts)
				: drawContentsGrid(g, m, r, entry, hovered, mouseX, mouseY, background, opts);

		if (hovered) {
			TileLayout.Rect zone = editZone(r);
			g.text(font, "✎", zone.x() + 3, zone.y() + 2, COL_PENCIL);
		}

		return hoveredStack;
	}

	/**
	 * {@code rows == 0 && contents == null} is the never-seen marker on {@link VaultEntry}.
	 *
	 * <p>Deliberately not "has no items": a vault that was opened and found empty has
	 * {@code contents} -- an array of empty slots, which is a real answer -- and is drawn as the
	 * ordinary empty grid it is. Only a vault nobody has ever opened gets the red treatment,
	 * because only that one has nothing to say.
	 */
	private static boolean isUnseen(VaultEntry entry) {
		return entry.rows == 0 && entry.contents == null;
	}

	/**
	 * Is this the pinned ender chest tile?
	 *
	 * <p>Asked of the resolved entry rather than of the layout's id, so drawing and hit-testing
	 * cannot answer it differently: both start from the entry {@code byIdOrEnder} handed back, and
	 * that method is what guarantees the sentinel is on it.
	 */
	private static boolean isEnder(VaultEntry entry) {
		return entry.id == VaultProfile.ENDER_ID;
	}

	private static int tileBackground(boolean unseen, boolean hovered) {
		if (unseen) {
			return hovered ? COL_TILE_BG_UNSEEN_HOVER : COL_TILE_BG_UNSEEN;
		}

		return hovered ? COL_TILE_BG_HOVER : COL_TILE_BG;
	}

	/**
	 * A tile's outline: the vault's own colour when it has one, the default grey when it does not,
	 * and white under the cursor either way -- a colour the player chose must not cost them the
	 * hover feedback, and no chosen colour can be brighter than white.
	 */
	private static int tileBorder(VaultEntry entry, boolean hovered) {
		if (hovered) {
			return COL_TILE_BORDER_HOVER;
		}

		return entry.colorArgb == 0 ? COL_TILE_BORDER : opaque(entry.colorArgb);
	}

	/**
	 * Forces the alpha byte on. A colour the player typed as {@code RRGGBB} is stored exactly as
	 * they typed it, which leaves alpha 0 -- and every fill and text call here takes ARGB, so
	 * drawing it unchanged would render nothing at all.
	 */
	private static int opaque(int argb) {
		return 0xFF000000 | argb;
	}

	/**
	 * The mini grid of a vault that has been seen. Returns the stack under the cursor, or empty
	 * when {@code tileHovered} is false -- a cell can only be under the cursor if its tile is,
	 * which also keeps a cell scrolled up behind the title bar from raising a tooltip for
	 * something the player cannot see.
	 */
	private ItemStack drawContentsGrid(GuiGraphicsExtractor g, TileLayout.Metrics m, TileLayout.Rect r,
			VaultEntry entry, boolean tileHovered, int mouseX, int mouseY, int background, FrameOptions opts) {
		// Decoding is cached but the wrapper is not, so this runs once per tile per frame.
		List<ItemStack> contents = ProfileManager.decodedContents(entry);

		int rows = Math.clamp(entry.rows, 0, TileLayout.GRID_ROWS);
		int cell = m.cell();
		int gridX = r.x() + TileLayout.GRID_X;
		int gridY = r.y() + TileLayout.GRID_Y;

		drawCells(g, gridX, gridY, cell, rows, 0, COL_SLOT, background, opts.flatGrid());

		ItemStack hoveredStack = ItemStack.EMPTY;
		Matrix3x2fStack pose = g.pose();

		// Hoisted: the query cannot change partway through a frame, and the cost of every cell
		// below is gated on it.
		boolean searching = SearchMatcher.isActive(query);

		// The hovered tile always gets its sprites: that is the one the player is looking at,
		// and the one whose tooltip names what the cursor is on.
		boolean sprites = opts.spritesEverywhere() || tileHovered;

		// Laid out by rows, but stopped at the stored length: a 5-slot hopper is one row with
		// five entries, so rows * 9 would read past the end of what was captured.
		int slots = Math.min(rows * TileLayout.GRID_COLS, contents.size());

		for (int i = 0; i < slots; i++) {
			ItemStack stack = contents.get(i);

			if (stack.isEmpty()) {
				continue;
			}

			int cx = gridX + (i % TileLayout.GRID_COLS) * cell;
			int cy = gridY + (i / TileLayout.GRID_COLS) * cell;

			// The stand-in for the glint the decode cache switched off: the slot itself, in a
			// colour. Under the sprite, so it costs one quad and hides nothing. isEnchanted, not
			// hasFoil -- the latter is exactly what the cache turned off.
			if (opts.enchantMarker() && stack.isEnchanted()) {
				g.fill(cx, cy, cx + cell - 1, cy + cell - 1, COL_SLOT_ENCHANTED);
			}

			if (sprites) {
				// Translate first, then scale: the item's x/y are transformed by the pose, so
				// passing screen coordinates in would land the sprite at that multiple of them.
				pose.pushMatrix();
				pose.translate(cx, cy);
				// The sprite fills its cell whatever size the cell is, so a larger setting really
				// does draw larger items rather than the same 12px item in more empty space.
				pose.scale(cell / ITEM_PX, cell / ITEM_PX);
				// No itemDecorations: vanilla's decoration layer draws the count at full size,
				// which is unreadable over a cell this small. drawCount below is the half-scale
				// replacement, and the hover tooltip carries the number regardless.
				g.item(stack, 0, 0);
				pose.popMatrix();
			} else {
				// A filled cell with no sprite: a lighter square, inset so the slot still reads
				// as a slot. Says "something is here" for the cost of one flat quad.
				g.fill(cx + 2, cy + 2, cx + cell - 3, cy + cell - 3, COL_SLOT_FILLED);
			}

			// After the item, so the digits land on top of the sprite rather than under it. A
			// single item says nothing worth the pixels, so only real stacks are labelled.
			if (opts.showCounts() && stack.getCount() > 1) {
				drawCount(g, cell, cx, cy, stack.getCount());
			}

			// Last of all, so a hit's outline is not covered by its own item and a miss dims the
			// count along with the sprite -- a bright number over a greyed-out cell would read as
			// the one thing on the tile still asking to be looked at.
			//
			// Empty cells are left alone on purpose: they hold nothing to match, and COL_SLOT is
			// already near-black, so dimming one would be a change nobody could see.
			//
			// The walk into a shulker box is behind the lazy supplier and behind the outer gate
			// both: it costs one component lookup for an item that is not a container, and nothing
			// whatsoever while the search box is empty.
			if (searching) {
				SearchMatcher.Hit hit = SearchMatcher.hit(query,
						() -> matchesQuery(stack),
						() -> ContainerSearch.anyMatch(stack, this::matchesQuery));

				if (hit == SearchMatcher.Hit.DIRECT) {
					g.outline(cx, cy, cell - 1, cell - 1, COL_SEARCH_HIT);
				} else if (hit == SearchMatcher.Hit.INSIDE) {
					g.outline(cx, cy, cell - 1, cell - 1, COL_SEARCH_HIT_INSIDE);
				} else if (hit == SearchMatcher.Hit.MISS) {
					g.fill(cx, cy, cx + cell - 1, cy + cell - 1, COL_SEARCH_MISS);
				}
			}

			if (tileHovered && new TileLayout.Rect(cx, cy, cell, cell).contains(mouseX, mouseY)) {
				hoveredStack = stack;
			}
		}

		return hoveredStack;
	}

	/**
	 * A cell's stack size, tucked into its bottom-right corner the way a real inventory slot wears
	 * it. Drawn inside the caller's scissor, so a count on a half-scrolled tile clips with its cell.
	 */
	private void drawCount(GuiGraphicsExtractor g, int cell, int cx, int cy, int count) {
		String text = String.valueOf(count);

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx + cell - 1, cy + cell - 1);
		pose.scale(COUNT_SCALE, COUNT_SCALE);
		// Offsets are pre-scale, so measuring the string at full size and stepping back by its own
		// width and height puts its bottom-right corner exactly on the point translated to --
		// which keeps "9" and "64" both hard against the cell corner instead of drifting apart.
		g.text(font, text, -font.width(text), -font.lineHeight, COL_COUNT);
		pose.popMatrix();
	}

	/**
	 * The empty cells of a grid: one block of cell colour with the gaps drawn back over it in the
	 * tile's own background. Fourteen quads for a full grid where a quad per cell was fifty-four,
	 * and every quad the GUI is handed is sorted and meshed again each frame, so a window of forty
	 * tiles is sixteen hundred fewer of them. Pixel-identical to the per-cell fills it replaced.
	 *
	 * @param rows      how many rows the grid has; nothing is drawn for none
	 * @param inset     how far each cell sits in from its pitch on every side -- 0 for the ordinary
	 *                  grid, 1 for the unseen one, whose cells were always drawn a pixel smaller
	 * @param cellColor the cells
	 * @param gapColor  the tile background the gaps show; the caller has already filled it
	 * @param flat      skip the gaps altogether: one block, no cells, for the player who would
	 *                  rather have the frames than the grid lines
	 */
	private static void drawCells(GuiGraphicsExtractor g, int gridX, int gridY, int cell, int rows, int inset,
			int cellColor, int gapColor, boolean flat) {
		if (rows <= 0) {
			return;
		}

		int w = TileLayout.GRID_COLS * cell - 1;
		int h = rows * cell - 1;
		g.fill(gridX + inset, gridY + inset, gridX + w, gridY + h, cellColor);

		if (flat) {
			return;
		}

		// A cell ends one pixel short of its pitch, and an inset cell starts one pixel late as
		// well, so the gap between two is 1 + inset wide and sits just before the pitch boundary.
		int gap = 1 + inset;

		for (int c = 1; c < TileLayout.GRID_COLS; c++) {
			int x = gridX + c * cell - 1;
			g.fill(x, gridY + inset, x + gap, gridY + h, gapColor);
		}

		for (int row = 1; row < rows; row++) {
			int y = gridY + row * cell - 1;
			g.fill(gridX + inset, y, gridX + w, y + gap, gapColor);
		}
	}

	/** Empty cells and a diagonal watermark for a vault nobody has opened yet. */
	private ItemStack drawUnseenGrid(GuiGraphicsExtractor g, TileLayout.Metrics m, TileLayout.Rect r, int background,
			FrameOptions opts) {
		int cell = m.cell();
		int gridX = r.x() + TileLayout.GRID_X;
		int gridY = r.y() + TileLayout.GRID_Y;

		drawCells(g, gridX, gridY, cell, TileLayout.GRID_ROWS, 1, COL_UNSEEN_CELL, background, opts.flatGrid());

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(r.x() + r.w() / 2f, gridY + TileLayout.GRID_ROWS * cell / 2f);
		// Radians. The degree-taking PoseStack idioms are gone in 26.2.
		pose.rotate((float) Math.toRadians(-20));
		g.text(font, WATERMARK, -font.width(WATERMARK) / 2, -4, COL_WATERMARK);
		pose.popMatrix();

		return ItemStack.EMPTY;
	}

	/** The "add a vault" tile: corner ticks and an oversized plus. */
	private void drawPlusTile(GuiGraphicsExtractor g, TileLayout.Rect r, boolean hovered) {
		g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), hovered ? COL_TILE_BG_HOVER : COL_TILE_BG);

		int border = hovered ? COL_TILE_BORDER_HOVER : COL_PLUS;
		int tick = 14;

		// Corner ticks rather than a solid outline, so it reads as a placeholder, not a vault.
		g.fill(r.x(), r.y(), r.x() + tick, r.y() + 1, border);
		g.fill(r.x(), r.y(), r.x() + 1, r.y() + tick, border);
		g.fill(r.x() + r.w() - tick, r.y(), r.x() + r.w(), r.y() + 1, border);
		g.fill(r.x() + r.w() - 1, r.y(), r.x() + r.w(), r.y() + tick, border);
		g.fill(r.x(), r.y() + r.h() - 1, r.x() + tick, r.y() + r.h(), border);
		g.fill(r.x(), r.y() + r.h() - tick, r.x() + 1, r.y() + r.h(), border);
		g.fill(r.x() + r.w() - tick, r.y() + r.h() - 1, r.x() + r.w(), r.y() + r.h(), border);
		g.fill(r.x() + r.w() - 1, r.y() + r.h() - tick, r.x() + r.w(), r.y() + r.h(), border);

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(r.x() + r.w() / 2f, r.y() + r.h() / 2f);
		pose.scale(2.0f, 2.0f);
		// Offsets are pre-scale, so halving them here centres the doubled glyph on the origin.
		g.text(font, "+", -font.width("+") / 2, -font.lineHeight / 2, border);
		pose.popMatrix();
	}

	/**
	 * Width the display name may occupy before it would run into the star or the pencil. Grows with
	 * the tile: the two corner zones stay 12px squares whatever size the cells are -- they are touch
	 * targets, not content -- so every pixel a wider tile gains goes to the name.
	 */
	private static int nameWidth(TileLayout.Metrics m) {
		// Name starts 28 in and the star's zone begins 26 from the right edge, so this leaves four
		// pixels of clearance. The brief's TILE_W - 56 would eat two of them.
		return m.tileW() - 58;
	}

	/**
	 * The icon stack for an entry, resolved once per distinct item id.
	 *
	 * <p>{@code BuiltInRegistries.ITEM} is a {@code DefaultedRegistry}, so its
	 * {@code getValue(Identifier)} answers an unknown id with {@code minecraft:air} rather than
	 * {@code null} -- a null check would never fire, and the tile would silently draw nothing.
	 * {@code containsKey} is the honest question, and it is not overridden by the defaulting
	 * subclass.
	 */
	private ItemStack iconFor(VaultEntry entry) {
		String id = entry.iconItemId == null ? "" : entry.iconItemId;
		return iconCache.computeIfAbsent(id, key -> {
			Identifier parsed = Identifier.tryParse(key);

			if (parsed == null || !BuiltInRegistries.ITEM.containsKey(parsed)) {
				return new ItemStack(Items.CHEST);
			}

			Item item = BuiltInRegistries.ITEM.getValue(parsed);
			return new ItemStack(item);
		});
	}

	/**
	 * The stack handed to the tooltip hook that preview mods listen on.
	 *
	 * <p>The stored stack itself unless a search is running and this box holds a match, in which
	 * case a marked copy -- see {@link ContainerSearch#markedForPeek}. Everything the gallery draws
	 * itself goes on using the real stack, so the mini grid, the text tooltip and the profile on
	 * disk are untouched by this.
	 */
	private ItemStack peekStack(ItemStack stack) {
		if (!SearchMatcher.isActive(query)) {
			return stack;
		}

		return ContainerSearch.markedForPeek(stack, this::matchesQuery);
	}

	/**
	 * Does this stack answer what is in the search box?
	 *
	 * <p>Only ever reached with a live query, which is what pays for it: the registry lookup and
	 * {@code getHoverName}, the two things here that allocate, cost nothing at all while the box is
	 * empty -- which is nearly always.
	 */
	private boolean matchesQuery(ItemStack stack) {
		return SearchMatcher.matches(query, idPath(stack.getItem()), stack.getHoverName().getString());
	}

	/**
	 * An item's registry path, from {@link #idPathCache}.
	 *
	 * <p>Unlike {@code iconFor}'s registry, this lookup goes the other way -- value to key -- so
	 * the defaulted-registry trap does not apply and a null really does mean "not registered". It
	 * cannot happen for an item that arrived by decoding a stored stack, but an empty path is a
	 * cheaper answer than a crash mid-frame if it ever does.
	 */
	private String idPath(Item item) {
		return idPathCache.computeIfAbsent(item, i -> {
			Identifier id = BuiltInRegistries.ITEM.getKey(i);
			return id == null ? "" : id.getPath();
		});
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseScrolled(double x, double y, double scrollXAmount, double scrollYAmount) {
		int max = Math.max(0, metrics().contentHeight(enderId(), favoriteIds(), normalIds(), width) - viewportHeight());
		scrollY = Math.clamp(scrollY - (int) (scrollYAmount * SCROLL_STEP), 0, max);
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		// Left button only, and never through the title bar the viewport is scissored beneath.
		// A press in the bar reaches the base class, which is what focuses the search box -- and
		// which is also why clicking into the box can never start a tile drag: pressedId is only
		// ever set past this branch, so mouseDragged and mouseReleased fall straight through.
		if (event.button() != 0 || my < TITLE_BAR_H) {
			return super.mouseClicked(event, doubleClick);
		}

		// A press in the gallery itself steps out of the search box, the way clicking away from a
		// text field does everywhere else. It has to be done here: every branch below returns
		// without reaching the base class, so nothing else would ever drop the focus -- and the
		// close keybind would stay swallowed by a box the player has visibly left.
		setFocused(null);

		for (TileLayout.Placed p : metrics().layout(enderId(), favoriteIds(), normalIds(), width, scrollY)) {
			TileLayout.Rect r = onScreen(p.rect());

			if (!r.contains(mx, my)) {
				continue;
			}

			if (p.entryId() == TileLayout.PLUS_ID) {
				VaultEntry created = ProfileManager.current().createNext();
				ProfileManager.saveCurrent();
				minecraft.gui.setScreen(new EditVaultScreen(created.id));
				return true;
			}

			VaultEntry entry = ProfileManager.current().byIdOrEnder(p.entryId());

			if (entry == null) {
				// Laid out from the same profile a moment ago, so this means it vanished
				// underneath us. Swallow the click rather than acting on the wrong vault.
				return true;
			}

			// Both corner zones are tested before the tile body, so neither runs the vault's
			// command. The star toggles in place: the tile moves between the bookmarked and
			// normal sections on the next frame by itself, because the layout is derived from
			// the profile every time it is drawn.
			//
			// The pinned tile has no star to test for -- see drawVaultTile -- so that corner is
			// part of its body and opens the ender chest like the rest of it.
			if (!isEnder(entry) && starZone(r).contains(mx, my)) {
				entry.bookmarked = !entry.bookmarked;
				ProfileManager.saveCurrent();
				return true;
			}

			if (editZone(r).contains(mx, my)) {
				minecraft.gui.setScreen(new EditVaultScreen(entry.id));
				return true;
			}

			// Numeric mode -- and custom mode with the lock on -- is untouched by any of the drag
			// machinery: the command runs on the press, exactly as it always has, and pressedId
			// stays NO_PRESS so mouseDragged and mouseReleased below fall straight through to the
			// base class. dragEnabled is the one place those two settings are read together.
			//
			// So is the pinned tile, in either mode. It is the only tile in its section, so there
			// is nowhere to drag it to and no order it could take part in -- and returning here is
			// what keeps it out of pressedId, which every part of the drag hangs off.
			if (isEnder(entry) || !ProfileManager.current().dragEnabled()) {
				runVault(entry);
				return true;
			}

			// Custom mode, unlocked: this press might be the start of a drag, so nothing happens
			// until the button comes up. This is the only place pressedId is set -- see its field
			// comment.
			pressedId = entry.id;
			pressX = mx;
			pressY = my;
			dragX = mx;
			dragY = my;
			grabOffsetX = (int) (mx - r.x());
			grabOffsetY = (int) (my - r.y());
			dragging = false;
			return true;
		}

		return super.mouseClicked(event, doubleClick);
	}

	/**
	 * Tracks the carried tile.
	 *
	 * <p>The event carries the cursor's current position -- confirmed against
	 * {@code MouseHandler.handleAccumulatedMovement}, which builds it from the scaled window
	 * coordinates and passes the accumulated deltas separately -- so the two delta arguments are
	 * not needed here and are only forwarded when this is not our drag.
	 */
	@Override
	public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
		if (pressedId == NO_PRESS || event.button() != 0) {
			return super.mouseDragged(event, deltaX, deltaY);
		}

		dragX = event.x();
		dragY = event.y();
		dragging = dragging || beyondSlop(dragX, dragY);
		return true;
	}

	/**
	 * Ends the press: a click runs the vault, a drag drops it.
	 *
	 * <p>Only reachable with a press in flight, which only custom mode can create. Note that the
	 * release is delivered to whatever screen is current, so a press that opened the editor never
	 * arrives here at all.
	 */
	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (pressedId == NO_PRESS || event.button() != 0) {
			return super.mouseReleased(event);
		}

		int id = pressedId;
		// The sticky flag or the release point, whichever says drag. They cannot disagree in
		// practice -- every movement raises mouseDragged -- but a click must never be decided by
		// a callback that might not have run.
		boolean wasDrag = dragging || beyondSlop(event.x(), event.y());
		clearDrag();

		VaultEntry entry = ProfileManager.current().byId(id);

		if (entry == null) {
			// Deleted underneath the press. Swallow it rather than act on the wrong vault.
			return true;
		}

		if (wasDrag) {
			drop(entry, event.x(), event.y());
		} else {
			runVault(entry);
		}

		return true;
	}

	/** Has the cursor left the slop circle around the press? Squared, so no square root. */
	private boolean beyondSlop(double x, double y) {
		double dx = x - pressX;
		double dy = y - pressY;
		return dx * dx + dy * dy > (double) DRAG_SLOP * DRAG_SLOP;
	}

	private void clearDrag() {
		pressedId = NO_PRESS;
		dragging = false;
	}

	/** One section's laid-out tiles, and the slot within them a release would land in. */
	private record Slot(List<TileLayout.Placed> section, int index) {
		/** Past the last tile. There is no tile at this index -- callers read it as "the end". */
		boolean atEnd() {
			return index == section.size();
		}
	}

	/**
	 * Where releasing at {@code (mx, my)} would land the carried tile, or null when releasing
	 * there would do nothing.
	 *
	 * <p>Both the insertion bar and the drop go through here, so what the player is shown and what
	 * they get are the same decision rather than two copies of it that could drift.
	 *
	 * <p>Nothing lands within the title bar. The tiles are scissored to below it, so there is no
	 * gap up there to drop between -- and without this the band test would read the bar as being
	 * above the "Vaults" heading and quietly reorder a <em>bookmarked</em> tile on release. A
	 * normal tile already fell out of that same test; this makes the two agree.
	 *
	 * <p>Within the dragged tile's own section only. A bookmarked vault dropped among the normal
	 * ones is not a request to un-bookmark it -- the star is how that is asked -- so a
	 * cross-section drop returns null, and the bar stops being drawn the moment the cursor crosses
	 * the boundary, which puts the refusal on screen before the button comes up.
	 */
	private Slot slotAt(VaultEntry dragged, double mx, double my) {
		if (my < TITLE_BAR_H) {
			return null;
		}

		List<TileLayout.Placed> section = sectionTiles(dragged.bookmarked);

		if (section.isEmpty() || overFavorites(my) != dragged.bookmarked) {
			return null;
		}

		return new Slot(section, TileLayout.insertionIndex(section, mx, my - TITLE_BAR_H));
	}

	/**
	 * Lands a dragged tile in the slot under the cursor, or leaves everything alone when there is
	 * no slot there; see {@link #slotAt}.
	 *
	 * <p>The end slot is passed on as {@link #DROP_AT_END}, which moves the vault to the end of
	 * the profile's whole order rather than of its section. For the normal section those are the
	 * same place. For the bookmarked one it is still last among the bookmarked vaults, since the
	 * sections are filtered out of that one order -- it simply also sits behind the normal ones in
	 * an ordering nobody sees while it stays bookmarked.
	 */
	private void drop(VaultEntry entry, double mx, double my) {
		Slot slot = slotAt(entry, mx, my);

		if (slot == null) {
			return;
		}

		int targetId = slot.atEnd() ? DROP_AT_END : slot.section().get(slot.index()).entryId();

		ProfileManager.current().moveBefore(entry.id, targetId);
		ProfileManager.saveCurrent();
	}

	/** Closes the gallery and sends the vault's command, so the container opens over the world. */
	private void runVault(VaultEntry entry) {
		// Sent exactly as stored, with no reduction of any kind. The stored form is already the
		// wire form -- CommandMatcher.forSending ran once, when the command was typed into the
		// editor -- and running it again here would eat a second slash, sending "set stone" for a
		// vault whose command the player wrote as "//set stone". The trim is only for a command
		// hand-edited into the JSON.
		String command = entry.command == null ? "" : entry.command.trim();

		onClose();

		// A blank command would reach Brigadier as an empty parse and just error at the player.
		if (command.isEmpty()) {
			return;
		}

		ClientPacketListener connection = minecraft.getConnection();

		if (connection != null) {
			// This takes the command without the chat slash, exactly as vanilla's chat screen
			// calls it: it passes input.substring(1). So a stored "/set stone" is the right
			// argument for what the player types as "//set stone".
			connection.sendCommand(command);
		}
	}

	/**
	 * The gallery's own keys, and the one rule that has to come before them.
	 *
	 * <p>With the search box focused every key belongs to the box, checked first and without
	 * exception. The close keybind especially: its default binding is the grave key, a printable
	 * character, so without this the player typing "`" into the box would find the gallery shut
	 * instead of the character typed -- and any key they rebind it to would do the same.
	 */
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (searchBox != null && searchBox.isFocused()) {
			// Escape is handled here rather than left to the base class, which closes the screen on
			// it before the focused widget is ever offered it (Screen.keyPressed tests isEscape
			// first, then dispatches). So one press empties the box and steps out of it; a second,
			// with nothing focused, falls through below and closes the gallery as it always has.
			if (event.isEscape()) {
				clearSearch();
				return true;
			}

			return super.keyPressed(event);
		}

		if (PvoClient.KEY_OPEN != null) {
			InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(PvoClient.KEY_OPEN);

			// Compared as whole keys, not raw values: a key bound to a mouse button or a
			// scancode carries a number that could collide with an unrelated keysym.
			if (bound != null && !InputConstants.UNKNOWN.equals(bound) && bound.equals(InputConstants.getKey(event))) {
				onClose();
				return true;
			}
		}

		return super.keyPressed(event);
	}

	/** Empties the search box and steps out of it, leaving the gallery showing everything again. */
	private void clearSearch() {
		// Through the widget rather than by assigning the field: setValue runs the responder, which
		// is what writes query. Setting one without the other would leave the box and the filter
		// disagreeing about what is being searched for.
		searchBox.setValue("");
		setFocused(null);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
