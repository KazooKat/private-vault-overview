package com.pvo.client.gui;

import com.pvo.client.data.ColorPalette;
import com.pvo.client.data.ColorParse;
import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The editor for one vault: its name, the command that opens it, its icon, whether it is
 * bookmarked, and the way to delete it.
 *
 * <p>Also the editor for the pinned ender chest tile, which is opened with
 * {@link VaultProfile#ENDER_ID} and is looked up by {@code byIdOrEnder} rather than {@code byId}
 * for that reason. Two of its controls are dropped there; see {@link #editingEnderChest()}.
 *
 * <p>Edits are written straight through to the {@link VaultEntry} as they are typed and saved on
 * the way out, so there is no separate model to keep in step and nothing to lose by taking a
 * detour through {@link IconPickerScreen}. The entry is looked up by id on every use rather than
 * held: the profile can be replaced underneath this screen -- a disconnect swaps it -- and a held
 * reference would go on editing an entry nobody can see.
 */
public class EditVaultScreen extends Screen {
	private static final int COL_W = 200;
	private static final int ROW_H = 20;

	/** Room for a caption line above a field: one line of text plus a pixel of air. */
	private static final int LABEL_H = 11;

	private static final int GAP = 8;

	/** Delete and Done share the column, split down the middle. */
	private static final int HALF_W = (COL_W - GAP) / 2;

	/**
	 * The preset colour grid: two rows of twelve {@link #SWATCH}px squares on this pitch, which
	 * is what fits 24 colours inside {@link #COL_W} without shrinking the squares past clickable.
	 */
	private static final int SWATCH_PITCH = 16;
	private static final int SWATCHES_PER_ROW = 12;
	private static final int PALETTE_ROWS = 2;
	private static final int PALETTE_H = PALETTE_ROWS * SWATCH_PITCH;

	/** Name, command and colour boxes, the preset grid, then icon, bookmark and the bottom row. */
	private static final int BLOCK_H = (LABEL_H + ROW_H + GAP) * 3 + (PALETTE_H + GAP) + (ROW_H + GAP) * 2 + ROW_H;

	/** The same block without the bookmark row, which the ender chest's editor does not show. */
	private static final int ENDER_BLOCK_H = BLOCK_H - (ROW_H + GAP);

	/** Clear of the title, and never so high that the block runs off a short window. */
	private static final int MIN_TOP = 34;

	private static final int MAX_NAME_LEN = 64;

	/** Vanilla's own chat/command limit; a longer command could not be sent anyway. */
	private static final int MAX_COMMAND_LEN = 256;

	/** "#RRGGBB" and not one character more, so there is nothing to type past a whole colour. */
	private static final int MAX_COLOR_LEN = 7;

	/** The live colour preview beside the hex field, and the preset squares below it. */
	private static final int SWATCH = 12;

	// ARGB, always 0xFF-prefixed: a bare RGB renders fully transparent.
	private static final int COL_TITLE = 0xFFFFFFFF;
	private static final int COL_LABEL = 0xFFA0A0A0;

	/** The swatch's frame, so an unset -- or black -- swatch is still a visible square. */
	private static final int COL_SWATCH_FRAME = 0xFFA0A0A0;

	private final int entryId;

	/** Held only so {@link #setInitialFocus()} can hand focus to it. */
	private EditBox nameBox;

	/** Held so a preset swatch click can type its colour into the box; see {@link #mouseClicked}. */
	private EditBox colorBox;

	private Button bookmarkButton;
	private Button deleteButton;

	/** True once Delete has been clicked once: the next click on it is the one that deletes. */
	private boolean deleteArmed;

	// Laid out in init(), read by extractRenderState, so the captions cannot drift from the
	// fields they caption.
	private int left;
	private int nameLabelY;
	private int commandLabelY;
	private int colorLabelY;
	private int colorRowY;
	private int paletteY;
	private int iconRowY;

	/** The preview stack and the icon id it was resolved from, so it is rebuilt only on a change. */
	private String previewId;
	private ItemStack previewStack = ItemStack.EMPTY;

	public EditVaultScreen(int entryId) {
		super(Component.literal("Edit Vault"));
		this.entryId = entryId;
	}

	/** The vault being edited. */
	public int entryId() {
		return entryId;
	}

	/**
	 * The entry this screen edits, or {@code null} if it is gone -- deleted, or carried off by a
	 * profile swap. Looked up fresh every time; see the class comment.
	 */
	private VaultEntry entry() {
		return ProfileManager.current().byIdOrEnder(entryId);
	}

	/**
	 * Is this the editor for the pinned ender chest tile? That tile has no Delete and no Bookmark:
	 * it cannot be removed -- it is not one of the profile's entries to remove -- and bookmarking
	 * it would move it into a section it is not in. Its name, command and icon are editable like
	 * any other tile's.
	 */
	private boolean editingEnderChest() {
		return entryId == VaultProfile.ENDER_ID;
	}

	// ---------------------------------------------------------------- layout

	@Override
	protected void init() {
		VaultEntry entry = entry();

		// No widgets for a vault that is not there. tick() takes it from here rather than
		// switching screens mid-init, which would re-enter Gui.setScreen underneath itself.
		// The stale references are dropped too: init() runs again on a resize, and focusing or
		// relabelling a widget that is no longer a child of this screen helps nobody.
		if (entry == null) {
			nameBox = null;
			colorBox = null;
			bookmarkButton = null;
			deleteButton = null;
			return;
		}

		deleteArmed = false;

		left = (width - COL_W) / 2;
		int y = Math.max(MIN_TOP, (height - (editingEnderChest() ? ENDER_BLOCK_H : BLOCK_H)) / 2);

		nameLabelY = y;
		y += LABEL_H;
		nameBox = new EditBox(font, left, y, COL_W, ROW_H, Component.literal("Name"));
		nameBox.setMaxLength(MAX_NAME_LEN);
		// Value before responder, deliberately: setValue runs the responder, and seeding the box
		// from the entry must not count as an edit of it.
		nameBox.setValue(entry.displayName == null ? "" : entry.displayName);
		nameBox.setResponder(this::onNameTyped);
		addRenderableWidget(nameBox);
		y += ROW_H + GAP;

		commandLabelY = y;
		y += LABEL_H;
		EditBox commandBox = new EditBox(font, left, y, COL_W, ROW_H, Component.literal("Command"));
		commandBox.setMaxLength(MAX_COMMAND_LEN);
		commandBox.setValue(CommandMatcher.displayForm(entry.command));
		commandBox.setResponder(this::onCommandTyped);
		addRenderableWidget(commandBox);
		y += ROW_H + GAP;

		colorLabelY = y;
		y += LABEL_H;
		colorRowY = y;
		// "Color", the American spelling, for the same reason every other label here reads the way
		// it does: it is what the game around it says, and a screen that spells it the other way
		// looks like it belongs to a different mod.
		colorBox = new EditBox(font, left, y, COL_W, ROW_H, Component.literal("Color"));
		colorBox.setMaxLength(MAX_COLOR_LEN);
		colorBox.setValue(ColorParse.format(entry.colorArgb));
		colorBox.setResponder(this::onColorTyped);
		addRenderableWidget(colorBox);
		y += ROW_H + GAP;

		// The preset grid is not a widget: 24 buttons would be 24 tab stops between the colour
		// field and the icon button. It is drawn in extractRenderState and hit-tested in
		// mouseClicked, from this one y both share.
		paletteY = y;
		y += PALETTE_H + GAP;

		iconRowY = y;
		// No field for this one: coming back from the picker re-runs init() -- Gui.setScreen calls
		// repositionElements on an already-initialised screen, which rebuilds every widget -- so
		// the label is rebuilt from the entry rather than patched in place.
		addRenderableWidget(Button.builder(iconLabel(entry), b -> openIconPicker())
				.bounds(left, y, COL_W, ROW_H)
				.build());
		y += ROW_H + GAP;

		// Neither control means anything for the pinned tile -- see editingEnderChest -- and the
		// bottom row gives its whole width to Done rather than leaving a dead half beside it.
		if (editingEnderChest()) {
			addRenderableWidget(Button.builder(Component.literal("Done"), b -> done())
					.bounds(left, y, COL_W, ROW_H)
					.build());
			return;
		}

		bookmarkButton = Button.builder(bookmarkLabel(entry), b -> toggleBookmark())
				.bounds(left, y, COL_W, ROW_H)
				.build();
		addRenderableWidget(bookmarkButton);
		y += ROW_H + GAP;

		deleteButton = Button.builder(deleteLabel(), b -> onDelete())
				.bounds(left, y, HALF_W, ROW_H)
				.build();
		addRenderableWidget(deleteButton);

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> done())
				.bounds(left + COL_W - HALF_W, y, HALF_W, ROW_H)
				.build());
	}

	/**
	 * Focuses the name box.
	 *
	 * <p>Overridden rather than called from {@link #init()} because the base class runs this
	 * <em>after</em> init and would otherwise tab-navigate over whatever init had focused -- and
	 * because the base implementation focuses nothing at all when the screen was opened by mouse,
	 * which would leave the first keystroke going nowhere.
	 */
	@Override
	protected void setInitialFocus() {
		if (nameBox != null) {
			setInitialFocus((GuiEventListener) nameBox);
		}
	}

	// ---------------------------------------------------------------- editing

	private void onNameTyped(String typed) {
		VaultEntry entry = entry();

		if (entry != null) {
			entry.displayName = typed;
		}
	}

	/**
	 * Writes what was typed to the entry, one slash lighter.
	 *
	 * <p>{@code forSending}, never {@code normalize}: normalizing is for comparison and would
	 * lowercase the command and collapse its spacing on the way into storage, so a vault opened by
	 * "pv MyVault" would be stored -- and later sent -- as "pv myvault". And it is the exact
	 * inverse of the {@code displayForm} the box was seeded with, so opening and closing this
	 * screen without typing anything cannot change what is stored.
	 */
	private void onCommandTyped(String typed) {
		VaultEntry entry = entry();

		if (entry != null) {
			entry.command = CommandMatcher.forSending(typed);
		}
	}

	/**
	 * Writes the typed colour to the entry, or clears it.
	 *
	 * <p>Anything that is not a whole {@code #RRGGBB} means no colour, which includes every
	 * half-typed state the field passes through on the way to one. That is not a lost edit: the
	 * swatch beside the box shows what is actually stored on every frame, so a player who mistypes
	 * sees an empty square rather than a colour that is not there.
	 */
	private void onColorTyped(String typed) {
		VaultEntry entry = entry();

		if (entry != null) {
			entry.colorArgb = ColorParse.parse(typed);
		}
	}

	private void toggleBookmark() {
		VaultEntry entry = entry();

		if (entry == null) {
			return;
		}

		entry.bookmarked = !entry.bookmarked;
		bookmarkButton.setMessage(bookmarkLabel(entry));
	}

	private void openIconPicker() {
		minecraft.gui.setScreen(new IconPickerScreen(entryId, this));
	}

	/**
	 * Delete, on the second click. The first only arms it and says so on the button, so a stray
	 * click on a vault's editor cannot lose the vault.
	 */
	private void onDelete() {
		if (!deleteArmed) {
			deleteArmed = true;
			deleteButton.setMessage(deleteLabel());
			return;
		}

		ProfileManager.current().delete(entryId);
		// The cache is keyed by entry id and ids are never reused within a profile, but a stale
		// decode would still sit there for the rest of the session.
		ProfileManager.invalidateDecodeCache(entryId);
		ProfileManager.saveCurrent();
		minecraft.gui.setScreen(new GalleryScreen());
	}

	/** Saves and returns to the gallery. Also what Escape does; see {@link #onClose()}. */
	private void done() {
		ProfileManager.saveCurrent();
		minecraft.gui.setScreen(new GalleryScreen());
	}

	/**
	 * Escape is Done, not cancel: every keystroke has already been written to the entry, so there
	 * is nothing left to discard and leaving without saving would only lose the edit.
	 */
	@Override
	public void onClose() {
		done();
	}

	@Override
	public void tick() {
		super.tick();

		// The vault went away underneath us -- a disconnect swapped the profile out. Nothing here
		// still refers to anything, so leave rather than sit on a screen full of dead widgets.
		if (entry() == null) {
			minecraft.gui.setScreen(new GalleryScreen());
		}
	}

	// ---------------------------------------------------------------- labels

	private static Component iconLabel(VaultEntry entry) {
		String id = entry.iconItemId;
		return Component.literal("Icon: " + (id == null || id.isBlank() ? "none" : id));
	}

	private static Component bookmarkLabel(VaultEntry entry) {
		// Spelled out rather than drawn with a box/star pair: the gallery's ★ is one glyph this
		// mod already leans on, and an unchecked-box glyph the font may not carry would show as
		// tofu on the one control whose whole job is to be readable at a glance.
		return Component.literal("Bookmarked: " + (entry.bookmarked ? "Yes" : "No"));
	}

	private Component deleteLabel() {
		return deleteArmed
				? Component.literal("Confirm delete?").withStyle(ChatFormatting.RED)
				: Component.literal("Delete");
	}

	// ---------------------------------------------------------------- rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		int mouseX = g.mouseX();
		int mouseY = g.mouseY();
		float a = g.partialTicks();
		super.extractRenderState(g);

		VaultEntry entry = entry();

		if (entry == null) {
			// One or two frames at most: tick() is already on its way back to the gallery.
			g.centeredText(font, Component.literal("This vault is gone"), width / 2, height / 2, COL_TITLE);
			return;
		}

		String name = entry.displayName == null || entry.displayName.isBlank() ? "Vault" : entry.displayName;
		g.centeredText(font, font.plainSubstrByWidth(name, width - 20), width / 2, 14, COL_TITLE);

		g.text(font, "Name", left, nameLabelY, COL_LABEL);
		g.text(font, "Command", left, commandLabelY, COL_LABEL);
		g.text(font, "Color (hex, blank = none)", left, colorLabelY, COL_LABEL);

		drawSwatch(g, entry);
		drawPalette(g, mouseX, mouseY);

		// The chosen icon, drawn beside its button: the id alone is a poor preview of an item.
		g.item(previewFor(entry), left - 20, iconRowY + 2);
	}

	/**
	 * The 24 preset squares, two rows of twelve under the hex field. Clicking one types its hex
	 * value into the field -- see {@link #mouseClicked} -- so the presets and the field are one
	 * mechanism with two mouths, not two ways for the entry to be written that could disagree.
	 */
	private void drawPalette(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		for (int i = 0; i < ColorPalette.COLORS.length; i++) {
			int x = left + (i % SWATCHES_PER_ROW) * SWATCH_PITCH;
			int y = paletteY + (i / SWATCHES_PER_ROW) * SWATCH_PITCH;

			g.fill(x, y, x + SWATCH, y + SWATCH, ColorPalette.COLORS[i]);

			// The frame brightens under the cursor -- the only hover feedback a plain square can
			// give without changing the one thing it exists to show.
			boolean hovered = mouseX >= x && mouseX < x + SWATCH && mouseY >= y && mouseY < y + SWATCH;
			g.outline(x, y, SWATCH, SWATCH, hovered ? COL_TITLE : COL_SWATCH_FRAME);
		}
	}

	/**
	 * The preset square under {@code (mx, my)}, or -1: hits count inside the {@link #SWATCH}px
	 * square only, not the dead strip of pitch beside it, so a click between two colours picks
	 * neither rather than whichever the division rounded toward.
	 */
	private int swatchAt(double mx, double my) {
		double dx = mx - left;
		double dy = my - paletteY;

		if (dx < 0 || dy < 0 || dx % SWATCH_PITCH >= SWATCH || dy % SWATCH_PITCH >= SWATCH) {
			return -1;
		}

		int col = (int) (dx / SWATCH_PITCH);
		int row = (int) (dy / SWATCH_PITCH);

		if (col >= SWATCHES_PER_ROW || row >= PALETTE_ROWS) {
			return -1;
		}

		return row * SWATCHES_PER_ROW + col;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		int swatch = colorBox == null ? -1 : swatchAt(event.x(), event.y());

		if (event.isLeftMouse() && swatch >= 0) {
			// Through the box, not straight onto the entry: setValue runs the responder, so the
			// entry, the field's text and the stored-colour preview all update by the same path a
			// keystroke uses -- and reopening the editor shows the value that was picked.
			colorBox.setValue(ColorParse.format(ColorPalette.COLORS[swatch]));
			return true;
		}

		return super.mouseClicked(event, doubleClick);
	}

	/**
	 * The colour actually stored on the entry, beside the field that sets it. Read from the entry
	 * every frame rather than from the box, so it shows what was understood rather than what was
	 * typed -- which is what makes it the answer to "is #33F a colour?" without a message saying so.
	 *
	 * <p>A dark colour makes the tile's name hard to read, and nothing here clamps it: this square
	 * is the preview, and a player who picks near-black can see that they have.
	 */
	private void drawSwatch(GuiGraphicsExtractor g, VaultEntry entry) {
		// Right-aligned with the icon preview below it, which is 16 wide starting at left - 20.
		int x = left - 4 - SWATCH;
		int y = colorRowY + (ROW_H - SWATCH) / 2;

		if (entry.colorArgb != 0) {
			// Alpha forced on for the same reason every other colour here is: the stored value may
			// have come from a hand-edited file without its alpha byte, and would draw as nothing.
			g.fill(x, y, x + SWATCH, y + SWATCH, 0xFF000000 | entry.colorArgb);
		}

		// Framed either way, so "no colour" is an empty square rather than no square at all -- and
		// so a swatch of pure black is still visibly a swatch.
		g.outline(x, y, SWATCH, SWATCH, COL_SWATCH_FRAME);
	}

	/**
	 * The icon stack for the entry, re-resolved only when the id changes.
	 *
	 * <p>{@code BuiltInRegistries.ITEM} is a {@code DefaultedRegistry}: {@code getValue} answers an
	 * unknown id with {@code minecraft:air}, never null, so {@code containsKey} is the only honest
	 * way to ask whether an id names a real item -- exactly as the gallery does it.
	 */
	private ItemStack previewFor(VaultEntry entry) {
		String id = entry.iconItemId == null ? "" : entry.iconItemId;

		if (id.equals(previewId)) {
			return previewStack;
		}

		Identifier parsed = Identifier.tryParse(id);

		if (parsed == null || !BuiltInRegistries.ITEM.containsKey(parsed)) {
			previewStack = new ItemStack(Items.CHEST);
		} else {
			Item item = BuiltInRegistries.ITEM.getValue(parsed);
			previewStack = new ItemStack(item);
		}

		previewId = id;
		return previewStack;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
