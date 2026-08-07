package com.pvo.gui;

import com.pvo.client.gui.TileLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TileLayoutTest {
    @Test void plusTileAlwaysPresentAndLast() {
        var placed = TileLayout.layout(List.of(), List.of(), 400, 0);
        assertEquals(1, placed.size());
        assertEquals(-1, placed.get(0).entryId());
    }

    @Test void favoritesComeBeforeNormals() {
        var placed = TileLayout.layout(List.of(7), List.of(1, 2), 800, 0);
        assertEquals(List.of(7, 1, 2, -1), placed.stream().map(TileLayout.Placed::entryId).toList());
        // favorite section sits above: its tile y < first normal tile y
        assertTrue(placed.get(0).rect().y() < placed.get(1).rect().y());
    }

    @Test void tilesWrapAtViewportWidth() {
        // viewport fits exactly 2 tiles: 2*124 + gaps
        var placed = TileLayout.layout(List.of(), List.of(1, 2, 3), 124 * 2 + 8 * 3, 0);
        assertEquals(placed.get(0).rect().y(), placed.get(1).rect().y());
        assertTrue(placed.get(2).rect().y() > placed.get(0).rect().y());
    }

    @Test void scrollShiftsEverythingUp() {
        var a = TileLayout.layout(List.of(), List.of(1), 400, 0);
        var b = TileLayout.layout(List.of(), List.of(1), 400, 50);
        assertEquals(a.get(0).rect().y() - 50, b.get(0).rect().y());
    }

    @Test void hitTest() {
        var placed = TileLayout.layout(List.of(), List.of(1), 400, 0);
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
        assertDoesNotThrow(() -> TileLayout.layout(List.of(1), List.of(2, 3), 0, 0));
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
        var none = TileLayout.sections(List.of(), List.of(1), 400, 0);
        assertEquals(List.of(TileLayout.NORMALS_LABEL), none.stream().map(TileLayout.Section::label).toList());

        var some = TileLayout.sections(List.of(7), List.of(1), 400, 0);
        assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
                some.stream().map(TileLayout.Section::label).toList());
    }

    /** A heading the tiles overdraw is a heading nobody can read. */
    @Test void eachSectionLabelSitsAboveItsFirstTile() {
        var sections = TileLayout.sections(List.of(7), List.of(1), 800, 0);
        var placed = TileLayout.layout(List.of(7), List.of(1), 800, 0);

        // section 0 heads the favorite (tile 0), section 1 heads the first normal (tile 1)
        assertTrue(sections.get(0).y() < placed.get(0).rect().y());
        assertTrue(sections.get(1).y() < placed.get(1).rect().y());
        // and the favorite's heading is above the normal heading
        assertTrue(sections.get(0).y() < sections.get(1).y());
    }

    /** Headings scroll with the tiles they head; one pinned and one moving would drift apart. */
    @Test void sectionsScrollWithTiles() {
        var a = TileLayout.sections(List.of(7), List.of(1), 400, 0);
        var b = TileLayout.sections(List.of(7), List.of(1), 400, 30);
        assertEquals(a.get(0).y() - 30, b.get(0).y());
        assertEquals(a.get(1).y() - 30, b.get(1).y());
    }

    /**
     * Content height bounds the scroll, so it must measure the whole content regardless of how
     * far the player has already scrolled -- otherwise scrolling down shrinks its own limit.
     */
    @Test void contentHeightCoversEveryTileAndIgnoresScroll() {
        var ids = List.of(1, 2, 3, 4, 5);
        int h = TileLayout.contentHeight(List.of(9), ids, 400);

        for (var p : TileLayout.layout(List.of(9), ids, 400, 0)) {
            assertTrue(p.rect().y() + p.rect().h() <= h,
                    "tile " + p.entryId() + " extends past the measured content height");
        }

        // measured unscrolled or scrolled, the content is the same size
        assertEquals(h, TileLayout.contentHeight(List.of(9), ids, 400));
    }

    /** More vaults is more to scroll through; a height that ignored them would strand tiles. */
    @Test void contentHeightGrowsWithRows() {
        int oneRow = TileLayout.contentHeight(List.of(), List.of(1), 400);
        int twoRows = TileLayout.contentHeight(List.of(), List.of(1, 2, 3), 400);
        assertTrue(twoRows > oneRow, "expected a second row to add height");
    }

    /** Two tiles claiming one pixel would make a click ambiguous; gaps alone are not a proof. */
    @Test void tilesDoNotOverlap() {
        var placed = TileLayout.layout(List.of(4), List.of(1, 2, 3), 400, 0);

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
}
