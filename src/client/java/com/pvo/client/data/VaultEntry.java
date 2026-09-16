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

	/**
	 * Tile tint as ARGB, or {@code 0} for "no colour chosen" -- which is why 0 rather than a
	 * sentinel: fully transparent is not a colour anyone can pick, so it is free to mean unset.
	 * Renderers must force the alpha byte on before drawing, since a hex the player typed as
	 * {@code RRGGBB} arrives here with alpha 0.
	 */
	public int colorArgb = 0;

	/**
	 * Position in the player's custom order, ascending, ties broken by id. Only consulted when
	 * the profile has custom sorting on; numeric mode ignores it entirely. A vault from a profile
	 * written before this field existed reads back as 0, which puts the untouched ones first in
	 * id order -- the same order they had.
	 */
	public int sortIndex = 0;

	/**
	 * A field-for-field copy that shares {@link #contents}. See {@link VaultProfile#snapshot} for
	 * why sharing the array is both safe and the point.
	 */
	public VaultEntry copy() {
		VaultEntry e = new VaultEntry();
		e.id = id;
		e.displayName = displayName;
		e.command = command;
		e.iconItemId = iconItemId;
		e.bookmarked = bookmarked;
		e.rows = rows;
		e.contents = contents;
		e.lastSeen = lastSeen;
		e.colorArgb = colorArgb;
		e.sortIndex = sortIndex;
		return e;
	}
}
