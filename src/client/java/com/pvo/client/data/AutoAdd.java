package com.pvo.client.data;

import java.util.OptionalInt;

/**
 * Turns a vault command the player typed by hand into a tile for it. Plain string handling, no
 * Minecraft types, so it can be unit tested on a bare JVM -- see {@link VaultEntry} for which
 * classes in this package share that.
 *
 * <p>The point is that a player should not have to configure a vault twice. They already tell the
 * server which vault they want by typing {@code /pv 7}; if no tile matches that, the command still
 * says everything a tile needs, so one gets made and armed rather than the send going to waste.
 * Only commands of exactly the configured shape qualify -- see {@link #parseIndex}.
 */
public final class AutoAdd {
	/**
	 * Most digits a vault number may have. Bounded so {@link Integer#parseInt} cannot overflow on
	 * a command the player typed: nine digits is under {@link Integer#MAX_VALUE}, and no server
	 * has a billion vaults.
	 */
	private static final int MAX_DIGITS = 9;

	private AutoAdd() {
	}

	/**
	 * The vault number in a command of exactly the form {@code <base> <positive integer>}.
	 *
	 * <p>Both sides are reduced by {@link CommandMatcher#normalize}, so the comparison ignores
	 * case, a leading chat slash and whitespace runs -- the same reductions matching uses, which is
	 * what makes an auto-added tile match the command that created it on the next send.
	 *
	 * <p>Deliberately strict. This runs on commands the mod does <em>not</em> recognise, so a loose
	 * rule would invent vaults out of other mods' commands: nothing is added for a trailing
	 * argument ({@code pv 7 give}), a longer word ({@code pvx 7}), a missing number ({@code pv}),
	 * or a number that is not a plain positive decimal ({@code pv 0}, {@code pv -3}, {@code pv 1.5}).
	 * Leading zeros are refused too, because the tile's command is rebuilt from the parsed number
	 * and {@code pv 007} would be stored as {@code pv 7} -- a different command than the one sent.
	 *
	 * <p>The base is matched as literal text, never compiled as a pattern: it is free text from the
	 * settings screen and may contain regex metacharacters.
	 *
	 * @param sentCommand the command as delivered by the send event; a leading slash is tolerated,
	 *                    and null or blank simply yields empty
	 * @param commandBase the profile's base, normally from {@link VaultProfile#effectiveCommandBase}.
	 *                    A blank base yields empty rather than matching every bare number
	 * @return the vault number, or empty if the command is not one of ours
	 */
	public static OptionalInt parseIndex(String sentCommand, String commandBase) {
		String base = CommandMatcher.normalize(commandBase);
		if (base.isEmpty()) {
			return OptionalInt.empty();
		}

		String sent = CommandMatcher.normalize(sentCommand);

		// The space is part of the prefix: without it "pvx 7" would pass for base "pv".
		String prefix = base + " ";
		if (!sent.startsWith(prefix)) {
			return OptionalInt.empty();
		}

		String tail = sent.substring(prefix.length());
		if (!isPlainPositiveInteger(tail)) {
			return OptionalInt.empty();
		}

		return OptionalInt.of(Integer.parseInt(tail));
	}

	/**
	 * Whether the whole string is a positive decimal integer small enough to parse: no sign, no
	 * leading zero, no separators, and nothing after it.
	 *
	 * <p>Digits are tested by range rather than by {@link Character#isDigit}, which is true of the
	 * digits of every script -- and {@code parseInt} accepts those, so an Arabic-Indic numeral
	 * would otherwise be a vault number that no keyboard here can reproduce.
	 */
	private static boolean isPlainPositiveInteger(String s) {
		if (s.isEmpty() || s.length() > MAX_DIGITS) {
			return false;
		}

		// Rules out both "0" and "007" in one test.
		if (s.charAt(0) < '1' || s.charAt(0) > '9') {
			return false;
		}

		for (int i = 1; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c < '0' || c > '9') {
				return false;
			}
		}

		return true;
	}

	/**
	 * The tile for vault {@code vaultNumber}, creating it if the profile has none.
	 *
	 * <p>Idempotent by command: an entry whose stored command already normalizes to this one is
	 * returned untouched, keeping the player's own name, icon and colour rather than adding a
	 * second tile that opens the same vault.
	 *
	 * <p>A created entry gets its id, icon and order position from {@link VaultProfile#createNext},
	 * so auto-added and hand-added vaults are numbered by the same rule. The vault number is not an
	 * id -- it appears only in the name and the command, because the server's vault 7 may well be
	 * the player's first tile.
	 *
	 * @param profile the profile to look in and add to; must not be null
	 * @param vaultNumber the vault's number on the server, as returned by {@link #parseIndex}
	 * @return the existing or newly created entry, never null
	 */
	public static VaultEntry createFor(VaultProfile profile, int vaultNumber) {
		String command = profile.effectiveCommandBase() + " " + vaultNumber;
		String wanted = CommandMatcher.normalize(command);

		for (VaultEntry e : profile.entries) {
			if (wanted.equals(CommandMatcher.normalize(e.command))) {
				return e;
			}
		}

		VaultEntry e = profile.createNext();
		e.displayName = "Vault " + vaultNumber;
		e.command = command; // already wire form: the base is reduced by effectiveCommandBase
		return e;
	}
}
