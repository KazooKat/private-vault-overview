package com.pvo.client.data;

/**
 * The hex colour a player types in the vault editor, to and from the ARGB int stored on
 * {@link VaultEntry#colorArgb}. Plain string handling, no Minecraft types, so it can be unit
 * tested on a bare JVM -- see {@link VaultEntry} for which classes in this package share that.
 *
 * <p>{@link #parse} runs on every keystroke in that field, so it answers anything it does not
 * understand with "no colour" rather than throwing: a half-typed {@code "#33"} is the normal state
 * of the field, not an error, and an exception raised from a responder would take the screen down
 * mid-edit.
 */
public final class ColorParse {
	private static final int RGB_DIGITS = 6;

	/** ARGB with the alpha byte fully on. Every colour this class hands back carries it. */
	private static final int OPAQUE = 0xFF000000;

	private ColorParse() {
	}

	/**
	 * The colour named by {@code text}, as an opaque ARGB int, or {@code 0} for none.
	 *
	 * <p>Accepts exactly {@code RRGGBB} or {@code #RRGGBB}, in either case, with surrounding
	 * whitespace allowed. Anything else -- too few digits, too many, a non-hex character, an
	 * {@code 0x} prefix, a colour name -- is not a colour, and neither is blank.
	 *
	 * <p>Pure black is a colour like any other, despite {@code 0} meaning unset: forcing the alpha
	 * byte on makes {@code 000000} into {@code 0xFF000000}, which is not zero. That is the whole
	 * reason the alpha is applied here rather than left to the renderer -- storing the bare
	 * {@code 0x000000} the player typed would be indistinguishable from having typed nothing.
	 *
	 * @param text what is in the field, which may be null, blank or half-typed
	 * @return the opaque ARGB colour, or {@code 0} meaning no colour is set. Never throws
	 */
	public static int parse(String text) {
		if (text == null) {
			return 0;
		}

		String s = text.trim();

		if (s.startsWith("#")) {
			s = s.substring(1);
		}

		if (s.length() != RGB_DIGITS) {
			return 0;
		}

		int rgb = 0;

		for (int i = 0; i < RGB_DIGITS; i++) {
			int digit = hexDigit(s.charAt(i));

			if (digit < 0) {
				return 0;
			}

			rgb = (rgb << 4) | digit;
		}

		return OPAQUE | rgb;
	}

	/**
	 * The value of one hex digit, or {@code -1} if the character is not one.
	 *
	 * <p>Written out rather than deferring to {@link Integer#parseInt}, which would accept a
	 * leading sign and the digits of every script -- {@code "+3366C"} and Arabic-Indic numerals
	 * both parse there, and neither is a colour anyone typed on this keyboard.
	 */
	private static int hexDigit(char c) {
		if (c >= '0' && c <= '9') {
			return c - '0';
		}

		if (c >= 'a' && c <= 'f') {
			return c - 'a' + 10;
		}

		if (c >= 'A' && c <= 'F') {
			return c - 'A' + 10;
		}

		return -1;
	}

	/**
	 * The stored colour as the field shows it: {@code #RRGGBB}, or empty for none.
	 *
	 * <p>The exact inverse of {@link #parse} for every value the field can produce, which is what
	 * makes the editor round trip: opening a vault and closing it without typing seeds the box and
	 * writes the same value straight back.
	 *
	 * <p>The alpha byte is dropped rather than shown. A colour hand-edited into the JSON as a bare
	 * {@code 0x003366CC} still has its digits displayed -- only exactly {@code 0} is unset.
	 *
	 * @param colorArgb the stored colour, or {@code 0} for none
	 * @return {@code "#RRGGBB"} in upper case, or {@code ""} when no colour is set
	 */
	public static String format(int colorArgb) {
		if (colorArgb == 0) {
			return "";
		}

		return String.format("#%06X", colorArgb & 0xFFFFFF);
	}
}
