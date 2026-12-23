package com.pvo.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Window;
import com.pvo.client.PvoClient;
import com.pvo.client.data.ColorPalette;
import com.pvo.client.data.ColorParse;
import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import com.pvo.client.gui.ContainerSearch;
import com.pvo.client.gui.EditVaultScreen;
import com.pvo.client.gui.GalleryScreen;
import com.pvo.client.gui.IconPickerScreen;
import com.pvo.client.gui.PerformanceScreen;
import com.pvo.client.gui.SearchMatcher;
import com.pvo.client.gui.SettingsScreen;
import com.pvo.client.gui.TileLayout;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Drives a real client through the whole mod: opens the gallery on the keybind, makes a vault,
 * edits it, captures a container into it, and deletes it -- clicking real pixels and pressing real
 * keys throughout.
 *
 * <p>The one thing simulated is the server that answers a vault command with a container; see
 * {@link PvoTestCommands}. Everything this exercises on the client is the shipped code.
 *
 * <p>Screenshots are written for every interesting state. Their paths are logged, since reviewing
 * what actually rendered is the point of running this at all.
 */
public class VaultOverviewClientGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("pvo-gametest");

	/**
	 * {@code GalleryScreen.TITLE_BAR_H}, which is private. Mirrored rather than exposed: widening a
	 * screen's API for a test is worse than one constant that a wrong click would immediately catch.
	 */
	private static final int TITLE_BAR_H = 20;

	/** {@code GalleryScreen.EDIT_ZONE} -- the pencil hit box in a tile's top-right corner. */
	private static final int EDIT_ZONE = 12;

	// IconPickerScreen geometry, mirrored for the same reason.
	private static final int PICKER_CELL = 18;
	private static final int PICKER_COLS = 9;
	private static final int PICKER_GRID_TOP = 56;

	// The editor's column and preset-swatch geometry, duplicated from EditVaultScreen the same way
	// the picker constants above are from IconPickerScreen. EDITOR_BLOCK_H is that screen's
	// BLOCK_H spelled out: three captioned rows, the palette and its gap, two button rows, and the
	// bottom row. If the editor's layout changes, the swatch click below misses and the colour
	// assertion says so.
	private static final int EDITOR_COL_W = 200;
	private static final int EDITOR_MIN_TOP = 34;
	private static final int EDITOR_BLOCK_H = (11 + 20 + 8) * 3 + (32 + 8) + (20 + 8) * 2 + 20;
	private static final int EDITOR_PALETTE_OFFSET = (11 + 20 + 8) * 3;
	private static final int EDITOR_SWATCH_PITCH = 16;
	private static final int EDITOR_SWATCH = 12;

	/** Long enough for the container's contents packet to land and be snapshotted repeatedly. */
	private static final int CAPTURE_SETTLE_TICKS = 40;

	/**
	 * Cursor positions between the press and the release of a scripted drag.
	 *
	 * <p>More than one because a drag is not a teleport: {@code mouseDragged} is raised from
	 * accumulated cursor movement, and {@code GalleryScreen} only calls a press a drag once the
	 * cursor has left its slop circle. Stepping through the gesture is what a hand does.
	 */
	private static final int DRAG_STEPS = 6;

	/**
	 * Wheel notches used to run the gallery to one end of its content. Far more than any of these
	 * profiles can need, so the result is the screen's own clamp rather than a count that would
	 * have to be right.
	 */
	private static final int SCROLL_TO_END_NOTCHES = 30;

	/** {@code GalleryScreen.SCROLL_STEP}, which is private. Mirrored like the constants above. */
	private static final int SCROLL_STEP = 20;

	/**
	 * How far inside its bottom-right corner the large-tile click lands. Small enough that the point
	 * is clear of the rectangle a small tile would occupy -- which is what makes that click able to
	 * tell the two layouts apart -- and not on the very edge, which is half-open and would sit one
	 * pixel outside the tile. See {@link #tileSize}.
	 */
	private static final int LARGE_CLICK_INSET = 6;

	/**
	 * The query the shulker box phase runs. Answered by the golden apple in the container's own
	 * slots <em>and</em> by the gold ingot inside the box, so one query exercises both verdicts.
	 */
	private static final String SHULKER_QUERY = "gold";

	/**
	 * The normal section's order as {@link #customSortDrag} left it, so the rejoin phase can check
	 * the arrangement came back rather than only that a sort mode flag did.
	 */
	private List<Integer> orderAfterDrag = List.of();

	@Override
	public void runTest(ClientGameTestContext context) {
		// Benchmark iterations only: skips this test so a GalleryBenchmark run takes minutes, not
		// more. Never set for a real gate run.
		if (System.getenv("PVO_BENCH_ONLY") != null) {
			return;
		}

		TestWorldSave save;

		try (TestSingleplayerContext singleplayer = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = singleplayer.getWorldSave();
			singleplayer.getConnection().waitForChunksRender();

			emptyGallery(context);
			createAndEditFirstVault(context);
			assertFirstVaultOnDisk(context);
			captureIntoVault(context);
			inventoryDuringArmWindow(context);
			iconPicker(context);
			deleteSecondVault(context);

			// v1.1. Ordered so each leaves the state the next one wants: auto-add makes the second
			// vault the later phases search, color and drag, and the settings screen is what turns
			// on the stack counts and the custom sorting they exercise.
			autoAddFromTypedCommand(context);
			settingsScreen(context);
			autoNamingOnCapture(context);
			stackCounts(context);
			vaultColor(context);
			searchInGallery(context);
			customSortDrag(context);
			customSortLock(context);
			enderChestTile(context);
			tileSize(context);
			performanceScreen(context);
		}

		// Leaving drops the profile from memory, which is what makes the next phase mean something:
		// anything the gallery can show after rejoining had to be read back off disk.
		boolean cleared = context.computeOnClient(client -> ProfileManager.current().entries.isEmpty());
		assertTrue(cleared, "leaving the world should have dropped the in-memory profile");

		try (TestSingleplayerContext rejoined = save.open()) {
			rejoined.getConnection().waitForChunksRender();
			rejoinRestoresProfile(context);
		}
	}

	/**
	 * The performance screen: reached through Settings, three toggles flipped, saved, read back off
	 * disk and seen on the gallery -- then flipped back, so the rejoin screenshot shows the gallery
	 * as it ships. Also where the glint rule is checked: the enchanted pickaxe captured into vault
	 * 1 must decode with its glint switched off and its enchantment still on.
	 */
	private void performanceScreen(ClientGameTestContext context) {
		openGallery(context);
		context.clickScreenButton("Settings");
		context.waitForScreen(SettingsScreen.class);
		context.clickScreenButton("Performance");
		context.waitForScreen(PerformanceScreen.class);

		context.clickScreenButton("Enchant marker: On");
		context.clickScreenButton("Item sprites: All");
		context.clickScreenButton("Cell grid: Lines");
		context.waitTicks(2);
		screenshot(context, "performance-screen");

		int[] done = buttonBottom(context, "Done");
		assertTrue(done[0] <= done[1],
				"the Done button ends at y " + done[0] + ", past the bottom of a " + done[1] + "px window");

		context.clickScreenButton("Done");
		context.waitForScreen(SettingsScreen.class);
		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);

		boolean[] live = context.computeOnClient(client -> new boolean[] {
				ProfileManager.current().enchantMarker,
				ProfileManager.current().spritesHoveredOnly,
				ProfileManager.current().flatGrid });
		assertTrue(!live[0], "the enchant marker toggle should have reached the profile");
		assertTrue(live[1], "the item sprites toggle should have reached the profile");
		assertTrue(live[2], "the cell grid toggle should have reached the profile");

		JsonObject profile = diskProfile(context);
		assertTrue(!profile.get("enchantMarker").getAsBoolean(), "enchant marker should be off on disk");
		assertTrue(profile.get("spritesHoveredOnly").getAsBoolean(), "sprites-on-hover should be on disk");
		assertTrue(profile.get("flatGrid").getAsBoolean(), "flat grid should be on disk");

		// Hovering nothing, so every tile draws in the reduced form.
		setCursor(context, 2, 2);
		context.waitTicks(2);
		screenshot(context, "gallery-reduced");

		// The glint rule, on the stack the gallery actually draws.
		Object[] pick = context.computeOnClient(client -> {
			List<ItemStack> stacks = ProfileManager.decodedContents(ProfileManager.current().byId(1));
			ItemStack stack = stacks.size() > 17 ? stacks.get(17) : ItemStack.EMPTY;
			return new Object[] {
					BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(),
					stack.isEnchanted(),
					stack.hasFoil(),
					stack.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE) };
		});
		assertTrue("iron_pickaxe".equals(pick[0]), "slot 17 of vault 1 should be the test pickaxe, was " + pick[0]);
		assertTrue((Boolean) pick[1], "the decoded pickaxe should still carry its enchantment");
		assertTrue(!(Boolean) pick[2], "the decoded pickaxe must not glint");
		assertTrue(Boolean.FALSE.equals(pick[3]), "the glint should be off by override, not by losing the enchantment");

		// Back to the defaults, through the same buttons, with the labels now reading the other way.
		context.clickScreenButton("Settings");
		context.waitForScreen(SettingsScreen.class);
		context.clickScreenButton("Performance");
		context.waitForScreen(PerformanceScreen.class);
		context.clickScreenButton("Enchant marker: Off");
		context.clickScreenButton("Item sprites: Hovered tile");
		context.clickScreenButton("Cell grid: Flat");
		context.waitTicks(2);
		context.clickScreenButton("Done");
		context.waitForScreen(SettingsScreen.class);
		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);

		live = context.computeOnClient(client -> new boolean[] {
				ProfileManager.current().enchantMarker,
				ProfileManager.current().spritesHoveredOnly,
				ProfileManager.current().flatGrid });
		assertTrue(live[0] && !live[1] && !live[2], "the three toggles should be back at their defaults");
		closeGallery(context);
	}

	// ---------------------------------------------------------------- phases

	/** The gallery on a profile with nothing in it: one "+" tile, and both ways of closing it. */
	private void emptyGallery(ClientGameTestContext context) {
		int entries = context.computeOnClient(client -> ProfileManager.current().entries.size());
		assertTrue(entries == 0, "a fresh world should start with no vaults, found " + entries);

		openGallery(context);
		screenshot(context, "gallery-empty");

		// Escape closes.
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		// And so does the key that opened it.
		openGallery(context);
		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitFor(client -> client.gui.screen() == null);
	}

	/** "+" makes a vault and opens its editor; rename it, bookmark it, and come back. */
	private void createAndEditFirstVault(ClientGameTestContext context) {
		openGallery(context);
		clickTile(context, TileLayout.PLUS_ID);
		context.waitForScreen(EditVaultScreen.class);
		screenshot(context, "edit-screen-new");

		// The name box holds initial focus and is seeded with "Vault 1", so clear it first --
		// typing alone would append.
		int nameLength = context.computeOnClient(client -> ProfileManager.current().byId(1).displayName.length());
		retypeField(context, nameLength, "Test");

		context.clickScreenButton("Bookmarked: No");
		context.waitFor(client -> ProfileManager.current().byId(1) != null
				&& ProfileManager.current().byId(1).bookmarked);

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);

		// Pinned so the screenshot below has a stated meaning. "Never opened" is rows == 0 and no
		// contents -- the state, and the only state, that GalleryScreen draws in red with the NO
		// DATA watermark; a vault opened and found empty has contents and is drawn as an empty grid.
		boolean unseen = context.computeOnClient(client -> {
			VaultEntry first = ProfileManager.current().byId(1);
			return first.rows == 0 && first.contents == null;
		});
		assertTrue(unseen, "the vault should be unseen here, which is what the red NO DATA tile means");

		screenshot(context, "gallery-nodata");
	}

	/** The editor's writes reached disk, in the shape the profile format promises. */
	private void assertFirstVaultOnDisk(ClientGameTestContext context) {
		JsonObject entry = diskEntry(context, 1);
		String name = entry.get("displayName").getAsString();

		assertTrue("Test".equals(name), "displayName on disk should be \"Test\", was \"" + name + "\"");
		assertTrue(entry.get("bookmarked").getAsBoolean(), "vault 1 should be bookmarked on disk");
		assertTrue(!entry.has("contents"), "a vault nobody has opened should have no contents on disk");
	}

	/**
	 * The capture pipeline end to end: point the vault at a command, click its tile, and let the
	 * container that answers be snapshotted into the entry.
	 */
	private void captureIntoVault(ClientGameTestContext context) {
		setCommand(context, 1, "/pvtest");

		// Clicking the tile body -- not the pencil -- is what sends the command.
		clickTile(context, 1);
		context.waitForScreen(AbstractContainerScreen.class);

		// The contents arrive in a packet of their own, a tick or more after the screen opens.
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		screenshot(context, "capture-container");

		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		int rows = context.computeOnClient(client -> ProfileManager.current().byId(1).rows);
		assertTrue(rows == 3, "a 27-slot container should commit as 3 rows, was " + rows);

		JsonObject entry = diskEntry(context, 1);
		assertTrue(entry.get("rows").getAsInt() == 3, "rows should be 3 on disk");

		JsonArray contents = entry.getAsJsonArray("contents");
		assertTrue(contents != null && contents.size() == 27,
				"27 container slots should be stored, was " + (contents == null ? "none" : contents.size()));

		// Checked slot by slot against what PvoTestCommands actually placed. A substring search for
		// "diamond" would pass just as happily on contents that came back reversed or shifted.
		assertSlot(contents, 0, "minecraft:diamond", 5);
		assertSlot(contents, 1, "minecraft:iron_ingot", 12);
		assertSlot(contents, 4, "minecraft:golden_apple", 3);
		assertSlot(contents, 8, "minecraft:shulker_box", 1);
		assertSlot(contents, 13, "minecraft:netherite_ingot", 2);
		assertSlot(contents, 22, "minecraft:ender_pearl", 16);
		assertSlot(contents, 26, "minecraft:emerald", 7);

		// The gaps matter as much as the items: 12 and 14 straddle a filled slot, so a capture that
		// slid by one would land in one of them.
		for (int empty : new int[] { 2, 3, 12, 14, 25 }) {
			assertSlotEmpty(contents, empty);
		}

		// The shulker box's own contents, on disk. What the search looks inside is this component,
		// so a capture that stored the box but dropped what was in it would leave every later
		// nested-search assertion testing an empty box and passing for the wrong reason.
		JsonObject box = contents.get(8).getAsJsonObject();
		assertTrue(box.toString().contains("minecraft:gold_ingot"),
				"the captured shulker box should carry its contents, was " + box);

		openGallery(context);
		screenshot(context, "gallery-captured");
		closeGallery(context);
	}

	/**
	 * The Task 6 guard: opening your own inventory while a vault command is in flight must not let
	 * the inventory's crafting slots be committed as that vault's contents.
	 */
	private void inventoryDuringArmWindow(ClientGameTestContext context) {
		createVault(context);
		setCommand(context, 2, "/pvtestempty");

		// Arms vault 2. The command succeeds and opens nothing, so the arm is left hanging -- which
		// is the only state in which the next screen to open could be wrongly claimed.
		clickTile(context, 2);
		context.waitFor(client -> client.gui.screen() == null);

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		screenshot(context, "inventory-during-arm");

		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		boolean secondStillUnseen = context.computeOnClient(client -> {
			VaultEntry second = ProfileManager.current().byId(2);
			return second.rows == 0 && second.contents == null;
		});
		assertTrue(secondStillUnseen,
				"the inventory's crafting slots were committed to vault 2 -- the container-id guard did not hold");

		int firstSlots = context.computeOnClient(client -> ProfileManager.current().byId(1).contents.size());
		assertTrue(firstSlots == 27, "vault 1's capture should be untouched, had " + firstSlots + " slots");
	}

	/** The icon picker: it opens, the search filters it, and a click changes the vault's icon. */
	private void iconPicker(ClientGameTestContext context) {
		openEditor(context, 1);

		context.clickScreenButton("Icon: minecraft:chest");
		context.waitForScreen(IconPickerScreen.class);

		// The search box holds initial focus.
		context.getInput().typeChars("diamond");
		context.waitTicks(2);
		screenshot(context, "icon-picker");

		clickPickerCell(context, 0);
		context.waitForScreen(EditVaultScreen.class);

		String icon = context.computeOnClient(client -> ProfileManager.current().byId(1).iconItemId);
		assertTrue(icon != null && icon.contains("diamond"),
				"picking from a \"diamond\" search should set a diamond icon, set \"" + icon + "\"");

		screenshot(context, "edit-screen");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		closeGallery(context);
	}

	/** Delete takes two clicks, and the first only arms it. */
	private void deleteSecondVault(ClientGameTestContext context) {
		openEditor(context, 2);

		context.clickScreenButton("Delete");
		context.waitTicks(2);

		boolean stillThere = context.computeOnClient(client -> ProfileManager.current().byId(2) != null);
		assertTrue(stillThere, "one click on Delete must only arm it");
		screenshot(context, "edit-delete-armed");

		context.clickScreenButton("Confirm delete?");
		context.waitForScreen(GalleryScreen.class);

		boolean gone = context.computeOnClient(client -> ProfileManager.current().byId(2) == null);
		assertTrue(gone, "the second click on Delete should have removed vault 2");
		screenshot(context, "gallery-after-delete");

		assertTrue(diskEntryOrNull(context, 2) == null, "the deleted vault should be gone from disk too");
		closeGallery(context);
	}

	/**
	 * Typing a vault command the profile has no tile for makes one, and the same send arms it -- so
	 * the visit that created the tile is the visit that fills it in.
	 */
	private void autoAddFromTypedCommand(ClientGameTestContext context) {
		int before = context.computeOnClient(client -> ProfileManager.current().entries.size());
		assertTrue(before == 1, "only the first vault should be left by now, found " + before);
		assertTrue(entryIdForCommand(context, "pv 2") == 0, "nothing should already open with \"pv 2\"");

		// Typed, not clicked. There is no tile to click: this is the path a player takes the first
		// time they open a vault the mod has never heard of.
		sendCommand(context, "pv 2");

		int added = entryIdForCommand(context, "pv 2");
		assertTrue(added != 0, "typing \"pv 2\" should have made a tile that opens it");

		String name = context.computeOnClient(client -> ProfileManager.current().byId(added).displayName);
		assertTrue("Vault 2".equals(name),
				"the tile should be named after the vault number, not its id; was \"" + name + "\"");

		// The command was armed as well as recognised, so the container the server opens in reply
		// belongs to the tile that was just made.
		context.waitForScreen(AbstractContainerScreen.class);
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		int[] shape = context.computeOnClient(client -> {
			VaultEntry entry = ProfileManager.current().byId(added);
			return new int[] { entry.rows, entry.contents == null ? -1 : entry.contents.size() };
		});

		assertTrue(shape[0] == 3 && shape[1] == 27,
				"the auto-added tile should hold the capture: rows " + shape[0] + ", " + shape[1] + " slots");

		// Scrolled to the new tile first, or the screenshot would show the sections above it rather
		// than the tile itself: the pinned and bookmarked sections fill this window on their own.
		openGallery(context);
		onScreenTile(context, added);

		screenshot(context, "gallery-autoadd");
		closeGallery(context);
	}

	/**
	 * The settings screen, reached the way a player reaches it -- the title bar's button, which is
	 * the word "Settings" rather than a gear glyph -- with two toggles flipped, saved and read back
	 * off disk.
	 *
	 * <p>Also the only guard on the screen fitting the shortest window Minecraft will hand it. A
	 * seventh row once pushed Done clean off the bottom edge -- Escape still saved, so no setting
	 * was lost, but the button could not be clicked.
	 */
	private void settingsScreen(ClientGameTestContext context) {
		openGallery(context);
		context.clickScreenButton("Settings");
		context.waitForScreen(SettingsScreen.class);

		context.clickScreenButton("Stack numbers: Off");
		context.clickScreenButton("Custom sort: Off");
		context.waitTicks(2);
		screenshot(context, "settings-screen");

		int[] done = buttonBottom(context, "Done");
		assertTrue(done[0] <= done[1],
				"the Done button ends at y " + done[0] + ", past the bottom of a " + done[1] + "px window");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);

		boolean[] live = context.computeOnClient(client -> new boolean[] {
				ProfileManager.current().showStackNumbers,
				ProfileManager.current().customSort });

		assertTrue(live[0], "the stack numbers toggle should have reached the profile");
		assertTrue(live[1], "the custom sort toggle should have reached the profile");

		JsonObject profile = diskProfile(context);
		assertTrue(profile.get("showStackNumbers").getAsBoolean(), "stack numbers should be on disk");
		assertTrue(profile.get("customSort").getAsBoolean(), "custom sort should be on disk");

		// Turning custom sorting on writes the order the gallery was already showing onto the file
		// rather than leaving it implied by an id tie-break, so the stored indices are 0..n-1.
		List<Integer> indices = new ArrayList<>();

		for (var element : profile.getAsJsonArray("entries")) {
			indices.add(element.getAsJsonObject().get("sortIndex").getAsInt());
		}

		Collections.sort(indices);
		assertTrue(indices.equals(List.of(0, 1)),
				"enabling custom sort should have stamped 0..n-1 on the entries, wrote " + indices);

		closeGallery(context);
	}

	/**
	 * Auto-naming: a capture with the setting on renames the tile to the container's own title,
	 * whatever the tile was called before.
	 *
	 * <p>Turned off again on the way out, and that matters -- every capture after this one, the
	 * ender chest's included, would otherwise be renamed too.
	 */
	private void autoNamingOnCapture(ClientGameTestContext context) {
		int vault = entryIdForCommand(context, "pv 2");
		assertTrue(vault != 0, "the auto-added vault should still be here");

		toggleSetting(context, "Auto-naming: Off");
		closeGallery(context);

		sendCommand(context, "pv 2");
		context.waitForScreen(AbstractContainerScreen.class);
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		String renamed = context.computeOnClient(client -> ProfileManager.current().byId(vault).displayName);
		assertTrue("Test Vault".equals(renamed),
				"auto-naming should have replaced \"Vault 2\" with the container's title, name is \"" + renamed + "\"");

		toggleSetting(context, "Auto-naming: On");
		boolean off = context.computeOnClient(client -> !ProfileManager.current().autoNaming);
		assertTrue(off, "auto-naming should be off again before anything else is captured");
		closeGallery(context);
	}

	/**
	 * Stack counts drawn in the cells, which the settings phase turned on.
	 *
	 * <p>Only the setting, not the hold-Left-Shift override beside it: that reads the key with
	 * {@code InputConstants.isKeyDown}, a native SDL poll of the real keyboard, and the gametest's
	 * synthetic key events never touch that state. It is unreachable from here, not untested by
	 * choice.
	 */
	private void stackCounts(ClientGameTestContext context) {
		boolean on = context.computeOnClient(client -> ProfileManager.current().showStackNumbers);
		assertTrue(on, "the settings phase should have left stack numbers on");

		openGallery(context);
		screenshot(context, "gallery-counts");
		closeGallery(context);
	}

	/** A preset swatch clicked, then a hex color typed over it, and the tile the color tints. */
	private void vaultColor(ClientGameTestContext context) {
		openEditor(context, 1);

		// The first preset swatch -- white, the first dye colour -- clicked at its centre. The
		// click goes through the editor's own mouseClicked, which types the hex value into the
		// field, so the entry ends up holding the palette's first colour by the same path a
		// keystroke writes it.
		int[] swatch = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			int left = (screen.width - EDITOR_COL_W) / 2;
			int top = Math.max(EDITOR_MIN_TOP, (screen.height - EDITOR_BLOCK_H) / 2) + EDITOR_PALETTE_OFFSET;
			return new int[] { left + EDITOR_SWATCH / 2, top + EDITOR_SWATCH / 2 };
		});
		clickAt(context, swatch[0], swatch[1]);

		int preset = context.computeOnClient(client -> ProfileManager.current().byId(1).colorArgb);
		assertTrue(preset == ColorPalette.COLORS[0],
				"clicking the first swatch should store the palette's first colour, stored 0x"
						+ Integer.toHexString(preset));

		// Name, command, color: two tabs from the name box, which holds initial focus. The typed
		// colour below overwrites the preset, which is the field and the swatches being one
		// mechanism -- and it keeps the orange tile the gallery screenshot expects.
		context.getInput().pressKey(InputConstants.KEY_TAB);
		context.getInput().pressKey(InputConstants.KEY_TAB);

		int existing = context.computeOnClient(client ->
				ColorParse.format(ProfileManager.current().byId(1).colorArgb).length());
		retypeField(context, existing, "#FF8800");

		int color = context.computeOnClient(client -> ProfileManager.current().byId(1).colorArgb);
		assertTrue(color == 0xFFFF8800,
				"typing #FF8800 should store it opaque as 0xFFFF8800, stored 0x" + Integer.toHexString(color));

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		screenshot(context, "gallery-color");
		closeGallery(context);
	}

	/**
	 * The item search: a query highlights the cells holding it, turns the rest down and hides the
	 * vaults with no match at all.
	 *
	 * <p>The assertion that earns this phase is the negative one. The close keybind's default is
	 * the grave key, a printable character, so a search box that did not claim it first would find
	 * the gallery shutting instead of the character typed -- and the same would be true of whatever
	 * the player rebound it to.
	 */
	private void searchInGallery(ClientGameTestContext context) {
		openGallery(context);

		// Clicked, not tabbed to: the gallery deliberately focuses nothing when it opens.
		TileLayout.Rect box = searchBoxRect(context);
		clickAt(context, box.x() + box.w() / 2, box.y() + box.h() / 2);

		boolean focused = context.computeOnClient(client -> client.gui.screen().getFocused() instanceof EditBox);
		assertTrue(focused, "clicking the search box should focus it");

		context.getInput().typeChars("diamond");
		context.waitTicks(2);
		screenshot(context, "gallery-search");

		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitTicks(2);
		boolean stillOpen = context.computeOnClient(client -> client.gui.screen() instanceof GalleryScreen);
		assertTrue(stillOpen, "the close keybind must not close the gallery while the search box has focus");

		// Escape belongs to the box first too: one press empties it and steps out of it, rather
		// than closing the screen out from under a focused field.
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(2);
		boolean cleared = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			return screen instanceof GalleryScreen && screen.getFocused() == null;
		});
		assertTrue(cleared, "the first Escape should clear the search and leave the gallery open");

		// A query no vault answers: every tile is hidden, the "+" tile is left and the heading says
		// why. Elytra because nothing any phase captures holds one.
		clickAt(context, box.x() + box.w() / 2, box.y() + box.h() / 2);
		context.getInput().typeChars("elytra");
		context.waitTicks(2);
		screenshot(context, "gallery-search-none");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(2);

		searchInsideAShulkerBox(context);

		// And with nothing focused the same key closes it, exactly as it always has.
		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitFor(client -> client.gui.screen() == null);
	}

	/**
	 * The search looking inside a packed shulker box: a query for something only the box holds.
	 *
	 * <p>Run with the gallery open and the box empty, and leaves it that way. Types a real query
	 * into the real widget so the screenshot shows what a player would see -- a gold outline on the
	 * cells holding the item, aqua on the shulker box holding it, everything else turned down -- and
	 * then asserts the two decisions behind that picture against the shipped code, since no
	 * screenshot can be asserted on.
	 *
	 * <p>{@code gold} is chosen because the container holds a golden apple as well: the same query
	 * has to come back DIRECT for one cell and INSIDE for another, which is exactly the precedence
	 * {@code SearchMatcher.hit} exists to fix.
	 */
	private void searchInsideAShulkerBox(ClientGameTestContext context) {
		TileLayout.Rect box = searchBoxRect(context);
		clickAt(context, box.x() + box.w() / 2, box.y() + box.h() / 2);

		context.getInput().typeChars(SHULKER_QUERY);
		context.waitTicks(2);
		screenshot(context, "gallery-search-shulker");

		boolean found = context.computeOnClient(client -> {
			ItemStack packed = capturedShulkerBox();

			if (packed.isEmpty()) {
				return false;
			}

			// The box itself does not answer "gold" -- so an INSIDE hit here can only have come
			// from the walk into its contents, which is the whole feature.
			return SearchMatcher.hit(SHULKER_QUERY,
					() -> matchesTestQuery(packed),
					() -> ContainerSearch.anyMatch(packed, this::matchesTestQuery)) == SearchMatcher.Hit.INSIDE;
		});
		assertTrue(found, "a query for an item only inside the shulker box should hit the box");

		// The peek: what a preview mod is handed is the same box with the match marked, and only
		// the match. Assertable headlessly because the mark rides on the item rather than being
		// drawn over another mod's preview -- which is why it was built that way.
		boolean marked = context.computeOnClient(client -> {
			ItemStack packed = capturedShulkerBox();
			ItemStack peek = ContainerSearch.markedForPeek(packed, this::matchesTestQuery);

			if (peek == packed) {
				return false;
			}

			List<ItemStack> inside = peek.get(DataComponents.CONTAINER).itemCopies().toList();

			// Slot for slot against the box that went in -- allItemsCopyStream and not the non-empty
			// one, or the indices below would count past the gaps: the gold ingot is marked, the
			// redstone beside it is not, and both are still where the player put them.
			return inside.size() == packed.get(DataComponents.CONTAINER).itemCopies().toList().size()
					&& inside.get(0).is(Items.GOLD_INGOT)
					&& Boolean.TRUE.equals(inside.get(0).get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE))
					&& inside.get(5).is(Items.REDSTONE)
					&& Boolean.FALSE.equals(inside.get(5).get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
		});
		assertTrue(marked, "the peek stack should carry a glint on the matching item and on nothing else");

		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(2);
	}

	/**
	 * The captured shulker box out of whichever vault holds one, or empty if none does.
	 *
	 * <p>Found by looking rather than by vault id: several phases capture the test container, and a
	 * test that hard-coded which vault to read would break on a reordering that broke nothing.
	 *
	 * <p>Client thread only -- {@code decodedContents} needs the registries.
	 */
	private ItemStack capturedShulkerBox() {
		for (VaultEntry entry : ProfileManager.current().entries) {
			for (ItemStack stack : ProfileManager.decodedContents(entry)) {
				if (stack.is(Items.SHULKER_BOX)) {
					return stack;
				}
			}
		}

		return ItemStack.EMPTY;
	}

	/**
	 * {@code GalleryScreen.matchesQuery} for {@link #SHULKER_QUERY}, which is private to that
	 * screen. Mirrored the way the geometry constants above are: it is two lines, and a test that
	 * reached into the screen to borrow the real one would be testing a wider API than the mod has.
	 */
	private boolean matchesTestQuery(ItemStack stack) {
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		return SearchMatcher.matches(SHULKER_QUERY,
				id == null ? "" : id.getPath(),
				stack.getHoverName().getString());
	}

	/**
	 * Custom sorting, reordered by a real press-move-release drag.
	 *
	 * <p>The input path, stated plainly because it is the point of the phase: the cursor is put on
	 * the tile with {@code setCursorPos}, the left button is held with {@code holdMouse}, the cursor
	 * is stepped across in {@link #DRAG_STEPS} moves, and the button is released with
	 * {@code releaseMouse}. All three go through {@code MouseHandler}, so {@code GalleryScreen}'s
	 * own {@code mouseClicked}/{@code mouseDragged}/{@code mouseReleased} run -- nothing here calls
	 * {@code moveBefore} itself.
	 *
	 * <p>And it is a <em>scrolled</em> drag. At the size this test's window gives the gallery the
	 * normal section starts below the fold, under the pinned section and the bookmarked one, so the
	 * drag arithmetic runs against a non-zero scroll offset -- which no run before this one had ever
	 * exercised.
	 */
	private void customSortDrag(ClientGameTestContext context) {
		boolean custom = context.computeOnClient(client -> ProfileManager.current().customSort);
		assertTrue(custom, "the settings phase should have left custom sorting on");

		// Two more, so the normal section has three tiles and an order worth rearranging.
		createVault(context);
		createVault(context);

		List<Integer> before = normalIds(context);
		assertTrue(before.size() == 3, "this drag needs three normal tiles, found " + before);

		openGallery(context);

		// Both tiles share a row, so the offset that shows one shows the other.
		int scrollY = scrollToShow(context, before.get(2));
		assertTrue(scrollY > 0,
				"the gallery did not scroll, so this drag would prove nothing about the scrolled case");

		TileLayout.Rect dragged = tileRectAt(context, before.get(2), scrollY);
		TileLayout.Rect target = tileRectAt(context, before.get(0), scrollY);

		// The left half of the first tile is the slot in front of it.
		int dropX = target.x() + target.w() / 4;
		int dropY = target.y() + target.h() / 2;

		// Guarded, because a drop point below the window is answered by the below-everything rule
		// and would pass whatever the row arithmetic did with it.
		assertOnScreen(context, dragged.x() + dragged.w() / 2, dragged.y() + dragged.h() / 2, "the dragged tile");
		assertOnScreen(context, dropX, dropY, "the drop point");

		dragTile(context, dragged, dropX, dropY, "gallery-drag");

		List<Integer> after = normalIds(context);
		List<Integer> expected = List.of(before.get(2), before.get(0), before.get(1));
		assertTrue(expected.equals(after),
				"dragging the last tile to the front should give " + expected + ", gave " + after);

		orderAfterDrag = after;
		screenshot(context, "gallery-custom-sort");

		// And it is the file that says so, not just the objects in memory.
		//
		// Read back through the sort indices rather than by asserting one of them: they number the
		// profile's whole order, which the bookmarked vault is part of, so the tile dragged to the
		// front of the normal section is index 1 and not 0. What the file has to record is the
		// order *within* the section, which is what the gallery puts on screen.
		List<JsonObject> stored = new ArrayList<>();

		for (var element : diskProfile(context).getAsJsonArray("entries")) {
			stored.add(element.getAsJsonObject());
		}

		stored.sort(Comparator.comparingInt(e -> e.get("sortIndex").getAsInt()));

		List<Integer> onDisk = stored.stream()
				.filter(e -> !e.get("bookmarked").getAsBoolean())
				.map(e -> e.get("id").getAsInt())
				.toList();

		assertTrue(after.equals(onDisk),
				"the file should record the dragged order " + after + " for the normal section, records " + onDisk);

		closeGallery(context);
	}

	/**
	 * The lock: custom mode keeps the arranged order but a press opens the vault at once, exactly
	 * as numeric mode does, instead of picking the tile up. Held rather than clicked so the two
	 * behaviours can be told apart -- unlocked, the gallery stays open until the button comes up;
	 * locked, it has already closed on the press.
	 */
	private void customSortLock(ClientGameTestContext context) {
		openGallery(context);

		List<Integer> before = normalIds(context);
		assertTrue(before.equals(orderAfterDrag),
				"the lock phase should start from the dragged order " + orderAfterDrag + ", found " + before);

		boolean locked = context.computeOnClient(client -> ProfileManager.current().sortLocked);
		assertTrue(!locked, "the drag phase just moved a tile, so the lock cannot already be on");

		context.clickScreenButton("Lock: Off");
		context.waitTicks(2);

		locked = context.computeOnClient(client -> ProfileManager.current().sortLocked);
		assertTrue(locked, "the lock button should have reached the profile");
		assertTrue(diskProfile(context).get("sortLocked").getAsBoolean(), "the lock should be on disk");
		screenshot(context, "gallery-locked");

		// The press the drag phase started from. Locked, it is a click on the way down.
		int scrollY = scrollToShow(context, before.get(2));
		TileLayout.Rect tile = tileRectAt(context, before.get(2), scrollY);
		int pressX = tile.x() + tile.w() / 2;
		int pressY = tile.y() + tile.h() / 2;
		assertOnScreen(context, pressX, pressY, "the tile pressed under the lock");

		setCursor(context, pressX, pressY);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);

		boolean stillOpen = context.computeOnClient(client -> client.gui.screen() instanceof GalleryScreen);
		assertTrue(!stillOpen, "under the lock a press should open the vault at once, not wait for the release");

		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitForScreen(AbstractContainerScreen.class);
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		List<Integer> after = normalIds(context);
		assertTrue(before.equals(after), "a locked press should leave the order at " + before + ", left " + after);

		// Off again, so the phases after this one meet the gallery the way they were written for.
		openGallery(context);
		context.clickScreenButton("Lock: On");
		context.waitTicks(2);

		locked = context.computeOnClient(client -> ProfileManager.current().sortLocked);
		assertTrue(!locked, "the lock button should turn the lock off again");
		closeGallery(context);
	}

	/**
	 * The pinned ender chest: that it sits in the bookmarked row flush right, that {@code /ec}
	 * opens and captures into it, and that the setting takes the tile away entirely.
	 */
	private void enderChestTile(ClientGameTestContext context) {
		openGallery(context);

		// { ender x, ender y, right edge the tile should sit against, first bookmarked tile's y,
		//   count of "Ender Chest" headings } -- the old pinned section must be gone as a heading
		// and present as a tile, in line with the bookmarks.
		int[] merged = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			Layout l = galleryLayout();
			int enderX = Integer.MIN_VALUE;
			int enderY = Integer.MIN_VALUE;
			int favY = Integer.MIN_VALUE;
			int enderHeadings = 0;

			for (TileLayout.Placed p : l.metrics().layout(l.enderId(), l.favorites(), l.normals(), screen.width, 0)) {
				if (p.entryId() == VaultProfile.ENDER_ID) {
					enderX = p.rect().x();
					enderY = p.rect().y();
				} else if (!l.favorites().isEmpty() && p.entryId() == l.favorites().get(0)) {
					favY = p.rect().y();
				}
			}

			for (TileLayout.Section s : l.metrics().sections(l.enderId(), l.favorites(), l.normals(), screen.width, 0)) {
				if ("Ender Chest".equals(s.label())) {
					enderHeadings++;
				}
			}

			int rightEdge = screen.width - TileLayout.GAP - l.metrics().tileW();
			return new int[] { enderX, enderY, rightEdge, favY, enderHeadings };
		});

		assertTrue(merged[4] == 0, "the ender chest should no longer have a heading of its own");
		assertTrue(merged[0] != Integer.MIN_VALUE, "the pinned tile should still be laid out");
		assertTrue(merged[0] == merged[2],
				"the pinned tile should sit flush right, at x " + merged[0] + " against " + merged[2]);
		assertTrue(merged[3] != Integer.MIN_VALUE, "this phase needs a bookmarked tile to share the row with");
		assertTrue(merged[1] == merged[3],
				"the pinned tile should share the bookmarked row, at y " + merged[1] + " against " + merged[3]);

		closeGallery(context);

		// Typed, and typed as the alias rather than as the tile's configured command: /ec is
		// claimed whatever that tile happens to be pointed at.
		sendCommand(context, "ec");
		context.waitForScreen(AbstractContainerScreen.class);
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		int[] captured = context.computeOnClient(client -> {
			VaultEntry ender = ProfileManager.current().enderChest;

			return ender == null
					? new int[] { -1, -1, 0 }
					: new int[] { ender.rows, ender.contents == null ? -1 : ender.contents.size(), ender.id };
		});

		assertTrue(captured[2] == VaultProfile.ENDER_ID,
				"the pinned tile should carry the sentinel id, carried " + captured[2]);
		// Nine slots in one row, which is a shape no vault in this profile has: a commit that
		// landed on the wrong tile could not pass by looking like the other one.
		assertTrue(captured[0] == 1 && captured[1] == 9,
				"the ender capture should be one row of nine, was rows " + captured[0] + " / " + captured[1] + " slots");

		int firstSlots = context.computeOnClient(client -> ProfileManager.current().byId(1).contents.size());
		assertTrue(firstSlots == 27, "vault 1's own capture should be untouched, had " + firstSlots + " slots");

		JsonObject stored = diskProfile(context).getAsJsonObject("enderChest");
		assertTrue(stored != null && stored.get("id").getAsInt() == VaultProfile.ENDER_ID,
				"the pinned tile should be its own key on disk, carrying the sentinel");
		assertTrue(stored.get("rows").getAsInt() == 1, "the ender capture should be one row on disk");

		// Photographed after the capture rather than before it: the pinned tile drawing what was
		// last inside the ender chest is the whole of what this section is for, and a shot of it
		// still saying NO DATA would illustrate the opposite.
		openGallery(context);
		screenshot(context, "gallery-ender");
		closeGallery(context);

		// Off, and the tile goes entirely -- not merely drawn blank in the row it used to share.
		toggleSetting(context, "Ender chest tile: On");
		boolean hidden = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			Layout l = galleryLayout();

			for (TileLayout.Placed p : l.metrics().layout(l.enderId(), l.favorites(), l.normals(), screen.width, 0)) {
				if (p.entryId() == VaultProfile.ENDER_ID) {
					return false;
				}
			}

			return true;
		});

		assertTrue(hidden, "turning the setting off should leave no ender chest tile at all");
		screenshot(context, "gallery-no-ender");
		closeGallery(context);

		toggleSetting(context, "Ender chest tile: Off");
		boolean back = context.computeOnClient(client -> ProfileManager.current().showEnderChest);
		assertTrue(back, "the setting should be back on for the phases after this one");
		closeGallery(context);
	}

	/**
	 * The tile size setting, cycled through the real button, and a click landing at the size it
	 * chose.
	 *
	 * <p>The click is what makes this more than a screenshot. Drawing and hit-testing are two reads
	 * of the same number, and if the second one had stayed at the shipped 12px the tile a player
	 * aimed at would not be the tile they got. It is aimed at the tile's far corner for that reason;
	 * see the comment on the click itself, which is the load-bearing part of the phase.
	 */
	private void tileSize(ClientGameTestContext context) {
		openGallery(context);
		context.clickScreenButton("Settings");
		context.waitForScreen(SettingsScreen.class);

		// Small, Medium, Large: the button relabels from what the profile ended up holding, so
		// clicking it by its new label is itself the check that the relabel happened.
		context.clickScreenButton("Tile size: Small");
		context.clickScreenButton("Tile size: Medium");
		context.waitTicks(2);

		int[] done = buttonBottom(context, "Done");
		assertTrue(done[0] <= done[1],
				"Done ends at y " + done[0] + ", past the bottom of a " + done[1] + "px window");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);

		int cell = context.computeOnClient(client -> ProfileManager.current().effectiveTileCell());
		assertTrue(cell == VaultProfile.TILE_CELL_LARGE, "two clicks should reach the large size, reached " + cell);
		assertTrue(diskProfile(context).get("tileCell").getAsInt() == VaultProfile.TILE_CELL_LARGE,
				"the chosen size should be on disk");

		screenshot(context, "gallery-large");

		// The pinned section is the one that is on screen unscrolled at this size. Clicking it
		// sends /ec, so a container opening is proof the click landed on the tile.
		TileLayout.Rect ender = onScreenTile(context, VaultProfile.ENDER_ID);

		// Aimed at the far corner, and that is the whole point of this phase.
		//
		// Both layouts start this tile at the same origin -- GAP across and one section label down,
		// neither of which scales with the cell -- so the small layout's rectangle here is exactly
		// small.tileW() x small.tileH() from ender.x(), ender.y(). A click at the tile's *centre*
		// falls inside that rectangle as well, so it would be answered identically by a gallery
		// whose hit-testing had stayed at the shipped 12px while it drew at 18: the bug the phase
		// exists to catch would pass it. The corner is outside on both axes, so only the large
		// layout can answer it -- at the small one the point lands in the empty space beside a
		// one-tile section, no tile is hit, no command is sent, and the wait below times out.
		TileLayout.Metrics small = TileLayout.of(VaultProfile.TILE_CELL_SMALL);
		int clickX = ender.x() + ender.w() - LARGE_CLICK_INSET;
		int clickY = ender.y() + ender.h() - LARGE_CLICK_INSET;

		assertTrue(clickX >= ender.x() + small.tileW() && clickY >= ender.y() + small.tileH(),
				"the click at (" + clickX + ", " + clickY + ") is still inside the "
						+ small.tileW() + "x" + small.tileH() + " rectangle the small layout puts here, so a"
						+ " gallery drawing large tiles and hit-testing small ones would pass this phase");

		assertOnScreen(context, clickX, clickY, "the far corner of the pinned tile at the large size");

		clickAt(context, clickX, clickY);
		context.waitForScreen(AbstractContainerScreen.class);
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		// Back to the size the gallery ships with, so the rejoin phase photographs the default.
		toggleSetting(context, "Tile size: Large");
		int wrapped = context.computeOnClient(client -> ProfileManager.current().effectiveTileCell());
		assertTrue(wrapped == VaultProfile.TILE_CELL_SMALL, "the cycle should wrap back to small, reached " + wrapped);
		closeGallery(context);
	}

	/** What survived a trip through the profile file, gathered in one hop to the client thread. */
	private record Restored(String name, int rows, int slots, String icon, boolean bookmarked, boolean secondGone) {
	}

	/**
	 * Quitting and rejoining the same world restores the tiles from the profile, and the vault
	 * deleted before quitting stays deleted.
	 *
	 * <p>This is the only phase that exercises the mod <em>reading</em> a profile back in a live
	 * client. Everything before it was written by the same session that made the edits.
	 */
	private void rejoinRestoresProfile(ClientGameTestContext context) {
		Restored restored = context.computeOnClient(client -> {
			VaultEntry first = ProfileManager.current().byId(1);

			if (first == null) {
				return new Restored(null, -1, -1, null, false, ProfileManager.current().byId(2) == null);
			}

			return new Restored(
					first.displayName,
					first.rows,
					first.contents == null ? -1 : first.contents.size(),
					first.iconItemId,
					first.bookmarked,
					ProfileManager.current().byId(2) == null);
		});

		assertTrue("Test".equals(restored.name()), "rejoining should restore the name, got " + restored.name());
		assertTrue(restored.rows() == 3, "rejoining should restore rows == 3, got " + restored.rows());
		assertTrue(restored.slots() == 27, "rejoining should restore 27 slots, got " + restored.slots());
		assertTrue("minecraft:diamond_ore".equals(restored.icon()),
				"rejoining should restore the icon, got " + restored.icon());
		assertTrue(restored.bookmarked(), "rejoining should restore the bookmark");
		assertTrue(restored.secondGone(), "the vault deleted before quitting should still be gone after rejoining");

		openGallery(context);

		// Decoding runs the reloaded JSON back through the item codecs. The decode cache is cleared
		// on every join, so this cannot be answered from anything left over in memory.
		String[] decoded = context.computeOnClient(client -> {
			List<ItemStack> stacks = ProfileManager.decodedContents(ProfileManager.current().byId(1));

			if (stacks.size() != 27) {
				return new String[] { "size=" + stacks.size(), "" };
			}

			return new String[] { describe(stacks.get(0)), describe(stacks.get(26)) };
		});

		assertTrue("minecraft:diamond x5".equals(decoded[0]),
				"the first stored slot should decode back to 5 diamonds, got " + decoded[0]);
		assertTrue("minecraft:emerald x7".equals(decoded[1]),
				"the last stored slot should decode back to 7 emeralds, got " + decoded[1]);

		// The v1.1 settings are profile fields like any other, so they come back too -- including
		// the order a drag arranged, which is the one that would be silently lost if the sort
		// indices were only ever a thing in memory.
		Object[] settings = context.computeOnClient(client -> {
			VaultProfile profile = ProfileManager.current();

			return new Object[] {
					profile.customSort,
					profile.showStackNumbers,
					profile.effectiveTileCell(),
					profile.enderChest == null ? -1 : profile.enderChest.rows,
					galleryLayout().normals() };
		});

		assertTrue((Boolean) settings[0], "custom sorting should survive a rejoin");
		assertTrue((Boolean) settings[1], "the stack numbers setting should survive a rejoin");
		assertTrue((Integer) settings[2] == VaultProfile.TILE_CELL_SMALL,
				"the tile size should come back as the small one it was left at, came back " + settings[2]);
		assertTrue((Integer) settings[3] == 1, "the ender chest's own capture should survive a rejoin");

		assertTrue(orderAfterDrag.equals(settings[4]),
				"the dragged order should survive a rejoin: was " + orderAfterDrag + ", came back " + settings[4]);

		screenshot(context, "gallery-after-rejoin");
		closeGallery(context);
	}

	private static String describe(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount();
	}

	// ---------------------------------------------------------------- steps

	/** Makes a vault the way a player does: the "+" tile, then Done on the editor it opens. */
	private void createVault(ClientGameTestContext context) {
		openGallery(context);
		clickTile(context, TileLayout.PLUS_ID);
		context.waitForScreen(EditVaultScreen.class);
		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		closeGallery(context);
	}

	/**
	 * Sends a command the way the player's own chat screen does, which is the second of the mod's
	 * two capture paths and the one no click can stand in for.
	 */
	private void sendCommand(ClientGameTestContext context, String command) {
		context.runOnClient(client -> client.getConnection().sendCommand(command));
		context.waitTicks(2);
	}

	/** Opens Settings from the gallery, clicks one labelled control, and comes back. */
	private void toggleSetting(ClientGameTestContext context, String label) {
		openGallery(context);
		context.clickScreenButton("Settings");
		context.waitForScreen(SettingsScreen.class);
		context.clickScreenButton(label);
		context.waitTicks(2);
		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
	}

	/** Types a command into the editor's command field, through the real widget. */
	private void setCommand(ClientGameTestContext context, int entryId, String command) {
		openEditor(context, entryId);

		// The box is seeded with the entry's display form, so ask the mod how long that is.
		int existing = context.computeOnClient(client ->
				CommandMatcher.displayForm(ProfileManager.current().byId(entryId).command).length());

		// Tab moves from the name box, which holds initial focus, to the command box beside it.
		context.getInput().pressKey(InputConstants.KEY_TAB);
		retypeField(context, existing, command);

		String stored = context.computeOnClient(client -> ProfileManager.current().byId(entryId).command);
		String expected = command.startsWith("/") ? command.substring(1) : command;
		assertTrue(expected.equals(stored),
				"typing \"" + command + "\" should store \"" + expected + "\", stored \"" + stored + "\"");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
	}

	/** Opens the gallery and clicks a vault's pencil, which is how the editor is reached in play. */
	private void openEditor(ClientGameTestContext context, int entryId) {
		openGallery(context);

		// The pencil is in the tile's top corner, so the tile's top edge has to be below the title
		// bar and not merely its middle -- which is what onScreenTile asserts.
		TileLayout.Rect tile = onScreenTile(context, entryId);
		clickAt(context, tile.x() + tile.w() - EDIT_ZONE - 2 + EDIT_ZONE / 2, tile.y() + 2 + EDIT_ZONE / 2);

		context.waitForScreen(EditVaultScreen.class);
	}

	/**
	 * Leaves the gallery on screen. Idempotent on purpose: the keybind toggles, so pressing it
	 * with the gallery already up would close it instead -- and the phases below hand off to each
	 * other in both states.
	 */
	private void openGallery(ClientGameTestContext context) {
		if (context.computeOnClient(client -> client.gui.screen() instanceof GalleryScreen)) {
			return;
		}

		// The keybind is only honoured from in-world with nothing else open, so say so here
		// rather than time out on the screen that never appears.
		context.waitFor(client -> client.gui.screen() == null);

		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitForScreen(GalleryScreen.class);
	}

	private void closeGallery(ClientGameTestContext context) {
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);
	}

	/**
	 * Replaces the focused text field's contents by backspacing over them and typing.
	 *
	 * <p>Ctrl+A would be the obvious way and does not work: the client gametest API builds every
	 * synthetic key event as {@code new KeyEvent(key, 0, 0)}, with the modifier bits hardcoded to
	 * zero, so an {@code EditBox} never sees the control key that {@code holdControl()} is holding.
	 * Backspace needs no modifier and goes through the same real keyboard path.
	 *
	 * @param existingLength characters already in the field, which is seeded from the entry
	 */
	private void retypeField(ClientGameTestContext context, int existingLength, String text) {
		context.getInput().pressKey(InputConstants.KEY_END);

		for (int i = 0; i < existingLength; i++) {
			context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		}

		context.getInput().typeChars(text);
		context.waitTicks(2);
	}

	// ---------------------------------------------------------------- clicking

	/**
	 * Clicks the middle of a gallery tile, through the real cursor and the real mouse handler --
	 * having first scrolled it somewhere a real cursor could be.
	 */
	private void clickTile(ClientGameTestContext context, int entryId) {
		TileLayout.Rect tile = onScreenTile(context, entryId);
		clickAt(context, tile.x() + tile.w() / 2, tile.y() + tile.h() / 2);
	}

	private void clickPickerCell(ClientGameTestContext context, int index) {
		int left = context.computeOnClient(client ->
				(client.gui.screen().width - PICKER_COLS * PICKER_CELL) / 2);

		int col = index % PICKER_COLS;
		int row = index / PICKER_COLS;
		clickAt(context,
				left + col * PICKER_CELL + PICKER_CELL / 2,
				PICKER_GRID_TOP + row * PICKER_CELL + PICKER_CELL / 2);
	}

	/**
	 * Puts the cursor at a point in GUI space, without pressing anything.
	 *
	 * <p>The position is set in window pixels, which is what the mouse handler is fed by SDL and
	 * what it scales back down itself -- so the GUI scale has to be undone here first.
	 */
	private void setCursor(ClientGameTestContext context, int guiX, int guiY) {
		double[] pixels = context.computeOnClient(client -> {
			Window window = client.getWindow();
			double scaleX = (double) window.getScreenWidth() / window.getGuiScaledWidth();
			double scaleY = (double) window.getScreenHeight() / window.getGuiScaledHeight();
			return new double[] { (guiX + 0.5) * scaleX, (guiY + 0.5) * scaleY };
		});

		context.getInput().setCursorPos(pixels[0], pixels[1]);
	}

	/** Clicks at a point in GUI space: press and release with the cursor still. */
	private void clickAt(ClientGameTestContext context, int guiX, int guiY) {
		setCursor(context, guiX, guiY);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/**
	 * Picks a tile up and puts it down somewhere else, as a hand would: press, a run of cursor
	 * moves, release. Every one of the three goes through {@code MouseHandler}, so the screen's own
	 * callbacks are what run.
	 *
	 * @param midFlight name for a screenshot taken with the button still down, which is the only
	 *                  moment the ghost and the insertion bar exist
	 */
	private void dragTile(ClientGameTestContext context, TileLayout.Rect from, int toX, int toY, String midFlight) {
		int fromX = from.x() + from.w() / 2;
		int fromY = from.y() + from.h() / 2;

		setCursor(context, fromX, fromY);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);

		// Stepped, not teleported. mouseDragged is raised from accumulated cursor movement, and the
		// press only becomes a drag once the cursor has left the screen's slop circle.
		for (int step = 1; step <= DRAG_STEPS; step++) {
			setCursor(context,
					fromX + (toX - fromX) * step / DRAG_STEPS,
					fromY + (toY - fromY) * step / DRAG_STEPS);
			context.waitTicks(1);
		}

		screenshot(context, midFlight);

		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/**
	 * Scrolls the wheel until a tile is inside the viewport, and answers with the offset the
	 * gallery came to rest at.
	 *
	 * <p>This exists because tile hit-testing is <em>not</em> clipped to the window -- only drawing
	 * is -- so a click driven at a coordinate past the bottom edge still finds its tile and passes.
	 * At the size this test's window gives the gallery, the pinned and bookmarked sections fill it
	 * on their own, so an unscrolled click on anything in the normal section was landing somewhere
	 * no mouse could reach. Every click below goes through here instead.
	 *
	 * <p>Run to the top first, so the count is worked out from a known offset rather than from
	 * wherever the previous phase left the wheel. Then the least scroll that brings the tile's
	 * bottom edge inside, rounded up to whole notches -- the screen moves in {@link #SCROLL_STEP}
	 * steps and clamps to its content, which is exactly what the arithmetic here reproduces.
	 */
	private int scrollToShow(ClientGameTestContext context, int entryId) {
		// The wheel's y offset is positive scrolling away from you: up here, down below.
		for (int i = 0; i < SCROLL_TO_END_NOTCHES; i++) {
			context.getInput().scroll(0, 1);
		}

		context.waitTicks(2);

		int[] plan = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			Layout l = galleryLayout();
			int viewportH = Math.max(0, screen.height - TITLE_BAR_H);
			int max = Math.max(0, l.metrics().contentHeight(l.enderId(), l.favorites(), l.normals(), screen.width)
					- viewportH);

			for (TileLayout.Placed placed : l.metrics().layout(l.enderId(), l.favorites(), l.normals(),
					screen.width, 0)) {
				if (placed.entryId() != entryId) {
					continue;
				}

				TileLayout.Rect r = placed.rect();
				int wanted = Math.clamp(r.y() + r.h() - viewportH, 0, max);
				int notches = (wanted + SCROLL_STEP - 1) / SCROLL_STEP;

				// Whether the tile's *top* also came inside is the caller's assertion, not a clamp
				// here: a tile taller than the viewport has no offset that shows all of it, and
				// quietly picking one end would hide that rather than report it.
				return new int[] { notches, Math.min(notches * SCROLL_STEP, max) };
			}

			throw new AssertionError("no tile in the layout for entry " + entryId);
		});

		for (int i = 0; i < plan[0]; i++) {
			context.getInput().scroll(0, -1);
		}

		context.waitTicks(2);
		return plan[1];
	}

	/** A tile's rect after {@link #scrollToShow} has put the whole of it inside the window. */
	private TileLayout.Rect onScreenTile(ClientGameTestContext context, int entryId) {
		int scrollY = scrollToShow(context, entryId);
		TileLayout.Rect tile = tileRectAt(context, entryId, scrollY);
		int height = context.computeOnClient(client -> client.gui.screen().height);

		assertTrue(tile.y() >= TITLE_BAR_H && tile.y() + tile.h() <= height,
				"tile " + entryId + " sits at y " + tile.y() + ".." + (tile.y() + tile.h())
						+ " after scrolling, which is not wholly inside a " + height
						+ "px window below the title bar -- a click there proves nothing a player could do");

		return tile;
	}

	/**
	 * The three id lists and the metrics a gallery layout is built from, resolved exactly as
	 * {@code GalleryScreen} resolves them.
	 *
	 * <p>Through {@code orderedIds}, which is the part that matters: the ordering is the same in
	 * both sort modes only because this asks the profile the same question the screen does. Splitting
	 * the entries by hand -- as this helper used to -- agreed with the screen only while custom
	 * sorting was off.
	 */
	private record Layout(Integer enderId, List<Integer> favorites, List<Integer> normals, TileLayout.Metrics metrics) {
	}

	private static Layout galleryLayout() {
		VaultProfile profile = ProfileManager.current();
		List<Integer> favorites = new ArrayList<>();
		List<Integer> normals = new ArrayList<>();

		for (int id : profile.orderedIds(profile.customSort)) {
			VaultEntry entry = profile.byId(id);

			if (entry != null) {
				(entry.bookmarked ? favorites : normals).add(id);
			}
		}

		// The pinned ender chest section, exactly as GalleryScreen.enderId() decides it. Left out,
		// every rect would come back a section-label and a tile too high, and every click these
		// tests make would land on the wrong vault.
		//
		// And the tile size in force, exactly as GalleryScreen.metrics() reads it: the static
		// TileLayout entry points are the 12px layout, so using them would aim every click at where
		// a small tile would have been the moment the player picks another size.
		return new Layout(
				profile.showEnderChest ? VaultProfile.ENDER_ID : null,
				favorites,
				normals,
				TileLayout.of(profile.effectiveTileCell()));
	}

	/**
	 * Where a tile is on screen at a given scroll offset, laid out by the same code the gallery
	 * lays it out with, so a click cannot land somewhere the screen does not agree is that tile.
	 *
	 * <p>Says nothing about whether that is anywhere a cursor can go; {@link #onScreenTile} is the
	 * one that both scrolls and asserts.
	 */
	private TileLayout.Rect tileRectAt(ClientGameTestContext context, int entryId, int scrollY) {
		return context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			Layout l = galleryLayout();

			for (TileLayout.Placed placed : l.metrics().layout(l.enderId(), l.favorites(), l.normals(),
					screen.width, scrollY)) {
				if (placed.entryId() == entryId) {
					TileLayout.Rect rect = placed.rect();
					return new TileLayout.Rect(rect.x(), rect.y() + TITLE_BAR_H, rect.w(), rect.h());
				}
			}

			throw new AssertionError("no tile on screen for entry " + entryId);
		});
	}

	/** The gallery's search box, found among the screen's own widgets rather than measured again. */
	private TileLayout.Rect searchBoxRect(ClientGameTestContext context) {
		return context.computeOnClient(client -> {
			for (GuiEventListener child : client.gui.screen().children()) {
				if (child instanceof EditBox box) {
					return new TileLayout.Rect(box.getX(), box.getY(), box.getWidth(), box.getHeight());
				}
			}

			throw new AssertionError("the gallery has no search box");
		});
	}

	/** A labelled widget's bottom edge and the screen height it has to fit inside. */
	private int[] buttonBottom(ClientGameTestContext context, String label) {
		return context.computeOnClient(client -> {
			Screen screen = client.gui.screen();

			for (GuiEventListener child : screen.children()) {
				if (child instanceof AbstractWidget widget && label.equals(widget.getMessage().getString())) {
					return new int[] { widget.getY() + widget.getHeight(), screen.height };
				}
			}

			throw new AssertionError("no widget labelled \"" + label + "\" on "
					+ screen.getClass().getSimpleName());
		});
	}

	/**
	 * The vault whose stored command is {@code command}, or {@code 0} for none. Compared the way
	 * the matcher compares, so a difference of case or spacing does not read as a different vault.
	 */
	private int entryIdForCommand(ClientGameTestContext context, String command) {
		return context.computeOnClient(client -> {
			String wanted = CommandMatcher.normalize(command);

			for (VaultEntry entry : ProfileManager.current().entries) {
				if (wanted.equals(CommandMatcher.normalize(entry.command))) {
					return entry.id;
				}
			}

			return 0;
		});
	}

	/** The unbookmarked vaults in display order, which is what a drag rearranges. */
	private List<Integer> normalIds(ClientGameTestContext context) {
		return context.computeOnClient(client -> galleryLayout().normals());
	}

	// ---------------------------------------------------------------- assertions

	private void screenshot(ClientGameTestContext context, String name) {
		Path path = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
		LOGGER.info("[pvo] screenshot {} -> {}", name, path);
	}

	/** The entry with {@code id} in the profile as it currently sits on disk. */
	private JsonObject diskEntry(ClientGameTestContext context, int id) {
		JsonObject entry = diskEntryOrNull(context, id);

		if (entry == null) {
			throw new AssertionError("no entry with id " + id + " in the profile on disk");
		}

		return entry;
	}

	/**
	 * Asserts a point is somewhere a mouse could actually be put: inside the window, and below the
	 * title bar the tiles are scissored beneath.
	 *
	 * <p>Worth its own check because tile hit-testing is not clipped to the window -- only drawing
	 * is -- so a click driven at a coordinate past the bottom edge still finds its tile and passes.
	 * A drop point down there is also answered by the layout's below-everything rule, which is the
	 * one answer that would come out right however wrong the row arithmetic was.
	 */
	private void assertOnScreen(ClientGameTestContext context, int guiX, int guiY, String what) {
		int[] size = context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			return new int[] { screen.width, screen.height };
		});

		assertTrue(guiX >= 0 && guiX < size[0] && guiY >= TITLE_BAR_H && guiY < size[1],
				what + " is at (" + guiX + ", " + guiY + "), outside the " + size[0] + "x" + size[1]
						+ " viewport -- an input there proves nothing a player could do");
	}

	/** The whole profile as it currently sits on disk. */
	private JsonObject diskProfile(ClientGameTestContext context) {
		// Saves are written from a background thread; the file is only the profile once the last
		// one has landed. The same wait a rejoin makes, through the same call.
		Path path = context.computeOnClient(client -> {
			ProfileManager.flushSaves();
			return ProfileManager.currentPath();
		});

		if (path == null) {
			throw new AssertionError("the mod decided the profile was not saveable in this world");
		}

		try {
			return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
		} catch (IOException e) {
			throw new UncheckedIOException("could not read the profile the mod wrote to " + path, e);
		}
	}

	private JsonObject diskEntryOrNull(ClientGameTestContext context, int id) {
		for (var element : diskProfile(context).getAsJsonArray("entries")) {
			JsonObject entry = element.getAsJsonObject();

			if (entry.get("id").getAsInt() == id) {
				return entry;
			}
		}

		return null;
	}

	/** Asserts one stored slot holds exactly this item and count. */
	private void assertSlot(JsonArray contents, int index, String itemId, int count) {
		JsonObject slot = contents.get(index).getAsJsonObject();
		String actualId = slot.has("id") ? slot.get("id").getAsString() : "(empty)";

		assertTrue(itemId.equals(actualId),
				"slot " + index + " should hold " + itemId + ", held " + actualId);

		// The stack codec omits a count of one, so an absent count means exactly that.
		int actualCount = slot.has("count") ? slot.get("count").getAsInt() : 1;

		assertTrue(actualCount == count,
				"slot " + index + " should hold " + count + " x " + itemId + ", held " + actualCount);
	}

	/** An empty container slot encodes as an empty object. */
	private void assertSlotEmpty(JsonArray contents, int index) {
		JsonObject slot = contents.get(index).getAsJsonObject();
		assertTrue(!slot.has("id"), "slot " + index + " should be empty, held " + slot);
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
