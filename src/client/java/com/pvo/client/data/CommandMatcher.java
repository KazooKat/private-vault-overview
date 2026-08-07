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
	 * The command as it goes on the wire: the player's chat slash removed, case and spacing
	 * preserved.
	 *
	 * <p>Run once, when the player types the command into the editor, and the result is what gets
	 * stored -- so the stored form is already the wire form and the send path passes it through
	 * untouched. Running this a second time at send would strip a second slash and turn a stored
	 * {@code /set stone} into {@code set stone}, which is a different command.
	 *
	 * <p>Distinct from {@link #normalize} on purpose. Normalizing exists to make comparison
	 * case and whitespace insensitive, and those same reductions are wrong on the way out:
	 * lowercasing would send {@code pv myvault} for a vault called {@code MyVault}, and
	 * collapsing whitespace runs would corrupt a quoted argument that legitimately contains
	 * them. What the player wrote is what gets sent.
	 *
	 * <p>Sending the unreduced form does not cost a capture: matching normalizes both the sent
	 * command and the stored one, so a mixed-case send still arms its own vault.
	 *
	 * @param raw the stored command, which may be null or carry a leading slash
	 * @return a command safe to hand to {@code sendCommand}: never null, with one leading slash
	 *         stripped. Exactly one -- {@code //pv 2} comes back as {@code /pv 2}, because a
	 *         second slash is part of the command name on servers that use one
	 */
	public static String forSending(String raw) {
		if (raw == null) {
			return "";
		}

		String s = raw.trim();

		if (s.startsWith("/")) {
			// Trimmed again for the same reason normalize does it: "/ pv 2" would otherwise
			// keep the space the slash was hiding.
			s = s.substring(1).trim();
		}

		return s;
	}

	/**
	 * The stored command as it is shown in an editable field: what the player would type into
	 * chat, which is exactly one slash more than what is stored.
	 *
	 * <p>The inverse of {@link #forSending}, and the pair is what makes an editor round trip
	 * lossless: {@code forSending(displayForm(s))} is {@code s} for every stored command, because
	 * storage has already trimmed it. Building the display form the other way round -- stripping
	 * the slash off the stored value and putting one back -- looks equivalent and is not: a
	 * command that really does begin with a slash, as WorldEdit's {@code //set} does, is stored as
	 * {@code /set} and would come back flattened to {@code set}, silently editing the player's
	 * command every time they opened the screen.
	 *
	 * @param stored the stored command, which may be null or blank
	 * @return the command with its chat slash, never null. Nothing stored yields a bare {@code "/"}
	 *         rather than an empty field, which shows where the command goes and still round trips
	 *         back to nothing
	 */
	public static String displayForm(String stored) {
		if (stored == null || stored.isBlank()) {
			return "/";
		}

		return "/" + stored.trim();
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
