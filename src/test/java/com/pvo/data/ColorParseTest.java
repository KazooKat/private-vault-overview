package com.pvo.data;

import com.pvo.client.data.ColorParse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ColorParseTest {
    @Test void parseAcceptsSixHexDigitsWithOrWithoutAHash() {
        assertEquals(0xFF3366CC, ColorParse.parse("#3366CC"));
        assertEquals(0xFF3366CC, ColorParse.parse("3366CC"));
    }

    /** Players type hex however they please, and a stray space is not a mistake worth punishing. */
    @Test void parseIgnoresCaseAndSurroundingSpace() {
        assertEquals(0xFFAABBCC, ColorParse.parse("aabbcc"));
        assertEquals(0xFFAABBCC, ColorParse.parse("#AaBbCc"));
        assertEquals(0xFFAABBCC, ColorParse.parse("   #aabbcc  "));
    }

    /**
     * The one case the {@code 0} sentinel could have eaten. {@link com.pvo.client.data.VaultEntry}
     * uses 0 for "no colour chosen", so a player typing pure black had to land somewhere else --
     * and it does, because forcing the alpha byte on makes black {@code 0xFF000000}, which is not
     * zero. Nothing has to be nudged or clamped; this pins that it stays that way.
     */
    @Test void pureBlackIsARealColourAndNotTheUnsetSentinel() {
        assertEquals(0xFF000000, ColorParse.parse("#000000"));
        assertNotEquals(0, ColorParse.parse("#000000"));
        assertNotEquals(0, ColorParse.parse("000000"));
    }

    @Test void parseAlwaysForcesTheAlphaByteOn() {
        assertEquals(0xFFFFFFFF, ColorParse.parse("FFFFFF"));
        // Every accepted value has alpha 0xFF, so nothing parsed here can render invisible.
        for (String s : new String[] {"000000", "123456", "ffffff", "#0000FF"}) {
            assertEquals(0xFF000000, ColorParse.parse(s) & 0xFF000000, s);
        }
    }

    /** Blank means "no colour", which is exactly what the sentinel says. */
    @Test void blankAndNullMeanNoColour() {
        assertEquals(0, ColorParse.parse(null));
        assertEquals(0, ColorParse.parse(""));
        assertEquals(0, ColorParse.parse("   "));
        assertEquals(0, ColorParse.parse("#"));
    }

    /**
     * This runs on every keystroke in the editor's colour field, so a half-typed or nonsense value
     * has to come back as "none" rather than throw -- an exception here would take the screen down
     * mid-edit.
     */
    @Test void anythingElseIsNoColourRatherThanAnError() {
        for (String s : new String[] {
                "12345", "1234567", "#12345", "#1234567", "GGGGGG", "#GG0000",
                "0x00FF00", "-33CCFF", "red", "#33 66 CC", "3366CC#", "FF3366CC"}) {
            assertEquals(0, ColorParse.parse(s), s + " is not a colour");
        }
    }

    @Test void formatWritesTheHashFormTheFieldIsSeededWith() {
        assertEquals("#3366CC", ColorParse.format(0xFF3366CC));
        assertEquals("#000000", ColorParse.format(0xFF000000));
        assertEquals("#FFFFFF", ColorParse.format(0xFFFFFFFF));
    }

    @Test void formatOfTheUnsetSentinelIsAnEmptyField() {
        assertEquals("", ColorParse.format(0));
    }

    /**
     * A colour hand-edited into the JSON without its alpha byte still has to show its digits, not
     * an empty field -- the entry is only "unset" at exactly 0.
     */
    @Test void formatDropsTheAlphaByteRatherThanShowingIt() {
        assertEquals("#3366CC", ColorParse.format(0x003366CC));
        assertEquals("#3366CC", ColorParse.format(0x123366CC));
    }

    /**
     * Opening the editor and closing it without typing must not change the stored colour. The field
     * is seeded with {@code format} and every keystroke writes back {@code parse}, so the pair has
     * to round trip for every value the field can hold.
     */
    @Test void formatAndParseRoundTrip() {
        for (int rgb : new int[] {0x000000, 0xFFFFFF, 0x3366CC, 0x010203, 0xFF0000}) {
            int stored = 0xFF000000 | rgb;
            assertEquals(stored, ColorParse.parse(ColorParse.format(stored)));
        }

        assertEquals(0, ColorParse.parse(ColorParse.format(0)));
    }
}
