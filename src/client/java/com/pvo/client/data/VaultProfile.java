package com.pvo.client.data;

import java.util.ArrayList;
import java.util.List;

/** The full set of a player's vaults, as persisted to disk. */
public class VaultProfile {
	/** The format this code writes. Raise it only alongside a reader that handles the old shape. */
	public static final int CURRENT_FORMAT_VERSION = 1;

	/**
	 * Which revision of the profile format this file is. Written on every save; a file from
	 * before the stamp existed leaves this initialiser untouched, which is correct -- version 1
	 * is exactly the shape those files have.
	 */
	public int formatVersion = CURRENT_FORMAT_VERSION;

	public List<VaultEntry> entries = new ArrayList<>();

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

	/** Appends a vault with default name, command and icon, and returns it. */
	public VaultEntry createNext() {
		int id = nextId();
		VaultEntry e = new VaultEntry();
		e.id = id;
		e.displayName = "Vault " + id;
		e.command = "pv " + id; // stored without the leading slash
		e.iconItemId = "minecraft:chest";
		entries.add(e);
		nextIdFloor = Math.max(nextIdFloor, id + 1);
		return e;
	}

	public void delete(int id) {
		entries.removeIf(e -> e.id == id);
	}
}
