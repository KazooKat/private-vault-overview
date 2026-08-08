package com.pvo.data;

import com.pvo.client.data.ColorPalette;
import com.pvo.client.data.ColorParse;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ColorPaletteTest {
    @Test void twentyFourDistinctColors() {
        assertEquals(24, ColorPalette.COLORS.length);
        assertEquals(24, Arrays.stream(ColorPalette.COLORS).distinct().count());
    }

    /** Every preset is a colour the rest of the mod can store: opaque, and never the 0 that means unset. */
    @Test void everyPresetIsOpaqueAndSet() {
        for (int c : ColorPalette.COLORS) {
            assertEquals(0xFF000000, c & 0xFF000000, String.format("#%08X is not opaque", c));
            assertNotEquals(0, c);
        }
    }

    /** Clicking a swatch writes format(color) into the hex box; the responder parses it back. */
    @Test void everyPresetSurvivesTheHexFieldRoundTrip() {
        for (int c : ColorPalette.COLORS) {
            assertEquals(c, ColorParse.parse(ColorParse.format(c)));
        }
    }

    /**
     * The first sixteen are Minecraft's own dye colours, in the order the game declares them --
     * the palette's whole point is that these read as native. Two anchors rather than sixteen
     * copies: white is the first dye and black the last, so a reorder or an off-by-one shows up
     * here without restating the entire list the implementation is.
     */
    @Test void theDyeColorsAnchorTheList() {
        assertEquals(0xFFF9FFFE, ColorPalette.COLORS[0], "white leads, as it leads DyeColor");
        assertEquals(0xFF1D1D21, ColorPalette.COLORS[15], "black closes the dye block");
    }
}
