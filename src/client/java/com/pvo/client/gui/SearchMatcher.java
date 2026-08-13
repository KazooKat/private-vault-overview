package com.pvo.client.gui;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Decides whether one item answers the gallery's search box. Pure text: no Minecraft types, so the
 * rule the player actually feels is unit testable on a bare JVM -- the same split
 * {@link TileLayout} draws for the gallery's geometry.
 *
 * <p>Two things ask about a query and they must agree: {@link #matches} decides a cell, and
 * {@link #isActive} decides whether any cell is asked at all. Both read "blank" the same way here,
 * so a query of spaces cannot end up dimming a whole gallery against nothing.
 */
public final class SearchMatcher {
	private SearchMatcher() {
	}

	/** What a search says about one cell, and therefore how the gallery draws it. */
	public enum Hit {
		/** The item in the cell answered the query. Outlined. */
		DIRECT,

		/** The item did not, but something packed inside it did. Outlined in the other colour. */
		INSIDE,

		/** Neither. Dimmed. */
		MISS,

		/** No search is running, so the cell is drawn plain -- neither outlined nor dimmed. */
		NONE
	}

	/**
	 * How one cell should be drawn for {@code query}.
	 *
	 * <p>The precedence is the whole point of gathering it here: an item that answers in its own
	 * right is a {@link Hit#DIRECT} hit even when it is also a box with a match inside, because
	 * "the thing you asked for is here" is a better answer than "it is in this box". A shulker box
	 * of diamonds found by the word "diamond" is {@link Hit#INSIDE}; the same box found by the word
	 * "shulker" is {@link Hit#DIRECT}.
	 *
	 * <p>Both tests are supplied lazily and asked in that order, so the walk into a container --
	 * far and away the expensive one -- never runs for a cell the cheap test already answered.
	 *
	 * @param self   whether the item itself matches
	 * @param inside whether anything packed inside it does; only asked when {@code self} says no
	 */
	public static Hit hit(String query, BooleanSupplier self, BooleanSupplier inside) {
		if (!isActive(query)) {
			return Hit.NONE;
		}

		if (self.getAsBoolean()) {
			return Hit.DIRECT;
		}

		return inside.getAsBoolean() ? Hit.INSIDE : Hit.MISS;
	}

	/**
	 * Is there a search to run? False for a query that is null, empty or only spaces -- the state
	 * the box spends nearly all its life in, and the one in which nothing is filtered or dimmed.
	 */
	public static boolean isActive(String query) {
		return query != null && !query.isBlank();
	}

	/**
	 * Does an item answer {@code query}?
	 *
	 * <p>Case-insensitive containment against either the item's registry path or the name the
	 * player sees, so "dia" finds {@code diamond_ore} and "block of" finds a renamed stack. An
	 * inactive query matches everything, which is what makes "no search" and "a search that
	 * matches all of it" the same picture rather than an empty gallery.
	 *
	 * <p>Every argument is optional: an item with no registry key and no name simply matches
	 * nothing, rather than throwing partway through a frame.
	 */
	public static boolean matches(String query, String idPath, String displayName) {
		if (!isActive(query)) {
			return true;
		}

		// Trimmed, so a trailing space left by the player -- or by pasting -- does not stop the
		// query matching what they can plainly see it should.
		String needle = query.trim().toLowerCase(Locale.ROOT);
		return contains(idPath, needle) || contains(displayName, needle);
	}

	/** {@code haystack} lowercased against an already-lowercased needle, null tolerated. */
	private static boolean contains(String haystack, String needle) {
		return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needle);
	}
}
