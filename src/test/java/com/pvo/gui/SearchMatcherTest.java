package com.pvo.gui;

import com.pvo.client.gui.SearchMatcher;
import org.junit.jupiter.api.Test;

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
}
