package com.pvo.client.gui;

import java.util.Locale;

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
