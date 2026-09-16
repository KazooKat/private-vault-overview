package com.pvo.client.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The full set of a player's vaults, as persisted to disk. */
public class VaultProfile {
	/** The format this code writes. Raise it only alongside a reader that handles the old shape. */
	public static final int CURRENT_FORMAT_VERSION = 1;

	/** What {@link #commandBase} falls back to: the command the mod is named for. */
	public static final String DEFAULT_COMMAND_BASE = "pv";

	/**
	 * The id the pinned ender chest tile carries. Negative, and so outside the space
	 * {@link #nextId} allocates from -- ids there start at 1 and only ever climb -- which is what
	 * makes it safe as a sentinel: no vault can ever be given this id, so no lookup that finds it
	 * can be looking at a vault by mistake.
	 */
	public static final int ENDER_ID = -100;

	/** What {@link #enderChestEntry} ships with, and one of the aliases the matcher recognises. */
	public static final String DEFAULT_ENDER_COMMAND = "ec";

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
	 * Keep the custom order as it is: tiles still show in {@link VaultEntry#sortIndex} order but
	 * can no longer be dragged, and a press on one opens the vault at once, as it does in numeric
	 * mode. Only consulted while {@link #customSort} is on -- see {@link #dragEnabled()} -- and
	 * left alone when that is switched off, so the lock is still where the player left it when
	 * custom sorting comes back.
	 */
	public boolean sortLocked = false;

	/**
	 * May tiles be dragged into a new order right now? Custom sorting on and the lock off. The one
	 * question the gallery asks before treating a press as the start of a drag, so the two settings
	 * cannot be read in different combinations by different callers.
	 */
	public boolean dragEnabled() {
		return customSort && !sortLocked;
	}

	// ---------------------------------------------------------------- performance settings

	/**
	 * Tint the slot behind an enchanted item. This is what stands in for the enchantment glint,
	 * which the gallery never draws: a glinting sprite is re-rendered by the game every frame
	 * instead of served from its item cache, and a wall of enchanted gear is what turns a gallery
	 * of hundreds of cells from cheap into a frame-rate problem. The tint is one coloured slot,
	 * already drawn, in a different colour -- no extra work at all.
	 */
	public boolean enchantMarker = true;

	/**
	 * Draw item sprites only in the tile under the cursor, and a plain filled marker in every
	 * other cell. Each sprite is a model lookup and an atlas blit every frame, and a full window of
	 * full vaults is a thousand of them; a marker is one flat quad. Off by default -- the sprites
	 * are the gallery -- for a player with a hundred vaults and a machine that cannot keep up.
	 */
	public boolean spritesHoveredOnly = false;

	/**
	 * Draw each tile's grid as one dark block instead of a cell per slot. The cells are drawn as
	 * a block plus its gap lines already, so this only saves the lines -- thirteen quads a tile --
	 * and is the last few percent for a gallery that is still too heavy with the sprites off.
	 */
	public boolean flatGrid = false;

	/**
	 * A copy that can be serialised on another thread while this one goes on being edited: every
	 * field and every entry copied, so a star clicked a moment after a save cannot end up half in
	 * the file. Entries share their {@link VaultEntry#contents} arrays, which is safe because
	 * nothing ever edits one in place -- a capture replaces the array whole -- and necessary
	 * because they are nearly all of a profile's weight: three hundred vaults of contents is
	 * sixteen megabytes of JSON, and copying that per save would cost what the thread saves.
	 */
	public VaultProfile snapshot() {
		VaultProfile p = new VaultProfile();
		p.formatVersion = formatVersion;
		p.commandBase = commandBase;
		p.autoNaming = autoNaming;
		p.showStackNumbers = showStackNumbers;
		p.customSort = customSort;
		p.sortLocked = sortLocked;
		p.enchantMarker = enchantMarker;
		p.spritesHoveredOnly = spritesHoveredOnly;
		p.flatGrid = flatGrid;
		p.tileCell = tileCell;
		p.autoAdd = autoAdd;
		p.showEnderChest = showEnderChest;
		p.nextIdFloor = nextIdFloor;
		p.enderChest = enderChest == null ? null : enderChest.copy();

		for (VaultEntry e : entries) {
			p.entries.add(e.copy());
		}

		return p;
	}

	/**
	 * The three mini cell pitches the gallery offers. Small is the size it shipped with, and the
	 * one {@link #effectiveTileCell()} falls back to.
	 */
	public static final int TILE_CELL_SMALL = 12;
	public static final int TILE_CELL_MEDIUM = 15;
	public static final int TILE_CELL_LARGE = 18;

	/**
	 * How many pixels one cell of a tile's mini grid takes, which is the single number the whole
	 * gallery layout is sized from -- see {@code TileLayout.Metrics}.
	 *
	 * <p>Stored as the pitch rather than as a name or an index because that is what the geometry
	 * actually wants: a file saying 18 says what it will be drawn at, and a stored ordinal would
	 * have to be mapped through a table that could be renumbered underneath it. Read through
	 * {@link #effectiveTileCell()}, never directly.
	 */
	public int tileCell = TILE_CELL_SMALL;

	/**
	 * Make a tile for a vault command the player typed but has no tile for. On by default: the
	 * gallery is empty until something fills it, and the player has already said which vault they
	 * want. Turned off, an unrecognised command is simply not ours -- see {@link AutoAdd}.
	 */
	public boolean autoAdd = true;

	/**
	 * The ender chest tile, or {@code null} until something first asks for it.
	 *
	 * <p>A key of its own rather than a member of {@link #entries}, and that is the whole design:
	 * everything that operates on vaults -- {@link #delete}, {@link #orderedIds}, {@link #nextId},
	 * {@link #createNext}, {@link AutoAdd} -- works over that list, so none of them has to have
	 * heard of this tile in order to leave it alone. It is pinned, unnumbered and undeletable by
	 * construction rather than by a special case in each of them.
	 */
	public VaultEntry enderChest = null;

	/**
	 * Show the pinned ender chest tile, and treat its commands as opening it.
	 *
	 * <p>On by default: every server has an ender chest whether or not it has vaults. Turned off it
	 * is not merely hidden -- {@link CommandMatcher#matchWithEnder} stops claiming {@code /ec} as
	 * well, because recording the contents of a container the player has told us not to show them
	 * is not something a display setting should still be doing.
	 */
	public boolean showEnderChest = true;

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
	 * The ender chest tile, made on first access.
	 *
	 * <p>Lazily, so that a profile which has never drawn the tile does not gain a key for it, and a
	 * player who leaves the feature off never has one written to their file at all.
	 *
	 * <p>The id is stamped on every call, not only at creation. It is the sentinel every caller
	 * keys on -- the editor screen it opens, the decode cache the capture invalidates -- and a
	 * hand-edited file that dropped the key would otherwise load a tile claiming id 0 and send all
	 * of them looking for a vault that does not exist.
	 */
	public VaultEntry enderChestEntry() {
		if (enderChest == null) {
			enderChest = new VaultEntry();
			enderChest.displayName = "Ender Chest";
			enderChest.command = DEFAULT_ENDER_COMMAND; // wire form, as every stored command is
			enderChest.iconItemId = "minecraft:ender_chest";
		}

		enderChest.id = ENDER_ID;
		return enderChest;
	}

	/**
	 * {@link #byId}, plus {@link #ENDER_ID} for the ender chest.
	 *
	 * <p>The one lookup that knows the sentinel, so that the places which genuinely mean "the tile
	 * this id names" -- the gallery, the editor, the capture commit -- say so in one call, and
	 * every other reader of {@code byId} keeps its answer of "a configured vault, or nothing".
	 */
	public VaultEntry byIdOrEnder(int id) {
		return id == ENDER_ID ? enderChestEntry() : byId(id);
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

	/**
	 * The cell pitch to actually draw at: {@link #tileCell} when it names a size this mod offers,
	 * and the small one when it does not.
	 *
	 * <p>The clamp is not tidiness. Every span in the tile geometry is derived from this number, so
	 * a hand-edited zero would put nine columns in a tile 16px wide and stack every cell on the
	 * same pixel, and a hand-edited 400 would make a single tile wider than the window. Clamped at
	 * the read, exactly as {@link #effectiveCommandBase()} is and for the same reason: an explicit
	 * JSON null or nonsense value overwrites the field initializer, so a load-time repair would
	 * have to be a second place that knows the rule.
	 */
	public int effectiveTileCell() {
		return switch (tileCell) {
			case TILE_CELL_MEDIUM, TILE_CELL_LARGE -> tileCell;
			default -> TILE_CELL_SMALL;
		};
	}

	/**
	 * The next size along, wrapping large back to small -- what the settings screen's cycling
	 * button writes.
	 *
	 * <p>Anything that is not one of the three rejoins the cycle at small, which is the same answer
	 * {@link #effectiveTileCell()} gives it: a profile showing small tiles because its stored size
	 * was nonsense must not appear to skip a step when the player clicks the button.
	 */
	public static int nextTileCell(int cell) {
		return switch (cell) {
			case TILE_CELL_SMALL -> TILE_CELL_MEDIUM;
			case TILE_CELL_MEDIUM -> TILE_CELL_LARGE;
			default -> TILE_CELL_SMALL;
		};
	}

	/** One past the highest order position in use, which is where an appended vault belongs. */
	private int nextSortIndex() {
		return entries.stream().mapToInt(e -> e.sortIndex).max().orElse(-1) + 1;
	}

	/**
	 * The vault number a new tile should open: the smallest positive integer no existing tile
	 * already commands.
	 *
	 * <p>Not the id. Ids are a private sequence that never reuses a number; a vault number names a
	 * vault on the server, and two tiles sending the same command is a bug -- only the first of
	 * them ever matches a send ({@link CommandMatcher#match} takes the first hit), so the second is
	 * dead the moment it is made. Auto-add is what made that reachable: typing {@code /pv 2} into
	 * an empty profile leaves id 1 commanding vault 2, and numbering the next tile by its id would
	 * have built {@code pv 2} a second time.
	 *
	 * <p>Compared normalized, the same reduction matching uses, so a command stored as
	 * {@code "/PV  2"} still counts as vault 2 being taken. Entries with no command are not
	 * counted: a blank normalizes to the empty string, which is not any vault's number.
	 *
	 * <p>Each taken number costs a distinct entry, so one more than the entry count is always free
	 * and the search is bounded by it.
	 */
	private int nextFreeCommandNumber() {
		Set<String> taken = new HashSet<>();

		for (VaultEntry e : entries) {
			String normalized = CommandMatcher.normalize(e.command);

			if (!normalized.isEmpty()) {
				taken.add(normalized);
			}
		}

		String base = effectiveCommandBase();

		for (int k = 1; k <= entries.size(); k++) {
			if (!taken.contains(CommandMatcher.normalize(base + " " + k))) {
				return k;
			}
		}

		return entries.size() + 1;
	}

	/** Appends a vault with default name, command, icon and order position, and returns it. */
	public VaultEntry createNext() {
		int id = nextId();
		int number = nextFreeCommandNumber();
		VaultEntry e = new VaultEntry();
		e.id = id;
		e.displayName = "Vault " + number;
		e.command = effectiveCommandBase() + " " + number; // stored without the leading slash
		e.iconItemId = "minecraft:chest";
		e.sortIndex = nextSortIndex();
		entries.add(e);
		nextIdFloor = Math.max(nextIdFloor, id + 1);
		return e;
	}

	public void delete(int id) {
		entries.removeIf(e -> e.id == id);
	}

	// ---------------------------------------------------------------- tile order

	/**
	 * Every vault's id, in the order its tile should appear.
	 *
	 * <p>Numeric mode is by id, not by the order the entries happen to sit in the file: two vaults
	 * are told apart by their id everywhere else, and a hand-edited profile whose entries are out
	 * of file order would otherwise show a numbering that skips about.
	 *
	 * <p>Custom mode is by {@link VaultEntry#sortIndex}, ties broken by id. The tie-break is what
	 * makes a profile written before that field existed -- every index 0 -- come back in exactly
	 * the order it already had, rather than in whatever order the sort happened to leave it.
	 *
	 * <p>The bookmarked/normal split is not applied here. It is the caller's, and it happens after
	 * this, so a bookmarked vault keeps its place relative to the other bookmarked ones.
	 */
	public List<Integer> orderedIds(boolean customSort) {
		return orderedEntries(customSort).stream().map(e -> e.id).toList();
	}

	/**
	 * The entries themselves in the order of {@link #orderedIds}, for a caller that needs more
	 * than the id of each -- the gallery, which splits them by bookmark on every frame. Handing
	 * back the entries spares it a {@link #byId} scan per id, which at a few hundred vaults is a
	 * few hundred passes over the list per frame for nothing.
	 */
	public List<VaultEntry> orderedEntries(boolean customSort) {
		Comparator<VaultEntry> order = customSort
				? Comparator.comparingInt((VaultEntry e) -> e.sortIndex).thenComparingInt(e -> e.id)
				: Comparator.comparingInt(e -> e.id);

		return entries.stream().sorted(order).toList();
	}

	/**
	 * Moves one vault's tile to sit immediately before another's, and renumbers every
	 * {@link VaultEntry#sortIndex} to 0..n-1 afterwards.
	 *
	 * <p>The renumber is not tidiness. Every drop starts by reading the current order, so leaving
	 * gaps or ties behind would make the next drop's starting point depend on the history of the
	 * ones before it; contiguous from zero means each drop starts from exactly what is on screen.
	 *
	 * @param draggedId          the vault being moved. Unknown here means the profile changed
	 *                           underneath the drag, and nothing is touched -- not even the
	 *                           renumber, since there is no move to record.
	 * @param targetIdOrMinusOne the vault to land in front of, or {@code -1} for the end slot. An
	 *                           id no longer in the profile is treated as the end slot too: the
	 *                           tile it named is gone, and the end is the answer that loses no
	 *                           other vault's position.
	 */
	public void moveBefore(int draggedId, int targetIdOrMinusOne) {
		if (byId(draggedId) == null) {
			return;
		}

		if (draggedId == targetIdOrMinusOne) {
			// Dropped on itself. Still renumbered, so "after a move the indices are 0..n-1" holds
			// for every call rather than for all but this one.
			applyOrder(orderedIds(true));
			return;
		}

		List<Integer> order = new ArrayList<>(orderedIds(true));
		order.remove(Integer.valueOf(draggedId));

		int at = order.indexOf(targetIdOrMinusOne);

		if (at < 0) {
			order.add(draggedId);
		} else {
			order.add(at, draggedId);
		}

		applyOrder(order);
	}

	/**
	 * Turns custom sorting on or off, stamping an order onto the entries when it goes on and they
	 * do not already carry one.
	 *
	 * <p>To be clear about what this is <em>not</em> for: an all-zero profile is already draggable.
	 * {@link #orderedIds} breaks the ties by id, {@code TileLayout.insertionIndex} works off the
	 * resulting rectangles, and {@link #moveBefore} renumbers on its own, so the first drop would
	 * sort itself out. Nothing depends on this having run.
	 *
	 * <p>What it buys is that the file says what the order is. A wall of zeroes only means "id
	 * order" via a tie-break in code; 0..n-1 states the arrangement outright, which is what anyone
	 * reading or hand-editing the JSON sees, and it is the point at which the order stops being a
	 * default and starts being the player's. Doing it on enable rather than on the first drag also
	 * means the two are the same thing -- a player who turns the mode on and reorders nothing still
	 * has their order recorded.
	 *
	 * <p>"Do not already carry one" is measured as distinctness, not as "equals 0..n-1": distinct
	 * indices are an order, gaps and all, and overwriting them would throw away an arrangement the
	 * player made by hand the first time they turned the mode off and on again.
	 */
	public void setCustomSort(boolean on) {
		customSort = on;

		if (on && !hasDistinctSortIndices()) {
			// Numeric order, deliberately: it is what was on screen the instant before the switch,
			// so turning the mode on never makes the gallery jump.
			applyOrder(orderedIds(false));
		}
	}

	private boolean hasDistinctSortIndices() {
		Set<Integer> seen = new HashSet<>();

		for (VaultEntry e : entries) {
			if (!seen.add(e.sortIndex)) {
				return false;
			}
		}

		return true;
	}

	/** Writes {@code order} onto the entries as sort indices 0..n-1. */
	private void applyOrder(List<Integer> order) {
		for (int i = 0; i < order.size(); i++) {
			VaultEntry e = byId(order.get(i));

			if (e != null) {
				e.sortIndex = i;
			}
		}
	}
}
