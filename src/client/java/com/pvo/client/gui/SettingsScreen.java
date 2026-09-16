package com.pvo.client.gui;

import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultProfile;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The per-profile settings: which command opens a vault, and the handful of behaviours that are a
 * matter of taste rather than of server.
 *
 * <p>Per profile means per server, since that is how {@link ProfileManager} keys them -- a server
 * whose command is {@code /vault} does not make every other server's {@code /pv} wrong.
 *
 * <p>Edits are written straight through to the live {@link VaultProfile} as they are made and saved
 * on the way out, exactly as {@link EditVaultScreen} does it, so there is no second copy of the
 * settings to keep in step. The profile is fetched on every use rather than held: a disconnect
 * swaps it, and a held reference would go on editing settings nobody can see.
 */
public class SettingsScreen extends Screen {
	private static final int COL_W = 220;
	private static final int ROW_H = 20;

	/** Room for a caption line above a field: one line of text plus a pixel of air. */
	private static final int LABEL_H = 11;

	/**
	 * Between one row and the next, giving the 24px pitch vanilla's own options lists use.
	 *
	 * <p>Was 8, and had to come down when the tile-size row was added: {@code MIN_TOP + BLOCK_H} has
	 * to fit the shortest window there is. Minecraft picks the GUI scale so the screen is never
	 * under 240 scaled pixels tall, and at 8 the extra row put Done at y 241 -- drawn entirely below
	 * the bottom edge and unreachable by mouse. Escape still saves, so no setting was lost, but a
	 * button nobody can click is a button that is not there. Confirmed on screen, not reasoned:
	 * the gametest client runs at exactly that 240 and the button was missing from the screenshot.
	 */
	private static final int GAP = 4;

	/** The command caption + box, five toggles and the tile-size cycler, then Done. */
	private static final int BLOCK_H = (LABEL_H + ROW_H + GAP) + (ROW_H + GAP) * 6 + ROW_H;

	/** Clear of the title, and never so high that the block runs off a short window. */
	private static final int MIN_TOP = 34;

	/** The base is one word on every server anyone has seen; this is only a sanity bound. */
	private static final int MAX_BASE_LEN = 64;

	// ARGB, always 0xFF-prefixed: a bare RGB renders fully transparent.
	private static final int COL_TITLE = 0xFFFFFFFF;
	private static final int COL_LABEL = 0xFFA0A0A0;

	/** Held only so {@link #setInitialFocus()} can hand focus to it. */
	private EditBox baseBox;

	// Laid out in init(), read by extractRenderState, so the caption cannot drift from its field.
	private int left;
	private int baseLabelY;

	public SettingsScreen() {
		super(Component.literal("Settings"));
	}

	// ---------------------------------------------------------------- layout

	@Override
	protected void init() {
		VaultProfile profile = ProfileManager.current();

		left = (width - COL_W) / 2;
		int y = Math.max(MIN_TOP, (height - BLOCK_H) / 2);

		baseLabelY = y;
		y += LABEL_H;
		baseBox = new EditBox(font, left, y, COL_W, ROW_H, Component.literal("Vault command base"));
		baseBox.setMaxLength(MAX_BASE_LEN);
		// Value before responder, deliberately: setValue runs the responder, and seeding the box
		// from the profile must not count as an edit of it.
		baseBox.setValue(profile.commandBase == null ? "" : profile.commandBase);
		baseBox.setResponder(this::onBaseTyped);
		addRenderableWidget(baseBox);
		y += ROW_H + GAP;

		addRenderableWidget(toggle("Auto-naming", y,
				() -> ProfileManager.current().autoNaming,
				v -> ProfileManager.current().autoNaming = v));
		y += ROW_H + GAP;

		addRenderableWidget(toggle("Stack numbers", y,
				() -> ProfileManager.current().showStackNumbers,
				v -> ProfileManager.current().showStackNumbers = v));
		y += ROW_H + GAP;

		// Through setCustomSort, not a bare field write: turning custom sorting on is what writes a
		// real order onto a profile from before sort indices existed. Assigning the field here
		// would leave that profile's indices all at 0 -- still draggable, but an arrangement the
		// file only implies rather than states -- while the gallery's own toggle, which does call
		// it, recorded one. Two toggles, one seam, one outcome.
		addRenderableWidget(toggle("Custom sort", y,
				() -> ProfileManager.current().customSort,
				v -> ProfileManager.current().setCustomSort(v)));
		y += ROW_H + GAP;

		addRenderableWidget(toggle("Auto-add typed vaults", y,
				() -> ProfileManager.current().autoAdd,
				v -> ProfileManager.current().autoAdd = v));
		y += ROW_H + GAP;

		// Off is off in both senses: the tile goes, and the mod stops claiming "/ec" as one of its
		// commands. See VaultProfile.showEnderChest.
		addRenderableWidget(toggle("Ender chest tile", y,
				() -> ProfileManager.current().showEnderChest,
				v -> ProfileManager.current().showEnderChest = v));
		y += ROW_H + GAP;

		addRenderableWidget(tileSize(y));
		y += ROW_H + GAP;

		// Performance shares Done's row rather than taking one of its own: the block is already
		// as tall as the shortest window allows (see GAP), and a row nobody can click is worse
		// than two half-width buttons.
		int halfW = (COL_W - GAP) / 2;
		addRenderableWidget(Button.builder(Component.literal("Performance"), b -> openPerformance())
				.bounds(left, y, halfW, ROW_H)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> done())
				.bounds(left + COL_W - halfW, y, halfW, ROW_H)
				.build());
	}

	/** The drawing-cost settings live on a screen of their own; every edit so far is kept. */
	private void openPerformance() {
		ProfileManager.saveCurrent();
		minecraft.gui.setScreen(new PerformanceScreen());
	}

	/**
	 * One "Label: On/Off" button that flips its setting and relabels itself.
	 *
	 * <p>Both halves go through {@link ProfileManager#current()} rather than closing over the
	 * profile, for the reason given on the class: the one in force can be replaced underneath this
	 * screen. The button relabels from the getter after the write instead of from the value it just
	 * wrote, so the label can only ever say what the profile actually holds.
	 */
	private Button toggle(String label, int y, BooleanSupplier get, Consumer<Boolean> set) {
		return Button.builder(toggleLabel(label, get.getAsBoolean()), b -> {
			set.accept(!get.getAsBoolean());
			b.setMessage(toggleLabel(label, get.getAsBoolean()));
		}).bounds(left, y, COL_W, ROW_H).build();
	}

	private static Component toggleLabel(String label, boolean on) {
		return Component.literal(label + ": " + (on ? "On" : "Off"));
	}

	/**
	 * How big the gallery's tiles are drawn, cycled rather than toggled: three sizes, so the button
	 * steps Small, Medium, Large and round again.
	 *
	 * <p>Built by hand rather than through {@link #toggle} because it is the one setting here that
	 * is not a boolean, but it keeps that method's two contracts exactly -- the profile is fetched
	 * at every use, and the relabel reads the setting back after the write rather than trusting the
	 * value written, so the button can only ever say what is actually in force.
	 */
	private Button tileSize(int y) {
		return Button.builder(tileSizeLabel(), b -> {
			VaultProfile profile = ProfileManager.current();
			// Cycled from the effective size, not the stored one: a hand-edited file showing small
			// tiles because its size was nonsense must not appear to skip a step on the first click.
			profile.tileCell = VaultProfile.nextTileCell(profile.effectiveTileCell());
			b.setMessage(tileSizeLabel());
		}).bounds(left, y, COL_W, ROW_H).build();
	}

	private static Component tileSizeLabel() {
		int cell = ProfileManager.current().effectiveTileCell();
		String name = switch (cell) {
			case VaultProfile.TILE_CELL_MEDIUM -> "Medium";
			case VaultProfile.TILE_CELL_LARGE -> "Large";
			default -> "Small";
		};

		return Component.literal("Tile size: " + name);
	}

	/**
	 * Focuses the command base box.
	 *
	 * <p>Overridden rather than called from {@link #init()} because the base class runs this
	 * <em>after</em> init and would otherwise tab-navigate over whatever init had focused -- and
	 * because the base implementation focuses nothing at all when the screen was opened by mouse,
	 * which would leave the first keystroke going nowhere.
	 */
	@Override
	protected void setInitialFocus() {
		if (baseBox != null) {
			setInitialFocus((GuiEventListener) baseBox);
		}
	}

	// ---------------------------------------------------------------- editing

	/**
	 * Writes the typed base to the profile, trimmed and nothing more.
	 *
	 * <p>Deliberately not reduced by {@code CommandMatcher.forSending} on the way in, even though
	 * that is what the vault editor does to a whole command.
	 * {@link VaultProfile#effectiveCommandBase()} already strips one chat slash at every read, so
	 * reducing here as well would strip two: a server whose command really is {@code //pv} -- the
	 * shape WorldEdit made familiar -- would be stored as {@code /pv} and then read as {@code pv},
	 * silently building every new vault a command that opens nothing. One reduction, at the read.
	 *
	 * <p>Trimming alone is still lossless against the seed, which is the stored value verbatim, so
	 * opening this screen and leaving without typing cannot change what is stored.
	 */
	private void onBaseTyped(String typed) {
		ProfileManager.current().commandBase = typed.trim();
	}

	/** Saves and returns to the gallery. Also what Escape does; see {@link #onClose()}. */
	private void done() {
		// No-ops when there is nowhere safe to write, which is the existing contract: the settings
		// still apply to this session, they just do not outlive it.
		ProfileManager.saveCurrent();
		minecraft.gui.setScreen(new GalleryScreen());
	}

	/**
	 * Escape is Done, not cancel: every change has already been written to the profile, so there is
	 * nothing left to discard and leaving without saving would only lose it.
	 */
	@Override
	public void onClose() {
		done();
	}

	// ---------------------------------------------------------------- rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);

		g.centeredText(font, getTitle(), width / 2, 14, COL_TITLE);

		// The blank case is spelled out because it is not an error and the field gives no other
		// hint: an empty base falls back to "pv" at every read rather than sending a bare number.
		g.text(font, "Vault command base (blank = " + VaultProfile.DEFAULT_COMMAND_BASE + ")",
				left, baseLabelY, COL_LABEL);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
