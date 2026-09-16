package com.pvo.data;

import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tile order: which vault comes first, and what dragging one onto another does to that.
 * MC-free, so the arithmetic the gallery hangs its drag-and-drop on is pinned here rather than
 * only by looking at the screen.
 */
class VaultOrderTest {
    /** Builds a profile whose entries have the given ids and, pairwise, the given sort indices. */
    private static VaultProfile profileWith(int[] ids, int[] sortIndices) {
        VaultProfile p = new VaultProfile();

        for (int i = 0; i < ids.length; i++) {
            VaultEntry e = new VaultEntry();
            e.id = ids[i];
            e.sortIndex = sortIndices[i];
            p.entries.add(e);
        }

        return p;
    }

    private static List<Integer> sortIndicesById(VaultProfile p, int... ids) {
        List<Integer> out = new ArrayList<>();

        for (int id : ids) {
            out.add(p.byId(id).sortIndex);
        }

        return out;
    }

    // ------------------------------------------------------------------ orderedIds

    /** Numeric mode ignores sortIndex entirely, however scrambled it is. */
    @Test void numericOrderIsIdsAscending() {
        VaultProfile p = profileWith(new int[] {3, 1, 2}, new int[] {0, 9, 4});
        assertEquals(List.of(1, 2, 3), p.orderedIds(false));
    }

    /** Numeric mode does not depend on the order the entries happen to sit in the file. */
    @Test void numericOrderIgnoresFileOrder() {
        VaultProfile p = profileWith(new int[] {10, 2, 7}, new int[] {0, 0, 0});
        assertEquals(List.of(2, 7, 10), p.orderedIds(false));
    }

    @Test void customOrderFollowsSortIndex() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {2, 0, 1});
        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
    }

    /**
     * A profile written before sortIndex existed reads back all zeroes, so the tie-break is the
     * whole answer for it: every legacy vault keeps exactly the order it had.
     */
    @Test void customOrderBreaksTiesById() {
        VaultProfile p = profileWith(new int[] {5, 1, 3}, new int[] {0, 0, 0});
        assertEquals(List.of(1, 3, 5), p.orderedIds(true));

        VaultProfile mixed = profileWith(new int[] {5, 1, 3}, new int[] {1, 1, 0});
        assertEquals(List.of(3, 1, 5), mixed.orderedIds(true));
    }

    @Test void orderedIdsIsEmptyForAnEmptyProfile() {
        assertEquals(List.of(), new VaultProfile().orderedIds(false));
        assertEquals(List.of(), new VaultProfile().orderedIds(true));
    }

    /** Every id, exactly once, in both modes -- an order that drops a vault hides it. */
    @Test void orderedIdsIsAPermutationOfEveryId() {
        VaultProfile p = profileWith(new int[] {4, 9, 1, 6}, new int[] {0, 0, 3, 3});
        assertEquals(List.of(1, 4, 6, 9), p.orderedIds(false).stream().sorted().toList());
        assertEquals(List.of(1, 4, 6, 9), p.orderedIds(true).stream().sorted().toList());
    }

    // ------------------------------------------------------------------ moveBefore

    @Test void moveBeforeToTheFront() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(3, 1);
        assertEquals(List.of(3, 1, 2), p.orderedIds(true));
    }

    @Test void moveBeforeIntoTheMiddle() {
        VaultProfile p = profileWith(new int[] {1, 2, 3, 4}, new int[] {0, 1, 2, 3});
        p.moveBefore(4, 2);
        assertEquals(List.of(1, 4, 2, 3), p.orderedIds(true));
    }

    /** -1 is "past the last tile", the slot a drop below every row lands in. */
    @Test void moveBeforeMinusOneGoesToTheEnd() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(1, -1);
        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
    }

    /** Dragging something one slot left is the move the arithmetic is easiest to get wrong on. */
    @Test void moveBeforeBackwardsByOne() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(2, 1);
        assertEquals(List.of(2, 1, 3), p.orderedIds(true));
    }

    /** Dropping a tile immediately before the one already after it puts it back where it was. */
    @Test void moveBeforeItsOwnSuccessorIsANoOp() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(1, 2);
        assertEquals(List.of(1, 2, 3), p.orderedIds(true));
    }

    /** Dropping a tile on itself changes nothing -- the commonest miss in a drag. */
    @Test void moveBeforeItselfIsANoOp() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(2, 2);
        assertEquals(List.of(1, 2, 3), p.orderedIds(true));
    }

    /** Every move leaves the indices exactly 0..n-1, so no later move starts from a tie. */
    @Test void moveBeforeRenumbersContiguouslyFromZero() {
        VaultProfile p = profileWith(new int[] {1, 2, 3, 4}, new int[] {0, 0, 0, 0});
        p.moveBefore(4, 2);

        assertEquals(List.of(1, 4, 2, 3), p.orderedIds(true));
        assertEquals(List.of(0, 1, 2, 3), sortIndicesById(p, 1, 4, 2, 3));
    }

    /** Renumbering from a scrambled, gappy starting point still lands on 0..n-1. */
    @Test void moveBeforeRenumbersAwayFromGaps() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {40, 10, 25});
        p.moveBefore(1, 2);

        assertEquals(List.of(1, 2, 3), p.orderedIds(true));
        assertEquals(List.of(0, 1, 2), sortIndicesById(p, 1, 2, 3));
    }

    /** An id that is not in the profile is a drop on nothing, not a move to the end. */
    @Test void moveBeforeAnUnknownDraggedIdChangesNothing() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {5, 6, 7});
        p.moveBefore(99, 1);

        assertEquals(List.of(1, 2, 3), p.orderedIds(true));
        assertEquals(List.of(5, 6, 7), sortIndicesById(p, 1, 2, 3));
    }

    /** An unknown target is treated as the end slot, which is what -1 already means. */
    @Test void moveBeforeAnUnknownTargetGoesToTheEnd() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 1, 2});
        p.moveBefore(1, 99);
        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
    }

    @Test void moveBeforeOnASingleEntryProfile() {
        VaultProfile p = profileWith(new int[] {7}, new int[] {0});
        p.moveBefore(7, -1);
        assertEquals(List.of(7), p.orderedIds(true));
        assertEquals(0, p.byId(7).sortIndex);
    }

    // ------------------------------------------------------------------ setCustomSort

    /**
     * The whole reason this method exists. A profile from before custom sorting has every
     * sortIndex at 0, and a drop needs distinct positions to insert between -- so turning the
     * mode on stamps the order the player was just looking at onto the entries.
     */
    @Test void enablingCustomSortNumbersLegacyAllZeroEntries() {
        VaultProfile p = profileWith(new int[] {3, 1, 2}, new int[] {0, 0, 0});
        p.setCustomSort(true);

        assertTrue(p.customSort);
        assertEquals(List.of(0, 1, 2), sortIndicesById(p, 1, 2, 3));
        assertEquals(p.orderedIds(false), p.orderedIds(true), "the order on screen must not jump");
    }

    /** Partial data -- some legacy zeroes, one entry created since -- is still ambiguous. */
    @Test void enablingCustomSortNumbersPartiallyStampedEntries() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 0, 1});
        p.setCustomSort(true);
        assertEquals(List.of(0, 1, 2), sortIndicesById(p, 1, 2, 3));
    }

    /** An order the player arranged by hand survives switching to numeric and back. */
    @Test void enablingCustomSortKeepsAnOrderAlreadyArranged() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {2, 0, 1});
        p.setCustomSort(true);
        p.setCustomSort(false);
        p.setCustomSort(true);

        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
        assertEquals(List.of(2, 0, 1), sortIndicesById(p, 1, 2, 3));
    }

    /** Distinct but gappy is still an order, so there is nothing to rescue. */
    @Test void enablingCustomSortKeepsDistinctGappyIndices() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {40, 10, 25});
        p.setCustomSort(true);
        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
        assertEquals(List.of(40, 10, 25), sortIndicesById(p, 1, 2, 3));
    }

    /** Turning it off writes the flag and nothing else: the arrangement is kept for next time. */
    @Test void disablingCustomSortLeavesTheIndicesAlone() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {0, 0, 0});
        p.setCustomSort(false);

        assertFalse(p.customSort);
        assertEquals(List.of(0, 0, 0), sortIndicesById(p, 1, 2, 3));
    }

    @Test void enablingCustomSortOnAnEmptyProfileDoesNotThrow() {
        VaultProfile p = new VaultProfile();
        assertDoesNotThrow(() -> p.setCustomSort(true));
        assertTrue(p.customSort);
    }

    /**
     * A single entry is trivially distinct, so nothing is renumbered -- and a lone legacy 0 is
     * already the only position there is.
     */
    @Test void enablingCustomSortOnOneEntryIsHarmless() {
        VaultProfile p = profileWith(new int[] {4}, new int[] {0});
        p.setCustomSort(true);
        assertEquals(List.of(4), p.orderedIds(true));
    }

    /**
     * The end-to-end shape the gallery drives: a legacy profile switched to custom sorting and
     * dragged once ends up in the order the player dropped it in, with no ties left over.
     */
    @Test void legacyProfileEnabledThenDragged() {
        VaultProfile p = profileWith(new int[] {1, 2, 3, 4}, new int[] {0, 0, 0, 0});
        p.setCustomSort(true);
        p.moveBefore(4, 1);

        assertEquals(List.of(4, 1, 2, 3), p.orderedIds(true));
        assertEquals(List.of(0, 1, 2, 3), sortIndicesById(p, 4, 1, 2, 3));
    }

    // ------------------------------------------------------------------ orderedEntries

    /** The entries come back in exactly the order their ids do, in both modes. */
    @Test void orderedEntriesMatchesOrderedIds() {
        VaultProfile p = profileWith(new int[] {3, 1, 2}, new int[] {1, 2, 0});

        for (boolean custom : new boolean[] {false, true}) {
            List<Integer> fromEntries = p.orderedEntries(custom).stream().map(e -> e.id).toList();
            assertEquals(p.orderedIds(custom), fromEntries);
        }

        assertEquals(List.of(2, 3, 1), p.orderedIds(true));
    }

    // ------------------------------------------------------------------ the lock

    /** Fresh profile: numeric mode, nothing draggable. */
    @Test void dragIsOffByDefault() {
        assertFalse(new VaultProfile().dragEnabled());
    }

    @Test void dragIsOnWithCustomSortAndNoLock() {
        VaultProfile p = new VaultProfile();
        p.setCustomSort(true);
        assertTrue(p.dragEnabled());
    }

    /** The lock is what the button is for: custom order kept on screen, drag switched off. */
    @Test void lockTurnsDragOffWhileCustomSortStaysOn() {
        VaultProfile p = profileWith(new int[] {1, 2, 3}, new int[] {2, 0, 1});
        p.setCustomSort(true);
        p.sortLocked = true;

        assertFalse(p.dragEnabled());
        assertTrue(p.customSort, "locking is not the same as leaving custom mode");
        assertEquals(List.of(2, 3, 1), p.orderedIds(true), "the arranged order is still the order shown");
    }

    /** A lock set in numeric mode is inert there and still in force when custom sorting returns. */
    @Test void lockSurvivesLeavingAndRejoiningCustomMode() {
        VaultProfile p = new VaultProfile();
        p.sortLocked = true;
        assertFalse(p.dragEnabled());

        p.setCustomSort(true);
        assertFalse(p.dragEnabled());
        p.setCustomSort(false);
        p.setCustomSort(true);
        assertFalse(p.dragEnabled());

        p.sortLocked = false;
        assertTrue(p.dragEnabled());
    }
}
