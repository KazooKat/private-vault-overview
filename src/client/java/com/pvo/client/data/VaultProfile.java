package com.pvo.client.data;

import java.util.ArrayList;
import java.util.List;

/** The full set of a player's vaults, as persisted to disk. */
public class VaultProfile {
	/** The format this code writes. Raise it only alongside a reader that handles the old shape. */
	public static final int CURRENT_FORMAT_VERSION = 1;

	/** What {@link #commandBase} falls back to: the command the mod is named for. */
	public static final String DEFAULT_COMMAND_BASE = "pv";

	/**
	 * Which revision of the profile format this file is. Written on every save; a file from
	 * before the stamp existed leaves this initialiser untouched, which is correct -- version 1
	 * is exactly the shape those files have.
	 */
	public int formatVersion = CURRENT_FORMAT_VERSION;

	public List<VaultEntry> entries = new ArrayList<>();

	/**
	 * First word of the command a new vault opens with, stored in wire form (no leading slash).
	 * Servers vary -- {@code /pv}, {@code /vault}, {@code /pvault} -- so this is per profile, and
	 * per profile means per server. Only new commands are built from it: changing it leaves the
	 * commands already stored on existing vaults alone.
	 */
	public String commandBase = DEFAULT_COMMAND_BASE;

	/** Rename a vault to its container's title whenever one is captured. */
	public boolean autoNaming = false;

	/** Draw the stack size in the corner of every cell holding more than one item. */
	public boolean showStackNumbers = false;

	/** Order tiles by {@link VaultEntry#sortIndex} instead of by id, and allow drag reordering. */
	public boolean customSort = false;

	/**
	 * Lower bound for the next id, raised on every create and never lowered. Persisted
	 * so that deleting the highest-numbered vault does not make its id available again
	 * across a save/load cycle.
	 */
	public int nextIdFloor = 1;

	/**
	 * True when this profile came back from {@link ProfileStore#load} because the file
	 * on disk was unreadable and got set aside as {@code .bak}, rather than because it
	 * was absent. Not persisted -- it describes one load, not the profile.
	 */
	public transient boolean wasCorrupt;

	/**
	 * True when {@link #wasCorrupt} is set but the {@code .bak} move failed, so the unreadable
	 * file is still sitting at the profile path. Not persisted -- it describes one load. Callers
	 * must not save over that path: the file is the player's only copy of their vaults, and
	 * unreadable to us is not the same as unrecoverable to them.
	 */
	public transient boolean backupFailed;

	/** Next unused id: never reuses one, even after the entry holding it is deleted. */
	public int nextId() {
		int maxUsed = entries.stream().mapToInt(e -> e.id).max().orElse(0);
		return Math.max(maxUsed + 1, nextIdFloor);
	}

	public VaultEntry byId(int id) {
		return entries.stream().filter(e -> e.id == id).findFirst().orElse(null);
	}

	/**
	 * The command base to actually build commands from, in wire form. A profile whose base was
	 * cleared in settings or emptied by hand would otherwise produce a command of " 4" or
	 * "null 4", and that string is what gets sent to the server, so an unusable base falls back
	 * to the default rather than being written into a vault the player then has to fix by hand.
	 *
	 * <p>Reduced by {@link CommandMatcher#forSending} rather than by a trim of its own, so a base
	 * the player typed as "/pv" -- the honest answer to "what is the command?" -- loses its chat
	 * slash here instead of being baked into every command created afterwards. That also covers
	 * null and blank, both of which it returns empty for.
	 */
	public String effectiveCommandBase() {
		String s = CommandMatcher.forSending(commandBase);
		return s.isEmpty() ? DEFAULT_COMMAND_BASE : s;
	}

	/** One past the highest order position in use, which is where an appended vault belongs. */
	private int nextSortIndex() {
		return entries.stream().mapToInt(e -> e.sortIndex).max().orElse(-1) + 1;
	}

	/** Appends a vault with default name, command, icon and order position, and returns it. */
	public VaultEntry createNext() {
		int id = nextId();
		VaultEntry e = new VaultEntry();
		e.id = id;
		e.displayName = "Vault " + id;
		e.command = effectiveCommandBase() + " " + id; // stored without the leading slash
		e.iconItemId = "minecraft:chest";
		e.sortIndex = nextSortIndex();
		entries.add(e);
		nextIdFloor = Math.max(nextIdFloor, id + 1);
		return e;
	}

	public void delete(int id) {
		entries.removeIf(e -> e.id == id);
	}
}
