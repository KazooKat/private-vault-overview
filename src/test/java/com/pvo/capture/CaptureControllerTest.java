package com.pvo.capture;

import com.pvo.client.capture.CaptureController;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CaptureControllerTest {
    @Test void bindOnlyWhenArmed() {
        CaptureController c = new CaptureController();
        assertTrue(c.bind().isEmpty());
        c.arm(3);
        assertEquals(3, c.bind().orElseThrow());
        assertEquals(3, c.boundEntry().orElseThrow());
        assertTrue(c.bind().isEmpty());          // already bound
        c.release();
        assertTrue(c.boundEntry().isEmpty());
        assertTrue(c.bind().isEmpty());          // arm consumed
    }

    @Test void armExpiresAfter100Ticks() {
        CaptureController c = new CaptureController();
        c.arm(1);
        for (int i = 0; i < 99; i++) c.tick();
        assertEquals(1, c.bind().orElseThrow());  // 99 ticks: still armed
        c.release();
        c.arm(1);
        for (int i = 0; i < 100; i++) c.tick();
        assertTrue(c.bind().isEmpty());           // 100 ticks: expired
    }

    @Test void rearmOverwritesAndResetsTimer() {
        CaptureController c = new CaptureController();
        c.arm(1);
        for (int i = 0; i < 60; i++) c.tick();
        c.arm(2);
        for (int i = 0; i < 60; i++) c.tick();    // 60 < 100 since re-arm
        assertEquals(2, c.bind().orElseThrow());
    }

    @Test void boundSurvivesTicks() {
        CaptureController c = new CaptureController();
        c.arm(5);
        c.bind();
        for (int i = 0; i < 500; i++) c.tick();
        assertEquals(5, c.boundEntry().orElseThrow());
    }

    // --- Added on self-review: behavior the brief's cases leave unpinned. ---

    /** Armed is not bound: nothing is attributed until a screen actually opens. */
    @Test void armedIsNotYetBound() {
        CaptureController c = new CaptureController();
        c.arm(7);
        assertTrue(c.boundEntry().isEmpty());
        assertEquals(7, c.bind().orElseThrow());
        assertEquals(7, c.boundEntry().orElseThrow());
    }

    /**
     * A screen closing must not cancel a still-pending arm. The chat screen closes the
     * instant the command is sent, so a release() that disarmed would kill every capture
     * before its container ever arrived.
     */
    @Test void releaseWhileArmedKeepsTheArm() {
        CaptureController c = new CaptureController();
        c.arm(4);
        c.release();
        assertEquals(4, c.bind().orElseThrow());
    }

    /** Release while idle is harmless, and does not resurrect a consumed arm. */
    @Test void releaseWhileIdleIsHarmless() {
        CaptureController c = new CaptureController();
        c.release();
        c.release();
        assertTrue(c.boundEntry().isEmpty());
        assertTrue(c.bind().isEmpty());
    }

    /**
     * Arming while bound starts over rather than being ignored, so a missed release()
     * cannot wedge the controller in BOUND with no route back.
     */
    @Test void armWhileBoundStartsOver() {
        CaptureController c = new CaptureController();
        c.arm(1);
        c.bind();
        c.arm(2);
        assertTrue(c.boundEntry().isEmpty());     // old binding dropped, not still bound to 1
        assertEquals(2, c.bind().orElseThrow());
    }

    /** An expired arm stays expired however long ticks run on, and re-arming still works. */
    @Test void expiredArmStaysExpiredAndCanRearm() {
        CaptureController c = new CaptureController();
        c.arm(8);
        for (int i = 0; i < 500; i++) c.tick();
        assertTrue(c.bind().isEmpty());
        c.arm(9);
        for (int i = 0; i < 99; i++) c.tick();    // fresh full window, not a leftover count
        assertEquals(9, c.bind().orElseThrow());
    }

    /**
     * Entry ids come from user-editable JSON where a missing id deserializes to 0, so no
     * id value may double as an internal "nothing bound" sentinel.
     */
    @Test void bindsSentinelLookingEntryIds() {
        for (int id : new int[] { 0, -1, Integer.MIN_VALUE }) {
            CaptureController c = new CaptureController();
            c.arm(id);
            assertEquals(id, c.bind().orElseThrow());
            assertEquals(id, c.boundEntry().orElseThrow());
        }
    }
}
