package com.pvo.client.data;

/**
 * The 24 preset colours the vault editor offers beside its hex field. Plain ints, no Minecraft
 * types, so it unit tests on a bare JVM -- the same split the rest of this package draws.
 *
 * <p>The first sixteen are Minecraft's own dye colours, in the order {@code DyeColor} declares
 * them, with the exact texture-diffuse values read out of the 26.2 jar -- these are the colours
 * the player already knows from wool and shulker boxes, so a vault tinted "lime" matches the lime
 * things sitting inside it. Not referenced from {@code DyeColor} at runtime, deliberately: that
 * would drag a Minecraft class into the one package kept free of them, to import sixteen numbers
 * that have not moved since 1.14.
 *
 * <p>The last eight are useful colours the dye set lacks: gold for "the good vault", a darker
 * teal and navy, pastels the dyes only approximate. All 24 are opaque -- {@code 0} means "no
 * colour" everywhere in this mod, and a preset that stored as unset would be a button that does
 * nothing.
 */
public final class ColorPalette {
	/** Opaque ARGB, dye colours first. Indexed by the editor's swatch grid, left to right. */
	public static final int[] COLORS = {
			// The sixteen DyeColor diffuse colours, WHITE .. BLACK in declaration order.
			0xFFF9FFFE, // white
			0xFFF9801D, // orange
			0xFFC74EBD, // magenta
			0xFF3AB3DA, // light blue
			0xFFFED83D, // yellow
			0xFF80C71F, // lime
			0xFFF38BAA, // pink
			0xFF474F52, // gray
			0xFF9D9D97, // light gray
			0xFF169C9C, // cyan
			0xFF8932B8, // purple
			0xFF3C44AA, // blue
			0xFF835432, // brown
			0xFF5E7C16, // green
			0xFFB02E26, // red
			0xFF1D1D21, // black
			// Eight the dye set does not cover.
			0xFFFFAA00, // gold
			0xFF008080, // teal
			0xFF87CEEB, // sky
			0xFFB57EDC, // lavender
			0xFF98FF98, // mint
			0xFFFF69B4, // hot pink
			0xFF800000, // maroon
			0xFF000080, // navy
	};

	private ColorPalette() {
	}
}
