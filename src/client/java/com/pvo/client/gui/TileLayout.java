package com.pvo.client.gui;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the gallery's vault tiles go. Pure geometry: no Minecraft types, so the arithmetic that
 * decides what the player can click is unit testable on a bare JVM -- the same split the data
 * package draws between {@code VaultEntry} and {@code ProfileManager}.
 *
 * <p>Coordinates are <em>content space</em>: y grows downward from the top of the scrollable
 * content, already shifted by {@code scrollY}. The caller adds the viewport's own screen offset,
 * so this class never needs to know where the title bar ends.
 *
 * <p>The layout is parametrised on one number, the mini cell's pitch: see {@link Metrics}. The
 * static entry points here are that layout at {@link #CELL}, which is the size the gallery shipped
 * with and the one every constant below describes.
 */
public final class TileLayout {
	/** One mini inventory slot. Pitch and size both -- the cells butt up against each other. */
	public static final int CELL = 12;

	/** Columns in the mini grid -- one container row. */
	public static final int GRID_COLS = 9;

	/**
	 * Rows the mini grid has room to draw. A double chest is exactly this tall; anything deeper
	 * is drawn truncated rather than allowed to spill past the tile's bottom edge.
	 */
	public static final int GRID_ROWS = 6;

	/**
	 * Top-left of the mini item grid, relative to the tile's own origin. Fixed pixels at every
	 * cell size: {@link #GRID_X} is the side padding the grid sits inside, and {@link #GRID_Y}
	 * clears the header band, which holds a 16px icon and a line of text and so does not scale
	 * with the cells.
	 */
	public static final int GRID_X = 8;
	public static final int GRID_Y = 20;

	/** The strip of tile left below the grid's last row. Fixed, for the reason {@link #GRID_Y} is. */
	public static final int GRID_BOTTOM_PAD = 4;

	/** {@link #GRID_X} of padding either side of nine {@link #CELL}px cells. */
	public static final int TILE_W = GRID_X * 2 + GRID_COLS * CELL;

	/** The header band, a six-row mini grid at {@link #CELL}px, and {@link #GRID_BOTTOM_PAD} below it. */
	public static final int TILE_H = GRID_Y + GRID_ROWS * CELL + GRID_BOTTOM_PAD;

	/** Between tiles, and the margin before the first column. */
	public static final int GAP = 8;

	/** Height of the "★ Bookmarked" / "Vaults" row that introduces a section. */
	public static final int SECTION_LABEL_H = 18;

	/** The entry id carried by the "add a vault" tile, which stands for no entry at all. */
	public static final int PLUS_ID = -1;

	public static final String FAVORITES_LABEL = "★ Bookmarked";
	public static final String NORMALS_LABEL = "Vaults";

	/** The layout at {@link #CELL}, which is what every static entry point below runs. */
	public static final Metrics DEFAULT = new Metrics(CELL);

	private TileLayout() {
	}

	/** A rectangle in content space. */
	public record Rect(int x, int y, int w, int h) {
		/**
		 * Half-open on both axes, so tiles laid out edge to edge could never both claim one
		 * pixel. The gallery's tiles are gapped and cannot overlap anyway, but its mini cells do
		 * touch, and they hit-test through here too.
		 */
		public boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	/** One tile's placement. {@code entryId == } {@link #PLUS_ID} is the "add a vault" tile. */
	public record Placed(int entryId, Rect rect) {
	}

	/** A section heading and where to draw it. */
	public record Section(String label, int x, int y) {
	}

	/**
	 * The whole layout, sized to one mini cell pitch.
	 *
	 * <p>One number, because that is genuinely all that varies: only the spans measured in cells
	 * scale, and everything else -- the header band, the paddings, the gap between tiles, the
	 * section heading -- is drawing a 16px icon or a line of text and stays the size it was. So a
	 * tile is nine cells wide inside its fixed side padding and six cells tall below its fixed
	 * header, and nothing else here has to be told what size the tiles are.
	 *
	 * <p>Takes whatever it is given rather than validating. The pitches actually reachable are
	 * fixed by {@code VaultProfile.effectiveTileCell}, which is where a hand-edited file's nonsense
	 * is turned back into a size this mod draws -- one clamp, at the read, rather than one here as
	 * well that could disagree with it.
	 */
	public record Metrics(int cell) {
		public int tileW() {
			return GRID_X * 2 + GRID_COLS * cell;
		}

		public int tileH() {
			return GRID_Y + GRID_ROWS * cell + GRID_BOTTOM_PAD;
		}

		/**
		 * How many tile columns fit across {@code viewW}.
		 *
		 * <p>Never less than one: a viewport too narrow for a single tile still has to place them
		 * somewhere, and returning zero here would divide by zero in the row arithmetic below.
		 * Larger cells make wider tiles, so the same window holds fewer of them -- which is the
		 * setting doing its job, not a wrap bug.
		 */
		public int columns(int viewW) {
			return Math.max(1, (viewW - GAP) / (tileW() + GAP));
		}

		/**
		 * Every tile, in draw and hit-test order: the pinned tile first, then bookmarked vaults,
		 * then the rest, then the "+" tile last.
		 *
		 * @param enderId     the pinned ender chest tile's id, or {@code null} when it is switched
		 *                    off. A single id rather than a list, because there is one pinned tile
		 *                    by definition and a list could be handed two
		 * @param favoriteIds bookmarked entry ids, in the order they should appear
		 * @param normalIds   the remaining entry ids, in the order they should appear
		 * @param viewW       width of the scrollable viewport
		 * @param scrollY     how far the content is scrolled down; subtracted from every y
		 */
		public List<Placed> layout(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW,
				int scrollY) {
			List<Placed> tiles = new ArrayList<>();
			walk(enderId, favoriteIds, normalIds, viewW, scrollY, tiles, null);
			return tiles;
		}

		/** The section headings for the same layout, positioned to match {@link #layout}. */
		public List<Section> sections(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW,
				int scrollY) {
			List<Section> sections = new ArrayList<>();
			walk(enderId, favoriteIds, normalIds, viewW, scrollY, null, sections);
			return sections;
		}

		/**
		 * Total height of the content, used to clamp scrolling. Measured unscrolled, since how far
		 * the player has scrolled cannot change how much there is to scroll through.
		 */
		public int contentHeight(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW) {
			return walk(enderId, favoriteIds, normalIds, viewW, 0, null, null);
		}

		/**
		 * The single pass that defines the layout. {@link #layout}, {@link #sections} and
		 * {@link #contentHeight} all run it and keep different parts of the answer, so the three can
		 * never disagree about where a tile is -- a tile drawn somewhere its hit test does not cover
		 * is the exact bug this shape rules out.
		 *
		 * @return the content height
		 */
		private int walk(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW, int scrollY,
				List<Placed> tilesOut, List<Section> sectionsOut) {
			int cols = columns(viewW);
			int y = 0;

			// The pinned ender chest tile lives in the bookmarked section, flush against the right
			// edge of its first row -- in line with the bookmarks but not one of them: it is not in
			// favoriteIds, so nothing that walks that list (dragging, reordering) ever sees it. The
			// section shows whenever either has something to put in it, and keeps the bookmarked
			// label: one tile pinned to the far end does not rename the row.
			boolean showFavorites = enderId != null || (favoriteIds != null && !favoriteIds.isEmpty());

			if (showFavorites) {
				if (sectionsOut != null) {
					sectionsOut.add(new Section(FAVORITES_LABEL, GAP, y - scrollY));
				}

				y += SECTION_LABEL_H;

				if (enderId == null) {
					y = placeRow(favoriteIds, null, cols, y, scrollY, tilesOut);
				} else {
					int tileW = tileW();
					int tileH = tileH();

					// Clamped to the margin rather than allowed off the left edge: a window
					// narrower than one tile still has to put the tile somewhere clickable, the
					// same reason columns() never answers zero.
					int enderX = Math.max(GAP, viewW - GAP - tileW);

					if (tilesOut != null) {
						tilesOut.add(new Placed(enderId, new Rect(enderX, y - scrollY, tileW, tileH)));
					}

					// How many bookmarks share the row: each needs its own pitch plus a full GAP
					// clear of the pinned tile. Zero when the window is too narrow for even one,
					// which includes every case where enderX was clamped above.
					int cap = enderX >= tileW + 2 * GAP ? (enderX - tileW - 2 * GAP) / (tileW + GAP) + 1 : 0;

					List<Integer> favs = favoriteIds == null ? List.of() : favoriteIds;
					List<Integer> first = favs.subList(0, Math.min(cap, favs.size()));
					List<Integer> rest = favs.subList(first.size(), favs.size());

					// first.size() <= cap <= cols, so this row never wraps; the pinned tile
					// guarantees the row exists even when it is empty.
					placeRow(first, null, cols, y, scrollY, tilesOut);
					y += tileH + GAP;
					y = placeRow(rest, null, cols, y, scrollY, tilesOut);
				}
			}

			// The normal section always has content, because the "+" tile lives at the end of it.
			if (sectionsOut != null) {
				sectionsOut.add(new Section(NORMALS_LABEL, GAP, y - scrollY));
			}

			y += SECTION_LABEL_H;
			y = placeRow(normalIds, PLUS_ID, cols, y, scrollY, tilesOut);

			// A trailing gap so the last row does not sit flush against the bottom edge.
			return y + GAP;
		}

		/**
		 * Places {@code ids} -- and {@code trailingId} after them, when non-null -- as a wrapped
		 * grid starting at content y {@code top}, and returns the y just past the last row.
		 */
		private int placeRow(List<Integer> ids, Integer trailingId, int cols, int top, int scrollY,
				List<Placed> tilesOut) {
			List<Integer> all = new ArrayList<>();

			if (ids != null) {
				all.addAll(ids);
			}

			if (trailingId != null) {
				all.add(trailingId);
			}

			int tileW = tileW();
			int tileH = tileH();

			for (int i = 0; i < all.size(); i++) {
				int col = i % cols;
				int row = i / cols;
				int x = GAP + col * (tileW + GAP);
				int tileY = top + row * (tileH + GAP);

				if (tilesOut != null) {
					tilesOut.add(new Placed(all.get(i), new Rect(x, tileY - scrollY, tileW, tileH)));
				}
			}

			if (all.isEmpty()) {
				return top;
			}

			int rows = (all.size() + cols - 1) / cols;
			return top + rows * (tileH + GAP);
		}
	}

	/** The layout at {@code cell} pixels per mini cell. */
	public static Metrics of(int cell) {
		return cell == CELL ? DEFAULT : new Metrics(cell);
	}

	/** {@link Metrics#columns} at {@link #CELL}. */
	public static int columns(int viewW) {
		return DEFAULT.columns(viewW);
	}

	/** {@link Metrics#layout} at {@link #CELL}. */
	public static List<Placed> layout(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW,
			int scrollY) {
		return DEFAULT.layout(enderId, favoriteIds, normalIds, viewW, scrollY);
	}

	/** {@link Metrics#sections} at {@link #CELL}. */
	public static List<Section> sections(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW,
			int scrollY) {
		return DEFAULT.sections(enderId, favoriteIds, normalIds, viewW, scrollY);
	}

	/** {@link Metrics#contentHeight} at {@link #CELL}. */
	public static int contentHeight(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW) {
		return DEFAULT.contentHeight(enderId, favoriteIds, normalIds, viewW);
	}

	/**
	 * Which slot a tile dragged to {@code (mx, my)} would drop into.
	 *
	 * <p>Static, and not a {@link Metrics} method: it reads the rectangles it is handed and nothing
	 * else, so it is right at every cell size without being told which one produced them.
	 *
	 * <p>{@code placed} is one section's tiles, already laid out, in their display order; the
	 * cursor is in the same content space they are. The answer is an index into that list: 0 for
	 * "before the first tile", {@code placed.size()} for "after the last". Callers turn it into the
	 * id to land in front of, which is what {@code VaultProfile.moveBefore} takes.
	 *
	 * <p>The rule is <em>row first, then column</em>: pick the row the cursor is in (the nearest one
	 * when it is in the gap between two), then within that row alone take the nearest tile by centre
	 * and the half of it the cursor is on. Working within one row means a cursor in the gap between
	 * two tiles -- or off the right-hand end of a row -- still has an answer, and that answer is the
	 * same from either side of the gap: past A's centre and before B's centre are the same slot.
	 * Two tiles equally near resolve to the earlier one, so nothing depends on iteration luck.
	 *
	 * <p>The row has to be resolved first rather than just taking the nearest centre outright.
	 * Straight-line distance across the whole list gets the commonest drop of all wrong: beside a
	 * short last row -- three columns, a fourth tile alone underneath -- a tile in the row
	 * <em>above</em> is nearer as the crow flies from about a third of a tile past that tile's right
	 * edge, so "drop it on the end" would land in the middle of the row above instead.
	 *
	 * <p>One rule sits outside the row logic: a cursor below every row is the end slot. Nearest-row
	 * would answer a drop under the left-hand column with "before the last row's first tile", and
	 * letting go past the bottom of a section means the end of it.
	 */
	public static int insertionIndex(List<Placed> placed, double mx, double my) {
		if (placed.isEmpty()) {
			return 0;
		}

		int bottom = Integer.MIN_VALUE;

		for (Placed p : placed) {
			bottom = Math.max(bottom, p.rect().y() + p.rect().h());
		}

		if (my >= bottom) {
			return placed.size();
		}

		int rowStart = nearestRowStart(placed, my);
		int rowEnd = rowStart;

		while (rowEnd + 1 < placed.size()
				&& placed.get(rowEnd + 1).rect().y() == placed.get(rowStart).rect().y()) {
			rowEnd++;
		}

		int nearest = rowStart;
		double nearestDistance = Double.MAX_VALUE;

		// Horizontal distance alone: every tile in a row shares a y, so the vertical term would be
		// the same constant for all of them.
		for (int i = rowStart; i <= rowEnd; i++) {
			Rect r = placed.get(i).rect();
			double distance = Math.abs(mx - (r.x() + r.w() / 2.0));

			if (distance < nearestDistance) {
				nearestDistance = distance;
				nearest = i;
			}
		}

		Rect r = placed.get(nearest).rect();
		return mx < r.x() + r.w() / 2.0 ? nearest : nearest + 1;
	}

	/**
	 * The index of the first tile of the row {@code my} falls in, or of the nearest row when it
	 * falls in the gap between two.
	 *
	 * <p>A row is a run of tiles sharing a y, which is what {@link Metrics#placeRow} emits and what
	 * filtering one section out of a {@link Metrics#layout} preserves. Rows within a section cannot
	 * overlap, so at most one contains {@code my}; ties in the gap go to the upper row, which is
	 * the same first-wins rule the tile scan uses.
	 */
	private static int nearestRowStart(List<Placed> placed, double my) {
		int best = 0;
		double bestDistance = Double.MAX_VALUE;
		int i = 0;

		while (i < placed.size()) {
			Rect r = placed.get(i).rect();
			double distance = my < r.y() ? r.y() - my : Math.max(0, my - (r.y() + r.h()));

			if (distance < bestDistance) {
				bestDistance = distance;
				best = i;
			}

			int y = r.y();

			while (i < placed.size() && placed.get(i).rect().y() == y) {
				i++;
			}
		}

		return best;
	}
}
