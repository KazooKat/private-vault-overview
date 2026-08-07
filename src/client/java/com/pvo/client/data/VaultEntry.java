package com.pvo.client.data;

import com.google.gson.JsonArray;

/**
 * One configured vault. Plain data, no Minecraft types.
 *
 * <p>Every class in this package except {@link ItemCodecs} and {@link ProfileManager} is free of
 * Minecraft types, so the data model and its persistence stay loadable on a bare JVM and unit
 * testable outside the game. Those two are the seam: they exist to talk to the running client.
 */
public class VaultEntry {
	public int id;
	public String displayName;
	public String command;
	public String iconItemId;
	public boolean bookmarked;

	/** Container height in rows. {@code rows == 0 && contents == null} means never seen. */
	public int rows;

	/**
	 * Opaque JSON array of encoded ItemStacks, one per captured container slot.
	 * Its length is the authoritative slot count -- usually {@code rows * 9}, but a
	 * 5-slot hopper is {@code rows == 1} with 5 entries, so consumers must lay out by
	 * {@code rows} and stop at this array's length.
	 */
	public JsonArray contents;

	public long lastSeen;
}
