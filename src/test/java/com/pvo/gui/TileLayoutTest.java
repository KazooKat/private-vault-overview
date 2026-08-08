package com.pvo.gui;

import com.pvo.client.gui.TileLayout;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class TileLayoutTest {
    @Test void plusTileAlwaysPresentAndLast() {
        var placed = TileLayout.layout(null, List.of(), List.of(), 400, 0);
        assertEquals(1, placed.size());
        assertEquals(-1, placed.get(0).entryId());
    }

    @Test void favoritesComeBeforeNormals() {
        var placed = TileLayout.layout(null, List.of(7), List.of(1, 2), 800, 0);
        assertEquals(List.of(7, 1, 2, -1), placed.stream().map(TileLayout.Placed::entryId).toList());
        // favorite section sits above: its tile y < first normal tile y
        assertTrue(placed.get(0).rect().y() < placed.get(1).rect().y());
    }

    @Test void tilesWrapAtViewportWidth() {
        // viewport fits exactly 2 tiles: 2*124 + gaps
        var placed = TileLayout.layout(null, List.of(), List.of(1, 2, 3), 124 * 2 + 8 * 3, 0);
        assertEquals(placed.get(0).rect().y(), placed.get(1).rect().y());
        assertTrue(placed.get(2).rect().y() > placed.get(0).rect().y());
    }

    @Test void scrollShiftsEverythingUp() {
        var a = TileLayout.layout(null, List.of(), List.of(1), 400, 0);
        var b = TileLayout.layout(null, List.of(), List.of(1), 400, 50);
        assertEquals(a.get(0).rect().y() - 50, b.get(0).rect().y());
    }

    @Test void hitTest() {
        var placed = TileLayout.layout(null, List.of(), List.of(1), 400, 0);
        var r = placed.get(0).rect();
        assertTrue(r.contains(r.x() + 1, r.y() + 1));
        assertFalse(r.contains(r.x() - 1, r.y()));
    }

    /**
     * A viewport narrower than one tile still has to place tiles somewhere, and the row
     * arithmetic divides by the column count -- a zero here is an ArithmeticException on a
     * window the player is free to drag to any size.
     */
    @Test void columnCountIsNeverZero() {
        assertEquals(1, TileLayout.columns(0));
        assertEquals(1, TileLayout.columns(-100));
        assertEquals(1, TileLayout.columns(TileLayout.TILE_W - 1));
        assertDoesNotThrow(() -> TileLayout.layout(null, List.of(1), List.of(2, 3), 0, 0));
    }

    /** The exact width that fits two tiles must fit two, and one pixel less must fit one. */
    @Test void columnCountBoundary() {
        int twoTiles = TileLayout.TILE_W * 2 + TileLayout.GAP * 3;
        assertEquals(2, TileLayout.columns(twoTiles));
        assertEquals(1, TileLayout.columns(twoTiles - 1));
    }

    /**
     * The bookmarked heading is drawn only when something is bookmarked, but the vault heading
     * is unconditional -- the "+" tile lives under it, so that section is never empty.
     */
    @Test void favoritesSectionAppearsOnlyWhenPopulated() {
        var none = TileLayout.sections(null, List.of(), List.of(1), 400, 0);
        assertEquals(List.of(TileLayout.NORMALS_LABEL), none.stream().map(TileLayout.Section::label).toList());

        var some = TileLayout.sections(null, List.of(7), List.of(1), 400, 0);
        assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
                some.stream().map(TileLayout.Section::label).toList());
    }

    /** A heading the tiles overdraw is a heading nobody can read. */
    @Test void eachSectionLabelSitsAboveItsFirstTile() {
        var sections = TileLayout.sections(null, List.of(7), List.of(1), 800, 0);
        var placed = TileLayout.layout(null, List.of(7), List.of(1), 800, 0);

        // section 0 heads the favorite (tile 0), section 1 heads the first normal (tile 1)
        assertTrue(sections.get(0).y() < placed.get(0).rect().y());
        assertTrue(sections.get(1).y() < placed.get(1).rect().y());
        // and the favorite's heading is above the normal heading
        assertTrue(sections.get(0).y() < sections.get(1).y());
    }

    /** Headings scroll with the tiles they head; one pinned and one moving would drift apart. */
    @Test void sectionsScrollWithTiles() {
        var a = TileLayout.sections(null, List.of(7), List.of(1), 400, 0);
        var b = TileLayout.sections(null, List.of(7), List.of(1), 400, 30);
        assertEquals(a.get(0).y() - 30, b.get(0).y());
        assertEquals(a.get(1).y() - 30, b.get(1).y());
    }

    /**
     * Content height bounds the scroll, so every tile has to fit inside it -- a tile past the
     * end is one the player can never scroll far enough to reach.
     */
    @Test void contentHeightCoversEveryTile() {
        var ids = List.of(1, 2, 3, 4, 5);
        int h = TileLayout.contentHeight(null, List.of(9), ids, 400);

        for (var p : TileLayout.layout(null, List.of(9), ids, 400, 0)) {
            assertTrue(p.rect().y() + p.rect().h() <= h,
                    "tile " + p.entryId() + " extends past the measured content height");
        }
    }

    /** More vaults is more to scroll through; a height that ignored them would strand tiles. */
    @Test void contentHeightGrowsWithRows() {
        int oneRow = TileLayout.contentHeight(null, List.of(), List.of(1), 400);
        int twoRows = TileLayout.contentHeight(null, List.of(), List.of(1, 2, 3), 400);
        assertTrue(twoRows > oneRow, "expected a second row to add height");
    }

    /** Two tiles claiming one pixel would make a click ambiguous; gaps alone are not a proof. */
    @Test void tilesDoNotOverlap() {
        var placed = TileLayout.layout(null, List.of(4), List.of(1, 2, 3), 400, 0);

        for (int i = 0; i < placed.size(); i++) {
            for (int j = i + 1; j < placed.size(); j++) {
                var a = placed.get(i).rect();
                var b = placed.get(j).rect();
                boolean apart = a.x() + a.w() <= b.x() || b.x() + b.w() <= a.x()
                        || a.y() + a.h() <= b.y() || b.y() + b.h() <= a.y();
                assertTrue(apart, "tiles " + placed.get(i).entryId() + " and " + placed.get(j).entryId()
                        + " overlap");
            }
        }
    }

    /** Half-open: the far edge belongs to whatever is drawn next, not to this rect. */
    @Test void containsIsHalfOpen() {
        var r = new TileLayout.Rect(10, 20, 30, 40);
        assertTrue(r.contains(10, 20));
        assertFalse(r.contains(40, 20));
        assertFalse(r.contains(10, 60));
        assertTrue(r.contains(39.9, 59.9));
    }

    // ------------------------------------------------------------------ ender chest section

    /** Stands for whatever id the caller pins up there; the layout only cares that there is one. */
    private static final int ENDER = -100;

    /** The pinned tile shares the bookmarked row, flush right; that section owns it now. */
    @Test void theEnderTileSharesTheBookmarkedRow() {
        var placed = TileLayout.layout(ENDER, List.of(7), List.of(1, 2), 800, 0);
        assertEquals(List.of(ENDER, 7, 1, 2, -1), placed.stream().map(TileLayout.Placed::entryId).toList());

        var ender = placed.get(0).rect();
        var fav = placed.get(1).rect();
        assertEquals(fav.y(), ender.y(), "same row as the first bookmarked tile");
        assertEquals(800 - TileLayout.GAP - TileLayout.TILE_W, ender.x(), "flush against the right edge");
        assertEquals(TileLayout.GAP, fav.x(), "bookmarks still flow from the left");

        var sections = TileLayout.sections(ENDER, List.of(7), List.of(1, 2), 800, 0);
        assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
                sections.stream().map(TileLayout.Section::label).toList());
        assertTrue(sections.get(0).y() < ender.y(), "the heading is above the shared row");
    }

    /** No bookmarks: the section still shows, holding only the pinned tile. */
    @Test void theEnderTileAloneStillGetsTheBookmarkedSection() {
        var placed = TileLayout.layout(ENDER, List.of(), List.of(), 800, 0);
        assertEquals(List.of(ENDER, -1), placed.stream().map(TileLayout.Placed::entryId).toList());
        assertTrue(placed.get(0).rect().y() < placed.get(1).rect().y(),
                "the + tile heads the row below, not the same one");

        var sections = TileLayout.sections(ENDER, List.of(), List.of(), 800, 0);
        assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
                sections.stream().map(TileLayout.Section::label).toList());
    }

    /** Turned off it takes no room at all: no tile, no heading, no height. */
    @Test void noEnderIdMeansNoEnderTileAtAll() {
        var ids = List.of(1, 2);

        assertEquals(List.of(1, 2, -1),
                TileLayout.layout(null, List.of(), ids, 800, 0).stream().map(TileLayout.Placed::entryId).toList());
        assertEquals(List.of(TileLayout.NORMALS_LABEL),
                TileLayout.sections(null, List.of(), ids, 800, 0).stream().map(TileLayout.Section::label).toList());
        assertTrue(TileLayout.contentHeight(ENDER, List.of(), ids, 800)
                > TileLayout.contentHeight(null, List.of(), ids, 800), "shown, it has to be scrollable to");
    }

    /** The first row stops a full gap short of the pinned tile; the overflow wraps to a full-width row. */
    @Test void bookmarksLeaveTheEnderTileItsRoom() {
        // 800px fits six columns; the pinned tile takes the right edge, so five bookmarks fit beside it.
        var placed = TileLayout.layout(ENDER, List.of(1, 2, 3, 4, 5, 6, 7), List.of(), 800, 0);
        var ender = placed.get(0).rect();

        for (int i = 1; i <= 5; i++) {
            assertEquals(ender.y(), placed.get(i).rect().y(), "bookmark " + i + " on the pinned row");
            assertTrue(placed.get(i).rect().x() + placed.get(i).rect().w() + TileLayout.GAP <= ender.x(),
                    "bookmark " + i + " clear of the pinned tile");
        }

        assertTrue(placed.get(6).rect().y() > ender.y(), "the sixth bookmark wraps");
        assertEquals(TileLayout.GAP, placed.get(6).rect().x(), "the second row starts at the left margin");
    }

    /** A window too narrow to share the row: the pinned tile keeps it, bookmarks start below. */
    @Test void aOneColumnWindowGivesTheEnderTileTheWholeRow() {
        var placed = TileLayout.layout(ENDER, List.of(7), List.of(), TileLayout.TILE_W + 2 * TileLayout.GAP, 0);
        assertEquals(TileLayout.GAP, placed.get(0).rect().x(), "clamped to the margin, not off-screen");
        assertTrue(placed.get(1).rect().y() > placed.get(0).rect().y(), "the bookmark drops to the next row");
    }

    /** The measured height still covers every tile once the pinned one is in the layout. */
    @Test void contentHeightCoversTheEnderTileToo() {
        var normals = List.of(1, 2, 3);
        int h = TileLayout.contentHeight(ENDER, List.of(9), normals, 400);

        for (var p : TileLayout.layout(ENDER, List.of(9), normals, 400, 0)) {
            assertTrue(p.rect().y() + p.rect().h() <= h,
                    "tile " + p.entryId() + " extends past the measured content height");
        }
    }

    /** Pinned means placed, not fixed: it scrolls with the rest or it would overdraw them. */
    @Test void theEnderTileScrollsWithTheRest() {
        var a = TileLayout.layout(ENDER, List.of(), List.of(1), 400, 0);
        var b = TileLayout.layout(ENDER, List.of(), List.of(1), 400, 30);
        assertEquals(a.get(0).rect().y() - 30, b.get(0).rect().y());
    }

    /** Sharing a row must not mean sharing pixels, at any bookmark count. */
    @Test void theEnderTileOverlapsNothing() {
        for (int favs = 0; favs <= 8; favs++) {
            var ids = IntStream.rangeClosed(1, favs).boxed().toList();
            var placed = TileLayout.layout(ENDER, ids, List.of(90, 91), 800, 0);

            for (int i = 0; i < placed.size(); i++) {
                for (int j = i + 1; j < placed.size(); j++) {
                    var a = placed.get(i).rect();
                    var b = placed.get(j).rect();
                    boolean apart = a.x() + a.w() <= b.x() || b.x() + b.w() <= a.x()
                            || a.y() + a.h() <= b.y() || b.y() + b.h() <= a.y();
                    assertTrue(apart, favs + " favs: tiles " + placed.get(i).entryId()
                            + " and " + placed.get(j).entryId() + " overlap");
                }
            }
        }
    }

    // ------------------------------------------------------------------ insertionIndex

    /** Wide enough for six columns, so any of these fits on one row. */
    private static final int WIDE = 800;

    /**
     * Exactly three columns: the narrowest width {@link TileLayout#columns} answers 3 for, which is
     * the margin before the first tile plus three whole pitches. Four tiles across this leaves one
     * alone on a second row, which is the geometry the end-slot cases need.
     */
    private static final int THREE_COLS = TileLayout.GAP + 3 * (TileLayout.TILE_W + TileLayout.GAP);

    /** The first {@code n} normal tiles of a real layout, with the trailing "+" tile dropped. */
    private static List<TileLayout.Placed> oneRow(int n) {
        var ids = IntStream.rangeClosed(1, n).boxed().toList();
        return TileLayout.layout(null, List.of(), ids, WIDE, 0).subList(0, n);
    }

    private static double centerX(TileLayout.Placed p) {
        return p.rect().x() + p.rect().w() / 2.0;
    }

    private static double centerY(TileLayout.Placed p) {
        return p.rect().y() + p.rect().h() / 2.0;
    }

    /** A section with nothing in it has exactly one slot, and it is the first one. */
    @Test void insertionIntoAnEmptySectionIsZero() {
        assertEquals(0, TileLayout.insertionIndex(List.of(), 100, 100));
    }

    @Test void insertionBeforeTheFirstTile() {
        var row = oneRow(3);
        assertEquals(0, TileLayout.insertionIndex(row, row.get(0).rect().x(), centerY(row.get(0))));
    }

    @Test void insertionPastTheLastTileIsTheEndSlot() {
        var row = oneRow(3);
        var last = row.get(2);
        assertEquals(3, TileLayout.insertionIndex(row, last.rect().x() + last.rect().w() + 20, centerY(last)));
    }

    /**
     * The gap between two tiles must read the same from either side of it. Nearest-centre gives
     * that for free -- past A's centre and before B's centre are the same slot -- and it is the
     * property that stops the insertion line flickering between two answers as the cursor crosses.
     */
    @Test void insertionInAGapAgreesFromBothSides() {
        var row = oneRow(3);
        double y = centerY(row.get(0));
        double leftEdgeOfB = row.get(1).rect().x();
        double rightEdgeOfA = row.get(0).rect().x() + row.get(0).rect().w();

        assertEquals(1, TileLayout.insertionIndex(row, rightEdgeOfA + 1, y), "just past A");
        assertEquals(1, TileLayout.insertionIndex(row, leftEdgeOfB - 1, y), "just before B");
        assertEquals(1, TileLayout.insertionIndex(row, (rightEdgeOfA + leftEdgeOfB) / 2.0, y), "mid-gap");
    }

    /** A tile's own centre is where the answer flips from "before it" to "after it". */
    @Test void aTileCentreIsTheTippingPoint() {
        var row = oneRow(3);
        double cx = centerX(row.get(1));
        double y = centerY(row.get(1));

        assertEquals(1, TileLayout.insertionIndex(row, cx - 1, y));
        assertEquals(2, TileLayout.insertionIndex(row, cx, y));
    }

    /**
     * A drop below the whole grid is a drop at the end. Nearest-centre alone would answer a drop
     * under the left-hand column with "before the first tile", which is the opposite of what
     * letting go past the bottom of the section means.
     */
    @Test void insertionBelowEveryRowIsTheEndSlot() {
        var row = oneRow(3);
        int bottom = row.get(0).rect().y() + row.get(0).rect().h();

        assertEquals(3, TileLayout.insertionIndex(row, 10, bottom));
        assertEquals(3, TileLayout.insertionIndex(row, 10, bottom + 200));
    }

    /**
     * A cursor level with a short last row, off to its right, is the end slot -- the ordinary
     * "drop it on the end" gesture.
     *
     * <p>Nearest-centre across the whole list gets this wrong, and not marginally: with three
     * columns and a fourth tile alone on row two, a row-one tile is closer as the crow flies from
     * about 45px past the last tile's right edge onwards, so the drop lands in the middle of row
     * one. Neither of the other two-row cases here catches it -- one sweeps a single row, and the
     * other's last row is full, which leaves no empty space beside it to release over.
     */
    @Test void insertionRightOfAPartialLastRowIsTheEndSlot() {
        int threeCols = THREE_COLS;
        assertEquals(3, TileLayout.columns(threeCols), "this case needs exactly three columns");

        var tiles = TileLayout.layout(null, List.of(), List.of(1, 2, 3, 4), threeCols, 0).subList(0, 4);
        var last = tiles.get(3);
        assertTrue(last.rect().y() > tiles.get(2).rect().y(), "expected id 4 alone on a second row");

        double y = centerY(last);
        int rightEdge = last.rect().x() + last.rect().w();

        assertEquals(4, TileLayout.insertionIndex(tiles, rightEdge + 4, y), "just past the last tile");
        assertEquals(4, TileLayout.insertionIndex(tiles, 200, y), "in the empty half of the last row");
        assertEquals(4, TileLayout.insertionIndex(tiles, threeCols - 1, y), "far right of the last row");
    }

    /**
     * A cursor between two rows belongs to the nearer row, not to the nearest centre. The gap is
     * only {@link TileLayout#GAP} tall, so this is the width of the band in which a drop flips
     * from one row's slots to the next's.
     */
    @Test void insertionInTheRowGapBelongsToTheNearerRow() {
        int threeCols = THREE_COLS;
        var tiles = TileLayout.layout(null, List.of(), List.of(1, 2, 3, 4), threeCols, 0).subList(0, 4);

        int firstRowBottom = tiles.get(0).rect().y() + tiles.get(0).rect().h();
        int secondRowTop = tiles.get(3).rect().y();
        assertTrue(secondRowTop > firstRowBottom, "expected a gap between the rows");

        // Hard against row one: the slot beside the middle tile of that row.
        assertEquals(1, TileLayout.insertionIndex(tiles, 200, firstRowBottom));
        // Hard against row two, whose only tile is far to the left, so this is its end slot.
        assertEquals(4, TileLayout.insertionIndex(tiles, 200, secondRowTop - 1));
    }

    /** Two rows: the near row wins, so a drop on row two cannot land at the front of row one. */
    @Test void insertionPrefersTheNearerRow() {
        // Exactly two columns, so ids 1..4 wrap into two rows of two.
        int twoCols = TileLayout.TILE_W * 2 + TileLayout.GAP * 3;
        var tiles = TileLayout.layout(null, List.of(), List.of(1, 2, 3, 4), twoCols, 0).subList(0, 4);

        assertTrue(tiles.get(2).rect().y() > tiles.get(0).rect().y(), "expected id 3 on the second row");
        assertEquals(2, TileLayout.insertionIndex(tiles, tiles.get(2).rect().x(), centerY(tiles.get(2))));
        assertEquals(0, TileLayout.insertionIndex(tiles, tiles.get(0).rect().x(), centerY(tiles.get(0))));
    }

    /**
     * Sweeping across a row never goes backwards and never leaves the valid range. An index past
     * the list would index the target tile out of bounds at the drop.
     */
    @Test void insertionIsMonotonicAndInRangeAcrossARow() {
        var row = oneRow(4);
        double y = centerY(row.get(0));
        int previous = 0;

        for (double x = 0; x < WIDE; x += 3) {
            int index = TileLayout.insertionIndex(row, x, y);
            assertTrue(index >= 0 && index <= row.size(), "index " + index + " out of range at x=" + x);
            assertTrue(index >= previous, "index went backwards at x=" + x);
            previous = index;
        }

        assertEquals(row.size(), previous, "the far right of the row must reach the end slot");
    }

    // ------------------------------------------------------------------ tile size

    /** The three pitches the settings screen cycles through. */
    private static final int[] PITCHES = {12, 15, 18};

    /**
     * Only the cell-derived spans scale. The header band, the grid origin and every padding are
     * fixed pixels: a 16px icon and a line of text do not get bigger because the cells did.
     */
    @Test void onlyTheCellDerivedSpansScaleWithThePitch() {
        for (int cell : PITCHES) {
            var m = TileLayout.of(cell);
            assertEquals(cell, m.cell());
            assertEquals(TileLayout.GRID_X * 2 + TileLayout.GRID_COLS * cell, m.tileW(), "tile width at " + cell);
            // Grid origin plus six rows plus the fixed strip below them.
            assertEquals(TileLayout.GRID_Y + TileLayout.GRID_ROWS * cell + 4, m.tileH(), "tile height at " + cell);
        }

        assertEquals(124, TileLayout.of(12).tileW());
        assertEquals(96, TileLayout.of(12).tileH());
        assertEquals(151, TileLayout.of(15).tileW());
        assertEquals(114, TileLayout.of(15).tileH());
        assertEquals(178, TileLayout.of(18).tileW());
        assertEquals(132, TileLayout.of(18).tileH());
    }

    /**
     * The static entry points are the 12px layout and nothing else, which is what lets every test
     * above go on describing the geometry without naming a pitch.
     */
    @Test void theStaticEntryPointsAreTheTwelvePixelLayout() {
        var m = TileLayout.of(TileLayout.CELL);
        assertEquals(TileLayout.TILE_W, m.tileW());
        assertEquals(TileLayout.TILE_H, m.tileH());
        assertEquals(TileLayout.columns(400), m.columns(400));
        assertEquals(TileLayout.layout(ENDER, List.of(7), List.of(1, 2), 800, 5),
                m.layout(ENDER, List.of(7), List.of(1, 2), 800, 5));
        assertEquals(TileLayout.sections(ENDER, List.of(7), List.of(1, 2), 800, 5),
                m.sections(ENDER, List.of(7), List.of(1, 2), 800, 5));
        assertEquals(TileLayout.contentHeight(ENDER, List.of(7), List.of(1, 2), 800),
                m.contentHeight(ENDER, List.of(7), List.of(1, 2), 800));
    }

    /**
     * Tiles wrap at their own pitch, so a viewport that fits two small tiles fits fewer large ones
     * rather than letting a large one run off the edge.
     */
    @Test void tilesWrapAtTheWidthTheirOwnPitchAllows() {
        for (int cell : PITCHES) {
            var m = TileLayout.of(cell);
            int twoTiles = m.tileW() * 2 + TileLayout.GAP * 3;

            assertEquals(2, m.columns(twoTiles), "two tiles at " + cell);
            assertEquals(1, m.columns(twoTiles - 1), "one pixel short of two at " + cell);

            var placed = m.layout(null, List.of(), List.of(1, 2, 3), twoTiles, 0);
            assertEquals(m.tileW(), placed.get(0).rect().w(), "placed width at " + cell);
            assertEquals(m.tileH(), placed.get(0).rect().h(), "placed height at " + cell);
            assertEquals(placed.get(0).rect().y(), placed.get(1).rect().y(), "first row at " + cell);
            assertTrue(placed.get(2).rect().y() > placed.get(0).rect().y(), "wrapped at " + cell);
        }

        // The same viewport, bigger cells: never more columns, at any width. Only "never more",
        // because whether a given step loses a column depends on where the width falls -- 800 fits
        // six small tiles and four of either larger size, and 400 fits two of all three.
        for (int width = 0; width <= 1600; width += 7) {
            assertTrue(TileLayout.of(15).columns(width) <= TileLayout.of(12).columns(width),
                    "medium cells gained a column at width " + width);
            assertTrue(TileLayout.of(18).columns(width) <= TileLayout.of(15).columns(width),
                    "large cells gained a column at width " + width);
        }

        // And on a window wide enough for the difference to show, strictly fewer.
        assertEquals(6, TileLayout.of(12).columns(800));
        assertEquals(4, TileLayout.of(18).columns(800));
    }

    /** Taller tiles are more to scroll through, and the measured height still covers every one. */
    @Test void contentHeightFollowsThePitch() {
        var normals = List.of(1, 2, 3, 4, 5);
        int previous = 0;

        for (int cell : PITCHES) {
            var m = TileLayout.of(cell);
            int h = m.contentHeight(ENDER, List.of(9), normals, 400);

            assertTrue(h > previous, "content height should grow with the pitch, at " + cell);
            previous = h;

            for (var p : m.layout(ENDER, List.of(9), normals, 400, 0)) {
                assertTrue(p.rect().y() + p.rect().h() <= h,
                        "tile " + p.entryId() + " extends past the measured content height at " + cell);
            }
        }
    }

    /**
     * The drop rules are pure rectangle arithmetic, so they have to hold at every pitch -- and the
     * end slot especially, since it is the one the tile centres do not point at.
     */
    @Test void insertionEndSlotHoldsAtEveryPitch() {
        for (int cell : PITCHES) {
            var m = TileLayout.of(cell);
            var row = m.layout(null, List.of(), List.of(1, 2, 3), 1200, 0).subList(0, 3);
            var last = row.get(2);

            assertEquals(3, row.size(), "expected three tiles on one row at " + cell);
            assertEquals(row.get(0).rect().y(), last.rect().y(), "expected one row at " + cell);

            double y = last.rect().y() + last.rect().h() / 2.0;
            assertEquals(3, TileLayout.insertionIndex(row, last.rect().x() + last.rect().w() + 20, y),
                    "past the last tile at " + cell);
            assertEquals(3, TileLayout.insertionIndex(row, 10, last.rect().y() + last.rect().h()),
                    "below every row at " + cell);
            assertEquals(0, TileLayout.insertionIndex(row, row.get(0).rect().x(), y),
                    "before the first tile at " + cell);

            // The tipping point moves with the tile, or a drop would flip at the wrong pixel.
            double middle = row.get(1).rect().x() + row.get(1).rect().w() / 2.0;
            assertEquals(1, TileLayout.insertionIndex(row, middle - 1, y), "just before the centre at " + cell);
            assertEquals(2, TileLayout.insertionIndex(row, middle, y), "on the centre at " + cell);
        }
    }

    /** Two tiles claiming one pixel would make a click ambiguous, at any pitch. */
    @Test void tilesDoNotOverlapAtAnyPitch() {
        for (int cell : PITCHES) {
            var placed = TileLayout.of(cell).layout(ENDER, List.of(4), List.of(1, 2, 3), 400, 0);

            for (int i = 0; i < placed.size(); i++) {
                for (int j = i + 1; j < placed.size(); j++) {
                    var a = placed.get(i).rect();
                    var b = placed.get(j).rect();
                    boolean apart = a.x() + a.w() <= b.x() || b.x() + b.w() <= a.x()
                            || a.y() + a.h() <= b.y() || b.y() + b.h() <= a.y();
                    assertTrue(apart, "tiles " + placed.get(i).entryId() + " and " + placed.get(j).entryId()
                            + " overlap at " + cell);
                }
            }
        }
    }

    /** A heading the tiles overdraw is a heading nobody can read, whatever the tiles are sized at. */
    @Test void sectionLabelsStayAboveTheirTilesAtEveryPitch() {
        for (int cell : PITCHES) {
            var m = TileLayout.of(cell);
            var sections = m.sections(ENDER, List.of(7), List.of(1), 800, 0);
            var placed = m.layout(ENDER, List.of(7), List.of(1), 800, 0);

            // Two sections now: the bookmarked one heads the shared ender+bookmark row (tiles 0
            // and 1), and the vault one heads the first normal tile (tile 2).
            assertEquals(2, sections.size(), "sections at " + cell);
            assertTrue(sections.get(0).y() < placed.get(0).rect().y(), "bookmarked heading overdrawn at " + cell);
            assertTrue(sections.get(1).y() < placed.get(2).rect().y(), "vault heading overdrawn at " + cell);
        }
    }
}
