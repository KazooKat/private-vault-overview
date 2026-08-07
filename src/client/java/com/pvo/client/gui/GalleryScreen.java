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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

	/** 12/16 -- an item's natural 16px shrunk to one {@link TileLayout#CELL}. */
	private static final float ITEM_SCALE = 0.75f;

	/**
	 * Stack counts are drawn at half size: "64" is 12px wide at full scale, which is the whole
	 * cell. Halved it takes six, so two digits sit in the corner without covering the item.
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
	private static final int COL_PLUS = 0xFF9A9A9A;

	/** White, and drawn with the font's shadow, because the digits sit on top of item sprites. */
	private static final int COL_COUNT = 0xFFFFFFFF;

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

	private int scrollY;

	public GalleryScreen() {
		super(Component.literal("Vaults"));
	}

	// ---------------------------------------------------------------- layout

	/**
	 * Builds the title bar's Settings button.
	 *
	 * <p>A real widget rather than another hand-tested zone, unlike the tiles': it sits in the
	 * title bar, outside the scissored viewport the tile hit-testing is written against, and
	 * {@link #mouseClicked} hands everything above {@link #TITLE_BAR_H} straight to the base class
	 * for exactly that reason.
	 *
	 * <p>The word, not a gear glyph. The tiles lean on ★, ✎ and + because each sits where its
	 * meaning is obvious; a lone ⚙ in a bar has no such context and would read as tofu if the font
	 * ever missed it, which is the house call made elsewhere in this mod.
	 */
	@Override
	protected void init() {
		addRenderableWidget(Button.builder(Component.literal("Settings"), b -> openSettings())
				.bounds(width - SETTINGS_W - TileLayout.GAP, 0, SETTINGS_W, TITLE_BAR_H)
				.build());
	}

	private void openSettings() {
		minecraft.gui.setScreen(new SettingsScreen());
	}

	/** Bookmarked ids in numeric order; the rest keep the profile's own order. */
	private List<Integer> favoriteIds() {
		List<Integer> ids = new ArrayList<>();

		for (VaultEntry e : ProfileManager.current().entries) {
			if (e.bookmarked) {
				ids.add(e.id);
			}
		}

		Collections.sort(ids);
		return ids;
	}

	private List<Integer> normalIds() {
		List<Integer> ids = new ArrayList<>();

		for (VaultEntry e : ProfileManager.current().entries) {
			if (!e.bookmarked) {
				ids.add(e.id);
			}
		}

		return ids;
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
	private void clampScroll(List<Integer> favorites, List<Integer> normals) {
		int max = Math.max(0, TileLayout.contentHeight(favorites, normals, width) - viewportHeight());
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

		clampScroll(favorites, normals);

		boolean showCounts = profile.showStackNumbers || leftShiftDown();

		// The bar is filled before the widgets are drawn, not after. super.extractRenderState is
		// what draws registered widgets, so the Settings button sitting in this bar would be
		// painted over by a background filled afterwards -- the order here is the z-order.
		g.fill(0, 0, width, TITLE_BAR_H, COL_TITLE_BAR);

		super.extractRenderState(g, mouseX, mouseY, a);

		g.text(font, getTitle(), TileLayout.GAP, 6, COL_TITLE_TEXT);

		// The stack under the cursor, if any. Resolved inside the scissor but shown after it,
		// so the tooltip is not clipped to the viewport it was found in.
		ItemStack hoveredStack = ItemStack.EMPTY;

		g.enableScissor(0, TITLE_BAR_H, width, height);

		try {
			for (TileLayout.Section s : TileLayout.sections(favorites, normals, width, scrollY)) {
				g.text(font, s.label(), s.x(), s.y() + TITLE_BAR_H + 5, COL_SECTION);
			}

			for (TileLayout.Placed p : TileLayout.layout(favorites, normals, width, scrollY)) {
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

				VaultEntry entry = profile.byId(p.entryId());

				if (entry == null) {
					continue;
				}

				ItemStack cellStack = drawVaultTile(g, r, entry, hovered, mouseX, mouseY, showCounts);

				if (!cellStack.isEmpty()) {
					hoveredStack = cellStack;
				}
			}
		} finally {
			// Balanced even if a tile throws: an unbalanced scissor breaks every later screen.
			g.disableScissor();
		}

		if (!hoveredStack.isEmpty()) {
			g.setTooltipForNextFrame(font, countedTooltip(hoveredStack), hoveredStack.getTooltipImage(),
					mouseX, mouseY, hoveredStack.get(DataComponents.TOOLTIP_STYLE));
		}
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
		return lines;
	}

	/**
	 * Draws one vault tile.
	 *
	 * @param showCounts whether cells should carry their stack size, decided once for the frame
	 * @return the stack under the cursor, or {@link ItemStack#EMPTY} if the cursor is elsewhere
	 */
	private ItemStack drawVaultTile(GuiGraphicsExtractor g, TileLayout.Rect r, VaultEntry entry, boolean hovered,
			int mouseX, int mouseY, boolean showCounts) {
		boolean unseen = isUnseen(entry);

		g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), tileBackground(unseen, hovered));
		g.outline(r.x(), r.y(), r.w(), r.h(), tileBorder(entry, hovered));

		g.item(iconFor(entry), r.x() + 8, r.y() + 2);

		// Truncated to stop short of the star and pencil, both of which sit further right.
		String name = entry.displayName == null ? "" : entry.displayName;
		int nameColor = entry.colorArgb == 0 ? COL_NAME : opaque(entry.colorArgb);
		g.text(font, font.plainSubstrByWidth(name, nameWidth()), r.x() + 28, r.y() + 6, nameColor);

		// One star, not two. The badge marking a vault as bookmarked is the same glyph as the
		// button that toggles it, so they are the same star: always drawn gold when bookmarked,
		// and drawn grey on hover when not, as the invitation to bookmark it.
		if (entry.bookmarked || hovered) {
			TileLayout.Rect star = starZone(r);
			g.text(font, "★", star.x() + 2, star.y() + 2, entry.bookmarked ? COL_STAR : COL_STAR_OFF);
		}

		ItemStack hoveredStack = unseen
				? drawUnseenGrid(g, r)
				: drawContentsGrid(g, r, entry, hovered, mouseX, mouseY, showCounts);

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
	private ItemStack drawContentsGrid(GuiGraphicsExtractor g, TileLayout.Rect r, VaultEntry entry,
			boolean tileHovered, int mouseX, int mouseY, boolean showCounts) {
		// Decoding is cached but the wrapper is not, so this runs once per tile per frame.
		List<ItemStack> contents = ProfileManager.decodedContents(entry);

		int rows = Math.clamp(entry.rows, 0, TileLayout.GRID_ROWS);
		int gridX = r.x() + TileLayout.GRID_X;
		int gridY = r.y() + TileLayout.GRID_Y;

		ItemStack hoveredStack = ItemStack.EMPTY;
		Matrix3x2fStack pose = g.pose();

		// Laid out by rows, but stopped at the stored length: a 5-slot hopper is one row with
		// five entries, so rows * 9 would read past the end of what was captured.
		int slots = Math.min(rows * TileLayout.GRID_COLS, contents.size());

		for (int i = 0; i < rows * TileLayout.GRID_COLS; i++) {
			int cx = gridX + (i % TileLayout.GRID_COLS) * TileLayout.CELL;
			int cy = gridY + (i / TileLayout.GRID_COLS) * TileLayout.CELL;

			g.fill(cx, cy, cx + TileLayout.CELL - 1, cy + TileLayout.CELL - 1, COL_SLOT);

			if (i >= slots) {
				continue;
			}

			ItemStack stack = contents.get(i);

			if (stack.isEmpty()) {
				continue;
			}

			// Translate first, then scale: the item's x/y are transformed by the pose, so
			// passing screen coordinates under a 0.75 scale would land it at 0.75x those.
			pose.pushMatrix();
			pose.translate(cx, cy);
			pose.scale(ITEM_SCALE, ITEM_SCALE);
			// No itemDecorations: vanilla's decoration layer draws the count at full size, which
			// is unreadable over a 12px cell. drawCount below is the half-scale replacement, and
			// the hover tooltip carries the number regardless.
			g.item(stack, 0, 0);
			pose.popMatrix();

			// After the item, so the digits land on top of the sprite rather than under it. A
			// single item says nothing worth the pixels, so only real stacks are labelled.
			if (showCounts && stack.getCount() > 1) {
				drawCount(g, cx, cy, stack.getCount());
			}

			if (tileHovered && new TileLayout.Rect(cx, cy, TileLayout.CELL, TileLayout.CELL).contains(mouseX, mouseY)) {
				hoveredStack = stack;
			}
		}

		return hoveredStack;
	}

	/**
	 * A cell's stack size, tucked into its bottom-right corner the way a real inventory slot wears
	 * it. Drawn inside the caller's scissor, so a count on a half-scrolled tile clips with its cell.
	 */
	private void drawCount(GuiGraphicsExtractor g, int cx, int cy, int count) {
		String text = String.valueOf(count);

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx + TileLayout.CELL - 1, cy + TileLayout.CELL - 1);
		pose.scale(COUNT_SCALE, COUNT_SCALE);
		// Offsets are pre-scale, so measuring the string at full size and stepping back by its own
		// width and height puts its bottom-right corner exactly on the point translated to --
		// which keeps "9" and "64" both hard against the cell corner instead of drifting apart.
		g.text(font, text, -font.width(text), -font.lineHeight, COL_COUNT);
		pose.popMatrix();
	}

	/** Empty cells and a diagonal watermark for a vault nobody has opened yet. */
	private ItemStack drawUnseenGrid(GuiGraphicsExtractor g, TileLayout.Rect r) {
		int gridX = r.x() + TileLayout.GRID_X;
		int gridY = r.y() + TileLayout.GRID_Y;

		for (int i = 0; i < TileLayout.GRID_ROWS * TileLayout.GRID_COLS; i++) {
			int cx = gridX + (i % TileLayout.GRID_COLS) * TileLayout.CELL;
			int cy = gridY + (i / TileLayout.GRID_COLS) * TileLayout.CELL;
			g.fill(cx + 1, cy + 1, cx + TileLayout.CELL - 1, cy + TileLayout.CELL - 1, COL_UNSEEN_CELL);
		}

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(r.x() + r.w() / 2f, gridY + TileLayout.GRID_ROWS * TileLayout.CELL / 2f);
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

	/** Width the display name may occupy before it would run into the star or the pencil. */
	private static int nameWidth() {
		// Name starts 28 in and the star's zone begins 26 from the right edge, so this leaves four
		// pixels of clearance. The brief's TILE_W - 56 would eat two of them.
		return TileLayout.TILE_W - 58;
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

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseScrolled(double x, double y, double scrollXAmount, double scrollYAmount) {
		int max = Math.max(0, TileLayout.contentHeight(favoriteIds(), normalIds(), width) - viewportHeight());
		scrollY = Math.clamp(scrollY - (int) (scrollYAmount * SCROLL_STEP), 0, max);
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		// Left button only, and never through the title bar the viewport is scissored beneath.
		if (event.button() != 0 || my < TITLE_BAR_H) {
			return super.mouseClicked(event, doubleClick);
		}

		for (TileLayout.Placed p : TileLayout.layout(favoriteIds(), normalIds(), width, scrollY)) {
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

			VaultEntry entry = ProfileManager.current().byId(p.entryId());

			if (entry == null) {
				// Laid out from the same profile a moment ago, so this means it vanished
				// underneath us. Swallow the click rather than acting on the wrong vault.
				return true;
			}

			// Both corner zones are tested before the tile body, so neither runs the vault's
			// command. The star toggles in place: the tile moves between the bookmarked and
			// normal sections on the next frame by itself, because the layout is derived from
			// the profile every time it is drawn.
			if (starZone(r).contains(mx, my)) {
				entry.bookmarked = !entry.bookmarked;
				ProfileManager.saveCurrent();
				return true;
			}

			if (editZone(r).contains(mx, my)) {
				minecraft.gui.setScreen(new EditVaultScreen(entry.id));
				return true;
			}

			runVault(entry);
			return true;
		}

		return super.mouseClicked(event, doubleClick);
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

	@Override
	public boolean keyPressed(KeyEvent event) {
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

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
