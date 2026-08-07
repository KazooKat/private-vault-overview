package com.pvo.client.data;

import java.util.Locale;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * Decides whether a command the player just sent is one of their configured vault
 * commands. Plain string handling, no Minecraft types, so it can be unit tested on a
 * bare JVM -- see {@link VaultEntry} for which classes in this package share that.
 */
public final class CommandMatcher {
	private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

	private CommandMatcher() {
	}

	/**
	 * Reduces a command to the form used for comparison: no surrounding whitespace, no
	 * leading slash, internal whitespace runs collapsed to one space, lowercased.
	 *
	 * <p>Stored commands are user-editable free text and deserialized commands may be
	 * absent from the JSON entirely, so {@code null} normalizes to the empty string
	 * rather than throwing -- this runs on every chat send and must not break it.
	 */
	public static String normalize(String raw) {
		if (raw == null) {
			return "";
		}

		String s = raw.trim();

		if (s.startsWith("/")) {
			// Trimmed again because "/ pv 2" would otherwise keep its leading space:
			// collapsing whitespace runs shortens that space, it does not remove it.
			s = s.substring(1).trim();
		}

		return WHITESPACE_RUN.matcher(s).replaceAll(" ").toLowerCase(Locale.ROOT);
	}

	/**
	 * Finds the vault whose command the player just sent, comparing normalized forms
	 * for full equality -- never by prefix, so "pvx 1" does not match "pv 1". First
	 * match in entry order wins.
	 *
	 * @param sentCommand the command as delivered by the send event: no leading slash,
	 *                    not yet normalized. A leading slash is tolerated if present,
	 *                    so callers need not strip one defensively.
	 * @return the matching entry's id, or empty if no entry matches
	 */
	public static OptionalInt match(String sentCommand, VaultProfile profile) {
		if (profile == null) {
			return OptionalInt.empty();
		}

		String sent = normalize(sentCommand);

		// A blank send matches nothing: otherwise a lone "/" would match any entry
		// whose command is blank or missing from the JSON.
		if (sent.isEmpty()) {
			return OptionalInt.empty();
		}

		for (VaultEntry e : profile.entries) {
			if (sent.equals(normalize(e.command))) {
				return OptionalInt.of(e.id);
			}
		}

		return OptionalInt.empty();
	}
}
