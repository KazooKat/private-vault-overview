package com.pvo.gui;

import com.pvo.client.gui.SearchMatcher;
import com.pvo.client.gui.SearchMatcher.Hit;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SearchMatcherTest {
    @Test void blankQueryMatchesEverything() {
        assertTrue(SearchMatcher.matches("", "diamond_ore", "Diamond Ore"));
        assertTrue(SearchMatcher.matches("   ", "diamond_ore", "Diamond Ore"));
        assertTrue(SearchMatcher.matches(null, "diamond_ore", "Diamond Ore"));
        // Including for an item with nothing to match against: no search means no filtering.
        assertTrue(SearchMatcher.matches("", null, null));
    }

    @Test void matchesIdPathSubstring() {
        assertTrue(SearchMatcher.matches("dia", "diamond_ore", "Diamond Ore"));
        assertTrue(SearchMatcher.matches("ore", "diamond_ore", "Diamond Ore"));
    }

    @Test void matchesDisplayNameCaseInsensitively() {
        // "block of diamond" is nowhere in the id path -- only the display name can answer this.
        assertTrue(SearchMatcher.matches("block of", "diamond_block", "Block of Diamond"));
        assertTrue(SearchMatcher.matches("BLOCK OF", "diamond_block", "Block of Diamond"));
        assertTrue(SearchMatcher.matches("bLoCk Of", "diamond_block", "Block of Diamond"));
    }

    @Test void idPathMatchIsCaseInsensitiveInBothDirections() {
        assertTrue(SearchMatcher.matches("DIA", "diamond_ore", null));
        assertTrue(SearchMatcher.matches("dia", "DIAMOND_ORE", null));
    }

    @Test void matchingNeitherFails() {
        assertFalse(SearchMatcher.matches("xyz", "diamond_ore", "Diamond Ore"));
    }

    @Test void nullFieldsAreTolerated() {
        assertFalse(SearchMatcher.matches("dia", null, null));
        assertTrue(SearchMatcher.matches("dia", null, "Diamond Ore"));
        assertTrue(SearchMatcher.matches("dia", "diamond_ore", null));
    }

    @Test void queryIsTrimmed() {
        assertTrue(SearchMatcher.matches("  dia  ", "diamond_ore", null));
    }

    @Test void isActiveAgreesWithMatchesOnWhatCountsAsBlank() {
        assertFalse(SearchMatcher.isActive(null));
        assertFalse(SearchMatcher.isActive(""));
        assertFalse(SearchMatcher.isActive("   "));
        assertTrue(SearchMatcher.isActive("dia"));
        assertTrue(SearchMatcher.isActive("  dia  "));

        // The pairing the gallery leans on: a query that dims nothing is exactly a query that
        // matches everything, so an inactive one can never leave the whole grid greyed out.
        for (String query : new String[] { null, "", "   " }) {
            assertEquals(SearchMatcher.isActive(query), !SearchMatcher.matches(query, "xyz_nothing", "Nothing"));
        }
    }

    @Test void hitPrefersTheItemItselfOverWhatIsInIt() {
        // A shulker box of diamonds searched for "shulker": the box answered, so it is a direct hit
        // even though the walk inside would have answered too.
        assertEquals(Hit.DIRECT, SearchMatcher.hit("shulker", () -> true, () -> true));
        assertEquals(Hit.DIRECT, SearchMatcher.hit("shulker", () -> true, () -> false));
    }

    @Test void hitReportsAMatchInsideAsInside() {
        assertEquals(Hit.INSIDE, SearchMatcher.hit("diamond", () -> false, () -> true));
    }

    @Test void hitReportsNeitherAsMiss() {
        assertEquals(Hit.MISS, SearchMatcher.hit("diamond", () -> false, () -> false));
    }

    @Test void hitOfAnInactiveQueryIsNoneWhateverTheSuppliersWouldSay() {
        // NONE and not MISS: with no search running a cell is drawn plain, and answering MISS here
        // would dim an entire gallery against nothing -- the same pairing isActive already carries.
        for (String query : new String[] { null, "", "   " }) {
            assertEquals(Hit.NONE, SearchMatcher.hit(query, () -> true, () -> true));
            assertEquals(Hit.NONE, SearchMatcher.hit(query, () -> false, () -> false));
        }
    }

    @Test void hitAsksNeitherSupplierWithoutAQuery() {
        AtomicInteger asked = new AtomicInteger();
        SearchMatcher.hit("", () -> {
            asked.incrementAndGet();
            return true;
        }, () -> {
            asked.incrementAndGet();
            return true;
        });
        assertEquals(0, asked.get(), "an empty box must not pay for a single item test");
    }

    @Test void hitDoesNotWalkIntoAContainerTheCheapTestAlreadyAnswered() {
        // The laziness is load-bearing, not an optimisation detail: the inside test decodes and
        // walks a container's contents, and it runs per cell per frame across a full gallery.
        AtomicInteger insideAsked = new AtomicInteger();
        Hit hit = SearchMatcher.hit("dia", () -> true, () -> {
            insideAsked.incrementAndGet();
            return true;
        });

        assertEquals(Hit.DIRECT, hit);
        assertEquals(0, insideAsked.get(), "a direct hit must not pay for the walk into the box");
    }
}
