package com.pvo.capture;

import com.pvo.client.capture.CommitPolicy;
import org.junit.jupiter.api.Test;

import static com.pvo.client.capture.CommitPolicy.EMPTY_CAPTURE_MIN_TICKS;
import static org.junit.jupiter.api.Assertions.*;

class CommitPolicyTest {
    /**
     * The failure this rule exists to stop: a container's contents arrive a packet later than
     * the screen itself, so a screen closed immediately yields an all-empty snapshot that is
     * not evidence the vault is empty. Writing it would erase the real capture.
     */
    @Test void rejectsAllEmptyBeforeTheWindowElapses() {
        assertFalse(CommitPolicy.shouldCommit(54, false, 0));
        assertFalse(CommitPolicy.shouldCommit(54, false, 1));
        assertFalse(CommitPolicy.shouldCommit(54, false, EMPTY_CAPTURE_MIN_TICKS - 1));
    }

    /** Past the window an all-empty container is taken at face value: vaults can be emptied. */
    @Test void acceptsAllEmptyOnceTheWindowElapses() {
        assertTrue(CommitPolicy.shouldCommit(54, false, EMPTY_CAPTURE_MIN_TICKS));
        assertTrue(CommitPolicy.shouldCommit(54, false, EMPTY_CAPTURE_MIN_TICKS + 1));
        assertTrue(CommitPolicy.shouldCommit(54, false, 6000));
    }

    /** Both sides of the boundary, since off-by-one here silently costs a capture. */
    @Test void windowBoundaryIsInclusive() {
        assertFalse(CommitPolicy.shouldCommit(9, false, EMPTY_CAPTURE_MIN_TICKS - 1));
        assertTrue(CommitPolicy.shouldCommit(9, false, EMPTY_CAPTURE_MIN_TICKS));
    }

    /**
     * Contents that arrived cannot be mistaken for contents that did not, so a snapshot holding
     * an item needs no waiting period -- not even on the first tick it was seen.
     */
    @Test void acceptsAnySnapshotThatHeldAnItem() {
        assertTrue(CommitPolicy.shouldCommit(54, true, 0));
        assertTrue(CommitPolicy.shouldCommit(54, true, 1));
        assertTrue(CommitPolicy.shouldCommit(5, true, EMPTY_CAPTURE_MIN_TICKS + 100));
    }

    /**
     * No container slots at all: the menu was pure player inventory, or nothing was ever read.
     * There is nothing to write, and the wait never makes one appear.
     */
    @Test void rejectsASnapshotWithNoContainerSlots() {
        assertFalse(CommitPolicy.shouldCommit(0, false, 0));
        assertFalse(CommitPolicy.shouldCommit(0, false, 6000));
        assertFalse(CommitPolicy.shouldCommit(0, true, 6000));
    }

    /** A slot count can only come from counting, but a negative must never read as "commit". */
    @Test void rejectsANegativeSlotCount() {
        assertFalse(CommitPolicy.shouldCommit(-1, true, 6000));
    }

    /**
     * A one-slot container is a real container. The rule keys on whether anything was captured,
     * never on the capture being a plausible chest size.
     */
    @Test void acceptsSmallContainers() {
        assertTrue(CommitPolicy.shouldCommit(1, true, 0));
        assertTrue(CommitPolicy.shouldCommit(5, false, EMPTY_CAPTURE_MIN_TICKS));
    }
}
